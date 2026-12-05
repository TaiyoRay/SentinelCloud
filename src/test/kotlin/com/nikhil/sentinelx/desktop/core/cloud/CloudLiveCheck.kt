package com.nikhil.sentinelx.desktop.core.cloud

import com.nikhil.sentinelx.desktop.core.format.ArtifactEntity
import com.nikhil.sentinelx.desktop.core.format.LoginEntity
import com.nikhil.sentinelx.desktop.core.format.MasterBackup
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * End-to-end against a real server, through Cloudflare. Skipped unless SXC_E2E_CODE holds
 * a fresh join code (`docker exec sentinel-cloud node cli.mjs invite --days 1`). Creates
 * a throwaway account; remove it afterwards with `cli.mjs remove-user <name> --yes`.
 */
class CloudLiveCheck {
    @Test
    fun `two computers sync through the live server`() {
        val code = System.getenv("SXC_E2E_CODE") ?: return
        val server = System.getenv("SXC_E2E_SERVER") ?: DEFAULT_CLOUD_SERVER
        val user = System.getenv("SXC_E2E_USER") ?: "e2e-check"
        val pw = "e2e correct horse battery".toCharArray()

        assertTrue(CloudApi(server).health())
        // Computer A creates the account.
        val salt = CloudKeys.newSalt()
        val keys = CloudKeys.derive(pw, salt)
        val vk = CloudKeys.newVaultKey()
        val a = CloudApi(server)
        a.token = a.register(code, user, salt, keys.authKey, CloudKeys.wrap(keys.encKey, vk), "e2e A").token
        val vaultA = MasterBackup(
            logins = listOf(LoginEntity(id = 1, siteName = "example.com", username = "e2e", password = "p1")),
            artifacts = listOf(ArtifactEntity(id = 1, label1 = "Card", label2 = "1", frontImageUri = "IMG_e2e.webp")),
        )
        val outA = CloudSync(VaultCipher(vk)).run(vaultA, SyncState(), a)
        assertEquals(2, outA.pushed)
        val picture = ByteArray(50_000) { (it % 251).toByte() }
        assertEquals(listOf("IMG_e2e.webp"), a.missingImages(listOf("IMG_e2e.webp")))
        a.putImage("IMG_e2e.webp", VaultCipher(vk).sealImage("IMG_e2e.webp", picture))

        // Computer B signs in with only the username and password.
        val b = CloudApi(server)
        val keysB = CloudKeys.derive(pw, b.prelogin(user))
        val session = b.login(user, keysB.authKey, "e2e B")
        b.token = session.token
        val vkB = CloudKeys.unwrap(keysB.encKey, session.wrappedVK!!)
        assertTrue(vkB.contentEquals(vk))
        val outB = CloudSync(VaultCipher(vkB)).run(MasterBackup(), SyncState(), b)
        assertEquals(listOf("example.com"), outB.backup.logins.map { it.siteName })
        assertTrue(VaultCipher(vkB).openImage("IMG_e2e.webp", b.getImage("IMG_e2e.webp")).contentEquals(picture))

        // An edit on B reaches A.
        val edited = outB.backup.copy(logins = outB.backup.logins.map { it.copy(password = "p2") })
        CloudSync(VaultCipher(vkB)).run(edited, outB.state, b)
        val again = CloudSync(VaultCipher(vk)).run(outA.backup, outA.state, a)
        assertEquals("p2", again.backup.logins.single().password)
        b.logout(); a.logout()
    }
}
