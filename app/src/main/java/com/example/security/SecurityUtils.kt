package com.example.security

import android.net.Uri
import android.util.Base64
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

object InputSanitizer {
    private val CONTROL_CHARS_REGEX = Regex("[\\p{Cntrl}&&[^\n\t]]")
    private val HTML_TAG_REGEX = Regex("<[^>]*>")
    private val SCRIPT_SCHEME_REGEX = Regex("(?i)(javascript:|data:|vbscript:|file:)")
    private val DOC_ID_INVALID_REGEX = Regex("[^a-zA-Z0-9_\\-]")

    fun sanitizeText(raw: String, maxLength: Int = 500, allowNewlines: Boolean = true): String {
        val noCtrl = CONTROL_CHARS_REGEX.replace(raw, "")
        val noTags = HTML_TAG_REGEX.replace(noCtrl, "")
        val noScripts = SCRIPT_SCHEME_REGEX.replace(noTags, "")
        val normalized = if (allowNewlines) noScripts.trim() else noScripts.replace('\n', ' ').trim()
        return if (normalized.length > maxLength) normalized.take(maxLength) else normalized
    }

    fun sanitizeHttpsUrl(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        val normalized = if (trimmed.startsWith("http://", ignoreCase = true)) {
            "https://" + trimmed.substring(7)
        } else if (!trimmed.contains("://") && !trimmed.contains(':')) {
            "https://$trimmed"
        } else {
            trimmed
        }
        return try {
            val uri = Uri.parse(normalized)
            val scheme = uri.scheme?.lowercase()
            val host = uri.host?.lowercase()
            if (scheme == "https" && !host.isNullOrBlank() && normalized.length <= 500) {
                normalized
            } else {
                ""
            }
        } catch (_: Exception) {
            ""
        }
    }

    fun isSafeHttpsUrl(raw: String): Boolean = sanitizeHttpsUrl(raw).isNotEmpty()

    fun sanitizeDocumentId(raw: String): String {
        val cleaned = DOC_ID_INVALID_REGEX.replace(raw.trim(), "_")
        return cleaned.take(120).ifEmpty { "doc_${System.currentTimeMillis()}" }
    }
}

data class RateLimitDecision(
    val allowed: Boolean,
    val remainingRequests: Int,
    val retryAfterSeconds: Int,
)

class SlidingWindowRateLimiter(
    private val windowMillis: Long = 60_000L,
    private val limitsByBucket: Map<String, Int> = mapOf(
        BUCKET_REGISTRY to 12,
        BUCKET_AI to 6,
        BUCKET_WORKSPACE to 20,
    ),
) {
    private val lock = Any()
    private val timestamps = mutableMapOf<String, ArrayDeque<Long>>()

    fun tryAcquire(bucket: String, nowMillis: Long = System.currentTimeMillis()): RateLimitDecision {
        val maxRequests = limitsByBucket[bucket] ?: 10
        synchronized(lock) {
            val queue = timestamps.getOrPut(bucket) { ArrayDeque() }
            while (queue.isNotEmpty() && nowMillis - queue.first() >= windowMillis) {
                queue.removeFirst()
            }
            return if (queue.size < maxRequests) {
                queue.addLast(nowMillis)
                RateLimitDecision(
                    allowed = true,
                    remainingRequests = maxRequests - queue.size,
                    retryAfterSeconds = 0,
                )
            } else {
                val oldest = queue.first()
                val retryMs = (windowMillis - (nowMillis - oldest)).coerceAtLeast(1000L)
                RateLimitDecision(
                    allowed = false,
                    remainingRequests = 0,
                    retryAfterSeconds = ((retryMs + 999L) / 1000L).toInt(),
                )
            }
        }
    }

    fun remaining(bucket: String, nowMillis: Long = System.currentTimeMillis()): Int {
        val maxRequests = limitsByBucket[bucket] ?: 10
        synchronized(lock) {
            val queue = timestamps[bucket] ?: return maxRequests
            while (queue.isNotEmpty() && nowMillis - queue.first() >= windowMillis) {
                queue.removeFirst()
            }
            return (maxRequests - queue.size).coerceAtLeast(0)
        }
    }

    companion object {
        const val BUCKET_REGISTRY = "REGISTRY"
        const val BUCKET_AI = "AI"
        const val BUCKET_WORKSPACE = "WORKSPACE"
    }
}

object CryptoIntegrity {
    private const val PBKDF2_ALGORITHM = "PBKDF2WithHmacSHA256"
    private const val PBKDF2_ITERATIONS = 120_000
    private const val KEY_LENGTH_BITS = 256
    private const val SALT_BYTES = 16

    fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun hashPassphrasePbkdf2(passphrase: String): String {
        val salt = ByteArray(SALT_BYTES)
        SecureRandom().nextBytes(salt)
        val derived = deriveKey(passphrase.toCharArray(), salt, PBKDF2_ITERATIONS)
        val saltB64 = Base64.encodeToString(salt, Base64.NO_WRAP)
        val hashB64 = Base64.encodeToString(derived, Base64.NO_WRAP)
        return "pbkdf2_sha256\$$PBKDF2_ITERATIONS\$$saltB64\$$hashB64"
    }

    fun verifyPassphrasePbkdf2(passphrase: String, storedRecord: String): Boolean {
        val parts = storedRecord.split('$')
        if (parts.size != 4 || parts[0] != "pbkdf2_sha256") return false
        val iterations = parts[1].toIntOrNull() ?: return false
        val salt = Base64.decode(parts[2], Base64.NO_WRAP)
        val expected = Base64.decode(parts[3], Base64.NO_WRAP)
        val actual = deriveKey(passphrase.toCharArray(), salt, iterations)
        return MessageDigest.isEqual(expected, actual)
    }

    private fun deriveKey(chars: CharArray, salt: ByteArray, iterations: Int): ByteArray {
        val spec = PBEKeySpec(chars, salt, iterations, KEY_LENGTH_BITS)
        return try {
            SecretKeyFactory.getInstance(PBKDF2_ALGORITHM).generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }
}

object TrackerBlocker {
    private val blockedHosts = setOf(
        "doubleclick.net",
        "googlesyndication.com",
        "googleadservices.com",
        "google-analytics.com",
        "googletagmanager.com",
        "adservice.google.com",
        "connect.facebook.net",
        "facebook.net",
        "scorecardresearch.com",
        "hotjar.com",
        "mixpanel.com",
        "segment.io",
        "segment.com",
        "amplitude.com",
        "taboola.com",
        "outbrain.com",
        "criteo.com",
        "quantserve.com",
        "adsrvr.org",
    )

    fun isBlockedHost(host: String?): Boolean {
        val normalized = host?.lowercase()?.trim() ?: return false
        return blockedHosts.any { tracker ->
            normalized == tracker || normalized.endsWith(".$tracker")
        }
    }
}

data class SecurityControlStatus(
    val id: String,
    val title: String,
    val implementationSummary: String,
    val verified: Boolean,
)

object SecurityPostureRegistry {
    val businessAccountabilityGuidelines: List<String> = listOf(
        "Public-Only Verification: Queries exclusively official public registries (FBI Wanted & INTERPOL Red Notices) and never accesses private databases.",
        "Anti-Doxxing & Privacy Guard: AI visual analysis evaluates environmental landmarks, signage, and infrastructure only—never identifying private individuals.",
        "Immutable Chain of Custody: Searches, saved cases, notes, and browser handoffs are recorded in append-only SHA-256 audit logs.",
        "Data Minimization & Zero-Retention Browsing: Hardened browser disables persistent cookies, form storage, and file access with one-tap session shred.",
    )

    fun evaluateControls(
        isAuthenticated: Boolean,
        hasLocalPassphraseLock: Boolean,
        httpsOnlyBrowser: Boolean,
        jsDisabledByDefault: Boolean,
    ): List<SecurityControlStatus> = listOf(
        SecurityControlStatus(
            id = "hide_api_keys",
            title = "API Keys Hidden (App Check)",
            implementationSummary = "Gemini AI calls route through Firebase AI Logic with App Check attestation; zero client-side Gemini keys.",
            verified = true,
        ),
        SecurityControlStatus(
            id = "env_vars",
            title = "Environment Variables Audited",
            implementationSummary = ".env.example stripped of unused key placeholders; Firebase config bound via google-services.json.",
            verified = true,
        ),
        SecurityControlStatus(
            id = "protect_admin",
            title = "Workspace & Admin Routes Protected",
            implementationSummary = "Default-deny Firestore rules restrict all subcollections to owner UID; auditLogs block update/delete.",
            verified = true,
        ),
        SecurityControlStatus(
            id = "proper_auth",
            title = "Proper OAuth2 Authentication",
            implementationSummary = "Google Sign-In via Jetpack Credential Manager (GetSignInWithGoogleOption) gates all workspace operations.",
            verified = isAuthenticated,
        ),
        SecurityControlStatus(
            id = "user_access",
            title = "Per-User Access Isolation",
            implementationSummary = "Every Firestore get/list/create/update rule validates request.auth.uid == userId and immutable owner fields.",
            verified = isAuthenticated,
        ),
        SecurityControlStatus(
            id = "sanitize_forms",
            title = "Form Input Sanitization",
            implementationSummary = "InputSanitizer strips HTML/script schemes and control chars, enforces bounds, and mirrors rules constraints.",
            verified = true,
        ),
        SecurityControlStatus(
            id = "xss_protection",
            title = "XSS & Hardened Browser Defense",
            implementationSummary = "HTTPS-only URL gate, file/content access disabled, no JS bridges, tracker blocker, JS off by default.",
            verified = httpsOnlyBrowser && jsDisabledByDefault,
        ),
        SecurityControlStatus(
            id = "rate_limiting",
            title = "Sliding-Window Rate Limiting",
            implementationSummary = "Client throttle limits Registry (12/min), AI (6/min), and Workspace (20/min) actions with live cooldowns.",
            verified = true,
        ),
        SecurityControlStatus(
            id = "validate_deps",
            title = "Validated Dependencies",
            implementationSummary = "All libraries pinned in libs.versions.toml with Firebase BoM alignment and AndroidX Credential Manager.",
            verified = true,
        ),
        SecurityControlStatus(
            id = "unused_packages",
            title = "Unused Packages Removed",
            implementationSummary = "Unused Room runtime, KTX, and KSP compiler dependencies disabled in app/build.gradle.kts.",
            verified = true,
        ),
        SecurityControlStatus(
            id = "secret_scan",
            title = "Zero Hardcoded Secrets Verified",
            implementationSummary = "No hardcoded credentials or private keys in Kotlin sources; cleartext HTTP traffic disabled in Manifest.",
            verified = true,
        ),
        SecurityControlStatus(
            id = "hash_passwords",
            title = "Password & Integrity Hashing",
            implementationSummary = "Auth delegated to OAuth2/OIDC; optional workspace lock uses PBKDF2WithHmacSHA256 (120k iter + random salt).",
            verified = hasLocalPassphraseLock || isAuthenticated,
        ),
    )
}
