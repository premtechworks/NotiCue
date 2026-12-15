package dev.premtechworks.noticue.core.crypto

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.File
import java.security.KeyStore
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Field-level encryption contract for sensitive notification fields (SPEC.md PR-02, PR-03, Stage 2).
 * Uses pure-JVM AES-256-GCM with an Android Keystore key at runtime and zero native binaries.
 */
interface FieldCipher {
    fun encrypt(plaintext: String?): String?
    fun decrypt(ciphertext: String?): String?
    fun resetKey()

    /**
     * Returns true when [ciphertext] uses a legacy format (e.g. direct-Keystore "v1:") that can
     * be transparently re-encrypted to the faster envelope format ("v2:") in the background.
     */
    fun needsMigration(ciphertext: String?): Boolean = false
}

/**
 * AES-256-GCM field cipher producing versioned Base64 envelopes: "v1:<base64(12B_iv || ciphertext || 16B_tag)>".
 *
 * Uses [java.util.Base64] (available on API 26+ and JVM) so unit tests run directly on JVM.
 */
class AesGcmFieldCipher(
    private val keyProvider: () -> SecretKey,
    private val onResetKey: () -> Unit = {},
) : FieldCipher {

    override fun encrypt(plaintext: String?): String? {
        if (plaintext == null) return null
        val cipher = Cipher.getInstance(TRANSFORMATION)
        // Android Keystore requires provider-generated random IV when randomized encryption is enabled.
        cipher.init(Cipher.ENCRYPT_MODE, keyProvider())
        val iv = cipher.iv
        require(iv != null && iv.size == IV_LENGTH_BYTES) {
            "Unexpected GCM IV length"
        }
        val encrypted = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        val combined = ByteArray(iv.size + encrypted.size)
        System.arraycopy(iv, 0, combined, 0, iv.size)
        System.arraycopy(encrypted, 0, combined, iv.size, encrypted.size)
        return VERSION_PREFIX + Base64.getEncoder().encodeToString(combined)
    }

    override fun decrypt(ciphertext: String?): String? {
        if (ciphertext == null) return null
        require(ciphertext.startsWith(VERSION_PREFIX)) {
            "Unsupported ciphertext format"
        }
        val combined = Base64.getDecoder().decode(ciphertext.removePrefix(VERSION_PREFIX))
        require(combined.size >= IV_LENGTH_BYTES + TAG_LENGTH_BYTES) {
            "Truncated ciphertext payload"
        }
        val iv = combined.copyOfRange(0, IV_LENGTH_BYTES)
        val payload = combined.copyOfRange(IV_LENGTH_BYTES, combined.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, keyProvider(), GCMParameterSpec(TAG_LENGTH_BITS, iv))
        val plainBytes = cipher.doFinal(payload)
        return String(plainBytes, Charsets.UTF_8)
    }

    override fun resetKey() {
        onResetKey()
    }

    companion object {
        internal const val TRANSFORMATION = "AES/GCM/NoPadding"
        internal const val VERSION_PREFIX = "v1:"
        internal const val IV_LENGTH_BYTES = 12
        internal const val TAG_LENGTH_BITS = 128
        internal const val TAG_LENGTH_BYTES = TAG_LENGTH_BITS / 8
    }
}

/**
 * Storage contract for the Keystore-wrapped 256-bit Data Encryption Key (DESIGN.md §9).
 * Stored exclusively in app-private [noBackupFilesDir] at runtime; injectable in JVM unit tests.
 */
interface WrappedDekStorage {
    fun readWrappedDek(): String?
    fun writeWrappedDek(wrapped: String)
    fun deleteWrappedDek()
}

/**
 * Atomic file-backed storage for the Keystore-wrapped DEK blob inside [directory] (`noBackupFilesDir`).
 */
class FileWrappedDekStorage(
    private val directory: File,
    private val fileName: String = DEFAULT_FILE_NAME,
) : WrappedDekStorage {

    private val targetFile: File
        get() = File(directory, fileName)

    @Synchronized
    override fun readWrappedDek(): String? {
        val file = targetFile
        if (!file.exists()) return null
        return file.readText(Charsets.UTF_8).trim().takeIf { it.isNotEmpty() }
    }

    @Synchronized
    override fun writeWrappedDek(wrapped: String) {
        if (!directory.exists()) {
            directory.mkdirs()
        }
        val tmp = File(directory, "$fileName.tmp")
        tmp.writeText(wrapped, Charsets.UTF_8)
        if (!tmp.renameTo(targetFile)) {
            targetFile.writeText(wrapped, Charsets.UTF_8)
            tmp.delete()
        }
    }

    @Synchronized
    override fun deleteWrappedDek() {
        runCatching { targetFile.delete() }
        runCatching { File(directory, "$fileName.tmp").delete() }
    }

    companion object {
        const val DEFAULT_FILE_NAME = "noticue_dek_v2.key"
    }
}

/**
 * High-speed Android Keystore-backed envelope cipher (DESIGN.md §9, SPEC.md PR-02, PR-03).
 *
 * Hierarchy:
 * 1. A random 256-bit AES Data Encryption Key (DEK) is generated once via [SecureRandom], wrapped
 *    with the non-exportable AndroidKeyStore AES-256-GCM Key Encryption Key (KEK), and persisted
 *    as an authenticated ciphertext blob in `noBackupFilesDir`.
 * 2. On cold start the DEK is unwrapped via a single Keystore IPC (~5 ms) and held in memory as a
 *    standard [SecretKeySpec]. Subsequent field-level AES-256-GCM encrypt/decrypt calls run purely
 *    in-process (~0.005 ms per field), eliminating the 5–10 s hardware IPC stall across hundreds of rows.
 * 3. Backwards-compatible: transparently decrypts legacy direct-Keystore `"v1:"` envelopes while
 *    writing all new fields in `"v2:"` envelope format.
 */
class EnvelopeFieldCipher(
    private val kekProvider: () -> SecretKey,
    private val wrappedDekStorage: WrappedDekStorage,
    private val onResetKek: () -> Unit = {},
) : FieldCipher {

    private val secureRandom = SecureRandom()
    private val legacyCipher = AesGcmFieldCipher(
        keyProvider = kekProvider,
        onResetKey = onResetKek,
    )

    @Volatile
    private var cachedDek: SecretKey? = null

    override fun encrypt(plaintext: String?): String? {
        if (plaintext == null) return null
        val dek = getOrCreateDek()
        val iv = ByteArray(IV_LENGTH_BYTES)
        secureRandom.nextBytes(iv)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, dek, GCMParameterSpec(TAG_LENGTH_BITS, iv))
        val encrypted = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        val combined = ByteArray(iv.size + encrypted.size)
        System.arraycopy(iv, 0, combined, 0, iv.size)
        System.arraycopy(encrypted, 0, combined, iv.size, encrypted.size)
        return V2_PREFIX + Base64.getEncoder().encodeToString(combined)
    }

    override fun decrypt(ciphertext: String?): String? {
        if (ciphertext == null) return null
        return when {
            ciphertext.startsWith(V2_PREFIX) -> decryptWithDek(ciphertext)
            ciphertext.startsWith(AesGcmFieldCipher.VERSION_PREFIX) -> legacyCipher.decrypt(ciphertext)
            else -> throw IllegalArgumentException("Unsupported ciphertext format")
        }
    }

    override fun needsMigration(ciphertext: String?): Boolean {
        return ciphertext != null && ciphertext.startsWith(AesGcmFieldCipher.VERSION_PREFIX)
    }

    @Synchronized
    override fun resetKey() {
        cachedDek = null
        wrappedDekStorage.deleteWrappedDek()
        onResetKek()
    }

    private fun decryptWithDek(ciphertext: String): String {
        val combined = Base64.getDecoder().decode(ciphertext.removePrefix(V2_PREFIX))
        require(combined.size >= IV_LENGTH_BYTES + TAG_LENGTH_BYTES) {
            "Truncated ciphertext payload"
        }
        val iv = combined.copyOfRange(0, IV_LENGTH_BYTES)
        val payload = combined.copyOfRange(IV_LENGTH_BYTES, combined.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateDek(), GCMParameterSpec(TAG_LENGTH_BITS, iv))
        val plainBytes = cipher.doFinal(payload)
        return String(plainBytes, Charsets.UTF_8)
    }

    private fun getOrCreateDek(): SecretKey {
        cachedDek?.let { return it }
        synchronized(this) {
            cachedDek?.let { return it }

            val existingWrapped = wrappedDekStorage.readWrappedDek()
            val resolvedDek = if (existingWrapped != null) {
                unwrapDek(existingWrapped)
            } else {
                val rawDek = ByteArray(DEK_LENGTH_BYTES)
                secureRandom.nextBytes(rawDek)
                val wrapped = wrapDek(rawDek)
                wrappedDekStorage.writeWrappedDek(wrapped)
                val key = SecretKeySpec(rawDek, AES_ALGORITHM)
                rawDek.fill(0)
                key
            }

            cachedDek = resolvedDek
            return resolvedDek
        }
    }

    private fun wrapDek(rawDek: ByteArray): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        // Android Keystore requires provider-generated IV when randomized encryption is enabled.
        cipher.init(Cipher.ENCRYPT_MODE, kekProvider())
        val iv = cipher.iv
        require(iv != null && iv.size == IV_LENGTH_BYTES) {
            "Unexpected GCM IV length while wrapping DEK"
        }
        val encrypted = cipher.doFinal(rawDek)
        val combined = ByteArray(iv.size + encrypted.size)
        System.arraycopy(iv, 0, combined, 0, iv.size)
        System.arraycopy(encrypted, 0, combined, iv.size, encrypted.size)
        return WRAPPED_DEK_PREFIX + Base64.getEncoder().encodeToString(combined)
    }

    private fun unwrapDek(wrapped: String): SecretKey {
        require(wrapped.startsWith(WRAPPED_DEK_PREFIX)) {
            "Unsupported wrapped DEK format"
        }
        val combined = Base64.getDecoder().decode(wrapped.removePrefix(WRAPPED_DEK_PREFIX))
        require(combined.size >= IV_LENGTH_BYTES + DEK_LENGTH_BYTES + TAG_LENGTH_BYTES) {
            "Truncated wrapped DEK payload"
        }
        val iv = combined.copyOfRange(0, IV_LENGTH_BYTES)
        val payload = combined.copyOfRange(IV_LENGTH_BYTES, combined.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, kekProvider(), GCMParameterSpec(TAG_LENGTH_BITS, iv))
        val rawDek = cipher.doFinal(payload)
        require(rawDek.size == DEK_LENGTH_BYTES) {
            "Unexpected unwrapped DEK size"
        }
        val key = SecretKeySpec(rawDek, AES_ALGORITHM)
        rawDek.fill(0)
        return key
    }

    companion object {
        private const val AES_ALGORITHM = "AES"
        private const val TRANSFORMATION = AesGcmFieldCipher.TRANSFORMATION
        private const val IV_LENGTH_BYTES = AesGcmFieldCipher.IV_LENGTH_BYTES
        private const val TAG_LENGTH_BITS = AesGcmFieldCipher.TAG_LENGTH_BITS
        private const val TAG_LENGTH_BYTES = AesGcmFieldCipher.TAG_LENGTH_BYTES
        private const val DEK_LENGTH_BYTES = 32
        internal const val V2_PREFIX = "v2:"
        internal const val WRAPPED_DEK_PREFIX = "kw1:"
    }
}

/**
 * Manages a non-exportable AES-256-GCM key inside AndroidKeyStore (SPEC.md PR-03, DESIGN.md §9).
 *
 * Caches the loaded [SecretKey] handle in memory so repeated lookups do not repeat KeyStore Binder IPC.
 * Trade-off (DESIGN.md §9): setUserAuthenticationRequired(false) is required so the background
 * NotificationListenerService can encrypt incoming notifications while the device is locked.
 */
class AndroidKeystoreKeyProvider(
    private val keyAlias: String = DEFAULT_KEY_ALIAS,
) {
    @Volatile
    private var cachedKey: SecretKey? = null

    fun getOrCreateSecretKey(): SecretKey {
        cachedKey?.let { return it }
        synchronized(this) {
            cachedKey?.let { return it }

            val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            val existing = keyStore.getKey(keyAlias, null) as? SecretKey
            if (existing != null) {
                cachedKey = existing
                return existing
            }

            val keyGenerator = KeyGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_AES,
                ANDROID_KEYSTORE,
            )
            val spec = KeyGenParameterSpec.Builder(
                keyAlias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .setUserAuthenticationRequired(false)
                .build()

            keyGenerator.init(spec)
            val generated = keyGenerator.generateKey()
            cachedKey = generated
            return generated
        }
    }

    @Synchronized
    fun deleteKey() {
        cachedKey = null
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        if (keyStore.containsAlias(keyAlias)) {
            keyStore.deleteEntry(keyAlias)
        }
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val DEFAULT_KEY_ALIAS = "noticue_field_aes_key_v1"
    }
}
