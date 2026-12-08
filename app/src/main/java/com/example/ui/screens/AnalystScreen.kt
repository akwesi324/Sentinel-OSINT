package com.example.ui.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.LocationSearching
import androidx.compose.material.icons.filled.Policy
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.NoteClassification
import com.example.ui.viewmodel.AiStreamState
import com.example.ui.viewmodel.BriefState
import com.example.ui.viewmodel.SentinelViewModel
import kotlin.math.max

@Composable
fun AnalystScreen(
    viewModel: SentinelViewModel,
    initialModeTab: Int = 0,
) {
    val context = LocalContext.current
    val landmarkState by viewModel.landmarkStreamState.collectAsStateWithLifecycle()
    val briefState by viewModel.briefState.collectAsStateWithLifecycle()
    val caseTextInput by viewModel.caseTextInput.collectAsStateWithLifecycle()
    val aiQuota by viewModel.aiRemainingQuota.collectAsStateWithLifecycle()

    var selectedTab by remember(initialModeTab) { mutableIntStateOf(initialModeTab) }
    var selectedBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var landmarkContext by remember { mutableStateOf("") }
    var pickerError by remember { mutableStateOf<String?>(null) }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
        onResult = { uri: Uri? ->
            if (uri != null) {
                pickerError = null
                val decoded = runCatching {
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        val raw = BitmapFactory.decodeStream(stream)
                        raw?.let { downscaleForPayload(it, maxDimension = 1280) }
                    }
                }.getOrNull()
                if (decoded != null) {
                    selectedBitmap = decoded
                } else {
                    pickerError = "Could not decode selected image."
                }
            }
        },
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.AutoAwesome,
                    contentDescription = "Gemini AI Analyst",
                    tint = MaterialTheme.colorScheme.primary,
                )
                Text("Gemini AI OSINT Analyst", style = MaterialTheme.typography.titleMedium)
            }
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = RoundedCornerShape(999.dp),
            ) {
                Text(
                    text = "AI Quota $aiQuota/6 min",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }

        // Policy Accountability Banner
        Surface(
            color = MaterialTheme.colorScheme.tertiaryContainer,
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                modifier = Modifier.padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Filled.Policy,
                    contentDescription = "Policy Guard",
                    tint = MaterialTheme.colorScheme.onTertiaryContainer,
                )
                Text(
                    text = "Evaluates environmental landmarks, signage & public case metadata via Firebase AI Logic (App Check protected). Refuses personal identification or residential tracking.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                )
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            FilterChip(
                selected = selectedTab == 0,
                onClick = { selectedTab = 0 },
                label = { Text("Landmark Vision") },
                modifier = Modifier.testTag("ai_tab_landmark"),
            )
            FilterChip(
                selected = selectedTab == 1,
                onClick = { selectedTab = 1 },
                label = { Text("Structured Brief") },
                modifier = Modifier.testTag("ai_tab_brief"),
            )
        }

        if (selectedTab == 0) {
            // Landmark Vision Mode
            OutlinedButton(
                onClick = {
                    photoPickerLauncher.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("pick_landmark_photo_button"),
            ) {
                Icon(Icons.Filled.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(if (selectedBitmap == null) "Select Photo via Android Photo Picker" else "Change Selected Photo")
            }

            pickerError?.let { msg ->
                Text(msg, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }

            selectedBitmap?.let { bmp ->
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = "Selected landmark image for environmental analysis",
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(210.dp)
                        .clip(MaterialTheme.shapes.medium)
                        .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.medium),
                    contentScale = ContentScale.Crop,
                )
            }

            OutlinedTextField(
                value = landmarkContext,
                onValueChange = { landmarkContext = it.take(500) },
                label = { Text("Optional environmental context (e.g. timezone, weather)") },
                maxLines = 3,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("landmark_context_input"),
            )

            Button(
                onClick = {
                    selectedBitmap?.let { bmp ->
                        viewModel.analyzeLandmarkImage(bmp, landmarkContext)
                    }
                },
                enabled = selectedBitmap != null && landmarkState !is AiStreamState.Loading,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("run_landmark_ai_button"),
            ) {
                Icon(Icons.Filled.LocationSearching, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Analyze Geographic Cues")
            }

            when (val state = landmarkState) {
                AiStreamState.Idle -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 12.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "Select a photo with street signs, architecture, or terrain to stream geographic cues.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                AiStreamState.Loading -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        Text("Streaming Gemini environmental analysis...", style = MaterialTheme.typography.bodyMedium)
                    }
                }
                is AiStreamState.Streaming -> {
                    AiResultCard(
                        title = "Streaming Landmark Cues...",
                        body = state.text,
                        onSaveNote = null,
                    )
                }
                is AiStreamState.Success -> {
                    AiResultCard(
                        title = "Environmental Geolocation Analysis",
                        body = state.text,
                        onSaveNote = {
                            viewModel.createCaseNote(
                                caseRef = "LANDMARK_ANALYSIS",
                                title = "AI Landmark Cue Analysis",
                                content = state.text,
                                classification = NoteClassification.LANDMARK_CUE,
                            )
                        },
                    )
                }
                is AiStreamState.Error -> {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = state.message,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(14.dp),
                        )
                    }
                }
            }
        } else {
            // Structured Case Brief Mode
            OutlinedTextField(
                value = caseTextInput,
                onValueChange = { viewModel.updateCaseTextInput(it) },
                label = { Text("Public notice or OSINT field notes (sanitized)") },
                minLines = 4,
                maxLines = 8,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("brief_text_input"),
            )

            Button(
                onClick = { viewModel.analyzeCaseText() },
                enabled = caseTextInput.isNotBlank() && briefState !is BriefState.Loading,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("run_brief_ai_button"),
            ) {
                Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Generate Structured Brief (JSON)")
            }

            when (val state = briefState) {
                BriefState.Idle -> Unit
                BriefState.Loading -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        Text("Generating structured intelligence brief...", style = MaterialTheme.typography.bodyMedium)
                    }
                }
                is BriefState.Success -> {
                    val brief = state.brief
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        modifier = Modifier
                            .fillMaxWidth()
                            .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.medium),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("Structured OSINT Brief", style = MaterialTheme.typography.titleMedium)
                                Surface(
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    shape = RoundedCornerShape(6.dp),
                                ) {
                                    Text(
                                        text = "Confidence: ${brief.confidenceLevel}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    )
                                }
                            }

                            Text("Geographic / Jurisdictional Cues", style = MaterialTheme.typography.labelLarge)
                            brief.geographicCues.forEach { cue ->
                                Text("• $cue", style = MaterialTheme.typography.bodySmall)
                            }

                            Text("Lawful Verification Steps", style = MaterialTheme.typography.labelLarge)
                            brief.verificationSteps.forEachIndexed { index, step ->
                                Text("${index + 1}. $step", style = MaterialTheme.typography.bodySmall)
                            }

                            Text("Compliance Notes", style = MaterialTheme.typography.labelLarge)
                            Text(
                                text = brief.complianceNotes,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )

                            OutlinedButton(
                                onClick = {
                                    val formatted = buildString {
                                        appendLine("Confidence: ${brief.confidenceLevel}")
                                        appendLine("Cues:")
                                        brief.geographicCues.forEach { appendLine("- $it") }
                                        appendLine("Verification:")
                                        brief.verificationSteps.forEach { appendLine("- $it") }
                                        appendLine("Compliance: ${brief.complianceNotes}")
                                    }
                                    viewModel.createCaseNote(
                                        caseRef = "AI_BRIEF",
                                        title = "Structured OSINT Brief (${brief.confidenceLevel})",
                                        content = formatted,
                                        classification = NoteClassification.OSINT_LEAD,
                                    )
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Icon(Icons.Filled.BookmarkAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Save Brief to Case Notes")
                            }
                        }
                    }
                }
                is BriefState.Error -> {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = state.message,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.padding(14.dp),
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun AiResultCard(
    title: String,
    body: String,
    onSaveNote: (() -> Unit)?,
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.medium),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            Text(body, style = MaterialTheme.typography.bodyMedium)
            if (onSaveNote != null) {
                OutlinedButton(
                    onClick = onSaveNote,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Filled.BookmarkAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Save Analysis to Case Notes")
                }
            }
        }
    }
}

private fun downscaleForPayload(bitmap: Bitmap, maxDimension: Int): Bitmap {
    val maxSide = max(bitmap.width, bitmap.height)
    if (maxSide <= maxDimension) return bitmap
    val scale = maxDimension.toFloat() / maxSide.toFloat()
    val targetWidth = (bitmap.width * scale).toInt().coerceAtLeast(1)
    val targetHeight = (bitmap.height * scale).toInt().coerceAtLeast(1)
    return Bitmap.createScaledBitmap(bitmap, targetWidth, targetHeight, true)
}
