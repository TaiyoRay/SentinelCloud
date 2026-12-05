package com.nikhil.sentinelx.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "chronicles",
    indices = [Index(value = ["title"], unique = true)] // 🛡️ Prevents duplicate Chronicle titles
)
data class ChronicleEntity(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val title: String,
    val year: String,
    val authority: String,
    val pages: String,
    val frontImageUri: String?,
    val timestamp: Long = System.currentTimeMillis(),
    /**
     * Sentinel Cloud sync id: random, the same on every device (the local [id] is not).
     * Null until the first sync gives it one. Never part of a merge identity.
     */
    val uid: String? = null
)