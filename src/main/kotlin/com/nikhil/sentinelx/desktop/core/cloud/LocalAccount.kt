package com.nikhil.sentinelx.desktop.core.cloud

import com.google.gson.Gson
import java.io.File

/**
 * Which account this computer's copy belongs to — `account.json` beside the vault.
 *
 * Plain text on purpose: it is read before anything can be decrypted, to unlock. It holds
 * nothing the server doesn't already hold publicly-enough: the Argon2 salt and the vault key
 * wrapped by the password-derived key (useless without the password). The session token is
 * NOT here — it lives in the encrypted `cloud_account` sidecar.
 */
data class LocalAccount(
    val server: String,
    val username: String,
    val isAdmin: Boolean,
    val kdfSalt: String,
    val wrappedVK: String,
) {
    companion object {
        private val gson = Gson()
        fun file(dir: File) = File(dir, "account.json")
        fun read(dir: File): LocalAccount? =
            runCatching { gson.fromJson(file(dir).readText(), LocalAccount::class.java) }.getOrNull()
                ?.takeIf { it.username.isNotBlank() && it.wrappedVK.isNotBlank() }

        fun write(dir: File, account: LocalAccount) {
            dir.mkdirs()
            val tmp = File(dir, "account.json.tmp")
            tmp.writeText(gson.toJson(account))
            if (!tmp.renameTo(file(dir))) { tmp.copyTo(file(dir), overwrite = true); tmp.delete() }
        }
    }
}
