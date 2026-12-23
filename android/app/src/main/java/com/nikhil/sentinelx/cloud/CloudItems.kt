package com.nikhil.sentinelx.cloud

// Ported from the desktop app (src/main/kotlin/.../core/cloud). Keep the crypto and the
// sync rules identical on both, or the two apps stop understanding each other.

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.google.gson.JsonElement
import com.google.gson.JsonParser
import com.nikhil.sentinelx.data.*
import java.security.MessageDigest
import java.util.UUID

/**
 * How a vault maps onto SentinelX Cloud items, and back.
 *
 * One item per record, keyed by the record's `uid` (random, the same on every device).
 * The plaintext is a small envelope — kind, the record with its per-device `id` and
 * `uid` blanked, and for a ledger transaction the uid of its account instead of the
 * local account id — so the same record serialises identically on every machine and
 * its hash says whether it changed.
 *
 * Not synced: the cash book and bank book (moved to Argus; their tables only wait for
 * the hand-off export). Desktop-only state (favourites, bridge) lives in sidecars and
 * never was part of the vault.
 */
enum class CloudKind(val tag: String) {
    LOGIN("login"), CARD("card"), CHRONICLE("chronicle"), NOTE("note"),
    FOLDER("folder"), ACCOUNT("account"), TXN("txn"), BILL("bill");

    companion object {
        fun of(tag: String) = entries.firstOrNull { it.tag == tag }
    }
}

class CloudItem(val uid: String, val kind: CloudKind, val plaintext: String) {
    val hash: String by lazy { CloudItems.sha256(plaintext) }
}

/** A change from the server: [item] null means the record was deleted. */
class CloudChange(val uid: String, val item: CloudItem?)

object CloudItems {
    // Nulls written out, so a null survives the round trip instead of decoding to a
    // field's non-null default and looking like an edit.
    private val gson: Gson = GsonBuilder().serializeNulls().create()

    private class Envelope(val k: String, val v: Int, val d: JsonElement, val a: String? = null)

    private fun item(uid: String, kind: CloudKind, record: Any, accountUid: String? = null): CloudItem {
        val d = gson.toJsonTree(record)
        // `details` came after 1.0.0. Left out while empty, a bill that has none still
        // hashes as it did there, so updating the app does not push every bill again.
        if (kind == CloudKind.BILL) d.asJsonObject.run { if (get("details")?.isJsonNull == true) remove("details") }
        return CloudItem(uid, kind, gson.toJson(Envelope(kind.tag, 1, d, accountUid)))
    }

    // ── vault → items ─────────────────────────────────────────────────────────

    /** Every synced record as an item. Records must already carry uids ([withUids]). */
    fun of(b: MasterBackup): Map<String, CloudItem> = buildMap {
        val accountUid = b.accounts.associate { it.id to it.uid }
        b.logins.forEach { put(it.uid!!, item(it.uid, CloudKind.LOGIN, it.copy(id = 0, uid = null))) }
        b.artifacts.forEach { put(it.uid!!, item(it.uid, CloudKind.CARD, it.copy(id = 0, uid = null))) }
        b.chronicles.forEach { put(it.uid!!, item(it.uid, CloudKind.CHRONICLE, it.copy(id = 0, uid = null))) }
        b.prophecies.forEach { put(it.uid!!, item(it.uid, CloudKind.NOTE, it.copy(id = 0, uid = null))) }
        b.noteFolders.forEach { put(it.uid!!, item(it.uid, CloudKind.FOLDER, it.copy(id = 0, uid = null))) }
        b.accounts.forEach { put(it.uid!!, item(it.uid, CloudKind.ACCOUNT, it.copy(id = 0, uid = null))) }
        b.ledger.forEach { put(it.uid!!, item(it.uid, CloudKind.TXN, it.copy(id = 0, uid = null, accountId = 0), accountUid[it.accountId])) }
        b.bills.forEach { put(it.uid!!, item(it.uid, CloudKind.BILL, it.copy(id = 0, uid = null))) }
    }

    /** Parses a decrypted plaintext. Unknown kinds (a newer app) come back null and are left alone. */
    fun parse(uid: String, plaintext: String): CloudItem? {
        val k = runCatching { JsonParser.parseString(plaintext).asJsonObject.get("k").asString }.getOrNull() ?: return null
        val kind = CloudKind.of(k) ?: return null
        return CloudItem(uid, kind, plaintext)
    }

    /**
     * The hash a downloaded item has once it is a record in this vault. Not the hash of the
     * download itself: phones and computers write a record's fields in a different order.
     */
    fun ownHash(item: CloudItem): String {
        val d = decode(item)
        val plain: Any = when (val r = d.record) {
            is LoginEntity -> r.copy(uid = null)
            is ArtifactEntity -> r.copy(uid = null)
            is ChronicleEntity -> r.copy(uid = null)
            is ProphecyEntity -> r.copy(uid = null)
            is FolderEntity -> r.copy(uid = null)
            is AccountEntity -> r.copy(uid = null)
            is TransactionEntity -> r.copy(uid = null, accountId = 0)
            is BillEntity -> r.copy(uid = null)
            else -> r
        }
        return item(item.uid, item.kind, plain, d.accountUid).hash
    }

    // ── items → vault ─────────────────────────────────────────────────────────

    private class Decoded(val record: Any, val accountUid: String?)

    private fun decode(item: CloudItem): Decoded {
        val env = JsonParser.parseString(item.plaintext).asJsonObject
        val d = env.get("d")
        val a = env.get("a")?.takeIf { !it.isJsonNull }?.asString
        val uid = item.uid
        val rec: Any = when (item.kind) {
            CloudKind.LOGIN -> gson.fromJson(d, LoginEntity::class.java).copy(id = 0, uid = uid)
            CloudKind.CARD -> gson.fromJson(d, ArtifactEntity::class.java).copy(id = 0, uid = uid)
            CloudKind.CHRONICLE -> gson.fromJson(d, ChronicleEntity::class.java).copy(id = 0, uid = uid)
            CloudKind.NOTE -> gson.fromJson(d, ProphecyEntity::class.java).copy(id = 0, uid = uid)
            CloudKind.FOLDER -> gson.fromJson(d, FolderEntity::class.java).copy(id = 0, uid = uid)
            CloudKind.ACCOUNT -> gson.fromJson(d, AccountEntity::class.java).copy(id = 0, uid = uid)
            CloudKind.TXN -> gson.fromJson(d, TransactionEntity::class.java).copy(id = 0, uid = uid)
            CloudKind.BILL -> gson.fromJson(d, BillEntity::class.java).copy(id = 0, uid = uid)
        }
        return Decoded(rec, a)
    }

    /**
     * Applies server changes to a vault. A changed record keeps its local id and its place
     * in the list; a new one is appended (ids are handed out at the end); a deleted one is
     * removed. A transaction whose account is gone is dropped — its account's deletion
     * removed it on the other device too.
     */
    fun apply(b: MasterBackup, changes: List<CloudChange>): MasterBackup {
        if (changes.isEmpty()) return b
        val deletes = changes.filter { it.item == null }.map { it.uid }.toSet()
        val decoded = changes.mapNotNull { c -> c.item?.let { c.uid to decode(it) } }
        fun <T : Any> ups(cls: Class<T>): Map<String, T> =
            decoded.filter { cls.isInstance(it.second.record) }.associate { it.first to cls.cast(it.second.record) }

        // Accounts first, with real ids, so transactions can be pointed at them.
        var nextAccount = (b.accounts.maxOfOrNull { it.id } ?: 0L) + 1
        val accounts = b.accounts.merge({ it.uid }, ups(AccountEntity::class.java), deletes) { new, old ->
            if (old != null) new.copy(id = old.id) else new.copy(id = nextAccount++)
        }
        val accountIdByUid = accounts.mapNotNull { a -> a.uid?.let { it to a.id } }.toMap()
        val txUps = decoded.filter { it.second.record is TransactionEntity }.mapNotNull { (uid, d) ->
            val acct = d.accountUid?.let { accountIdByUid[it] } ?: return@mapNotNull null
            uid to (d.record as TransactionEntity).copy(accountId = acct)
        }.toMap()
        val droppedTx = decoded.filter { it.second.record is TransactionEntity && it.first !in txUps }.map { it.first }.toSet()

        return b.copy(
            logins = b.logins.merge({ it.uid }, ups(LoginEntity::class.java), deletes) { n, o -> n.copy(id = o?.id ?: 0) },
            artifacts = b.artifacts.merge({ it.uid }, ups(ArtifactEntity::class.java), deletes) { n, o -> n.copy(id = o?.id ?: 0) },
            chronicles = b.chronicles.merge({ it.uid }, ups(ChronicleEntity::class.java), deletes) { n, o -> n.copy(id = o?.id ?: 0) },
            prophecies = b.prophecies.merge({ it.uid }, ups(ProphecyEntity::class.java), deletes) { n, o -> n.copy(id = o?.id ?: 0) },
            noteFolders = b.noteFolders.merge({ it.uid }, ups(FolderEntity::class.java), deletes) { n, o -> n.copy(id = o?.id ?: 0) },
            accounts = accounts,
            ledger = b.ledger.merge({ it.uid }, txUps, deletes + droppedTx) { n, o -> n.copy(id = o?.id ?: 0L) },
            bills = b.bills.merge({ it.uid }, ups(BillEntity::class.java), deletes) { n, o ->
                // No details means a 1.0.0 app wrote this row and dropped them (the bill
                // editor here always saves some). Keep this device's copy.
                n.copy(id = o?.id ?: 0L, details = n.details ?: o?.details)
            },
        ).withUniqueIds()
    }

    private inline fun <T> List<T>.merge(
        uidOf: (T) -> String?,
        upserts: Map<String, T>,
        deletes: Set<String>,
        withId: (new: T, old: T?) -> T,
    ): List<T> {
        val out = ArrayList<T>(size + upserts.size)
        val placed = HashSet<String>()
        for (r in this) {
            val u = uidOf(r)
            when {
                u != null && u in deletes && u !in upserts -> Unit
                u != null && upserts[u] != null -> { out += withId(upserts.getValue(u), r); placed += u }
                else -> out += r
            }
        }
        for ((u, r) in upserts) if (u !in placed) out += withId(r, null)
        return out
    }

    // ── uids ──────────────────────────────────────────────────────────────────

    fun newUid(): String = UUID.randomUUID().toString()

    /** Gives every record without a uid a fresh one, and clears later duplicates first. */
    fun withUids(b: MasterBackup, gen: () -> String = ::newUid): MasterBackup {
        val seen = HashSet<String>()
        fun fix(u: String?): String = if (u != null && seen.add(u)) u else gen().also { seen += it }
        return b.copy(
            logins = b.logins.map { it.copy(uid = fix(it.uid)) },
            artifacts = b.artifacts.map { it.copy(uid = fix(it.uid)) },
            chronicles = b.chronicles.map { it.copy(uid = fix(it.uid)) },
            prophecies = b.prophecies.map { it.copy(uid = fix(it.uid)) },
            noteFolders = b.noteFolders.map { it.copy(uid = fix(it.uid)) },
            accounts = b.accounts.map { it.copy(uid = fix(it.uid)) },
            ledger = b.ledger.map { it.copy(uid = fix(it.uid)) },
            bills = b.bills.map { it.copy(uid = fix(it.uid)) },
        )
    }

    /**
     * After an edit, records that came back without a uid (an editor that built a fresh
     * entity) take the uid of the record with the same local id they replaced.
     */
    fun keepUidsById(previous: MasterBackup, next: MasterBackup): MasterBackup {
        if (previous === next) return next
        fun <T, K> keep(prev: List<T>, list: List<T>, id: (T) -> K, uid: (T) -> String?, set: (T, String) -> T): List<T> {
            if (list.all { uid(it) != null }) return list
            val byId = prev.mapNotNull { p -> uid(p)?.let { id(p) to it } }.toMap()
            return list.map { r -> if (uid(r) == null) byId[id(r)]?.let { set(r, it) } ?: r else r }
        }
        return next.copy(
            logins = keep(previous.logins, next.logins, { it.id }, { it.uid }) { r, u -> r.copy(uid = u) },
            artifacts = keep(previous.artifacts, next.artifacts, { it.id }, { it.uid }) { r, u -> r.copy(uid = u) },
            chronicles = keep(previous.chronicles, next.chronicles, { it.id }, { it.uid }) { r, u -> r.copy(uid = u) },
            prophecies = keep(previous.prophecies, next.prophecies, { it.id }, { it.uid }) { r, u -> r.copy(uid = u) },
            noteFolders = keep(previous.noteFolders, next.noteFolders, { it.id }, { it.uid }) { r, u -> r.copy(uid = u) },
            accounts = keep(previous.accounts, next.accounts, { it.id }, { it.uid }) { r, u -> r.copy(uid = u) },
            ledger = keep(previous.ledger, next.ledger, { it.id }, { it.uid }) { r, u -> r.copy(uid = u) },
            bills = keep(previous.bills, next.bills, { it.id }, { it.uid }) { r, u -> r.copy(uid = u) },
        )
    }

    /** True when every synced record already has a unique uid. */
    fun hasAllUids(b: MasterBackup): Boolean {
        val all = b.logins.map { it.uid } + b.artifacts.map { it.uid } + b.chronicles.map { it.uid } +
            b.prophecies.map { it.uid } + b.noteFolders.map { it.uid } + b.accounts.map { it.uid } +
            b.ledger.map { it.uid } + b.bills.map { it.uid }
        return all.none { it == null } && all.toSet().size == all.size
    }

    /**
     * After an archive import, records that arrived without a uid (an archive from the
     * phone, or a Replace import) take the uid of the record they stand in for — the one
     * with the same identity in [previous] — so the cloud sees an edit, not a delete plus
     * a new record. Identity is the merge engine's: site + username, card labels, title,
     * note title in its folder, name, bill tuple, ledger account + title + amount + time.
     */
    fun carryUids(previous: MasterBackup, next: MasterBackup): MasterBackup {
        val used = HashSet<String>()
        listOf(next.logins.map { it.uid }, next.artifacts.map { it.uid }, next.chronicles.map { it.uid },
            next.prophecies.map { it.uid }, next.noteFolders.map { it.uid }, next.accounts.map { it.uid },
            next.ledger.map { it.uid }, next.bills.map { it.uid }).flatten().filterNotNullTo(used)
        fun <T> carry(list: List<T>, prev: List<T>, key: (T) -> String, uid: (T) -> String?, set: (T, String) -> T): List<T> {
            val pool = HashMap<String, ArrayDeque<String>>()
            prev.forEach { p -> uid(p)?.takeIf { it !in used }?.let { pool.getOrPut(key(p)) { ArrayDeque() }.add(it) } }
            return list.map { r ->
                if (uid(r) != null) r else pool[key(r)]?.removeFirstOrNull()?.let { used += it; set(r, it) } ?: r
            }
        }
        fun n(s: String?) = s.orEmpty().trim().lowercase()
        val prevAcctName = previous.accounts.associate { it.id to n(it.name) }
        val nextAcctName = next.accounts.associate { it.id to n(it.name) }
        return next.copy(
            logins = carry(next.logins, previous.logins, { n(it.siteName) + "|" + n(it.username) }, { it.uid }) { r, u -> r.copy(uid = u) },
            artifacts = carry(next.artifacts, previous.artifacts, { n(it.label1) + "|" + n(it.label2) }, { it.uid }) { r, u -> r.copy(uid = u) },
            chronicles = carry(next.chronicles, previous.chronicles, { n(it.title) }, { it.uid }) { r, u -> r.copy(uid = u) },
            prophecies = carry(next.prophecies, previous.prophecies, { FolderTree.noteKey(it) }, { it.uid }) { r, u -> r.copy(uid = u) },
            noteFolders = carry(next.noteFolders, previous.noteFolders, { n(it.name) }, { it.uid }) { r, u -> r.copy(uid = u) },
            accounts = carry(next.accounts, previous.accounts, { n(it.name) }, { it.uid }) { r, u -> r.copy(uid = u) },
            ledger = next.ledger.map { it }.let { list ->
                val pool = HashMap<String, ArrayDeque<String>>()
                previous.ledger.forEach { p -> p.uid?.takeIf { it !in used }?.let { pool.getOrPut("${prevAcctName[p.accountId]}|${n(p.title)}|${p.amount}|${p.timestamp}") { ArrayDeque() }.add(it) } }
                list.map { r -> if (r.uid != null) r else pool["${nextAcctName[r.accountId]}|${n(r.title)}|${r.amount}|${r.timestamp}"]?.removeFirstOrNull()?.let { used += it; r.copy(uid = it) } ?: r }
            },
            bills = carry(next.bills, previous.bills, { "${n(it.billType)}|${n(it.provider)}|${it.dueDate}|${it.amount}|${n(it.refNo)}" }, { it.uid }) { r, u -> r.copy(uid = u) },
        )
    }

    fun sha256(s: String): String =
        MessageDigest.getInstance("SHA-256").digest(s.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
}
