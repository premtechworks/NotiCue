package dev.premtechworks.noticue.domain.assistant

import dev.premtechworks.noticue.core.clipboard.OtpClipboardHelper
import dev.premtechworks.noticue.domain.model.NotificationItem
import dev.premtechworks.noticue.domain.model.NotificationStatus
import dev.premtechworks.noticue.domain.model.NotificationTag
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure JVM unit tests for Stage 8 Assistant domain logic (SPEC.md F-27, F-28, F-29, PR-05, PR-12).
 */
class AssistantDigestCalculatorTest {

    private val now = 1_750_000_000_000L
    private val oneHourMs = 60L * 60L * 1000L

    private fun sampleItem(
        id: Long,
        appLabel: String = "Bank",
        updatedAt: Long = now - oneHourMs,
        tags: Set<NotificationTag> = emptySet(),
        otpCode: String? = null,
        status: NotificationStatus = NotificationStatus.ACTIVE,
    ) = NotificationItem(
        id = id,
        sbnKey = "0|pkg|$id|null|1000",
        packageName = "com.example.${appLabel.lowercase()}",
        appLabel = appLabel,
        postedAt = updatedAt,
        capturedAt = updatedAt,
        updatedAt = updatedAt,
        title = "Title $id",
        body = "Body $id",
        stackCount = null,
        isGroupSummary = false,
        groupKey = null,
        platformCategory = null,
        status = status,
        dismissedAt = null,
        removedReason = null,
        hiddenFromShade = false,
        hideReason = null,
        suppressedCount = 0,
        isClearable = true,
        otpCode = otpCode,
        tags = tags,
        matchedRuleIds = emptyList(),
    )

    @Test
    fun computeDigest_reconcilesLast24HoursCountsAndExcludesOlderRecords() {
        val records = listOf(
            // Within 24h
            sampleItem(id = 1, appLabel = "Auth", updatedAt = now - 2 * oneHourMs, tags = setOf(NotificationTag.OTP), otpCode = "482913"),
            sampleItem(id = 2, appLabel = "Bank", updatedAt = now - 1 * oneHourMs, tags = setOf(NotificationTag.OTP), otpCode = "910244"),
            sampleItem(id = 3, appLabel = "Wallet", updatedAt = now - 3 * oneHourMs, tags = setOf(NotificationTag.TRANSACTION)),
            sampleItem(id = 4, appLabel = "Shop", updatedAt = now - 5 * oneHourMs, tags = setOf(NotificationTag.PROMOTIONAL)),
            sampleItem(
                id = 5,
                appLabel = "Card",
                updatedAt = now - 4 * oneHourMs,
                tags = setOf(NotificationTag.TRANSACTION, NotificationTag.PROMOTIONAL),
                status = NotificationStatus.DISMISSED,
            ),
            // Outside 24h (25 hours ago) -> must be excluded from 24h digest
            sampleItem(id = 6, appLabel = "OldAuth", updatedAt = now - 25 * oneHourMs, tags = setOf(NotificationTag.OTP), otpCode = "111111"),
            sampleItem(id = 7, appLabel = "OldBank", updatedAt = now - 30 * oneHourMs, tags = setOf(NotificationTag.TRANSACTION)),
            sampleItem(id = 8, appLabel = "OldShop", updatedAt = now - 48 * oneHourMs, tags = setOf(NotificationTag.PROMOTIONAL)),
        )

        val summary = AssistantDigestCalculator.computeDigest(records, nowMillis = now)

        assertEquals(2, summary.otpCount)
        assertEquals(2, summary.transactionCount)
        assertEquals(2, summary.promotionalCount)
        assertEquals("910244", summary.latestOtpDigits)
        assertEquals("Bank", summary.latestOtpAppLabel)
        assertFalse(summary.isEmpty)

        // AC-29.1: Counts reconcile identically with the filtered lists opened by each digest row
        assertEquals(summary.otpCount, AssistantDigestCalculator.filterTagInLast24Hours(records, NotificationTag.OTP, now).size)
        assertEquals(summary.transactionCount, AssistantDigestCalculator.filterTagInLast24Hours(records, NotificationTag.TRANSACTION, now).size)
        assertEquals(summary.promotionalCount, AssistantDigestCalculator.filterTagInLast24Hours(records, NotificationTag.PROMOTIONAL, now).size)
    }

    @Test
    fun computeDigest_emptyHistoryProducesZeroSummaryAndNullLatestOtp() {
        val summary = AssistantDigestCalculator.computeDigest(emptyList(), nowMillis = now)

        assertTrue(summary.isEmpty)
        assertEquals(0, summary.otpCount)
        assertEquals(0, summary.transactionCount)
        assertEquals(0, summary.promotionalCount)
        assertNull(summary.latestOtpDigits)
        assertNull(summary.latestOtpAppLabel)
    }

    @Test
    fun computeDigest_otpTaggedRecordWithoutExtractableCodeExposesNullLatestDigits() {
        val records = listOf(
            sampleItem(id = 1, tags = setOf(NotificationTag.OTP), otpCode = null),
            sampleItem(id = 2, tags = setOf(NotificationTag.OTP), otpCode = "   "),
        )

        val summary = AssistantDigestCalculator.computeDigest(records, nowMillis = now)

        assertEquals(2, summary.otpCount)
        assertNull(summary.latestOtpDigits)
    }

    @Test
    fun otpClipboardHelper_extractDigitsOnlyStripsNonDigitsAndRejectsEmpty() {
        assertEquals("482913", OtpClipboardHelper.extractDigitsOnly("482913"))
        assertEquals("482913", OtpClipboardHelper.extractDigitsOnly("Code: 482-913"))
        assertNull(OtpClipboardHelper.extractDigitsOnly(null))
        assertNull(OtpClipboardHelper.extractDigitsOnly(""))
        assertNull(OtpClipboardHelper.extractDigitsOnly("no digits here"))
    }

    @Test
    fun otpClipboardHelper_inAppConfirmationSuppressedOnAndroid13AndAbove() {
        // AC-27.3: Show in-app snackbar on API 26..32; rely on system confirmation on API 33+
        assertTrue(OtpClipboardHelper.shouldShowInAppCopyConfirmation(sdkInt = 26))
        assertTrue(OtpClipboardHelper.shouldShowInAppCopyConfirmation(sdkInt = 32))
        assertFalse(OtpClipboardHelper.shouldShowInAppCopyConfirmation(sdkInt = 33))
        assertFalse(OtpClipboardHelper.shouldShowInAppCopyConfirmation(sdkInt = 36))
    }

    @Test
    fun otpClipboardHelper_shouldAutoCopyRespectsMasterAndOptInGate() {
        // AC-28.1: Off by default -> never touches clipboard
        assertFalse(OtpClipboardHelper.shouldAutoCopy(assistantEnabled = true, autoCopyOtp = false, rawOtpCode = "482913"))
        // D-18: Master off disables auto-copy even if sub-toggle was previously true
        assertFalse(OtpClipboardHelper.shouldAutoCopy(assistantEnabled = false, autoCopyOtp = true, rawOtpCode = "482913"))
        // AC-27.5: No extractable digits -> never copies
        assertFalse(OtpClipboardHelper.shouldAutoCopy(assistantEnabled = true, autoCopyOtp = true, rawOtpCode = null))
        assertFalse(OtpClipboardHelper.shouldAutoCopy(assistantEnabled = true, autoCopyOtp = true, rawOtpCode = "abc"))
        // AC-28.2: Both on + valid digits -> copies
        assertTrue(OtpClipboardHelper.shouldAutoCopy(assistantEnabled = true, autoCopyOtp = true, rawOtpCode = "482913"))
    }
}
