package com.nikhil.sentinelx.data

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Dao
interface ChronicleDao {
    @Query("SELECT * FROM chronicles ORDER BY timestamp DESC")
    fun getAllChronicles(): Flow<List<ChronicleEntity>>

    @Query("SELECT * FROM chronicles")
    fun getAllChroniclesSync(): List<ChronicleEntity>

    @Query("DELETE FROM chronicles")
    fun deleteAllSync()

    /** Sentinel Cloud's sync writer: removes the rows it is about to rewrite or drop. */
    @Query("DELETE FROM chronicles WHERE id IN (:ids)")
    fun deleteByIdsSync(ids: List<Int>)

    // 🪄 Single Insert with Replace logic
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertChronicle(chronicle: ChronicleEntity)

    @Update
    suspend fun updateChronicle(chronicle: ChronicleEntity)

    @Delete
    suspend fun deleteChronicle(chronicle: ChronicleEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun importChroniclesSync(chronicles: List<ChronicleEntity>)
}