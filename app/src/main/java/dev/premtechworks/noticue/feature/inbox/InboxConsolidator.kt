package dev.premtechworks.noticue.feature.inbox

import dev.premtechworks.noticue.domain.model.NotificationItem
import dev.premtechworks.noticue.domain.model.NotificationStatus

/**
 * One consolidated per-app card in the main Inbox feed (SPEC.md F-11, F-12, F-17).
 *
 * - [representative] is the most recently updated notification for this app in the active tab/filter.
 * - [recordIds] contains every notification ID represented by this consolidated row so swipe
 *   Dismiss/Delete (and Undo) operate on the entire consolidated app group cleanly.
 * - [consolidatedBadgeCount] displays either the number of consolidated items in this app group
 *   or an explicit platform stack/summary count when larger (null when there is only 1 item with
 *   no explicit stack count).
 */
data class ConsolidatedInboxEntry(
    val representative: NotificationItem,
    val recordIds: List<Long>,
    val consolidatedBadgeCount: Int?,
)

object InboxConsolidator {

    /**
     * Consolidates [visibleItems] (already filtered by tab, hidden-only, and group, ordered
     * newest-first by [NotificationItem.updatedAt]) into one entry per application package.
     * Preserves newest-first app ordering based on each app's latest notification.
     */
    fun consolidate(
        visibleItems: List<NotificationItem>,
        allRecords: List<NotificationItem>,
    ): List<ConsolidatedInboxEntry> {
        if (visibleItems.isEmpty()) return emptyList()

        // F-12 AC-12.2: Count active non-summary children for group summaries across all records
        val activeGroupChildCounts = allRecords
            .asSequence()
            .filter {
                it.status == NotificationStatus.ACTIVE &&
                    !it.isGroupSummary &&
                    !it.groupKey.isNullOrBlank()
            }
            .groupingBy { "${it.packageName}|${it.groupKey}" }
            .eachCount()

        val groupedByPackage = LinkedHashMap<String, MutableList<NotificationItem>>()
        for (item in visibleItems) {
            groupedByPackage.getOrPut(item.packageName) { mutableListOf() }.add(item)
        }

        return groupedByPackage.values.map { appItems ->
            val representative = appItems.first()
            val recordIds = appItems.map { it.id }

            // F-12 AC-12.1 & AC-12.2: Respect explicit stack count or active group-summary child count
            val explicitOrSummaryCount = computeExplicitOrSummaryCount(
                item = representative,
                activeGroupChildCounts = activeGroupChildCounts,
            )

            val badgeCount = when {
                appItems.size > 1 -> maxOf(appItems.size, explicitOrSummaryCount ?: 0)
                explicitOrSummaryCount != null -> explicitOrSummaryCount
                else -> null
            }

            ConsolidatedInboxEntry(
                representative = representative,
                recordIds = recordIds,
                consolidatedBadgeCount = badgeCount,
            )
        }
    }

    private fun computeExplicitOrSummaryCount(
        item: NotificationItem,
        activeGroupChildCounts: Map<String, Int>,
    ): Int? {
        val explicit = item.stackCount?.takeIf { it > 0 }
        if (explicit != null) return explicit
        if (item.isGroupSummary && !item.groupKey.isNullOrBlank()) {
            val childCount = activeGroupChildCounts["${item.packageName}|${item.groupKey}"] ?: 0
            if (childCount > 1) return childCount
        }
        return null
    }
}
