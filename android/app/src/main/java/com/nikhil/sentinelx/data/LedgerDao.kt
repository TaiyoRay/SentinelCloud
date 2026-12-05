package com.nikhil.sentinelx.data

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Dao
interface LedgerDao {
    @Query("SELECT * FROM ledger WHERE accountId = :accountId ORDER BY timestamp DESC")
    fun getTransactionsForAccount(accountId: Long): Flow<List<TransactionEntity>>

    @Query("SELECT SUM(CASE WHEN isIncoming = 1 THEN amount ELSE -amount END) FROM ledger WHERE accountId = :accountId")
    fun getNetBalanceForAccount(accountId: Long): Flow<Double?>

    @Query("DELETE FROM ledger")
    fun deleteAllSync()

    /** Sentinel Cloud's sync writer: removes the rows it is about to rewrite or drop. */
    @Query("DELETE FROM ledger WHERE id IN (:ids)")
    fun deleteByIdsSync(ids: List<Long>)

    @Query("SELECT * FROM ledger")
    fun getTransactionsForAllAccounts(): Flow<List<TransactionEntity>>

    @Query("SELECT * FROM ledger")
    fun getAllTransactionsSync(): List<TransactionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTransaction(transaction: TransactionEntity)

    @Delete
    suspend fun deleteTransaction(transaction: TransactionEntity)

    @Update
    suspend fun updateTransaction(transaction: TransactionEntity)

    // 🪄 THE RESTORE ENGINE: Syncs records perfectly during backup restore
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun importTransactionsSync(transactions: List<TransactionEntity>)
}