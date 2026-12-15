package dev.premtechworks.noticue.core.crypto

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.security.GeneralSecurityException
import java.util.Base64
import javax.crypto.AEADBadTagException
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/**
 * JVM unit tests for [AesGcmFieldCipher] covering SPEC.md PR-02 and PR-03.
 */
class AesGcmFieldCipherTest {

    private fun generateAes256Key(): SecretKey {
        val generator = KeyGenerator.getInstance("AES")
        generator.init(256)
        return generator.generateKey()
    }

    @Test
    fun PR02_roundTrip_preservesAsciiUnicodeEmojiEmptyAndLongPayloads() {
        val key = generateAes256Key()
        val cipher = AesGcmFieldCipher(keyProvider = { key })

        val samples = listOf(
            "",
            "Plain ASCII notification",
            "Unicode & emoji: नमस्ते こんにちは 🔔🔒 €42.50",
            "x".repeat(4096),
        )

        for (sample in samples) {
            val encrypted = cipher.encrypt(sample)
            assertNotNull(encrypted)
            assertTrue("Expected versioned v1 envelope", encrypted!!.startsWith("v1:"))
            if (sample.isNotEmpty()) {
                assertFalse("Ciphertext must not contain plaintext", encrypted.contains(sample))
            }
            assertEquals(sample, cipher.decrypt(encrypted))
        }
    }

    @Test
    fun PR02_nullInput_returnsNullWithoutError() {
        val key = generateAes256Key()
        val cipher = AesGcmFieldCipher(keyProvider = { key })

        assertNull(cipher.encrypt(null))
        assertNull(cipher.decrypt(null))
    }

    @Test
    fun PR02_randomizedIv_identicalPlaintextProducesDistinctCiphertexts() {
        val key = generateAes256Key()
        val cipher = AesGcmFieldCipher(keyProvider = { key })

        val first = cipher.encrypt("Same secret message")!!
        val second = cipher.encrypt("Same secret message")!!

        assertNotEquals("Each encryption must use a fresh random 96-bit IV", first, second)
        assertEquals("Same secret message", cipher.decrypt(first))
        assertEquals("Same secret message", cipher.decrypt(second))
    }

    @Test
    fun PR02_tamperedCiphertext_failsGcmAuthentication() {
        val key = generateAes256Key()
        val cipher = AesGcmFieldCipher(keyProvider = { key })

        val encrypted = cipher.encrypt("Authenticated payload")!!
        val raw = Base64.getDecoder().decode(encrypted.removePrefix("v1:"))
        // Flip a bit inside the ciphertext / tag portion
        raw[raw.lastIndex] = (raw[raw.lastIndex].toInt() xor 0x01).toByte()
        val tampered = "v1:" + Base64.getEncoder().encodeToString(raw)

        try {
            cipher.decrypt(tampered)
            fail("Expected AEADBadTagException on tampered ciphertext")
        } catch (_: AEADBadTagException) {
            // Expected GCM tag verification failure
        }
    }

    @Test
    fun PR03_wrongKey_failsDecryption() {
        val keyA = generateAes256Key()
        val keyB = generateAes256Key()
        val cipherA = AesGcmFieldCipher(keyProvider = { keyA })
        val cipherB = AesGcmFieldCipher(keyProvider = { keyB })

        val encrypted = cipherA.encrypt("Locked to key A")!!

        try {
            cipherB.decrypt(encrypted)
            fail("Expected GeneralSecurityException when decrypting with a different key")
        } catch (_: GeneralSecurityException) {
            // Expected
        }
    }

    @Test
    fun PR02_malformedOrTruncatedEnvelope_throwsIllegalArgumentException() {
        val key = generateAes256Key()
        val cipher = AesGcmFieldCipher(keyProvider = { key })

        try {
            cipher.decrypt("not-versioned-ciphertext")
            fail("Expected IllegalArgumentException for missing v1: prefix")
        } catch (_: IllegalArgumentException) {
            // Expected
        }

        val tooShort = "v1:" + Base64.getEncoder().encodeToString(ByteArray(10))
        try {
            cipher.decrypt(tooShort)
            fail("Expected IllegalArgumentException for truncated IV+tag payload")
        } catch (_: IllegalArgumentException) {
            // Expected
        }
    }

    @Test
    fun PR03_resetKey_invokesKeyDeletionCallback() {
        var resetCalled = false
        val key = generateAes256Key()
        val cipher = AesGcmFieldCipher(
            keyProvider = { key },
            onResetKey = { resetCalled = true },
        )

        cipher.resetKey()
        assertTrue(resetCalled)
    }

    private class InMemoryWrappedDekStorage : WrappedDekStorage {
        var stored: String? = null
        override fun readWrappedDek(): String? = stored
        override fun writeWrappedDek(wrapped: String) {
            stored = wrapped
        }
        override fun deleteWrappedDek() {
            stored = null
        }
    }

    @Test
    fun PR02_envelopeCipher_roundTripV2_andPersistsWrappedDekAcrossRestarts() {
        val kek = generateAes256Key()
        val storage = InMemoryWrappedDekStorage()
        val writerCipher = EnvelopeFieldCipher(
            kekProvider = { kek },
            wrappedDekStorage = storage,
        )

        val samples = listOf(
            "",
            "Plain ASCII notification",
            "Unicode & emoji: नमस्ते こんにちは 🔔🔒 €42.50",
            "x".repeat(4096),
        )
        val encryptedSamples = samples.map { writerCipher.encrypt(it)!! }

        assertNotNull("Wrapped DEK must be persisted", storage.stored)
        assertTrue(storage.stored!!.startsWith("kw1:"))
        encryptedSamples.forEachIndexed { index, ciphertext ->
            assertTrue("Expected v2 envelope prefix", ciphertext.startsWith("v2:"))
            assertFalse(writerCipher.needsMigration(ciphertext))
            if (samples[index].isNotEmpty()) {
                assertFalse(ciphertext.contains(samples[index]))
            }
            assertEquals(samples[index], writerCipher.decrypt(ciphertext))
        }

        // Simulate cold process restart with a fresh EnvelopeFieldCipher instance
        val restartedCipher = EnvelopeFieldCipher(
            kekProvider = { kek },
            wrappedDekStorage = storage,
        )
        encryptedSamples.forEachIndexed { index, ciphertext ->
            assertEquals(samples[index], restartedCipher.decrypt(ciphertext))
        }
    }

    @Test
    fun PR02_envelopeCipher_decryptsLegacyV1Ciphertexts_andFlagsForMigration() {
        val kek = generateAes256Key()
        val legacyCipher = AesGcmFieldCipher(keyProvider = { kek })
        val storage = InMemoryWrappedDekStorage()
        val envelopeCipher = EnvelopeFieldCipher(
            kekProvider = { kek },
            wrappedDekStorage = storage,
        )

        val legacyEncrypted = legacyCipher.encrypt("Legacy v1 notification text")!!
        assertTrue(legacyEncrypted.startsWith("v1:"))
        assertTrue(envelopeCipher.needsMigration(legacyEncrypted))
        assertEquals("Legacy v1 notification text", envelopeCipher.decrypt(legacyEncrypted))

        val upgraded = envelopeCipher.encrypt("Legacy v1 notification text")!!
        assertTrue(upgraded.startsWith("v2:"))
        assertFalse(envelopeCipher.needsMigration(upgraded))
        assertEquals("Legacy v1 notification text", envelopeCipher.decrypt(upgraded))
    }

    @Test
    fun PR03_envelopeCipher_invokesKekOnlyOnceAcrossHundredsOfFieldOperations() {
        val kek = generateAes256Key()
        val storage = InMemoryWrappedDekStorage()
        var kekCalls = 0

        val writer = EnvelopeFieldCipher(
            kekProvider = {
                kekCalls += 1
                kek
            },
            wrappedDekStorage = storage,
        )

        val ciphertexts = (1..200).map { writer.encrypt("Notification #$it")!! }
        ciphertexts.forEachIndexed { idx, ct ->
            assertEquals("Notification #${idx + 1}", writer.decrypt(ct))
        }
        assertEquals("KEK should only be touched once to wrap the DEK", 1, kekCalls)

        // Simulate cold restart: unwrap DEK once, decrypt 200 fields with 0 additional KEK calls
        var restartKekCalls = 0
        val reader = EnvelopeFieldCipher(
            kekProvider = {
                restartKekCalls += 1
                kek
            },
            wrappedDekStorage = storage,
        )
        ciphertexts.forEachIndexed { idx, ct ->
            assertEquals("Notification #${idx + 1}", reader.decrypt(ct))
        }
        assertEquals("Cold-start DEK unwrap must invoke KEK exactly once", 1, restartKekCalls)
    }

    @Test
    fun PR03_envelopeCipher_tamperedV2OrWrongKek_failsAuthentication() {
        val kekA = generateAes256Key()
        val kekB = generateAes256Key()
        val storage = InMemoryWrappedDekStorage()
        val cipherA = EnvelopeFieldCipher(kekProvider = { kekA }, wrappedDekStorage = storage)

        val encrypted = cipherA.encrypt("Protected payload")!!
        val raw = Base64.getDecoder().decode(encrypted.removePrefix("v2:"))
        raw[raw.lastIndex] = (raw[raw.lastIndex].toInt() xor 0x01).toByte()
        val tampered = "v2:" + Base64.getEncoder().encodeToString(raw)

        try {
            cipherA.decrypt(tampered)
            fail("Expected AEADBadTagException on tampered v2 ciphertext")
        } catch (_: AEADBadTagException) {
            // Expected
        }

        val cipherB = EnvelopeFieldCipher(kekProvider = { kekB }, wrappedDekStorage = storage)
        try {
            cipherB.decrypt(encrypted)
            fail("Expected GeneralSecurityException when unwrapping DEK with wrong KEK")
        } catch (_: GeneralSecurityException) {
            // Expected
        }
    }

    @Test
    fun PR03_envelopeCipher_resetKey_deletesWrappedDekAndResetsKek() {
        val kek = generateAes256Key()
        val storage = InMemoryWrappedDekStorage()
        var kekDeleted = false
        val cipher = EnvelopeFieldCipher(
            kekProvider = { kek },
            wrappedDekStorage = storage,
            onResetKek = { kekDeleted = true },
        )

        cipher.encrypt("Trigger DEK creation")
        assertNotNull(storage.stored)

        cipher.resetKey()
        assertNull("Wrapped DEK file must be deleted on reset", storage.stored)
        assertTrue("Keystore KEK deletion callback must run on reset", kekDeleted)
    }
}
