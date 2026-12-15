package dev.premtechworks.noticue.core.crypto

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.security.GeneralSecurityException
import java.security.SecureRandom
import java.util.Arrays
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

enum class PassphraseStrength {
    TOO_SHORT,
    FAIR,
    GOOD,
    STRONG,
}

data class BackupHeader(
    val formatVersion: Int,
    val kdfIterations: Int,
    val salt: ByteArray,
    val nonce: ByteArray,
)

sealed interface BackupHeaderInspection {
    data class Supported(val header: BackupHeader) : BackupHeaderInspection
    data class UnsupportedNewerVersion(val fileVersion: Int, val supportedVersion: Int) : BackupHeaderInspection
    data object InvalidFormat : BackupHeaderInspection
}

sealed interface BackupDecryptResult {
    data class Success(val plaintext: ByteArray, val formatVersion: Int) : BackupDecryptResult
    data object WrongPassphraseOrTampered : BackupDecryptResult
    data class UnsupportedNewerVersion(val fileVersion: Int, val supportedVersion: Int) : BackupDecryptResult
    data object InvalidFormat : BackupDecryptResult
}

/**
 * Passphrase-derived AES-256-GCM binary envelope for portable encrypted backups
 * (SPEC.md F-37, PR-06, PR-03; DESIGN.md §7.7).
 *
 * Binary layout (big-endian):
 *   4B  magic           = "NCE1" (ASCII — NotiCue Export v1)
 *   1B  version         = 1 (unsigned byte)
 *   4B  kdfIterations   = 210_000 (int; bounded 10_000..1_000_000)
 *   16B salt            = CSPRNG salt
 *   12B nonce           = CSPRNG GCM IV
 *   NB  ciphertext+tag  = AES-256-GCM(key, nonce, AAD = 37-byte header, plaintext)
 *
 * The entire 37-byte header is bound as GCM AAD so any modification to version, iteration count,
 * salt, or nonce fails authentication.
 */
object BackupEnvelopeCrypto {

    private val MAGIC_BYTES = byteArrayOf('N'.code.toByte(), 'C'.code.toByte(), 'E'.code.toByte(), '1'.code.toByte())
    const val CURRENT_FORMAT_VERSION: Int = 1
    const val DEFAULT_KDF_ITERATIONS: Int = 210_000
    const val MIN_KDF_ITERATIONS: Int = 10_000
    const val MAX_KDF_ITERATIONS: Int = 1_000_000
    const val MIN_PASSPHRASE_LENGTH: Int = 8
    const val MAX_IMPORT_FILE_BYTES: Int = 32 * 1024 * 1024

    private const val SALT_BYTES = 16
    private const val NONCE_BYTES = 12
    private const val KEY_BITS = 256
    private const val GCM_TAG_BITS = 128
    private const val GCM_TAG_BYTES = GCM_TAG_BITS / 8
    const val HEADER_BYTES = 4 + 1 + 4 + SALT_BYTES + NONCE_BYTES

    private const val KDF_ALGORITHM = "PBKDF2WithHmacSHA256"
    private const val CIPHER_TRANSFORMATION = "AES/GCM/NoPadding"

    private val secureRandom = SecureRandom()

    fun evaluatePassphraseStrength(passphrase: String): PassphraseStrength {
        if (passphrase.length < MIN_PASSPHRASE_LENGTH) return PassphraseStrength.TOO_SHORT
        var variety = 0
        if (passphrase.any { it.isLowerCase() }) variety++
        if (passphrase.any { it.isUpperCase() }) variety++
        if (passphrase.any { it.isDigit() }) variety++
        if (passphrase.any { !it.isLetterOrDigit() }) variety++
        return when {
            passphrase.length >= 14 && variety >= 3 -> PassphraseStrength.STRONG
            passphrase.length >= 10 && variety >= 2 -> PassphraseStrength.GOOD
            else -> PassphraseStrength.FAIR
        }
    }

    /**
     * Inspects the envelope header without performing PBKDF2 so invalid files and unsupported newer
     * versions fail fast and cleanly (F-37 AC-37.4, DESIGN.md §7.7).
     */
    fun inspectHeader(envelopeBytes: ByteArray): BackupHeaderInspection {
        if (envelopeBytes.size < HEADER_BYTES + GCM_TAG_BYTES) {
            return BackupHeaderInspection.InvalidFormat
        }
        for (i in MAGIC_BYTES.indices) {
            if (envelopeBytes[i] != MAGIC_BYTES[i]) {
                return BackupHeaderInspection.InvalidFormat
            }
        }
        val input = DataInputStream(ByteArrayInputStream(envelopeBytes, 0, HEADER_BYTES))
        input.skipBytes(MAGIC_BYTES.size)
        val version = input.readUnsignedByte()
        if (version <= 0) {
            return BackupHeaderInspection.InvalidFormat
        }
        if (version > CURRENT_FORMAT_VERSION) {
            return BackupHeaderInspection.UnsupportedNewerVersion(
                fileVersion = version,
                supportedVersion = CURRENT_FORMAT_VERSION,
            )
        }
        val iterations = input.readInt()
        if (iterations !in MIN_KDF_ITERATIONS..MAX_KDF_ITERATIONS) {
            return BackupHeaderInspection.InvalidFormat
        }
        val salt = ByteArray(SALT_BYTES)
        val nonce = ByteArray(NONCE_BYTES)
        input.readFully(salt)
        input.readFully(nonce)

        return BackupHeaderInspection.Supported(
            BackupHeader(
                formatVersion = version,
                kdfIterations = iterations,
                salt = salt,
                nonce = nonce,
            ),
        )
    }

    /**
     * Encrypts [plaintext] with a key derived from [passphrase] via PBKDF2-HMAC-SHA256.
     * Caller-owned passphrase chars are cleared internally after key derivation.
     */
    fun encrypt(
        plaintext: ByteArray,
        passphrase: CharArray,
        kdfIterations: Int = DEFAULT_KDF_ITERATIONS,
    ): ByteArray {
        require(passphrase.size >= MIN_PASSPHRASE_LENGTH) {
            "Passphrase must be at least $MIN_PASSPHRASE_LENGTH characters"
        }
        require(kdfIterations in MIN_KDF_ITERATIONS..MAX_KDF_ITERATIONS) {
            "KDF iterations out of safe bounds"
        }

        val salt = ByteArray(SALT_BYTES).also { secureRandom.nextBytes(it) }
        val nonce = ByteArray(NONCE_BYTES).also { secureRandom.nextBytes(it) }

        val headerOut = ByteArrayOutputStream(HEADER_BYTES)
        DataOutputStream(headerOut).use { dos ->
            dos.write(MAGIC_BYTES)
            dos.writeByte(CURRENT_FORMAT_VERSION)
            dos.writeInt(kdfIterations)
            dos.write(salt)
            dos.write(nonce)
        }
        val headerBytes = headerOut.toByteArray()

        val keyBytes = deriveKeyBytes(passphrase, salt, kdfIterations)
        try {
            val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
            cipher.init(
                Cipher.ENCRYPT_MODE,
                SecretKeySpec(keyBytes, "AES"),
                GCMParameterSpec(GCM_TAG_BITS, nonce),
            )
            cipher.updateAAD(headerBytes)
            val ciphertext = cipher.doFinal(plaintext)

            val output = ByteArray(headerBytes.size + ciphertext.size)
            System.arraycopy(headerBytes, 0, output, 0, headerBytes.size)
            System.arraycopy(ciphertext, 0, output, headerBytes.size, ciphertext.size)
            return output
        } finally {
            Arrays.fill(keyBytes, 0.toByte())
        }
    }

    /**
     * Validates the envelope header, derives the AES-256 key, authenticates the header + ciphertext,
     * and returns the decrypted plaintext bytes.
     */
    fun decrypt(
        envelopeBytes: ByteArray,
        passphrase: CharArray,
    ): BackupDecryptResult {
        val header = when (val inspection = inspectHeader(envelopeBytes)) {
            is BackupHeaderInspection.Supported -> inspection.header
            is BackupHeaderInspection.UnsupportedNewerVersion -> {
                return BackupDecryptResult.UnsupportedNewerVersion(
                    fileVersion = inspection.fileVersion,
                    supportedVersion = inspection.supportedVersion,
                )
            }
            BackupHeaderInspection.InvalidFormat -> return BackupDecryptResult.InvalidFormat
        }

        val headerBytes = envelopeBytes.copyOfRange(0, HEADER_BYTES)
        val ciphertextLen = envelopeBytes.size - HEADER_BYTES
        val keyBytes = deriveKeyBytes(passphrase, header.salt, header.kdfIterations)
        return try {
            val cipher = Cipher.getInstance(CIPHER_TRANSFORMATION)
            cipher.init(
                Cipher.DECRYPT_MODE,
                SecretKeySpec(keyBytes, "AES"),
                GCMParameterSpec(GCM_TAG_BITS, header.nonce),
            )
            cipher.updateAAD(headerBytes)
            val plaintext = cipher.doFinal(envelopeBytes, HEADER_BYTES, ciphertextLen)
            BackupDecryptResult.Success(
                plaintext = plaintext,
                formatVersion = header.formatVersion,
            )
        } catch (_: AEADBadTagException) {
            BackupDecryptResult.WrongPassphraseOrTampered
        } catch (_: GeneralSecurityException) {
            BackupDecryptResult.WrongPassphraseOrTampered
        } finally {
            Arrays.fill(keyBytes, 0.toByte())
        }
    }

    private fun deriveKeyBytes(
        passphrase: CharArray,
        salt: ByteArray,
        iterations: Int,
    ): ByteArray {
        val spec = PBEKeySpec(passphrase, salt, iterations, KEY_BITS)
        return try {
            val factory = SecretKeyFactory.getInstance(KDF_ALGORITHM)
            factory.generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }
}
