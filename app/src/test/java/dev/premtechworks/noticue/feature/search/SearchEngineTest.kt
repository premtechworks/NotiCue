package dev.premtechworks.noticue.feature.search

import dev.premtechworks.noticue.domain.model.NotificationItem
import dev.premtechworks.noticue.domain.model.NotificationStatus
import dev.premtechworks.noticue.domain.model.NotificationTag
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM unit tests for offline [SearchEngine] covering SPEC.md F-25 and PR-05 (OTP exclusion & masking).
 */
class SearchEngineTest {

    @Test
    fun F25_multiWordAndMatchingAcrossAppTitleAndBody() {
        val item = sampleItem(
            id = 1L,
            appLabel = "Calendar",
            title = "Dentist appointment",
            body = "Tomorrow at 3pm downtown",
        )

        val matched = SearchEngine.filterAndRank(listOf(item), "calendar dent down")
        assertEquals(1, matched.size)
        assertEquals(1L, matched.first().id)

        val missed = SearchEngine.filterAndRank(listOf(item), "calendar dentist flight")
        assertTrue(missed.isEmpty())
    }

    @Test
    fun PR05_searchingForExtractedOtpDigitsReturnsNoMatch_whileContextWordsStillMatch() {
        val otpItem = sampleItem(
            id = 2L,
            appLabel = "BankAuth",
            title = "Verification code",
            body = "Your one-time passcode is 739204 for sign-in.",
            otpCode = "739204",
            tags = setOf(NotificationTag.OTP),
        )

        // Searching the exact OTP digits must NOT confirm a guessed code (PR-05)
        assertTrue(SearchEngine.filterAndRank(listOf(otpItem), "739204").isEmpty())
        assertTrue(SearchEngine.filterAndRank(listOf(otpItem), "7392").isEmpty())

        // Searching surrounding non-OTP words still finds the notification
        val byContext = SearchEngine.filterAndRank(listOf(otpItem), "BankAuth passcode")
        assertEquals(1, byContext.size)

        // Displayed text masks the extracted OTP code
        val masked = SearchEngine.maskOtpInText(otpItem.body, otpItem.otpCode)
        assertFalse(masked!!.contains("739204"))
        assertTrue(masked.contains(SearchEngine.OTP_MASK))
    }

    @Test
    fun F25_filterAndRankSortsNewestFirst() {
        val older = sampleItem(id = 1L, title = "Invoice #1", updatedAt = 1_000L)
        val newer = sampleItem(id = 2L, title = "Invoice #2", updatedAt = 5_000L)

        val results = SearchEngine.filterAndRank(listOf(older, newer), "invoice")
        assertEquals(listOf(2L, 1L), results.map { it.id })
    }

    @Test
    fun F25_findHighlightRangesMergesAdjacentAndOverlappingMatches() {
        val ranges = SearchEngine.findHighlightRanges(
            text = "Delivery scheduled for delivery tomorrow",
            terms = listOf("delivery", "deliv"),
        )
        assertEquals(listOf(0..7, 23..30), ranges)
    }

    @Test
    fun debounceSearchQueries_rapidTypingFiresOnlyFinalQueryAndClearBypassesDebounce() = runBlocking {
        val raw = MutableStateFlow("")
        val emitted = mutableListOf<String>()

        val collector = launch(start = CoroutineStart.UNDISPATCHED) {
            SearchViewModel.debounceSearchQueries(rawQueries = raw, debounceMillis = 120L)
                .collect { emitted.add(it) }
        }

        // Initial empty state emits immediately without waiting for debounce
        delay(20L)
        assertEquals(listOf(""), emitted)

        // Rapidly type "gmail" faster than the debounce interval — intermediate "g", "gm", etc. must cancel
        raw.value = "g"
        delay(15L)
        raw.value = "gm"
        delay(15L)
        raw.value = "gma"
        delay(15L)
        raw.value = "gmai"
        delay(15L)
        raw.value = "gmail"

        // Wait past debounce window: only "gmail" should have fired
        delay(220L)
        assertEquals(listOf("", "gmail"), emitted)

        // Start a new intermediate query then immediately clear (Backspace/X) before debounce fires
        raw.value = "g"
        delay(20L)
        raw.value = ""
        delay(20L)

        // Clearing must emit "" immediately without waiting 120 ms and without ever firing "g"
        assertEquals(listOf("", "gmail", ""), emitted)
        collector.cancel()
    }

    @Test
    fun F25_activeFilterCountTracksScopeSmartTagAndCategory() {
        assertEquals(0, SearchUiState().activeFilterCount)
        assertEquals(1, SearchUiState(scope = SearchScope.ACTIVE).activeFilterCount)
        assertEquals(1, SearchUiState(selectedSmartTag = NotificationTag.OTP).activeFilterCount)
        assertEquals(1, SearchUiState(selectedGroup = "Audio").activeFilterCount)
        assertEquals(
            3,
            SearchUiState(
                scope = SearchScope.DISMISSED,
                selectedSmartTag = NotificationTag.TRANSACTION,
                selectedGroup = "Finance",
            ).activeFilterCount,
        )
    }

    private fun sampleItem(
        id: Long,
        appLabel: String = "Messages",
        title: String? = "Hello",
        body: String? = "World",
        updatedAt: Long = 10_000L,
        otpCode: String? = null,
        tags: Set<NotificationTag> = emptySet(),
    ) = NotificationItem(
        id = id,
        sbnKey = "0|com.example|$id|null|1000",
        packageName = "com.example",
        appLabel = appLabel,
        postedAt = updatedAt,
        capturedAt = updatedAt,
        updatedAt = updatedAt,
        title = title,
        body = body,
        stackCount = null,
        isGroupSummary = false,
        groupKey = null,
        platformCategory = null,
        status = NotificationStatus.ACTIVE,
        dismissedAt = null,
        removedReason = null,
        hiddenFromShade = false,
        hideReason = null,
        suppressedCount = 0,
        isClearable = true,
        otpCode = otpCode,
        tags = tags,
        matchedRuleIds = emptyList(),
    )
}
