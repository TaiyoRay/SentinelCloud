package com.nikhil.sentinelx.viewmodel

import com.nikhil.sentinelx.cloud.CloudItems
import com.nikhil.sentinelx.cloud.PhoneCloud
import android.app.Application
import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.withTransaction
import com.google.gson.Gson
import com.nikhil.sentinelx.data.*
import com.nikhil.sentinelx.util.BackupManager
import com.nikhil.sentinelx.util.SentinelSecurity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// MasterBackup moved to data/MasterBackup.kt when scoped transfers needed it outside
// the ViewModel. It arrives here through the `com.nikhil.sentinelx.data.*` import.

/**
 * An archive that has been read and decrypted but not yet written anywhere.
 *
 * Import is two steps now: unseal the file and work out what it would do, then let the
 * user choose how it lands. Nothing touches the database until [VaultViewModel.commitImport],
 * and the archive's images sit in staging until the transaction commits — so cancelling
 * leaves no trace, which is the whole reason the parsed archive is held in memory
 * rather than applied on the spot.
 */
data class PendingImport(
    val archive: MasterBackup,
    val plan: VaultMerge.Plan,
    /** Null when the whole vault is in play, otherwise the one section being imported. */
    val scope: String?,
    val stagingDir: java.io.File?,
    val imagesInArchive: Int
) {
    /** Sections the archive carries, after any scoping the caller applied. */
    val carried: List<String> get() = archive.carriedSections()

    val isEmpty: Boolean get() = carried.sumOf { archive.countIn(it) } == 0
}

class VaultViewModel(application: Application) : AndroidViewModel(application) {

    private val db          = SentinelDatabase.getDatabase(application)
    private val loginDao    = db.loginDao()
    private val artifactDao = db.artifactDao()
    private val chronicleDao = db.chronicleDao()
    private val prophecyDao  = db.prophecyDao()
    private val ledgerDao    = db.ledgerDao()
    private val accountDao   = db.accountDao()
    private val cashBookDao  = db.cashBookDao()
    private val folderDao    = db.folderDao()
    private val bankTxnDao   = db.bankTxnDao()
    private val billDao      = db.billDao()

    /** Sentinel Cloud: the account and the background sync (one per process). */
    val cloud = PhoneCloud.get(application)

    // ── UI VIEW STATE ────────────────────────────────────────────────────────
    var isAccountListView by mutableStateOf(false)

    // ── LOCK STATE ───────────────────────────────────────────────────────────
    // Starts sealed, set false only by a successful biometric prompt, and set
    // back to true whenever the process goes to background (see MainActivity).
    // SentinelNavGraph watches this and returns to the Seal screen.
    private var lockedState by mutableStateOf(true)
    var isLocked: Boolean
        get() = lockedState
        set(value) {
            // Sealing the vault revokes every per-note and per-folder unlock too —
            // backgrounding the app and handing it over must not leave anything
            // sealed still readable.
            if (value) {
                unlockedNoteIds = emptySet()
                unlockedFolders = emptySet()
                // And any half-confirmed import dies with the session. The confirm
                // sheet renders above the NavHost whenever pendingImport is set, so
                // leaving it would float a live "Replace vault" button OVER the Seal
                // — a destructive commit reachable without re-authenticating.
                pendingImport?.stagingDir?.let { BackupManager.discardStagedImages(it) }
                pendingImport = null
                // Gone to the UPI app: ask how it went once the vault is open again.
                leavingToPay?.let { paymentCheck = it }
                leavingToPay = null
            }
            lockedState = value
            // Sentinel Cloud syncs only while the vault is open.
            if (value) cloud.onLocked() else cloud.onUnlocked()
        }

    /**
     * Locked notes the user has already passed biometrics for this session. A set of
     * ids rather than a boolean so unlocking one note does not open the rest.
     */
    var unlockedNoteIds by mutableStateOf<Set<Int>>(emptySet())
        private set

    fun markNoteUnlocked(id: Int) { unlockedNoteIds = unlockedNoteIds + id }

    /** Locked folders opened this session, keyed by [folderKey]. Cleared on re-seal. */
    var unlockedFolders by mutableStateOf<Set<String>>(emptySet())
        private set

    fun markFolderUnlocked(name: String) {
        folderKey(name)?.let { unlockedFolders = unlockedFolders + it }
    }

    fun isFolderUnlocked(folder: FolderEntity): Boolean =
        !folder.isLocked || folderKey(folder.name) in unlockedFolders

    // ── SELECTION STATE ──────────────────────────────────────────────────────
    var selectedLoginForEdit       by mutableStateOf<LoginEntity?>(null)
    var selectedArtifactForEdit    by mutableStateOf<ArtifactEntity?>(null)
    var selectedChronicleForEdit   by mutableStateOf<ChronicleEntity?>(null)
    var activeChronicle            by mutableStateOf<ChronicleEntity?>(null)
    var selectedProphecyForEdit    by mutableStateOf<ProphecyEntity?>(null)
    /** Folder a brand-new note should land in — set when "+" is pressed inside a folder. */
    var prefillNoteFolder          by mutableStateOf<String?>(null)
    var selectedTransactionForEdit by mutableStateOf<TransactionEntity?>(null)
    var prefillSiteName            by mutableStateOf<String?>(null)
    var activeAccountId            by mutableStateOf<Long?>(null)
    var selectedAccountForEdit     by mutableStateOf<AccountEntity?>(null)

    // ── LEDGER FILTER STATE ──────────────────────────────────────────────────
    var filterQuery     by mutableStateOf("")
    var filterType      by mutableStateOf<Boolean?>(null)
    var filterMinAmount by mutableStateOf<Double?>(null)
    var filterMaxAmount by mutableStateOf<Double?>(null)
    var filterStartDate by mutableStateOf<Long?>(null)
    var filterEndDate   by mutableStateOf<Long?>(null)

    // ── SELECTION HELPERS ────────────────────────────────────────────────────
    fun selectLogin(login: LoginEntity?)               { selectedLoginForEdit = login }
    fun selectArtifact(artifact: ArtifactEntity?)      { selectedArtifactForEdit = artifact }
    fun selectChronicleForEdit(c: ChronicleEntity?)    { selectedChronicleForEdit = c }
    fun selectProphecy(prophecy: ProphecyEntity?)      { selectedProphecyForEdit = prophecy }
    fun selectTransaction(tx: TransactionEntity?)      { selectedTransactionForEdit = tx }
    fun selectActiveChronicle(c: ChronicleEntity?)     { activeChronicle = c }
    fun selectAccount(account: AccountEntity?)         { selectedAccountForEdit = account }

    // ── DATA STREAMS ─────────────────────────────────────────────────────────

    val allAccounts: StateFlow<List<AccountEntity>> = accountDao.getAllAccounts()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // combine rather than mapLatest-over-.value: the old shape sampled allAccounts
    // once when the id changed, so an account list that finished loading *after* the
    // selection left the header blank until the id changed again.
    val activeAccount: StateFlow<AccountEntity?> = combine(
        allAccounts,
        snapshotFlow { activeAccountId }
    ) { accounts, id -> accounts.find { it.id == id } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    private val allLoginsStream: StateFlow<List<LoginEntity>> = loginDao.getAllLogins()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val groupedLogins: StateFlow<Map<String, List<LoginEntity>>> = allLoginsStream
        .map { list -> list.groupBy { it.siteName } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    val existingSiteNames: StateFlow<List<String>> = allLoginsStream
        .map { list -> list.map { it.siteName }.distinct().sorted() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** How many logins are sealed — the dashboard's Logins tile. */
    val loginCount: StateFlow<Int> = allLoginsStream.map { it.size }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    /** Income minus expense across every account — the dashboard's Ledger tile. */
    val vaultNet: StateFlow<Double> = ledgerDao.getTransactionsForAllAccounts()
        .map { txs -> txs.sumOf { if (it.isIncoming) it.amount else -it.amount } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0.0)

    val allArtifacts: StateFlow<List<ArtifactEntity>> = artifactDao.getAllArtifacts()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allChronicles: StateFlow<List<ChronicleEntity>> = chronicleDao.getAllChronicles()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allProphecies: StateFlow<List<ProphecyEntity>> = prophecyDao.getAllProphecies()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allFolders: StateFlow<List<FolderEntity>> = folderDao.getAllFolders()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // ── CASH BOOK / BANK BOOK ────────────────────────────────────────────────
    // The screens moved to the standalone app (see data/Handoff.kt). The tables and
    // these flows stay: the dashboard's hand-off tile counts them, full backups still
    // carry them, and import still restores them.

    val allCashEntries: StateFlow<List<CashEntryEntity>> = cashBookDao.getAllEntries()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val allBankTxns: StateFlow<List<BankTxnEntity>> = bankTxnDao.getAllTxns()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // ── BILLS ────────────────────────────────────────────────────────────────

    val allBills: StateFlow<List<BillEntity>> = billDao.getAllBills()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** The bill open in the forge, or left half-written when the vault sealed itself. */
    var billForm by mutableStateOf<BillForm?>(null)

    fun upsertBill(bill: BillEntity, onDone: () -> Unit = {}) {
        viewModelScope.launch {
            if (bill.id == 0L) billDao.insertBill(bill) else billDao.updateBill(bill)
            onDone()
        }
    }

    fun deleteBill(bill: BillEntity) {
        viewModelScope.launch { billDao.deleteBill(bill) }
    }

    /** Flip paid/unpaid in place — the row's one-tap action. */
    fun setBillPaid(bill: BillEntity, paid: Boolean) {
        viewModelScope.launch {
            billDao.updateBill(
                bill.copy(
                    status = if (paid) Bills.PAID else Bills.UNPAID,
                    paidDate = when {
                        !paid -> null
                        bill.isPaid() -> bill.paidDate   // already paid: keep the original date
                        else -> todayBusinessDate()
                    }
                )
            )
        }
    }

    /** Reads a UPI ID off a QR photo into [form], which outlives the screen that asked. */
    fun readUpiQr(context: Context, photo: android.net.Uri, form: BillForm, onDone: (Boolean) -> Unit) {
        viewModelScope.launch {
            val text = withContext(Dispatchers.IO) { com.nikhil.sentinelx.util.UpiApps.readQr(context, photo) }
            onDone(text != null && form.takeUpi(text))
        }
    }

    // ── PAYING A BILL ────────────────────────────────────────────────────────
    // The payment happens in the UPI app. Leaving for it seals the vault, so the
    // question "did it go through?" waits here and is asked once the user is back in.

    class PaymentCheck(
        val billId: Long, val title: String, val amount: Double, val app: String,
        /** Went to set up AutoPay rather than to pay. */
        val autopay: Boolean, val outcome: UpiOutcome = UpiOutcome.UNKNOWN
    )

    private var leavingToPay: PaymentCheck? = null
    var paymentCheck by mutableStateOf<PaymentCheck?>(null)
        private set

    fun leavingFor(bill: BillEntity, app: String, autopay: Boolean) {
        leavingToPay = PaymentCheck(bill.id, bill.provider.ifBlank { Bills.label(bill.billType) }, bill.amount, app, autopay)
    }

    /** The UPI app closed and said something, or nothing. */
    fun onUpiResponse(response: String?) {
        val check = leavingToPay ?: paymentCheck ?: return
        leavingToPay = null
        paymentCheck = PaymentCheck(check.billId, check.title, check.amount, check.app, check.autopay, upiOutcome(response))
    }

    /** The user's answer. Only this marks the bill; what the UPI app said never does. */
    fun answerPaymentCheck(yes: Boolean) {
        val check = paymentCheck ?: return
        paymentCheck = null
        if (!yes) return
        viewModelScope.launch {
            val bill = withContext(Dispatchers.IO) { billDao.getAllBillsSync() }.firstOrNull { it.id == check.billId } ?: return@launch
            if (check.autopay) setAutopay(bill, check.app) else setBillPaid(bill, true)
        }
    }

    /** Remembers that AutoPay is on in [app], or off with null. Nothing is set up or cancelled by this. */
    fun setAutopay(bill: BillEntity, app: String?) {
        val d = bill.detailMap()
        val next = if (app != null) d + mapOf(BillKeys.AUTOPAY to BillKeys.ON, BillKeys.AUTOPAY_APP to app)
        else d - setOf(BillKeys.AUTOPAY, BillKeys.AUTOPAY_APP, BillKeys.AUTOPAY_LIMIT)
        viewModelScope.launch { billDao.updateBill(bill.copy(details = encodeBillDetails(next))) }
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val allTransactions: StateFlow<List<TransactionEntity>> = snapshotFlow { activeAccountId }
        .flatMapLatest { id ->
            if (id != null) ledgerDao.getTransactionsForAccount(id) else flowOf(emptyList())
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val filteredTransactions: StateFlow<List<TransactionEntity>> = combine(
        allTransactions,
        snapshotFlow { filterQuery },
        snapshotFlow { filterType },
        snapshotFlow { filterMinAmount },
        snapshotFlow { filterMaxAmount },
        snapshotFlow { filterStartDate },
        snapshotFlow { filterEndDate }
    ) { params: Array<Any?> ->
        val list  = params[0] as List<TransactionEntity>
        val query = params[1] as String
        val type  = params[2] as? Boolean
        val min   = params[3] as? Double
        val max   = params[4] as? Double
        val start = params[5] as? Long
        val end   = params[6] as? Long

        list.filter { tx ->
            tx.title.contains(query, ignoreCase = true) &&
                    (type == null || tx.isIncoming == type) &&
                    (min == null || tx.amount >= min) &&
                    (max == null || tx.amount <= max) &&
                    (start == null || tx.timestamp >= start) &&
                    (end == null || tx.timestamp <= end)
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val netBalance: StateFlow<Double> = snapshotFlow { activeAccountId }
        .flatMapLatest { id ->
            if (id != null) ledgerDao.getNetBalanceForAccount(id).map { it ?: 0.0 }
            else flowOf(0.0)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0.0)

    // Filters out ghost transactions from deleted accounts
    val globalNetBalance: StateFlow<Double> = combine(
        ledgerDao.getTransactionsForAllAccounts(),
        accountDao.getAllAccounts()
    ) { transactions, accounts ->
        val validIds = accounts.map { it.id }.toSet()
        transactions
            .filter { it.accountId in validIds }
            .sumOf { if (it.isIncoming) it.amount else -it.amount }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0.0)

    // ── BACKUP: EXPORT ────────────────────────────────────────────────────────

    /**
     * The section a pending transfer applies to, or null for the whole vault.
     *
     * Set by whichever screen started it, read back when the file picker returns. The
     * SAF launchers live in MainActivity and their callbacks carry nothing but a Uri,
     * so the scope has to be parked somewhere both sides can see — the same reason
     * `activeAccountId` lives here.
     */
    var transferScope by mutableStateOf<String?>(null)

    /** A decrypted archive awaiting the user's choice of how to land it. */
    var pendingImport by mutableStateOf<PendingImport?>(null)
        private set

    fun exportZipBackup(
        context: Context,
        backupUri: Uri,
        password: String?,
        sections: Collection<String> = VaultSection.ALL,
        onSuccess: () -> Unit,
        onError: (String) -> Unit
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                // Always fetch fresh from DB — never rely on in-memory .value snapshots
                val master = MasterBackup(
                    logins     = loginDao.getAllLoginsSync(),
                    artifacts  = artifactDao.getAllArtifactsSync(),
                    chronicles = chronicleDao.getAllChroniclesSync(),
                    prophecies = prophecyDao.getAllPropheciesSync(),
                    ledger     = ledgerDao.getAllTransactionsSync(),
                    accounts   = accountDao.getAllAccountsSync(),
                    cashBook   = cashBookDao.getAllEntriesSync(),
                    bankTxns   = bankTxnDao.getAllTxnsSync(),
                    bills      = billDao.getAllBillsSync(),
                    noteFolders = folderDao.getAllFoldersSync()
                ).scopedTo(sections)

                // A full export still zips the whole image folder, which is deliberate:
                // it catches blobs no record points at any more. A scoped export packs
                // only what its own records reference, so exporting Notes cannot ship
                // the photographs of your ID cards along with them.
                val imageFilter =
                    if (master.sections == null) null else master.referencedImages()

                val clearJson = Gson().toJson(master)
                val encryptedJson = if (password != null)
                    SentinelSecurity.encryptWithPassword(clearJson, password.toCharArray())
                else
                    SentinelSecurity.encrypt(clearJson)

                val success =
                    BackupManager.createZipBackup(context, encryptedJson, backupUri, imageFilter)
                withContext(Dispatchers.Main) {
                    if (success) onSuccess() else onError("Failed to pack the vault.")
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { onError("Export failed: ${e.message}") }
            }
        }
    }

    // ── BACKUP: RESTORE ───────────────────────────────────────────────────────

    /**
     * Unseals an archive and works out what importing it would do — without writing
     * anything.
     *
     * The result lands in [pendingImport] for the confirmation sheet to render. This
     * used to go straight to a wholesale replace behind a single "Overwrite Vault?"
     * prompt, which meant carrying an archive between two machines that were both in
     * use destroyed whichever side you imported into. Nothing is committed until
     * [commitImport]; [cancelImport] backs out cleanly.
     */
    fun beginImport(
        context: Context,
        backupUri: Uri,
        password: String?,
        onError: (String) -> Unit
    ) {
        val scope = transferScope
        viewModelScope.launch(Dispatchers.IO) {
            var staging: java.io.File? = null
            try {
                val payload = BackupManager.restoreFromZip(context, backupUri)
                    ?: return@launch withContext(Dispatchers.Main) {
                        onError("Corrupted or unreadable backup file.")
                    }
                staging = payload.stagingDir

                val clearJson = try {
                    if (password != null)
                        SentinelSecurity.decryptWithPassword(payload.encryptedJson, password.toCharArray())
                    else
                        SentinelSecurity.decrypt(payload.encryptedJson)
                } catch (e: Exception) {
                    // Archive images are still only in staging — the live vault is untouched.
                    BackupManager.discardStagedImages(payload.stagingDir)
                    return@launch withContext(Dispatchers.Main) {
                        onError(if (password != null) "Wrong password." else "Hardware seal mismatch — backup was made on a different device. Use Migration Restore.")
                    }
                }

                val parsed = try {
                    Gson().fromJson(clearJson, MasterBackup::class.java)
                } catch (e: Exception) {
                    BackupManager.discardStagedImages(payload.stagingDir)
                    return@launch withContext(Dispatchers.Main) {
                        onError("Backup data is corrupt or unreadable.")
                    }
                }

                // A screen's import only ever considers that screen's records, whatever
                // else the file happens to hold.
                val archive = if (scope == null) parsed else parsed.scopedTo(CashBankHandoff.sectionsOf(scope))
                val plan = VaultMerge.preview(currentVault(), archive)

                withContext(Dispatchers.Main) {
                    pendingImport = PendingImport(
                        archive = archive,
                        plan = plan,
                        scope = scope,
                        stagingDir = payload.stagingDir,
                        imagesInArchive = payload.stagingDir?.listFiles()?.size ?: 0
                    )
                }
            } catch (e: Exception) {
                staging?.let { BackupManager.discardStagedImages(it) }
                withContext(Dispatchers.Main) { onError("Restore failed: ${e.message}") }
            }
        }
    }

    /** Drops a previewed archive and the images it staged. Nothing was written. */
    fun cancelImport() {
        pendingImport?.stagingDir?.let { BackupManager.discardStagedImages(it) }
        pendingImport = null
        transferScope = null
    }

    /** Writes a previewed archive under [mode] and [policy]. */
    fun commitImport(
        context: Context,
        mode: VaultMerge.Mode,
        policy: VaultMerge.DuplicatePolicy,
        onSuccess: () -> Unit,
        onError: (String) -> Unit
    ) {
        val waiting = pendingImport ?: return onError("Nothing to import.")
        pendingImport = null
        transferScope = null

        viewModelScope.launch(Dispatchers.IO) {
            performImport(
                archive = waiting.archive,
                mode = mode,
                policy = policy,
                onSuccess = onSuccess,
                onError = onError,
                afterCommit = {
                    // Promotion failing halfway (disk full) must surface: the DB
                    // already references the images, and a success toast over
                    // missing blobs is the lie the staging design exists to avoid.
                    val promoted = waiting.stagingDir
                        ?.let { BackupManager.commitStagedImages(context, it) } ?: true
                    if (!promoted) throw java.io.IOException(
                        "Records imported, but some images could not be copied in — free up storage and re-import."
                    )
                },
                onFailureCleanup = {
                    waiting.stagingDir?.let { BackupManager.discardStagedImages(it) }
                }
            )
        }
    }

    /** Everything currently in the database, in wire-format shape. */
    private fun currentVault() = MasterBackup(
        logins     = loginDao.getAllLoginsSync(),
        artifacts  = artifactDao.getAllArtifactsSync(),
        chronicles = chronicleDao.getAllChroniclesSync(),
        prophecies = prophecyDao.getAllPropheciesSync(),
        ledger     = ledgerDao.getAllTransactionsSync(),
        accounts   = accountDao.getAllAccountsSync(),
        cashBook   = cashBookDao.getAllEntriesSync(),
        bankTxns   = bankTxnDao.getAllTxnsSync(),
        bills      = billDao.getAllBillsSync(),
        noteFolders = folderDao.getAllFoldersSync()
    )

    // ── IMPORT ENGINE ─────────────────────────────────────────────────────────
    //
    //  Long-standing properties, kept:
    //
    //  · No runBlocking. accountDao.insertAccountSync() is non-suspend and is called
    //    directly inside runInTransaction, which is also non-suspend. No deadlock.
    //  · onError is called if the transaction throws. It used to only log, so a
    //    half-failed restore still showed a success toast.
    //  · Images are promoted out of staging only after the transaction commits, so the
    //    image folder and the database can never disagree.
    //
    //  What changed: the write is now driven by [VaultMerge], which decides the final
    //  contents *before* anything is deleted. The clear-then-insert shape is unchanged
    //  and is what keeps the write atomic — but Merge hands it a list that already
    //  contains the records being kept, so "clear" no longer means "lose".
    //
    //  Only the sections the archive carries are touched. A logins-only archive never
    //  clears the ledger, which is what makes per-screen import safe.

    private suspend fun performImport(
        archive: MasterBackup,
        mode: VaultMerge.Mode,
        policy: VaultMerge.DuplicatePolicy,
        onSuccess: () -> Unit,
        onError: (String) -> Unit,
        // Runs on the IO dispatcher immediately after the transaction commits and
        // before onSuccess reaches the main thread. Image promotion goes here —
        // running it inside onSuccess would put file I/O on the main thread.
        afterCommit: () -> Unit = {},
        onFailureCleanup: () -> Unit = {}
    ) {
        withContext(Dispatchers.IO) {
            try {
                val touched = archive.carriedSections().toSet()

                db.runInTransaction {
                    // Resolved inside the transaction so the reads that feed the merge
                    // and the writes that follow see one consistent snapshot.
                    // Sentinel Cloud: imports only ever merge (a Replace would delete the
                    // account's records on every device), and a record that stands in for
                    // one already here keeps its sync uid — an edit, not delete-and-add.
                    require(mode == VaultMerge.Mode.MERGE) { "Imports into Sentinel Cloud always merge." }
                    val before = currentVault()
                    val merged = CloudItems.carryUids(before, VaultMerge.apply(before, archive, mode, policy).vault)

                    if (VaultSection.LOGINS in touched) {
                        loginDao.deleteAllSync()
                        loginDao.importLoginsSync(merged.logins.map { it.copy(id = 0) })
                    }
                    if (VaultSection.CARDS in touched) {
                        artifactDao.deleteAllSync()
                        artifactDao.importArtifactsSync(merged.artifacts.map { it.copy(id = 0) })
                    }
                    if (VaultSection.CHRONICLES in touched) {
                        chronicleDao.deleteAllSync()
                        chronicleDao.importChroniclesSync(merged.chronicles.map { it.copy(id = 0) })
                    }
                    if (VaultSection.NOTES in touched) {
                        prophecyDao.deleteAllSync()
                        folderDao.deleteAllSync()
                        prophecyDao.importPropheciesSync(merged.prophecies.map { it.copy(id = 0) })
                        // No id remapping: the note→folder join is the *name*, which
                        // is exactly why folders were modelled that way.
                        folderDao.importFoldersSync(merged.noteFolders.map { it.copy(id = 0) })
                    }
                    if (VaultSection.CASHBOOK in touched) {
                        // No ID remapping: `book` is a name, not a foreign key. That was
                        // the point of modelling it that way — the cash book carries no
                        // reference that Room's reassigned primary keys could invalidate.
                        cashBookDao.deleteAllSync()
                        cashBookDao.importCashEntriesSync(merged.cashBook.map { it.copy(id = 0) })
                    }
                    if (VaultSection.BANK in touched) {
                        // Same shape as the cash book: `book` is a name, and the merge
                        // engine already guaranteed (book, fingerprint) uniqueness, so
                        // REPLACE has nothing to silently eat.
                        bankTxnDao.deleteAllSync()
                        bankTxnDao.importTxnsSync(merged.bankTxns.map { it.copy(id = 0) })
                    }
                    if (VaultSection.BILLS in touched) {
                        // The cash book's shape: no foreign keys, no unique index,
                        // the merged list is final.
                        billDao.deleteAllSync()
                        billDao.importBillsSync(merged.bills.map { it.copy(id = 0) })
                    }
                    if (VaultSection.LEDGER in touched) {
                        // Ledger before accounts: the rows depend on the accounts.
                        ledgerDao.deleteAllSync()
                        accountDao.deleteAllSync()

                        // Room hands out fresh primary keys on insert, so the merged
                        // vault's internally-consistent account ids have to be
                        // translated once more into whatever the database assigns.
                        val idMapping = mutableMapOf<Long, Long>()
                        merged.accounts.forEach { account ->
                            idMapping[account.id] = accountDao.insertAccountSync(account.copy(id = 0))
                        }
                        ledgerDao.importTransactionsSync(
                            merged.ledger.map { tx ->
                                tx.copy(id = 0, accountId = idMapping[tx.accountId] ?: 0L)
                            }
                        )
                    }
                }

                // Transaction committed — safe to promote the staged images. Still on IO.
                afterCommit()

                withContext(Dispatchers.Main) { onSuccess() }

            } catch (e: Exception) {
                Log.e("SENTINEL_X", "Import failed", e)
                // Room rolls the transaction back, so the vault is unchanged; drop the
                // staged images too rather than leaving them orphaned on disk.
                onFailureCleanup()
                withContext(Dispatchers.Main) {
                    onError("Import failed — your vault was left unchanged. (${e.message ?: "Unknown error"})")
                }
            }
        }
    }

    // ── CRUD OPERATIONS ───────────────────────────────────────────────────────

    fun addAccount(name: String, color: String, sigil: String) {
        viewModelScope.launch {
            accountDao.insertAccount(AccountEntity(name = name, colorHex = color, sigilType = sigil))
        }
    }

    fun updateAccount(account: AccountEntity) {
        viewModelScope.launch { accountDao.updateAccount(account) }
    }

    fun deleteAccount(account: AccountEntity) {
        viewModelScope.launch { accountDao.deleteAccount(account) }
    }

    fun addLogin(site: String, user: String, pass: String, isOtpOnly: Boolean = false) {
        viewModelScope.launch {
            loginDao.insertLogin(
                LoginEntity(
                    siteName = site.trim().toVaultTitle(),
                    username = user,
                    password = pass,
                    isOtpOnly = isOtpOnly
                )
            )
        }
    }

    fun updateLogin(login: LoginEntity) {
        viewModelScope.launch {
            loginDao.updateLogin(login.copy(siteName = login.siteName.trim().toVaultTitle()))
        }
    }

    fun deleteLogin(login: LoginEntity)         { viewModelScope.launch { loginDao.deleteLogin(login) } }
    fun addArtifact(artifact: ArtifactEntity)   { viewModelScope.launch { artifactDao.insertArtifact(artifact) } }
    fun deleteArtifact(artifact: ArtifactEntity){ viewModelScope.launch { artifactDao.deleteArtifact(artifact) } }
    fun addChronicle(c: ChronicleEntity)        { viewModelScope.launch { chronicleDao.insertChronicle(c) } }
    fun deleteChronicle(c: ChronicleEntity)     { viewModelScope.launch { chronicleDao.deleteChronicle(c) } }

    /**
     * Saves the note the Forge built, new or edited. The Forge blocks a title that is
     * already used in the same folder — see [FolderTree.noteKey].
     *
     * The folder name is *snapped* onto an existing folder's exact spelling when it
     * matches one case-insensitively, so hand-typing "work" cannot fork a second
     * folder beside "Work".
     */
    fun saveProphecy(prophecy: ProphecyEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            val snapped = FolderTree.snap(
                prophecy.folder, folderDao.getAllFoldersSync(), prophecyDao.getAllPropheciesSync()
            )
            prophecyDao.insertProphecy(
                prophecy.copy(
                    title = prophecy.title.trim(),
                    folder = snapped,
                    timestamp = System.currentTimeMillis()
                )
            )
        }
    }

    // ── NOTE FOLDERS ─────────────────────────────────────────────────────────

    /** Creates or restyles a folder. Renames go through [renameFolder], never here. */
    fun saveFolder(folder: FolderEntity) {
        viewModelScope.launch {
            if (folder.id == 0) folderDao.insertFolder(folder.copy(name = folder.name.trim()))
            else folderDao.updateFolder(folder)
        }
    }

    /**
     * Renames a folder to the full path [newName] — which is also how it moves into
     * another folder. Everything inside goes with it. An id of 0 is a folder that existed
     * only through its notes; renaming it creates the record.
     */
    fun renameFolder(folder: FolderEntity, newName: String) =
        moveFolders { records, notes -> FolderTree.rename(folder, newName, records, notes) }

    /** Removes the folder only: its notes and sub-folders move up one level. */
    fun deleteFolder(folder: FolderEntity) =
        moveFolders { records, notes -> FolderTree.dissolve(folder, records, notes) }

    /**
     * Records and notes in one transaction — the join is the name, so a half-applied
     * change would silently unfile (and unlock) the notes.
     */
    private fun moveFolders(plan: (List<FolderEntity>, List<ProphecyEntity>) -> FolderTree.Change) {
        viewModelScope.launch {
            // The unlock travels too, and goes first: once the new names are on screen
            // without it, the folder you are inside re-seals under your feet.
            unlockedFolders = withContext(Dispatchers.IO) {
                plan(folderDao.getAllFoldersSync(), prophecyDao.getAllPropheciesSync())
            }.carry(unlockedFolders)
            db.withTransaction {
                val change = plan(folderDao.getAllFoldersSync(), prophecyDao.getAllPropheciesSync())
                // Out first, then in: names are unique, and one folder's new name can be
                // another's old one.
                (change.dropped + change.records).forEach { folderDao.deleteFolder(it) }
                change.records.forEach { folderDao.insertFolder(it) }
                prophecyDao.updateProphecies(change.notes)
            }
        }
    }

    /**
     * Locks or unlocks a folder, creating the record if it only existed implicitly.
     *
     * [passcode] non-blank sets a fresh cross-device passcode; null keeps whatever
     * the folder already carries (so re-sealing does not silently drop a passcode);
     * unlocking always clears it — a passcode on an open folder guards nothing.
     */
    fun setFolderLock(folder: FolderEntity, locked: Boolean, passcode: String?) {
        viewModelScope.launch {
            val updated = when {
                !locked -> folder.copy(isLocked = false, passcodeHash = null, passcodeSalt = null)
                passcode.isNullOrEmpty() -> folder.copy(isLocked = true)
                else -> {
                    val salt = newFolderSalt()
                    folder.copy(
                        isLocked = true,
                        passcodeSalt = salt,
                        passcodeHash = hashFolderPasscode(salt, passcode)
                    )
                }
            }
            if (updated.id == 0) folderDao.insertFolder(updated) else folderDao.updateFolder(updated)
            if (!locked) markFolderUnlocked(folder.name)
        }
    }

    // ── BULK NOTE ACTIONS ────────────────────────────────────────────────────
    // One statement or one transaction each, so a selection of forty notes moves or goes
    // to the Crypt atomically instead of one at a time.

    /** Null unfiles. A title already used in the target folder is numbered there. */
    fun bulkMoveToFolder(ids: Collection<Int>, folderName: String?) {
        if (ids.isEmpty()) return
        viewModelScope.launch {
            db.withTransaction {
                prophecyDao.updateProphecies(
                    FolderTree.moveNotes(
                        ids, folderName, folderDao.getAllFoldersSync(), prophecyDao.getAllPropheciesSync()
                    )
                )
            }
        }
    }

    fun bulkArchive(ids: Collection<Int>) {
        if (ids.isEmpty()) return
        viewModelScope.launch { prophecyDao.archiveNotes(ids.toList()) }
    }

    fun bulkUnarchive(ids: Collection<Int>) {
        if (ids.isEmpty()) return
        viewModelScope.launch { prophecyDao.unarchiveNotes(ids.toList()) }
    }

    fun bulkPin(ids: Collection<Int>, pinned: Boolean) {
        if (ids.isEmpty()) return
        viewModelScope.launch { prophecyDao.pinNotes(ids.toList(), pinned) }
    }

    fun bulkDelete(ids: Collection<Int>) {
        if (ids.isEmpty()) return
        viewModelScope.launch { prophecyDao.deleteNotes(ids.toList()) }
    }

    fun deleteProphecy(prophecy: ProphecyEntity) { viewModelScope.launch { prophecyDao.deleteProphecy(prophecy) } }

    fun toggleNotePinned(prophecy: ProphecyEntity) {
        viewModelScope.launch { prophecyDao.updateProphecy(prophecy.copy(isPinned = !prophecy.isPinned)) }
    }

    /** Archive is the recoverable "delete". An archived note also drops its pin. */
    fun toggleNoteArchived(prophecy: ProphecyEntity) {
        viewModelScope.launch {
            prophecyDao.updateProphecy(
                prophecy.copy(isArchived = !prophecy.isArchived, isPinned = false)
            )
        }
    }

    /**
     * Rewrites a checklist after a checkbox tap. `content` is regenerated alongside
     * `checkItems` — it is the plain-text mirror that search, copy-all and pre-v8
     * builds read, and the two must never disagree.
     */
    fun updateNoteChecklist(prophecy: ProphecyEntity, items: List<CheckItem>) {
        viewModelScope.launch {
            prophecyDao.updateProphecy(
                prophecy.copy(
                    checkItems = items.encodeCheckItems(),
                    content = itemsToText(items)
                )
            )
        }
    }

    fun addTransaction(
        title: String,
        amount: Double,
        isIncoming: Boolean,
        category: String = "MISC",
        billUris: String? = null
    ) {
        val currentAccountId = activeAccountId ?: return
        viewModelScope.launch {
            ledgerDao.insertTransaction(
                TransactionEntity(
                    id           = selectedTransactionForEdit?.id ?: 0,
                    uid          = selectedTransactionForEdit?.uid,
                    accountId    = currentAccountId,
                    title        = title.trim(),
                    amount       = amount,
                    isIncoming   = isIncoming,
                    category     = category,
                    timestamp    = selectedTransactionForEdit?.timestamp ?: System.currentTimeMillis(),
                    billImageUris = billUris
                )
            )
        }
    }

    fun deleteTransaction(tx: TransactionEntity) { viewModelScope.launch { ledgerDao.deleteTransaction(tx) } }
    fun toggleSettlement(tx: TransactionEntity)  { viewModelScope.launch { ledgerDao.updateTransaction(tx.copy(isSettled = !tx.isSettled)) } }

    fun clearFilters() {
        filterQuery     = ""
        filterType      = null
        filterMinAmount = null
        filterMaxAmount = null
        filterStartDate = null
        filterEndDate   = null
    }
}

// Replaces the deprecated stdlib capitalize()
fun String.toVaultTitle() = this.lowercase().replaceFirstChar { it.uppercase() }