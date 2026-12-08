package com.example.ui.viewmodel

import android.graphics.Bitmap
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.model.AuditActionType
import com.example.data.model.AuditLogEntry
import com.example.data.model.CaseNote
import com.example.data.model.CaseStatus
import com.example.data.model.NoteClassification
import com.example.data.model.RegistrySource
import com.example.data.model.SavedCase
import com.example.data.repository.GeminiIntelRepository
import com.example.data.repository.PublicNotice
import com.example.data.repository.PublicRegistryRepository
import com.example.data.repository.SecurityPreferencesRepository
import com.example.data.repository.StructuredIntelBrief
import com.example.data.repository.WorkspaceRepository
import com.example.security.CryptoIntegrity
import com.example.security.InputSanitizer
import com.example.security.SlidingWindowRateLimiter
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}

sealed interface AiStreamState {
    data object Idle : AiStreamState
    data object Loading : AiStreamState
    data class Streaming(val text: String) : AiStreamState
    data class Success(val text: String) : AiStreamState
    data class Error(val message: String) : AiStreamState
}

sealed interface BriefState {
    data object Idle : BriefState
    data object Loading : BriefState
    data class Success(val brief: StructuredIntelBrief) : BriefState
    data class Error(val message: String) : BriefState
}

data class RegistryFeedData(
    val totalCount: Int,
    val notices: List<PublicNotice>,
)

class SentinelViewModel(
    private val workspaceRepo: WorkspaceRepository,
    private val registryRepo: PublicRegistryRepository,
    private val geminiRepo: GeminiIntelRepository,
    private val securityPrefs: SecurityPreferencesRepository,
    private val currentUserId: String,
    private val rateLimiter: SlidingWindowRateLimiter = SlidingWindowRateLimiter(),
) : ViewModel() {

    companion object {
        private const val TAG = "SentinelVM"
        private const val STOP_TIMEOUT_MS = 5000L
    }

    // --- Workspace & Accountability Firestore Streams (Two-Tier Error Unwrapping) ---
    val savedCasesState: StateFlow<UiState<List<SavedCase>>> =
        workspaceRepo.observeSavedCases(currentUserId)
            .map<List<SavedCase>, UiState<List<SavedCase>>> { UiState.Success(it) }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val root = firestoreError ?: error
                Log.w(TAG, "Error observing saved cases", root)
                emit(UiState.Error(root.message ?: "Failed to load saved cases."))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
                initialValue = UiState.Loading,
            )

    val caseNotesState: StateFlow<UiState<List<CaseNote>>> =
        workspaceRepo.observeCaseNotes(currentUserId)
            .map<List<CaseNote>, UiState<List<CaseNote>>> { UiState.Success(it) }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val root = firestoreError ?: error
                Log.w(TAG, "Error observing case notes", root)
                emit(UiState.Error(root.message ?: "Failed to load case notes."))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
                initialValue = UiState.Loading,
            )

    val auditLogsState: StateFlow<UiState<List<AuditLogEntry>>> =
        workspaceRepo.observeAuditLogs(currentUserId)
            .map<List<AuditLogEntry>, UiState<List<AuditLogEntry>>> { UiState.Success(it) }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val root = firestoreError ?: error
                Log.w(TAG, "Error observing audit logs", root)
                emit(UiState.Error(root.message ?: "Failed to load audit logs."))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS),
                initialValue = UiState.Loading,
            )

    // --- Passphrase Lock (PBKDF2WithHmacSHA256) ---
    val hasPassphraseLock: StateFlow<Boolean> = securityPrefs.hasPassphraseLock
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), false)

    private val storedPassphraseHash: StateFlow<String?> = securityPrefs.storedPassphraseHash
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    private val _isWorkspaceUnlocked = MutableStateFlow(true)
    val isWorkspaceUnlocked: StateFlow<Boolean> = _isWorkspaceUnlocked.asStateFlow()

    // --- Public Registries State ---
    private val _selectedSource = MutableStateFlow(RegistrySource.FBI_WANTED)
    val selectedSource: StateFlow<RegistrySource> = _selectedSource.asStateFlow()

    private val _registryQuery = MutableStateFlow("")
    val registryQuery: StateFlow<String> = _registryQuery.asStateFlow()

    private val _noticesState = MutableStateFlow<UiState<RegistryFeedData>>(UiState.Loading)
    val noticesState: StateFlow<UiState<RegistryFeedData>> = _noticesState.asStateFlow()

    private val _registryRemainingQuota = MutableStateFlow(
        rateLimiter.remaining(SlidingWindowRateLimiter.BUCKET_REGISTRY)
    )
    val registryRemainingQuota: StateFlow<Int> = _registryRemainingQuota.asStateFlow()

    // --- AI Analyst State ---
    private val _landmarkStreamState = MutableStateFlow<AiStreamState>(AiStreamState.Idle)
    val landmarkStreamState: StateFlow<AiStreamState> = _landmarkStreamState.asStateFlow()

    private val _briefState = MutableStateFlow<BriefState>(BriefState.Idle)
    val briefState: StateFlow<BriefState> = _briefState.asStateFlow()

    private val _caseTextInput = MutableStateFlow("")
    val caseTextInput: StateFlow<String> = _caseTextInput.asStateFlow()

    private val _aiRemainingQuota = MutableStateFlow(
        rateLimiter.remaining(SlidingWindowRateLimiter.BUCKET_AI)
    )
    val aiRemainingQuota: StateFlow<Int> = _aiRemainingQuota.asStateFlow()

    // --- Hardened Browser State ---
    private val _browserUrl = MutableStateFlow("https://www.fbi.gov/wanted")
    val browserUrl: StateFlow<String> = _browserUrl.asStateFlow()

    private val _httpsOnlyEnabled = MutableStateFlow(true)
    val httpsOnlyEnabled: StateFlow<Boolean> = _httpsOnlyEnabled.asStateFlow()

    private val _jsEnabled = MutableStateFlow(false)
    val jsEnabled: StateFlow<Boolean> = _jsEnabled.asStateFlow()

    private val _trackerBlockingEnabled = MutableStateFlow(true)
    val trackerBlockingEnabled: StateFlow<Boolean> = _trackerBlockingEnabled.asStateFlow()

    private val _blockedTrackerCount = MutableStateFlow(0)
    val blockedTrackerCount: StateFlow<Int> = _blockedTrackerCount.asStateFlow()

    private val _browserSecurityNotice = MutableStateFlow<String?>(null)
    val browserSecurityNotice: StateFlow<String?> = _browserSecurityNotice.asStateFlow()

    private val _shredTrigger = MutableStateFlow(0)
    val shredTrigger: StateFlow<Int> = _shredTrigger.asStateFlow()

    // --- Global Snackbar Feedback ---
    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    init {
        viewModelScope.launch {
            storedPassphraseHash.collect { hash ->
                if (!hash.isNullOrBlank()) {
                    _isWorkspaceUnlocked.value = false
                }
            }
        }
        searchRegistries(initialLoad = true)
    }

    fun clearStatusMessage() {
        _statusMessage.value = null
    }

    fun updateRegistryQuery(raw: String) {
        _registryQuery.value = InputSanitizer.sanitizeText(raw, maxLength = 80, allowNewlines = false)
    }

    fun selectRegistrySource(source: RegistrySource) {
        if (_selectedSource.value != source) {
            _selectedSource.value = source
            searchRegistries()
        }
    }

    fun searchRegistries(initialLoad: Boolean = false) {
        val decision = rateLimiter.tryAcquire(SlidingWindowRateLimiter.BUCKET_REGISTRY)
        _registryRemainingQuota.value = decision.remainingRequests
        if (!decision.allowed) {
            _statusMessage.value = "Rate limit active: retry registry search in ${decision.retryAfterSeconds}s."
            return
        }

        val source = _selectedSource.value
        val query = _registryQuery.value
        viewModelScope.launch {
            _noticesState.value = UiState.Loading
            val result = when (source) {
                RegistrySource.FBI_WANTED -> registryRepo.fetchFbiNotices(query)
                RegistrySource.INTERPOL_RED -> registryRepo.fetchInterpolRedNotices(query)
            }
            result.onSuccess { (total, list) ->
                _noticesState.value = UiState.Success(RegistryFeedData(total, list))
                if (!initialLoad && query.isNotBlank()) {
                    workspaceRepo.appendAuditLog(
                        AuditActionType.REGISTRY_SEARCH,
                        "Queried ${source.label} for '$query' (${list.size} results)"
                    )
                }
            }.onFailure { err ->
                Log.e(TAG, "Registry fetch failed", err)
                _noticesState.value = UiState.Error(
                    err.localizedMessage ?: "Unable to reach official ${source.label} API."
                )
            }
        }
    }

    fun saveNoticeToWorkspace(notice: PublicNotice) {
        val decision = rateLimiter.tryAcquire(SlidingWindowRateLimiter.BUCKET_WORKSPACE)
        if (!decision.allowed) {
            _statusMessage.value = "Rate limit active: wait ${decision.retryAfterSeconds}s."
            return
        }
        viewModelScope.launch {
            workspaceRepo.saveCase(
                source = notice.source,
                externalRef = notice.id,
                title = notice.title,
                subtitle = notice.subtitle,
                jurisdiction = notice.jurisdiction,
                officialUrl = notice.officialUrl,
                thumbnailUrl = notice.thumbnailUrl,
                summary = notice.summary,
            ).onSuccess {
                _statusMessage.value = "Saved '${notice.title}' to Case Workspace."
            }.onFailure { err ->
                _statusMessage.value = err.localizedMessage ?: "Failed to save case."
            }
        }
    }

    fun updateCaseStatus(caseId: String, status: CaseStatus) {
        viewModelScope.launch {
            workspaceRepo.updateCaseStatus(caseId, status)
                .onSuccess {
                    _statusMessage.value = "Case marked ${status.label}."
                }
                .onFailure { err ->
                    _statusMessage.value = err.localizedMessage ?: "Could not update case status."
                }
        }
    }

    fun deleteSavedCase(caseId: String) {
        viewModelScope.launch {
            workspaceRepo.deleteSavedCase(caseId)
                .onSuccess { _statusMessage.value = "Case removed from workspace." }
                .onFailure { err -> _statusMessage.value = err.localizedMessage ?: "Delete failed." }
        }
    }

    fun createCaseNote(
        caseRef: String,
        title: String,
        content: String,
        classification: NoteClassification,
    ) {
        val decision = rateLimiter.tryAcquire(SlidingWindowRateLimiter.BUCKET_WORKSPACE)
        if (!decision.allowed) {
            _statusMessage.value = "Rate limit active: wait ${decision.retryAfterSeconds}s."
            return
        }
        viewModelScope.launch {
            workspaceRepo.createCaseNote(caseRef, title, content, classification)
                .onSuccess { _statusMessage.value = "Sanitized note saved with SHA-256 digest." }
                .onFailure { err -> _statusMessage.value = err.localizedMessage ?: "Failed to save note." }
        }
    }

    fun deleteCaseNote(noteId: String) {
        viewModelScope.launch {
            workspaceRepo.deleteCaseNote(noteId)
                .onSuccess { _statusMessage.value = "Case note deleted." }
                .onFailure { err -> _statusMessage.value = err.localizedMessage ?: "Failed to delete note." }
        }
    }

    // --- AI Analyst Actions ---
    fun updateCaseTextInput(raw: String) {
        _caseTextInput.value = InputSanitizer.sanitizeText(raw, maxLength = 2000)
    }

    fun analyzeLandmarkImage(bitmap: Bitmap, contextNotes: String) {
        val decision = rateLimiter.tryAcquire(SlidingWindowRateLimiter.BUCKET_AI)
        _aiRemainingQuota.value = decision.remainingRequests
        if (!decision.allowed) {
            _landmarkStreamState.value = AiStreamState.Error(
                "AI rate limit reached. Retry in ${decision.retryAfterSeconds}s."
            )
            return
        }

        viewModelScope.launch {
            _landmarkStreamState.value = AiStreamState.Loading
            try {
                var latestText = ""
                geminiRepo.streamLandmarkAnalysis(bitmap, contextNotes).collect { accumulated ->
                    latestText = accumulated
                    _landmarkStreamState.value = AiStreamState.Streaming(accumulated)
                }
                if (latestText.isNotBlank()) {
                    _landmarkStreamState.value = AiStreamState.Success(latestText)
                    workspaceRepo.appendAuditLog(
                        AuditActionType.AI_LANDMARK_ANALYSIS,
                        "Completed Gemini landmark & environmental cue analysis (${latestText.length} chars)"
                    )
                } else {
                    _landmarkStreamState.value = AiStreamState.Error("Empty response from AI model.")
                }
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Landmark analysis timed out", e)
                _landmarkStreamState.value = AiStreamState.Error("AI analysis timed out. Please try again.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Landmark analysis failed", e)
                _landmarkStreamState.value = AiStreamState.Error(
                    e.localizedMessage ?: "AI analysis failed."
                )
            }
        }
    }

    fun analyzeCaseText(subjectText: String = _caseTextInput.value) {
        val clean = InputSanitizer.sanitizeText(subjectText, maxLength = 2000)
        _caseTextInput.value = clean
        if (clean.isBlank()) {
            _briefState.value = BriefState.Error("Enter sanitized public notice text to analyze.")
            return
        }

        val decision = rateLimiter.tryAcquire(SlidingWindowRateLimiter.BUCKET_AI)
        _aiRemainingQuota.value = decision.remainingRequests
        if (!decision.allowed) {
            _briefState.value = BriefState.Error(
                "AI rate limit reached. Retry in ${decision.retryAfterSeconds}s."
            )
            return
        }

        viewModelScope.launch {
            _briefState.value = BriefState.Loading
            try {
                val brief = geminiRepo.generateStructuredBrief(clean)
                _briefState.value = BriefState.Success(brief)
                workspaceRepo.appendAuditLog(
                    AuditActionType.AI_TEXT_ANALYSIS,
                    "Generated structured OSINT brief (Confidence: ${brief.confidenceLevel})"
                )
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Structured brief timed out", e)
                _briefState.value = BriefState.Error("Structured brief timed out. Please try again.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Structured brief failed", e)
                _briefState.value = BriefState.Error(e.localizedMessage ?: "Failed to generate brief.")
            }
        }
    }

    // --- Hardened Browser Actions ---
    fun navigateInBrowser(rawUrl: String) {
        val trimmed = rawUrl.trim()
        if (trimmed.startsWith("javascript:", ignoreCase = true) ||
            trimmed.startsWith("data:", ignoreCase = true) ||
            trimmed.startsWith("file:", ignoreCase = true)
        ) {
            _browserSecurityNotice.value = "Blocked unsafe URI scheme (XSS/local-file protection)."
            return
        }
        val safeUrl = if (_httpsOnlyEnabled.value) {
            InputSanitizer.sanitizeHttpsUrl(trimmed)
        } else {
            val cleaned = InputSanitizer.sanitizeHttpsUrl(trimmed)
            cleaned
        }
        if (safeUrl.isEmpty()) {
            _browserSecurityNotice.value = "Invalid or non-HTTPS URL rejected."
            return
        }
        _browserSecurityNotice.value = null
        _browserUrl.value = safeUrl
        viewModelScope.launch {
            workspaceRepo.appendAuditLog(
                AuditActionType.BROWSER_NAVIGATION,
                "Navigated hardened browser to ${safeUrl.take(120)}"
            )
        }
    }

    fun setHttpsOnly(enabled: Boolean) {
        _httpsOnlyEnabled.value = enabled
    }

    fun setJavaScriptEnabled(enabled: Boolean) {
        _jsEnabled.value = enabled
    }

    fun setTrackerBlockingEnabled(enabled: Boolean) {
        _trackerBlockingEnabled.value = enabled
    }

    fun incrementBlockedTracker() {
        _blockedTrackerCount.value = _blockedTrackerCount.value + 1
    }

    fun reportBlockedUrl(reason: String) {
        _browserSecurityNotice.value = reason
    }

    fun shredBrowserSession() {
        _shredTrigger.value = _shredTrigger.value + 1
        _blockedTrackerCount.value = 0
        _browserSecurityNotice.value = "Session shredded: cookies, cache, form data & history cleared."
    }

    fun logTorHandoff(targetUrl: String) {
        val safeUrl = InputSanitizer.sanitizeHttpsUrl(targetUrl).ifEmpty { "https://check.torproject.org" }
        viewModelScope.launch {
            workspaceRepo.appendAuditLog(
                AuditActionType.TOR_HANDOFF,
                "Initiated Orbot/Tor external handoff for ${safeUrl.take(120)}"
            )
        }
    }

    // --- Passphrase Lock Actions (PBKDF2WithHmacSHA256) ---
    fun setWorkspacePassphrase(passphrase: String) {
        val clean = passphrase.trim()
        if (clean.length < 6) {
            _statusMessage.value = "Passphrase must be at least 6 characters."
            return
        }
        viewModelScope.launch {
            securityPrefs.setPassphrase(clean)
            _isWorkspaceUnlocked.value = true
            workspaceRepo.appendAuditLog(
                AuditActionType.SECURITY_CHECK,
                "Enabled PBKDF2WithHmacSHA256 workspace passphrase lock"
            )
            _statusMessage.value = "Workspace passphrase lock enabled (PBKDF2-SHA256)."
        }
    }

    fun lockWorkspaceNow() {
        if (hasPassphraseLock.value) {
            _isWorkspaceUnlocked.value = false
        }
    }

    fun unlockWorkspace(passphrase: String): Boolean {
        val stored = storedPassphraseHash.value ?: return true
        val ok = CryptoIntegrity.verifyPassphrasePbkdf2(passphrase.trim(), stored)
        if (ok) {
            _isWorkspaceUnlocked.value = true
            _statusMessage.value = "Workspace unlocked."
        } else {
            _statusMessage.value = "Incorrect passphrase."
        }
        return ok
    }

    fun removeWorkspacePassphrase() {
        viewModelScope.launch {
            securityPrefs.clearPassphrase()
            _isWorkspaceUnlocked.value = true
            _statusMessage.value = "Workspace passphrase lock removed."
        }
    }
}
