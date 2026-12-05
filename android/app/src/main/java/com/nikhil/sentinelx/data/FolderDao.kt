package com.nikhil.sentinelx.data

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Dao
interface FolderDao {
    @Query("SELECT * FROM note_folders ORDER BY name COLLATE NOCASE")
    fun getAllFolders(): Flow<List<FolderEntity>>

    @Query("SELECT * FROM note_folders")
    fun getAllFoldersSync(): List<FolderEntity>

    @Query("DELETE FROM note_folders")
    fun deleteAllSync()

    /** Sentinel Cloud's sync writer: removes the rows it is about to rewrite or drop. */
    @Query("DELETE FROM note_folders WHERE id IN (:ids)")
    fun deleteByIdsSync(ids: List<Int>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFolder(folder: FolderEntity)

    /**
     * Matches by primary key — unlike the REPLACE insert it can never satisfy the
     * name index by deleting a different folder. Rename dialogs guard the index.
     */
    @Update
    suspend fun updateFolder(folder: FolderEntity)

    @Delete
    suspend fun deleteFolder(folder: FolderEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun importFoldersSync(folders: List<FolderEntity>)
}
