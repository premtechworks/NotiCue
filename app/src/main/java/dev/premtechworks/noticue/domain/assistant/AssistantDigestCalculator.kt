package dev.premtechworks.noticue.domain.assistant

import dev.premtechworks.noticue.core.clipboard.OtpClipboardHelper
import dev.premtechworks.noticue.domain.model.NotificationItem
import dev.premtechworks.noticue.domain.model.NotificationTag

/**
 * Local 24-hour Assistant digest summary (SPEC.md F-29, DESIGN.md D-18).
 *
 * Privacy invariant PR-05 / AC-29.4: UI must NEVER display [latestOtpDigits] on the Assistant
 * screen; it is used solely by the explicit "Copy code" action.
 */
data class AssistantDigestSummary(
    val otpCount: Int = 0,
    val transactionCount: Int = 0,
    val promotionalCount: Int = 0,
    val latestOtpDigits: String? = null,
    val latestOtpAppLabel: String? = null,
    val latestOtpUpdatedAt: Long? = null,
) {
    val totalTaggedCount: Int
        get() = otpCount + transactionCount + promotionalCount

    val isEmpty: Boolean
        get() = otpCount == 0 && transactionCount == 0 && promotionalCount == 0

    fun countFor(tag: NotificationTag): Int = when (tag) {
        NotificationTag.OTP -> otpCount
        NotificationTag.TRANSACTION -> transactionCount
        NotificationTag.PROMOTIONAL -> promotionalCount
        else -> 0
    }
}

/**
 * Pure local calculator for the Assistant 24-hour digest (SPEC.md F-29 AC-29.1..AC-29.4).
 *
 * Uses the exact same tag membership predicate as Search shortcuts (F-26) scoped to the trailing
 * 24-hour window so counts always reconcile identically with filtered tag sheets.
 */
object AssistantDigestCalculator {

    const val WINDOW_MILLIS: Long = 24L * 60L * 60L * 1000L

    val DIGEST_TAGS: List<NotificationTag> = listOf(
        NotificationTag.OTP,
        NotificationTag.TRANSACTION,
        NotificationTag.PROMOTIONAL,
    )

    fun filterLast24Hours(
        records: List<NotificationItem>,
        nowMillis: Long,
    ): List<NotificationItem> {
        val cutoffMillis = nowMillis - WINDOW_MILLIS
        return records.filter { it.updatedAt >= cutoffMillis }
    }

    fun filterTagInLast24Hours(
        records: List<NotificationItem>,
        tag: NotificationTag,
        nowMillis: Long,
    ): List<NotificationItem> {
        val cutoffMillis = nowMillis - WINDOW_MILLIS
        return records
            .filter { it.updatedAt >= cutoffMillis && tag in it.tags }
            .sortedByDescending { it.updatedAt }
    }

    fun computeDigest(
        records: List<NotificationItem>,
        nowMillis: Long,
    ): AssistantDigestSummary {
        val recent = filterLast24Hours(records, nowMillis)
        var otpCount = 0
        var transactionCount = 0
        var promotionalCount = 0
        var latestOtpRecord: NotificationItem? = null
        var latestOtpDigits: String? = null

        for (item in recent) {
            if (NotificationTag.OTP in item.tags) {
                otpCount += 1
                val digits = OtpClipboardHelper.extractDigitsOnly(item.otpCode)
                if (digits != null &&
                    (latestOtpRecord == null || item.updatedAt > latestOtpRecord.updatedAt)
                ) {
                    latestOtpRecord = item
                    latestOtpDigits = digits
                }
            }
            if (NotificationTag.TRANSACTION in item.tags) {
                transactionCount += 1
            }
            if (NotificationTag.PROMOTIONAL in item.tags) {
                promotionalCount += 1
            }
        }

        return AssistantDigestSummary(
            otpCount = otpCount,
            transactionCount = transactionCount,
            promotionalCount = promotionalCount,
            latestOtpDigits = latestOtpDigits,
            latestOtpAppLabel = latestOtpRecord?.appLabel,
            latestOtpUpdatedAt = latestOtpRecord?.updatedAt,
        )
    }
}
