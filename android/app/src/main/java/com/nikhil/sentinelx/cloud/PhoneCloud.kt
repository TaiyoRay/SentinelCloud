package com.nikhil.sentinelx.cloud

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.room.InvalidationTracker
import com.nikhil.sentinelx.data.MasterBackup
import com.nikhil.sentinelx.data.SentinelDatabase
import com.nikhil.sentinelx.data.referencedImages
import java.util.Base64
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

/**
 * Sentinel Cloud on this phone: the signed-in account and the background sync. The
 * phone's counterpart of the desktop's `CloudController`, with the same rules.
 *
 * Network, key derivation and every database round run on one worker thread, so two
 * syncs can never overlap; a round reads and writes the vault inside one Room
 * transaction, so an edit made mid-round waits rather than being overwritten. Compose
 * state is only ever set on the main thread.
 *
 * Sync runs while the app is unsealed: on unseal, a few seconds after each edit, and
 * every minute. A sealed (backgrounded) app does not sync.
 */
class PhoneCloud private constructor(context: Context) {

    data class Account(val server: String, val username: String, val isAdmin: Boolean)

    sealed interface Status {
        data object Idle : Status
        data object Working : Status
        data class Failed(val message: String) : Status
    }

    private val app = context.applicationContext
    private val db by lazy { SentinelDatabase.getDatabase(app) }
    private val store = CloudAccountStore(app)
    private val canary = FingerprintCanary(app)
    private val main = Handler(Looper.getMainLooper())

    // ── Compose state (main thread) ───────────────────────────────────────────

    var account by mutableStateOf<Account?>(null)
        private set
    var status by mutableStateOf<Status>(Status.Idle)
        private set
    var lastSynced by mutableStateOf<Long?>(null)
        private set
    var lastReport by mutableStateOf<String?>(null)
        private set
    /** The server stopped accepting this phone's session; sign in again on the Account screen. */
    var needsSignIn by mutableStateOf(false)
        private set

    // ── worker state ──────────────────────────────────────────────────────────

    @Volatile private var stored: CloudAccountStore.Account? = null
    private var syncState = SyncState()
    /** First start after 1.1.0 or older: see [PhoneVault.recheckBills]. */
    private var recheckBills = false
    /** The vault as the last round left it — recovers uids an editor dropped ([CloudItems.keepUidsById]). */
    private var lastSeen: MasterBackup? = null
    @Volatile private var unlocked = false
    /** Bumped on seal and sign-out; work started under an older value stops at its next step. */
    @Volatile private var generation = 0
    /** Our own writes wake the change observer too; ignore it briefly after one. */
    @Volatile private var quietUntil = 0L
    private val confirmedImages = HashSet<String>()
    private val absentImages = HashMap<String, Long>()

    private val worker = Executors.newSingleThreadScheduledExecutor { r -> Thread(r, "sentinel-cloud").apply { isDaemon = true } }
    private var periodic: ScheduledFuture<*>? = null
    private var debounce: ScheduledFuture<*>? = null
    private var observing = false

    init {
        stored = store.readAccount()
        account = stored?.let { Account(it.server, it.username, it.isAdmin) }
        // Back to where the last run left off, before any round can start (one worker, in
        // order). Without it every start of the app is a "first sync", which merges the whole
        // account back in: a delete that had not been sent yet comes back, and an edit
        // becomes a second "(imported)" copy.
        if (stored != null) worker.execute {
            store.readSync()?.let { syncState = it; recheckBills = store.syncIsFromOldApp() }
        }
    }

    // ── the seal ──────────────────────────────────────────────────────────────

    /** True when the phone's fingerprints changed since the account password was last entered. */
    fun passwordRequired(): Boolean = canary.changed()

    /**
     * Checks the account password before unsealing (fingerprints changed). Offline first,
     * against the wrapped key this phone keeps; if that fails — the password may have
     * been changed on another device — online, which also renews the session.
     */
    fun verifyPassword(password: CharArray, onDone: (String?) -> Unit) {
        val s = stored ?: return onDone("Not signed in.")
        worker.execute {
            val vk = Base64.getDecoder().decode(s.vaultKey)
            val offline = runCatching {
                val keys = CloudKeys.derive(password, Base64.getDecoder().decode(s.kdfSalt))
                CloudKeys.unwrap(keys.encKey, s.wrappedVK).also { keys.encKey.fill(0) }
            }.getOrNull()
            val error = if (offline != null && offline.contentEquals(vk)) null else runCatching { onlineSignIn(s, password) }.exceptionOrNull()
            if (error == null) canary.reset()
            password.fill(' ')
            main.post {
                if (error == null) { needsSignIn = false; account = stored?.let { Account(it.server, it.username, it.isAdmin) } }
                onDone(error?.let {
                    when (it) {
                        is CloudAuthException -> "Wrong password."
                        // Offline check failed and the server couldn't be asked.
                        else -> "Wrong password. If it was changed on another device, connect to the internet and try again."
                    }
                })
            }
        }
    }

    // ── lifecycle (main thread) ───────────────────────────────────────────────

    fun onUnlocked() {
        unlocked = true
        if (stored == null) return
        observe()
        startSchedule()
    }

    fun onLocked() {
        unlocked = false
        generation++
        periodic?.cancel(false); periodic = null
        debounce?.cancel(false); debounce = null
        lastReport = null
        if (status is Status.Working) status = Status.Idle
    }

    fun syncNow() {
        val gen = generation
        worker.execute { round(gen) }
    }

    private fun onLocalChange() {
        if (stored == null || !unlocked || SystemClock.elapsedRealtime() < quietUntil) return
        debounce?.cancel(false)
        val gen = generation
        debounce = worker.schedule({ round(gen) }, 3, TimeUnit.SECONDS)
    }

    private fun startSchedule() {
        periodic?.cancel(false)
        val gen = generation
        periodic = worker.scheduleWithFixedDelay({ round(gen) }, 0, 60, TimeUnit.SECONDS)
    }

    private fun observe() {
        if (observing) return
        observing = true
        db.invalidationTracker.addObserver(object : InvalidationTracker.Observer(RoomVault.SYNCED_TABLES) {
            override fun onInvalidated(tables: Set<String>) = onLocalChange()
        })
    }

    // ── account ───────────────────────────────────────────────────────────────

    /**
     * Signs in, or creates the account when [joinCode] is given. The first round then
     * merges this phone's copy into the account (normally empty: this app has nothing
     * before an account). [onDone] gets null on success, else a message.
     */
    fun signIn(server: String, username: String, password: CharArray, joinCode: String?, onDone: (String?) -> Unit) {
        worker.execute {
            val result = runCatching {
                val base = server.trim().trimEnd('/')
                val api = CloudApi(base)
                val name = username.trim().lowercase()
                val salt: ByteArray
                val vaultKey: ByteArray
                val wrapped: String
                val session: CloudApi.Session
                if (joinCode != null) {
                    salt = CloudKeys.newSalt()
                    val keys = CloudKeys.derive(password, salt)
                    vaultKey = CloudKeys.newVaultKey()
                    wrapped = CloudKeys.wrap(keys.encKey, vaultKey)
                    session = api.register(joinCode.trim(), name, salt, keys.authKey, wrapped, cloudDeviceName())
                    keys.encKey.fill(0)
                } else {
                    salt = api.prelogin(name)
                    val keys = CloudKeys.derive(password, salt)
                    session = api.login(name, keys.authKey, cloudDeviceName())
                    wrapped = session.wrappedVK!!
                    vaultKey = CloudKeys.unwrap(keys.encKey, wrapped)
                    keys.encKey.fill(0)
                }
                val vk64 = b64(vaultKey)
                vaultKey.fill(0)
                // This phone's copy of the SAME account (signed out of the server, say) is
                // kept with its sync position; anything else here belongs to no one we can
                // name and is cleared.
                val previous = store.readAccount()
                val same = previous != null && previous.server == base && previous.username == session.user.username && previous.vaultKey == vk64
                if (!same) {
                    RoomVault.wipe(db)
                    RoomVault.wipeImages(app)
                    store.clear()
                }
                val acct = CloudAccountStore.Account(base, session.user.username, session.user.isAdmin, session.token, vk64, b64(salt), wrapped)
                store.writeAccount(acct)
                generation++
                stored = acct
                syncState = (if (same) store.readSync() else null) ?: SyncState().also { store.writeSync(it) }
                lastSeen = null
                confirmedImages.clear(); absentImages.clear()
                canary.reset()
            }
            password.fill(' ')
            main.post {
                result.onSuccess {
                    account = stored?.let { Account(it.server, it.username, it.isAdmin) }
                    needsSignIn = false
                    status = Status.Idle
                    lastSynced = null; lastReport = null
                }
                onDone(result.exceptionOrNull()?.let(::friendly))
            }
        }
    }

    /** The server ended this phone's session: sign in again with the account's current password. */
    fun reauth(password: CharArray, onDone: (String?) -> Unit) {
        val s = stored ?: return onDone("Not signed in.")
        worker.execute {
            val error = runCatching { onlineSignIn(s, password) }.exceptionOrNull()
            password.fill(' ')
            if (error == null) canary.reset()
            main.post {
                if (error == null) {
                    needsSignIn = false
                    status = Status.Idle
                    account = stored?.let { Account(it.server, it.username, it.isAdmin) }
                    if (unlocked) startSchedule()
                }
                onDone(error?.let(::friendly))
            }
        }
    }

    /** Worker thread. Logs in afresh; the account's vault key must not have changed. */
    private fun onlineSignIn(s: CloudAccountStore.Account, password: CharArray) {
        val api = CloudApi(s.server)
        val salt = api.prelogin(s.username)
        val keys = CloudKeys.derive(password, salt)
        val session = api.login(s.username, keys.authKey, cloudDeviceName())
        val vk = CloudKeys.unwrap(keys.encKey, session.wrappedVK!!)
        keys.encKey.fill(0)
        if (!vk.contentEquals(Base64.getDecoder().decode(s.vaultKey)))
            throw CloudException("This account was recreated on the server. Remove this phone's copy and sign in again.")
        val next = CloudAccountStore.Account(s.server, s.username, session.user.isAdmin, session.token, s.vaultKey, b64(salt), session.wrappedVK)
        store.writeAccount(next)
        stored = next
    }

    /** New account password. Other devices are signed out and must sign in with it. */
    fun changePassword(current: CharArray, next: CharArray, onDone: (String?) -> Unit) {
        val s = stored ?: return onDone("Not signed in.")
        worker.execute {
            val error = runCatching {
                val api = CloudApi(s.server, s.token)
                val cur = CloudKeys.derive(current, api.prelogin(s.username))
                val salt = CloudKeys.newSalt()
                val fresh = CloudKeys.derive(next, salt)
                val wrapped = CloudKeys.wrap(fresh.encKey, Base64.getDecoder().decode(s.vaultKey))
                api.changePassword(cur.authKey, salt, fresh.authKey, wrapped)
                cur.encKey.fill(0); fresh.encKey.fill(0)
                // The offline check after a fingerprint change must know the new password.
                val updated = CloudAccountStore.Account(s.server, s.username, s.isAdmin, s.token, s.vaultKey, b64(salt), wrapped)
                store.writeAccount(updated)
                stored = updated
            }.exceptionOrNull()
            current.fill(' '); next.fill(' ')
            main.post { onDone(error?.let(::friendly)) }
        }
    }

    /** Runs an admin call on the worker and hands the result back on the main thread. */
    fun <T> admin(call: (CloudApi) -> T, onDone: (Result<T>) -> Unit) {
        val s = stored ?: return onDone(Result.failure(CloudException("Not signed in.")))
        worker.execute {
            val r = runCatching { call(CloudApi(s.server, s.token)) }
            main.post { onDone(r.recoverCatching { throw CloudException(friendly(it)) }) }
        }
    }

    /** Records on this phone that haven't reached the cloud yet. Zero = removing the phone loses nothing. */
    fun pendingChanges(onDone: (Int) -> Unit) {
        worker.execute {
            val n = runCatching {
                if (stored == null) return@runCatching 0
                val current = RoomVault.read(db)
                val mine = CloudItems.of(CloudItems.withUids(CloudItems.keepUidsById(lastSeen ?: current, current)))
                if (!syncState.linked) mine.size
                else mine.count { (uid, item) -> syncState.known[uid]?.hash != item.hash } +
                    syncState.known.count { (uid, k) -> k.hash != null && uid !in mine }
            }.getOrDefault(0)
            main.post { onDone(n) }
        }
    }

    /**
     * Signs this phone out and deletes its copy: every record, every picture, the
     * account. The account and everything that reached the cloud are untouched.
     */
    fun removeThisPhone(onDone: () -> Unit) {
        val s = stored
        generation++
        periodic?.cancel(false); periodic = null
        debounce?.cancel(false); debounce = null
        worker.execute {
            if (s != null) CloudApi(s.server, s.token).logout()
            runCatching { RoomVault.wipe(db) }
            runCatching { RoomVault.wipeImages(app) }
            store.clear()
            canary.clear()
            stored = null
            syncState = SyncState()
            lastSeen = null
            confirmedImages.clear(); absentImages.clear()
            main.post {
                account = null
                status = Status.Idle
                lastSynced = null; lastReport = null; needsSignIn = false
                onDone()
            }
        }
    }

    // ── one sync round (worker thread) ────────────────────────────────────────

    private fun round(gen: Int, attempt: Int = 0) {
        val s = stored
        if (gen != generation || !unlocked || s == null || needsSignIn) return
        main.post { if (gen == generation) status = Status.Working }
        try {
            val api = CloudApi(s.server, s.token)
            val cipher = VaultCipher(Base64.getDecoder().decode(s.vaultKey))
            val engine = CloudSync(cipher)

            if (recheckBills) {
                syncState = PhoneVault.recheckBills(syncState, RoomVault.read(db))
                recheckBills = false
            }
            val pulled = engine.pull(api, syncState.cursor)
            if (gen != generation) return

            var plan: CloudSync.Plan? = null
            var wrote = false
            db.runInTransaction {
                val current = RoomVault.read(db)
                val local = CloudItems.keepUidsById(lastSeen ?: current, current)
                // Room can't hold two records with one unique key: settled before the write.
                val final = PhoneVault.reconcileForRoom(engine, local, syncState, pulled)
                wrote = RoomVault.write(db, current, final.backup)
                // Before the commit: Room may notify the change observer before this
                // thread gets past runInTransaction.
                if (wrote) quietUntil = SystemClock.elapsedRealtime() + 2_000
                lastSeen = final.backup
                plan = final
            }
            val done = plan ?: return
            syncState = done.state
            store.writeSync(syncState)

            val results = engine.push(api, done.pending)
            val settled = engine.settle(syncState, done.pending, results)
            syncState = settled.state
            store.writeSync(syncState)

            val images = syncImages(gen, api, cipher, done.backup)

            main.post {
                if (gen != generation) return@post
                status = Status.Idle
                lastSynced = System.currentTimeMillis()
                val parts = buildList {
                    if (done.firstJoin) add("linked this phone")
                    if (done.pulled > 0) add("${done.pulled} received")
                    if (settled.pushed > 0) add("${settled.pushed} sent")
                    if (images > 0) add("$images picture${if (images == 1) "" else "s"}")
                    if (done.overwritten > 0) add("${done.overwritten} edited on two devices — the other device's version kept")
                }
                if (parts.isNotEmpty()) lastReport = parts.joinToString(" · ")
            }
            if (settled.conflicts > 0 && attempt < 3) round(gen, attempt + 1)
        } catch (e: CloudAuthException) {
            main.post { if (gen == generation) { needsSignIn = true; status = Status.Failed(e.message ?: "Sign in again.") } }
        } catch (e: Exception) {
            Log.w(TAG, "sync round failed: ${e.javaClass.simpleName}")
            main.post { if (gen == generation) status = Status.Failed(friendly(e)) }
        }
    }

    /** Uploads pictures the server lacks, downloads the ones this phone lacks. Returns how many moved. */
    private fun syncImages(gen: Int, api: CloudApi, cipher: VaultCipher, vault: MasterBackup): Int {
        val referenced = vault.referencedImages().filter { RoomVault.imageFile(app, it) != null }
        var moved = 0
        val local = referenced.filter { RoomVault.hasImage(app, it) }
        val unconfirmed = local.filter { it !in confirmedImages }
        if (unconfirmed.isNotEmpty()) {
            val missing = api.missingImages(unconfirmed).toSet()
            confirmedImages += unconfirmed.filter { it !in missing }
            for (name in missing) {
                if (gen != generation) return moved
                val bytes = RoomVault.readImage(app, name) ?: continue
                api.putImage(name, cipher.sealImage(name, bytes))
                confirmedImages += name
                moved++
            }
        }
        val now = System.currentTimeMillis()
        for (name in referenced - local.toSet()) {
            if (gen != generation) return moved
            // Not uploaded yet by the device that added it; try again in a few minutes.
            if ((absentImages[name] ?: 0) > now - 5 * 60_000) continue
            try {
                RoomVault.putImage(app, name, cipher.openImage(name, api.getImage(name)))
                confirmedImages += name
                absentImages.remove(name)
                moved++
            } catch (e: CloudNotFoundException) {
                absentImages[name] = now
            }
        }
        return moved
    }

    private fun friendly(e: Throwable): String = when (e) {
        is CloudException, is CloudAuthException -> e.message ?: "Sentinel Cloud refused."
        is javax.crypto.AEADBadTagException -> "Wrong password."
        else -> e.message ?: e.javaClass.simpleName
    }

    companion object {
        private const val TAG = "SENTINEL_CLOUD"
        @Volatile private var instance: PhoneCloud? = null

        fun get(context: Context): PhoneCloud =
            instance ?: synchronized(this) { instance ?: PhoneCloud(context).also { instance = it } }

        private fun b64(bytes: ByteArray): String = Base64.getEncoder().encodeToString(bytes)
    }
}
