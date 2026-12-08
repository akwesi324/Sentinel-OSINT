package com.example.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class RegistrySource(val label: String) {
    FBI_WANTED("FBI Wanted"),
    INTERPOL_RED("INTERPOL Red");

    companion object {
        fun fromRaw(raw: String?): RegistrySource =
            entries.firstOrNull { it.name == raw } ?: FBI_WANTED
    }
}

enum class CaseStatus(val label: String) {
    ACTIVE("Active"),
    VERIFIED("Verified"),
    ARCHIVED("Archived");

    companion object {
        fun fromRaw(raw: String?): CaseStatus =
            entries.firstOrNull { it.name == raw } ?: ACTIVE
    }
}

enum class NoteClassification(val label: String) {
    OSINT_LEAD("OSINT Lead"),
    LANDMARK_CUE("Landmark Cue"),
    COMPLIANCE_CHECK("Compliance Check"),
    GENERAL("General");

    companion object {
        fun fromRaw(raw: String?): NoteClassification =
            entries.firstOrNull { it.name == raw } ?: GENERAL
    }
}

enum class AuditActionType(val label: String) {
    REGISTRY_SEARCH("Registry Search"),
    CASE_SAVED("Case Saved"),
    AI_LANDMARK_ANALYSIS("AI Landmark Analysis"),
    AI_TEXT_ANALYSIS("AI Text Analysis"),
    BROWSER_NAVIGATION("Browser Navigation"),
    TOR_HANDOFF("Tor / Orbot Handoff"),
    NOTE_CREATED("Case Note Logged"),
    SECURITY_CHECK("Security Check");

    companion object {
        fun fromRaw(raw: String?): AuditActionType =
            entries.firstOrNull { it.name == raw } ?: SECURITY_CHECK
    }
}

@Keep
@IgnoreExtraProperties
data class SavedCase(
    @DocumentId val id: String = "",
    val userId: String = "",
    val source: String = RegistrySource.FBI_WANTED.name,
    val externalRef: String = "",
    val title: String = "",
    val subtitle: String = "",
    val jurisdiction: String = "",
    val officialUrl: String = "",
    val thumbnailUrl: String = "",
    val summary: String = "",
    val status: String = CaseStatus.ACTIVE.name,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class CaseNote(
    @DocumentId val id: String = "",
    val userId: String = "",
    val caseRef: String = "GENERAL",
    val title: String = "",
    val content: String = "",
    val classification: String = NoteClassification.GENERAL.name,
    val integrityDigest: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null,
)

@Keep
@IgnoreExtraProperties
data class AuditLogEntry(
    @DocumentId val id: String = "",
    val userId: String = "",
    val actionType: String = AuditActionType.SECURITY_CHECK.name,
    val detail: String = "",
    val complianceVerified: Boolean = true,
    val sha256Chain: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
)
