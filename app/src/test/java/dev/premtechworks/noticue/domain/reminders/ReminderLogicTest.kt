package dev.premtechworks.noticue.domain.reminders

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale

/**
 * Pure JVM unit tests for Stage 10 Reminders validation, Upcoming/Earlier partitioning,
 * deterministic notification IDs, re-alert content composition, and local-zone formatting
 * (SPEC.md F-30 AC-30.1..AC-30.6, F-31 AC-31.2, AC-31.5; DESIGN.md D-11).
 */
class ReminderLogicTest {

    @Test
    fun validateDraft_rejectsMissingSourceNotification() {
        val result = ReminderLogic.validateDraft(
            title = "Check order",
            sourceRecordId = null,
            dueAtMillis = 20_000L,
            nowMillis = 10_000L,
        )
        assertEquals(ReminderValidationResult.MissingSourceNotification, result)
    }

    @Test
    fun validateDraft_rejectsBlankTitle() {
        val result = ReminderLogic.validateDraft(
            title = "   ",
            sourceRecordId = 42L,
            dueAtMillis = 20_000L,
            nowMillis = 10_000L,
        )
        assertEquals(ReminderValidationResult.EmptyTitle, result)
    }

    @Test
    fun validateDraft_rejectsPastAndCurrentDueTime() {
        assertEquals(
            ReminderValidationResult.PastDueTime,
            ReminderLogic.validateDraft(
                title = "Check order",
                sourceRecordId = 42L,
                dueAtMillis = 9_999L,
                nowMillis = 10_000L,
            ),
        )
        assertEquals(
            ReminderValidationResult.PastDueTime,
            ReminderLogic.validateDraft(
                title = "Check order",
                sourceRecordId = 42L,
                dueAtMillis = 10_000L,
                nowMillis = 10_000L,
            ),
        )
    }

    @Test
    fun validateDraft_acceptsValidFutureLinkedReminder() {
        val result = ReminderLogic.validateDraft(
            title = "Reply to Alex",
            sourceRecordId = 7L,
            dueAtMillis = 20_000L,
            nowMillis = 10_000L,
        )
        assertEquals(ReminderValidationResult.Valid, result)
    }

    @Test
    fun partition_sortsUpcomingAscendingAndEarlierDescending() {
        val items = listOf(
            sampleReminder(id = 1, dueAt = 500L, state = ReminderState.PENDING),
            sampleReminder(id = 2, dueAt = 200L, state = ReminderState.PENDING),
            sampleReminder(id = 3, dueAt = 100L, state = ReminderState.FIRED),
            sampleReminder(id = 4, dueAt = 300L, state = ReminderState.MISSED),
            sampleReminder(id = 5, dueAt = 250L, state = ReminderState.CANCELLED),
        )

        val partitioned = ReminderLogic.partition(items)

        assertEquals(listOf(2L, 1L), partitioned.upcoming.map { it.id })
        assertEquals(listOf(4L, 5L, 3L), partitioned.earlier.map { it.id })
    }

    @Test
    fun reminderNotificationId_isDeterministicPerReminderAndDistinctAcrossIds() {
        val idA1 = ReminderLogic.reminderNotificationId(12L)
        val idA2 = ReminderLogic.reminderNotificationId(12L)
        val idB = ReminderLogic.reminderNotificationId(13L)

        assertEquals(idA1, idA2)
        assertNotEquals(idA1, idB)
        assertTrue(idA1 >= 40_000)
    }

    @Test
    fun computeInitialDelayMillis_clampsOverdueToZero() {
        assertEquals(0L, ReminderLogic.computeInitialDelayMillis(dueAtMillis = 5_000L, nowMillis = 8_000L))
        assertEquals(120_000L, ReminderLogic.computeInitialDelayMillis(dueAtMillis = 128_000L, nowMillis = 8_000L))
    }

    @Test
    fun buildNotificationContent_repostsLinkedRecordTitleBodyAndOptionalNote() {
        val reminder = sampleReminder(
            id = 9L,
            dueAt = 99_000L,
            state = ReminderState.PENDING,
            title = "Pay bill before 5pm",
            note = "Use checking account",
            sourceAppLabel = "Bank App",
            sourceTitle = "Statement ready",
            sourceBody = "Your monthly statement is ready to view.",
        )

        val content = ReminderLogic.buildNotificationContent(
            reminder = reminder,
            fallbackTitle = "Reminders",
            fallbackBody = "Fallback body",
            notePrefix = "Note:",
        )

        assertEquals("Statement ready", content.title)
        assertEquals("Your monthly statement is ready to view.", content.body)
        assertEquals("Bank App", content.subText)
        assertTrue(content.bigText.contains("Your monthly statement is ready to view."))
        assertTrue(content.bigText.contains("Pay bill before 5pm"))
        assertTrue(content.bigText.contains("Note: Use checking account"))
    }

    @Test
    fun formatDueTime_formatsRelativeAndAbsoluteInDeviceZone() {
        val zone = ZoneId.of("Asia/Kolkata")
        val now = ZonedDateTime.of(LocalDateTime.of(2026, 6, 10, 10, 0), zone)
            .toInstant()
            .toEpochMilli()
        val todayAfternoon = ZonedDateTime.of(LocalDateTime.of(2026, 6, 10, 15, 30), zone)
            .toInstant()
            .toEpochMilli()
        val tomorrowMorning = ZonedDateTime.of(LocalDateTime.of(2026, 6, 11, 9, 0), zone)
            .toInstant()
            .toEpochMilli()
        val nextMonth = ZonedDateTime.of(LocalDateTime.of(2026, 7, 4, 8, 15), zone)
            .toInstant()
            .toEpochMilli()

        assertEquals(
            "Today, 3:30 PM",
            ReminderLogic.formatDueTime(todayAfternoon, now, zone, locale = Locale.US),
        )
        assertEquals(
            "Tomorrow, 9:00 AM",
            ReminderLogic.formatDueTime(tomorrowMorning, now, zone, locale = Locale.US),
        )
        assertEquals(
            "Jul 4, 8:15 AM",
            ReminderLogic.formatDueTime(nextMonth, now, zone, locale = Locale.US),
        )
    }

    private fun sampleReminder(
        id: Long,
        dueAt: Long,
        state: ReminderState,
        title: String = "Reminder $id",
        note: String? = null,
        sourceAppLabel: String? = "Mail",
        sourceTitle: String? = "Subject $id",
        sourceBody: String? = "Body $id",
    ) = ReminderItem(
        id = id,
        title = title,
        note = note,
        dueAt = dueAt,
        state = state,
        createdAt = 1L,
        firedAt = null,
        sourceRecordId = 100L + id,
        sourcePackageName = "com.example.mail",
        sourceAppLabel = sourceAppLabel,
        sourceTitle = sourceTitle,
        sourceBody = sourceBody,
    )
}
