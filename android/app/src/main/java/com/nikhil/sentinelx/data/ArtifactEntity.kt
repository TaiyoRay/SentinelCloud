package com.nikhil.sentinelx.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "artifacts",
    // 🪄 Duplicate protection: Usually Name (label1) + ID Number (label2)
    indices = [Index(value = ["label1", "label2"], unique = true)]
)
data class ArtifactEntity(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val type: String, // e.g., "AADHAR", "PASSPORT", "CUSTOM"

    // 🪄 Six flexible slots for Smart Forms
    val label1: String, // Usually Name
    val label2: String, // Usually ID Number
    val label3: String, // Varies
    val label4: String? = null, // Varies
    val label5: String? = null, // Varies
    val label6: String? = null, // Varies

    val secret: String, // For CVV, PIN, or sensitive notes
    val frontImageUri: String?, // 🛡️ Untouched (Physical Evidence)
    val backImageUri: String?,  // 🛡️ Untouched (Physical Evidence)
    val timestamp: Long = System.currentTimeMillis(),
    /**
     * Sentinel Cloud sync id: random, the same on every device (the local [id] is not).
     * Null until the first sync gives it one. Never part of a merge identity.
     */
    val uid: String? = null
)