package com.example.security

import android.content.Context
import android.net.Uri
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

private val Context.vaultKeyStorePrefs: DataStore<Preferences> by preferencesDataStore(name = "carevault_key_store")

data class CiphertextBundle(
    val ciphertextBase64: String,
    val ivBase64: String
)

data class VaultFileResult(
    val localVaultFileId: String,
    val sha256Hex: String,
    val sizeBytes: Long
)

data class VaultBootstrapMaterial(
    val saltBase64: String,
    val verifierCiphertext: String,
    val verifierIv: String,
    val keyFingerprint: String,
    val passphraseProtected: Boolean
)

/**
 * Real client-side AES-256-GCM end-to-end encryption engine.
 * - Uses Android Keystore hardware-backed master key to wrap per-user 256-bit DEK locally.
 * - Supports optional PBKDF2WithHmacSHA256 (120,000 iterations) recovery passphrase for multi-device unlock.
 * - Encrypts both clinical Firestore JSON payloads and binary local attachments (PDFs/images).
 */
class VaultCryptoManager(private val context: Context) {

    private val secureRandom = SecureRandom()

    @Volatile
    private var activeUserId: String? = null

    @Volatile
    private var activeDek: SecretKey? = null

    fun hasUnlockedKey(userId: String): Boolean = activeUserId == userId && activeDek != null

    fun clearSessionKey() {
        activeDek = null
        activeUserId = null
    }

    fun getActiveKeyFingerprint(): String? {
        val key = activeDek ?: return null
        return sha256Hex(key.encoded).take(16).uppercase()
    }

    /**
     * Loads or initializes a wrapped 256-bit AES data encryption key for [userId] using Android Keystore.
     */
    suspend fun ensureLocalDeviceKey(userId: String): VaultBootstrapMaterial = withContext(Dispatchers.IO) {
        val wrappedKeyPref = stringPreferencesKey("wrapped_dek_$userId")
        val wrappedIvPref = stringPreferencesKey("wrapped_iv_$userId")
        val saltPref = stringPreferencesKey("salt_$userId")

        val prefs = context.vaultKeyStorePrefs.data.first()
        val existingWrapped = prefs[wrappedKeyPref]
        val existingIv = prefs[wrappedIvPref]
        val existingSalt = prefs[saltPref]

        val dek: SecretKey
        val saltBase64: String

        if (!existingWrapped.isNullOrBlank() && !existingIv.isNullOrBlank() && !existingSalt.isNullOrBlank()) {
            dek = unwrapDekWithKeystore(existingWrapped, existingIv)
            saltBase64 = existingSalt
        } else {
            val rawDek = ByteArray(AES_KEY_BYTES).also { secureRandom.nextBytes(it) }
            val salt = ByteArray(SALT_BYTES).also { secureRandom.nextBytes(it) }
            saltBase64 = Base64.encodeToString(salt, Base64.NO_WRAP)
            dek = SecretKeySpec(rawDek, "AES")
            val wrapped = wrapDekWithKeystore(rawDek)
            context.vaultKeyStorePrefs.edit { editPrefs ->
                editPrefs[wrappedKeyPref] = wrapped.ciphertextBase64
                editPrefs[wrappedIvPref] = wrapped.ivBase64
                editPrefs[saltPref] = saltBase64
            }
        }

        activeUserId = userId
        activeDek = dek

        val verifier = encryptWithKey(dek, VERIFIER_PLAINTEXT.toByteArray(Charsets.UTF_8))
        VaultBootstrapMaterial(
            saltBase64 = saltBase64,
            verifierCiphertext = verifier.ciphertextBase64,
            verifierIv = verifier.ivBase64,
            keyFingerprint = sha256Hex(dek.encoded).take(16).uppercase(),
            passphraseProtected = false
        )
    }

    /**
     * Derives a 256-bit AES key from a user-chosen recovery passphrase using PBKDF2WithHmacSHA256
     * and caches the wrapped key in Android Keystore for offline access.
     */
    suspend fun setupPassphraseKey(userId: String, passphrase: String): VaultBootstrapMaterial =
        withContext(Dispatchers.IO) {
            require(passphrase.length >= 6) { "Passphrase must be at least 6 characters" }
            val salt = ByteArray(SALT_BYTES).also { secureRandom.nextBytes(it) }
            val saltBase64 = Base64.encodeToString(salt, Base64.NO_WRAP)
            val dek = deriveKeyFromPassphrase(passphrase, salt)

            storeWrappedDek(userId, dek, saltBase64)
            activeUserId = userId
            activeDek = dek

            val verifier = encryptWithKey(dek, VERIFIER_PLAINTEXT.toByteArray(Charsets.UTF_8))
            VaultBootstrapMaterial(
                saltBase64 = saltBase64,
                verifierCiphertext = verifier.ciphertextBase64,
                verifierIv = verifier.ivBase64,
                keyFingerprint = sha256Hex(dek.encoded).take(16).uppercase(),
                passphraseProtected = true
            )
        }

    /**
     * Attempts to unlock an existing passphrase-protected vault from another device or after clear-data.
     */
    suspend fun unlockWithPassphrase(
        userId: String,
        passphrase: String,
        saltBase64: String,
        verifierCiphertext: String,
        verifierIv: String
    ): Boolean = withContext(Dispatchers.IO) {
        try {
            val salt = Base64.decode(saltBase64, Base64.NO_WRAP)
            val candidateKey = deriveKeyFromPassphrase(passphrase, salt)
            val plainBytes = decryptWithKey(candidateKey, verifierCiphertext, verifierIv)
            if (String(plainBytes, Charsets.UTF_8) == VERIFIER_PLAINTEXT) {
                storeWrappedDek(userId, candidateKey, saltBase64)
                activeUserId = userId
                activeDek = candidateKey
                true
            } else {
                false
            }
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Checks if the locally cached DEK matches the remote verifier ciphertext.
     */
    suspend fun verifyActiveKeyAgainst(verifierCiphertext: String, verifierIv: String): Boolean =
        withContext(Dispatchers.IO) {
            val dek = activeDek ?: return@withContext false
            try {
                val plainBytes = decryptWithKey(dek, verifierCiphertext, verifierIv)
                String(plainBytes, Charsets.UTF_8) == VERIFIER_PLAINTEXT
            } catch (_: Exception) {
                false
            }
        }

    fun encryptText(plaintext: String): CiphertextBundle {
        val key = checkNotNull(activeDek) { "Vault encryption key is locked" }
        return encryptWithKey(key, plaintext.toByteArray(Charsets.UTF_8))
    }

    fun decryptText(ciphertextBase64: String, ivBase64: String): String {
        val key = checkNotNull(activeDek) { "Vault encryption key is locked" }
        val plainBytes = decryptWithKey(key, ciphertextBase64, ivBase64)
        return String(plainBytes, Charsets.UTF_8)
    }

    /**
     * Copies an imported PDF/image from ContentResolver URI, computes SHA-256,
     * encrypts with AES-256-GCM (12-byte IV prepended), and writes to app-private encrypted vault.
     */
    suspend fun encryptUriToVault(userId: String, sourceUri: Uri): VaultFileResult =
        withContext(Dispatchers.IO) {
            val key = checkNotNull(activeDek) { "Vault encryption key is locked" }
            val rawBytes = context.contentResolver.openInputStream(sourceUri)?.use { input ->
                val bytes = input.readBytes()
                require(bytes.size <= MAX_ATTACHMENT_BYTES) {
                    "Attachment exceeds 25 MB limit"
                }
                bytes
            } ?: throw IllegalStateException("Unable to read selected report file")

            val sha256 = sha256Hex(rawBytes)
            val iv = ByteArray(GCM_IV_BYTES).also { secureRandom.nextBytes(it) }
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            val encryptedBytes = cipher.doFinal(rawBytes)

            val fileId = UUID.randomUUID().toString().replace("-", "")
            val vaultDir = getUserVaultDir(userId)
            val targetFile = resolveConfinedFile(vaultDir, "$fileId.cvenc")
            targetFile.outputStream().use { out ->
                out.write(iv)
                out.write(encryptedBytes)
            }

            VaultFileResult(
                localVaultFileId = fileId,
                sha256Hex = sha256,
                sizeBytes = rawBytes.size.toLong()
            )
        }

    suspend fun decryptVaultFileToBytes(userId: String, localVaultFileId: String): ByteArray? =
        withContext(Dispatchers.IO) {
            val key = activeDek ?: return@withContext null
            val vaultDir = getUserVaultDir(userId)
            val file = resolveConfinedFile(vaultDir, "$localVaultFileId.cvenc")
            if (!file.exists()) return@withContext null

            val allBytes = file.readBytes()
            if (allBytes.size <= GCM_IV_BYTES) return@withContext null
            val iv = allBytes.copyOfRange(0, GCM_IV_BYTES)
            val ciphertext = allBytes.copyOfRange(GCM_IV_BYTES, allBytes.size)
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            cipher.doFinal(ciphertext)
        }

    /**
     * Decrypts a vault attachment to a sanitized temporary file inside `cacheDir/shared_exports/`
     * so FileProvider can grant read-only access to the user's chosen share target.
     */
    suspend fun decryptVaultFileToShareCache(
        userId: String,
        localVaultFileId: String,
        displayFileName: String
    ): File? = withContext(Dispatchers.IO) {
        val plainBytes = decryptVaultFileToBytes(userId, localVaultFileId) ?: return@withContext null
        val shareDir = File(context.cacheDir, "shared_exports").apply { mkdirs() }
        val safeName = sanitizeFileName(displayFileName)
        val outFile = resolveConfinedFile(shareDir, safeName)
        outFile.writeBytes(plainBytes)
        outFile
    }

    /**
     * Copies the encrypted `.cvenc` artifact to `cacheDir/shared_exports/` for sharing an encrypted backup.
     */
    suspend fun copyEncryptedVaultFileToShareCache(
        userId: String,
        localVaultFileId: String,
        displayFileName: String
    ): File? = withContext(Dispatchers.IO) {
        val vaultDir = getUserVaultDir(userId)
        val encryptedFile = resolveConfinedFile(vaultDir, "$localVaultFileId.cvenc")
        if (!encryptedFile.exists()) return@withContext null
        val shareDir = File(context.cacheDir, "shared_exports").apply { mkdirs() }
        val safeBase = sanitizeFileName(displayFileName).substringBeforeLast('.')
        val outFile = resolveConfinedFile(shareDir, "${safeBase}.cvenc")
        encryptedFile.copyTo(outFile, overwrite = true)
        outFile
    }

    suspend fun deleteVaultFile(userId: String, localVaultFileId: String) = withContext(Dispatchers.IO) {
        val vaultDir = getUserVaultDir(userId)
        val file = resolveConfinedFile(vaultDir, "$localVaultFileId.cvenc")
        if (file.exists()) file.delete()
    }

    suspend fun getLocalVaultStats(userId: String): Pair<Int, Long> = withContext(Dispatchers.IO) {
        val vaultDir = getUserVaultDir(userId)
        val files = vaultDir.listFiles()?.filter { it.isFile && it.name.endsWith(".cvenc") } ?: emptyList()
        Pair(files.size, files.sumOf { it.length() })
    }

    fun clearTemporaryShareCache() {
        val shareDir = File(context.cacheDir, "shared_exports")
        if (shareDir.exists() && shareDir.isDirectory) {
            shareDir.listFiles()?.forEach { it.delete() }
        }
    }

    private fun getUserVaultDir(userId: String): File {
        val safeUid = userId.replace(Regex("[^a-zA-Z0-9_\\-]"), "_")
        val baseDir = File(context.filesDir, "encrypted_vault").apply { mkdirs() }
        return resolveConfinedFile(baseDir, safeUid).apply { mkdirs() }
    }

    private fun resolveConfinedFile(baseDir: File, childName: String): File {
        val canonicalBase = baseDir.canonicalFile
        val resolved = File(canonicalBase, childName).canonicalFile
        require(resolved.path.startsWith(canonicalBase.path + File.separator)) {
            "Refusing path outside vault boundary"
        }
        return resolved
    }

    private fun sanitizeFileName(raw: String): String {
        val cleaned = raw.replace(Regex("[^a-zA-Z0-9._\\- ]"), "_").trim()
        return cleaned.ifBlank { "carevault_report.pdf" }.take(80)
    }

    private suspend fun storeWrappedDek(userId: String, dek: SecretKey, saltBase64: String) {
        val wrapped = wrapDekWithKeystore(dek.encoded)
        context.vaultKeyStorePrefs.edit { editPrefs ->
            editPrefs[stringPreferencesKey("wrapped_dek_$userId")] = wrapped.ciphertextBase64
            editPrefs[stringPreferencesKey("wrapped_iv_$userId")] = wrapped.ivBase64
            editPrefs[stringPreferencesKey("salt_$userId")] = saltBase64
        }
    }

    private fun deriveKeyFromPassphrase(passphrase: String, salt: ByteArray): SecretKey {
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, PBKDF2_ITERATIONS, AES_KEY_BYTES * 8)
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val derived = factory.generateSecret(spec).encoded
        return SecretKeySpec(derived, "AES")
    }

    private fun encryptWithKey(key: SecretKey, plainBytes: ByteArray): CiphertextBundle {
        val iv = ByteArray(GCM_IV_BYTES).also { secureRandom.nextBytes(it) }
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        val encrypted = cipher.doFinal(plainBytes)
        return CiphertextBundle(
            ciphertextBase64 = Base64.encodeToString(encrypted, Base64.NO_WRAP),
            ivBase64 = Base64.encodeToString(iv, Base64.NO_WRAP)
        )
    }

    private fun decryptWithKey(key: SecretKey, ciphertextBase64: String, ivBase64: String): ByteArray {
        val iv = Base64.decode(ivBase64, Base64.NO_WRAP)
        val ciphertext = Base64.decode(ciphertextBase64, Base64.NO_WRAP)
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        return cipher.doFinal(ciphertext)
    }

    private fun getOrCreateAndroidKeystoreMasterKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getEntry(MASTER_KEY_ALIAS, null) as? KeyStore.SecretKeyEntry
        if (existing != null) return existing.secretKey

        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            MASTER_KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    private fun wrapDekWithKeystore(rawDek: ByteArray): CiphertextBundle {
        val masterKey = getOrCreateAndroidKeystoreMasterKey()
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, masterKey)
        val iv = cipher.iv
        val encrypted = cipher.doFinal(rawDek)
        return CiphertextBundle(
            ciphertextBase64 = Base64.encodeToString(encrypted, Base64.NO_WRAP),
            ivBase64 = Base64.encodeToString(iv, Base64.NO_WRAP)
        )
    }

    private fun unwrapDekWithKeystore(wrappedBase64: String, ivBase64: String): SecretKey {
        val masterKey = getOrCreateAndroidKeystoreMasterKey()
        val iv = Base64.decode(ivBase64, Base64.NO_WRAP)
        val wrapped = Base64.decode(wrappedBase64, Base64.NO_WRAP)
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, masterKey, GCMParameterSpec(GCM_TAG_BITS, iv))
        val rawDek = cipher.doFinal(wrapped)
        return SecretKeySpec(rawDek, "AES")
    }

    private fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val MASTER_KEY_ALIAS = "carevault_master_key_v1"
        const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
        const val AES_KEY_BYTES = 32
        const val SALT_BYTES = 16
        const val GCM_IV_BYTES = 12
        const val GCM_TAG_BITS = 128
        const val PBKDF2_ITERATIONS = 120_000
        const val MAX_ATTACHMENT_BYTES = 25 * 1024 * 1024
        const val VERIFIER_PLAINTEXT = "CAREVAULT_E2EE_VERIFIER_V1"
    }
}
