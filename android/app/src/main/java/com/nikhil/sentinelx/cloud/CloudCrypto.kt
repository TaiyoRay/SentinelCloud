package com.nikhil.sentinelx.cloud

// Ported from the desktop app (src/main/kotlin/.../core/cloud). Keep the crypto and the
// sync rules identical on both, or the two apps stop understanding each other.

import org.bouncycastle.crypto.generators.Argon2BytesGenerator
import org.bouncycastle.crypto.params.Argon2Parameters
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * SentinelX Cloud cryptography — zero-knowledge by construction.
 *
 * ```
 * password ──Argon2id(kdfSalt)──▶ master key ─┬─HKDF "auth"──▶ auth key  → sent; server stores scrypt(auth key)
 *                                             └─HKDF "enc" ───▶ enc key   → never leaves the device
 * vault key (random 256-bit) ──AES-GCM(enc key)──▶ wrapped vault key       → stored on the server
 * every record / image ──AES-GCM(vault key, AAD = its uid / name)──▶ blob  → stored on the server
 * ```
 * The server can check a password but can't decrypt anything: it never holds the enc key
 * or the vault key. The AAD binds each blob to its own id, so the server can't swap two
 * records. A forgotten password cannot be recovered — the cloud copy is lost, the
 * devices' local vaults are not.
 *
 * Argon2id parameters match the local vault's (the desktop app's LocalCrypto).
 */
object CloudKeys {
    private const val ARGON_MEMORY_KB = 65_536
    private const val ARGON_ITERATIONS = 3
    private const val ARGON_PARALLELISM = 4
    private val VK_AAD = "sentinel-cloud vault key".toByteArray()
    private val random = SecureRandom()

    class Derived(val authKey: ByteArray, val encKey: ByteArray)

    fun newSalt(): ByteArray = ByteArray(16).also(random::nextBytes)
    fun newVaultKey(): ByteArray = ByteArray(32).also(random::nextBytes)

    fun derive(password: CharArray, salt: ByteArray): Derived {
        val params = Argon2Parameters.Builder(Argon2Parameters.ARGON2_id)
            .withVersion(Argon2Parameters.ARGON2_VERSION_13)
            .withIterations(ARGON_ITERATIONS)
            .withMemoryAsKB(ARGON_MEMORY_KB)
            .withParallelism(ARGON_PARALLELISM)
            .withSalt(salt)
            .build()
        val master = ByteArray(32)
        Argon2BytesGenerator().apply { init(params) }.generateBytes(password, master)
        try {
            return Derived(hkdf(master, "sentinel-cloud auth"), hkdf(master, "sentinel-cloud enc"))
        } finally {
            master.fill(0)
        }
    }

    /** The key this computer's local copy is encrypted with — derived, so the vault key itself never sits in a file. */
    fun localCacheKey(vaultKey: ByteArray): ByteArray =
        Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(vaultKey, "HmacSHA256")) }
            .doFinal("sentinel-cloud local cache".toByteArray())

    fun wrap(encKey: ByteArray, vaultKey: ByteArray): String =
        Base64.getEncoder().encodeToString(Gcm.seal(encKey, vaultKey, VK_AAD))

    /** Throws [CloudException] when the password was wrong for this wrapped key. */
    fun unwrap(encKey: ByteArray, wrapped: String): ByteArray =
        runCatching { Gcm.open(encKey, Base64.getDecoder().decode(wrapped), VK_AAD) }
            .getOrElse { throw CloudException("Wrong password for this account.") }

    /** HKDF-SHA256 with an empty salt, one 32-byte block (RFC 5869). */
    private fun hkdf(ikm: ByteArray, info: String): ByteArray {
        val extract = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(ByteArray(32), "HmacSHA256")) }.doFinal(ikm)
        val expand = Mac.getInstance("HmacSHA256").apply { init(SecretKeySpec(extract, "HmacSHA256")) }
        return expand.doFinal(info.toByteArray() + byteArrayOf(1))
    }
}

/** Seals records and images with the account's vault key. */
class VaultCipher(private val vaultKey: ByteArray) {
    fun sealItem(uid: String, plaintext: String): String =
        Base64.getEncoder().encodeToString(Gcm.seal(vaultKey, plaintext.toByteArray(Charsets.UTF_8), "item:$uid".toByteArray()))

    fun openItem(uid: String, blob: String): String =
        runCatching { String(Gcm.open(vaultKey, Base64.getDecoder().decode(blob), "item:$uid".toByteArray()), Charsets.UTF_8) }
            .getOrElse { throw CloudException("A synced record could not be decrypted ($uid).") }

    fun sealImage(name: String, bytes: ByteArray): ByteArray = Gcm.seal(vaultKey, bytes, "img:$name".toByteArray())

    fun openImage(name: String, sealed: ByteArray): ByteArray =
        runCatching { Gcm.open(vaultKey, sealed, "img:$name".toByteArray()) }
            .getOrElse { throw CloudException("A synced picture could not be decrypted ($name).") }
}

/** AES-256-GCM, envelope `iv (12) || ciphertext+tag`. */
internal object Gcm {
    private val random = SecureRandom()
    fun seal(key: ByteArray, plain: ByteArray, aad: ByteArray): ByteArray {
        val iv = ByteArray(12).also(random::nextBytes)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        c.updateAAD(aad)
        return iv + c.doFinal(plain)
    }
    fun open(key: ByteArray, sealed: ByteArray, aad: ByteArray): ByteArray {
        require(sealed.size >= 28) { "too short" }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, sealed, 0, 12))
        c.updateAAD(aad)
        return c.doFinal(sealed, 12, sealed.size - 12)
    }
}

/** A problem worth showing the user as-is. */
open class CloudException(message: String) : Exception(message)
