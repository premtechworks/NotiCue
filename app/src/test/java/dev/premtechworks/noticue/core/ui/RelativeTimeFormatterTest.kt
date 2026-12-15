package dev.premtechworks.noticue.core.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * JVM unit tests for [RelativeTimeFormatter] bucket boundaries (SPEC.md F-13 AC-13.1..AC-13.4).
 */
class RelativeTimeFormatterTest {

    private val now = 1_700_000_000_000L
    private val second = 1_000L
    private val minute = 60 * second
    private val hour = 60 * minute
    private val day = 24 * hour

    @Test
    fun F13_under60SecondsAndFutureTimestamps_classifyAsJustNow() {
        assertEquals(RelativeTimeBucket.JustNow, RelativeTimeFormatter.classify(now, now))
        assertEquals(RelativeTimeBucket.JustNow, RelativeTimeFormatter.classify(now - 59 * second, now))
        assertEquals(RelativeTimeBucket.JustNow, RelativeTimeFormatter.classify(now + 10 * second, now))
    }

    @Test
    fun F13_minutesHoursDaysAndAbsoluteDateBoundaries() {
        assertEquals(RelativeTimeBucket.Minutes(1), RelativeTimeFormatter.classify(now - minute, now))
        assertEquals(RelativeTimeBucket.Minutes(59), RelativeTimeFormatter.classify(now - (59 * minute + 59 * second), now))

        assertEquals(RelativeTimeBucket.Hours(1), RelativeTimeFormatter.classify(now - hour, now))
        assertEquals(RelativeTimeBucket.Hours(23), RelativeTimeFormatter.classify(now - (23 * hour + 59 * minute), now))

        assertEquals(RelativeTimeBucket.Days(1), RelativeTimeFormatter.classify(now - day, now))
        assertEquals(RelativeTimeBucket.Days(6), RelativeTimeFormatter.classify(now - (6 * day + 23 * hour), now))

        val sevenDaysAgo = now - 7 * day
        assertEquals(
            RelativeTimeBucket.AbsoluteDate(sevenDaysAgo),
            RelativeTimeFormatter.classify(sevenDaysAgo, now),
        )
    }
}
