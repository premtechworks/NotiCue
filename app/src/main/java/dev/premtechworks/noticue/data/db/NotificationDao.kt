package dev.premtechworks.noticue.data.db

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/**
 * Count-only SQLite projection for Insights aggregation (SPEC.md F-32, PR-10).
 * Never selects encrypted title, body, or OTP columns.
 */
data class InsightsAppAggregateRow(
    @ColumnInfo(name = "package_name")
    val packageName: String,
    @ColumnInfo(name = "app_label")
    val appLabel: String,
    @ColumnInfo(name = "total_count")
    val totalCount: Int,
    @ColumnInfo(name = "suppressed_count")
    val suppressedCount: Int,
)

/**
 * Count-only SQLite projection for Periodic Suppressed Notifications Digest Summaries.
 * Never selects encrypted title, body, or OTP columns (PR-10, PR-11).
 */
data class SuppressedAppCountRow(
    @ColumnInfo(name = "package_name")
    val packageName: String,
    @ColumnInfo(name = "app_label")
    val appLabel: String,
    @ColumnInfo(name = "active_suppressed_count")
    val activeSuppressedCount: Int,
)

/**
 * Count-only SQLite projection for the Apps directory (SPEC.md F-34, PR-10, PR-13; DESIGN.md D-17).
 * Derives strictly from stored notification history and never reads encrypted title/body/OTP columns.
 */
data class AppDirectoryRow(
    @ColumnInfo(name = "package_name")
    val packageName: String,
    @ColumnInfo(name = "app_label")
    val appLabel: String,
    @ColumnInfo(name = "notification_count")
    val notificationCount: Int,
)

/**
 * Room DAO for notification records (SPEC.md F-01, F-06, F-08, F-09, F-11, F-17, F-32).
 * All reactive reads expose Flow<T>; all mutations are suspend functions.
 */
@Dao
interface NotificationDao {

    @Query("SELECT * FROM notification_record WHERE sbn_key = :sbnKey AND status = 'ACTIVE' ORDER BY updated_at DESC LIMIT 1")
    suspend fun findActiveBySbnKey(sbnKey: String): NotificationRecordEntity?

    @Query("SELECT * FROM notification_record WHERE sbn_key = :sbnKey AND posted_at = :postedAt ORDER BY updated_at DESC LIMIT 1")
    suspend fun findBySbnKeyAndPostedAt(sbnKey: String, postedAt: Long): NotificationRecordEntity?

    @Query("SELECT * FROM notification_record WHERE id = :id LIMIT 1")
    suspend fun findById(id: Long): NotificationRecordEntity?

    @Query("SELECT * FROM notification_record WHERE id IN (:ids)")
    suspend fun findByIds(ids: List<Long>): List<NotificationRecordEntity>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: NotificationRecordEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertReplace(entity: NotificationRecordEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertReplaceAll(entities: List<NotificationRecordEntity>)

    @Update
    suspend fun update(entity: NotificationRecordEntity)

    @Query(
        """
        UPDATE notification_record
        SET encrypted_title = :encryptedTitle,
            encrypted_body = :encryptedBody,
            encrypted_otp_code = :encryptedOtpCode
        WHERE id = :id AND updated_at = :expectedUpdatedAt
        """
    )
    suspend fun updateEncryptedFieldsIfUnchanged(
        id: Long,
        expectedUpdatedAt: Long,
        encryptedTitle: String?,
        encryptedBody: String?,
        encryptedOtpCode: String?,
    ): Int

    @Query(
        """
        UPDATE notification_record
        SET hidden_from_shade = 0,
            hide_reason = NULL,
            suppressed_count = CASE WHEN suppressed_count > 0 THEN suppressed_count - 1 ELSE 0 END,
            matched_rule_ids_csv = :matchedRuleIdsCsv
        WHERE id = :id
        """
    )
    suspend fun markOngoingCannotHide(
        id: Long,
        matchedRuleIdsCsv: String,
    ): Int

    @Query(
        """
        UPDATE notification_record
        SET status = 'DISMISSED', dismissed_at = :dismissedAt, removed_reason = :removedReason
        WHERE sbn_key = :sbnKey AND status = 'ACTIVE'
        """
    )
    suspend fun markActiveDismissedBySbnKey(
        sbnKey: String,
        dismissedAt: Long,
        removedReason: Int,
    ): Int

    @Query(
        """
        UPDATE notification_record
        SET status = 'DISMISSED', dismissed_at = :dismissedAt
        WHERE id = :id AND status = 'ACTIVE'
        """
    )
    suspend fun markDismissedById(id: Long, dismissedAt: Long): Int

    @Query(
        """
        UPDATE notification_record
        SET status = 'DISMISSED', dismissed_at = :dismissedAt
        WHERE id IN (:ids) AND status = 'ACTIVE'
        """
    )
    suspend fun markDismissedByIds(ids: List<Long>, dismissedAt: Long): Int

    @Query(
        """
        UPDATE notification_record
        SET status = 'ACTIVE', dismissed_at = NULL
        WHERE id = :id
        """
    )
    suspend fun restoreActiveById(id: Long): Int

    @Query(
        """
        UPDATE notification_record
        SET status = 'ACTIVE', dismissed_at = NULL
        WHERE id IN (:ids)
        """
    )
    suspend fun restoreActiveByIds(ids: List<Long>): Int

    @Query("SELECT id FROM notification_record WHERE package_name = :packageName AND status = 'ACTIVE'")
    suspend fun findActiveIdsByPackage(packageName: String): List<Long>

    @Query("SELECT * FROM notification_record ORDER BY updated_at DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<NotificationRecordEntity>>

    @Query("SELECT * FROM notification_record WHERE status = :status ORDER BY updated_at DESC")
    fun observeByStatus(status: String): Flow<List<NotificationRecordEntity>>

    @Query("SELECT * FROM notification_record ORDER BY updated_at DESC")
    fun observeAll(): Flow<List<NotificationRecordEntity>>

    @Query("SELECT * FROM notification_record ORDER BY id ASC")
    suspend fun findAllOnce(): List<NotificationRecordEntity>

    @Query("SELECT * FROM notification_record WHERE package_name = :packageName ORDER BY updated_at DESC")
    fun observeByPackage(packageName: String): Flow<List<NotificationRecordEntity>>

    @Query("SELECT COUNT(*) FROM notification_record")
    fun observeTotalCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM notification_record WHERE status = :status")
    fun observeCountByStatus(status: String): Flow<Int>

    /**
     * Indexed SQLite GROUP BY aggregation for Insights (SPEC.md F-32, PR-10; DESIGN.md §6, §7.5).
     * Never reads encrypted title, body, or OTP columns; executes strictly in SQLite.
     */
    @Query(
        """
        SELECT r.package_name AS package_name,
               COALESCE(p.label, MAX(r.app_label)) AS app_label,
               COUNT(*) AS total_count,
               COALESCE(SUM(r.suppressed_count), 0) AS suppressed_count
        FROM notification_record r
        LEFT JOIN app_profile p ON p.package_name = r.package_name
        WHERE r.posted_at >= :sinceMillis
        GROUP BY r.package_name
        ORDER BY total_count DESC, app_label COLLATE NOCASE ASC
        """
    )
    fun observeInsightsAggregates(sinceMillis: Long): Flow<List<InsightsAppAggregateRow>>

    /**
     * Reactive count-only directory of every package with at least one stored notification
     * (SPEC.md F-34 AC-34.1, PR-10, PR-13; DESIGN.md D-17). Never reads encrypted columns.
     */
    @Query(
        """
        SELECT r.package_name AS package_name,
               COALESCE(NULLIF(TRIM(p.label), ''), MAX(r.app_label)) AS app_label,
               COUNT(*) AS notification_count
        FROM notification_record r
        LEFT JOIN app_profile p ON p.package_name = r.package_name
        GROUP BY r.package_name
        """
    )
    fun observeAppDirectoryRows(): Flow<List<AppDirectoryRow>>

    /**
     * Reactive count-only summary of currently active (unread/un-dismissed) suppressed notifications
     * grouped by app for the Digest Summary Reminder UI & worker (PR-10, zero decryption).
     */
    @Query(
        """
        SELECT r.package_name AS package_name,
               COALESCE(p.label, MAX(r.app_label)) AS app_label,
               COUNT(*) AS active_suppressed_count
        FROM notification_record r
        LEFT JOIN app_profile p ON p.package_name = r.package_name
        WHERE r.status = 'ACTIVE' AND r.hidden_from_shade = 1
        GROUP BY r.package_name
        ORDER BY active_suppressed_count DESC, app_label COLLATE NOCASE ASC
        """
    )
    fun observeActiveSuppressedSummary(): Flow<List<SuppressedAppCountRow>>

    /**
     * One-shot count-only query of currently active suppressed notifications for DigestReminderWorker.
     */
    @Query(
        """
        SELECT r.package_name AS package_name,
               COALESCE(p.label, MAX(r.app_label)) AS app_label,
               COUNT(*) AS active_suppressed_count
        FROM notification_record r
        LEFT JOIN app_profile p ON p.package_name = r.package_name
        WHERE r.status = 'ACTIVE' AND r.hidden_from_shade = 1
        GROUP BY r.package_name
        ORDER BY active_suppressed_count DESC, app_label COLLATE NOCASE ASC
        """
    )
    suspend fun findActiveSuppressedSummary(): List<SuppressedAppCountRow>

    @Query("DELETE FROM notification_record WHERE id = :id")
    suspend fun deleteById(id: Long): Int

    @Query("DELETE FROM notification_record WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>): Int

    @Query("DELETE FROM notification_record WHERE package_name = :packageName")
    suspend fun deleteByPackage(packageName: String): Int

    @Query("DELETE FROM notification_record WHERE package_name IN (:packageNames)")
    suspend fun deleteByPackages(packageNames: List<String>): Int

    @Query("DELETE FROM notification_record")
    suspend fun deleteAll(): Int

    @Query(
        """
        UPDATE notification_record
        SET status = 'DISMISSED', dismissed_at = :dismissedAt
        WHERE status = 'ACTIVE' AND updated_at < :cutoffMillis
        """
    )
    suspend fun autoDismissOlderThan(cutoffMillis: Long, dismissedAt: Long): Int

    @Query("DELETE FROM notification_record WHERE updated_at < :cutoffMillis")
    suspend fun deleteOlderThan(cutoffMillis: Long): Int

    @Query("DELETE FROM notification_record WHERE status = 'DISMISSED'")
    suspend fun deleteAllDismissed(): Int

    @Query("DELETE FROM notification_record WHERE hidden_from_shade = 1")
    suspend fun deleteAllHidden(): Int

    @Query(
        """
        DELETE FROM notification_record
        WHERE id IN (
            SELECT id FROM notification_record
            ORDER BY updated_at DESC
            LIMIT -1 OFFSET :maxRecords
        )
        """
    )
    suspend fun trimToLimit(maxRecords: Int): Int
}

@Dao
interface AppProfileDao {

    @Query("SELECT * FROM app_profile WHERE package_name = :packageName LIMIT 1")
    suspend fun findByPackage(packageName: String): AppProfileEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(profile: AppProfileEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(profiles: List<AppProfileEntity>)

    @Query("SELECT * FROM app_profile ORDER BY label COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<AppProfileEntity>>

    @Query("SELECT * FROM app_profile ORDER BY label COLLATE NOCASE ASC")
    suspend fun findAllOnce(): List<AppProfileEntity>

    @Query("SELECT package_name FROM app_profile WHERE derived_category IN (:categories)")
    suspend fun findPackagesByCategories(categories: List<String>): List<String>

    @Query("UPDATE app_profile SET is_suppressed = :suppressed WHERE package_name = :packageName")
    suspend fun setSuppressed(packageName: String, suppressed: Boolean)

    @Query("UPDATE app_profile SET has_group_override = 1 WHERE package_name IN (:packageNames)")
    suspend fun markGroupOverride(packageNames: List<String>)

    @Query("DELETE FROM app_profile")
    suspend fun deleteAll(): Int
}
