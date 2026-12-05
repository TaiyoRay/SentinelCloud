package com.nikhil.sentinelx.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface BankTxnDao {

    // Newest first; id breaks ties so two same-day rows keep statement order.
    @Query("SELECT * FROM bank_txns ORDER BY txnDate DESC, id DESC")
    fun getAllTxns(): Flow<List<BankTxnEntity>>

    @Query("SELECT * FROM bank_txns")
    fun getAllTxnsSync(): List<BankTxnEntity>

    @Query("DELETE FROM bank_txns")
    fun deleteAllSync()

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTxn(txn: BankTxnEntity): Long

    /**
     * One statement lands as one batch. REPLACE + the `(book, fingerprint)`
     * unique index is the dedup: a re-imported overlapping statement rewrites
     * the same rows instead of doubling them.
     */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTxns(txns: List<BankTxnEntity>)

    @Update
    suspend fun updateTxn(txn: BankTxnEntity)

    @Delete
    suspend fun deleteTxn(txn: BankTxnEntity)

    @Query("DELETE FROM bank_txns WHERE book = :book COLLATE NOCASE")
    suspend fun deleteBook(book: String)

    @Query("DELETE FROM bank_txns WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<Long>)

    // 🪄 THE RESTORE ENGINE: syncs records during backup restore.
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun importTxnsSync(txns: List<BankTxnEntity>)
}
