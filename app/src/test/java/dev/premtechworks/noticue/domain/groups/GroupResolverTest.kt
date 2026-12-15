package dev.premtechworks.noticue.domain.groups

import dev.premtechworks.noticue.domain.model.AppGroup
import dev.premtechworks.noticue.domain.model.AppProfileItem
import dev.premtechworks.noticue.domain.model.GroupNameValidation
import dev.premtechworks.noticue.domain.model.NotificationItem
import dev.premtechworks.noticue.domain.model.NotificationStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM unit tests for App Groups, Derived Categories, and Feeds filtering
 * (SPEC.md F-22, F-23, F-24, F-09).
 */
class GroupResolverTest {

    private fun group(
        id: Long,
        name: String,
        isDefault: Boolean = false,
        isContentFeed: Boolean = false,
        members: Set<String> = emptySet(),
    ) = AppGroup(
        id = id,
        name = name,
        isDefault = isDefault,
        isContentFeed = isContentFeed,
        createdAt = 1_000L,
        memberPackages = members,
    )

    private fun profile(
        pkg: String,
        label: String = pkg,
        category: String = "Other",
        isContent: Boolean = false,
        hasGroupOverride: Boolean = false,
    ) = AppProfileItem(
        packageName = pkg,
        label = label,
        derivedCategory = category,
        isSuppressed = false,
        isContent = isContent,
        firstSeenAt = 1_000L,
        lastSeenAt = 2_000L,
        hasGroupOverride = hasGroupOverride,
    )

    private fun record(
        id: Long,
        pkg: String,
        status: NotificationStatus = NotificationStatus.ACTIVE,
    ) = NotificationItem(
        id = id,
        sbnKey = "0|$pkg|$id|null|1000",
        packageName = pkg,
        appLabel = pkg,
        postedAt = 1_000L + id,
        capturedAt = 1_000L + id,
        updatedAt = 1_000L + id,
        title = "Title $id",
        body = "Body $id",
        stackCount = null,
        isGroupSummary = false,
        groupKey = null,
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
    fun f22_ac22_1_validateGroupName_rejectsEmptyReservedAndDuplicates() {
        val existing = listOf(
            group(id = 1L, name = "Work"),
            group(id = 2L, name = "News", isDefault = true, isContentFeed = true),
        )

        assertEquals(GroupNameValidation.Empty, GroupResolver.validateGroupName("   ", existing))
        assertEquals(GroupNameValidation.ReservedAll, GroupResolver.validateGroupName("All", existing))
        assertEquals(GroupNameValidation.ReservedAll, GroupResolver.validateGroupName("  all ", existing))
        assertEquals(GroupNameValidation.Duplicate, GroupResolver.validateGroupName("work", existing))
        assertEquals(
            GroupNameValidation.Valid("Work"),
            GroupResolver.validateGroupName(" Work ", existing, editingGroupId = 1L),
        )
        assertEquals(
            GroupNameValidation.Valid("Finance"),
            GroupResolver.validateGroupName("  Finance  ", existing),
        )
    }

    @Test
    fun f22_ac22_5_and_f09_multiGroupUnionDoesNotDoubleCount() {
        val groups = listOf(
            group(id = 1L, name = "Work", members = setOf("com.mail", "com.chat")),
            group(id = 2L, name = "Urgent", members = setOf("com.chat", "com.bank")),
        )
        val memberships = GroupResolver.resolveGroupMemberships(groups, emptyList())
        val records = listOf(
            record(1L, "com.mail"),
            record(2L, "com.chat"),
            record(3L, "com.chat"),
            record(4L, "com.bank"),
            record(5L, "com.other"),
        )

        val unionCount = GroupResolver.countUnionRecordsForGroups(
            records = records,
            selectedGroupNames = setOf("Work", "Urgent"),
            membershipsByGroupName = memberships,
        )

        // com.mail (1) + com.chat (2, counted once) + com.bank (1) = 4
        assertEquals(4, unionCount)
    }

    @Test
    fun f23_ac23_3_userOverridePreventsDerivedCategoryFallback() {
        val groups = listOf(
            group(id = 1L, name = "News", isDefault = true, isContentFeed = true, members = emptySet()),
            group(id = 2L, name = "Work", isDefault = false, isContentFeed = false, members = setOf("com.daily.news")),
        )
        val profiles = mapOf(
            // User explicitly moved com.daily.news out of News into Work
            "com.daily.news" to profile(
                pkg = "com.daily.news",
                category = "News",
                isContent = true,
                hasGroupOverride = true,
            ),
            // Newly seen app with no override yet still resolves via derived category
            "com.podcasts" to profile(
                pkg = "com.podcasts",
                category = "Audio",
                isContent = true,
                hasGroupOverride = false,
            ),
        )

        val feedPackages = GroupResolver.resolveContentFeedPackages(groups, profiles)
        assertFalse("Overridden news app removed from News should not remain in Feeds", "com.daily.news" in feedPackages)
        assertTrue("Un-overridden Audio app should appear in Feeds", "com.podcasts" in feedPackages)
    }

    @Test
    fun f24_ac24_1_to_ac24_4_feedsIncludesContentCategoriesAndCustomFeedGroups() {
        val groups = listOf(
            group(id = 1L, name = "News", isDefault = true, isContentFeed = true, members = setOf("com.news")),
            group(id = 2L, name = "Tech Blogs", isDefault = false, isContentFeed = true, members = setOf("com.blog")),
            group(id = 3L, name = "Work", isDefault = false, isContentFeed = false, members = setOf("com.work")),
        )
        val profiles = mapOf(
            "com.news" to profile("com.news", category = "News", isContent = true),
            "com.blog" to profile("com.blog", category = "Other", isContent = false, hasGroupOverride = true),
            "com.work" to profile("com.work", category = "Productivity", isContent = false),
            "com.video" to profile("com.video", category = "Video", isContent = true),
        )
        val records = listOf(
            record(1L, "com.news", NotificationStatus.ACTIVE),
            record(2L, "com.blog", NotificationStatus.ACTIVE),
            record(3L, "com.work", NotificationStatus.ACTIVE),
            record(4L, "com.video", NotificationStatus.DISMISSED),
        )

        val chips = GroupResolver.buildFeedChips(
            allRecords = records,
            groups = groups,
            profiles = profiles,
            statusTab = NotificationStatus.ACTIVE,
        )

        // Order: All, News, Audio, Video, Images, then custom content-enabled groups
        assertEquals(listOf("All", "News", "Audio", "Video", "Images", "Tech Blogs"), chips.map { it.label })
        assertEquals(2, chips.first { it.key == null }.count) // com.news + com.blog (active)
        assertEquals(1, chips.first { it.key == "News" }.count)
        assertEquals(1, chips.first { it.key == "Tech Blogs" }.count)

        val activeAll = GroupResolver.filterFeedRecords(records, groups, profiles, null, NotificationStatus.ACTIVE)
        assertEquals(listOf(1L, 2L), activeAll.map { it.id })

        val activeTechBlogs = GroupResolver.filterFeedRecords(records, groups, profiles, "Tech Blogs", NotificationStatus.ACTIVE)
        assertEquals(listOf(2L), activeTechBlogs.map { it.id })

        val dismissedVideo = GroupResolver.filterFeedRecords(records, groups, profiles, "Video", NotificationStatus.DISMISSED)
        assertEquals(listOf(4L), dismissedVideo.map { it.id })
    }
}
