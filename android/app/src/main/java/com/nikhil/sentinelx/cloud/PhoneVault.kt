package com.nikhil.sentinelx.cloud

import com.nikhil.sentinelx.data.*

/**
 * The phone-only half of sync: what the desktop never needed because it keeps the vault
 * as one JSON document, while the phone keeps it in Room.
 *
 * Pure functions, unit-tested in `PhoneVaultTest`.
 */
object PhoneVault {

    /**
     * Makes a vault safe to write into Room.
     *
     * Every table but `bills` has a unique index, and every insert in this app is
     * REPLACE — so two records sharing one (two computers each saved "Gmail / me"
     * between syncs; the desktop is happy to hold both) would not fail to insert: SQLite
     * would delete one of them, and the next sync would push that loss to every device.
     *
     * Instead the later record (by uid, so every phone picks the same one) is renamed
     * `… (2)`, and the rename syncs back out like any edit. Folders are the exception:
     * notes join a folder by name, so two folder records with one name are one folder —
     * the duplicate is dropped (a locked one is preferred, so no folder loses its seal)
     * and its notes stay exactly where they were. Notes are not here at all: their table
     * has no unique index, so two of one title are simply two notes.
     */
    fun resolveClashes(b: MasterBackup): MasterBackup {
        val logins = rename(b.logins, { "${it.siteName}\u0000${it.username}" }, { it.uid }) { r, n -> r.copy(siteName = mark(r.siteName, n)) }
        val artifacts = rename(b.artifacts, { "${it.label1}\u0000${it.label2}" }, { it.uid }) { r, n -> r.copy(label1 = mark(r.label1, n)) }
        val chronicles = rename(b.chronicles, { it.title }, { it.uid }) { r, n -> r.copy(title = mark(r.title, n)) }
        val accounts = rename(b.accounts, { it.name }, { it.uid }) { r, n -> r.copy(name = mark(r.name, n)) }
        val ledger = rename(b.ledger, { "${it.accountId}\u0000${it.title}\u0000${it.amount}\u0000${it.timestamp}" }, { it.uid }) { r, n -> r.copy(title = mark(r.title, n)) }
        val folders = b.noteFolders
            .groupBy { it.name }
            .values
            .map { group -> group.minWith(compareBy<FolderEntity>({ !it.isLocked }, { it.passcodeHash == null }, { it.uid ?: "" }, { it.id })) }
            .toSet()
        val keptFolders = if (folders.size == b.noteFolders.size) b.noteFolders else b.noteFolders.filter { it in folders }
        if (logins === b.logins && artifacts === b.artifacts && chronicles === b.chronicles &&
            accounts === b.accounts && ledger === b.ledger && keptFolders === b.noteFolders) return b
        return b.copy(logins = logins, artifacts = artifacts, chronicles = chronicles,
            accounts = accounts, ledger = ledger, noteFolders = keptFolders)
    }

    /**
     * One round's vault step on the phone: the engine's reconcile, then [resolveClashes].
     * When something had to be renamed the plan is recomputed, so the renames go out in
     * this round's push rather than the next.
     */
    fun reconcileForRoom(engine: CloudSync, local: MasterBackup, state: SyncState, pulled: CloudSync.Pulled): CloudSync.Plan {
        val p = engine.reconcile(local, state, pulled)
        val fixed = resolveClashes(p.backup)
        if (fixed === p.backup) return p
        val q = engine.reconcile(fixed, p.state, CloudSync.Pulled(emptyList(), p.state.cursor))
        return CloudSync.Plan(q.backup, q.state, q.pending, p.pulled, p.overwritten, p.firstJoin)
    }

    /**
     * Once, on the first start after an old version. 1.0.0 dropped the `details` of every
     * bill it downloaded and counted the bill as up to date, so they would never arrive.
     * Winds the position back so that the next pull offers the bills without details again.
     * Everything else in that pull is already known at its seq and is skipped, and a bill
     * edited here since the last sync is left out: that edit still has to go up.
     */
    fun recheckBills(state: SyncState, vault: MasterBackup): SyncState {
        val bare = vault.bills.filter { it.details == null }.mapNotNull { it.uid }.toSet()
        if (bare.isEmpty()) return state
        val mine = CloudItems.of(CloudItems.withUids(vault))
        val again = state.known.filter { (uid, k) -> uid in bare && k.hash != null && k.hash == mine[uid]?.hash }
        if (again.isEmpty()) return state
        return state.copy(cursor = 0, known = state.known + again.mapValues { Known(0, it.value.hash) })
    }

    private fun mark(value: String, n: Int) = "${value.trim()} ($n)"

    /** Same list back (identity) when nothing clashes. */
    private fun <T> rename(list: List<T>, key: (T) -> String, uid: (T) -> String?, set: (T, Int) -> T): List<T> {
        val groups = list.groupBy(key)
        if (groups.size == list.size) return list
        val used = HashSet(groups.keys)
        val renamed = HashMap<T, T>()
        for ((_, group) in groups) {
            if (group.size < 2) continue
            group.sortedBy { uid(it) ?: "￿" }.drop(1).forEach { r ->
                var n = 2
                var c = set(r, n)
                while (key(c) in used && n < 10_000) c = set(r, ++n)
                used += key(c)
                renamed[r] = c
            }
        }
        return list.map { renamed[it] ?: it }
    }

    /** What has to happen to one table to turn [old] into [new]. */
    class Diff<T, K>(val delete: List<K>, val write: List<T>) {
        val isEmpty get() = delete.isEmpty() && write.isEmpty()
    }

    /**
     * Rows to delete (gone, or changed — a changed row is deleted and re-inserted so that
     * an in-between state can never trip a unique index) and rows to insert.
     */
    fun <T, K> diff(old: List<T>, new: List<T>, id: (T) -> K): Diff<T, K> {
        val before = old.associateBy(id)
        val after = new.associateBy(id)
        val write = new.filter { before[id(it)] != it }
        val delete = before.keys.filter { it !in after } + write.mapNotNull { r -> id(r).takeIf { it in before } }
        return Diff(delete, write)
    }
}
