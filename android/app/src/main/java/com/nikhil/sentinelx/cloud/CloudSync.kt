package com.nikhil.sentinelx.cloud

// Ported from the desktop app (src/main/kotlin/.../core/cloud). Keep the crypto and the
// sync rules identical on both, or the two apps stop understanding each other.

import com.nikhil.sentinelx.data.MasterBackup
import com.nikhil.sentinelx.data.VaultMerge
import com.nikhil.sentinelx.data.withUniqueIds

/** What the server returns for one pull page, and what a push answers per item. */
class RemoteRow(val uid: String, val seq: Long, val deleted: Boolean, val blob: String?)
class PullPage(val items: List<RemoteRow>, val cursor: Long, val more: Boolean)
class PushItem(val uid: String, val baseSeq: Long, val deleted: Boolean = false, val blob: String? = null)
class PushResult(val uid: String, val ok: Boolean, val seq: Long = 0, val conflict: Boolean = false)

/** The record half of the server API — a seam so the engine is testable without a network. */
interface CloudTransport {
    fun pull(since: Long): PullPage
    fun push(items: List<PushItem>): List<PushResult>
}

/** The last state this device agreed with the server on, per record. `hash == null` = deleted. */
data class Known(val seq: Long, val hash: String?)

data class SyncState(
    val cursor: Long = 0,
    /** False until this device's first sync, which merges its vault into the account's. */
    val linked: Boolean = false,
    val known: Map<String, Known> = emptyMap(),
)

/**
 * Two-way sync between one device's vault and its SentinelX Cloud account.
 *
 * A round has four steps so the network never runs on the UI thread and the vault is
 * only touched on it: [pull] (network) → [reconcile] (vault) → [push] (network) →
 * [settle] (bookkeeping). [run] chains them for tests.
 *
 * Rules, chosen so nothing is lost silently:
 * - **First sync of a device** (`linked == false`): its vault is merged into the
 *   account's with the archive merge engine (Merge, keep both). Identical records link
 *   up; a record that differs is kept as a second, marked copy — never overwritten.
 * - **Edited on both sides:** the server's version wins here; this device's version
 *   stays in Version History (every save is snapshotted).
 * - **Edited on one side, deleted on the other:** the edit wins.
 * - Pushes carry the seq they are based on. If another device got there first the
 *   server refuses the item, and the next round pulls it before pushing again.
 */
class CloudSync(private val cipher: VaultCipher) {

    class Pulled(val changes: List<Pair<RemoteRow, CloudItem?>>, val cursor: Long)

    class Pending(val push: PushItem, val hash: String?)

    class Plan(
        val backup: MasterBackup,
        val state: SyncState,
        val pending: List<Pending>,
        val pulled: Int,
        /** Records edited on both sides, where the server's version won. */
        val overwritten: Int,
        val firstJoin: Boolean,
    )

    class Settled(val state: SyncState, val pushed: Int, val conflicts: Int)

    class Outcome(val backup: MasterBackup, val state: SyncState, val pulled: Int, val pushed: Int,
                  val overwritten: Int, val conflicts: Int, val firstJoin: Boolean)

    /** Everything after [since], decrypted. Last write per record wins. */
    fun pull(transport: CloudTransport, since: Long): Pulled {
        val latest = LinkedHashMap<String, RemoteRow>()
        var cursor = since
        do {
            val page = transport.pull(cursor)
            page.items.forEach { latest.remove(it.uid); latest[it.uid] = it }
            cursor = page.cursor
        } while (page.more)
        val changes = latest.values.map { r ->
            r to if (r.deleted || r.blob == null) null else CloudItems.parse(r.uid, cipher.openItem(r.uid, r.blob))
        }
        return Pulled(changes, cursor)
    }

    /** Folds [pulled] into [local] and works out what to send. Pure. */
    fun reconcile(local: MasterBackup, state: SyncState, pulled: Pulled): Plan {
        var b = CloudItems.withUids(local)
        val known = state.known.toMutableMap()
        var overwritten = 0
        var applied = 0
        val firstJoin = !state.linked

        if (firstJoin) {
            val remoteLive = pulled.changes.filter { it.second != null }.map { CloudChange(it.first.uid, it.second) }
            pulled.changes.forEach { (r, _) -> if (r.deleted) known[r.uid] = Known(r.seq, null) }
            if (remoteLive.isNotEmpty()) {
                val remoteVault = CloudItems.apply(MasterBackup(), remoteLive)
                val merged = VaultMerge.apply(remoteVault, b, VaultMerge.Mode.MERGE, VaultMerge.DuplicatePolicy.KEEP_BOTH).vault
                // The cash and bank books are not synced; they stay exactly as they were here.
                b = CloudItems.withUids(merged.copy(cashBook = b.cashBook, bankTxns = b.bankTxns).withUniqueIds())
                applied = remoteLive.size
            }
            // Known hashes are of this app's own serialisation, not the raw download: an
            // app version that doesn't know a newer field must not see every record as
            // "changed" and push it back stripped, forever.
            val after = CloudItems.of(b)
            pulled.changes.forEach { (r, item) -> if (item != null) known[r.uid] = Known(r.seq, after[r.uid]?.hash) }
        } else {
            val mine = CloudItems.of(b)
            val apply = ArrayList<CloudChange>()
            class Taken(val seq: Long, val localHash: String?, val localChanged: Boolean)
            val taken = HashMap<String, Taken>()
            for ((r, item) in pulled.changes) {
                // A kind this version doesn't know (written by a newer app): leave it be.
                if (!r.deleted && item == null) continue
                val k = known[r.uid]
                // Our own push coming back, or something already seen.
                if (k != null && k.seq >= r.seq) continue
                val l = mine[r.uid]
                val localChanged = l != null && l.hash != k?.hash
                if (item == null) {
                    // Deleted elsewhere. An edit here beats it; otherwise delete here too.
                    if (!localChanged) apply += CloudChange(r.uid, null)
                    known[r.uid] = Known(r.seq, null)
                } else {
                    apply += CloudChange(r.uid, item)
                    taken[r.uid] = Taken(r.seq, l?.hash, localChanged)
                }
            }
            b = CloudItems.apply(b, apply)
            applied = apply.size
            val after = CloudItems.of(b)
            taken.forEach { (uid, t) ->
                val now = after[uid]?.hash
                if (t.localChanged && t.localHash != now) overwritten++
                known[uid] = Known(t.seq, now)
            }
        }

        val mine = CloudItems.of(b)
        val pending = ArrayList<Pending>()
        for ((uid, item) in mine) {
            val k = known[uid]
            if (k?.hash != item.hash) pending += Pending(PushItem(uid, k?.seq ?: 0, blob = cipher.sealItem(uid, item.plaintext)), item.hash)
        }
        for ((uid, k) in known) {
            if (k.hash != null && uid !in mine) pending += Pending(PushItem(uid, k.seq, deleted = true), null)
        }
        return Plan(b, SyncState(pulled.cursor, linked = true, known = known), pending, applied, overwritten, firstJoin)
    }

    /** Sends [pending] in batches. */
    fun push(transport: CloudTransport, pending: List<Pending>): List<PushResult> =
        pending.chunked(200).flatMap { chunk -> transport.push(chunk.map { it.push }) }

    /** Records what the server accepted. Refused items stay unknown and go again next round. */
    fun settle(state: SyncState, pending: List<Pending>, results: List<PushResult>): Settled {
        val known = state.known.toMutableMap()
        val byUid = pending.associateBy { it.push.uid }
        var pushed = 0
        var conflicts = 0
        for (res in results) {
            val p = byUid[res.uid] ?: continue
            when {
                !res.ok -> conflicts++
                p.push.deleted && res.seq == 0L -> { known.remove(res.uid); pushed++ }
                else -> { known[res.uid] = Known(res.seq, p.hash); pushed++ }
            }
        }
        return Settled(state.copy(known = known), pushed, conflicts)
    }

    fun run(local: MasterBackup, state: SyncState, transport: CloudTransport): Outcome {
        val plan = reconcile(local, state, pull(transport, state.cursor))
        val settled = settle(plan.state, plan.pending, push(transport, plan.pending))
        return Outcome(plan.backup, settled.state, plan.pulled, settled.pushed, plan.overwritten, settled.conflicts, plan.firstJoin)
    }
}
