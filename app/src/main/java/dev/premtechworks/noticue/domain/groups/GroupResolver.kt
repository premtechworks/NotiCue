package dev.premtechworks.noticue.domain.groups

import dev.premtechworks.noticue.domain.model.AppGroup
import dev.premtechworks.noticue.domain.model.AppProfileItem
import dev.premtechworks.noticue.domain.model.FeedChipOption
import dev.premtechworks.noticue.domain.model.GroupNameValidation
import dev.premtechworks.noticue.domain.model.NotificationItem
import dev.premtechworks.noticue.domain.model.NotificationStatus

/**
 * Pure domain logic for App Groups, derived category seeding, and Feeds content resolution
 * (SPEC.md F-22, F-23, F-24, F-14, F-09; DESIGN.md D-08, D-16, §7.4).
 *
 * Kept framework-free so all rules are covered by fast JVM unit tests.
 */
object GroupResolver {

    const val RESERVED_ALL_NAME = "All"
    const val FALLBACK_CATEGORY = "Other"

    /**
     * Standard content categories that seed the Feeds chip bar in deterministic order
     * (SPEC.md F-24, DESIGN.md D-08, §7.4).
     */
    val CONTENT_CATEGORY_NAMES: List<String> = listOf(
        "News",
        "Audio",
        "Video",
        "Images",
    )

    val CONTENT_CATEGORY_SET: Set<String> = CONTENT_CATEGORY_NAMES.toSet()

    fun isContentCategory(categoryName: String): Boolean = categoryName in CONTENT_CATEGORY_SET

    /**
     * Validates a group name on create/rename (SPEC.md F-22 AC-22.1, AC-22.6).
     * Rejects blank names, the reserved "All" group name, and case-insensitive duplicates.
     */
    fun validateGroupName(
        rawName: String,
        existingGroups: List<AppGroup>,
        editingGroupId: Long? = null,
    ): GroupNameValidation {
        val trimmed = rawName.trim()
        if (trimmed.isEmpty()) return GroupNameValidation.Empty
        if (trimmed.equals(RESERVED_ALL_NAME, ignoreCase = true)) {
            return GroupNameValidation.ReservedAll
        }
        val duplicate = existingGroups.any { existing ->
            existing.id != editingGroupId && existing.name.equals(trimmed, ignoreCase = true)
        }
        if (duplicate) return GroupNameValidation.Duplicate
        return GroupNameValidation.Valid(trimmed)
    }

    /**
     * Builds the effective package set for every visible group name.
     *
     * - Persisted [AppGroup] rows are authoritative for their memberships (supports multi-group
     *   membership per AC-22.5 and respects explicit user edits per AC-23.3).
     * - Any [AppProfileItem] that has NOT been overridden by the user and belongs to a derived
     *   category not yet seeded as a group row still maps into its derived category bucket.
     */
    fun resolveGroupMemberships(
        groups: List<AppGroup>,
        profiles: Collection<AppProfileItem>,
    ): Map<String, Set<String>> {
        val result = linkedMapOf<String, MutableSet<String>>()
        val persistedGroupNamesLower = hashSetOf<String>()

        // Preserve user groups and seeded groups sorted nicely: custom groups & seeded groups alphabetically
        groups.sortedBy { it.name.lowercase() }.forEach { group ->
            result[group.name] = group.memberPackages.toMutableSet()
            persistedGroupNamesLower.add(group.name.lowercase())
        }

        // Fallback for profiles whose derived category hasn't been seeded into app_group yet
        for (profile in profiles) {
            if (profile.hasGroupOverride) continue
            val category = profile.derivedCategory.ifBlank { FALLBACK_CATEGORY }
            val existingKey = result.keys.firstOrNull { it.equals(category, ignoreCase = true) }
            if (existingKey == null) {
                result.getOrPut(category) { linkedSetOf() }.add(profile.packageName)
            } else if (existingKey.lowercase() !in persistedGroupNamesLower) {
                result.getOrPut(existingKey) { linkedSetOf() }.add(profile.packageName)
            }
        }

        return result
    }

    /**
     * Resolves every package eligible for the Feeds destination (SPEC.md F-24 AC-24.1):
     * - All member apps of any group with [AppGroup.isContentFeed] == true (seeded News/Audio/Video/Images
     *   plus any custom group manually enabled for Feeds).
     * - Plus any un-overridden app whose derived platform category is a content category (`isContent == true`).
     */
    fun resolveContentFeedPackages(
        groups: List<AppGroup>,
        profiles: Map<String, AppProfileItem>,
    ): Set<String> {
        val packages = linkedSetOf<String>()
        groups.filter { it.isContentFeed }.forEach { group ->
            packages.addAll(group.memberPackages)
        }
        profiles.values.forEach { profile ->
            if (!profile.hasGroupOverride && (profile.isContent || isContentCategory(profile.derivedCategory))) {
                packages.add(profile.packageName)
            }
        }
        return packages
    }

    /**
     * Resolves packages matching a specific Feeds chip key (null = all content feeds).
     */
    fun resolvePackagesForFeedChip(
        chipKey: String?,
        groups: List<AppGroup>,
        profiles: Map<String, AppProfileItem>,
    ): Set<String> {
        if (chipKey == null) {
            return resolveContentFeedPackages(groups, profiles)
        }
        val matchingGroup = groups.firstOrNull { it.name.equals(chipKey, ignoreCase = true) }
        val result = linkedSetOf<String>()
        if (matchingGroup != null) {
            result.addAll(matchingGroup.memberPackages)
        }
        if (isContentCategory(chipKey)) {
            profiles.values.forEach { profile ->
                if (!profile.hasGroupOverride && profile.derivedCategory.equals(chipKey, ignoreCase = true)) {
                    result.add(profile.packageName)
                }
            }
        }
        return result
    }

    /**
     * Builds the ordered chip row for Feeds (SPEC.md F-24, DESIGN.md D-08):
     * "All", then standard content categories ("News", "Audio", "Video", "Images"),
     * followed by any custom user groups marked [AppGroup.isContentFeed] == true.
     */
    fun buildFeedChips(
        allRecords: List<NotificationItem>,
        groups: List<AppGroup>,
        profiles: Map<String, AppProfileItem>,
        statusTab: NotificationStatus,
        allLabel: String = RESERVED_ALL_NAME,
    ): List<FeedChipOption> {
        val statusRecords = allRecords.filter { it.status == statusTab }
        val allContentPackages = resolveContentFeedPackages(groups, profiles)

        val chips = mutableListOf<FeedChipOption>()
        chips.add(
            FeedChipOption(
                key = null,
                label = allLabel,
                count = statusRecords.count { it.packageName in allContentPackages },
            ),
        )

        val addedLower = hashSetOf<String>()
        CONTENT_CATEGORY_NAMES.forEach { standardName ->
            val pkgs = resolvePackagesForFeedChip(standardName, groups, profiles)
            chips.add(
                FeedChipOption(
                    key = standardName,
                    label = standardName,
                    count = statusRecords.count { it.packageName in pkgs },
                ),
            )
            addedLower.add(standardName.lowercase())
        }

        groups
            .filter { it.isContentFeed && it.name.lowercase() !in addedLower }
            .sortedBy { it.name.lowercase() }
            .forEach { customGroup ->
                chips.add(
                    FeedChipOption(
                        key = customGroup.name,
                        label = customGroup.name,
                        count = statusRecords.count { it.packageName in customGroup.memberPackages },
                    ),
                )
            }

        return chips
    }

    /**
     * Filters captured records for the Feeds screen given the active chip and status tab.
     */
    fun filterFeedRecords(
        records: List<NotificationItem>,
        groups: List<AppGroup>,
        profiles: Map<String, AppProfileItem>,
        selectedChipKey: String?,
        statusTab: NotificationStatus,
    ): List<NotificationItem> {
        val allowedPackages = resolvePackagesForFeedChip(selectedChipKey, groups, profiles)
        if (allowedPackages.isEmpty()) return emptyList()
        return records.filter { it.status == statusTab && it.packageName in allowedPackages }
    }

    /**
     * Computes the exact union of record IDs belonging to any of [selectedGroupNames],
     * avoiding double-counting when an app belongs to multiple selected groups (F-09 #6, F-22 AC-22.5).
     */
    fun countUnionRecordsForGroups(
        records: List<NotificationItem>,
        selectedGroupNames: Set<String>,
        membershipsByGroupName: Map<String, Set<String>>,
    ): Int {
        if (selectedGroupNames.isEmpty()) return 0
        val unionPackages = hashSetOf<String>()
        selectedGroupNames.forEach { name ->
            membershipsByGroupName[name]?.let { unionPackages.addAll(it) }
        }
        if (unionPackages.isEmpty()) return 0
        return records.count { it.packageName in unionPackages }
    }
}
