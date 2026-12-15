package dev.premtechworks.noticue.domain.retention

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

/**
 * JVM unit tests for [RetentionPolicy] and [RetentionSweepResult]
 * covering SPEC.md F-08, F-09, and Q-06.
 */
class RetentionPolicyTest {

    @Test
    fun F08_cutoffMillis_computesExactDayBoundaries() {
        val now = 1_700_000_000_000L
        assertEquals(now - 7L * RetentionPolicy.MILLIS_PER_DAY, RetentionPolicy.cutoffMillis(now, 7))
        assertEquals(now - 14L * RetentionPolicy.MILLIS_PER_DAY, RetentionPolicy.cutoffMillis(now, 14))
        assertEquals(now - 30L * RetentionPolicy.MILLIS_PER_DAY, RetentionPolicy.cutoffMillis(now, 30))
        assertEquals(now - 60L * RetentionPolicy.MILLIS_PER_DAY, RetentionPolicy.cutoffMillis(now, 60))
    }

    @Test
    fun F08_cutoffMillis_clampsNonPositiveDaysAndNeverGoesNegative() {
        val now = 10_000L
        assertEquals(0L, RetentionPolicy.cutoffMillis(now, 14))

        val largeNow = 5L * RetentionPolicy.MILLIS_PER_DAY
        assertEquals(4L * RetentionPolicy.MILLIS_PER_DAY, RetentionPolicy.cutoffMillis(largeNow, 0))
        assertEquals(4L * RetentionPolicy.MILLIS_PER_DAY, RetentionPolicy.cutoffMillis(largeNow, -5))
    }

    @Test
    fun F09_Q06_systemPackagesContainsExplicitOsOwnedSet() {
        assertEquals(setOf("android", "com.android.systemui"), RetentionPolicy.SYSTEM_PACKAGES)
    }

    @Test
    fun F08_defaultsAndAllowedOptionsMatchSpec() {
        assertEquals(7, RetentionPolicy.DEFAULT_AUTO_DISMISS_DAYS)
        assertEquals(14, RetentionPolicy.DEFAULT_RETENTION_DAYS)
        assertEquals(2000, RetentionPolicy.DEFAULT_HISTORY_LIMIT)
        assertEquals(60, RetentionPolicy.DEFAULT_LOCK_TIMEOUT_SECONDS)
        assertEquals(listOf(7, 14, 30, 60), RetentionPolicy.ALLOWED_RETENTION_DAYS)
        assertTrue(RetentionPolicy.DEFAULT_AUTO_DISMISS_DAYS in RetentionPolicy.ALLOWED_AUTO_DISMISS_DAYS)
    }

    @Test
    fun D12_formatByteSize_formatsBytesKilobytesAndMegabytes() {
        val previousLocale = Locale.getDefault()
        try {
            Locale.setDefault(Locale.US)
            assertEquals("0 B", RetentionPolicy.formatByteSize(0))
            assertEquals("0 B", RetentionPolicy.formatByteSize(-100))
            assertEquals("512 B", RetentionPolicy.formatByteSize(512))
            assertEquals("1.5 KB", RetentionPolicy.formatByteSize(1536))
            assertEquals("2.00 MB", RetentionPolicy.formatByteSize(2L * 1024L * 1024L))
        } finally {
            Locale.setDefault(previousLocale)
        }
    }

    @Test
    fun F08_sweepResultTotalsAggregateCorrectly() {
        val result = RetentionSweepResult(
            autoDismissedCount = 3,
            deletedByAgeCount = 4,
            trimmedByLimitCount = 2,
        )
        assertEquals(6, result.totalDeleted)
        assertEquals(9, result.totalAffected)
    }
}
