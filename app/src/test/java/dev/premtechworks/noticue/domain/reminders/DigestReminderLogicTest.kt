package dev.premtechworks.noticue.domain.reminders

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.Locale

class DigestReminderLogicTest {

    @Test
    fun smartSuppression_skipsWhenZeroSuppressed() {
        val empty = DigestSummarySnapshot(totalSuppressedCount = 0, topApps = emptyList())
        assertFalse(DigestReminderLogic.shouldSendDigest(empty))

        val nonEmpty = DigestSummarySnapshot(
            totalSuppressedCount = 3,
            topApps = listOf(DigestAppCount("com.chat", "Chat", 3)),
        )
        assertTrue(DigestReminderLogic.shouldSendDigest(nonEmpty))
    }

    @Test
    fun validateCustomInterval_enforcesWorkManager15MinuteMinimumAndMaxBound() {
        assertEquals(
            DigestCustomValidation.BelowMinimumInterval,
            DigestReminderLogic.validateCustomInterval(days = 0, hours = 0, minutes = 0),
        )
        assertEquals(
            DigestCustomValidation.BelowMinimumInterval,
            DigestReminderLogic.validateCustomInterval(days = 0, hours = 0, minutes = 14),
        )
        assertEquals(
            DigestCustomValidation.Valid(15),
            DigestReminderLogic.validateCustomInterval(days = 0, hours = 0, minutes = 15),
        )
        assertEquals(
            DigestCustomValidation.Valid(150),
            DigestReminderLogic.validateCustomInterval(days = 0, hours = 2, minutes = 30),
        )
        assertEquals(
            DigestCustomValidation.ExceedsMaximumInterval,
            DigestReminderLogic.validateCustomInterval(days = 31, hours = 0, minutes = 0),
        )
    }

    @Test
    fun computeWorkSchedule_hourlyAndSixHourlyRepeatIntervals() {
        val now = 1_700_000_000_000L
        val hourly = DigestReminderLogic.computeWorkSchedule(
            config = DigestScheduleConfig(enabled = true, intervalType = DigestIntervalType.EVERY_1_HOUR),
            nowMillis = now,
        )
        assertEquals(60L, hourly.repeatIntervalMinutes)
        assertEquals(60L * 60_000L, hourly.initialDelayMillis)
        assertEquals(now + 60L * 60_000L, hourly.nextScheduledAtMillis)

        val sixHourly = DigestReminderLogic.computeWorkSchedule(
            config = DigestScheduleConfig(enabled = true, intervalType = DigestIntervalType.EVERY_6_HOURS),
            nowMillis = now,
        )
        assertEquals(360L, sixHourly.repeatIntervalMinutes)
        assertEquals(360L * 60_000L, sixHourly.initialDelayMillis)
    }

    @Test
    fun computeWorkSchedule_dailyTargetsLaterTodayOrTomorrow() {
        val zone = ZoneId.of("America/Los_Angeles")
        val morningNow = ZonedDateTime.of(2026, 11, 22, 9, 30, 0, 0, zone).toInstant().toEpochMilli()

        // Target 20:00 today -> 10h 30m later same day
        val sameDay = DigestReminderLogic.computeWorkSchedule(
            config = DigestScheduleConfig(
                enabled = true,
                intervalType = DigestIntervalType.DAILY,
                dailyHour = 20,
                dailyMinute = 0,
            ),
            nowMillis = morningNow,
            zoneId = zone,
        )
        assertEquals(24L * 60L, sameDay.repeatIntervalMinutes)
        val expectedSameDay = ZonedDateTime.of(2026, 11, 22, 20, 0, 0, 0, zone).toInstant().toEpochMilli()
        assertEquals(expectedSameDay, sameDay.nextScheduledAtMillis)
        assertEquals(expectedSameDay - morningNow, sameDay.initialDelayMillis)

        // Target 08:00 (already passed today) -> rolls to tomorrow 08:00
        val nextDay = DigestReminderLogic.computeWorkSchedule(
            config = DigestScheduleConfig(
                enabled = true,
                intervalType = DigestIntervalType.DAILY,
                dailyHour = 8,
                dailyMinute = 0,
            ),
            nowMillis = morningNow,
            zoneId = zone,
        )
        val expectedTomorrow = ZonedDateTime.of(2026, 11, 23, 8, 0, 0, 0, zone).toInstant().toEpochMilli()
        assertEquals(expectedTomorrow, nextDay.nextScheduledAtMillis)
    }

    @Test
    fun computeWorkSchedule_weeklyTargetsChosenDayAndRollsWeekWhenPassed() {
        val zone = ZoneId.of("UTC")
        // 2026-11-22 is a Sunday
        val sundayNoon = ZonedDateTime.of(2026, 11, 22, 12, 0, 0, 0, zone).toInstant().toEpochMilli()

        // Sunday 09:00 already passed -> next Sunday 2026-11-29 09:00
        val nextSunday = DigestReminderLogic.computeWorkSchedule(
            config = DigestScheduleConfig(
                enabled = true,
                intervalType = DigestIntervalType.WEEKLY,
                weeklyDayOfWeek = DayOfWeek.SUNDAY.value,
                dailyHour = 9,
                dailyMinute = 0,
            ),
            nowMillis = sundayNoon,
            zoneId = zone,
        )
        assertEquals(7L * 24L * 60L, nextSunday.repeatIntervalMinutes)
        assertEquals(
            ZonedDateTime.of(2026, 11, 29, 9, 0, 0, 0, zone).toInstant().toEpochMilli(),
            nextSunday.nextScheduledAtMillis,
        )

        // Wednesday 18:30 -> 2026-11-25 18:30
        val wednesday = DigestReminderLogic.computeWorkSchedule(
            config = DigestScheduleConfig(
                enabled = true,
                intervalType = DigestIntervalType.WEEKLY,
                weeklyDayOfWeek = DayOfWeek.WEDNESDAY.value,
                dailyHour = 18,
                dailyMinute = 30,
            ),
            nowMillis = sundayNoon,
            zoneId = zone,
        )
        assertEquals(
            ZonedDateTime.of(2026, 11, 25, 18, 30, 0, 0, zone).toInstant().toEpochMilli(),
            wednesday.nextScheduledAtMillis,
        )
    }

    @Test
    fun computeWorkSchedule_customUsesFutureStartAnchorOrFallsBackToInterval() {
        val now = 1_700_000_000_000L
        val futureStart = now + 45L * 60_000L

        val withAnchor = DigestReminderLogic.computeWorkSchedule(
            config = DigestScheduleConfig(
                enabled = true,
                intervalType = DigestIntervalType.CUSTOM,
                customIntervalMinutes = 90,
                customStartAtMillis = futureStart,
            ),
            nowMillis = now,
        )
        assertEquals(90L, withAnchor.repeatIntervalMinutes)
        assertEquals(45L * 60_000L, withAnchor.initialDelayMillis)
        assertEquals(futureStart, withAnchor.nextScheduledAtMillis)

        // Past anchor falls back to repeat interval and clamps below-15m values safely
        val clampedFallback = DigestReminderLogic.computeWorkSchedule(
            config = DigestScheduleConfig(
                enabled = true,
                intervalType = DigestIntervalType.CUSTOM,
                customIntervalMinutes = 5,
                customStartAtMillis = now - 60_000L,
            ),
            nowMillis = now,
        )
        assertEquals(15L, clampedFallback.repeatIntervalMinutes)
        assertEquals(15L * 60_000L, clampedFallback.initialDelayMillis)
    }

    @Test
    fun buildNotificationContent_includesHeadlineTopAppsOverflowAndCustomNote() {
        val snapshot = DigestSummarySnapshot(
            totalSuppressedCount = 14,
            topApps = listOf(
                DigestAppCount("com.chat", "Chat", 6),
                DigestAppCount("com.shop", "Shop", 4),
                DigestAppCount("com.news", "News", 2),
                DigestAppCount("com.social", "Social", 1),
                DigestAppCount("com.mail", "Mail", 1),
            ),
        )
        val content = DigestReminderLogic.buildNotificationContent(
            snapshot = snapshot,
            customNote = "Review before dinner",
            title = "Suppressed notifications summary",
            headline = "You have 14 suppressed notifications waiting to be reviewed",
            appsPrefix = "Top apps:",
            moreAppsFormatter = { "+$it more" },
            notePrefix = "Note:",
        )

        assertEquals("Suppressed notifications summary", content.title)
        assertEquals("You have 14 suppressed notifications waiting to be reviewed", content.body)
        assertTrue(content.bigText.contains("Top apps: Chat (6), Shop (4), News (2) +2 more"))
        assertTrue(content.bigText.contains("Note: Review before dinner"))
    }

    @Test
    fun formatCustomDuration_andFormatTimeOfDay_areReadable() {
        assertEquals("15m", DigestReminderLogic.formatCustomDuration(15))
        assertEquals("2h 30m", DigestReminderLogic.formatCustomDuration(150))
        assertEquals("1d 6h", DigestReminderLogic.formatCustomDuration(30 * 60))
        assertEquals("8:05 PM", DigestReminderLogic.formatTimeOfDay(20, 5, Locale.US))
    }

    @Test
    fun formatHumanDuration_formatsPlainLanguageAndNormalizesRollover() {
        assertEquals("15 minutes", DigestReminderLogic.formatHumanDuration(15))
        assertEquals("1 hour", DigestReminderLogic.formatHumanDuration(60))
        assertEquals("12 hours", DigestReminderLogic.formatHumanDuration(12 * 60))
        assertEquals("1 day and 12 hours", DigestReminderLogic.formatHumanDuration(days = 1, hours = 12, minutes = 0))
        assertEquals(
            "1 day, 2 hours, and 30 minutes",
            DigestReminderLogic.formatHumanDuration(days = 1, hours = 2, minutes = 30),
        )
        assertEquals(
            "1 hour and 30 minutes",
            DigestReminderLogic.formatHumanDuration(days = 0, hours = 0, minutes = 90),
        )
    }

    @Test
    fun computeWorkSchedule_futureStartAnchorOverridesInitialCheckOnPresets() {
        val zone = ZoneId.of("UTC")
        val now = ZonedDateTime.of(2026, 11, 22, 10, 0, 0, 0, zone).toInstant().toEpochMilli()
        val futureStart = ZonedDateTime.of(2026, 11, 24, 18, 0, 0, 0, zone).toInstant().toEpochMilli()

        val dailyWithStart = DigestReminderLogic.computeWorkSchedule(
            config = DigestScheduleConfig(
                enabled = true,
                intervalType = DigestIntervalType.DAILY,
                dailyHour = 20,
                dailyMinute = 0,
                customStartAtMillis = futureStart,
            ),
            nowMillis = now,
            zoneId = zone,
        )
        assertEquals(24L * 60L, dailyWithStart.repeatIntervalMinutes)
        assertEquals(futureStart, dailyWithStart.nextScheduledAtMillis)
        assertEquals(futureStart - now, dailyWithStart.initialDelayMillis)
    }
}
