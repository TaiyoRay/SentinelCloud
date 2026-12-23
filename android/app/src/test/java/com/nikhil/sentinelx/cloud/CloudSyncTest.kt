package com.nikhil.sentinelx.cloud

// Ported from the desktop app's CloudSyncTest: the same engine must pass the same tests.
// (The phone's AccountEntity / TransactionEntity have fewer defaults, so a few fields are spelled out.)

import com.nikhil.sentinelx.data.AccountEntity
import com.nikhil.sentinelx.data.BillEntity
import com.nikhil.sentinelx.data.Bills
import com.nikhil.sentinelx.data.LoginEntity
import com.nikhil.sentinelx.data.MasterBackup
import com.nikhil.sentinelx.data.ProphecyEntity
import com.nikhil.sentinelx.data.TransactionEntity
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The server's record semantics (cloud-server/server.mjs), in memory. */
private class FakeServer : CloudTransport {
    class Row(val seq: Long, val deleted: Boolean, val blob: String?)
    val rows = LinkedHashMap<String, Row>()
    var seq = 0L
    /** Runs right before the next push is applied — to simulate another computer racing. */
    var beforePush: (() -> Unit)? = null

    override fun pull(since: Long): PullPage {
        val all = rows.entries.filter { it.value.seq > since }.sortedBy { it.value.seq }
        val page = all.take(3) // tiny pages so paging is exercised
        val items = page.map { RemoteRow(it.key, it.value.seq, it.value.deleted, it.value.blob) }
        return PullPage(items, items.lastOrNull()?.seq ?: since, all.size > page.size)
    }

    override fun push(items: List<PushItem>): List<PushResult> {
        beforePush?.let { beforePush = null; it() }
        return items.map { p ->
            val cur = rows[p.uid]
            when {
                (cur?.seq ?: 0) != p.baseSeq -> PushResult(p.uid, ok = false, conflict = true)
                cur == null && p.deleted -> PushResult(p.uid, ok = true, seq = 0)
                else -> { seq++; rows[p.uid] = Row(seq, p.deleted, if (p.deleted) null else p.blob); PushResult(p.uid, true, seq) }
            }
        }
    }
}

private class Device(var vault: MasterBackup, val server: FakeServer, key: ByteArray) {
    var state = SyncState()
    val sync = CloudSync(VaultCipher(key))
    fun round(): CloudSync.Outcome = sync.run(vault, state, server).also { vault = it.backup; state = it.state }
    fun edit(f: (MasterBackup) -> MasterBackup) { vault = CloudItems.keepUidsById(vault, f(vault)) }
}

class CloudSyncTest {
    private val key = CloudKeys.newVaultKey()

    private fun login(site: String, user: String = "me", pw: String = "pw", id: Int = 0) = LoginEntity(id = id, siteName = site, username = user, password = pw)
    private fun sites(b: MasterBackup) = b.logins.map { "${it.siteName}|${it.username}|${it.password}" }.sorted()

    @Test
    fun `first sync merges both computers without losing or duplicating anything`() {
        val server = FakeServer()
        val a = Device(MasterBackup(logins = listOf(login("gmail", id = 1), login("amazon", pw = "a1", id = 2))), server, key)
        val b = Device(MasterBackup(logins = listOf(login("gmail", id = 1), login("amazon", pw = "b1", id = 2), login("netflix", id = 3))), server, key)

        val first = a.round()
        assertTrue(first.firstJoin); assertEquals(2, first.pushed)
        val second = b.round()
        assertTrue(second.firstJoin)
        a.round()

        val expected = listOf("amazon (imported)|me|b1", "amazon|me|a1", "gmail|me|pw", "netflix|me|pw")
        assertEquals(expected, sites(a.vault))
        assertEquals(expected, sites(b.vault))
        // Settled: nothing moves any more, in either direction.
        repeat(2) {
            val ra = a.round(); val rb = b.round()
            assertEquals(0, ra.pushed + ra.pulled + rb.pushed + rb.pulled)
        }
        assertTrue(CloudItems.hasAllUids(a.vault))
    }

    @Test
    fun `edits and deletes travel - a record edited on one side and deleted on the other survives`() {
        val server = FakeServer()
        val a = Device(MasterBackup(logins = listOf(login("gmail", id = 1), login("bank", id = 2), login("old", id = 3))), server, key)
        val b = Device(MasterBackup(), server, key)
        a.round(); b.round()
        assertEquals(3, b.vault.logins.size)

        // Editor-style rebuild without the uid: keepUidsById must hold the identity.
        a.edit { v -> v.copy(logins = v.logins.map { if (it.siteName == "gmail") login("gmail", pw = "new", id = it.id) else it }) }
        b.edit { v -> v.copy(logins = v.logins.filterNot { it.siteName == "old" }) }
        a.round(); b.round(); a.round()
        assertEquals(listOf("bank|me|pw", "gmail|me|new"), sites(a.vault))
        assertEquals(sites(a.vault), sites(b.vault))

        // A deletes "bank" while B edits it: the edit wins everywhere.
        a.edit { v -> v.copy(logins = v.logins.filterNot { it.siteName == "bank" }) }
        b.edit { v -> v.copy(logins = v.logins.map { if (it.siteName == "bank") it.copy(password = "kept") else it }) }
        a.round(); b.round(); a.round()
        assertEquals(listOf("bank|me|kept", "gmail|me|new"), sites(a.vault))
        assertEquals(sites(a.vault), sites(b.vault))
    }

    @Test
    fun `edited on both sides - the first to sync wins and the other side is told`() {
        val server = FakeServer()
        val a = Device(MasterBackup(logins = listOf(login("gmail", id = 1))), server, key)
        val b = Device(MasterBackup(), server, key)
        a.round(); b.round()
        a.edit { v -> v.copy(logins = v.logins.map { it.copy(password = "from-a") }) }
        b.edit { v -> v.copy(logins = v.logins.map { it.copy(password = "from-b") }) }
        a.round()
        val rb = b.round()
        assertEquals(1, rb.overwritten)
        assertEquals(listOf("gmail|me|from-a"), sites(b.vault))
        a.round()
        assertEquals(listOf("gmail|me|from-a"), sites(a.vault))
    }

    @Test
    fun `a push beaten by another computer is refused, then resolved next round`() {
        val server = FakeServer()
        val a = Device(MasterBackup(logins = listOf(login("gmail", id = 1))), server, key)
        val b = Device(MasterBackup(), server, key)
        a.round(); b.round()
        b.edit { v -> v.copy(logins = v.logins.map { it.copy(password = "from-b") }) }
        a.edit { v -> v.copy(logins = v.logins.map { it.copy(password = "from-a") }) }
        // A's push lands between B's pull and B's push.
        server.beforePush = { a.round() }
        val rb = b.round()
        assertEquals(1, rb.conflicts)
        b.round(); a.round()
        assertEquals(sites(a.vault), sites(b.vault))
        assertEquals(1, a.vault.logins.size)
    }

    @Test
    fun `ledger rows follow their account even though local ids differ`() {
        val server = FakeServer()
        val a = Device(MasterBackup(
            accounts = listOf(AccountEntity(id = 7, name = "HDFC", colorHex = "#FFD700", sigilType = "BANK")),
            ledger = listOf(TransactionEntity(id = 1, accountId = 7, title = "Salary", amount = 100.0, isIncoming = true, timestamp = 5)),
        ), server, key)
        val b = Device(MasterBackup(accounts = listOf(AccountEntity(id = 1, name = "Cash", colorHex = "#FFD700", sigilType = "CASH"))), server, key)
        a.round(); b.round(); a.round()
        val hdfcOnB = b.vault.accounts.single { it.name == "HDFC" }
        assertEquals(hdfcOnB.id, b.vault.ledger.single().accountId)
        assertEquals(2, b.vault.accounts.map { it.id }.toSet().size)
        // A new row on B, under the account B knows by a different id.
        b.edit { v -> v.copy(ledger = v.ledger + TransactionEntity(id = 2, accountId = hdfcOnB.id, title = "Rent", amount = 40.0, isIncoming = false, timestamp = 9)) }
        b.round(); a.round()
        assertEquals(listOf("Rent", "Salary"), a.vault.ledger.filter { it.accountId == 7L }.map { it.title }.sorted())
    }

    @Test
    fun `nulls survive the round trip, so nothing ping-pongs`() {
        val server = FakeServer()
        val a = Device(MasterBackup(prophecies = listOf(ProphecyEntity(id = 1, title = "n", content = "c", folder = null))), server, key)
        val b = Device(MasterBackup(), server, key)
        a.round(); b.round()
        val rb = b.round(); val ra = a.round()
        assertEquals(0, rb.pushed + ra.pushed + ra.pulled)
        assertEquals(a.vault.prophecies.single().copy(id = 0), b.vault.prophecies.single().copy(id = 0))
    }

    @Test
    fun `keys - wrong password cannot unwrap, and sealed records are bound to their uid`() {
        val salt = CloudKeys.newSalt()
        val right = CloudKeys.derive("correct horse".toCharArray(), salt)
        val wrong = CloudKeys.derive("wrong horse".toCharArray(), salt)
        val vk = CloudKeys.newVaultKey()
        val wrapped = CloudKeys.wrap(right.encKey, vk)
        assertTrue(CloudKeys.unwrap(right.encKey, wrapped).contentEquals(vk))
        assertFailsWith<CloudException> { CloudKeys.unwrap(wrong.encKey, wrapped) }
        assertTrue(!right.authKey.contentEquals(right.encKey))
        val c = VaultCipher(vk)
        val sealed = c.sealItem("uid-a", "secret")
        assertEquals("secret", c.openItem("uid-a", sealed))
        assertFailsWith<CloudException> { c.openItem("uid-b", sealed) }
        assertFailsWith<CloudException> { VaultCipher(CloudKeys.newVaultKey()).openItem("uid-a", sealed) }
    }

    @Test
    fun `an archive import keeps the cloud ids of the records it rewrites`() {
        val before = CloudItems.withUids(MasterBackup(logins = listOf(login("gmail", id = 1), login("bank", id = 2))))
        // What a phone archive looks like after a Replace import: same records, no uids, new ids.
        val replaced = MasterBackup(logins = listOf(login("Gmail ", pw = "changed", id = 10), login("new", id = 11)))
        val carried = CloudItems.carryUids(before, replaced)
        assertEquals(before.logins.first { it.siteName == "gmail" }.uid, carried.logins.first { it.id == 10 }.uid)
        assertEquals(null, carried.logins.first { it.id == 11 }.uid)
        assertNotNull(CloudItems.withUids(carried).logins.first { it.id == 11 }.uid)
    }

    private fun bill(details: String?) = BillEntity(id = 4, billType = Bills.TYPE_ELECTRICITY, provider = "AVVNL",
        refNo = "K1", amount = 1960.0, dueDate = 1_797_379_200_000, timestamp = 9, details = details)

    @Test
    fun `a bill without details is written exactly as version 1_0_0 wrote it`() {
        val item = CloudItems.of(MasterBackup(bills = listOf(bill(null).copy(uid = "u")))).getValue("u")
        assertEquals("""{"k":"bill","v":1,"d":{"id":0,"billType":"ELECTRICITY","provider":"AVVNL","refNo":"K1","amount":1960.0,""" +
            """"dueDate":1797379200000,"status":"UNPAID","paidDate":null,"billImageUris":null,"notes":null,"timestamp":9,"uid":null},"a":null}""",
            item.plaintext)
    }

    @Test
    fun `an older app that drops bill details cannot take them from this device`() {
        val server = FakeServer()
        val details = """{"meterNo":"M1","units":"245"}"""
        val a = Device(MasterBackup(bills = listOf(bill(details))), server, key)
        val b = Device(MasterBackup(), server, key)
        a.round(); b.round()
        assertEquals(details, b.vault.bills.single().details)

        // Version 1.0.0 marks it paid: it has never heard of `details`, so its copy has none.
        val uid = a.vault.bills.single().uid!!
        val stripped = CloudItems.of(MasterBackup(bills = listOf(a.vault.bills.single().copy(status = Bills.PAID, details = null)))).getValue(uid)
        server.push(listOf(PushItem(uid, server.rows.getValue(uid).seq, blob = VaultCipher(key).sealItem(uid, stripped.plaintext))))

        for (d in listOf(a, b)) {
            assertEquals(0, d.round().pushed)   // and no tug of war with the old app
            assertEquals(Bills.PAID, d.vault.bills.single().status)
            assertEquals(details, d.vault.bills.single().details)
        }
    }
}
