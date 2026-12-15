package dev.premtechworks.noticue.service

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Deterministic JVM unit tests for [CapturePipeline.executePersistentSuppression] fallback ladder
 * and [RawNotificationSnapshot.hasUserVisibleText] (SPEC.md F-02 AC-02.2, F-20).
 */
class PersistentSuppressionFallbackTest {

    @Test
    fun F20_persistentSuppression_succeedsOn24hSnoozeWithoutFallbacks() = runBlocking {
        val actions = mutableListOf<String>()
        var active = true
        val suppressor = object : ShadeSuppressor {
            override fun cancel(sbnKey: String): Boolean {
                actions.add("cancel")
                active = false
                return true
            }

            override fun snooze(sbnKey: String, durationMillis: Long): Boolean {
                actions.add("snooze:$durationMillis")
                if (durationMillis == CapturePipeline.SNOOZE_DURATION_MS) {
                    active = false
                }
                return true
            }

            override fun isStillActive(sbnKey: String): Boolean = active
        }

        val hidden = CapturePipeline.executePersistentSuppression(
            suppressor = suppressor,
            sbnKey = "0|com.example.charging|1|null|10001",
            verifyDelayMillis = 0L,
        )

        assertTrue(hidden)
        assertEquals(listOf("snooze:${CapturePipeline.SNOOZE_DURATION_MS}"), actions)
    }

    @Test
    fun F20_persistentSuppression_fallsBackTo2hSnoozeWhen24hIgnoredByOem() = runBlocking {
        val actions = mutableListOf<String>()
        var active = true
        val suppressor = object : ShadeSuppressor {
            override fun cancel(sbnKey: String): Boolean {
                actions.add("cancel")
                active = false
                return true
            }

            override fun snooze(sbnKey: String, durationMillis: Long): Boolean {
                actions.add("snooze:$durationMillis")
                // Simulate OEM ROM ignoring 24h snooze but accepting standard 2h snooze
                if (durationMillis == CapturePipeline.FALLBACK_SNOOZE_DURATION_MS) {
                    active = false
                }
                return true
            }

            override fun isStillActive(sbnKey: String): Boolean = active
        }

        val hidden = CapturePipeline.executePersistentSuppression(
            suppressor = suppressor,
            sbnKey = "0|com.example.charging|1|null|10001",
            verifyDelayMillis = 0L,
        )

        assertTrue(hidden)
        assertEquals(
            listOf(
                "snooze:${CapturePipeline.SNOOZE_DURATION_MS}",
                "snooze:${CapturePipeline.FALLBACK_SNOOZE_DURATION_MS}",
            ),
            actions,
        )
    }

    @Test
    fun F20_persistentSuppression_fallsBackToCancelOnAndroid14WhenSnoozeUnavailable() = runBlocking {
        val actions = mutableListOf<String>()
        var active = true
        val suppressor = object : ShadeSuppressor {
            override fun cancel(sbnKey: String): Boolean {
                actions.add("cancel")
                active = false
                return true
            }

            override fun snooze(sbnKey: String, durationMillis: Long): Boolean {
                actions.add("snooze:$durationMillis")
                // Simulate system notification snoozing disabled -> snooze silently leaves it active
                return true
            }

            override fun isStillActive(sbnKey: String): Boolean = active
        }

        val hidden = CapturePipeline.executePersistentSuppression(
            suppressor = suppressor,
            sbnKey = "0|com.example.ampereflow|1|null|10001",
            verifyDelayMillis = 0L,
        )

        assertTrue(hidden)
        assertEquals(
            listOf(
                "snooze:${CapturePipeline.SNOOZE_DURATION_MS}",
                "snooze:${CapturePipeline.FALLBACK_SNOOZE_DURATION_MS}",
                "cancel",
            ),
            actions,
        )
    }

    @Test
    fun F20_persistentSuppression_returnsFalseOnlyWhenAllThreeStepsLeaveNotificationActive() = runBlocking {
        val actions = mutableListOf<String>()
        val suppressor = object : ShadeSuppressor {
            override fun cancel(sbnKey: String): Boolean {
                actions.add("cancel")
                return true
            }

            override fun snooze(sbnKey: String, durationMillis: Long): Boolean {
                actions.add("snooze:$durationMillis")
                return true
            }

            override fun isStillActive(sbnKey: String): Boolean = true
        }

        val hidden = CapturePipeline.executePersistentSuppression(
            suppressor = suppressor,
            sbnKey = "0|com.example.locked|1|null|10001",
            verifyDelayMillis = 0L,
        )

        assertFalse(hidden)
        assertEquals(
            listOf(
                "snooze:${CapturePipeline.SNOOZE_DURATION_MS}",
                "snooze:${CapturePipeline.FALLBACK_SNOOZE_DURATION_MS}",
                "cancel",
            ),
            actions,
        )
    }

    @Test
    fun F02_AC02_2_snapshotHasUserVisibleTextReflectsBlankCustomViewNotifications() {
        val blankCustomView = RawNotificationSnapshot(
            sbnKey = "0|com.example.shortcuts|1|null|10001",
            packageName = "com.example.shortcuts",
            channelId = "shortcuts",
            postedAt = 1_700_000_000_000L,
            title = null,
            body = "   ",
            stackCount = null,
            isGroupSummary = false,
            groupKey = null,
            platformCategory = null,
            isClearable = false,
            isPersistent = true,
            isGroupConversation = false,
            distinctSenderCount = 0,
        )
        assertFalse(blankCustomView.hasUserVisibleText)

        val textAlert = blankCustomView.copy(title = "AmpereFlow", body = "Power connected")
        assertTrue(textAlert.hasUserVisibleText)
    }

    @Test
    fun F20_shouldSuppressBlankSnapshot_protectsPersistentCustomViewWidgets() {
        val shortcutWidget = RawNotificationSnapshot(
            sbnKey = "0|com.example.notificationshortcuts|1|null|10001",
            packageName = "com.example.notificationshortcuts",
            channelId = "shortcuts_bar",
            postedAt = 1_700_000_000_000L,
            title = null,
            body = null,
            stackCount = null,
            isGroupSummary = false,
            groupKey = null,
            platformCategory = null,
            isClearable = false,
            isPersistent = true,
            isGroupConversation = false,
            distinctSenderCount = 0,
        )

        // Never suppress persistent custom RemoteViews widgets even if the app is suppressed
        assertFalse(CapturePipeline.shouldSuppressBlankSnapshot(shortcutWidget, isAppSuppressed = true))
        // Never suppress persistent blank group summaries either
        assertFalse(
            CapturePipeline.shouldSuppressBlankSnapshot(
                shortcutWidget.copy(isGroupSummary = true),
                isAppSuppressed = true,
            ),
        )
        // Never suppress non-group-summary clearable blank notifications
        assertFalse(
            CapturePipeline.shouldSuppressBlankSnapshot(
                shortcutWidget.copy(isPersistent = false, isClearable = true, isGroupSummary = false),
                isAppSuppressed = true,
            ),
        )
        // Only clearable, non-persistent empty group-summary shells from suppressed apps may be cancelled
        val emptyApnaSummary = shortcutWidget.copy(
            packageName = "com.apnatime",
            isGroupSummary = true,
            isPersistent = false,
            isClearable = true,
        )
        assertTrue(CapturePipeline.shouldSuppressBlankSnapshot(emptyApnaSummary, isAppSuppressed = true))
        assertFalse(CapturePipeline.shouldSuppressBlankSnapshot(emptyApnaSummary, isAppSuppressed = false))
    }

    @Test
    fun F20_executeReleaseSnoozed_stopsAfterShortSnoozeWhenWakeSucceeds() = runBlocking {
        val actions = mutableListOf<String>()
        var snoozed = true
        val suppressor = object : ShadeSuppressor {
            override fun cancel(sbnKey: String): Boolean {
                actions.add("cancel")
                snoozed = false
                return true
            }

            override fun snooze(sbnKey: String, durationMillis: Long): Boolean {
                actions.add("snooze:$durationMillis")
                if (durationMillis == CapturePipeline.UNSNOOZE_DURATION_MS) {
                    snoozed = false
                }
                return true
            }

            override fun isStillActive(sbnKey: String): Boolean = false
            override fun isSnoozed(sbnKey: String): Boolean = snoozed
        }

        val released = CapturePipeline.executeReleaseSnoozed(
            suppressor = suppressor,
            sbnKey = "0|com.example.notificationshortcuts|1|null|10001",
            verifyDelayMillis = 0L,
        )

        assertTrue(released)
        assertEquals(listOf("snooze:${CapturePipeline.UNSNOOZE_DURATION_MS}"), actions)
    }

    @Test
    fun F20_executeReleaseSnoozed_fallsBackToCancelWhenStillInSnoozeHelper() = runBlocking {
        val actions = mutableListOf<String>()
        var snoozed = true
        val suppressor = object : ShadeSuppressor {
            override fun cancel(sbnKey: String): Boolean {
                actions.add("cancel")
                snoozed = false
                return true
            }

            override fun snooze(sbnKey: String, durationMillis: Long): Boolean {
                actions.add("snooze:$durationMillis")
                // Simulate stock AOSP snoozeNotificationInt ignoring already-snoozed keys
                return true
            }

            override fun isStillActive(sbnKey: String): Boolean = false
            override fun isSnoozed(sbnKey: String): Boolean = snoozed
        }

        val released = CapturePipeline.executeReleaseSnoozed(
            suppressor = suppressor,
            sbnKey = "0|com.example.notificationshortcuts|1|null|10001",
            verifyDelayMillis = 0L,
        )

        assertTrue(released)
        assertEquals(
            listOf(
                "snooze:${CapturePipeline.UNSNOOZE_DURATION_MS}",
                "cancel",
            ),
            actions,
        )
    }
}
