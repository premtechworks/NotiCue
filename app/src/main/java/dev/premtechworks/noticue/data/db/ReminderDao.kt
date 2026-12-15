package dev.premtechworks.noticue.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/**
 * Room DAO for local re-alert reminders (SPEC.md F-30, F-31; DESIGN.md §6, §7.6).
 */
@Dao
interface ReminderDao {

    @Query("SELECT * FROM reminder ORDER BY due_at ASC, id ASC")
    fun observeAll(): Flow<List<ReminderEntity>>

    @Query("SELECT * FROM reminder ORDER BY id ASC")
    suspend fun findAllOnce(): List<ReminderEntity>

    @Query("SELECT * FROM reminder WHERE id = :id LIMIT 1")
    suspend fun findById(id: Long): ReminderEntity?

    @Query("SELECT * FROM reminder WHERE state = 'PENDING' ORDER BY due_at ASC")
    suspend fun findAllPending(): List<ReminderEntity>

    /**
     * Finds pending reminders whose linked notification record was deleted (FK SET NULL, AC-30.7).
     */
    @Query("SELECT id FROM reminder WHERE state = 'PENDING' AND source_record_id IS NULL")
    suspend fun findOrphanedPendingIds(): List<Long>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(entity: ReminderEntity): Long

    @Update
    suspend fun update(entity: ReminderEntity): Int

    @Query("UPDATE reminder SET state = 'FIRED', fired_at = :firedAt WHERE id = :id AND state = 'PENDING'")
    suspend fun markFired(id: Long, firedAt: Long): Int

    @Query("UPDATE reminder SET state = 'MISSED' WHERE id = :id AND state = 'PENDING'")
    suspend fun markMissed(id: Long): Int

    @Query("UPDATE reminder SET state = 'CANCELLED' WHERE id = :id AND state = 'PENDING'")
    suspend fun markCancelled(id: Long): Int

    @Query("UPDATE reminder SET state = 'CANCELLED' WHERE id IN (:ids) AND state = 'PENDING'")
    suspend fun markCancelledByIds(ids: List<Long>): Int

    @Query("DELETE FROM reminder WHERE id = :id")
    suspend fun deleteById(id: Long): Int

    @Query("DELETE FROM reminder")
    suspend fun deleteAll(): Int
}
