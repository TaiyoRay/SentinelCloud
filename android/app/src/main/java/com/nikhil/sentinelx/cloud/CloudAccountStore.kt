package com.nikhil.sentinelx.cloud

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import com.google.gson.Gson
import com.nikhil.sentinelx.util.SentinelSecurity
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

/**
 * What this phone remembers about its Sentinel Cloud account, sealed with the same
 * Android Keystore key as the vault's backups (`SentinelSecurity`). Two files in
 * `filesDir/cloud/`: the account (server, session token, the account's vault key, and
 * the salt + wrapped key that let the account password be checked offline) and the
 * sync position.
 *
 * Neither file is bound to biometrics, for the reason the database key is not (see
 * CLAUDE.md §5): binding would make the phone's copy unopenable whenever enrolment
 * changes. The fingerprint promise is kept by [FingerprintCanary] instead.
 */
class CloudAccountStore(context: Context) {

    class Account(
        val server: String,
        val username: String,
        val isAdmin: Boolean,
        val token: String,
        /** The account's vault key, base64. */
        val vaultKey: String,
        /** Argon2 salt + the vault key wrapped by the password: the offline password check. */
        val kdfSalt: String,
        val wrappedVK: String,
    )

    class StoredSync(val cursor: Long, val linked: Boolean, val known: Map<String, List<Any?>>)

    private val dir = File(context.filesDir, "cloud").apply { mkdirs() }
    private val accountFile = AtomicFile(File(dir, "account.bin"))
    private val syncFile = AtomicFile(File(dir, "sync.bin"))
    private val gson = Gson()

    val hasAccount: Boolean get() = accountFile.baseFile.exists()

    fun readAccount(): Account? = read(accountFile)?.let { runCatching { gson.fromJson(it, Account::class.java) }.getOrNull() }

    fun writeAccount(a: Account) = write(accountFile, gson.toJson(a))

    fun readSync(): SyncState? = read(syncFile)?.let { json ->
        runCatching {
            val s = gson.fromJson(json, StoredSync::class.java)
            SyncState(s.cursor, s.linked, s.known.mapValues { (_, v) -> Known((v[0] as Number).toLong(), v.getOrNull(1) as String?) })
        }.getOrNull()
    }

    fun writeSync(state: SyncState) = write(syncFile,
        gson.toJson(StoredSync(state.cursor, state.linked, state.known.mapValues { listOf(it.value.seq, it.value.hash) })))

    fun clear() {
        accountFile.delete()
        syncFile.delete()
    }

    private fun read(f: AtomicFile): String? =
        if (!f.baseFile.exists()) null
        else runCatching { SentinelSecurity.decrypt(String(f.readFully(), Charsets.UTF_8)) }.getOrNull()

    private fun write(f: AtomicFile, plain: String) {
        val out = f.startWrite()
        try {
            out.write(SentinelSecurity.encrypt(plain).toByteArray(Charsets.UTF_8))
            f.finishWrite(out)
        } catch (e: Exception) {
            f.failWrite(out)
            throw e
        }
    }
}

/**
 * Keeps the promise "the password is needed again if the phone's fingerprints change".
 *
 * A throwaway Keystore key that requires biometric authentication and is invalidated by
 * the OS the moment a fingerprint is added or removed. It never encrypts anything; the
 * only question ever asked of it is whether it still opens a cipher. A phone with no
 * fingerprints has no canary, and enrolling the first one counts as a change.
 */
class FingerprintCanary(private val context: Context) {

    private val prefs = context.getSharedPreferences("sentinel_cloud", Context.MODE_PRIVATE)

    private fun enrolled(): Boolean =
        BiometricManager.from(context).canAuthenticate(BIOMETRIC_STRONG) == BiometricManager.BIOMETRIC_SUCCESS

    private fun keyStore() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    /** True when the fingerprints differ from when the account password was last entered. */
    fun changed(): Boolean {
        val status = BiometricManager.from(context).canAuthenticate(BIOMETRIC_STRONG)
        // A busy or locked-out sensor is not "no fingerprints" — only these two are.
        val noneEnrolled = status == BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED ||
            status == BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE
        val expected = prefs.getBoolean(KEY_EXPECTED, false)
        val key = runCatching { keyStore().getKey(ALIAS, null) as SecretKey? }.getOrNull()
            ?: return expected || status == BiometricManager.BIOMETRIC_SUCCESS
        if (noneEnrolled) return true
        return try {
            Cipher.getInstance("AES/GCM/NoPadding").init(Cipher.ENCRYPT_MODE, key)
            false
        } catch (e: KeyPermanentlyInvalidatedException) {
            true
        } catch (e: Exception) {
            // Anything else the Keystore throws is treated as a change: the cost is one
            // password entry, the alternative is a fail-open.
            true
        }
    }

    /** The account password was just proven: remember today's fingerprints. */
    fun reset() {
        runCatching { keyStore().deleteEntry(ALIAS) }
        val made = enrolled() && runCatching {
            val spec = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setUserAuthenticationRequired(true)
                .setInvalidatedByBiometricEnrollment(true)
                .apply {
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R)
                        setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
                    else @Suppress("DEPRECATION") setUserAuthenticationValidityDurationSeconds(-1)
                }
                .build()
            KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run { init(spec); generateKey() }
        }.isSuccess
        prefs.edit().putBoolean(KEY_EXPECTED, made).apply()
    }

    fun clear() {
        runCatching { keyStore().deleteEntry(ALIAS) }
        prefs.edit().remove(KEY_EXPECTED).apply()
    }

    private companion object {
        const val ALIAS = "sentinel_cloud_fingerprint_canary"
        const val KEY_EXPECTED = "canary_expected"
    }
}
