package dev.premtechworks.noticue.data.repository

import dev.premtechworks.noticue.data.db.NotificationRecordEntity
import dev.premtechworks.noticue.domain.model.NotificationItem
import dev.premtechworks.noticue.domain.model.NotificationStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

/**
 * Pure-JVM tests for [DecryptedRecordCache] verifying incremental caching, single-row invalidation,
 * deletion eviction, and full cache clearing on reset.
 */
class DecryptedRecordCacheTest {

    private fun sampleEntity(
        id: Long,
        title: String = "v2:title-$id",
        status: String = "ACTIVE",
        updatedAt: Long = 1_000L + id,
    ): NotificationRecordEntity = NotificationRecordEntity(
        id = id,
        sbnKey = "0|com.example.app|$id|null|1000",
        packageName = "com.example.app",
        appLabel = "Example",
        postedAt = 1_000L + id,
        capturedAt = 1_000L + id,
        updatedAt = updatedAt,
        encryptedTitle = title,
        encryptedBody = "v2:body-$id",
        stackCount = null,
        isGroupSummary = false,
        groupKey = null,
        platformCategory = null,
        status = status,
    )

    private fun fakeDecrypt(entity: NotificationRecordEntity): NotificationItem = NotificationItem(
        id = entity.id,
        sbnKey = entity.sbnKey,
        packageName = entity.packageName,
        appLabel = entity.appLabel,
        postedAt = entity.postedAt,
        capturedAt = entity.capturedAt,
        updatedAt = entity.updatedAt,
        title = entity.encryptedTitle,
        body = entity.encryptedBody,
        stackCount = entity.stackCount,
        isGroupSummary = entity.isGroupSummary,
        groupKey = entity.groupKey,
        platformCategory = entity.platformCategory,
        status = NotificationStatus.valueOf(entity.status),
        dismissedAt = entity.dismissedAt,
        removedReason = entity.removedReason,
        hiddenFromShade = entity.hiddenFromShade,
        hideReason = null,
        suppressedCount = entity.suppressedCount,
        isClearable = entity.isClearable,
        otpCode = entity.encryptedOtpCode,
        tags = emptySet(),
        matchedRuleIds = emptyList(),
    )

    @Test
    fun unchangedRows_hitCacheWithZeroAdditionalDecryptCalls() {
        var decryptCount = 0
        val cache = DecryptedRecordCache { entity ->
            decryptCount += 1
            fakeDecrypt(entity)
        }

        val initial = (1L..50L).map { sampleEntity(it) }
        val firstPass = cache.mapEntities(initial)
        assertEquals(50, decryptCount)

        // Exact same table emission (e.g. observer resubscribe or no-op write)
        val secondPass = cache.mapEntities(initial)
        assertEquals("Unchanged rows must not re-decrypt", 50, decryptCount)
        assertSame(firstPass[0], secondPass[0])
        assertSame(firstPass[49], secondPass[49])
    }

    @Test
    fun singleRowUpdateAndInsert_onlyDecryptsChangedRows() {
        var decryptCount = 0
        val cache = DecryptedRecordCache { entity ->
            decryptCount += 1
            fakeDecrypt(entity)
        }

        val initial = listOf(sampleEntity(1), sampleEntity(2), sampleEntity(3))
        cache.mapEntities(initial)
        assertEquals(3, decryptCount)

        // Update row 2 (dismissed) and insert row 4; rows 1 and 3 unchanged
        val next = listOf(
            sampleEntity(4),
            sampleEntity(1),
            sampleEntity(2, status = "DISMISSED"),
            sampleEntity(3),
        )
        val mapped = cache.mapEntities(next)
        assertEquals("Only the inserted row and modified row should decrypt", 5, decryptCount)
        assertEquals(NotificationStatus.DISMISSED, mapped.first { it.id == 2L }.status)
    }

    @Test
    fun deletedRowsEvicted_andClearInvalidatesEntireCache() {
        var decryptCount = 0
        val cache = DecryptedRecordCache { entity ->
            decryptCount += 1
            fakeDecrypt(entity)
        }

        val e1 = sampleEntity(1)
        val e2 = sampleEntity(2)
        cache.mapEntities(listOf(e1, e2))
        assertEquals(2, decryptCount)

        // Delete row 2
        cache.mapEntities(listOf(e1))
        assertEquals(2, decryptCount)

        // Re-inserting row 2 (e.g. Undo delete) decrypts it fresh since it was evicted
        cache.mapEntities(listOf(e1, e2))
        assertEquals(3, decryptCount)

        // Full reset clears cache completely
        cache.clear()
        cache.mapEntities(listOf(e1, e2))
        assertEquals(5, decryptCount)
    }
}
