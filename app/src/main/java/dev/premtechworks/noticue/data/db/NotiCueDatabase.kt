package dev.premtechworks.noticue.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File

/**
 * Local-only Room database for NotiCue (SPEC.md PR-02, DESIGN.md §6).
 * Sensitive columns (title, body, otpCode) are encrypted via Android Keystore AES-256-GCM
 * before persistence in NotificationRepository.
 *
 * fallbackToDestructiveMigration is intentionally NOT enabled (PR-07).
 */
@Database(
    entities = [
        NotificationRecordEntity::class,
        AppProfileEntity::class,
        AppGroupEntity::class,
        AppGroupMembershipEntity::class,
        ReminderEntity::class,
    ],
    version = 3,
    exportSchema = false,
)
abstract class NotiCueDatabase : RoomDatabase() {
    abstract fun notificationDao(): NotificationDao
    abstract fun appProfileDao(): AppProfileDao
    abstract fun appGroupDao(): AppGroupDao
    abstract fun reminderDao(): ReminderDao

    companion object {
        const val DATABASE_NAME = "noticue_notifications.db"

        /**
         * Explicit non-destructive migration v1 -> v2 (SPEC.md PR-07, F-22, F-23; DESIGN.md §6).
         * Adds user-override tracking on app_profile plus app_group and app_group_membership tables.
         */
        val MIGRATION_1_2 = object : androidx.room.migration.Migration(1, 2) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `app_profile` ADD COLUMN `has_group_override` INTEGER NOT NULL DEFAULT 0",
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `app_group` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `name` TEXT NOT NULL,
                        `is_default` INTEGER NOT NULL DEFAULT 0,
                        `is_content_feed` INTEGER NOT NULL DEFAULT 0,
                        `created_at` INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_app_group_name` ON `app_group` (`name`)",
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `app_group_membership` (
                        `group_id` INTEGER NOT NULL,
                        `package_name` TEXT NOT NULL,
                        PRIMARY KEY(`group_id`, `package_name`),
                        FOREIGN KEY(`group_id`) REFERENCES `app_group`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_app_group_membership_package_name` ON `app_group_membership` (`package_name`)",
                )
            }
        }

        /**
         * Explicit non-destructive migration v2 -> v3 (SPEC.md PR-07, F-30, F-31; DESIGN.md §6).
         * Adds the local encrypted reminder table with ON DELETE SET NULL link to notification_record.
         */
        val MIGRATION_2_3 = object : androidx.room.migration.Migration(2, 3) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `reminder` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `encrypted_title` TEXT NOT NULL,
                        `encrypted_note` TEXT,
                        `due_at` INTEGER NOT NULL,
                        `state` TEXT NOT NULL,
                        `created_at` INTEGER NOT NULL,
                        `fired_at` INTEGER,
                        `source_record_id` INTEGER,
                        `source_package_name` TEXT,
                        `source_app_label` TEXT,
                        `encrypted_source_title` TEXT,
                        `encrypted_source_body` TEXT,
                        FOREIGN KEY(`source_record_id`) REFERENCES `notification_record`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_reminder_due_at` ON `reminder` (`due_at`)",
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_reminder_source_record_id` ON `reminder` (`source_record_id`)",
                )
            }
        }

        fun build(context: Context): NotiCueDatabase {
            return Room.databaseBuilder(
                context.applicationContext,
                NotiCueDatabase::class.java,
                DATABASE_NAME,
            )
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                .build()
        }
    }
}

/**
 * Coordinates lifecycle of [NotiCueDatabase] so "Delete everything & reset" (SPEC.md F-10 AC-10.4)
 * can cleanly detach active Flow collectors, close Room, and physically delete the database files
 * from disk without crashing live ViewModels.
 */
class ResettableDatabaseManager(context: Context) {
    private val appContext = context.applicationContext
    private val lock = Any()

    private val _databaseFlow = MutableStateFlow<NotiCueDatabase?>(
        if (appContext.getDatabasePath(NotiCueDatabase.DATABASE_NAME).exists()) {
            NotiCueDatabase.build(appContext)
        } else {
            null
        },
    )
    val databaseFlow: StateFlow<NotiCueDatabase?> = _databaseFlow.asStateFlow()

    fun currentOrNull(): NotiCueDatabase? = _databaseFlow.value

    fun ensureOpen(): NotiCueDatabase {
        _databaseFlow.value?.let { return it }
        synchronized(lock) {
            _databaseFlow.value?.let { return it }
            val created = NotiCueDatabase.build(appContext)
            _databaseFlow.value = created
            return created
        }
    }

    /**
     * Detaches observers, closes the SQLite connection, and deletes the primary DB + WAL/SHM files.
     * Returns true if the primary database file no longer exists on disk (F-10 AC-10.4).
     */
    fun closeAndDeleteFiles(): Boolean {
        val toClose: NotiCueDatabase?
        synchronized(lock) {
            toClose = _databaseFlow.value
            _databaseFlow.value = null
        }
        runCatching { toClose?.close() }
        appContext.deleteDatabase(NotiCueDatabase.DATABASE_NAME)
        val dbFile = appContext.getDatabasePath(NotiCueDatabase.DATABASE_NAME)
        listOf(
            dbFile,
            File(dbFile.path + "-wal"),
            File(dbFile.path + "-shm"),
            File(dbFile.path + "-journal"),
        ).forEach { file ->
            if (file.exists()) {
                runCatching { file.delete() }
            }
        }
        return !dbFile.exists()
    }

    /**
     * Measures total on-disk footprint of the Room database including WAL/SHM files (DESIGN.md D-12).
     */
    fun measureDatabaseBytes(): Long {
        val dbFile = appContext.getDatabasePath(NotiCueDatabase.DATABASE_NAME)
        if (!dbFile.exists()) return 0L
        val files = listOf(
            dbFile,
            File(dbFile.path + "-wal"),
            File(dbFile.path + "-shm"),
        )
        return files.sumOf { if (it.exists()) it.length() else 0L }
    }
}
