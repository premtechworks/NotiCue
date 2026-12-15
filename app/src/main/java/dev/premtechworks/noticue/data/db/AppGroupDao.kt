package dev.premtechworks.noticue.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/**
 * Room DAO for local app groups and multi-group memberships (SPEC.md F-22, F-23, F-24; DESIGN.md §6).
 */
@Dao
interface AppGroupDao {

    @Query("SELECT * FROM app_group ORDER BY name COLLATE NOCASE ASC")
    fun observeAllGroups(): Flow<List<AppGroupEntity>>

    @Query("SELECT * FROM app_group_membership")
    fun observeAllMemberships(): Flow<List<AppGroupMembershipEntity>>

    @Query("SELECT * FROM app_group ORDER BY name COLLATE NOCASE ASC")
    suspend fun getAllGroupsOnce(): List<AppGroupEntity>

    @Query("SELECT * FROM app_group WHERE id = :groupId LIMIT 1")
    suspend fun findGroupById(groupId: Long): AppGroupEntity?

    @Query("SELECT * FROM app_group WHERE LOWER(name) = LOWER(:name) LIMIT 1")
    suspend fun findGroupByNameIgnoreCase(name: String): AppGroupEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertGroup(group: AppGroupEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertGroupIgnore(group: AppGroupEntity): Long

    @Update
    suspend fun updateGroup(group: AppGroupEntity)

    @Query("DELETE FROM app_group WHERE id = :groupId")
    suspend fun deleteGroupById(groupId: Long): Int

    @Query("DELETE FROM app_group")
    suspend fun deleteAllGroups(): Int

    @Query("SELECT * FROM app_group_membership")
    suspend fun getAllMembershipsOnce(): List<AppGroupMembershipEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertMembership(membership: AppGroupMembershipEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertMemberships(memberships: List<AppGroupMembershipEntity>)

    @Query("DELETE FROM app_group_membership WHERE group_id = :groupId")
    suspend fun deleteMembershipsForGroup(groupId: Long)

    @Query("SELECT package_name FROM app_group_membership WHERE group_id = :groupId")
    suspend fun findPackagesForGroup(groupId: Long): List<String>

    @Query("SELECT DISTINCT package_name FROM app_group_membership WHERE group_id IN (:groupIds)")
    suspend fun findPackagesForGroups(groupIds: List<Long>): List<String>

    @Query("SELECT COUNT(*) FROM app_group_membership WHERE package_name = :packageName")
    suspend fun countMembershipsForPackage(packageName: String): Int

    @Query(
        """
        SELECT COUNT(*) FROM app_profile p
        WHERE p.has_group_override = 0
          AND NOT EXISTS (
              SELECT 1 FROM app_group_membership m WHERE m.package_name = p.package_name
          )
        """
    )
    suspend fun countUnsyncedProfiles(): Int
}
