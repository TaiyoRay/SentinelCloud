package com.nikhil.sentinelx.data

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Dao
interface CashBookDao {

    // Newest day first, and within a day the morning before the evening — cash goes
    // back to the office before that night's takings come home. Ordering by timestamp
    // alone would interleave them by whichever was typed in first.
    @Query("SELECT * FROM cash_book ORDER BY entryDate DESC, slot ASC, timestamp ASC")
    fun getAllEntries(): Flow<List<CashEntryEntity>>

    @Query("SELECT * FROM cash_book WHERE entryDate BETWEEN :from AND :to ORDER BY entryDate DESC, slot ASC, timestamp ASC")
    fun getEntriesForRange(from: Long, to: Long): Flow<List<CashEntryEntity>>

    @Query("SELECT COUNT(*) FROM cash_book WHERE status != 'VERIFIED'")
    fun getPendingCount(): Flow<Int>

    @Query("SELECT * FROM cash_book")
    fun getAllEntriesSync(): List<CashEntryEntity>

    @Query("DELETE FROM cash_book")
    fun deleteAllSync()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEntry(entry: CashEntryEntity): Long

    @Update
    suspend fun updateEntry(entry: CashEntryEntity)

    @Delete
    suspend fun deleteEntry(entry: CashEntryEntity)

    // 🪄 THE RESTORE ENGINE: Syncs records perfectly during backup restore
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun importCashEntriesSync(entries: List<CashEntryEntity>)
}
