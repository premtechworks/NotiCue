package dev.premtechworks.noticue.domain.model

/**
 * Domain representation of a local app group (SPEC.md F-22, F-23, F-24; DESIGN.md D-16).
 *
 * Groups organise apps for Inbox filtering (F-14), Retention bulk deletion (F-09),
 * Search discovery (F-26), and the Feeds reading surface (F-24).
 */
data class AppGroup(
    val id: Long,
    val name: String,
    val isDefault: Boolean,
    val isContentFeed: Boolean,
    val createdAt: Long,
    val memberPackages: Set<String>,
)

/**
 * Validation result for creating or renaming an app group (F-22 AC-22.1, AC-22.6).
 */
sealed interface GroupNameValidation {
    data class Valid(val normalizedName: String) : GroupNameValidation
    data object Empty : GroupNameValidation
    data object ReservedAll : GroupNameValidation
    data object Duplicate : GroupNameValidation
}

/**
 * Result of saving a group in GroupRepository.
 */
sealed interface GroupSaveResult {
    data class Success(val groupId: Long) : GroupSaveResult
    data class InvalidName(val validation: GroupNameValidation) : GroupSaveResult
    data object Failed : GroupSaveResult
}

/**
 * Presentation mode for the Feeds destination (SPEC.md F-24 AC-24.3, DESIGN.md D-08).
 */
enum class FeedPresentationMode {
    LIST,
    GRID,
}

/**
 * Chip option rendered in the Feeds horizontal chip row (SPEC.md F-24).
 */
data class FeedChipOption(
    val key: String?, // null represents "All" content feeds
    val label: String,
    val count: Int,
)
