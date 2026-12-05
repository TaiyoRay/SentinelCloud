package com.nikhil.sentinelx.data

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Dao
interface LoginDao {
    @Query("SELECT * FROM logins ORDER BY siteName ASC")
    fun getAllLogins(): Flow<List<LoginEntity>>

    @Query("SELECT * FROM logins")
    fun getAllLoginsSync(): List<LoginEntity>

    @Query("DELETE FROM logins")
    fun deleteAllSync()

    /** Sentinel Cloud's sync writer: removes the rows it is about to rewrite or drop. */
    @Query("DELETE FROM logins WHERE id IN (:ids)")
    fun deleteByIdsSync(ids: List<Int>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertLogin(login: LoginEntity)

    @Update
    suspend fun updateLogin(login: LoginEntity)

    @Delete
    suspend fun deleteLogin(login: LoginEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun importLoginsSync(logins: List<LoginEntity>) // 🪄 Note: No 'suspend' here
}