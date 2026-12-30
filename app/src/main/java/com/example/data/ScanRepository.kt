package com.example.data

import android.content.Context
import com.example.R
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

class ScanRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireUserId(): String {
        return auth.currentUser?.uid
            ?: throw IllegalStateException("Debes iniciar sesión con Google para acceder a tus documentos.")
    }

    private fun scansCollection(uid: String) =
        db.collection("users").document(uid).collection("scans")

    fun observeScans(userId: String): Flow<List<ScannedDocument>> = flow {
        require(userId.isNotBlank()) { "El identificador de usuario no puede estar vacío." }
        val path = "users/$userId/scans"
        emitAll(
            scansCollection(userId)
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.documents.mapNotNull { doc ->
                        doc.toObject(
                            ScannedDocument::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )
                    }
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

    suspend fun saveScan(document: ScannedDocument): Result<ScannedDocument> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/scans"
        return try {
            val uid = requireUserId()
            val docRef = scansCollection(uid).document()
            docPath = docRef.path

            val safeTitle = document.title.trim().ifBlank {
                "${document.parsedDocumentType.displayName} escaneada"
            }.take(120)
            val safeRequested = document.requestedFields.trim().take(1000)
            val safeSummary = document.summary.trim().take(2000)
            val safeFullText = document.fullText.take(50000)
            val safeFields = sanitizeFields(document.extractedFields)
            val safePageCount = document.pageCount.coerceIn(1L, 100L)

            val payload = mapOf(
                "userId" to uid,
                "title" to safeTitle,
                "documentType" to document.parsedDocumentType.name,
                "scriptMode" to document.parsedScriptMode.name,
                "extractionMode" to document.parsedExtractionMode.name,
                "requestedFields" to safeRequested,
                "summary" to safeSummary,
                "fullText" to safeFullText,
                "extractedFields" to safeFields,
                "confidenceLabel" to document.parsedConfidence.name,
                "sourceType" to document.parsedSourceType.name,
                "pageCount" to safePageCount,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()

            Result.success(
                document.copy(
                    id = docRef.id,
                    userId = uid,
                    title = safeTitle,
                    documentType = document.parsedDocumentType.name,
                    scriptMode = document.parsedScriptMode.name,
                    extractionMode = document.parsedExtractionMode.name,
                    requestedFields = safeRequested,
                    summary = safeSummary,
                    fullText = safeFullText,
                    extractedFields = safeFields,
                    confidenceLabel = document.parsedConfidence.name,
                    sourceType = document.parsedSourceType.name,
                    pageCount = safePageCount
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun updateScan(
        scanId: String,
        title: String,
        documentType: DocumentType,
        summary: String,
        fullText: String,
        extractedFields: Map<String, String>
    ): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/scans/$scanId"
        return try {
            val uid = requireUserId()
            require(scanId.isNotBlank()) { "El ID del documento no puede estar vacío." }
            val docRef = scansCollection(uid).document(scanId)
            docPath = docRef.path

            val safeTitle = title.trim().ifBlank { documentType.displayName }.take(120)
            val safeSummary = summary.trim().take(2000)
            val safeFullText = fullText.take(50000)
            val safeFields = sanitizeFields(extractedFields)

            docRef.update(
                mapOf(
                    "title" to safeTitle,
                    "documentType" to documentType.name,
                    "summary" to safeSummary,
                    "fullText" to safeFullText,
                    "extractedFields" to safeFields,
                    "updatedAt" to FieldValue.serverTimestamp()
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

    suspend fun deleteScan(scanId: String): Result<Unit> {
        var docPath = "users/${auth.currentUser?.uid ?: "unauthenticated"}/scans/$scanId"
        return try {
            val uid = requireUserId()
            require(scanId.isNotBlank()) { "El ID del documento no puede estar vacío." }
            val docRef = scansCollection(uid).document(scanId)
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

    private fun sanitizeFields(raw: Map<String, String>): Map<String, String> {
        val cleaned = LinkedHashMap<String, String>()
        for ((k, v) in raw) {
            val key = k.trim().take(80)
            if (key.isEmpty()) continue
            cleaned[key] = v.trim().take(2000)
            if (cleaned.size >= 100) break
        }
        return cleaned
    }
}
