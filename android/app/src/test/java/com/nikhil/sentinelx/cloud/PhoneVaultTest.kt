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
    /** [answered] = false: the app is killed after the upload, before the answer is saved. */
    fun round(answered: Boolean = true) {
        val plan = PhoneVault.reconcileForRoom(sync, vault, state, sync.pull(server, state.cursor))
        vault = plan.backup
        val results = sync.push(server, plan.pending)
        state = if (answered) sync.settle(plan.state, plan.pending, results).state
                else SyncFile.read(SyncFile.write(plan.state))!!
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
        unique(b.accounts) { it.name }
        unique(b.noteFolders) { it.name }
        unique(b.ledger) { listOf(it.accountId, it.title, it.amount, it.timestamp) }
    }

    @Test
    fun `records deleted on a computer do not come back from a phone cut off mid-upload`() {
        val server = MemServer()
        val pc = Computer(MasterBackup(logins = listOf(login("Gmail", pw = "pc", id = 1))), server, key)
        // "Gmail" clashes with the computer's, so what the phone sends is the renamed one.
        val phone = Phone(MasterBackup(), server, key)
        phone.round()
        phone.vault = phone.vault.copy(logins = listOf(login("Gmail", pw = "phone", id = 1), login("Old", id = 2)))
        pc.round()
        phone.round(answered = false)
        pc.round()
        assertEquals(3, pc.vault.logins.size)
        pc.vault = pc.vault.copy(logins = pc.vault.logins.filter { it.password == "pc" })
        pc.round(); phone.round(); pc.round()
        assertEquals(listOf("pc"), phone.vault.logins.map { it.password })
        assertEquals(listOf("pc"), pc.vault.logins.map { it.password })
    }

    @Test
    fun `what is deleted or edited just before the app is closed stays that way when it opens again`() {
        val server = MemServer()
        val phone = Phone(MasterBackup(logins = listOf(login("Junk", id = 1), login("Gmail", id = 2))), server, key)
        phone.round()
        // Closed before the next round could send either change; the position comes from the file.
        phone.vault = phone.vault.copy(logins = phone.vault.logins.filterNot { it.siteName == "Junk" }.map { it.copy(password = "new") })
        phone.state = SyncFile.read(SyncFile.write(phone.state))!!
        phone.round()
        assertEquals(listOf("Gmail" to "new"), phone.vault.logins.map { it.siteName to it.password })
        val pc = Computer(MasterBackup(), server, key)
        pc.round()
        assertEquals(listOf("Gmail" to "new"), pc.vault.logins.map { it.siteName to it.password })
    }

    @Test
    fun `after an old version the bills it stripped get their details back, once, and nothing is doubled`() {
        val server = MemServer()
        fun bill(id: Long, provider: String, details: String?) =
            BillEntity(id = id, billType = "ELECTRICITY", provider = provider, amount = 10.0, dueDate = 1L, details = details)
        val pc = Computer(MasterBackup(logins = listOf(login("Junk", id = 1)),
            bills = listOf(bill(1, "Full", "{\"k\":\"1\"}"), bill(2, "Edited", "{\"k\":\"2\"}"), bill(3, "Bare", null))), server, key)
        pc.round()
        val phone = Phone(MasterBackup(), server, key)
        phone.round()
        // What 1.0.0 left behind: no details, and a position that calls the bills up to date.
        phone.vault = phone.vault.copy(bills = phone.vault.bills.map { it.copy(details = null) })
        val stripped = CloudItems.of(phone.vault)
        phone.state = phone.state.copy(known = phone.state.known.mapValues { (u, k) -> Known(k.seq, stripped[u]?.hash) })
        // Then a delete and an edit that never went up, and the update.
        phone.vault = phone.vault.copy(logins = emptyList(),
            bills = phone.vault.bills.map { if (it.provider == "Edited") it.copy(notes = "mine") else it })
        phone.state = PhoneVault.recheckBills(phone.state, phone.vault)
        phone.round()
        assertEquals(emptyList(), phone.vault.logins)
        assertEquals(listOf("Bare" to null, "Edited" to null, "Full" to "{\"k\":\"1\"}"),
            phone.vault.bills.map { it.provider to it.details }.sortedBy { it.first })
        pc.round()
        assertEquals(emptyList(), pc.vault.logins)
        assertEquals(3, pc.vault.bills.size)
        val edited = pc.vault.bills.single { it.provider == "Edited" }
        assertEquals("mine" to "{\"k\":\"2\"}", edited.notes to edited.details)
        val seq = server.seq
        phone.round(); pc.round(); phone.round()
        assertEquals(phone.vault.bills.size, 3)
        assertTrue(server.seq - seq <= 1, "settles")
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
        val b = MasterBackup(accounts = listOf(
            AccountEntity(id = 1, name = "Cash", colorHex = "#fff", sigilType = "RUNE", uid = "a"),
            AccountEntity(id = 2, name = "Cash", colorHex = "#fff", sigilType = "RUNE", uid = "b"),
            AccountEntity(id = 3, name = "Cash (2)", colorHex = "#fff", sigilType = "RUNE", uid = "c"),
        ))
        val fixed = PhoneVault.resolveClashes(b)
        assertRoomSafe(fixed)
        assertEquals("Cash (3)", fixed.accounts.first { it.uid == "b" }.name)
    }

    @Test
    fun `notes with one title are left alone - the table has no unique index to trip`() {
        val b = MasterBackup(prophecies = listOf(
            ProphecyEntity(id = 1, title = "Bills", content = "a", folder = "Work", uid = "a"),
            ProphecyEntity(id = 2, title = "Bills", content = "b", folder = "Work › Clients", uid = "b"),
            ProphecyEntity(id = 3, title = "Bills", content = "c", uid = "c"),
        ))
        assertSame(b, PhoneVault.resolveClashes(b))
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
