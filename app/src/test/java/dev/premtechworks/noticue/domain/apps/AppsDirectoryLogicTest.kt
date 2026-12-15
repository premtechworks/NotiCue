package dev.premtechworks.noticue.domain.apps

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

class AppsDirectoryLogicTest {

    @Test
    fun normalizeAndSort_usesLocaleCollationAndDeterministicTieBreak() {
        val raw = listOf(
            AppDirectoryEntry(packageName = "com.zeta", appLabel = "Zoom", notificationCount = 3),
            AppDirectoryEntry(packageName = "com.e.accent", appLabel = "Éclair", notificationCount = 2),
            AppDirectoryEntry(packageName = "com.alpha", appLabel = "alpha", notificationCount = 5),
            AppDirectoryEntry(packageName = "com.e.plain", appLabel = "Ebook", notificationCount = 1),
            AppDirectoryEntry(packageName = "com.beta.b", appLabel = "Calendar", notificationCount = 4),
            AppDirectoryEntry(packageName = "com.beta.a", appLabel = "Calendar", notificationCount = 1),
        )

        val sorted = AppsDirectoryLogic.normalizeAndSort(raw, Locale.US)

        assertEquals(
            listOf(
                "com.alpha",
                "com.beta.a",
                "com.beta.b",
                "com.e.plain",
                "com.e.accent",
                "com.zeta",
            ),
            sorted.map { it.packageName },
        )
    }

    @Test
    fun normalizeAndSort_excludesZeroCountAndFallsBackBlankLabelToPackage() {
        val raw = listOf(
            AppDirectoryEntry(packageName = "com.empty", appLabel = "Empty", notificationCount = 0),
            AppDirectoryEntry(packageName = "com.blank.label", appLabel = "   ", notificationCount = 4),
            AppDirectoryEntry(packageName = "", appLabel = "NoPkg", notificationCount = 2),
        )

        val sorted = AppsDirectoryLogic.normalizeAndSort(raw, Locale.US)

        assertEquals(1, sorted.size)
        assertEquals("com.blank.label", sorted.single().appLabel)
        assertEquals(4, sorted.single().notificationCount)
    }

    @Test
    fun filter_matchesLabelOrPackageSubstringCaseInsensitively() {
        val sorted = AppsDirectoryLogic.normalizeAndSort(
            listOf(
                AppDirectoryEntry(packageName = "com.google.android.gm", appLabel = "Gmail", notificationCount = 12),
                AppDirectoryEntry(packageName = "org.thoughtcrime.securesms", appLabel = "Signal", notificationCount = 7),
                AppDirectoryEntry(packageName = "com.whatsapp", appLabel = "WhatsApp", notificationCount = 20),
            ),
            Locale.US,
        )

        assertEquals(listOf("com.google.android.gm"), AppsDirectoryLogic.filter(sorted, "GMA").map { it.packageName })
        assertEquals(
            listOf("org.thoughtcrime.securesms"),
            AppsDirectoryLogic.filter(sorted, "thoughtcrime").map { it.packageName },
        )
        assertEquals(sorted, AppsDirectoryLogic.filter(sorted, "   "))
        assertTrue(AppsDirectoryLogic.filter(sorted, "nonexistent").isEmpty())
    }
}
