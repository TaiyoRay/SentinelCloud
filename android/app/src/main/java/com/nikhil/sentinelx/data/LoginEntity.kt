package com.nikhil.sentinelx.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "logins",
    indices = [Index(value = ["siteName", "username"], unique = true)]
)
data class LoginEntity(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    val siteName: String,
    val username: String,
    val password: String,
    /**
     * True for accounts that sign in with a one-time code instead of a password
     * (many Indian services are OTP-only). The password stays empty; strength
     * meters and the autofill password value skip the record. Additive column
     * (v11) and additive wire field — old archives default it false, mirrored
     * in the desktop's `LoginEntity`.
     */
    @ColumnInfo(defaultValue = "0") val isOtpOnly: Boolean = false,
    /**
     * Sentinel Cloud sync id: random, the same on every device (the local [id] is not).
     * Null until the first sync gives it one. Never part of a merge identity.
     */
    val uid: String? = null
)