package com.nikhil.sentinelx.cloud

import android.content.Context
import com.nikhil.sentinelx.data.MasterBackup
import com.nikhil.sentinelx.data.SentinelDatabase
import com.nikhil.sentinelx.util.BackupManager
import java.io.File

/**
 * The phone's vault as the sync engine sees it: Room in, Room out.
 *
 * Writes are diffs: only rows that actually differ are touched, so a sync that changed
 * nothing doesn't wake every screen's Flow (or the change observer, which would start
 * another round). Call [read] and [write] inside one `runInTransaction` so a save the
 * user makes mid-round can never be overwritten by a stale snapshot.
 */
object RoomVault {

    /** The synced tables, by their Room names — what the change observer watches. */
    val SYNCED_TABLES = arrayOf("logins", "artifacts", "chronicles", "prophecies",
        "note_folders", "accounts", "ledger", "bills")

    fun read(db: SentinelDatabase) = MasterBackup(
        logins = db.loginDao().getAllLoginsSync(),
        artifacts = db.artifactDao().getAllArtifactsSync(),
        chronicles = db.chronicleDao().getAllChroniclesSync(),
        prophecies = db.prophecyDao().getAllPropheciesSync(),
        ledger = db.ledgerDao().getAllTransactionsSync(),
        accounts = db.accountDao().getAllAccountsSync(),
        bills = db.billDao().getAllBillsSync(),
        noteFolders = db.folderDao().getAllFoldersSync(),
        // The cash and bank books are not synced; the engine carries them through untouched.
        cashBook = db.cashBookDao().getAllEntriesSync(),
        bankTxns = db.bankTxnDao().getAllTxnsSync(),
    )

    /** Turns [old] (what [read] returned) into [new]. True if anything was written. */
    fun write(db: SentinelDatabase, old: MasterBackup, new: MasterBackup): Boolean {
        var wrote = false
        fun <T, K> apply(o: List<T>, n: List<T>, id: (T) -> K, delete: (List<K>) -> Unit, insert: (List<T>) -> Unit) {
            val d = PhoneVault.diff(o, n, id)
            if (d.isEmpty) return
            d.delete.chunked(500).forEach(delete)
            if (d.write.isNotEmpty()) insert(d.write)
            wrote = true
        }
        // Transactions point at accounts by local id; both are already consistent in [new].
        apply(old.accounts, new.accounts, { it.id }, db.accountDao()::deleteByIdsSync, db.accountDao()::importAccountsSync)
        apply(old.ledger, new.ledger, { it.id }, db.ledgerDao()::deleteByIdsSync, db.ledgerDao()::importTransactionsSync)
        apply(old.logins, new.logins, { it.id }, db.loginDao()::deleteByIdsSync, db.loginDao()::importLoginsSync)
        apply(old.artifacts, new.artifacts, { it.id }, db.artifactDao()::deleteByIdsSync, db.artifactDao()::importArtifactsSync)
        apply(old.chronicles, new.chronicles, { it.id }, db.chronicleDao()::deleteByIdsSync, db.chronicleDao()::importChroniclesSync)
        apply(old.prophecies, new.prophecies, { it.id }, db.prophecyDao()::deleteByIdsSync, db.prophecyDao()::importPropheciesSync)
        apply(old.noteFolders, new.noteFolders, { it.id }, db.folderDao()::deleteByIdsSync, db.folderDao()::importFoldersSync)
        apply(old.bills, new.bills, { it.id }, db.billDao()::deleteByIdsSync, db.billDao()::importBillsSync)
        return wrote
    }

    /** Empties every table, the unsynced books included: this phone's copy is going away. */
    fun wipe(db: SentinelDatabase) = db.runInTransaction {
        db.ledgerDao().deleteAllSync()
        db.accountDao().deleteAllSync()
        db.loginDao().deleteAllSync()
        db.artifactDao().deleteAllSync()
        db.chronicleDao().deleteAllSync()
        db.prophecyDao().deleteAllSync()
        db.folderDao().deleteAllSync()
        db.billDao().deleteAllSync()
        db.cashBookDao().deleteAllSync()
        db.bankTxnDao().deleteAllSync()
    }

    // ── pictures ──────────────────────────────────────────────────────────────

    private fun imageDir(context: Context) = File(context.filesDir, "sentinel_vault").apply { mkdirs() }

    /** Null for a name that would escape the image folder — names arrive from other devices. */
    fun imageFile(context: Context, name: String): File? = BackupManager.safeVaultFile(imageDir(context), name)

    fun hasImage(context: Context, name: String) = imageFile(context, name)?.exists() == true

    fun readImage(context: Context, name: String): ByteArray? = imageFile(context, name)?.takeIf { it.exists() }?.readBytes()

    fun putImage(context: Context, name: String, bytes: ByteArray) {
        val target = imageFile(context, name) ?: return
        val tmp = File(target.parentFile, ".$name.part")
        tmp.writeBytes(bytes)
        if (!tmp.renameTo(target)) { tmp.delete(); throw java.io.IOException("Couldn't save picture $name") }
    }

    fun wipeImages(context: Context) {
        imageDir(context).listFiles()?.forEach { it.delete() }
    }
}
