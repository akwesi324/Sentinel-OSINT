package com.example.data.repository

import com.example.data.model.AuditActionType
import com.example.data.model.AuditLogEntry
import com.example.data.model.CaseNote
import com.example.data.model.CaseStatus
import com.example.data.model.NoteClassification
import com.example.data.model.RegistrySource
import com.example.data.model.SavedCase
import com.example.security.CryptoIntegrity
import com.example.security.InputSanitizer
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class WorkspaceRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth,
) {
    private fun requireUserId(): String =
        auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing workspace.")

    fun observeSavedCases(userId: String): Flow<List<SavedCase>> = flow {
        val path = "users/$userId/savedCases"
        emitAll(
            db.collection("users").document(userId).collection("savedCases")
                .orderBy("updatedAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        SavedCase::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeCaseNotes(userId: String): Flow<List<CaseNote>> = flow {
        val path = "users/$userId/caseNotes"
        emitAll(
            db.collection("users").document(userId).collection("caseNotes")
                .orderBy("updatedAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        CaseNote::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeAuditLogs(userId: String): Flow<List<AuditLogEntry>> = flow {
        val path = "users/$userId/auditLogs"
        emitAll(
            db.collection("users").document(userId).collection("auditLogs")
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .limit(50)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        AuditLogEntry::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun saveCase(
        source: RegistrySource,
        externalRef: String,
        title: String,
        subtitle: String,
        jurisdiction: String,
        officialUrl: String,
        thumbnailUrl: String,
        summary: String,
    ): Result<String> {
        var docPath = "users/unauthenticated/savedCases"
        return try {
            val uid = requireUserId()
            val docId = InputSanitizer.sanitizeDocumentId("${source.name.lowercase()}_$externalRef")
            val docRef = db.collection("users").document(uid).collection("savedCases").document(docId)
            docPath = docRef.path

            val safeTitle = InputSanitizer.sanitizeText(title, maxLength = 200, allowNewlines = false)
                .ifEmpty { "Public Notice" }
            val safeRef = InputSanitizer.sanitizeText(externalRef, maxLength = 128, allowNewlines = false)
                .ifEmpty { docId }

            val payload = mapOf(
                "userId" to uid,
                "source" to source.name,
                "externalRef" to safeRef,
                "title" to safeTitle,
                "subtitle" to InputSanitizer.sanitizeText(subtitle, maxLength = 300, allowNewlines = false),
                "jurisdiction" to InputSanitizer.sanitizeText(jurisdiction, maxLength = 120, allowNewlines = false),
                "officialUrl" to InputSanitizer.sanitizeHttpsUrl(officialUrl),
                "thumbnailUrl" to InputSanitizer.sanitizeHttpsUrl(thumbnailUrl),
                "summary" to InputSanitizer.sanitizeText(summary, maxLength = 2000),
                "status" to CaseStatus.ACTIVE.name,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
            )
            docRef.set(payload).await()
            appendAuditLog(
                AuditActionType.CASE_SAVED,
                "Saved ${source.label} notice: $safeTitle"
            )
            Result.success(docId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateCaseStatus(caseId: String, newStatus: CaseStatus): Result<Unit> {
        var docPath = "users/unauthenticated/savedCases/$caseId"
        return try {
            val uid = requireUserId()
            val safeId = InputSanitizer.sanitizeDocumentId(caseId)
            val docRef = db.collection("users").document(uid).collection("savedCases").document(safeId)
            docPath = docRef.path
            docRef.update(
                mapOf(
                    "status" to newStatus.name,
                    "updatedAt" to FieldValue.serverTimestamp(),
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteSavedCase(caseId: String): Result<Unit> {
        var docPath = "users/unauthenticated/savedCases/$caseId"
        return try {
            val uid = requireUserId()
            val safeId = InputSanitizer.sanitizeDocumentId(caseId)
            val docRef = db.collection("users").document(uid).collection("savedCases").document(safeId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    suspend fun createCaseNote(
        caseRef: String,
        title: String,
        content: String,
        classification: NoteClassification,
    ): Result<Unit> {
        var docPath = "users/unauthenticated/caseNotes"
        return try {
            val uid = requireUserId()
            val safeTitle = InputSanitizer.sanitizeText(title, maxLength = 120, allowNewlines = false)
            val safeContent = InputSanitizer.sanitizeText(content, maxLength = 4000)
            require(safeTitle.isNotBlank()) { "Note title cannot be empty after sanitization." }
            require(safeContent.isNotBlank()) { "Note content cannot be empty after sanitization." }

            val safeCaseRef = InputSanitizer.sanitizeText(caseRef, maxLength = 128, allowNewlines = false)
                .ifEmpty { "GENERAL" }
            val digest = CryptoIntegrity.sha256Hex("$uid|$safeCaseRef|$safeTitle|$safeContent")

            val docRef = db.collection("users").document(uid).collection("caseNotes").document()
            docPath = docRef.path

            val payload = mapOf(
                "userId" to uid,
                "caseRef" to safeCaseRef,
                "title" to safeTitle,
                "content" to safeContent,
                "classification" to classification.name,
                "integrityDigest" to digest,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp(),
            )
            docRef.set(payload).await()
            appendAuditLog(
                AuditActionType.NOTE_CREATED,
                "Created ${classification.label} note: $safeTitle (sha256:${digest.take(10)}...)"
            )
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteCaseNote(noteId: String): Result<Unit> {
        var docPath = "users/unauthenticated/caseNotes/$noteId"
        return try {
            val uid = requireUserId()
            val safeId = InputSanitizer.sanitizeDocumentId(noteId)
            val docRef = db.collection("users").document(uid).collection("caseNotes").document(safeId)
            docPath = docRef.path
            docRef.delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    suspend fun appendAuditLog(actionType: AuditActionType, detail: String): Result<Unit> {
        var docPath = "users/unauthenticated/auditLogs"
        return try {
            val uid = auth.currentUser?.uid ?: return Result.success(Unit)
            val safeDetail = InputSanitizer.sanitizeText(detail, maxLength = 500, allowNewlines = false)
                .ifEmpty { actionType.label }
            val chainHash = CryptoIntegrity.sha256Hex("$uid|${actionType.name}|$safeDetail|${System.currentTimeMillis()}")
            val docRef = db.collection("users").document(uid).collection("auditLogs").document()
            docPath = docRef.path
            val payload = mapOf(
                "userId" to uid,
                "actionType" to actionType.name,
                "detail" to safeDetail,
                "complianceVerified" to true,
                "sha256Chain" to chainHash,
                "createdAt" to FieldValue.serverTimestamp(),
            )
            docRef.set(payload).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }
}
