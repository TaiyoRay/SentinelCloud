package com.nikhil.sentinelx.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface BillDao {

    // Due-date descending; unpaid ordering is a UI concern, not a query one.
    @Query("SELECT * FROM bills ORDER BY dueDate DESC, id DESC")
    fun getAllBills(): Flow<List<BillEntity>>

    @Query("SELECT * FROM bills")
    fun getAllBillsSync(): List<BillEntity>

    @Query("DELETE FROM bills")
    fun deleteAllSync()

    /** Sentinel Cloud's sync writer: removes the rows it is about to rewrite or drop. */
    @Query("DELETE FROM bills WHERE id IN (:ids)")
    fun deleteByIdsSync(ids: List<Long>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertBill(bill: BillEntity): Long

    @Update
    suspend fun updateBill(bill: BillEntity)

    @Delete
    suspend fun deleteBill(bill: BillEntity)

    // 🪄 THE RESTORE ENGINE: syncs records during backup restore.
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun importBillsSync(bills: List<BillEntity>)
}
