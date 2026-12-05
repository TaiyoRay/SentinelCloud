package com.nikhil.sentinelx

import com.nikhil.sentinelx.data.*
import com.nikhil.sentinelx.data.VaultMerge.DuplicatePolicy
import com.nikhil.sentinelx.data.VaultMerge.Mode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The merge engine, against the real Room entities.
 *
 * `core/format/VaultMerge.kt` in the desktop repo is the same code and carries a fuller
 * suite. These exist because the two copies can drift, and because the invariant that
 * matters most is Android-specific: **every `@Insert` in this project is
 * `OnConflictStrategy.REPLACE`.** A merged list still holding two records with the same
 * unique-index key therefore raises nothing — SQLite deletes one and the loss surfaces
 * weeks later. [assertUniqueOnIndex] is the real subject of this file.
 */
class VaultMergeTest {

    private fun login(site: String, user: String, password: String, id: Int = 0) =
        LoginEntity(id = id, siteName = site, username = user, password = password)

    private fun note(title: String, content: String = "body") =
        ProphecyEntity(title = title, content = content)

    private fun card(name: String, number: String, secret: String = "1234") =
        ArtifactEntity(
            type = "AADHAR", label1 = name, label2 = number, label3 = "",
            secret = secret, frontImageUri = null, backImageUri = null
        )

    private fun account(name: String, colour: String = "#fff", id: Long = 0L) =
        AccountEntity(id = id, name = name, colorHex = colour, sigilType = "RUNE")

    private fun tx(accountId: Long, title: String, amount: Double, at: Long) =
        TransactionEntity(
            accountId = accountId, title = title, amount = amount,
            isIncoming = true, timestamp = at
        )

    /**
     * The invariant. Keys mirror the `unique = true` indices declared on the entities;
     * if one of those changes, this must change with it.
     */
    private fun assertUniqueOnIndex(vault: MasterBackup, hint: String = "") {
        fun check(name: String, keys: List<String>) {
            val duplicates = keys.groupBy { it }.filterValues { it.size > 1 }.keys
            assertTrue("$hint duplicate $name key(s): $duplicates", duplicates.isEmpty())
        }
        check("logins", vault.logins.map { "${it.siteName.lowercase()}|${it.username.lowercase()}" })
        check("artifacts", vault.artifacts.map { "${it.label1.lowercase()}|${it.label2.lowercase()}" })
        check("chronicles", vault.chronicles.map { it.title.lowercase() })
        check("prophecies", vault.prophecies.map { it.title.lowercase() })
        check("note folders", vault.noteFolders.map { it.name.lowercase() })
        check("accounts", vault.accounts.map { it.name.lowercase() })
        check("account ids", vault.accounts.map { it.id.toString() })
        check("ledger", vault.ledger.map { "${it.accountId}|${it.title}|${it.amount}|${it.timestamp}" })
    }

    @Test
    fun `no policy can emit a list that REPLACE would silently collapse`() {
        val vault = MasterBackup(
            logins = listOf(login("Gmail", "ray", "a")),
            artifacts = listOf(card("Ray", "1234 5678")),
            prophecies = listOf(note("Ideas", "one")),
            accounts = listOf(account("HDFC", "#111", id = 1)),
            ledger = listOf(tx(1, "Rent", 100.0, at = 1))
        )
        val archive = MasterBackup(
            logins = listOf(login("gmail", "RAY", "b")),
            artifacts = listOf(card("ray", "1234 5678", secret = "9999")),
            prophecies = listOf(note("ideas", "two")),
            accounts = listOf(account("hdfc", "#222", id = 1)),
            ledger = listOf(tx(1, "Rent", 100.0, at = 1))
        )

        DuplicatePolicy.entries.forEach { policy ->
            assertUniqueOnIndex(VaultMerge.merge(vault, archive, policy).vault, "policy=$policy")
        }
    }

    @Test
    fun `an unchanged record is skipped rather than duplicated`() {
        val vault = MasterBackup(logins = listOf(login("Gmail", "ray", "same", id = 4)))
        // Same record, different local autoincrement id.
        val archive = MasterBackup(logins = listOf(login("Gmail", "ray", "same", id = 17)))

        val result = VaultMerge.merge(vault, archive, DuplicatePolicy.SKIP)
        assertEquals(1, result.vault.logins.size)
        assertEquals(1, result.plan.identical)
        assertEquals(0, result.plan.fresh)
    }

    @Test
    fun `the three policies do what their labels say`() {
        val vault = MasterBackup(logins = listOf(login("Gmail", "ray", "old")))
        val archive = MasterBackup(logins = listOf(login("Gmail", "ray", "new")))

        val skipped = VaultMerge.merge(vault, archive, DuplicatePolicy.SKIP).vault
        assertEquals("old", skipped.logins.single().password)

        val overwritten = VaultMerge.merge(vault, archive, DuplicatePolicy.OVERWRITE).vault
        assertEquals("new", overwritten.logins.single().password)

        val both = VaultMerge.merge(vault, archive, DuplicatePolicy.KEEP_BOTH).vault
        assertEquals(2, both.logins.size)
        assertTrue(both.logins.any { it.siteName == "Gmail (imported)" })
        assertUniqueOnIndex(both)
    }

    @Test
    fun `imported transactions follow their account by name, not by id`() {
        val vault = MasterBackup(
            accounts = listOf(account("HDFC", id = 7)),
            ledger = listOf(tx(7, "Rent", 100.0, at = 1))
        )
        val archive = MasterBackup(
            accounts = listOf(account("HDFC", id = 2)),
            ledger = listOf(tx(2, "Salary", 900.0, at = 2))
        )

        val merged = VaultMerge.merge(vault, archive, DuplicatePolicy.SKIP).vault
        val hdfc = merged.accounts.single()

        assertEquals(2, merged.ledger.size)
        assertTrue(merged.ledger.all { it.accountId == hdfc.id })
    }

    @Test
    fun `two accounts that collide on id are renumbered, keeping their own rows`() {
        val vault = MasterBackup(
            accounts = listOf(account("HDFC", id = 1)),
            ledger = listOf(tx(1, "Rent", 100.0, at = 1))
        )
        val archive = MasterBackup(
            accounts = listOf(account("ICICI", id = 1)),
            ledger = listOf(tx(1, "Salary", 900.0, at = 2))
        )

        val merged = VaultMerge.merge(vault, archive, DuplicatePolicy.SKIP).vault
        val hdfc = merged.accounts.single { it.name == "HDFC" }
        val icici = merged.accounts.single { it.name == "ICICI" }

        assertEquals(hdfc.id, merged.ledger.single { it.title == "Rent" }.accountId)
        assertEquals(icici.id, merged.ledger.single { it.title == "Salary" }.accountId)
        assertUniqueOnIndex(merged)
    }

    @Test
    fun `a scoped archive leaves every other section alone`() {
        val vault = MasterBackup(
            logins = listOf(login("Gmail", "ray", "a")),
            prophecies = listOf(note("Kept")),
            accounts = listOf(account("HDFC", id = 1)),
            ledger = listOf(tx(1, "Rent", 100.0, at = 1))
        )
        val archive = MasterBackup(logins = listOf(login("GitHub", "ray", "b")))
            .scopedTo(listOf(VaultSection.LOGINS))

        listOf(Mode.MERGE, Mode.REPLACE).forEach { mode ->
            val merged = VaultMerge.apply(vault, archive, mode, DuplicatePolicy.SKIP).vault
            assertEquals("$mode", listOf("Kept"), merged.prophecies.map { it.title })
            assertEquals("$mode", 1, merged.ledger.size)
            assertEquals("$mode", 1, merged.accounts.size)
        }
    }

    @Test
    fun `an untagged archive still replaces the whole vault`() {
        val vault = MasterBackup(
            logins = listOf(login("Gmail", "ray", "a")),
            prophecies = listOf(note("Gone"))
        )
        val merged = VaultMerge.replace(
            vault,
            MasterBackup(logins = listOf(login("Only", "ray", "c")))
        ).vault

        assertEquals(listOf("Only"), merged.logins.map { it.siteName })
        assertTrue(merged.prophecies.isEmpty())
    }

    @Test
    fun `a pre-v8 archive with no sections field means the whole vault`() {
        assertEquals(VaultSection.ALL, MasterBackup(sections = null).carriedSections())
        assertNull("tagging a full archive would confuse a pre-v8 build",
            MasterBackup().scopedTo(VaultSection.ALL).sections)
    }

    @Test
    fun `a scoped export packs only the images its own records reference`() {
        val vault = MasterBackup(
            artifacts = listOf(card("Ray", "1234").copy(frontImageUri = "IMG_card.webp")),
            prophecies = listOf(note("Text only"))
        )

        val notesOnly = vault.scopedTo(listOf(VaultSection.NOTES))
        assertTrue(
            "a Notes export must not ship the photographs of ID cards",
            notesOnly.referencedImages().isEmpty()
        )
        assertTrue("IMG_card.webp" in vault.scopedTo(listOf(VaultSection.CARDS)).referencedImages())
    }

    @Test
    fun `a note differing only in pin, colour or checklist is a conflict, not identical`() {
        // The fingerprint has to see the v8 fields, or a pin toggled on one device
        // would be classified "already present, field for field" and silently dropped
        // by the merge.
        val vault = MasterBackup(prophecies = listOf(note("Ideas", "body")))
        val archive = MasterBackup(
            prophecies = listOf(note("Ideas", "body").copy(isPinned = true, colorHex = "#B0413E"))
        )

        val plan = VaultMerge.preview(vault, archive)
        assertEquals(0, plan.identical)
        assertEquals(1, plan.conflicting)

        val overwritten = VaultMerge.merge(vault, archive, DuplicatePolicy.OVERWRITE).vault
        assertTrue(overwritten.prophecies.single().isPinned)
    }

    @Test
    fun `a kept-both folder is renamed and its incoming notes follow it there`() {
        // Same folder name, different lock: the local "Work" is sealed, the incoming
        // one is not. KEEP_BOTH must not let the incoming notes land inside the sealed
        // local folder — they follow their own folder to its marked name.
        val vault = MasterBackup(
            noteFolders = listOf(FolderEntity(name = "Work", isLocked = true)),
            prophecies = listOf(note("Local secret").copy(folder = "Work"))
        )
        val archive = MasterBackup(
            noteFolders = listOf(FolderEntity(name = "Work", isLocked = false)),
            prophecies = listOf(note("Imported memo").copy(folder = "Work"))
        )

        val merged = VaultMerge.merge(vault, archive, DuplicatePolicy.KEEP_BOTH).vault

        assertTrue(merged.noteFolders.any { it.name == "Work (imported)" })
        assertEquals("Work", merged.prophecies.single { it.title == "Local secret" }.folder)
        assertEquals(
            "Work (imported)",
            merged.prophecies.single { it.title == "Imported memo" }.folder
        )
        assertUniqueOnIndex(merged)
    }

    @Test
    fun `an incoming note's folder snaps onto the surviving record's spelling`() {
        val vault = MasterBackup(noteFolders = listOf(FolderEntity(name = "Work")))
        val archive = MasterBackup(prophecies = listOf(note("Memo").copy(folder = "work")))

        val merged = VaultMerge.merge(vault, archive, DuplicatePolicy.SKIP).vault
        assertEquals("Work", merged.prophecies.single().folder)
    }

    @Test
    fun `folders differing only in lock or passcode are conflicts`() {
        val vault = MasterBackup(noteFolders = listOf(FolderEntity(name = "Work")))
        val archive = MasterBackup(
            noteFolders = listOf(
                FolderEntity(name = "Work", isLocked = true, passcodeSalt = "s", passcodeHash = "h")
            )
        )

        val plan = VaultMerge.preview(vault, archive)
        assertEquals(0, plan.identical)
        assertEquals(1, plan.conflicting)

        val overwritten = VaultMerge.merge(vault, archive, DuplicatePolicy.OVERWRITE).vault
        assertTrue(overwritten.noteFolders.single().isLocked)
    }

    @Test
    fun `an absent note type and an explicit TEXT fingerprint identically`() {
        // Gson gives `type` null on Android and "TEXT" on the desktop's no-arg
        // constructor for the same pre-v8 archive; noteType() folds both to TEXT so
        // the two apps classify the record the same way.
        val vault = MasterBackup(prophecies = listOf(note("Ideas").copy(type = null)))
        val archive = MasterBackup(prophecies = listOf(note("Ideas").copy(type = Notes.TYPE_TEXT)))

        assertEquals(1, VaultMerge.preview(vault, archive).identical)
    }

    @Test
    fun `cash entries have no unique index, so a real duplicate survives`() {
        val day = todayBusinessDate()
        val entry = CashEntryEntity(
            entryDate = day, direction = CashBook.IN, slot = CashBook.SLOT_EVENING,
            amount = 500.0, particulars = "handover"
        )
        val vault = MasterBackup(cashBook = listOf(entry))
        val archive = MasterBackup(cashBook = listOf(entry, entry))

        val result = VaultMerge.merge(vault, archive, DuplicatePolicy.SKIP)
        assertEquals(1, result.plan.identical)
        assertEquals(1, result.plan.fresh)
        assertEquals(2, result.vault.cashBook.size)
    }

    // ── Bills ────────────────────────────────────────────────────────────────

    private fun bill(
        provider: String = "MSEB",
        type: String = Bills.TYPE_ELECTRICITY,
        amount: Double = 1240.0,
        dueDate: Long = 1_755_648_000_000,
        status: String = Bills.UNPAID,
        id: Long = 0L
    ) = BillEntity(
        id = id, billType = type, provider = provider, refNo = "K-4471",
        amount = amount, dueDate = dueDate, status = status,
        paidDate = if (status == Bills.PAID) dueDate else null, timestamp = 9L
    )

    @Test
    fun `identical bills on both sides merge to one`() {
        val result = VaultMerge.merge(
            MasterBackup(bills = listOf(bill(id = 1))),
            MasterBackup(bills = listOf(bill(id = 44))),
            DuplicatePolicy.SKIP
        )
        assertEquals(1, result.vault.bills.size)
    }

    @Test
    fun `bills have no unique index, so keep-both keeps both untouched`() {
        // Two SIMs on the same plan: same provider, amount and due date.
        val result = VaultMerge.merge(
            MasterBackup(bills = listOf(bill(id = 1, status = Bills.UNPAID))),
            MasterBackup(bills = listOf(bill(id = 2, status = Bills.PAID))),
            DuplicatePolicy.KEEP_BOTH
        )
        assertEquals(2, result.vault.bills.size)
        assertTrue(result.vault.bills.none { it.provider.contains(VaultMerge.IMPORT_MARK) })
    }

    @Test
    fun `a bills-only replace leaves the rest of the vault alone`() {
        val current = MasterBackup(
            logins = listOf(login("Gmail", "me", "pw")),
            bills = listOf(bill(provider = "Old Provider"))
        )
        val incoming = MasterBackup(bills = listOf(bill(provider = "Airtel", type = Bills.TYPE_WIFI)))
            .scopedTo(listOf(VaultSection.BILLS))
        val result = VaultMerge.apply(current, incoming, Mode.REPLACE, DuplicatePolicy.SKIP)
        assertEquals(1, result.vault.logins.size)
        assertEquals("Airtel", result.vault.bills.single().provider)
    }
}
