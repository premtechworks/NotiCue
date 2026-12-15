package dev.premtechworks.noticue.domain.reminders

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.TemporalAdjusters
import java.util.Locale

/**
 * Supported repeat frequencies for the periodic Suppressed Notifications Digest Reminder.
 */
enum class DigestIntervalType {
    EVERY_1_HOUR,
    EVERY_6_HOURS,
    DAILY,
    WEEKLY,
    CUSTOM,
}

/**
 * User configuration for periodic Suppressed Notifications Digest Reminders.
 */
data class DigestScheduleConfig(
    val enabled: Boolean = false,
    val intervalType: DigestIntervalType = DigestIntervalType.DAILY,
    val dailyHour: Int = DEFAULT_HOUR,
    val dailyMinute: Int = DEFAULT_MINUTE,
    val weeklyDayOfWeek: Int = DayOfWeek.SUNDAY.value,
    val customIntervalMinutes: Int = DEFAULT_CUSTOM_INTERVAL_MINUTES,
    val customStartAtMillis: Long? = null,
    val customNote: String = "",
    val lastFiredAtMillis: Long? = null,
) {
    companion object {
        const val DEFAULT_HOUR = 20
        const val DEFAULT_MINUTE = 0
        const val DEFAULT_CUSTOM_INTERVAL_MINUTES = 60
    }
}

data class DigestAppCount(
    val packageName: String,
    val appLabel: String,
    val count: Int,
)

data class DigestSummarySnapshot(
    val totalSuppressedCount: Int,
    val topApps: List<DigestAppCount>,
)

data class DigestWorkSchedule(
    val repeatIntervalMinutes: Long,
    val initialDelayMillis: Long,
    val nextScheduledAtMillis: Long,
)

data class DigestNotificationContent(
    val title: String,
    val body: String,
    val bigText: String,
)

sealed interface DigestCustomValidation {
    data class Valid(val totalMinutes: Int) : DigestCustomValidation
    data object BelowMinimumInterval : DigestCustomValidation
    data object ExceedsMaximumInterval : DigestCustomValidation
}

/**
 * Pure, JVM-testable domain logic for Periodic Suppressed Notifications Digest Reminders:
 * - Android WorkManager 15-minute minimum validation for custom periodic intervals
 * - DST-safe local-zone next-occurrence calculation for Daily and Weekly schedules
 * - Smart Suppression check (never send empty reminders when count == 0)
 * - Notification content formatting (counts, top apps, optional custom note; zero body leakage)
 */
object DigestReminderLogic {

    /** Android WorkManager PeriodicWorkRequest minimum repeat interval (15 minutes). */
    const val MIN_CUSTOM_INTERVAL_MINUTES = 15

    /** Reasonable upper bound for custom repeat intervals (30 days). */
    const val MAX_CUSTOM_INTERVAL_MINUTES = 30 * 24 * 60

    const val MAX_CUSTOM_NOTE_CHARS = 280
    private const val MAX_TOP_APPS_IN_TEXT = 3
    private const val MILLIS_PER_MINUTE = 60_000L

    fun validateCustomInterval(
        days: Int,
        hours: Int,
        minutes: Int,
    ): DigestCustomValidation {
        if (days < 0 || hours < 0 || minutes < 0) {
            return DigestCustomValidation.BelowMinimumInterval
        }
        val totalLong = days.toLong() * 24L * 60L + hours.toLong() * 60L + minutes.toLong()
        return when {
            totalLong < MIN_CUSTOM_INTERVAL_MINUTES -> DigestCustomValidation.BelowMinimumInterval
            totalLong > MAX_CUSTOM_INTERVAL_MINUTES -> DigestCustomValidation.ExceedsMaximumInterval
            else -> DigestCustomValidation.Valid(totalLong.toInt())
        }
    }

    /**
     * Computes the WorkManager [PeriodicWorkRequest] repeat interval and initial delay in the
     * user's local [zoneId] so Daily and Weekly schedules align cleanly to chosen wall-clock times.
     */
    fun computeWorkSchedule(
        config: DigestScheduleConfig,
        nowMillis: Long,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): DigestWorkSchedule {
        val nowZoned = Instant.ofEpochMilli(nowMillis).atZone(zoneId)
        val safeHour = config.dailyHour.coerceIn(0, 23)
        val safeMinute = config.dailyMinute.coerceIn(0, 59)

        val customStart = config.customStartAtMillis
        val hasFutureAnchor = customStart != null && customStart > nowMillis

        return when (config.intervalType) {
            DigestIntervalType.EVERY_1_HOUR -> {
                val repeatMin = 60L
                val (delayMs, nextMillis) = if (hasFutureAnchor) {
                    (customStart - nowMillis) to customStart
                } else {
                    val d = repeatMin * MILLIS_PER_MINUTE
                    d to (nowMillis + d)
                }
                DigestWorkSchedule(
                    repeatIntervalMinutes = repeatMin,
                    initialDelayMillis = delayMs,
                    nextScheduledAtMillis = nextMillis,
                )
            }
            DigestIntervalType.EVERY_6_HOURS -> {
                val repeatMin = 360L
                val (delayMs, nextMillis) = if (hasFutureAnchor) {
                    (customStart - nowMillis) to customStart
                } else {
                    val d = repeatMin * MILLIS_PER_MINUTE
                    d to (nowMillis + d)
                }
                DigestWorkSchedule(
                    repeatIntervalMinutes = repeatMin,
                    initialDelayMillis = delayMs,
                    nextScheduledAtMillis = nextMillis,
                )
            }
            DigestIntervalType.DAILY -> {
                val (delayMs, nextMillis) = if (hasFutureAnchor) {
                    (customStart - nowMillis) to customStart
                } else {
                    val targetTime = LocalTime.of(safeHour, safeMinute)
                    var candidate = ZonedDateTime.of(nowZoned.toLocalDate(), targetTime, zoneId)
                    if (!candidate.toInstant().isAfter(Instant.ofEpochMilli(nowMillis))) {
                        candidate = ZonedDateTime.of(nowZoned.toLocalDate().plusDays(1), targetTime, zoneId)
                    }
                    val next = candidate.toInstant().toEpochMilli()
                    (next - nowMillis).coerceAtLeast(0L) to next
                }
                DigestWorkSchedule(
                    repeatIntervalMinutes = 24L * 60L,
                    initialDelayMillis = delayMs,
                    nextScheduledAtMillis = nextMillis,
                )
            }
            DigestIntervalType.WEEKLY -> {
                val (delayMs, nextMillis) = if (hasFutureAnchor) {
                    (customStart - nowMillis) to customStart
                } else {
                    val targetDay = runCatching { DayOfWeek.of(config.weeklyDayOfWeek) }
                        .getOrDefault(DayOfWeek.SUNDAY)
                    val targetTime = LocalTime.of(safeHour, safeMinute)
                    val thisOrNextDate = nowZoned.toLocalDate()
                        .with(TemporalAdjusters.nextOrSame(targetDay))
                    var candidate = ZonedDateTime.of(thisOrNextDate, targetTime, zoneId)
                    if (!candidate.toInstant().isAfter(Instant.ofEpochMilli(nowMillis))) {
                        candidate = ZonedDateTime.of(thisOrNextDate.plusWeeks(1), targetTime, zoneId)
                    }
                    val next = candidate.toInstant().toEpochMilli()
                    (next - nowMillis).coerceAtLeast(0L) to next
                }
                DigestWorkSchedule(
                    repeatIntervalMinutes = 7L * 24L * 60L,
                    initialDelayMillis = delayMs,
                    nextScheduledAtMillis = nextMillis,
                )
            }
            DigestIntervalType.CUSTOM -> {
                val repeatMin = config.customIntervalMinutes
                    .coerceIn(MIN_CUSTOM_INTERVAL_MINUTES, MAX_CUSTOM_INTERVAL_MINUTES)
                    .toLong()
                val (delayMs, nextMillis) = if (hasFutureAnchor) {
                    (customStart - nowMillis) to customStart
                } else {
                    val d = repeatMin * MILLIS_PER_MINUTE
                    d to (nowMillis + d)
                }
                DigestWorkSchedule(
                    repeatIntervalMinutes = repeatMin,
                    initialDelayMillis = delayMs,
                    nextScheduledAtMillis = nextMillis,
                )
            }
        }
    }

    /**
     * Smart Suppression rule: only fire the digest notification if at least one unread/active
     * suppressed notification is waiting to be reviewed.
     */
    fun shouldSendDigest(snapshot: DigestSummarySnapshot): Boolean =
        snapshot.totalSuppressedCount > 0

    /**
     * Builds the digest notification's title, concise body, and expanded BigTextStyle copy.
     * Contains only aggregate counts, top app labels, and the user's own optional reminder note.
     */
    fun buildNotificationContent(
        snapshot: DigestSummarySnapshot,
        customNote: String?,
        title: String,
        headline: String,
        appsPrefix: String,
        moreAppsFormatter: (Int) -> String,
        notePrefix: String,
    ): DigestNotificationContent {
        val topListed = snapshot.topApps.take(MAX_TOP_APPS_IN_TEXT)
        val remainingApps = (snapshot.topApps.size - topListed.size).coerceAtLeast(0)

        val appsLine = if (topListed.isNotEmpty()) {
            val formattedApps = topListed.joinToString(separator = ", ") { app ->
                "${app.appLabel} (${app.count})"
            }
            val suffix = if (remainingApps > 0) " ${moreAppsFormatter(remainingApps)}" else ""
            "$appsPrefix $formattedApps$suffix"
        } else {
            null
        }

        val cleanNote = customNote?.trim()?.takeIf { it.isNotEmpty() }?.take(MAX_CUSTOM_NOTE_CHARS)
        val noteLine = cleanNote?.let { "$notePrefix $it" }

        val bigText = listOfNotNull(headline, appsLine, noteLine).joinToString(separator = "\n")
        return DigestNotificationContent(
            title = title,
            body = headline,
            bigText = bigText,
        )
    }

    fun formatTimeOfDay(
        hour: Int,
        minute: Int,
        locale: Locale = Locale.getDefault(),
    ): String {
        val time = LocalTime.of(hour.coerceIn(0, 23), minute.coerceIn(0, 59))
        return time.format(DateTimeFormatter.ofPattern("h:mm a", locale))
    }

    fun formatDayOfWeekShort(
        dayOfWeekIso: Int,
        locale: Locale = Locale.getDefault(),
    ): String {
        val day = runCatching { DayOfWeek.of(dayOfWeekIso) }.getOrDefault(DayOfWeek.SUNDAY)
        return day.getDisplayName(TextStyle.SHORT, locale)
    }

    fun formatDayOfWeekFull(
        dayOfWeekIso: Int,
        locale: Locale = Locale.getDefault(),
    ): String {
        val day = runCatching { DayOfWeek.of(dayOfWeekIso) }.getOrDefault(DayOfWeek.SUNDAY)
        return day.getDisplayName(TextStyle.FULL, locale)
    }

    fun splitCustomMinutes(totalMinutes: Int): Triple<Int, Int, Int> {
        val clamped = totalMinutes.coerceIn(MIN_CUSTOM_INTERVAL_MINUTES, MAX_CUSTOM_INTERVAL_MINUTES)
        val days = clamped / (24 * 60)
        val remAfterDays = clamped % (24 * 60)
        val hours = remAfterDays / 60
        val minutes = remAfterDays % 60
        return Triple(days, hours, minutes)
    }

    fun formatCustomDuration(totalMinutes: Int): String {
        val (days, hours, minutes) = splitCustomMinutes(totalMinutes)
        val parts = buildList {
            if (days > 0) add("${days}d")
            if (hours > 0) add("${hours}h")
            if (minutes > 0 || isEmpty()) add("${minutes}m")
        }
        return parts.joinToString(separator = " ")
    }

    /**
     * Normalizes raw days/hours/minutes into a plain-language phrase such as
     * "1 day and 12 hours", "12 hours", or "45 minutes".
     */
    fun formatHumanDuration(totalMinutes: Int): String {
        val (days, hours, minutes) = splitCustomMinutes(totalMinutes)
        return formatHumanDuration(days = days, hours = hours, minutes = minutes)
    }

    fun formatHumanDuration(days: Int, hours: Int, minutes: Int): String {
        val totalMinutes = days.coerceAtLeast(0).toLong() * 24L * 60L +
            hours.coerceAtLeast(0).toLong() * 60L +
            minutes.coerceAtLeast(0).toLong()
        val normDays = (totalMinutes / (24L * 60L)).toInt()
        val remAfterDays = (totalMinutes % (24L * 60L)).toInt()
        val normHours = remAfterDays / 60
        val normMinutes = remAfterDays % 60

        val parts = buildList {
            if (normDays > 0) add(if (normDays == 1) "1 day" else "$normDays days")
            if (normHours > 0) add(if (normHours == 1) "1 hour" else "$normHours hours")
            if (normMinutes > 0 || isEmpty()) add(if (normMinutes == 1) "1 minute" else "$normMinutes minutes")
        }
        return when (parts.size) {
            1 -> parts[0]
            2 -> "${parts[0]} and ${parts[1]}"
            else -> "${parts[0]}, ${parts[1]}, and ${parts[2]}"
        }
    }
}
