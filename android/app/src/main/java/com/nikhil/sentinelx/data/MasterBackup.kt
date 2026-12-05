package com.nikhil.sentinelx.data

/**
 * The `.sxv` payload schema.
 *
 * ⚠️ FIELD NAMES ARE THE WIRE FORMAT, mirrored in
 * `SentinelXDesktop/.../core/format/MasterBackup.kt`. Gson serialises by property name,
 * so renaming any property here silently breaks the desktop app: the field arrives
 * absent and is filled with a default, losing data with no error. Change both sides in
 * the same pair of commits.
 *
 * Lived in `viewmodel/VaultViewModel.kt` until the scoped-transfer work needed it from
 * `data/` too. It is a serialisation schema, not view state, and belongs here.
 */
data class MasterBackup(
    val logins: List<LoginEntity> = emptyList(),
    val artifacts: List<ArtifactEntity> = emptyList(),
    val chronicles: List<ChronicleEntity> = emptyList(),
    val prophecies: List<ProphecyEntity> = emptyList(),
    val ledger: List<TransactionEntity> = emptyList(),
    val accounts: List<AccountEntity> = emptyList(),
    /** Daily cash handover / balance sheet. Added in v7; absent from v6 archives. */
    val cashBook: List<CashEntryEntity> = emptyList(),
    /**
     * Bank transactions imported from statements. Additive like the notes-v8
     * fields — the archive version does NOT move: an old build drops the key,
     * a new build reads an old archive as an empty bank book.
     */
    val bankTxns: List<BankTxnEntity> = emptyList(),
    /**
     * Household bills — electricity, Wi-Fi, phone and the rest — with due dates,
     * paid tracking and the photographed bill. Additive like [bankTxns]: the
     * archive version does NOT move, old builds drop the key, and an old
     * archive reads as an empty bills book.
     */
    val bills: List<BillEntity> = emptyList(),
    /**
     * Note folders — colour, glyph, lock, passcode gate. Travels with the NOTES
     * section (a folder without its notes is a label; its notes without the folder
     * lose their lock). Absent from pre-v9 archives, in which case folders exist only
     * implicitly through the `folder` strings on the notes themselves, unlocked.
     */
    val noteFolders: List<FolderEntity> = emptyList(),
    /**
     * Which sections this archive claims to carry, as [VaultSection] constants.
     *
     * Null means "the whole vault" — what every archive written before v8 is, and what
     * a full export still writes. A *scoped* export ("just my logins") names only the
     * sections it holds, so a Replace import can clear those and leave the rest of the
     * vault alone. Without this a logins-only file would be indistinguishable from a
     * full backup that happens to have nothing else in it, and replacing from it would
     * wipe the ledger.
     *
     * Added in v8. A pre-v8 build reading a v8 scoped archive ignores this field and
     * treats it as a full backup, which is why scoped exports are named
     * `Sentinel_<Section>_*.sxv` — the mistake is at least visible before it is made.
     */
    val sections: List<String>? = null,
    val version: Int = 8,
    val timestamp: Long = System.currentTimeMillis()
)

/**
 * The units an import or export can be scoped to.
 *
 * Accounts and ledger rows are one section, not two: a transaction without its account
 * is an orphan, and a merge has to resolve both together to remap `accountId`.
 */
object VaultSection {
    const val LOGINS = "LOGINS"
    const val CARDS = "CARDS"
    const val NOTES = "NOTES"
    const val CHRONICLES = "CHRONICLES"
    const val LEDGER = "LEDGER"
    const val CASHBOOK = "CASHBOOK"
    const val BANK = "BANK"
    const val BILLS = "BILLS"

    val ALL = listOf(LOGINS, CARDS, NOTES, CHRONICLES, LEDGER, CASHBOOK, BANK, BILLS)

    fun label(section: String): String = when (section) {
        LOGINS -> "Logins"
        CARDS -> "Cards & Documents"
        NOTES -> "Notes"
        CHRONICLES -> "Chronicles"
        LEDGER -> "Ledger & Accounts"
        CASHBOOK -> "Cash Book"
        BANK -> "Bank Book"
        BILLS -> "Bills"
        else -> section
    }

    /** Filename stem for a scoped archive, e.g. `Sentinel_Logins_1699…sxv`. */
    fun fileStem(section: String?): String =
        section?.lowercase()?.replaceFirstChar { it.uppercase() } ?: "Migration"
}

/** What this archive actually carries. Absent (pre-v8) means the whole vault. */
fun MasterBackup.carriedSections(): List<String> =
    sections?.takeIf { it.isNotEmpty() } ?: VaultSection.ALL

/** How many records this archive holds in [section]. */
fun MasterBackup.countIn(section: String): Int = when (section) {
    VaultSection.LOGINS -> logins.size
    VaultSection.CARDS -> artifacts.size
    // Folders count with their notes, the way accounts count with their ledger rows:
    // one section, arriving together.
    VaultSection.NOTES -> prophecies.size + noteFolders.size
    VaultSection.CHRONICLES -> chronicles.size
    VaultSection.LEDGER -> ledger.size + accounts.size
    VaultSection.CASHBOOK -> cashBook.size
    VaultSection.BANK -> bankTxns.size
    VaultSection.BILLS -> bills.size
    else -> 0
}

/**
 * A copy holding only [wanted], tagged with what it carries — the shape a scoped export
 * writes. A full-vault export stays untagged so older builds keep reading it.
 */
fun MasterBackup.scopedTo(wanted: Collection<String>): MasterBackup {
    val keep = wanted.toSet()
    return MasterBackup(
        logins = if (VaultSection.LOGINS in keep) logins else emptyList(),
        artifacts = if (VaultSection.CARDS in keep) artifacts else emptyList(),
        chronicles = if (VaultSection.CHRONICLES in keep) chronicles else emptyList(),
        prophecies = if (VaultSection.NOTES in keep) prophecies else emptyList(),
        ledger = if (VaultSection.LEDGER in keep) ledger else emptyList(),
        accounts = if (VaultSection.LEDGER in keep) accounts else emptyList(),
        cashBook = if (VaultSection.CASHBOOK in keep) cashBook else emptyList(),
        bankTxns = if (VaultSection.BANK in keep) bankTxns else emptyList(),
        bills = if (VaultSection.BILLS in keep) bills else emptyList(),
        noteFolders = if (VaultSection.NOTES in keep) noteFolders else emptyList(),
        sections = if (keep.containsAll(VaultSection.ALL)) null
        else VaultSection.ALL.filter { it in keep }
    )
}

/**
 * Every image filename this backup references.
 *
 * Used to decide what a scoped export packs. `BackupManager.createZipBackup` otherwise
 * zips the whole image folder blindly, which is right for a full backup and wrong for a
 * scoped one — a Notes-only archive would quietly ship photographs of your ID cards.
 */
fun MasterBackup.referencedImages(): Set<String> = buildSet {
    artifacts.forEach { artifact ->
        artifact.frontImageUri?.takeIf { it.isNotBlank() }?.let { add(it) }
        artifact.backImageUri?.takeIf { it.isNotBlank() }?.let { add(it) }
    }
    chronicles.forEach { chronicle ->
        chronicle.frontImageUri?.takeIf { it.isNotBlank() }?.let { add(it) }
        // Chronicle pages are pipe-separated; bills and slips are comma-separated.
        // Two conventions is one too many, but both are on disk in real vaults.
        addAll(chronicle.pages.split("|").filter { it.isNotBlank() })
    }
    ledger.forEach { tx ->
        addAll(tx.billImageUris?.split(",")?.filter { it.isNotBlank() }.orEmpty())
    }
    cashBook.forEach { addAll(it.slipFilenames()) }
    bills.forEach { addAll(it.billFilenames()) }
}
