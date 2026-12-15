package dev.premtechworks.noticue.domain.insights

import java.time.Instant
import java.time.ZoneId
import kotlin.math.roundToInt

/**
 * Supported local-day reporting ranges for Insights (SPEC.md F-32; DESIGN.md D-14).
 */
enum class InsightsRange(val daysInclusive: Long) {
    TODAY(daysInclusive = 1L),
    SEVEN_DAYS(daysInclusive = 7L),
    THIRTY_DAYS(daysInclusive = 30L),
}

/**
 * Pure count-only per-app aggregate returned by the SQLite GROUP BY query (SPEC.md F-32, PR-10).
 * Intentionally carries no notification titles, bodies, or OTP values.
 */
data class InsightsAppAggregate(
    val packageName: String,
    val appLabel: String,
    val totalCount: Int,
    val suppressedCount: Int,
)

/**
 * Presentation model for one app in both the Insights bar chart and full ranked list (F-33).
 */
data class InsightAppRow(
    val packageName: String,
    val appLabel: String,
    val totalCount: Int,
    val suppressedCount: Int,
    val sharePercent: Int,
    val barFraction: Float,
)

/**
 * Aggregate bucket for apps ranked below the top 8 chart slots (SPEC.md F-33 AC-33.2).
 */
data class InsightOtherBucket(
    val appCount: Int,
    val totalCount: Int,
    val suppressedCount: Int,
    val sharePercent: Int,
    val barFraction: Float,
    val apps: List<InsightAppRow>,
)

/**
 * Complete computed Insights snapshot for one [InsightsRange] (SPEC.md F-32, F-33; DESIGN.md D-14).
 */
data class InsightsSummary(
    val range: InsightsRange,
    val rangeStartMillis: Long,
    val totalCount: Int,
    val totalSuppressedCount: Int,
    val topChartRows: List<InsightAppRow>,
    val otherBucket: InsightOtherBucket?,
    val rankedApps: List<InsightAppRow>,
)

/**
 * Pure JVM domain calculator for Insights local-day range boundaries, ranking, share percentages,
 * bar scaling, and TalkBack summary text (SPEC.md F-32, F-33, PR-10; DESIGN.md §7.5, D-14).
 */
object InsightsCalculator {

    const val MAX_CHART_APPS: Int = 8
    private const val MIN_VISIBLE_BAR_FRACTION: Float = 0.04f

    /**
     * Computes the inclusive start epoch millis for [range] using local calendar day boundaries
     * in [zoneId] (SPEC.md F-32 AC-32.1; DESIGN.md §7.5).
     *
     * - TODAY: start of today (00:00 local time)
     * - SEVEN_DAYS: start of the day 6 days before today (7 local calendar days inclusive)
     * - THIRTY_DAYS: start of the day 29 days before today (30 local calendar days inclusive)
     */
    fun computeRangeStartMillis(
        range: InsightsRange,
        nowMillis: Long,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): Long {
        val localToday = Instant.ofEpochMilli(nowMillis).atZone(zoneId).toLocalDate()
        val startDate = localToday.minusDays(range.daysInclusive - 1L)
        return startDate.atStartOfDay(zoneId).toInstant().toEpochMilli()
    }

    /**
     * Builds an [InsightsSummary] from database-aggregated per-app counts.
     *
     * - Preserves strict count-descending order with case-insensitive label tie-breaking so chart
     *   order always matches the full ranked list (AC-33.1).
     * - Sums totals directly from rows so totals reconcile with the per-app breakdown (AC-32.2).
     * - Groups apps beyond [MAX_CHART_APPS] into [InsightOtherBucket] only when more than 8 apps
     *   exist (AC-33.2, D-14 single-app state).
     */
    fun buildSummary(
        range: InsightsRange,
        rangeStartMillis: Long,
        aggregates: List<InsightsAppAggregate>,
    ): InsightsSummary {
        val sorted = aggregates
            .filter { it.totalCount > 0 }
            .sortedWith(
                compareByDescending<InsightsAppAggregate> { it.totalCount }
                    .thenBy { it.appLabel.lowercase() }
                    .thenBy { it.packageName },
            )

        if (sorted.isEmpty()) {
            return InsightsSummary(
                range = range,
                rangeStartMillis = rangeStartMillis,
                totalCount = 0,
                totalSuppressedCount = 0,
                topChartRows = emptyList(),
                otherBucket = null,
                rankedApps = emptyList(),
            )
        }

        val totalCount = sorted.sumOf { it.totalCount }
        val totalSuppressedCount = sorted.sumOf { it.suppressedCount.coerceAtLeast(0) }

        val topAggregates = sorted.take(MAX_CHART_APPS)
        val remainingAggregates = if (sorted.size > MAX_CHART_APPS) {
            sorted.drop(MAX_CHART_APPS)
        } else {
            emptyList()
        }
        val otherTotalCount = remainingAggregates.sumOf { it.totalCount }

        val maxBarCount = maxOf(
            topAggregates.maxOf { it.totalCount },
            otherTotalCount,
        ).coerceAtLeast(1)

        val rankedRows = sorted.map { agg ->
            InsightAppRow(
                packageName = agg.packageName,
                appLabel = agg.appLabel.ifBlank { agg.packageName },
                totalCount = agg.totalCount,
                suppressedCount = agg.suppressedCount.coerceAtLeast(0),
                sharePercent = computeSharePercent(agg.totalCount, totalCount),
                barFraction = computeBarFraction(agg.totalCount, maxBarCount),
            )
        }

        val topChartRows = rankedRows.take(MAX_CHART_APPS)
        val otherBucket = if (remainingAggregates.isNotEmpty()) {
            val otherRows = rankedRows.drop(MAX_CHART_APPS)
            InsightOtherBucket(
                appCount = otherRows.size,
                totalCount = otherTotalCount,
                suppressedCount = otherRows.sumOf { it.suppressedCount },
                sharePercent = computeSharePercent(otherTotalCount, totalCount),
                barFraction = computeBarFraction(otherTotalCount, maxBarCount),
                apps = otherRows,
            )
        } else {
            null
        }

        return InsightsSummary(
            range = range,
            rangeStartMillis = rangeStartMillis,
            totalCount = totalCount,
            totalSuppressedCount = totalSuppressedCount,
            topChartRows = topChartRows,
            otherBucket = otherBucket,
            rankedApps = rankedRows,
        )
    }

    /**
     * Builds the screen-reader text summary of the bar chart as a list of app and count pairs
     * (SPEC.md F-33 AC-33.3; DESIGN.md D-14).
     */
    fun buildChartAccessibilitySummary(
        summary: InsightsSummary,
        prefix: String,
        otherLabel: String,
    ): String {
        if (summary.topChartRows.isEmpty()) return ""
        val entries = buildList {
            summary.topChartRows.forEach { row ->
                add("${row.appLabel} ${row.totalCount}")
            }
            summary.otherBucket?.let { other ->
                add("$otherLabel ${other.totalCount}")
            }
        }
        return "$prefix: ${entries.joinToString(", ")}"
    }

    private fun computeSharePercent(count: Int, total: Int): Int {
        if (total <= 0 || count <= 0) return 0
        return ((count.toDouble() / total.toDouble()) * 100.0)
            .roundToInt()
            .coerceIn(0, 100)
    }

    private fun computeBarFraction(count: Int, maxCount: Int): Float {
        if (maxCount <= 0 || count <= 0) return 0f
        return (count.toFloat() / maxCount.toFloat()).coerceIn(MIN_VISIBLE_BAR_FRACTION, 1f)
    }
}
