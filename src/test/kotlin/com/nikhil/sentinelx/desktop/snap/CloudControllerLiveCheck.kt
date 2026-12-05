package com.nikhil.sentinelx.desktop.snap

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import com.nikhil.sentinelx.desktop.core.cloud.DEFAULT_CLOUD_SERVER
import com.nikhil.sentinelx.desktop.core.format.ArtifactEntity
import com.nikhil.sentinelx.desktop.core.format.LoginEntity
import com.nikhil.sentinelx.desktop.core.store.VaultStore
import com.nikhil.sentinelx.desktop.ui.AppShell
import com.nikhil.sentinelx.desktop.ui.AppState
import com.nikhil.sentinelx.desktop.ui.CloudController
import com.nikhil.sentinelx.desktop.ui.Section
import com.nikhil.sentinelx.desktop.ui.UnlockScreen
import com.nikhil.sentinelx.desktop.core.cloud.LocalAccount
import kotlin.test.assertFalse
import com.nikhil.sentinelx.desktop.ui.theme.*
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * Two real AppStates (two "computers") on one account through the live server, with the
 * real gate paths and controller: create with a join code, sign in, offline unlock,
 * reopening a copy, pictures, debounced edits, removing a computer. Skipped unless
 * SXC_E2E_ADMIN holds an admin join code (SXC_SERVER overrides the server). Afterwards:
 *   docker exec sentinel-cloud node cli.mjs remove-user e2e-admin --yes
 */
class CloudControllerLiveCheck {
    private fun waitFor(what: String, seconds: Int = 40, ok: () -> Boolean) {
        val end = System.currentTimeMillis() + seconds * 1000
        while (!ok()) { check(System.currentTimeMillis() < end) { "timed out waiting for $what" }; Thread.sleep(200) }
    }

    private fun synced(s: AppState): Boolean =
        s.cloud.lastSynced != null && s.cloud.status == CloudController.Status.Idle

    private fun snap(file: String, content: @androidx.compose.runtime.Composable () -> Unit) {
        ImageComposeScene(1280, 860, Density(1f)) {
            MaterialTheme(typography = ObsidianTypography, colorScheme = darkColorScheme(primary = GoldTarnished, background = BackgroundDeep, surface = SurfaceStone)) {
                content()
            }
        }.use { scene ->
            var frame = scene.render(0)
            for (i in 1..90) { frame = scene.render(i * 16_000_000L); if (i % 30 == 0) Thread.sleep(500) }
            File(file).writeBytes(frame.encodeToData(EncodedImageFormat.PNG)!!.bytes)
        }
    }

    @Test fun twoComputers() {
        val code = System.getenv("SXC_E2E_ADMIN") ?: return
        val server = System.getenv("SXC_SERVER") ?: DEFAULT_CLOUD_SERVER
        val pw = "e2e admin long password".toCharArray()
        val dirA = Files.createTempDirectory("sxc-a").toFile()
        val dirB = Files.createTempDirectory("sxc-b").toFile()
        val a = AppState(VaultStore(dirA))
        val b = AppState(VaultStore(dirB))
        try {
            snap("/tmp/sc-gate-signin.png") { UnlockScreen(a) {} }

            // Computer A creates the account, then fills it.
            assertTrue(a.joinCloud(server, "e2e-admin", pw.copyOf(), code), a.error ?: "")
            assertTrue(LocalAccount.read(dirA) != null, "account.json written")
            waitFor("A first sync") { synced(a) }
            val picture = ByteArray(30_000) { (it * 7).toByte() }
            val img = a.addImage(picture)
            a.upsertLogin(LoginEntity(siteName = "example.com", username = "ray", password = "p1"))
            a.upsertArtifact(ArtifactEntity(label1 = "Aadhaar", label2 = "0000 1111", frontImageUri = img))
            a.cloud.syncNow()
            waitFor("A pushed") { synced(a) && a.cloud.pendingChanges() == 0 }

            // Computer B signs in and downloads everything.
            assertTrue(b.joinCloud(server, "e2e-admin", pw.copyOf(), joinCode = null), b.error ?: "")
            waitFor("B has A's records and picture") {
                b.backup.logins.size == 1 && b.backup.artifacts.size == 1 && b.readImage(img)?.contentEquals(picture) == true
            }
            b.upsertLogin(LoginEntity(siteName = "netflix.com", username = "dev", password = "n1"))
            waitFor("B pushed its login") { synced(b) && b.cloud.pendingChanges() == 0 }
            a.cloud.syncNow()
            waitFor("A has B's login") { a.backup.logins.any { it.siteName == "netflix.com" } }

            // An ordinary edit on B goes out by itself (debounced), and arrives on A.
            val nf = b.backup.logins.first { it.siteName == "netflix.com" }
            val editedAt = System.currentTimeMillis()
            b.upsertLogin(nf.copy(password = "n2", uid = null))
            waitFor("B pushed the edit") { (b.cloud.lastSynced ?: 0) > editedAt && b.cloud.status == CloudController.Status.Idle }
            a.cloud.syncNow()
            waitFor("A has the edit") { a.backup.logins.firstOrNull { it.siteName == "netflix.com" }?.password == "n2" }
            assertTrue(b.backup.logins.first { it.siteName == "netflix.com" }.uid == nf.uid, "the edit kept its cloud id")

            // Lock + unlock with the account password; a wrong one is refused.
            a.lock()
            snap("/tmp/sc-gate-unlock.png") { UnlockScreen(a) {} }
            assertFalse(a.unlockCloud("not the password".toCharArray()))
            assertTrue(a.unlockCloud(pw.copyOf()), a.error ?: "")
            assertEquals(2, a.backup.logins.size, "copy opened from disk")
            waitFor("A signed in after unlock") { a.cloud.account?.username == "e2e-admin" }
            waitFor("A synced after unlock") { synced(a) }

            // account.json lost: signing in again reopens the same copy instead of wiping it.
            a.lock()
            LocalAccount.file(dirA).delete()
            assertTrue(a.joinCloud(server, "e2e-admin", pw.copyOf(), joinCode = null), a.error ?: "")
            assertEquals(2, a.backup.logins.size, "reopened, not recreated")
            waitFor("A synced after re-sign-in") { synced(a) }

            a.section = Section.CLOUD
            Thread.sleep(1500)
            snap("/tmp/sc-pane-account.png") { AppShell(a) }

            // Removing B deletes its copy and nothing else.
            assertEquals(0, b.cloud.pendingChanges())
            b.removeThisComputer()
            assertTrue(b.locked && b.localAccount == null && !b.vaultExists, "B's copy is gone")
            a.cloud.syncNow()
            Thread.sleep(3000)
            assertEquals(2, a.backup.logins.size, "removing a computer deletes nothing in the account")
        } finally {
            if (!a.locked) a.removeThisComputer()
            if (!b.locked) b.removeThisComputer()
            dirA.deleteRecursively(); dirB.deleteRecursively()
        }
    }
}
