package com.nikhil.sentinelx.util

import android.content.Context
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import net.zetetic.database.sqlcipher.SQLiteDatabase
import java.io.File
import java.security.SecureRandom

/** Whether the vault on disk actually ended up encrypted. */
enum class VaultEncryptionState { UNKNOWN, ENCRYPTED, PLAINTEXT_FALLBACK }

/**
 * 🔐 At-rest encryption for sentinel_vault.db.
 *
 * WHY THIS EXISTS
 * SentinelX is offline-only, which means the file on this device is the *entire*
 * vault — there is no server copy to fall back on and nothing else protecting it.
 * Until now that file was plaintext SQLite: passwords, card CVVs, ID numbers and
 * ledger rows were all readable by anyone with root, a recovery image, or an
 * unlocked bootloader. SQLCipher closes that.
 *
 * KEY HANDLING
 * A 32-byte random passphrase is generated once, rendered as hex, sealed with the
 * Android Keystore (hardware-backed where available) and parked in SharedPreferences.
 * The raw passphrase never touches disk unsealed. It cannot be extracted from the
 * Keystore, so the vault is bound to this device+install — exactly like the
 * Hardware Seal backup. Cross-device moves go through a Migration Seal, as before.
 *
 * SQLCipher is a local C library. It opens no sockets and requires no network.
 */
object VaultCrypto {

    private const val PREFS = "sentinel_seal_prefs"
    private const val PREF_KEY = "vault_passphrase_v1"
    private const val TAG = "SENTINEL_CRYPTO"

    /** Every plaintext SQLite file starts with this. An encrypted one never does. */
    private val SQLITE_MAGIC = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)

    @Volatile
    private var cachedPassphrase: String? = null

    @Volatile
    private var libraryLoaded = false

    /**
     * Observable outcome of the encryption migration.
     *
     * The migration now runs lazily on the first database open (a background
     * thread), so nothing on the main thread can synchronously ask "did it work?".
     * The UI observes this instead and warns if it lands on PLAINTEXT_FALLBACK.
     */
    private val _encryptionState = MutableStateFlow(VaultEncryptionState.UNKNOWN)
    val encryptionState: StateFlow<VaultEncryptionState> = _encryptionState.asStateFlow()

    /**
     * Loads libsqlcipher.so. MUST run before anything opens an encrypted database
     * — including Room's SupportOpenHelperFactory on a fresh install, where there
     * is no plaintext vault to migrate and this would otherwise never be called.
     */
    fun ensureLibrary() {
        if (!libraryLoaded) {
            synchronized(this) {
                if (!libraryLoaded) {
                    System.loadLibrary("sqlcipher")
                    libraryLoaded = true
                }
            }
        }
    }

    /**
     * Returns the vault passphrase as a hex string, creating and sealing it on first run.
     *
     * The hex STRING (not the underlying bytes) is the passphrase everywhere — Room's
     * open helper and the ATTACH below must agree on the representation, or SQLCipher
     * derives two different keys and the database appears corrupt.
     */
    fun getOrCreatePassphrase(context: Context): String {
        cachedPassphrase?.let { return it }

        synchronized(this) {
            cachedPassphrase?.let { return it }

            val prefs = context.applicationContext
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE)

            val sealed = prefs.getString(PREF_KEY, null)
            val passphrase = if (sealed != null) {
                SentinelSecurity.decrypt(sealed)
            } else {
                val raw = ByteArray(32).also { SecureRandom().nextBytes(it) }
                val hex = raw.joinToString("") { "%02x".format(it) }
                raw.fill(0)
                prefs.edit().putString(PREF_KEY, SentinelSecurity.encrypt(hex)).commit()
                hex
            }

            cachedPassphrase = passphrase
            return passphrase
        }
    }

    /**
     * SQLCipher clears the passphrase array once the database is open, so every
     * open helper needs its own copy.
     */
    fun passphraseBytes(context: Context): ByteArray =
        getOrCreatePassphrase(context).toByteArray(Charsets.UTF_8)

    /**
     * True only when a vault file exists AND is still readable plaintext — i.e. the
     * encryption migration ran and failed, leaving the user unprotected while
     * believing otherwise.
     *
     * Deliberately phrased as "is it plaintext" rather than "is it encrypted".
     * Room creates the database lazily on first query, so on a fresh install the
     * file does not exist yet; asking "is it encrypted" would answer false and fire
     * a false alarm at every first launch.
     */
    fun isVaultPlaintext(context: Context, dbName: String = "sentinel_vault.db"): Boolean {
        val dbFile = context.getDatabasePath(dbName)
        return dbFile.exists() && isPlaintext(dbFile)
    }

    /** Escapes a value for embedding in a single-quoted SQL string literal. */
    private fun sqlQuote(value: String) = value.replace("'", "''")

    private fun isPlaintext(dbFile: File): Boolean {
        if (!dbFile.exists() || dbFile.length() < SQLITE_MAGIC.size) return false
        return dbFile.inputStream().use { stream ->
            val header = ByteArray(SQLITE_MAGIC.size)
            stream.read(header) == SQLITE_MAGIC.size && header.contentEquals(SQLITE_MAGIC)
        }
    }

    /**
     * One-time in-place upgrade of a pre-existing plaintext vault.
     *
     * Deliberately conservative: the encrypted copy is built alongside the original,
     * verified to actually open under the key, and only then swapped in. If anything
     * throws, the original plaintext database is left untouched and the app carries
     * on with it rather than starting the user with an empty vault.
     *
     * Must complete before Room opens the database, so it runs synchronously.
     */
    // This function speaks SQLCipher, not stock SQLite: ATTACH ... KEY and
    // sqlcipher_export() do not exist in the dialect the IDE validates against, so
    // its SQL inspections report false positives here. The build is the authority.
    @Suppress("SqlNoDataSourceInspection", "SqlDialectInspection", "SqlResolve")
    fun migratePlaintextIfNeeded(context: Context, dbName: String) {
        val dbFile = context.getDatabasePath(dbName)
        if (!isPlaintext(dbFile)) {
            // Either already encrypted, or a fresh install where SQLCipher will
            // create it encrypted from the start. Either way we are protected.
            _encryptionState.value = VaultEncryptionState.ENCRYPTED
            return
        }

        ensureLibrary()
        Log.i(TAG, "Plaintext vault detected — encrypting in place.")

        val passphrase = getOrCreatePassphrase(context)
        val tempFile = File(dbFile.parentFile, "$dbName.migrating")
        if (tempFile.exists()) tempFile.delete()

        try {
            // Opening with an empty key reads the plaintext database as-is;
            // sqlcipher_export() then streams it into the attached encrypted one.
            val plain = SQLiteDatabase.openDatabase(
                dbFile.absolutePath, "", null, SQLiteDatabase.OPEN_READWRITE, null
            )
            try {
                // The KEY clause is a SQLCipher extension to SQLite's ATTACH grammar.
                //
                // It is built by concatenation rather than written as one literal for
                // two reasons. Substantively: SQLCipher's own migration guidance
                // interpolates the key, and binding it as a "?" parameter is not a
                // documented guarantee — if the binding were ignored the ATTACH would
                // fail, the migration would abort, and the vault would quietly stay
                // plaintext. Incidentally: it also stops the IDE trying to parse this
                // as stock SQLite, where KEY is not a keyword ("semicolon expected").
                //
                // Both values are app-controlled — an internal file path and a
                // self-generated 64-char hex string — and single quotes are doubled
                // anyway, which is the correct SQL string escape.
                val attachSql = StringBuilder()
                    .append("ATTACH DATABASE '").append(sqlQuote(tempFile.absolutePath))
                    .append("' AS encrypted ")
                    .append("KEY '").append(sqlQuote(passphrase)).append("'")
                    .toString()

                plain.execSQL(attachSql)
                plain.execSQL("SELECT sqlcipher_export('encrypted')")
                // user_version carries Room's schema version — without copying it
                // across, Room would treat the encrypted file as a brand new
                // database, skip every migration, and then fail its schema
                // validation against the v6 entities.
                plain.execSQL("PRAGMA encrypted.user_version = ${plain.version}")
                plain.execSQL("DETACH DATABASE encrypted")
            } finally {
                plain.close()
            }

            // Verify the encrypted copy genuinely opens under the key before
            // destroying the only good copy of the user's data.
            val verify = SQLiteDatabase.openDatabase(
                tempFile.absolutePath, passphrase, null, SQLiteDatabase.OPEN_READONLY, null
            )
            try {
                verify.rawQuery("SELECT count(*) FROM sqlite_master", null).use { c -> c.moveToFirst() }
            } finally {
                verify.close()
            }

            // Swap. Journal/WAL siblings belong to the old file and must not survive.
            listOf("$dbName-journal", "$dbName-wal", "$dbName-shm").forEach {
                File(dbFile.parentFile, it).delete()
            }
            if (!dbFile.delete()) throw IllegalStateException("Could not remove plaintext vault")
            if (!tempFile.renameTo(dbFile)) throw IllegalStateException("Could not install encrypted vault")

            _encryptionState.value = VaultEncryptionState.ENCRYPTED
            Log.i(TAG, "Vault encrypted successfully.")
        } catch (e: Exception) {
            Log.e(TAG, "Encryption migration failed — leaving plaintext vault intact.", e)
            tempFile.delete()
            _encryptionState.value = VaultEncryptionState.PLAINTEXT_FALLBACK
        }
    }
}
