package dev.premtechworks.noticue.domain.model

/**
 * Core domain models for captured notifications and per-app profiles (SPEC.md F-01, F-06, F-07, F-19).
 */
enum class NotificationStatus {
    ACTIVE,
    DISMISSED,
}

enum class HideReason {
    APP_RULE,
    PROMO,
    GROUP_CHAT,
    CONTENT,
}

enum class NotificationTag {
    OTP,
    TRANSACTION,
    PROMOTIONAL,
    GROUP_CHAT,
    CONTENT,
}

/**
 * Decrypted domain representation of a stored notification. UI layers consume this model,
 * never raw Room entities or ciphertext.
 */
data class NotificationItem(
    val id: Long,
    val sbnKey: String,
    val packageName: String,
    val appLabel: String,
    val postedAt: Long,
    val capturedAt: Long,
    val updatedAt: Long,
    val title: String?,
    val body: String?,
    val stackCount: Int?,
    val isGroupSummary: Boolean,
    val groupKey: String?,
    val platformCategory: String?,
    val status: NotificationStatus,
    val dismissedAt: Long?,
    val removedReason: Int?,
    val hiddenFromShade: Boolean,
    val hideReason: HideReason?,
    val suppressedCount: Int,
    val isClearable: Boolean,
    val otpCode: String?,
    val tags: Set<NotificationTag>,
    val matchedRuleIds: List<String>,
)

data class AppProfileItem(
    val packageName: String,
    val label: String,
    val derivedCategory: String,
    val isSuppressed: Boolean,
    val isContent: Boolean,
    val firstSeenAt: Long,
    val lastSeenAt: Long,
    val hasGroupOverride: Boolean = false,
)

data class EngineCounts(
    val total: Int = 0,
    val active: Int = 0,
    val dismissed: Int = 0,
)
