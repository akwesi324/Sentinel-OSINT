package com.example.ui.screens

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Archive
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.GppGood
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.NoteAdd
import androidx.compose.material.icons.filled.OpenInBrowser
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.data.model.AuditActionType
import com.example.data.model.AuditLogEntry
import com.example.data.model.CaseNote
import com.example.data.model.CaseStatus
import com.example.data.model.NoteClassification
import com.example.data.model.RegistrySource
import com.example.data.model.SavedCase
import com.example.security.SecurityPostureRegistry
import com.example.ui.viewmodel.SentinelViewModel
import com.example.ui.viewmodel.UiState
import java.text.SimpleDateFormat
import java.util.Locale

@Composable
fun WorkspaceScreen(
    viewModel: SentinelViewModel,
    onOpenUrlInBrowser: (String) -> Unit,
) {
    val savedCasesState by viewModel.savedCasesState.collectAsStateWithLifecycle()
    val caseNotesState by viewModel.caseNotesState.collectAsStateWithLifecycle()
    val auditLogsState by viewModel.auditLogsState.collectAsStateWithLifecycle()
    val hasPassphraseLock by viewModel.hasPassphraseLock.collectAsStateWithLifecycle()
    val isUnlocked by viewModel.isWorkspaceUnlocked.collectAsStateWithLifecycle()
    val httpsOnly by viewModel.httpsOnlyEnabled.collectAsStateWithLifecycle()
    val jsEnabled by viewModel.jsEnabled.collectAsStateWithLifecycle()

    var subTab by remember { mutableIntStateOf(0) }
    var showNewNoteDialog by remember { mutableStateOf(false) }
    var showPassphraseSetupDialog by remember { mutableStateOf(false) }
    var unlockInput by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        // Sub-navigation chips
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(
                selected = subTab == 0,
                onClick = { subTab = 0 },
                label = { Text("Cases & Notes") },
                modifier = Modifier.testTag("workspace_tab_cases"),
            )
            FilterChip(
                selected = subTab == 1,
                onClick = { subTab = 1 },
                label = { Text("Audit Trail") },
                modifier = Modifier.testTag("workspace_tab_audit"),
            )
            FilterChip(
                selected = subTab == 2,
                onClick = { subTab = 2 },
                label = { Text("12-Point Security") },
                modifier = Modifier.testTag("workspace_tab_security"),
            )
        }

        Spacer(Modifier.height(8.dp))

        when (subTab) {
            0 -> {
                if (hasPassphraseLock && !isUnlocked) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 16.dp),
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(Icons.Filled.Lock, contentDescription = "Locked", tint = MaterialTheme.colorScheme.secondary)
                                Text("Workspace Locked (PBKDF2-SHA256)", style = MaterialTheme.typography.titleMedium)
                            }
                            Text(
                                text = "Enter your local passphrase to unlock saved cases and SHA-256 verified notes.",
                                style = MaterialTheme.typography.bodySmall,
                            )
                            OutlinedTextField(
                                value = unlockInput,
                                onValueChange = { unlockInput = it },
                                label = { Text("Passphrase") },
                                visualTransformation = PasswordVisualTransformation(),
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Button(
                                onClick = {
                                    if (viewModel.unlockWorkspace(unlockInput)) {
                                        unlockInput = ""
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("Unlock Workspace")
                            }
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = { showNewNoteDialog = true },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("new_case_note_button"),
                        ) {
                            Icon(Icons.Filled.NoteAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("New Note")
                        }
                        OutlinedButton(
                            onClick = {
                                if (hasPassphraseLock) {
                                    viewModel.lockWorkspaceNow()
                                } else {
                                    showPassphraseSetupDialog = true
                                }
                            },
                            modifier = Modifier.testTag("passphrase_lock_button"),
                        ) {
                            Icon(
                                imageVector = if (hasPassphraseLock) Icons.Filled.Lock else Icons.Filled.LockOpen,
                                contentDescription = "Workspace Passphrase Lock",
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(if (hasPassphraseLock) "Lock" else "Set Lock")
                        }
                    }

                    if (hasPassphraseLock) {
                        TextButton(onClick = { viewModel.removeWorkspacePassphrase() }) {
                            Text("Remove PBKDF2 Passphrase Lock", style = MaterialTheme.typography.labelSmall)
                        }
                    }

                    Spacer(Modifier.height(6.dp))

                    LazyColumn(
                        contentPadding = PaddingValues(bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        item {
                            Text("Saved Public Cases", style = MaterialTheme.typography.titleMedium)
                        }
                        when (val cState = savedCasesState) {
                            UiState.Loading -> item {
                                CircularProgressIndicator(modifier = Modifier.size(24.dp))
                            }
                            is UiState.Error -> item {
                                ErrorBanner(cState.message)
                            }
                            is UiState.Success<List<SavedCase>> -> {
                                if (cState.data.isEmpty()) {
                                    item {
                                        Text(
                                            text = "No saved public notices yet. Bookmark records from Registries.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                } else {
                                    items(cState.data, key = { "case_${it.id}" }) { saved ->
                                        SavedCaseCard(
                                            savedCase = saved,
                                            onVerify = { viewModel.updateCaseStatus(saved.id, CaseStatus.VERIFIED) },
                                            onArchive = { viewModel.updateCaseStatus(saved.id, CaseStatus.ARCHIVED) },
                                            onDelete = { viewModel.deleteSavedCase(saved.id) },
                                            onOpenBrowser = {
                                                if (saved.officialUrl.isNotBlank()) {
                                                    onOpenUrlInBrowser(saved.officialUrl)
                                                }
                                            },
                                        )
                                    }
                                }
                            }
                        }

                        item {
                            Spacer(Modifier.height(8.dp))
                            Text("Verified Case Notes (SHA-256)", style = MaterialTheme.typography.titleMedium)
                        }
                        when (val nState = caseNotesState) {
                            UiState.Loading -> item {
                                CircularProgressIndicator(modifier = Modifier.size(24.dp))
                            }
                            is UiState.Error -> item {
                                ErrorBanner(nState.message)
                            }
                            is UiState.Success<List<CaseNote>> -> {
                                if (nState.data.isEmpty()) {
                                    item {
                                        Text(
                                            text = "No case notes logged yet. Tap 'New Note' or save an AI brief.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                } else {
                                    items(nState.data, key = { "note_${it.id}" }) { note ->
                                        CaseNoteCard(
                                            note = note,
                                            onDelete = { viewModel.deleteCaseNote(note.id) },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            1 -> {
                // Immutable Audit Trail
                when (val aState = auditLogsState) {
                    UiState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                    is UiState.Error -> ErrorBanner(aState.message)
                    is UiState.Success<List<AuditLogEntry>> -> {
                        if (aState.data.isEmpty()) {
                            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text(
                                    text = "Audit trail is empty. Actions are logged append-only with SHA-256 hashes.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        } else {
                            LazyColumn(
                                contentPadding = PaddingValues(bottom = 24.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                item {
                                    Surface(
                                        color = MaterialTheme.colorScheme.primaryContainer,
                                        shape = MaterialTheme.shapes.small,
                                        modifier = Modifier.fillMaxWidth(),
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(10.dp),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Icon(Icons.Filled.History, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Text(
                                                text = "Immutable Accountability Log (Firestore blocks update/delete)",
                                                style = MaterialTheme.typography.labelSmall,
                                            )
                                        }
                                    }
                                }
                                items(aState.data, key = { "audit_${it.id}" }) { entry ->
                                    AuditEntryCard(entry)
                                }
                            }
                        }
                    }
                }
            }

            2 -> {
                // 12-Point Security & Business Accountability Posture
                val controls = remember(hasPassphraseLock, httpsOnly, jsEnabled) {
                    SecurityPostureRegistry.evaluateControls(
                        isAuthenticated = true,
                        hasLocalPassphraseLock = hasPassphraseLock,
                        httpsOnlyBrowser = httpsOnly,
                        jsDisabledByDefault = !jsEnabled,
                    )
                }
                LazyColumn(
                    contentPadding = PaddingValues(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    item {
                        Text("Business Accountability Guidelines", style = MaterialTheme.typography.titleMedium)
                    }
                    items(SecurityPostureRegistry.businessAccountabilityGuidelines) { guideline ->
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = guideline,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.padding(12.dp),
                            )
                        }
                    }
                    item {
                        Spacer(Modifier.height(6.dp))
                        Text("12-Point Operational Security Checklist", style = MaterialTheme.typography.titleMedium)
                    }
                    items(controls, key = { it.id }) { ctrl ->
                        Card(
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            modifier = Modifier
                                .fillMaxWidth()
                                .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.medium),
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.GppGood,
                                    contentDescription = if (ctrl.verified) "Verified" else "Attention",
                                    tint = if (ctrl.verified) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.size(20.dp),
                                )
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(ctrl.title, style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        text = ctrl.implementationSummary,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showNewNoteDialog) {
        var noteTitle by remember { mutableStateOf("") }
        var noteBody by remember { mutableStateOf("") }
        var classification by remember { mutableStateOf(NoteClassification.OSINT_LEAD) }

        AlertDialog(
            onDismissRequest = { showNewNoteDialog = false },
            title = { Text("New Sanitized Case Note") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = noteTitle,
                        onValueChange = { noteTitle = it.take(120) },
                        label = { Text("Title (sanitized)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("note_title_input"),
                    )
                    OutlinedTextField(
                        value = noteBody,
                        onValueChange = { noteBody = it.take(4000) },
                        label = { Text("Findings / Verification Notes") },
                        minLines = 3,
                        modifier = Modifier.fillMaxWidth().testTag("note_content_input"),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(
                            NoteClassification.OSINT_LEAD,
                            NoteClassification.LANDMARK_CUE,
                            NoteClassification.COMPLIANCE_CHECK,
                        ).forEach { cls ->
                            FilterChip(
                                selected = classification == cls,
                                onClick = { classification = cls },
                                label = { Text(cls.label, style = MaterialTheme.typography.labelSmall) },
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.createCaseNote("GENERAL", noteTitle, noteBody, classification)
                        showNewNoteDialog = false
                    },
                    enabled = noteTitle.isNotBlank() && noteBody.isNotBlank(),
                    modifier = Modifier.testTag("save_note_dialog_button"),
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Save Note")
                }
            },
            dismissButton = {
                TextButton(onClick = { showNewNoteDialog = false }) {
                    Text("Cancel")
                }
            },
        )
    }

    if (showPassphraseSetupDialog) {
        var pass1 by remember { mutableStateOf("") }
        var pass2 by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showPassphraseSetupDialog = false },
            title = { Text("Set PBKDF2 Workspace Lock") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Hashed locally with PBKDF2WithHmacSHA256 (120,000 iterations + 16-byte random salt).",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    OutlinedTextField(
                        value = pass1,
                        onValueChange = { pass1 = it },
                        label = { Text("Passphrase (min 6 chars)") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = pass2,
                        onValueChange = { pass2 = it },
                        label = { Text("Confirm Passphrase") },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        viewModel.setWorkspacePassphrase(pass1)
                        showPassphraseSetupDialog = false
                    },
                    enabled = pass1.length >= 6 && pass1 == pass2,
                ) {
                    Text("Enable Lock")
                }
            },
            dismissButton = {
                TextButton(onClick = { showPassphraseSetupDialog = false }) {
                    Text("Cancel")
                }
            },
        )
    }
}

@Composable
private fun SavedCaseCard(
    savedCase: SavedCase,
    onVerify: () -> Unit,
    onArchive: () -> Unit,
    onDelete: () -> Unit,
    onOpenBrowser: () -> Unit,
) {
    val status = CaseStatus.fromRaw(savedCase.status)
    val source = RegistrySource.fromRaw(savedCase.source)
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.medium),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${source.label} • ${status.label}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
                Row {
                    if (status == CaseStatus.ACTIVE) {
                        IconButton(onClick = onVerify) {
                            Icon(Icons.Filled.Verified, contentDescription = "Mark Verified")
                        }
                    }
                    if (status != CaseStatus.ARCHIVED) {
                        IconButton(onClick = onArchive) {
                            Icon(Icons.Filled.Archive, contentDescription = "Archive (Terminal Lock)")
                        }
                    }
                    IconButton(onClick = onOpenBrowser) {
                        Icon(Icons.Filled.OpenInBrowser, contentDescription = "Open Official URL")
                    }
                    IconButton(onClick = onDelete) {
                        Icon(Icons.Filled.Delete, contentDescription = "Delete Case")
                    }
                }
            }
            Text(savedCase.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(savedCase.jurisdiction, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun CaseNoteCard(
    note: CaseNote,
    onDelete: () -> Unit,
) {
    val cls = NoteClassification.fromRaw(note.classification)
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.medium),
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = RoundedCornerShape(6.dp),
                ) {
                    Text(
                        text = cls.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Filled.Delete, contentDescription = "Delete Note")
                }
            }
            Text(note.title, style = MaterialTheme.typography.titleMedium)
            Text(note.content, style = MaterialTheme.typography.bodySmall)
            Text(
                text = "SHA-256: ${note.integrityDigest.take(24)}...",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

@Composable
private fun AuditEntryCard(entry: AuditLogEntry) {
    val action = AuditActionType.fromRaw(entry.actionType)
    val timeText = remember(entry.createdAt) {
        entry.createdAt?.toDate()?.let {
            SimpleDateFormat("MMM dd HH:mm:ss", Locale.US).format(it)
        } ?: "Pending"
    }
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, MaterialTheme.colorScheme.outline, MaterialTheme.shapes.small),
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Filled.CheckCircle,
                        contentDescription = "Compliance Verified",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(action.label, style = MaterialTheme.typography.labelLarge)
                }
                Text(timeText, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(entry.detail, style = MaterialTheme.typography.bodySmall)
            Text(
                text = "Chain: ${entry.sha256Chain.take(28)}...",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun ErrorBanner(message: String) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        shape = MaterialTheme.shapes.small,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onErrorContainer,
            modifier = Modifier.padding(10.dp),
        )
    }
}
