package dev.premtechworks.noticue.feature.rules

import dev.premtechworks.noticue.domain.model.AppProfileItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Unit tests for merging installed launchable apps with persisted Room app profiles
 * in AppRulesViewModel (SPEC.md F-21, §5.2, PR-13).
 */
class AppRulesMergeTest {

    @Test
    fun `merges installed apps with persisted rules preserving suppression and upgrading raw labels`() {
        val installed = listOf(
            AppProfileItem(
                packageName = "com.example.chat",
                label = "ChatApp",
                derivedCategory = "Social",
                isSuppressed = false,
                isContent = false,
                firstSeenAt = 0L,
                lastSeenAt = 0L,
            ),
            AppProfileItem(
                packageName = "com.example.music",
                label = "MusicPlayer",
                derivedCategory = "Audio",
                isSuppressed = false,
                isContent = true,
                firstSeenAt = 0L,
                lastSeenAt = 0L,
            ),
        )
        val persisted = listOf(
            // Previously persisted with raw package name fallback before <queries> visibility
            AppProfileItem(
                packageName = "com.example.chat",
                label = "com.example.chat",
                derivedCategory = "Other",
                isSuppressed = true,
                isContent = false,
                firstSeenAt = 100L,
                lastSeenAt = 200L,
            ),
            // System package without launcher icon that posted a notification
            AppProfileItem(
                packageName = "com.android.systemui",
                label = "System UI",
                derivedCategory = "Other",
                isSuppressed = false,
                isContent = false,
                firstSeenAt = 50L,
                lastSeenAt = 60L,
            ),
        )

        val merged = AppRulesViewModel.mergeAppProfiles(
            installed = installed,
            persisted = persisted,
            isPackageInstalled = { pkg -> pkg == "com.android.systemui" },
        )

        assertEquals(3, merged.size)
        // Sorted alphabetically by label: ChatApp, MusicPlayer, System UI
        assertEquals(listOf("ChatApp", "MusicPlayer", "System UI"), merged.map { it.label })

        val chat = merged.first { it.packageName == "com.example.chat" }
        assertTrue(chat.isSuppressed)
        assertEquals("ChatApp", chat.label)
        assertEquals("Social", chat.derivedCategory)

        val music = merged.first { it.packageName == "com.example.music" }
        assertFalse(music.isSuppressed)
        assertTrue(music.isContent)
    }

    @Test
    fun `excludes uninstalled apps from persisted rules and restores rule when reinstalled`() {
        val persisted = listOf(
            AppProfileItem(
                packageName = "com.example.removed",
                label = "RemovedApp",
                derivedCategory = "Social",
                isSuppressed = true,
                isContent = false,
                firstSeenAt = 100L,
                lastSeenAt = 200L,
            ),
            AppProfileItem(
                packageName = "com.example.active",
                label = "ActiveApp",
                derivedCategory = "Other",
                isSuppressed = false,
                isContent = false,
                firstSeenAt = 100L,
                lastSeenAt = 200L,
            ),
        )
        val installedWhileRemoved = listOf(
            AppProfileItem(
                packageName = "com.example.active",
                label = "ActiveApp",
                derivedCategory = "Other",
                isSuppressed = false,
                isContent = false,
                firstSeenAt = 0L,
                lastSeenAt = 0L,
            ),
        )

        val whileRemoved = AppRulesViewModel.mergeAppProfiles(
            installed = installedWhileRemoved,
            persisted = persisted,
            isPackageInstalled = { false },
        )
        assertEquals(listOf("com.example.active"), whileRemoved.map { it.packageName })

        // Once the user reinstalls RemovedApp, its persisted suppressed rule seamlessly returns
        val installedAfterReinstall = installedWhileRemoved + AppProfileItem(
            packageName = "com.example.removed",
            label = "RemovedApp",
            derivedCategory = "Social",
            isSuppressed = false,
            isContent = false,
            firstSeenAt = 0L,
            lastSeenAt = 0L,
        )
        val afterReinstall = AppRulesViewModel.mergeAppProfiles(
            installed = installedAfterReinstall,
            persisted = persisted,
            isPackageInstalled = { false },
        )
        assertEquals(listOf("com.example.active", "com.example.removed"), afterReinstall.map { it.packageName })
        assertTrue(afterReinstall.first { it.packageName == "com.example.removed" }.isSuppressed)
    }
}
