package dev.premtechworks.noticue.data.db

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Room table for captured notifications (DESIGN.md §6, adapted to field-level AES-256-GCM encryption).
 *
 * Sensitive fields ([encryptedTitle], [encryptedBody], [encryptedOtpCode]) are stored exclusively as
 * Keystore-backed AES-256-GCM ciphertext strings (SPEC.md PR-02, PR-09, PR-10).
 *
 * [sbnKey] is deliberately non-unique so updates after dismissal create a new ACTIVE row (F-06 AC-06.5).
 */
@Entity(
    tableName = "notification_record",
    indices = [
        Index(value = ["package_name", "posted_at"]),
        Index(value = ["status", "posted_at"]),
        Index(value = ["posted_at"]),
        Index(value = ["hidden_from_shade"]),
        Index(value = ["sbn_key", "status"]),
    ],
)
data class NotificationRecordEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    @ColumnInfo(name = "sbn_key")
    val sbnKey: String,
    @ColumnInfo(name = "package_name")
    val packageName: String,
    @ColumnInfo(name = "app_label")
    val appLabel: String,
    @ColumnInfo(name = "posted_at")
    val postedAt: Long,
    @ColumnInfo(name = "captured_at")
    val capturedAt: Long,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long,
    @ColumnInfo(name = "encrypted_title")
    val encryptedTitle: String?,
    @ColumnInfo(name = "encrypted_body")
    val encryptedBody: String?,
    @ColumnInfo(name = "stack_count")
    val stackCount: Int?,
    @ColumnInfo(name = "is_group_summary")
    val isGroupSummary: Boolean = false,
    @ColumnInfo(name = "group_key")
    val groupKey: String?,
    @ColumnInfo(name = "platform_category")
    val platformCategory: String?,
    @ColumnInfo(name = "status")
    val status: String = "ACTIVE",
    @ColumnInfo(name = "dismissed_at")
    val dismissedAt: Long? = null,
    @ColumnInfo(name = "removed_reason")
    val removedReason: Int? = null,
    @ColumnInfo(name = "hidden_from_shade")
    val hiddenFromShade: Boolean = false,
    @ColumnInfo(name = "hide_reason")
    val hideReason: String? = null,
    @ColumnInfo(name = "suppressed_count")
    val suppressedCount: Int = 0,
    @ColumnInfo(name = "is_clearable")
    val isClearable: Boolean = true,
    @ColumnInfo(name = "encrypted_otp_code")
    val encryptedOtpCode: String? = null,
    @ColumnInfo(name = "tags_csv")
    val tagsCsv: String = "",
    @ColumnInfo(name = "matched_rule_ids_csv")
    val matchedRuleIdsCsv: String = "",
)

/**
 * Lazy per-app metadata and rule state (SPEC.md PR-13, F-21, F-23).
 * Populated only for packages that have posted a notification or been configured by the user.
 */
@Entity(tableName = "app_profile")
data class AppProfileEntity(
    @PrimaryKey
    @ColumnInfo(name = "package_name")
    val packageName: String,
    @ColumnInfo(name = "label")
    val label: String,
    @ColumnInfo(name = "derived_category")
    val derivedCategory: String,
    @ColumnInfo(name = "is_suppressed")
    val isSuppressed: Boolean = false,
    @ColumnInfo(name = "is_content")
    val isContent: Boolean = false,
    @ColumnInfo(name = "first_seen_at")
    val firstSeenAt: Long,
    @ColumnInfo(name = "last_seen_at")
    val lastSeenAt: Long,
    @ColumnInfo(name = "has_group_override", defaultValue = "0")
    val hasGroupOverride: Boolean = false,
)

/**
 * Local app group table (SPEC.md F-22, F-23, F-24; DESIGN.md §6).
 * Seeded derived category groups have [isDefault] = true; content groups and manually enabled
 * Feeds groups have [isContentFeed] = true.
 */
@Entity(
    tableName = "app_group",
    indices = [
        Index(value = ["name"], unique = true),
    ],
)
data class AppGroupEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    @ColumnInfo(name = "name")
    val name: String,
    @ColumnInfo(name = "is_default", defaultValue = "0")
    val isDefault: Boolean = false,
    @ColumnInfo(name = "is_content_feed", defaultValue = "0")
    val isContentFeed: Boolean = false,
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
)

/**
 * Many-to-many join table between [AppGroupEntity] and package names (SPEC.md F-22 AC-22.5).
 * Deleting a group cascades only its membership rows, leaving app profiles and records untouched (AC-22.2).
 */
@Entity(
    tableName = "app_group_membership",
    primaryKeys = ["group_id", "package_name"],
    foreignKeys = [
        androidx.room.ForeignKey(
            entity = AppGroupEntity::class,
            parentColumns = ["id"],
            childColumns = ["group_id"],
            onDelete = androidx.room.ForeignKey.CASCADE,
        ),
    ],
    indices = [
        Index(value = ["package_name"]),
    ],
)
data class AppGroupMembershipEntity(
    @ColumnInfo(name = "group_id")
    val groupId: Long,
    @ColumnInfo(name = "package_name")
    val packageName: String,
)

/**
 * Local reminder table (SPEC.md F-30, F-31, PR-02; DESIGN.md §6).
 *
 * - User title, optional note, and linked notification title/body snapshots are encrypted with
 *   Keystore-backed AES-256-GCM before storage (PR-02).
 * - ForeignKey on [sourceRecordId] uses ON DELETE SET NULL so deleting the source notification
 *   can be detected immediately and any PENDING linked reminder is cancelled (F-30 AC-30.7).
 */
@Entity(
    tableName = "reminder",
    foreignKeys = [
        androidx.room.ForeignKey(
            entity = NotificationRecordEntity::class,
            parentColumns = ["id"],
            childColumns = ["source_record_id"],
            onDelete = androidx.room.ForeignKey.SET_NULL,
        ),
    ],
    indices = [
        Index(value = ["due_at"]),
        Index(value = ["source_record_id"]),
    ],
)
data class ReminderEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    @ColumnInfo(name = "encrypted_title")
    val encryptedTitle: String,
    @ColumnInfo(name = "encrypted_note")
    val encryptedNote: String? = null,
    @ColumnInfo(name = "due_at")
    val dueAt: Long,
    @ColumnInfo(name = "state")
    val state: String = "PENDING",
    @ColumnInfo(name = "created_at")
    val createdAt: Long,
    @ColumnInfo(name = "fired_at")
    val firedAt: Long? = null,
    @ColumnInfo(name = "source_record_id")
    val sourceRecordId: Long? = null,
    @ColumnInfo(name = "source_package_name")
    val sourcePackageName: String? = null,
    @ColumnInfo(name = "source_app_label")
    val sourceAppLabel: String? = null,
    @ColumnInfo(name = "encrypted_source_title")
    val encryptedSourceTitle: String? = null,
    @ColumnInfo(name = "encrypted_source_body")
    val encryptedSourceBody: String? = null,
)

