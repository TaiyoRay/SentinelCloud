package com.nikhil.sentinelx.data

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Dao
interface AccountDao {
    @Query("SELECT * FROM accounts ORDER BY timestamp DESC")
    fun getAllAccounts(): Flow<List<AccountEntity>>

    // 🪄 ADD THIS: Synchronous version for Export
    @Query("SELECT * FROM accounts")
    fun getAllAccountsSync(): List<AccountEntity>

    @Query("DELETE FROM accounts")
    fun deleteAllSync()

    /** Sentinel Cloud's sync writer: removes the rows it is about to rewrite or drop. */
    @Query("DELETE FROM accounts WHERE id IN (:ids)")
    fun deleteByIdsSync(ids: List<Long>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAccount(account: AccountEntity): Long

    // 🪄 ADD THIS: Synchronous version for ID mapping during Restore
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertAccountSync(account: AccountEntity): Long

    /** Sentinel Cloud's sync writer: accounts with their ids already decided. */
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun importAccountsSync(accounts: List<AccountEntity>)

    @Update
    suspend fun updateAccount(account: AccountEntity)

    @Delete
    suspend fun deleteAccount(account: AccountEntity)
}