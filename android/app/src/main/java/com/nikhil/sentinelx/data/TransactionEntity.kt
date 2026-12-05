package com.nikhil.sentinelx.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "ledger",
    indices = [
        Index(
            value = ["accountId", "title", "amount", "timestamp"],
            unique = true
        )
    ]
)
data class TransactionEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val accountId: Long,
    val title: String,
    val amount: Double,
    val isIncoming: Boolean,
    val category: String = "MISC",
    val timestamp: Long = System.currentTimeMillis(),
    val isSettled: Boolean = false,
    // 🪄 UPDATED: Now supports multiple internal filenames separated by commas
    // Example: "bill_1.webp,bill_2.webp"
    val billImageUris: String? = null,
    /**
     * Sentinel Cloud sync id: random, the same on every device (the local [id] is not).
     * Null until the first sync gives it one. Never part of a merge identity.
     */
    val uid: String? = null
)