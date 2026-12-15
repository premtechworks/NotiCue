package dev.premtechworks.noticue.domain.apps

import java.text.Collator
import java.util.Locale

/**
 * One app entry in the history-derived Apps directory (SPEC.md F-34, PR-13; DESIGN.md D-17).
 */
data class AppDirectoryEntry(
    val packageName: String,
    val appLabel: String,
    val notificationCount: Int,
)

/**
 * Pure domain logic for the Apps directory (SPEC.md F-34, AC-34.1, AC-34.2; DESIGN.md D-17).
 *
 * - Keeps strictly entries with stored notification history (`notificationCount > 0`).
 * - Normalizes blank labels to the package name so every row has a readable label.
 * - Sorts by label using locale-aware [Collator] with deterministic package-name tie-breaking.
 * - Filters by case-insensitive substring match against either label or package name.
 */
object AppsDirectoryLogic {

    fun normalizeAndSort(
        entries: List<AppDirectoryEntry>,
        locale: Locale = Locale.getDefault(),
    ): List<AppDirectoryEntry> {
        if (entries.isEmpty()) return emptyList()

        val normalized = entries
            .asSequence()
            .filter { it.notificationCount > 0 && it.packageName.isNotBlank() }
            .map { entry ->
                val cleanLabel = entry.appLabel.trim().ifEmpty { entry.packageName }
                if (cleanLabel == entry.appLabel) entry else entry.copy(appLabel = cleanLabel)
            }
            .toList()

        val primaryCollator = Collator.getInstance(locale).apply {
            strength = Collator.SECONDARY
        }
        val tertiaryCollator = Collator.getInstance(locale).apply {
            strength = Collator.TERTIARY
        }

        return normalized.sortedWith { a, b ->
            val primary = primaryCollator.compare(a.appLabel, b.appLabel)
            if (primary != 0) {
                primary
            } else {
                val tertiary = tertiaryCollator.compare(a.appLabel, b.appLabel)
                if (tertiary != 0) tertiary else a.packageName.compareTo(b.packageName)
            }
        }
    }

    fun filter(
        sortedEntries: List<AppDirectoryEntry>,
        query: String,
    ): List<AppDirectoryEntry> {
        val needle = query.trim()
        if (needle.isEmpty()) return sortedEntries
        return sortedEntries.filter { entry ->
            entry.appLabel.contains(needle, ignoreCase = true) ||
                entry.packageName.contains(needle, ignoreCase = true)
        }
    }
}
