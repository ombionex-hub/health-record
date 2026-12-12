package com.example.data

import android.content.Context
import android.util.Log
import com.example.R
import com.example.model.EncryptedHealthRecordDoc
import com.example.model.ImportSourceDoc
import com.example.model.ImportSourceType
import com.example.model.RecordCategory
import com.example.model.RecordSource
import com.example.model.VaultConfigDoc
import com.example.security.VaultBootstrapMaterial
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.FirebaseFirestoreSettings
import com.google.firebase.firestore.PersistentCacheSettings
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class CareVaultRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        createOfflineEnabledFirestore(context.applicationContext)
    )

    private fun requireUserId(expectedUserId: String? = null): String {
        val uid = auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing CareVault.")
        if (expectedUserId != null) {
            check(uid == expectedUserId) { "Signed-in user changed; refusing cross-user operation." }
        }
        return uid
    }

    fun observeRecords(userId: String): Flow<List<EncryptedHealthRecordDoc>> = flow {
        val uid = requireUserId(userId)
        val path = "users/$uid/records"
        emitAll(
            db.collection("users").document(uid).collection("records")
                .orderBy("recordDateMillis", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        EncryptedHealthRecordDoc::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeVaultConfig(userId: String): Flow<VaultConfigDoc?> = flow {
        val uid = requireUserId(userId)
        val path = "users/$uid/vaultConfig/primary"
        emitAll(
            db.collection("users").document(uid)
                .collection("vaultConfig").document("primary")
                .snapshots()
                .map { snapshot ->
                    if (snapshot.exists()) {
                        snapshot.toObject(
                            VaultConfigDoc::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )
                    } else null
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.GET, path)
                    }
                    throw error
                }
        )
    }

    fun observeImportSources(userId: String): Flow<List<ImportSourceDoc>> = flow {
        val uid = requireUserId(userId)
        val path = "users/$uid/importSources"
        emitAll(
            db.collection("users").document(uid).collection("importSources")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        ImportSourceDoc::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun getVaultConfigOnce(userId: String): Result<VaultConfigDoc?> {
        val path = "users/$userId/vaultConfig/primary"
        return try {
            val uid = requireUserId(userId)
            val snap = db.collection("users").document(uid)
                .collection("vaultConfig").document("primary")
                .get()
                .await()
            val config = if (snap.exists()) {
                snap.toObject(VaultConfigDoc::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            } else null
            Result.success(config)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, path)
            Result.failure(e)
        }
    }

    suspend fun saveVaultConfig(
        userId: String,
        material: VaultBootstrapMaterial,
        isUpdate: Boolean
    ): Result<Unit> {
        val path = "users/$userId/vaultConfig/primary"
        return try {
            val uid = requireUserId(userId)
            require(material.saltBase64.length in 16..128) { "Invalid salt length" }
            require(material.verifierCiphertext.length in 16..512) { "Invalid verifier length" }
            require(material.verifierIv.length in 12..64) { "Invalid IV length" }
            require(material.keyFingerprint.length in 8..64) { "Invalid fingerprint length" }

            val docRef = db.collection("users").document(uid)
                .collection("vaultConfig").document("primary")

            if (isUpdate) {
                docRef.update(
                    mapOf(
                        "saltBase64" to material.saltBase64,
                        "verifierCiphertext" to material.verifierCiphertext,
                        "verifierIv" to material.verifierIv,
                        "keyFingerprint" to material.keyFingerprint,
                        "passphraseProtected" to material.passphraseProtected,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                docRef.set(
                    mapOf(
                        "userId" to uid,
                        "keyAlgorithm" to "AES-256-GCM",
                        "kdfAlgorithm" to "PBKDF2WithHmacSHA256",
                        "saltBase64" to material.saltBase64,
                        "verifierCiphertext" to material.verifierCiphertext,
                        "verifierIv" to material.verifierIv,
                        "keyFingerprint" to material.keyFingerprint,
                        "passphraseProtected" to material.passphraseProtected,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, if (isUpdate) OperationType.UPDATE else OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun createEncryptedRecord(
        userId: String,
        category: RecordCategory,
        source: RecordSource,
        recordDateMillis: Long,
        encryptedPayload: String,
        iv: String,
        keyVersion: Int,
        hasAttachment: Boolean,
        pinned: Boolean,
        attachmentSha256: String?
    ): Result<String> {
        var path = "users/$userId/records"
        return try {
            val uid = requireUserId(userId)
            require(encryptedPayload.length in 16..65536) { "Encrypted payload out of bounds" }
            require(iv.length in 12..64) { "Invalid IV length" }
            val clampedDate = recordDateMillis.coerceIn(0L, 4102444800000L)

            val docRef = db.collection("users").document(uid).collection("records").document()
            path = docRef.path

            val rawMap = mutableMapOf<String, Any?>(
                "userId" to uid,
                "category" to category.name,
                "source" to source.name,
                "recordDateMillis" to clampedDate,
                "encryptedPayload" to encryptedPayload,
                "iv" to iv,
                "keyVersion" to keyVersion.coerceIn(1, 100),
                "hasAttachment" to hasAttachment,
                "pinned" to pinned,
                "attachmentSha256" to attachmentSha256?.takeIf { it.length in 16..128 },
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            @Suppress("UNCHECKED_CAST")
            val cleanPayload = rawMap.filterValues { it != null } as Map<String, Any>
            docRef.set(cleanPayload).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, path)
            Result.failure(e)
        }
    }

    suspend fun updateEncryptedRecord(
        userId: String,
        recordId: String,
        category: RecordCategory,
        source: RecordSource,
        recordDateMillis: Long,
        encryptedPayload: String,
        iv: String,
        keyVersion: Int,
        hasAttachment: Boolean,
        pinned: Boolean,
        attachmentSha256: String?
    ): Result<Unit> {
        val path = "users/$userId/records/$recordId"
        return try {
            val uid = requireUserId(userId)
            require(recordId.isNotBlank()) { "Record ID cannot be blank" }
            require(encryptedPayload.length in 16..65536) { "Encrypted payload out of bounds" }
            require(iv.length in 12..64) { "Invalid IV length" }

            val docRef = db.collection("users").document(uid)
                .collection("records").document(recordId)

            val rawMap = mutableMapOf<String, Any?>(
                "category" to category.name,
                "source" to source.name,
                "recordDateMillis" to recordDateMillis.coerceIn(0L, 4102444800000L),
                "encryptedPayload" to encryptedPayload,
                "iv" to iv,
                "keyVersion" to keyVersion.coerceIn(1, 100),
                "hasAttachment" to hasAttachment,
                "pinned" to pinned,
                "attachmentSha256" to attachmentSha256?.takeIf { it.length in 16..128 },
                "updatedAt" to FieldValue.serverTimestamp()
            )
            @Suppress("UNCHECKED_CAST")
            val cleanUpdate = rawMap.filterValues { it != null } as Map<String, Any>
            docRef.update(cleanUpdate).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun togglePinRecord(userId: String, recordId: String, pinned: Boolean): Result<Unit> {
        val path = "users/$userId/records/$recordId"
        return try {
            val uid = requireUserId(userId)
            require(recordId.isNotBlank()) { "Record ID cannot be blank" }
            db.collection("users").document(uid)
                .collection("records").document(recordId)
                .update(
                    mapOf(
                        "pinned" to pinned,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, path)
            Result.failure(e)
        }
    }

    suspend fun deleteRecord(userId: String, recordId: String): Result<Unit> {
        val path = "users/$userId/records/$recordId"
        return try {
            val uid = requireUserId(userId)
            require(recordId.isNotBlank()) { "Record ID cannot be blank" }
            db.collection("users").document(uid)
                .collection("records").document(recordId)
                .delete()
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, path)
            Result.failure(e)
        }
    }

    suspend fun recordImportSourceSync(
        userId: String,
        sourceType: ImportSourceType,
        label: String,
        addedCount: Int,
        existingCount: Long,
        existsAlready: Boolean
    ): Result<Unit> {
        val docId = "src_${sourceType.name.lowercase()}"
        val path = "users/$userId/importSources/$docId"
        return try {
            val uid = requireUserId(userId)
            val cleanLabel = label.trim().ifBlank { sourceType.displayName }.take(80)
            val totalCount = (existingCount + addedCount).coerceIn(0L, 100000L)
            val nowMillis = System.currentTimeMillis().coerceIn(0L, 4102444800000L)
            val docRef = db.collection("users").document(uid)
                .collection("importSources").document(docId)

            if (existsAlready) {
                docRef.update(
                    mapOf(
                        "label" to cleanLabel,
                        "permissionGranted" to true,
                        "recordsImportedCount" to totalCount,
                        "lastSyncedAtMillis" to nowMillis,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                docRef.set(
                    mapOf(
                        "userId" to uid,
                        "sourceType" to sourceType.name,
                        "label" to cleanLabel,
                        "permissionGranted" to true,
                        "recordsImportedCount" to totalCount,
                        "lastSyncedAtMillis" to nowMillis,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, path)
            Result.failure(e)
        }
    }

    companion object {
        private const val TAG = "CareVaultRepo"

        fun createOfflineEnabledFirestore(appContext: Context): FirebaseFirestore {
            val databaseId = appContext.getString(R.string.firestore_database_id)
            val firestore = FirebaseFirestore.getInstance(databaseId)
            try {
                val settings = FirebaseFirestoreSettings.Builder()
                    .setLocalCacheSettings(
                        PersistentCacheSettings.newBuilder()
                            .setSizeBytes(100L * 1024L * 1024L) // 100 MB offline encrypted record cache
                            .build()
                    )
                    .build()
                firestore.firestoreSettings = settings
            } catch (e: IllegalStateException) {
                // Already initialized with settings; safe to continue using active offline-capable instance
                Log.d(TAG, "Firestore settings already configured: ${e.message}")
            }
            return firestore
        }
    }
}
