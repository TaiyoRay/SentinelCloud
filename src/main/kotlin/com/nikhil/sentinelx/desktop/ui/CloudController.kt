package com.nikhil.sentinelx.desktop.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.gson.Gson
import com.nikhil.sentinelx.desktop.core.cloud.CloudApi
import com.nikhil.sentinelx.desktop.core.cloud.CloudAuthException
import com.nikhil.sentinelx.desktop.core.cloud.CloudException
import com.nikhil.sentinelx.desktop.core.cloud.CloudItems
import com.nikhil.sentinelx.desktop.core.cloud.CloudKeys
import com.nikhil.sentinelx.desktop.core.cloud.CloudNotFoundException
import com.nikhil.sentinelx.desktop.core.cloud.CloudSync
import com.nikhil.sentinelx.desktop.core.cloud.Known
import com.nikhil.sentinelx.desktop.core.cloud.SyncState
import com.nikhil.sentinelx.desktop.core.cloud.VaultCipher
import com.nikhil.sentinelx.desktop.core.format.MasterBackup
import com.nikhil.sentinelx.desktop.core.format.referencedImages
import java.util.Base64
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import javax.swing.SwingUtilities

/** What the cloud needs from the vault. Called on the UI thread, except the image calls. */
interface CloudHost {
    val isUnlocked: Boolean
    val current: MasterBackup
    /** Saves a vault the sync produced. Must not count as a local edit. */
    fun replaceFromCloud(next: MasterBackup)
    fun readSidecar(name: String): ByteArray?
    fun writeSidecar(name: String, bytes: ByteArray)
    fun hasImage(name: String): Boolean
    fun readImage(name: String): ByteArray?
    fun putImage(name: String, bytes: ByteArray)
    /** The account's password changed: store the new salt and wrapped key in account.json. */
    fun saveAccountKeys(kdfSalt: ByteArray, wrappedVK: String)
}

/**
 * Sentinel Cloud on this computer: the signed-in account, and the background sync.
 *
 * Network and key derivation run on one worker thread, so two syncs can never overlap;
 * every read or write of the vault hops onto the UI thread, the same thread every
 * other edit runs on. The account (server, token, and the account's vault key) is kept
 * in an encrypted sidecar of the local vault, so a computer stays signed in across
 * restarts but nothing is readable while the vault is locked.
 *
 * Sync runs when the vault unlocks, a few seconds after each edit, and every minute.
 */
class CloudController(private val host: CloudHost) {

    data class Account(val server: String, val username: String, val isAdmin: Boolean)

    sealed interface Status {
        data object Idle : Status
        data object Working : Status
        data class Failed(val message: String) : Status
    }

    var account by mutableStateOf<Account?>(null)
        private set
    var status by mutableStateOf<Status>(Status.Idle)
        private set
    var lastSynced by mutableStateOf<Long?>(null)
        private set
    var lastReport by mutableStateOf<String?>(null)
        private set
    /** The server stopped accepting this computer's session; sign in again. */
    var needsSignIn by mutableStateOf(false)
        private set

    // ── private state (UI thread) ─────────────────────────────────────────────

    private class Stored(val server: String, val username: String, val isAdmin: Boolean, val token: String, val vaultKey: String)
    private class StoredSync(val cursor: Long, val linked: Boolean, val known: Map<String, List<Any?>>)

    private val gson = Gson()
    private var stored: Stored? = null
    private var syncState = SyncState()
    /** Bumped on lock and sign-out; work started under an older value stops at its next step. */
    @Volatile private var generation = 0
    private val confirmedImages = HashSet<String>()
    private val absentImages = HashMap<String, Long>()

    private val worker = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "sentinel-cloud").apply { isDaemon = true }
    }
    private var periodic: ScheduledFuture<*>? = null
    private var debounce: ScheduledFuture<*>? = null

    // ── lifecycle ─────────────────────────────────────────────────────────────

    fun onUnlocked() {
        val gen = generation
        worker.execute {
            val signedIn = ui {
                if (gen != generation || !host.isUnlocked) return@ui false
                stored = runCatching { host.readSidecar(SIDE_ACCOUNT)?.let { gson.fromJson(String(it), Stored::class.java) } }.getOrNull()
                syncState = runCatching { host.readSidecar(SIDE_SYNC)?.let { decodeSync(String(it)) } }.getOrNull() ?: SyncState()
                account = stored?.let { Account(it.server, it.username, it.isAdmin) }
                stored != null
            }
            if (signedIn) startSchedule()
        }
    }

    fun onLocked() {
        generation++
        periodic?.cancel(false); periodic = null
        debounce?.cancel(false); debounce = null
        stored = null
        syncState = SyncState()
        account = null
        status = Status.Idle
        lastReport = null
        needsSignIn = false
        confirmedImages.clear()
        absentImages.clear()
    }

    /** A local edit happened; sync it in a few seconds (edits in a burst go together). */
    fun onLocalChange() {
        if (stored == null && account == null) return
        debounce?.cancel(false)
        val gen = generation
        debounce = worker.schedule({ round(gen) }, 3, TimeUnit.SECONDS)
    }

    fun syncNow() {
        val gen = generation
        worker.execute { round(gen) }
    }

    private fun startSchedule() {
        periodic?.cancel(false)
        val gen = generation
        periodic = worker.scheduleWithFixedDelay({ round(gen) }, 0, 60, TimeUnit.SECONDS)
    }

    // ── account ───────────────────────────────────────────────────────────────

    /**
     * Takes over a freshly signed-in account (the gate did the network part). Saves the
     * session into the vault's sidecar and starts syncing; the first round downloads the
     * account into this computer's copy. Call off the UI thread.
     */
    fun adopt(server: String, username: String, isAdmin: Boolean, token: String, vaultKey: ByteArray, keepSync: Boolean = false) {
        ui {
            generation++
            stored = Stored(server.trim().trimEnd('/'), username, isAdmin, token, b64(vaultKey))
            // A copy that was reopened (not freshly made) keeps its sync position, so its
            // unsynced edits still go up as edits rather than being re-merged.
            syncState = (if (keepSync) runCatching { host.readSidecar(SIDE_SYNC)?.let { decodeSync(String(it)) } }.getOrNull() else null)
                ?: SyncState()
            confirmedImages.clear(); absentImages.clear()
            saveAccount(); saveSync()
            account = Account(server.trim().trimEnd('/'), username, isAdmin)
            needsSignIn = false
            status = Status.Idle
        }
        startSchedule()
    }

    /**
     * The server ended this computer's session (password changed elsewhere, or a sign-out
     * of every device): sign in again with the account's current password. The account's
     * vault key must not change — this computer's copy is encrypted with it.
     */
    fun reauth(password: CharArray, onDone: (String?) -> Unit) {
        val s = stored ?: return onDone("Not signed in.")
        val gen = generation
        worker.execute {
            val result = runCatching {
                val api = CloudApi(s.server)
                val salt = api.prelogin(s.username)
                val keys = CloudKeys.derive(password, salt)
                val session = api.login(s.username, keys.authKey, deviceName())
                val vk = CloudKeys.unwrap(keys.encKey, session.wrappedVK!!)
                keys.encKey.fill(0)
                if (!vk.contentEquals(Base64.getDecoder().decode(s.vaultKey)))
                    throw CloudException("This account was recreated on the server. Remove this computer's copy and sign in again.")
                Triple(session, salt, session.wrappedVK)
            }
            ui {
                if (gen != generation) { onDone("The vault was locked."); return@ui }
                result.onSuccess { (session, salt, wrapped) ->
                    stored = Stored(s.server, s.username, session.user.isAdmin, session.token, s.vaultKey)
                    saveAccount()
                    host.saveAccountKeys(salt, wrapped)
                    account = Account(s.server, s.username, session.user.isAdmin)
                    needsSignIn = false
                    status = Status.Idle
                    onDone(null)
                }.onFailure { onDone(it.message ?: it.javaClass.simpleName) }
            }
            if (result.isSuccess) startSchedule()
        }
    }

    /**
     * Records on this computer that haven't reached the cloud yet. Call on the UI thread.
     * Zero means removing this computer's copy loses nothing.
     */
    fun pendingChanges(): Int {
        if (stored == null) return 0
        val mine = CloudItems.of(CloudItems.withUids(host.current))
        if (!syncState.linked) return mine.size
        val changed = mine.count { (uid, item) -> syncState.known[uid]?.hash != item.hash }
        val deleted = syncState.known.count { (uid, k) -> k.hash != null && uid !in mine }
        return changed + deleted
    }

    /** Stops syncing and ends the session on the server. The caller wipes the local copy. */
    fun detach() {
        val s = stored
        generation++
        periodic?.cancel(false); periodic = null
        debounce?.cancel(false); debounce = null
        stored = null
        syncState = SyncState()
        account = null
        status = Status.Idle
        lastSynced = null; lastReport = null; needsSignIn = false
        if (s != null) worker.execute { CloudApi(s.server, s.token).logout() }
    }

    /** New cloud password. Other computers are signed out and must sign in with it. */
    fun changePassword(current: CharArray, next: CharArray, onDone: (String?) -> Unit) {
        val s = stored ?: return onDone("Not signed in.")
        worker.execute {
            val result = runCatching {
                val api = CloudApi(s.server, s.token)
                val cur = CloudKeys.derive(current, api.prelogin(s.username))
                val salt = CloudKeys.newSalt()
                val fresh = CloudKeys.derive(next, salt)
                val wrapped = CloudKeys.wrap(fresh.encKey, Base64.getDecoder().decode(s.vaultKey))
                api.changePassword(cur.authKey, salt, fresh.authKey, wrapped)
                salt to wrapped
            }
            ui {
                // Unlocking this computer uses account.json, so it must learn the new password too.
                result.onSuccess { (salt, wrapped) -> host.saveAccountKeys(salt, wrapped) }
                onDone(result.exceptionOrNull()?.let { it.message ?: it.javaClass.simpleName })
            }
        }
    }

    // ── admin ─────────────────────────────────────────────────────────────────

    /** Runs an admin call on the worker and hands the result back on the UI thread. */
    fun <T> admin(call: (CloudApi) -> T, onDone: (Result<T>) -> Unit) {
        val s = stored ?: return onDone(Result.failure(CloudException("Not signed in.")))
        worker.execute {
            val r = runCatching { call(CloudApi(s.server, s.token)) }
            ui { onDone(r) }
        }
    }

    // ── one sync round (worker thread) ────────────────────────────────────────

    private fun round(gen: Int, attempt: Int = 0) {
        class Ctx(val s: Stored, val state: SyncState)
        val ctx = ui {
            val s = stored
            if (gen != generation || !host.isUnlocked || s == null || needsSignIn) null else Ctx(s, syncState)
        } ?: return
        ui { status = Status.Working }
        try {
            val api = CloudApi(ctx.s.server, ctx.s.token)
            val cipher = VaultCipher(Base64.getDecoder().decode(ctx.s.vaultKey))
            val engine = CloudSync(cipher)

            val pulled = engine.pull(api, ctx.state.cursor)
            val plan = ui {
                if (gen != generation || !host.isUnlocked) return@ui null
                val p = engine.reconcile(host.current, syncState, pulled)
                if (p.backup != host.current) host.replaceFromCloud(p.backup)
                syncState = p.state
                saveSync()
                p
            } ?: return

            val results = engine.push(api, plan.pending)
            val settled = ui {
                if (gen != generation) return@ui null
                val s = engine.settle(syncState, plan.pending, results)
                syncState = s.state
                saveSync()
                s
            } ?: return

            val images = syncImages(gen, api, cipher)

            ui {
                if (gen != generation) return@ui
                status = Status.Idle
                lastSynced = System.currentTimeMillis()
                val parts = buildList {
                    if (plan.firstJoin) add("linked this computer")
                    if (plan.pulled > 0) add("${plan.pulled} received")
                    if (settled.pushed > 0) add("${settled.pushed} sent")
                    if (images > 0) add("$images picture${if (images == 1) "" else "s"}")
                    if (plan.overwritten > 0) add("${plan.overwritten} edited on both sides — the other computer's version kept, yours is in Version History")
                }
                if (parts.isNotEmpty()) lastReport = parts.joinToString(" · ")
            }
            if (settled.conflicts > 0 && attempt < 3) round(gen, attempt + 1)
        } catch (e: CloudAuthException) {
            ui { if (gen == generation) { needsSignIn = true; status = Status.Failed(e.message ?: "Sign in again.") } }
        } catch (e: Exception) {
            ui { if (gen == generation) status = Status.Failed(e.message ?: e.javaClass.simpleName) }
        }
    }

    /** Uploads pictures the server lacks, downloads the ones this computer lacks. Returns how many moved. */
    private fun syncImages(gen: Int, api: CloudApi, cipher: VaultCipher): Int {
        val referenced = ui { if (gen != generation) null else host.current.referencedImages() } ?: return 0
        var moved = 0
        val local = referenced.filter { host.hasImage(it) }
        val unconfirmed = local.filter { it !in confirmedImages }
        if (unconfirmed.isNotEmpty()) {
            val missing = api.missingImages(unconfirmed).toSet()
            confirmedImages += unconfirmed.filter { it !in missing }
            for (name in missing) {
                if (gen != generation) return moved
                val bytes = host.readImage(name) ?: continue
                api.putImage(name, cipher.sealImage(name, bytes))
                confirmedImages += name
                moved++
            }
        }
        val now = System.currentTimeMillis()
        for (name in referenced - local.toSet()) {
            if (gen != generation) return moved
            // Not uploaded yet by the computer that added it; try again in a few minutes.
            if ((absentImages[name] ?: 0) > now - 5 * 60_000) continue
            try {
                host.putImage(name, cipher.openImage(name, api.getImage(name)))
                confirmedImages += name
                absentImages.remove(name)
                moved++
            } catch (e: CloudNotFoundException) {
                absentImages[name] = now
            }
        }
        return moved
    }

    // ── persistence (UI thread) ───────────────────────────────────────────────

    private fun saveAccount() {
        stored?.let { host.writeSidecar(SIDE_ACCOUNT, gson.toJson(it).toByteArray()) }
    }

    private fun saveSync() {
        val out = StoredSync(syncState.cursor, syncState.linked, syncState.known.mapValues { listOf(it.value.seq, it.value.hash) })
        runCatching { host.writeSidecar(SIDE_SYNC, gson.toJson(out).toByteArray()) }
    }

    private fun decodeSync(json: String): SyncState? {
        val s = gson.fromJson(json, StoredSync::class.java) ?: return null
        val known = s.known.mapValues { (_, v) -> Known((v[0] as Number).toLong(), v.getOrNull(1) as String?) }
        return SyncState(s.cursor, s.linked, known)
    }

    private fun <T> ui(block: () -> T): T {
        if (SwingUtilities.isEventDispatchThread()) return block()
        var result: Result<T>? = null
        SwingUtilities.invokeAndWait { result = runCatching(block) }
        return result!!.getOrThrow()
    }

    private companion object {
        const val SIDE_ACCOUNT = "cloud_account"
        const val SIDE_SYNC = "cloud_sync"
        fun b64(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)
        fun deviceName(): String {
            val host = System.getenv("COMPUTERNAME") ?: System.getenv("HOSTNAME")
                ?: runCatching { java.net.InetAddress.getLocalHost().hostName }.getOrNull()
            return listOfNotNull(host, System.getProperty("os.name")).joinToString(" · ").take(80)
        }
    }
}
