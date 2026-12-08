package com.example.data.repository

import android.graphics.Bitmap
import android.util.Log
import com.example.security.InputSanitizer
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

data class StructuredIntelBrief(
    val geographicCues: List<String>,
    val verificationSteps: List<String>,
    val complianceNotes: String,
    val confidenceLevel: String,
)

class GeminiIntelRepository {
    companion object {
        private const val TAG = "GeminiIntelRepo"
        private const val PRIMARY_MODEL = "gemini-4-hydrogen"
        private const val FALLBACK_MODEL = "gemini-3.5-flash-lite"
        private const val PRIMARY_TIMEOUT_MS = 25_000L
        private const val FALLBACK_TIMEOUT_MS = 35_000L

        private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
        private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
        private val TRANSIENT_PHRASES = listOf(
            "unavailable",
            "overloaded",
            "high demand",
            "resource exhausted",
            "resource_exhausted",
            "quota",
            "rate limit",
            "too many requests",
            "deadline exceeded",
        )

        private const val COMPLIANCE_SYSTEM_PROMPT =
            "You are Sentinel OSINT Analyst, a lawful open-source geolocation and public-registry assistant. " +
                "Analyze ONLY environmental cues (architecture, signage languages/scripts, road markings, electrical poles, " +
                "climate/vegetation, terrain, public landmarks) or official public-notice metadata. " +
                "STRICT COMPLIANCE RULE: Never identify private individuals, never guess residential addresses, " +
                "and never assist with stalking, doxxing, or unauthorized surveillance. Always cite verification caveats."
    }

    private val briefSchema = Schema.obj(
        properties = mapOf(
            "geographicCues" to Schema.array(
                items = Schema.string(),
                description = "Observable regional, jurisdictional, or environmental indicators"
            ),
            "verificationSteps" to Schema.array(
                items = Schema.string(),
                description = "Actionable lawful open-source verification steps"
            ),
            "complianceNotes" to Schema.string(
                description = "Privacy, legal, and evidentiary verification caveats"
            ),
            "confidenceLevel" to Schema.enumeration(
                values = listOf("LOW", "MODERATE", "HIGH"),
                description = "Confidence level of geographic/jurisdictional cues"
            ),
        )
    )

    private fun createStreamModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            },
            systemInstruction = content { text(COMPLIANCE_SYSTEM_PROMPT) },
        )

    private fun createStructuredModel(modelName: String, level: ThinkingLevel): GenerativeModel =
        Firebase.ai.generativeModel(
            modelName = modelName,
            generationConfig = generationConfig {
                responseMimeType = "application/json"
                responseSchema = briefSchema
                maxOutputTokens = 4096
                thinkingConfig = thinkingConfig {
                    thinkingLevel = level
                }
            },
            systemInstruction = content { text(COMPLIANCE_SYSTEM_PROMPT) },
        )

    private val primaryStreamModel by lazy {
        createStreamModel(PRIMARY_MODEL, ThinkingLevel.LOW)
    }

    private val fallbackStreamModel by lazy {
        createStreamModel(FALLBACK_MODEL, ThinkingLevel.MINIMAL)
    }

    private val primaryStructuredModel by lazy {
        createStructuredModel(PRIMARY_MODEL, ThinkingLevel.LOW)
    }

    private val fallbackStructuredModel by lazy {
        createStructuredModel(FALLBACK_MODEL, ThinkingLevel.MINIMAL)
    }

    private fun isTransientFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) return true
        if (e is ServerException) {
            val msg = e.message.orEmpty().lowercase()
            if ("app check" in msg || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(msg)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(msg) ||
                TRANSIENT_PHRASES.any { it in msg }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        primary: GenerativeModel,
        fallback: GenerativeModel,
        block: suspend (GenerativeModel) -> T,
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primary) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientFailure(e)) throw e
            Log.w(TAG, "Primary model hit transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallback) }
    }

    fun streamLandmarkAnalysis(bitmap: Bitmap, userContext: String): Flow<String> = flow {
        val cleanContext = InputSanitizer.sanitizeText(userContext, maxLength = 500)
        val prompt = content {
            image(bitmap)
            text(
                buildString {
                    append("Analyze environmental and landmark geolocation cues visible in this image. ")
                    append("Break down: (1) Probable Regions/Countries with reasoning, ")
                    append("(2) Signage, Language & Infrastructure Clues, ")
                    append("(3) Terrain, Climate & Architectural Indicators, and ")
                    append("(4) Lawful Open-Source Verification Steps. ")
                    append("Do not attempt to identify any private individuals. ")
                    if (cleanContext.isNotBlank()) {
                        append("\nAnalyst context: ").append(cleanContext)
                    }
                }
            )
        }
        val resultText = runWithFallback(primaryStreamModel, fallbackStreamModel) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                    emit(buffer.toString())
                }
            }
            buffer.toString()
        }
        if (resultText.isBlank()) {
            throw IllegalStateException("Gemini returned an empty landmark analysis.")
        }
    }

    suspend fun generateStructuredBrief(subjectText: String): StructuredIntelBrief {
        val cleanSubject = InputSanitizer.sanitizeText(subjectText, maxLength = 2000)
        require(cleanSubject.isNotBlank()) { "Please enter sanitized public notice or OSINT text to analyze." }

        val prompt = "Extract structured geographic/jurisdictional cues, lawful open-source verification steps, " +
            "compliance caveats, and confidence level from the following public case metadata:\n\n$cleanSubject"

        val jsonString = runWithFallback(primaryStructuredModel, fallbackStructuredModel) { model ->
            val buffer = StringBuilder()
            model.generateContentStream(prompt).collect { chunk ->
                buffer.append(chunk.text.orEmpty())
            }
            buffer.toString()
        }
        if (jsonString.isBlank()) {
            throw IllegalStateException("Gemini returned an empty structured response.")
        }
        val json = JSONObject(jsonString)
        val cuesArray = json.getJSONArray("geographicCues")
        val stepsArray = json.getJSONArray("verificationSteps")
        return StructuredIntelBrief(
            geographicCues = (0 until cuesArray.length()).map { cuesArray.getString(it) },
            verificationSteps = (0 until stepsArray.length()).map { stepsArray.getString(it) },
            complianceNotes = json.getString("complianceNotes"),
            confidenceLevel = json.optString("confidenceLevel", "MODERATE"),
        )
    }
}
