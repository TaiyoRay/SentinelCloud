package com.nikhil.sentinelx.data

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Dao
interface ProphecyDao {
    @Query("SELECT * FROM prophecies ORDER BY timestamp DESC")
    fun getAllProphecies(): Flow<List<ProphecyEntity>>

    @Query("SELECT * FROM prophecies")
    fun getAllPropheciesSync(): List<ProphecyEntity>

    @Query("DELETE FROM prophecies")
    fun deleteAllSync()

    /** Sentinel Cloud's sync writer: removes the rows it is about to rewrite or drop. */
    @Query("DELETE FROM prophecies WHERE id IN (:ids)")
    fun deleteByIdsSync(ids: List<Int>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertProphecy(prophecy: ProphecyEntity)

    /**
     * For toggles (pin, archive, lock, checkbox ticks) that carry the row's own id.
     * Matches by primary key, so it can never touch a different note.
     */
    @Update
    suspend fun updateProphecy(prophecy: ProphecyEntity)

    /** Notes moved to another folder — by hand, or because their folder was renamed. */
    @Update
    suspend fun updateProphecies(prophecies: List<ProphecyEntity>)

    @Delete
    suspend fun deleteProphecy(prophecy: ProphecyEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun importPropheciesSync(prophecies: List<ProphecyEntity>)

    // ── Folder membership ────────────────────────────────────────────────────
    // The join to note_folders is the folder *name* (case-insensitive), so folder
    // operations rewrite the member notes. FolderTree works out which ones; the
    // ViewModel writes them with updateProphecies in one transaction, so a rename or a
    // bulk move can never half-apply.

    @Query("UPDATE prophecies SET isArchived = 1, isPinned = 0 WHERE id IN (:ids)")
    suspend fun archiveNotes(ids: List<Int>)

    @Query("UPDATE prophecies SET isArchived = 0 WHERE id IN (:ids)")
    suspend fun unarchiveNotes(ids: List<Int>)

    @Query("UPDATE prophecies SET isPinned = :pinned WHERE id IN (:ids) AND isArchived = 0")
    suspend fun pinNotes(ids: List<Int>, pinned: Boolean)

    @Query("DELETE FROM prophecies WHERE id IN (:ids)")
    suspend fun deleteNotes(ids: List<Int>)
}