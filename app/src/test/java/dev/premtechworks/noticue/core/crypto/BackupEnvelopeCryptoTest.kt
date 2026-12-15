package dev.premtechworks.noticue.core.crypto

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM unit tests for [BackupEnvelopeCrypto] (SPEC.md F-37, PR-06, AC-37.3, AC-37.4; DESIGN.md §7.7).
 */
class BackupEnvelopeCryptoTest {

    @Test
    fun encryptAndDecrypt_roundTripSucceedsWithDefaultIterations() {
        val plaintext = """{"format":"noticue-export","version":1}""".toByteArray(Charsets.UTF_8)
        val passphrase = "correct-horse-battery".toCharArray()

        val envelope = BackupEnvelopeCrypto.encrypt(
            plaintext = plaintext,
            passphrase = passphrase,
        )

        val headerResult = BackupEnvelopeCrypto.inspectHeader(envelope)
        assertTrue(headerResult is BackupHeaderInspection.Supported)
        val header = (headerResult as BackupHeaderInspection.Supported).header
        assertEquals(BackupEnvelopeCrypto.CURRENT_FORMAT_VERSION, header.formatVersion)
        assertEquals(BackupEnvelopeCrypto.DEFAULT_KDF_ITERATIONS, header.kdfIterations)

        val decrypted = BackupEnvelopeCrypto.decrypt(
            envelopeBytes = envelope,
            passphrase = "correct-horse-battery".toCharArray(),
        )
        assertTrue(decrypted is BackupDecryptResult.Success)
        assertArrayEquals(plaintext, (decrypted as BackupDecryptResult.Success).plaintext)
    }

    @Test
    fun encrypt_producesDistinctCiphertextPerRunDueToRandomSaltAndNonce() {
        val plaintext = "same payload".toByteArray(Charsets.UTF_8)
        val first = BackupEnvelopeCrypto.encrypt(
            plaintext = plaintext,
            passphrase = "strong-passphrase".toCharArray(),
            kdfIterations = BackupEnvelopeCrypto.MIN_KDF_ITERATIONS,
        )
        val second = BackupEnvelopeCrypto.encrypt(
            plaintext = plaintext,
            passphrase = "strong-passphrase".toCharArray(),
            kdfIterations = BackupEnvelopeCrypto.MIN_KDF_ITERATIONS,
        )

        assertFalse(first.contentEquals(second))
    }

    @Test
    fun decrypt_withWrongPassphraseReturnsWrongPassphraseOrTampered() {
        val plaintext = "secret notification archive".toByteArray(Charsets.UTF_8)
        val envelope = BackupEnvelopeCrypto.encrypt(
            plaintext = plaintext,
            passphrase = "right-passphrase".toCharArray(),
            kdfIterations = BackupEnvelopeCrypto.MIN_KDF_ITERATIONS,
        )

        val result = BackupEnvelopeCrypto.decrypt(
            envelopeBytes = envelope,
            passphrase = "wrong-passphrase".toCharArray(),
        )

        assertEquals(BackupDecryptResult.WrongPassphraseOrTampered, result)
    }

    @Test
    fun decrypt_detectsTamperedCiphertext() {
        val plaintext = "tamper-protected content".toByteArray(Charsets.UTF_8)
        val envelope = BackupEnvelopeCrypto.encrypt(
            plaintext = plaintext,
            passphrase = "passphrase-123".toCharArray(),
            kdfIterations = BackupEnvelopeCrypto.MIN_KDF_ITERATIONS,
        )
        envelope[envelope.lastIndex] = (envelope.last().toInt() xor 0xFF).toByte()

        val result = BackupEnvelopeCrypto.decrypt(
            envelopeBytes = envelope,
            passphrase = "passphrase-123".toCharArray(),
        )

        assertEquals(BackupDecryptResult.WrongPassphraseOrTampered, result)
    }

    @Test
    fun decrypt_detectsTamperedHeaderAad() {
        val plaintext = "header aad bound".toByteArray(Charsets.UTF_8)
        val envelope = BackupEnvelopeCrypto.encrypt(
            plaintext = plaintext,
            passphrase = "passphrase-123".toCharArray(),
            kdfIterations = BackupEnvelopeCrypto.MIN_KDF_ITERATIONS,
        )
        // Flip a bit in the salt (byte offset 9) while keeping header structurally valid
        envelope[9] = (envelope[9].toInt() xor 0x01).toByte()

        val result = BackupEnvelopeCrypto.decrypt(
            envelopeBytes = envelope,
            passphrase = "passphrase-123".toCharArray(),
        )

        assertEquals(BackupDecryptResult.WrongPassphraseOrTampered, result)
    }

    @Test
    fun inspectHeader_rejectsNewerFormatVersionBeforeKdf() {
        val envelope = BackupEnvelopeCrypto.encrypt(
            plaintext = "future-version".toByteArray(Charsets.UTF_8),
            passphrase = "passphrase-123".toCharArray(),
            kdfIterations = BackupEnvelopeCrypto.MIN_KDF_ITERATIONS,
        )
        // Byte 4 is the u8 format version
        envelope[4] = 9.toByte()

        val inspection = BackupEnvelopeCrypto.inspectHeader(envelope)
        assertEquals(
            BackupHeaderInspection.UnsupportedNewerVersion(
                fileVersion = 9,
                supportedVersion = BackupEnvelopeCrypto.CURRENT_FORMAT_VERSION,
            ),
            inspection,
        )

        val decrypt = BackupEnvelopeCrypto.decrypt(envelope, "passphrase-123".toCharArray())
        assertEquals(
            BackupDecryptResult.UnsupportedNewerVersion(
                fileVersion = 9,
                supportedVersion = BackupEnvelopeCrypto.CURRENT_FORMAT_VERSION,
            ),
            decrypt,
        )
    }

    @Test
    fun inspectHeader_rejectsInvalidMagicAndTruncatedBuffers() {
        assertEquals(
            BackupHeaderInspection.InvalidFormat,
            BackupEnvelopeCrypto.inspectHeader("not a backup".toByteArray()),
        )
        assertEquals(
            BackupHeaderInspection.InvalidFormat,
            BackupEnvelopeCrypto.inspectHeader(ByteArray(BackupEnvelopeCrypto.HEADER_BYTES)),
        )
    }

    @Test
    fun evaluatePassphraseStrength_classifiesLengthsAndCharacterVariety() {
        assertEquals(PassphraseStrength.TOO_SHORT, BackupEnvelopeCrypto.evaluatePassphraseStrength("short7"))
        assertEquals(PassphraseStrength.FAIR, BackupEnvelopeCrypto.evaluatePassphraseStrength("alllower8"))
        assertEquals(PassphraseStrength.GOOD, BackupEnvelopeCrypto.evaluatePassphraseStrength("MixedCase10"))
        assertEquals(PassphraseStrength.STRONG, BackupEnvelopeCrypto.evaluatePassphraseStrength("Str0ng!Passphrase17"))
    }
}
