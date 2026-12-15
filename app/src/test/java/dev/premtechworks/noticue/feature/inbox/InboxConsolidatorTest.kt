package dev.premtechworks.noticue.feature.inbox

import dev.premtechworks.noticue.domain.model.NotificationItem
import dev.premtechworks.noticue.domain.model.NotificationStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Unit tests for per-app Inbox feed consolidation (SPEC.md F-11, F-12, F-17).
 */
class InboxConsolidatorTest {

    private fun sampleItem(
        id: Long,
        packageName: String,
        appLabel: String = packageName,
        updatedAt: Long = id * 1_000L,
        status: NotificationStatus = NotificationStatus.ACTIVE,
        stackCount: Int? = null,
        isGroupSummary: Boolean = false,
        groupKey: String? = null,
    ): NotificationItem = NotificationItem(
        id = id,
        sbnKey = "0|$packageName|$id|null|10000",
        packageName = packageName,
        appLabel = appLabel,
        postedAt = updatedAt,
        capturedAt = updatedAt,
        updatedAt = updatedAt,
        title = "Title $id",
        body = "Body $id",
        stackCount = stackCount,
        isGroupSummary = isGroupSummary,
        groupKey = groupKey,
        platformCategory = null,
        status = status,
        dismissedAt = null,
        removedReason = null,
        hiddenFromShade = false,
        hideReason = null,
        suppressedCount = 0,
        isClearable = true,
        otpCode = null,
        tags = emptySet(),
        matchedRuleIds = emptyList(),
    )

    @Test
    fun `consolidates multiple notifications from same app keeping newest first`() {
        val newestChat = sampleItem(id = 10L, packageName = "com.chat.app", appLabel = "Chat", updatedAt = 5_000L)
        val mail = sampleItem(id = 9L, packageName = "com.mail.app", appLabel = "Mail", updatedAt = 4_000L)
        val olderChat = sampleItem(id = 8L, packageName = "com.chat.app", appLabel = "Chat", updatedAt = 3_000L)
        val oldestChat = sampleItem(id = 7L, packageName = "com.chat.app", appLabel = "Chat", updatedAt = 2_000L)

        val visible = listOf(newestChat, mail, olderChat, oldestChat)
        val entries = InboxConsolidator.consolidate(visibleItems = visible, allRecords = visible)

        assertEquals(2, entries.size)
        // First app is Chat (newest at 5_000L), consolidating all 3 records
        assertEquals("com.chat.app", entries[0].representative.packageName)
        assertEquals(10L, entries[0].representative.id)
        assertEquals(listOf(10L, 8L, 7L), entries[0].recordIds)
        assertEquals(3, entries[0].consolidatedBadgeCount)

        // Second app is Mail (single notification, no explicit stack count -> null badge)
        assertEquals("com.mail.app", entries[1].representative.packageName)
        assertEquals(listOf(9L), entries[1].recordIds)
        assertNull(entries[1].consolidatedBadgeCount)
    }

    @Test
    fun `preserves larger explicit stackCount over grouped item count`() {
        val stacked = sampleItem(
            id = 2L,
            packageName = "com.chat.app",
            updatedAt = 2_000L,
            stackCount = 8,
        )
        val second = sampleItem(
            id = 1L,
            packageName = "com.chat.app",
            updatedAt = 1_000L,
        )

        val entries = InboxConsolidator.consolidate(
            visibleItems = listOf(stacked, second),
            allRecords = listOf(stacked, second),
        )

        assertEquals(1, entries.size)
        assertEquals(8, entries[0].consolidatedBadgeCount)
        assertEquals(listOf(2L, 1L), entries[0].recordIds)
    }

    @Test
    fun `uses active group summary child count when explicit stackCount is absent`() {
        val summary = sampleItem(
            id = 3L,
            packageName = "com.news.app",
            updatedAt = 3_000L,
            isGroupSummary = true,
            groupKey = "grp_daily",
        )
        val child1 = sampleItem(id = 2L, packageName = "com.news.app", updatedAt = 2_000L, groupKey = "grp_daily")
        val child2 = sampleItem(id = 1L, packageName = "com.news.app", updatedAt = 1_000L, groupKey = "grp_daily")

        val entries = InboxConsolidator.consolidate(
            visibleItems = listOf(summary),
            allRecords = listOf(summary, child1, child2),
        )

        assertEquals(1, entries.size)
        assertEquals(2, entries[0].consolidatedBadgeCount)
    }

    @Test
    fun `returns empty list when visible items are empty`() {
        val entries = InboxConsolidator.consolidate(emptyList(), emptyList())
        assertEquals(emptyList<ConsolidatedInboxEntry>(), entries)
    }
}
