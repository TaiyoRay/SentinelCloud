package com.nikhil.sentinelx.desktop.ui

import com.google.gson.Gson
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.nikhil.sentinelx.desktop.core.format.AccountEntity
import com.nikhil.sentinelx.desktop.core.format.ArtifactEntity
import com.nikhil.sentinelx.desktop.core.format.BillEntity
import com.nikhil.sentinelx.desktop.core.format.BillKeys
import com.nikhil.sentinelx.desktop.core.format.Bills
import com.nikhil.sentinelx.desktop.core.format.detailMap
import com.nikhil.sentinelx.desktop.core.format.encodeBillDetails
import com.nikhil.sentinelx.desktop.core.format.CheckItem
import com.nikhil.sentinelx.desktop.core.format.ChronicleEntity
import com.nikhil.sentinelx.desktop.core.format.FolderEntity
import com.nikhil.sentinelx.desktop.core.format.LoginEntity
import com.nikhil.sentinelx.desktop.core.format.MasterBackup
import com.nikhil.sentinelx.desktop.core.format.ProphecyEntity
import com.nikhil.sentinelx.desktop.core.format.SxvArchive
import com.nikhil.sentinelx.desktop.core.format.TransactionEntity
import com.nikhil.sentinelx.desktop.core.format.VaultMerge
import com.nikhil.sentinelx.desktop.core.format.VaultSection
import com.nikhil.sentinelx.desktop.core.format.encodeCheckItems
import com.nikhil.sentinelx.desktop.core.format.folderKey
import com.nikhil.sentinelx.desktop.core.format.folderName
import com.nikhil.sentinelx.desktop.core.format.hashFolderPasscode
import com.nikhil.sentinelx.desktop.core.format.itemsToText
import com.nikhil.sentinelx.desktop.core.format.newFolderSalt
import com.nikhil.sentinelx.desktop.core.format.referencedImages
import com.nikhil.sentinelx.desktop.core.format.scopedTo
import com.nikhil.sentinelx.desktop.core.format.todayBusinessDate
import com.nikhil.sentinelx.desktop.core.format.withUniqueIds
import com.nikhil.sentinelx.desktop.core.cloud.CloudApi
import com.nikhil.sentinelx.desktop.core.cloud.CloudException
import com.nikhil.sentinelx.desktop.core.cloud.CloudItems
import com.nikhil.sentinelx.desktop.core.cloud.CloudKeys
import com.nikhil.sentinelx.desktop.core.cloud.LocalAccount
import com.nikhil.sentinelx.desktop.core.cloud.cloudDeviceName
import java.util.Base64
import com.nikhil.sentinelx.desktop.core.store.LocalCrypto
import com.nikhil.sentinelx.desktop.core.store.VaultStore
import java.io.File
import java.util.UUID

/**
 * Which top-level section the sidebar has selected.
 *
 * [wire] is the matching [VaultSection] constant, or null for Overview, which is a
 * view over everything rather than a store of its own. It is what lets a pane export
 * or import just its own records.
 */
enum class Section(val label: String, val glyph: String, val wire: String?) {
    OVERVIEW("Overview", "ᚦ", null),
    LOGINS("Logins", "ᛗ", VaultSection.LOGINS),
    CARDS("Cards", "ᚠ", VaultSection.CARDS),
    NOTES("Notes", "ᚱ", VaultSection.NOTES),
    CHRONICLES("Chronicles", "ᛀ", VaultSection.CHRONICLES),
    LEDGER("Ledger", "ᚢ", VaultSection.LEDGER),
    BILLS("Bills", "ᛚ", VaultSection.BILLS),
    CLOUD("Account", "ᛉ", null)
}

/**
 * Everything the UI needs, in one place.
 *
 * Held as plain `mutableStateOf` rather than a reactive database, because the whole
 * vault is small enough to live in memory — the real one decrypts to ~54 KB of
 * metadata. Images stay on disk as sealed blobs and are read on demand.
 */
class AppState(private val store: VaultStore = VaultStore(VaultStore.defaultDir())) {

    var locked by mutableStateOf(true)
        private set

    var backup by mutableStateOf(MasterBackup())
        private set

    var section by mutableStateOf(Section.OVERVIEW)

    var busy by mutableStateOf<String?>(null)
        private set

    var error by mutableStateOf<String?>(null)

    /** Null until unlocked. Zeroed on lock. */
    private var session: VaultStore.Session? = null

    /**
     * Open floating editors. Lives here rather than in a pane so a panel survives
     * switching section — the point of them is holding several records at once, and
     * they are frequently in different sections.
     */
    val panels = PanelHostState()

    /**
     * The browser bridge — the desktop counterpart of the phone's autofill
     * service. It reads logins live from [backup] and routes a capture back
     * through [upsertLogin], so it never holds its own copy of the vault.
     *
     * The on/off preference lives twice, deliberately: the encrypted sidecar is
     * the authority (it travels with the vault), and a plaintext marker beside
     * the vault mirrors it so the socket can come up at app launch — *before*
     * anything can read a sidecar. Whether the bridge is enabled is not a
     * secret (the extension and host manifest already sit on disk in plain
     * sight); the marker holds one word and nothing from the vault.
     */
    val bridge = BridgeController(
        loginsProvider = { backup.logins },
        // Returns whether the write actually happened — a vault that locked
        // between the capture arriving and the user confirming must not let
        // the browser be told "saved".
        onCaptureConfirmed = { login ->
            if (session == null) false
            else {
                upsertLogin(login)
                true
            }
        },
        unlockedProvider = { !locked },
        // jpackage stamps the installed launcher with the package version; a
        // bare `./gradlew run` has no stamp and reports "dev".
        appVersion = System.getProperty("jpackage.app-version") ?: "dev"
    )

    /**
     * SentinelX Cloud. Reads and writes the vault only through this host, on the UI
     * thread; a vault the sync produced is saved without counting as a local edit.
     */
    val cloud = CloudController(object : CloudHost {
        override val isUnlocked: Boolean get() = session != null && !locked
        override val current: MasterBackup get() = backup
        override fun replaceFromCloud(next: MasterBackup) {
            val active = session ?: return
            active.save(next)
            backup = next
        }
        override fun readSidecar(name: String): ByteArray? = session?.readSidecar(name)
        override fun writeSidecar(name: String, bytes: ByteArray) { session?.writeSidecar(name, bytes) }
        override fun hasImage(name: String): Boolean = session?.hasImage(name) ?: false
        override fun readImage(name: String): ByteArray? = session?.readImage(name)
        override fun putImage(name: String, bytes: ByteArray) { session?.putImage(name, bytes) }
        override fun saveAccountKeys(kdfSalt: ByteArray, wrappedVK: String) {
            val current = localAccount ?: return
            val next = current.copy(kdfSalt = Base64.getEncoder().encodeToString(kdfSalt), wrappedVK = wrappedVK)
            LocalAccount.write(store.baseDir, next)
            localAccount = next
        }
    })

    // ── Sentinel Cloud: the account owns this computer's copy ─────────────────
    //
    // There is no separate local master password. This computer's copy is encrypted
    // with a key derived from the account's vault key, which only the account password
    // unwraps (account.json keeps the wrapped key), so the same password unlocks it —
    // offline too — and nothing on disk is readable without it.

    /** The account this computer is signed in to, or null before the first sign-in. */
    var localAccount by mutableStateOf(LocalAccount.read(store.baseDir))
        private set

    /** Unlocks this computer's copy with the account password. Works offline. */
    fun unlockCloud(password: CharArray): Boolean {
        val acct = localAccount ?: return false
        // A copy that went missing (deleted folder) is rebuilt from the cloud by signing in again.
        if (!store.exists) return joinCloud(acct.server, acct.username, password, joinCode = null)
        return guard("Unlocking…") {
            val keys = CloudKeys.derive(password, Base64.getDecoder().decode(acct.kdfSalt))
            val vaultKey = try {
                CloudKeys.unwrap(keys.encKey, acct.wrappedVK)
            } catch (e: CloudException) {
                throw CloudException("Incorrect password.")
            } finally {
                keys.encKey.fill(0)
            }
            val local = CloudKeys.localCacheKey(vaultKey)
            session = store.unlockWithKey(local).also { backup = loadRepaired(it) }
            local.fill(0); vaultKey.fill(0)
            loadFavourites()
            locked = false
            cloud.onUnlocked()
            true
        } ?: false
    }

    /**
     * Signs this computer in ([joinCode] null) or creates the account with a join code,
     * then starts a fresh local copy that the first sync fills from the cloud.
     */
    fun joinCloud(server: String, username: String, password: CharArray, joinCode: String?): Boolean =
        guard(if (joinCode != null) "Creating account…" else "Signing in…") {
            val api = CloudApi(server)
            val name = username.trim().lowercase()
            val salt: ByteArray
            val vaultKey: ByteArray
            val wrapped: String
            val signedIn: CloudApi.Session
            if (joinCode != null) {
                salt = CloudKeys.newSalt()
                val keys = CloudKeys.derive(password, salt)
                vaultKey = CloudKeys.newVaultKey()
                wrapped = CloudKeys.wrap(keys.encKey, vaultKey)
                signedIn = api.register(joinCode.trim(), name, salt, keys.authKey, wrapped, cloudDeviceName())
                keys.encKey.fill(0)
            } else {
                salt = api.prelogin(name)
                val keys = CloudKeys.derive(password, salt)
                signedIn = api.login(name, keys.authKey, cloudDeviceName())
                wrapped = signedIn.wrappedVK!!
                vaultKey = CloudKeys.unwrap(keys.encKey, wrapped)
                keys.encKey.fill(0)
            }
            session?.lock()
            session = null
            val local = CloudKeys.localCacheKey(vaultKey)
            // A copy of THIS account already here (account.json lost, or the copy outlived
            // a sign-out of the server session) is reopened, unsynced edits and all.
            // Anything else in the folder belongs to no one we can name and is cleared.
            val reopened = if (store.exists) runCatching { store.unlockWithKey(local) }.getOrNull() else null
            if (reopened == null) store.wipe()
            val acct = LocalAccount(server.trim().trimEnd('/'), signedIn.user.username, signedIn.user.isAdmin,
                Base64.getEncoder().encodeToString(salt), wrapped)
            LocalAccount.write(store.baseDir, acct)
            session = (reopened ?: store.createWithKey(local)).also { backup = loadRepaired(it) }
            local.fill(0)
            localAccount = acct
            loadFavourites()
            locked = false
            cloud.adopt(acct.server, acct.username, acct.isAdmin, signedIn.token, vaultKey, keepSync = reopened != null)
            vaultKey.fill(0)
            true
        } ?: false

    /**
     * Signs this computer out and deletes its copy. The account and everything that
     * reached the cloud are untouched; the caller checks [CloudController.pendingChanges] first.
     */
    fun removeThisComputer() {
        cloud.detach()
        lock()
        store.wipe()
        localAccount = null
    }

    // The browser bridge stays off in Sentinel Cloud: SentinelX owns the extension,
    // the native-messaging host name and the socket, and two apps answering on them
    // would fight. The controller is kept only because AppState's plumbing expects it.

    val vaultExists: Boolean get() = store.exists
    val vaultLocation: String get() = VaultStore.defaultDir().path


    // ── Lifecycle ─────────────────────────────────────────────────────────────

    /** Tests and snapshots: a local copy with a random key and no account. */
    internal fun openForTests(seed: MasterBackup = MasterBackup()) {
        session = store.createWithKey(CloudKeys.newVaultKey(), seed).also { backup = loadRepaired(it) }
        loadFavourites()
        locked = false
    }

    /**
     * Loads the vault and heals duplicate record ids left by imports made before
     * [withUniqueIds] existed (they crash id-keyed lists and make by-id edits hit two
     * rows). Saves only when something was actually fixed, so a healthy vault is not
     * re-written — and the pre-repair state stays in history like any other save.
     */
    private fun loadRepaired(session: VaultStore.Session): MasterBackup {
        val loaded = session.load()
        val repaired = loaded.withUniqueIds()
        if (repaired !== loaded) session.save(repaired)
        return repaired
    }

    fun lock() {
        bridge.onLocked()
        cloud.onLocked()
        session?.lock()
        session = null
        backup = MasterBackup()
        favourites = emptySet()
        locked = true
        section = Section.OVERVIEW
        // A half-typed password sitting in an open editor would otherwise survive the
        // lock in plain sight — and so would an unsealed folder.
        unlockedFolders = emptySet()
        panels.closeAll()
    }

    // ── Import ────────────────────────────────────────────────────────────────

    /**
     * Reads a Migration Seal and returns its contents WITHOUT committing anything.
     * The caller shows the counts first — the user should see what they are about to
     * get, and what it will cost them, before it happens.
     */
    fun previewArchive(file: File, password: CharArray): SxvArchive.Payload =
        SxvArchive.read(file, password)

    /** What folding [payload] into the current vault would add, skip and collide with. */
    fun planImport(payload: SxvArchive.Payload): VaultMerge.Plan =
        VaultMerge.preview(backup, payload.backup)

    /**
     * Commits a previously previewed archive under [mode] and [policy].
     *
     * Only images the resulting vault actually references are stored. Copying the
     * archive's whole image set in would leave blobs behind for records the merge
     * skipped, and on a Replace they would be blobs for records that no longer exist.
     */
    fun adoptArchive(
        payload: SxvArchive.Payload,
        mode: VaultMerge.Mode = VaultMerge.Mode.MERGE,
        policy: VaultMerge.DuplicatePolicy = VaultMerge.DuplicatePolicy.SKIP
    ): Boolean = guard("Importing archive…") {
        val active = session ?: error("Vault is locked")
        // Merge only: in a shared account a Replace would delete every other computer's records.
        require(mode == VaultMerge.Mode.MERGE) { "Imports into Sentinel Cloud always merge." }
        // The archive's rows keep the ids the phone gave them, which collide with
        // ours (both sides count from 1) — re-key them as Room's import would.
        // Records the archive carries without a cloud id (every phone archive, and every
        // record a Replace rewrote) take the id of the record they stand in for, so the
        // cloud sees edits rather than a deletion plus a new copy.
        val merged = CloudItems.carryUids(backup, VaultMerge.apply(backup, payload.backup, mode, policy).vault.withUniqueIds())
        val needed = merged.referencedImages()
        payload.images.forEach { (name, bytes) -> if (name in needed) active.putImage(name, bytes) }
        active.save(merged)
        backup = merged
        cloud.onLocalChange()
        // An editor opened before the import holds a record the merge may have just
        // replaced, renamed or dropped. Saving it afterwards would quietly undo the
        // import for that one row.
        panels.closeAll()
        true
    } ?: false

    // ── Mutation ──────────────────────────────────────────────────────────────

    /** Applies a change and persists it. Every edit goes through here so nothing skips the save. */
    fun mutate(transform: (MasterBackup) -> MasterBackup) {
        val active = session ?: return
        // An editor that rebuilt a record from scratch hands it back without its cloud
        // id; it keeps the id of the record it replaced.
        val next = CloudItems.keepUidsById(backup, transform(backup))
        active.save(next)
        backup = next
        cloud.onLocalChange()
    }

    fun readImage(name: String): ByteArray? = session?.readImage(name)

    /**
     * Stores an image and returns the filename to reference it by.
     *
     * Names match the phone's convention (`ImageUtils.saveToInternalVault`) so an
     * archive written here is indistinguishable from one the phone produced.
     */
    fun addImage(bytes: ByteArray, extension: String = "webp"): String {
        val name = "IMG_${UUID.randomUUID()}.$extension"
        session?.putImage(name, bytes)
        return name
    }

    // ── CRUD ──────────────────────────────────────────────────────────────────
    //
    // IDs are allocated as max+1 per collection. They only need to be unique within
    // this vault: restoring on the phone maps every row through `copy(id = 0)` and
    // lets Room reassign, so they never have to agree across devices.

    private fun <T> nextId(items: List<T>, idOf: (T) -> Int): Int =
        (items.maxOfOrNull(idOf) ?: 0) + 1

    private fun <T> nextLongId(items: List<T>, idOf: (T) -> Long): Long =
        (items.maxOfOrNull(idOf) ?: 0L) + 1L

    fun upsertLogin(login: LoginEntity) = mutate { b ->
        val id = if (login.id == 0) nextId(b.logins) { it.id } else login.id
        val entry = login.copy(id = id)
        b.copy(logins = b.logins.replacingOrAdding(entry) { it.id == id })
    }

    fun deleteLogin(id: Int) = mutate { b -> b.copy(logins = b.logins.filterNot { it.id == id }) }

    fun upsertArtifact(artifact: ArtifactEntity) = mutate { b ->
        val id = if (artifact.id == 0) nextId(b.artifacts) { it.id } else artifact.id
        val entry = artifact.copy(id = id, timestamp = artifact.timestamp.orNow())
        b.copy(artifacts = b.artifacts.replacingOrAdding(entry) { it.id == id })
    }

    fun deleteArtifact(id: Int) = mutate { b -> b.copy(artifacts = b.artifacts.filterNot { it.id == id }) }

    fun upsertProphecy(note: ProphecyEntity) = mutate { b ->
        val id = if (note.id == 0) nextId(b.prophecies) { it.id } else note.id
        // Snap a hand-typed folder onto an existing spelling — "work" must not fork
        // a second folder beside "Work". Mirrors the phone's saveProphecy.
        val typed = note.folderName()
        val snapped = typed?.let { name ->
            val key = folderKey(name)
            b.noteFolders.firstOrNull { folderKey(it.name) == key }?.name
                ?: b.prophecies.firstOrNull { folderKey(it.folder) == key }?.folderName()
                ?: name
        }
        val entry = note.copy(id = id, folder = snapped, timestamp = System.currentTimeMillis())
        b.copy(prophecies = b.prophecies.replacingOrAdding(entry) { it.id == id })
    }

    fun deleteProphecy(id: Int) = mutate { b -> b.copy(prophecies = b.prophecies.filterNot { it.id == id }) }

    /**
     * In-place note change that is not an edit — pin, archive, a checkbox tick.
     * Unlike [upsertProphecy] the timestamp stays put, matching the phone's @Update
     * path, so pinning a note does not shove it to the top of "recent".
     */
    fun patchProphecy(note: ProphecyEntity) = mutate { b ->
        b.copy(prophecies = b.prophecies.map { if (it.id == note.id) note else it })
    }

    // ── Note folders ──────────────────────────────────────────────────────────
    //
    // The note→folder join is the folder *name* (case-insensitive), which is why
    // rename cascades over the member notes and why nothing here remaps ids.

    /** Locked folders opened this session, keyed by [folderKey]. Cleared on lock. */
    var unlockedFolders by mutableStateOf<Set<String>>(emptySet())
        private set

    fun markFolderUnlocked(name: String) {
        folderKey(name)?.let { unlockedFolders = unlockedFolders + it }
    }

    /** Creates or restyles a folder. Renames go through [renameFolder], never here. */
    fun saveFolder(folder: FolderEntity) = mutate { b ->
        val id = if (folder.id == 0) nextId(b.noteFolders) { it.id } else folder.id
        val entry = folder.copy(id = id, name = folder.name.trim(), timestamp = folder.timestamp.orNow())
        b.copy(noteFolders = b.noteFolders.replacingOrAdding(entry) { it.id == id })
    }

    /**
     * Renames the record and every member note in one mutation — a half-applied
     * rename would silently unfile (and unlock) the notes. An id of 0 materialises
     * an implicit folder that existed only as strings on its notes.
     */
    fun renameFolder(folder: FolderEntity, newName: String) {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return
        val oldKey = folderKey(folder.name) ?: return
        mutate { b ->
            val id = if (folder.id == 0) nextId(b.noteFolders) { it.id } else folder.id
            val entry = folder.copy(id = id, name = trimmed, timestamp = folder.timestamp.orNow())
            b.copy(
                noteFolders = b.noteFolders.replacingOrAdding(entry) { it.id == id },
                prophecies = b.prophecies.map {
                    if (folderKey(it.folder) == oldKey) it.copy(folder = trimmed) else it
                }
            )
        }
        // The unlock travels with the rename, or the folder you are inside re-seals
        // under your feet.
        if (oldKey in unlockedFolders) markFolderUnlocked(trimmed)
    }

    /** Deletes the folder record; its notes go loose, they are not deleted. */
    fun deleteFolder(folder: FolderEntity) {
        val key = folderKey(folder.name)
        mutate { b ->
            b.copy(
                noteFolders = b.noteFolders.filterNot { it.id == folder.id },
                prophecies = b.prophecies.map {
                    if (folderKey(it.folder) == key) it.copy(folder = null) else it
                }
            )
        }
    }

    /**
     * Locks or unlocks a folder, creating the record if it only existed implicitly.
     * [passcode] non-blank sets a fresh passcode; null keeps whatever is already
     * set; unlocking always clears it.
     */
    fun setFolderLock(folder: FolderEntity, locked: Boolean, passcode: String?) {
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
        saveFolder(updated)
        if (!locked) markFolderUnlocked(folder.name)
    }

    /**
     * The recovery path for a forgotten folder passcode: proving the vault master
     * password proves ownership. Argon2id takes about a second — callers run this
     * off the main thread like [unlock].
     */
    fun verifyMasterPassword(password: CharArray): Boolean = runCatching {
        val acct = localAccount ?: return false
        val keys = CloudKeys.derive(password, Base64.getDecoder().decode(acct.kdfSalt))
        CloudKeys.unwrap(keys.encKey, acct.wrappedVK).fill(0)
        keys.encKey.fill(0)
        true
    }.getOrDefault(false)

    // ── Bulk note actions ─────────────────────────────────────────────────────

    /** [folderName] null unfiles; a name snaps onto an existing folder's spelling. */
    fun moveNotesToFolder(ids: Collection<Int>, folderName: String?) {
        if (ids.isEmpty()) return
        mutate { b ->
            val target = folderName?.trim()?.takeIf { it.isNotEmpty() }?.let { name ->
                val key = folderKey(name)
                b.noteFolders.firstOrNull { folderKey(it.name) == key }?.name ?: name
            }
            b.copy(prophecies = b.prophecies.map {
                if (it.id in ids) it.copy(folder = target) else it
            })
        }
    }

    fun archiveNotes(ids: Collection<Int>, archived: Boolean) {
        if (ids.isEmpty()) return
        mutate { b ->
            b.copy(prophecies = b.prophecies.map {
                if (it.id in ids) it.copy(isArchived = archived, isPinned = if (archived) false else it.isPinned)
                else it
            })
        }
    }

    fun pinNotes(ids: Collection<Int>, pinned: Boolean) {
        if (ids.isEmpty()) return
        mutate { b ->
            b.copy(prophecies = b.prophecies.map {
                if (it.id in ids && !it.isArchived) it.copy(isPinned = pinned) else it
            })
        }
    }

    fun deleteNotes(ids: Collection<Int>) {
        if (ids.isEmpty()) return
        mutate { b -> b.copy(prophecies = b.prophecies.filterNot { it.id in ids }) }
    }

    fun toggleNotePinned(note: ProphecyEntity) = patchProphecy(note.copy(isPinned = !note.isPinned))

    /** Archive is the recoverable "delete". An archived note also drops its pin. */
    fun toggleNoteArchived(note: ProphecyEntity) =
        patchProphecy(note.copy(isArchived = !note.isArchived, isPinned = false))

    /**
     * Rewrites a checklist after a checkbox tap. `content` is regenerated alongside
     * `checkItems` — it is the plain-text mirror that search, copy and pre-v8 builds
     * read, and the two must never disagree.
     */
    fun setNoteChecklist(note: ProphecyEntity, items: List<CheckItem>) =
        patchProphecy(note.copy(checkItems = items.encodeCheckItems(), content = itemsToText(items)))

    fun upsertChronicle(doc: ChronicleEntity) = mutate { b ->
        val id = if (doc.id == 0) nextId(b.chronicles) { it.id } else doc.id
        val entry = doc.copy(id = id, timestamp = doc.timestamp.orNow())
        b.copy(chronicles = b.chronicles.replacingOrAdding(entry) { it.id == id })
    }

    fun deleteChronicle(id: Int) = mutate { b -> b.copy(chronicles = b.chronicles.filterNot { it.id == id }) }

    fun upsertAccount(account: AccountEntity) = mutate { b ->
        val id = if (account.id == 0L) nextLongId(b.accounts) { it.id } else account.id
        val entry = account.copy(id = id, timestamp = account.timestamp.orNow())
        b.copy(accounts = b.accounts.replacingOrAdding(entry) { it.id == id })
    }

    /** Deleting an account also removes its transactions, or they become unreachable ghosts. */
    fun deleteAccount(id: Long) = mutate { b ->
        b.copy(
            accounts = b.accounts.filterNot { it.id == id },
            ledger = b.ledger.filterNot { it.accountId == id }
        )
    }

    fun upsertTransaction(tx: TransactionEntity) = mutate { b ->
        val id = if (tx.id == 0L) nextLongId(b.ledger) { it.id } else tx.id
        val entry = tx.copy(id = id, timestamp = tx.timestamp.orNow())
        b.copy(ledger = b.ledger.replacingOrAdding(entry) { it.id == id })
    }

    fun deleteTransaction(id: Long) = mutate { b -> b.copy(ledger = b.ledger.filterNot { it.id == id }) }

    fun upsertBill(bill: BillEntity) = mutate { b ->
        val id = if (bill.id == 0L) nextLongId(b.bills) { it.id } else bill.id
        val entry = bill.copy(id = id, timestamp = bill.timestamp.orNow())
        b.copy(bills = b.bills.replacingOrAdding(entry) { it.id == id })
    }

    fun deleteBill(id: Long) = mutate { b -> b.copy(bills = b.bills.filterNot { it.id == id }) }

    /** Remembers that AutoPay is on in [app] ("" = not said where), or off with null. Sets nothing up. */
    fun setBillAutopay(id: Long, app: String?) = mutate { b ->
        b.copy(bills = b.bills.map {
            if (it.id != id) it
            else {
                val d = it.detailMap()
                it.copy(details = encodeBillDetails(
                    if (app != null) d + mapOf(BillKeys.AUTOPAY to BillKeys.ON, BillKeys.AUTOPAY_APP to app)
                    else d - setOf(BillKeys.AUTOPAY, BillKeys.AUTOPAY_APP, BillKeys.AUTOPAY_LIMIT)
                ))
            }
        })
    }

    /** Flip paid/unpaid in place — the row's one-tap action. */
    fun setBillPaid(id: Long, paid: Boolean) = mutate { b ->
        b.copy(bills = b.bills.map {
            if (it.id != id) it
            else it.copy(
                status = if (paid) Bills.PAID else Bills.UNPAID,
                paidDate = if (paid) todayBusinessDate() else null
            )
        })
    }

    // ── Favourites ────────────────────────────────────────────────────────────
    //
    // Stored in a local sidecar, never in MasterBackup. The archive schema is fixed
    // by the phone, and a favourites field would be silently dropped there anyway.

    var favourites by mutableStateOf<Set<String>>(emptySet())
        private set

    /** Stable key across restores, since row IDs are reassigned by Room on the phone. */
    fun favouriteKey(type: String, name: String) = "$type:${name.lowercase()}"

    fun isFavourite(key: String) = key in favourites

    fun toggleFavourite(key: String) {
        favourites = if (key in favourites) favourites - key else favourites + key
        runCatching {
            session?.writeSidecar("favourites", Gson().toJson(favourites).toByteArray(Charsets.UTF_8))
        }
    }

    private fun loadFavourites() {
        favourites = runCatching {
            session?.readSidecar("favourites")?.let { bytes ->
                Gson().fromJson(bytes.toString(Charsets.UTF_8), Array<String>::class.java).toSet()
            }
        }.getOrNull() ?: emptySet()
    }

    // ── History / undo ────────────────────────────────────────────────────────
    //
    // Built on the snapshots VaultStore already writes before every save, rather
    // than a parallel recycle bin. One mechanism covers accidental deletes, bad
    // edits, and a botched import alike — a bin would only cover the first.

    fun history(): List<Long> = session?.versions().orEmpty()

    fun previewVersion(timestamp: Long): MasterBackup? =
        runCatching { session?.loadVersion(timestamp) }.getOrNull()

    /**
     * Restores a snapshot. Saved as a new state rather than rewinding, so the
     * current version is itself snapshotted first and the undo is undoable.
     */
    fun restoreVersion(timestamp: Long): Boolean = guard("Restoring…") {
        val active = session ?: error("Vault is locked")
        // A snapshot taken before the id repair can still hold duplicate ids.
        val previous = CloudItems.carryUids(backup, active.loadVersion(timestamp).withUniqueIds())
        active.save(previous)
        backup = previous
        cloud.onLocalChange()
        panels.closeAll()
        true
    } ?: false

    // ── Export ────────────────────────────────────────────────────────────────

    /**
     * Writes a Migration Seal the Android app can restore.
     *
     * Always v2 (SXV2, 600k iterations) — the same format the phone writes — so the
     * round trip is symmetric. Only referenced images are packed; orphans accumulate
     * on the phone when records are deleted and there is no reason to carry them.
     */
    /**
     * Writes a Migration Seal holding [sections].
     *
     * Scoping the payload before collecting images is the point: `referencedImages()`
     * is read off the *scoped* copy, so a Notes-only archive cannot quietly ship the
     * photographs of your ID cards along with it.
     */
    fun exportArchive(
        file: File,
        password: CharArray,
        sections: Collection<String> = VaultSection.ALL
    ): Boolean = guard("Exporting…") {
        val active = session ?: error("Vault is locked")
        val payload = backup.scopedTo(sections)
        val images = payload.referencedImages()
            .mapNotNull { name -> active.readImage(name)?.let { name to it } }
            .toMap()
        SxvArchive.write(file, payload, images, password)
        true
    } ?: false

    private fun Long.orNow(): Long = if (this == 0L) System.currentTimeMillis() else this

    private fun <T> guard(label: String, block: () -> T): T? {
        busy = label
        error = null
        return try {
            block()
        } catch (e: LocalCrypto.WrongPasswordException) {
            error = "Incorrect password."
            null
        } catch (e: Exception) {
            error = e.message ?: e::class.simpleName
            null
        } finally {
            busy = null
        }
    }
}

/** Replaces the matching element, or appends when there is none. */
private fun <T> List<T>.replacingOrAdding(item: T, match: (T) -> Boolean): List<T> =
    if (any(match)) map { if (match(it)) item else it } else this + item
