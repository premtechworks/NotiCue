package dev.premtechworks.noticue.domain.reminders

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Lifecycle state of a local re-alert reminder (SPEC.md F-30, F-31; DESIGN.md §6, D-11).
 */
enum class ReminderState {
    PENDING,
    FIRED,
    MISSED,
    CANCELLED,
}

/**
 * Domain model for one decrypted local reminder linked to a captured notification (SPEC.md F-30, PR-02).
 */
data class ReminderItem(
    val id: Long,
    val title: String,
    val note: String?,
    val dueAt: Long,
    val state: ReminderState,
    val createdAt: Long,
    val firedAt: Long?,
    val sourceRecordId: Long?,
    val sourcePackageName: String?,
    val sourceAppLabel: String?,
    val sourceTitle: String?,
    val sourceBody: String?,
)

sealed interface ReminderValidationResult {
    data object Valid : ReminderValidationResult
    data object EmptyTitle : ReminderValidationResult
    data object MissingSourceNotification : ReminderValidationResult
    data object PastDueTime : ReminderValidationResult
}

data class PartitionedReminders(
    val upcoming: List<ReminderItem>,
    val earlier: List<ReminderItem>,
)

data class ReminderNotificationContent(
    val title: String,
    val body: String,
    val bigText: String,
    val subText: String?,
)

/**
 * Pure JVM reminder validation, sorting, notification content formatting, and local-zone date
 * formatting helpers (SPEC.md F-30 AC-30.1..AC-30.6, F-31 AC-31.2, AC-31.5; DESIGN.md D-11).
 */
object ReminderLogic {

    private const val NOTIFICATION_ID_BASE = 40_000
    private const val NOTIFICATION_ID_MODULUS = 100_000L

    fun validateDraft(
        title: String,
        sourceRecordId: Long?,
        dueAtMillis: Long,
        nowMillis: Long,
    ): ReminderValidationResult {
        if (sourceRecordId == null || sourceRecordId <= 0L) {
            return ReminderValidationResult.MissingSourceNotification
        }
        if (title.trim().isEmpty()) {
            return ReminderValidationResult.EmptyTitle
        }
        if (dueAtMillis <= nowMillis) {
            return ReminderValidationResult.PastDueTime
        }
        return ReminderValidationResult.Valid
    }

    /**
     * Partitions reminders into Upcoming (PENDING, ascending dueAt) and Earlier
     * (FIRED / MISSED / CANCELLED, descending dueAt) per DESIGN.md D-11.
     */
    fun partition(reminders: List<ReminderItem>): PartitionedReminders {
        val upcoming = reminders
            .filter { it.state == ReminderState.PENDING }
            .sortedWith(compareBy<ReminderItem> { it.dueAt }.thenBy { it.id })
        val earlier = reminders
            .filter { it.state != ReminderState.PENDING }
            .sortedWith(compareByDescending<ReminderItem> { it.dueAt }.thenByDescending { it.id })
        return PartitionedReminders(upcoming = upcoming, earlier = earlier)
    }

    fun computeInitialDelayMillis(dueAtMillis: Long, nowMillis: Long): Long =
        (dueAtMillis - nowMillis).coerceAtLeast(0L)

    /**
     * Deterministic notification ID per reminder so only one notification exists per reminder
     * and re-firing an edited reminder replaces the previous notification (F-31 AC-31.5).
     */
    fun reminderNotificationId(reminderId: Long): Int {
        val positiveId = reminderId.coerceAtLeast(1L)
        return NOTIFICATION_ID_BASE + (positiveId % NOTIFICATION_ID_MODULUS).toInt()
    }

    /**
     * Builds the re-alert notification text from the linked captured notification plus optional
     * user note (SPEC.md F-31 AC-31.2, PR-04). Contains strictly the user's own local text.
     */
    fun buildNotificationContent(
        reminder: ReminderItem,
        fallbackTitle: String,
        fallbackBody: String,
        notePrefix: String,
    ): ReminderNotificationContent {
        val linkedTitle = reminder.sourceTitle?.trim()?.takeIf { it.isNotEmpty() }
        val linkedBody = reminder.sourceBody?.trim()?.takeIf { it.isNotEmpty() }
        val reminderTitle = reminder.title.trim().takeIf { it.isNotEmpty() }
        val reminderNote = reminder.note?.trim()?.takeIf { it.isNotEmpty() }

        val contentTitle = linkedTitle ?: reminderTitle ?: fallbackTitle
        val primaryBody = linkedBody ?: reminderNote ?: reminderTitle ?: fallbackBody

        val bigText = buildString {
            append(primaryBody)
            if (reminderTitle != null && linkedTitle != null && !reminderTitle.equals(linkedTitle, ignoreCase = true)) {
                append("\n")
                append(reminderTitle)
            }
            if (reminderNote != null && reminderNote != primaryBody) {
                append("\n")
                append(notePrefix)
                append(" ")
                append(reminderNote)
            }
        }

        val subText = reminder.sourceAppLabel?.trim()?.takeIf { it.isNotEmpty() }

        return ReminderNotificationContent(
            title = contentTitle,
            body = primaryBody,
            bigText = bigText,
            subText = subText,
        )
    }

    /**
     * Formats [dueAtMillis] in the device's current [zoneId] (SPEC.md F-30 AC-30.5; DESIGN.md D-11):
     * relative day label for Today / Tomorrow / Yesterday, absolute date otherwise.
     */
    fun formatDueTime(
        dueAtMillis: Long,
        nowMillis: Long,
        zoneId: ZoneId = ZoneId.systemDefault(),
        todayLabel: String = "Today",
        tomorrowLabel: String = "Tomorrow",
        yesterdayLabel: String = "Yesterday",
        locale: Locale = Locale.getDefault(),
    ): String {
        val dueZoned = Instant.ofEpochMilli(dueAtMillis).atZone(zoneId)
        val nowDate = Instant.ofEpochMilli(nowMillis).atZone(zoneId).toLocalDate()
        val dueDate = dueZoned.toLocalDate()
        val timeText = DateTimeFormatter.ofPattern("h:mm a", locale).format(dueZoned)

        return when (dueDate) {
            nowDate -> "$todayLabel, $timeText"
            nowDate.plusDays(1) -> "$tomorrowLabel, $timeText"
            nowDate.minusDays(1) -> "$yesterdayLabel, $timeText"
            else -> formatAbsoluteDateAndTime(dueDate, nowDate.year, timeText, locale)
        }
    }

    private fun formatAbsoluteDateAndTime(
        dueDate: LocalDate,
        currentYear: Int,
        timeText: String,
        locale: Locale,
    ): String {
        val pattern = if (dueDate.year == currentYear) "MMM d" else "MMM d, yyyy"
        val dateText = DateTimeFormatter.ofPattern(pattern, locale).format(dueDate)
        return "$dateText, $timeText"
    }
}
