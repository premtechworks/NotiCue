package dev.premtechworks.noticue.feature.search

import dev.premtechworks.noticue.domain.model.NotificationItem

/**
 * Pure offline, in-memory decrypted notification matcher (SPEC.md F-25, PR-02, PR-05).
 *
 * - Multi-word queries are ANDed across title, body, and app label (AC-25.2).
 * - Matching is case-insensitive and prefix/substring aware (AC-25.3).
 * - Any extracted OTP code is stripped before matching so searching cannot confirm a guessed code (PR-05).
 */
object SearchEngine {

    private val WHITESPACE_REGEX = Regex("\\s+")

    fun tokenizeQuery(rawQuery: String): List<String> {
        return rawQuery.trim()
            .split(WHITESPACE_REGEX)
            .map { it.lowercase() }
            .filter { it.isNotEmpty() }
            .distinct()
    }

    /**
     * Removes any stored OTP digits from searchable text while masking is active (PR-05).
     */
    fun stripOtpDigits(text: String?, otpCode: String?): String {
        if (text.isNullOrEmpty()) return ""
        if (otpCode.isNullOrBlank()) return text
        return text.replace(otpCode, " ")
    }

    /**
     * Masks an extracted OTP code in displayed text with a fixed-width mask (SPEC.md PR-05, F-27).
     */
    fun maskOtpInText(text: String?, otpCode: String?): String? {
        if (text == null) return null
        if (otpCode.isNullOrBlank()) return text
        return text.replace(otpCode, OTP_MASK)
    }

    fun matches(item: NotificationItem, terms: List<String>): Boolean {
        if (terms.isEmpty()) return false
        val searchableApp = item.appLabel
        val searchableTitle = stripOtpDigits(item.title, item.otpCode)
        val searchableBody = stripOtpDigits(item.body, item.otpCode)

        return terms.all { term ->
            searchableApp.contains(term, ignoreCase = true) ||
                searchableTitle.contains(term, ignoreCase = true) ||
                searchableBody.contains(term, ignoreCase = true)
        }
    }

    fun filterAndRank(
        items: List<NotificationItem>,
        rawQuery: String,
    ): List<NotificationItem> {
        val terms = tokenizeQuery(rawQuery)
        if (terms.isEmpty()) return emptyList()
        return items
            .asSequence()
            .filter { matches(it, terms) }
            .sortedByDescending { it.updatedAt }
            .toList()
    }

    /**
     * Returns sorted, merged, non-overlapping highlight index ranges for [terms] inside [text] (AC-25.4).
     */
    fun findHighlightRanges(text: String, terms: List<String>): List<IntRange> {
        if (text.isEmpty() || terms.isEmpty()) return emptyList()
        val lower = text.lowercase()
        val rawRanges = mutableListOf<IntRange>()

        for (term in terms) {
            if (term.isEmpty()) continue
            var startIndex = lower.indexOf(term)
            while (startIndex >= 0) {
                rawRanges.add(startIndex until (startIndex + term.length))
                startIndex = lower.indexOf(term, startIndex + term.length)
            }
        }
        if (rawRanges.isEmpty()) return emptyList()

        rawRanges.sortBy { it.first }
        val merged = mutableListOf<IntRange>()
        var current = rawRanges.first()
        for (i in 1 until rawRanges.size) {
            val next = rawRanges[i]
            if (next.first <= current.last + 1) {
                current = current.first..maxOf(current.last, next.last)
            } else {
                merged.add(current)
                current = next
            }
        }
        merged.add(current)
        return merged
    }

    const val OTP_MASK = "••••••"
}
