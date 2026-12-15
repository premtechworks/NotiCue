package dev.premtechworks.noticue.domain.retention

import java.util.Locale

/**
 * Pure-Kotlin retention constants and date/cutoff arithmetic (SPEC.md F-08, F-09, Q-06; DESIGN.md D-12).
 * Kept Android-free so JVM unit tests verify boundary arithmetic directly.
 */
object RetentionPolicy {
    const val MILLIS_PER_DAY: Long = 24L * 60L * 60L * 1000L

    const val DEFAULT_AUTO_DISMISS_DAYS: Int = 7
    const val DEFAULT_RETENTION_DAYS: Int = 14
    const val DEFAULT_HISTORY_LIMIT: Int = 2000
    const val DEFAULT_LOCK_TIMEOUT_SECONDS: Int = 60

    val ALLOWED_AUTO_DISMISS_DAYS: List<Int> = listOf(3, 7, 14, 30)
    val ALLOWED_RETENTION_DAYS: List<Int> = listOf(7, 14, 30, 60)

    /**
     * Explicit OS-owned package set for "Delete system notifications" (SPEC.md F-09 #5, Q-06).
     */
    val SYSTEM_PACKAGES: Set<String> = setOf(
        "android",
        "com.android.systemui",
    )

    /**
     * Computes the epoch-millisecond cutoff for records strictly older than [days] days.
     */
    fun cutoffMillis(nowMillis: Long, days: Int): Long {
        val safeDays = days.coerceAtLeast(1)
        return (nowMillis - safeDays * MILLIS_PER_DAY).coerceAtLeast(0L)
    }

    /**
     * Human-readable storage size formatting for D-12 live database readout.
     */
    fun formatByteSize(bytes: Long): String {
        if (bytes <= 0L) return "0 B"
        if (bytes < 1024L) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format(Locale.getDefault(), "%.1f KB", kb)
        val mb = kb / 1024.0
        return String.format(Locale.getDefault(), "%.2f MB", mb)
    }
}

/**
 * Summary returned by a single retention sweep (F-08).
 */
data class RetentionSweepResult(
    val autoDismissedCount: Int = 0,
    val deletedByAgeCount: Int = 0,
    val trimmedByLimitCount: Int = 0,
) {
    val totalDeleted: Int
        get() = deletedByAgeCount + trimmedByLimitCount

    val totalAffected: Int
        get() = autoDismissedCount + totalDeleted
}
