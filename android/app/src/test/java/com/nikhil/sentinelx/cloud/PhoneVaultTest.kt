package com.nikhil.sentinelx.cloud

import com.nikhil.sentinelx.data.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** The server's record semantics, in memory (same as CloudSyncTest's, which is file-private). */
private class MemServer : CloudTransport {
    class Row(val seq: Long, val deleted: Boolean, val blob: String?)
    val rows = LinkedHashMap<String, Row>()
    var seq = 0L

    override fun pull(since: Long): PullPage {
        val items = rows.entries.filter { it.value.seq > since }.sortedBy { it.value.seq }
            .map { RemoteRow(it.key, it.value.seq, it.value.deleted, it.value.blob) }
        return PullPage(items, items.lastOrNull()?.seq ?: since, false)
    }

    override fun push(items: List<PushItem>): List<PushResult> = items.map { p ->
        val cur = rows[p.uid]
        when {
            (cur?.seq ?: 0) != p.baseSeq -> PushResult(p.uid, ok = false, conflict = true)
            cur == null && p.deleted -> PushResult(p.uid, ok = true, seq = 0)
            else -> { seq++; rows[p.uid] = Row(seq, p.deleted, if (p.deleted) null else p.blob); PushResult(p.uid, true, seq) }
        }
    }
}

/** A computer: holds anything, like the desktop's JSON vault. */
private class Computer(var vault: MasterBackup, val server: MemServer, key: ByteArray) {
    var state = SyncState()
    val sync = CloudSync(VaultCipher(key))
    fun round() { sync.run(vault, state, server).also { vault = it.backup; state = it.state } }
}

/** A phone: the same round PhoneCloud runs, so the result must always fit Room. */
private class Phone(var vault: MasterBackup, val server: MemServer, key: ByteArray) {
    var state = SyncState()
    val sync = CloudSync(VaultCipher(key))
    fun round() {
        val plan = PhoneVault.reconcileForRoom(sync, vault, state, sync.pull(server, state.cursor))
        vault = plan.backup
        state = sync.settle(plan.state, plan.pending, sync.push(server, plan.pending)).state
    }
}

class PhoneVaultTest {
    private val key = CloudKeys.newVaultKey()

    private fun login(site: String, user: String = "me", pw: String = "pw", id: Int = 0, uid: String? = null) =
        LoginEntity(id = id, siteName = site, username = user, password = pw, uid = uid)

    /** Every unique index in the schema holds. */
    private fun assertRoomSafe(b: MasterBackup) {
        fun <T> unique(list: List<T>, key: (T) -> Any) = assertEquals(list.size, list.map(key).toSet().size, "unique index broken: $list")
        unique(b.logins) { it.siteName to it.username }
        unique(b.artifacts) { it.label1 to it.label2 }
        unique(b.chronicles) { it.title }
        unique(b.prophecies) { it.title }
        unique(b.accounts) { it.name }
        unique(b.noteFolders) { it.name }
        unique(b.ledger) { listOf(it.accountId, it.title, it.amount, it.timestamp) }
    }

    @Test
    fun `nothing clashing - the same vault comes back untouched`() {
        val b = MasterBackup(logins = listOf(login("Gmail", uid = "a"), login("Bank", uid = "b")))
        assertSame(b, PhoneVault.resolveClashes(b))
    }

    @Test
    fun `a clash keeps both - the later uid is renamed, the same on every phone`() {
        val b = MasterBackup(logins = listOf(login("Gmail", pw = "two", id = 2, uid = "zz"), login("Gmail", pw = "one", id = 1, uid = "aa")))
        val fixed = PhoneVault.resolveClashes(b)
        assertRoomSafe(fixed)
        assertEquals("Gmail", fixed.logins.first { it.uid == "aa" }.siteName)
        assertEquals("Gmail (2)", fixed.logins.first { it.uid == "zz" }.siteName)
        assertEquals(setOf("one", "two"), fixed.logins.map { it.password }.toSet())
    }

    @Test
    fun `a rename never lands on another record's name`() {
        val b = MasterBackup(prophecies = listOf(
            ProphecyEntity(id = 1, title = "Plan", content = "a", uid = "a"),
            ProphecyEntity(id = 2, title = "Plan", content = "b", uid = "b"),
            ProphecyEntity(id = 3, title = "Plan (2)", content = "c", uid = "c"),
        ))
        val fixed = PhoneVault.resolveClashes(b)
        assertRoomSafe(fixed)
        assertEquals("Plan (3)", fixed.prophecies.first { it.uid == "b" }.title)
    }

    @Test
    fun `two folder records with one name become one, and the sealed one is kept`() {
        val b = MasterBackup(noteFolders = listOf(
            FolderEntity(id = 1, name = "Work", uid = "a"),
            FolderEntity(id = 2, name = "Work", isLocked = true, uid = "b"),
        ))
        val fixed = PhoneVault.resolveClashes(b)
        assertEquals(listOf("b"), fixed.noteFolders.map { it.uid })
    }

    @Test
    fun `diff rewrites only what changed`() {
        val old = listOf(login("A", id = 1), login("B", id = 2), login("C", id = 3))
        val new = listOf(login("A", id = 1), login("B", pw = "new", id = 2), login("D", id = 4))
        val d = PhoneVault.diff(old, new) { it.id }
        assertEquals(setOf(2, 3), d.delete.toSet())
        assertEquals(setOf(2, 4), d.write.map { it.id }.toSet())
        assertTrue(PhoneVault.diff(old, old) { it.id }.isEmpty)
    }

    @Test
    fun `the same login saved on a computer and a phone between syncs - both kept, everywhere`() {
        val server = MemServer()
        val pc = Computer(MasterBackup(), server, key)
        val phone = Phone(MasterBackup(), server, key)
        pc.round(); phone.round()

        pc.vault = pc.vault.copy(logins = pc.vault.logins + login("Gmail", pw = "from-pc", id = 1))
        phone.vault = phone.vault.copy(logins = phone.vault.logins + login("Gmail", pw = "from-phone", id = 1))
        phone.round()       // phone's goes up first
        pc.round()          // the computer now holds both under one name, and sends its own
        phone.round()       // the phone can't: renames one, and sends the rename
        pc.round()
        phone.round()

        assertRoomSafe(phone.vault)
        assertEquals(setOf("from-pc", "from-phone"), phone.vault.logins.map { it.password }.toSet())
        fun names(b: MasterBackup) = b.logins.map { it.siteName to it.password }.toSet()
        assertEquals(names(phone.vault), names(pc.vault))
        assertTrue(phone.vault.logins.any { it.siteName == "Gmail (2)" })
    }

    @Test
    fun `a phone joining an account whose computer holds duplicates still fits Room`() {
        val server = MemServer()
        val pc = Computer(MasterBackup(logins = listOf(login("Gmail", pw = "a", id = 1), login("Gmail", pw = "b", id = 2))), server, key)
        pc.round()
        val phone = Phone(MasterBackup(logins = listOf(login("Gmail", pw = "c", id = 1))), server, key)
        phone.round()
        assertRoomSafe(phone.vault)
        assertEquals(setOf("a", "b", "c"), phone.vault.logins.map { it.password }.toSet())
        pc.round()
        assertEquals(setOf("a", "b", "c"), pc.vault.logins.map { it.password }.toSet())
    }
}
