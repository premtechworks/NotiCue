package dev.premtechworks.noticue.domain.insights

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Pure JVM unit tests for Stage 9 Insights local-day boundaries, totals reconciliation,
 * top-8 + Other bucketing, single-app state, empty range, and TalkBack summary formatting
 * (SPEC.md F-32 AC-32.1..32.2, F-33 AC-33.1..33.4; DESIGN.md D-14, §7.5).
 */
class InsightsCalculatorTest {

    @Test
    fun computeRangeStartMillis_respectsLocalDayBoundariesInNonUtcZone() {
        val zone = ZoneId.of("Asia/Kolkata") // UTC+05:30
        val now = ZonedDateTime.of(LocalDateTime.of(2026, 5, 15, 1, 30), zone)
            .toInstant()
            .toEpochMilli()

        val expectedTodayStart = ZonedDateTime.of(LocalDateTime.of(2026, 5, 15, 0, 0), zone)
            .toInstant()
            .toEpochMilli()
        val expectedSevenDayStart = ZonedDateTime.of(LocalDateTime.of(2026, 5, 9, 0, 0), zone)
            .toInstant()
            .toEpochMilli()
        val expectedThirtyDayStart = ZonedDateTime.of(LocalDateTime.of(2026, 4, 16, 0, 0), zone)
            .toInstant()
            .toEpochMilli()

        assertEquals(expectedTodayStart, InsightsCalculator.computeRangeStartMillis(InsightsRange.TODAY, now, zone))
        assertEquals(expectedSevenDayStart, InsightsCalculator.computeRangeStartMillis(InsightsRange.SEVEN_DAYS, now, zone))
        assertEquals(expectedThirtyDayStart, InsightsCalculator.computeRangeStartMillis(InsightsRange.THIRTY_DAYS, now, zone))
    }

    @Test
    fun computeRangeStartMillis_handlesDaylightSavingSpringForwardCorrectly() {
        val zone = ZoneId.of("America/New_York")
        // 2026-03-08 is US DST spring forward; 2026-03-10 minus 6 days = 2026-03-04 (standard time)
        val now = ZonedDateTime.of(LocalDateTime.of(2026, 3, 10, 14, 0), zone)
            .toInstant()
            .toEpochMilli()

        val expectedSevenDayStart = ZonedDateTime.of(LocalDateTime.of(2026, 3, 4, 0, 0), zone)
            .toInstant()
            .toEpochMilli()

        assertEquals(
            expectedSevenDayStart,
            InsightsCalculator.computeRangeStartMillis(InsightsRange.SEVEN_DAYS, now, zone),
        )
    }

    @Test
    fun buildSummary_emptyAggregates_returnsZeroTotalsAndEmptyLists() {
        val summary = InsightsCalculator.buildSummary(
            range = InsightsRange.TODAY,
            rangeStartMillis = 1_000L,
            aggregates = emptyList(),
        )

        assertEquals(0, summary.totalCount)
        assertEquals(0, summary.totalSuppressedCount)
        assertTrue(summary.topChartRows.isEmpty())
        assertTrue(summary.rankedApps.isEmpty())
        assertNull(summary.otherBucket)
        assertEquals("", InsightsCalculator.buildChartAccessibilitySummary(summary, "Top apps", "Other"))
    }

    @Test
    fun buildSummary_singleApp_producesOneBarAndNoOtherBucket() {
        val summary = InsightsCalculator.buildSummary(
            range = InsightsRange.SEVEN_DAYS,
            rangeStartMillis = 1_000L,
            aggregates = listOf(
                InsightsAppAggregate(
                    packageName = "com.example.mail",
                    appLabel = "Mail",
                    totalCount = 7,
                    suppressedCount = 2,
                ),
            ),
        )

        assertEquals(7, summary.totalCount)
        assertEquals(2, summary.totalSuppressedCount)
        assertEquals(1, summary.topChartRows.size)
        assertEquals(1, summary.rankedApps.size)
        assertNull(summary.otherBucket)
        assertEquals(100, summary.topChartRows.first().sharePercent)
        assertEquals(1.0f, summary.topChartRows.first().barFraction, 0.0001f)
    }

    @Test
    fun buildSummary_exactlyEightApps_hasNoOtherBucketAndDeterministicOrdering() {
        val aggregates = listOf(
            InsightsAppAggregate("pkg.b", "Bravo", totalCount = 5, suppressedCount = 1),
            InsightsAppAggregate("pkg.a", "Alpha", totalCount = 5, suppressedCount = 0),
            InsightsAppAggregate("pkg.c", "Charlie", totalCount = 12, suppressedCount = 4),
            InsightsAppAggregate("pkg.d", "Delta", totalCount = 3, suppressedCount = 0),
            InsightsAppAggregate("pkg.e", "Echo", totalCount = 2, suppressedCount = 1),
            InsightsAppAggregate("pkg.f", "Foxtrot", totalCount = 2, suppressedCount = 0),
            InsightsAppAggregate("pkg.g", "Golf", totalCount = 1, suppressedCount = 0),
            InsightsAppAggregate("pkg.h", "Hotel", totalCount = 1, suppressedCount = 1),
        )

        val summary = InsightsCalculator.buildSummary(
            range = InsightsRange.THIRTY_DAYS,
            rangeStartMillis = 500L,
            aggregates = aggregates,
        )

        assertEquals(31, summary.totalCount)
        assertEquals(7, summary.totalSuppressedCount)
        assertEquals(8, summary.topChartRows.size)
        assertNull(summary.otherBucket)
        // Strict count-descending + label-ascending tie-breaker, matching chart & list order (AC-33.1)
        assertEquals(
            listOf("Charlie", "Alpha", "Bravo", "Delta", "Echo", "Foxtrot", "Golf", "Hotel"),
            summary.rankedApps.map { it.appLabel },
        )
        assertEquals(summary.rankedApps, summary.topChartRows)
        assertEquals(summary.totalCount, summary.rankedApps.sumOf { it.totalCount })
        assertEquals(summary.totalSuppressedCount, summary.rankedApps.sumOf { it.suppressedCount })
    }

    @Test
    fun buildSummary_moreThanEightApps_groupsRemainderIntoOtherAndScalesBarsSafely() {
        // 15 apps each with count 2 => top 8 each have 2, Other has 7 apps * 2 = 14 (> top bar count 2)
        val aggregates = (1..15).map { idx ->
            InsightsAppAggregate(
                packageName = "com.example.app$idx",
                appLabel = "App ${idx.toString().padStart(2, '0')}",
                totalCount = 2,
                suppressedCount = if (idx % 2 == 0) 1 else 0,
            )
        }

        val summary = InsightsCalculator.buildSummary(
            range = InsightsRange.THIRTY_DAYS,
            rangeStartMillis = 0L,
            aggregates = aggregates,
        )

        assertEquals(30, summary.totalCount)
        assertEquals(7, summary.totalSuppressedCount)
        assertEquals(8, summary.topChartRows.size)
        assertEquals(15, summary.rankedApps.size)

        val other = summary.otherBucket
        assertNotNull(other)
        requireNotNull(other)
        assertEquals(7, other.appCount)
        assertEquals(14, other.totalCount)
        assertEquals(3, other.suppressedCount) // indices 10, 12, 14
        assertEquals(47, other.sharePercent) // round(14 / 30 * 100) = 47
        assertEquals(7, other.apps.size)
        // Other has the largest bar (14), so Other bar is 1.0 and top bars scale relative to 14
        assertEquals(1.0f, other.barFraction, 0.0001f)
        assertTrue(summary.topChartRows.all { it.barFraction in 0.04f..1.0f })
        assertEquals(2f / 14f, summary.topChartRows.first().barFraction, 0.0001f)
    }

    @Test
    fun buildChartAccessibilitySummary_listsTopAppsAndOtherCountPairs() {
        val aggregates = (1..10).map { idx ->
            InsightsAppAggregate(
                packageName = "pkg.$idx",
                appLabel = "App$idx",
                totalCount = 11 - idx, // 10, 9, 8, 7, 6, 5, 4, 3, 2, 1
                suppressedCount = 0,
            )
        }

        val summary = InsightsCalculator.buildSummary(
            range = InsightsRange.SEVEN_DAYS,
            rangeStartMillis = 0L,
            aggregates = aggregates,
        )

        val text = InsightsCalculator.buildChartAccessibilitySummary(
            summary = summary,
            prefix = "Top apps",
            otherLabel = "Other",
        )

        assertEquals(
            "Top apps: App1 10, App2 9, App3 8, App4 7, App5 6, App6 5, App7 4, App8 3, Other 3",
            text,
        )
    }
}
