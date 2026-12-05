package com.nikhil.sentinelx.util

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.SecureRandom
import java.util.Arrays
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * All cryptography for SentinelX. Entirely on-device — no network, no key escrow.
 *
 * Two independent seals:
 *  • Hardware Seal  — AES-GCM under an Android Keystore key. Fast, but the key is
 *                     non-exportable, so the archive dies with the app install.
 *  • Migration Seal — AES-GCM under a PBKDF2 password-derived key. Portable.
 */
object SentinelSecurity {
    private const val KEY_ALIAS = "sentinel_master_seal"
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val AES_MODE = "AES/GCM/NoPadding"

    private const val GCM_TAG_BITS = 128
    private const val IV_BYTES = 12
    private const val SALT_BYTES = 16

    // ── Migration Seal format versioning ─────────────────────────────────────
    //
    // v1 (legacy, no marker):  [ salt(16) | iv(12) | ciphertext ]   @  65_536 iters
    // v2 (current):            [ "SXV2"   | salt(16) | iv(12) | ct ] @ 600_000 iters
    //
    // Raising the iteration count would otherwise make every existing Migration
    // Seal permanently undecryptable, so v2 archives carry an explicit marker and
    // v1 archives keep being read with the old parameters. The marker is 4 bytes so
    // a legacy blob whose random salt happens to collide has probability 2^-32.
    private val MAGIC_V2 = byteArrayOf('S'.code.toByte(), 'X'.code.toByte(), 'V'.code.toByte(), '2'.code.toByte())
    private const val ITERATIONS_V1 = 65_536
    private const val ITERATIONS_V2 = 600_000   // OWASP floor for PBKDF2-HMAC-SHA256
    private const val KEY_BITS = 256

    /**
     * Creates the Keystore key on first use.
     *
     * Deliberately NOT an `init {}` block: an exception thrown from an object
     * initialiser becomes ExceptionInInitializerError, after which every later
     * access to this object throws NoClassDefFoundError for the life of the
     * process — an unrecoverable failure mode that hides the real cause.
     */
    private fun ensureKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }

        if (!keyStore.containsAlias(KEY_ALIAS)) {
            val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
            keyGenerator.init(
                KeyGenParameterSpec.Builder(
                    KEY_ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build()
            )
            keyGenerator.generateKey()
        }
        return keyStore.getKey(KEY_ALIAS, null) as SecretKey
    }

    private fun getSecretKey(): SecretKey = ensureKey()

    // --- 🪄 HARDWARE SEAL (Best for Daily Use, but dies on uninstall) ---

    fun encrypt(data: String): String {
        val cipher = Cipher.getInstance(AES_MODE)
        cipher.init(Cipher.ENCRYPT_MODE, getSecretKey())
        val iv = cipher.iv
        val encryptedData = cipher.doFinal(data.toByteArray(Charsets.UTF_8))
        val combined = iv + encryptedData
        return Base64.encodeToString(combined, Base64.DEFAULT)
    }

    fun decrypt(encryptedBase64: String): String {
        val combined = Base64.decode(encryptedBase64, Base64.DEFAULT)
        require(combined.size > IV_BYTES) { "Ciphertext too short" }
        val iv = combined.copyOfRange(0, IV_BYTES)
        val encryptedData = combined.copyOfRange(IV_BYTES, combined.size)
        val cipher = Cipher.getInstance(AES_MODE)
        cipher.init(Cipher.DECRYPT_MODE, getSecretKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
        return String(cipher.doFinal(encryptedData), Charsets.UTF_8)
    }

    // --- 🪄 MIGRATION SEAL (Survives Uninstalls/New Phones via Password) ---

    fun encryptWithPassword(data: String, password: CharArray): String {
        val salt = ByteArray(SALT_BYTES).apply { SecureRandom().nextBytes(this) }
        val iv = ByteArray(IV_BYTES).apply { SecureRandom().nextBytes(this) }

        val key = deriveKey(password, salt, ITERATIONS_V2)
        try {
            val cipher = Cipher.getInstance(AES_MODE)
            cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))

            val encryptedData = cipher.doFinal(data.toByteArray(Charsets.UTF_8))
            // Format v2: [ MAGIC(4) | salt(16) | iv(12) | ciphertext ]
            val combined = MAGIC_V2 + salt + iv + encryptedData
            return Base64.encodeToString(combined, Base64.DEFAULT)
        } finally {
            key.zero()
        }
    }

    fun decryptWithPassword(encryptedBase64: String, password: CharArray): String {
        val combined = Base64.decode(encryptedBase64, Base64.DEFAULT)

        val isV2 = combined.size > MAGIC_V2.size &&
                combined.copyOfRange(0, MAGIC_V2.size).contentEquals(MAGIC_V2)

        val offset = if (isV2) MAGIC_V2.size else 0
        val iterations = if (isV2) ITERATIONS_V2 else ITERATIONS_V1

        require(combined.size > offset + SALT_BYTES + IV_BYTES) { "Archive too short" }

        val salt = combined.copyOfRange(offset, offset + SALT_BYTES)
        val iv = combined.copyOfRange(offset + SALT_BYTES, offset + SALT_BYTES + IV_BYTES)
        val encryptedData = combined.copyOfRange(offset + SALT_BYTES + IV_BYTES, combined.size)

        val key = deriveKey(password, salt, iterations)
        try {
            val cipher = Cipher.getInstance(AES_MODE)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            return String(cipher.doFinal(encryptedData), Charsets.UTF_8)
        } finally {
            key.zero()
        }
    }

    private fun deriveKey(password: CharArray, salt: ByteArray, iterations: Int): SecretKey {
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val spec = PBEKeySpec(password, salt, iterations, KEY_BITS)
        try {
            val tmp = factory.generateSecret(spec)
            return SecretKeySpec(tmp.encoded, "AES")
        } finally {
            // Clears the PBEKeySpec's internal copy of the password.
            spec.clearPassword()
        }
    }

    /** Best-effort wipe of derived key bytes. Keystore-backed keys have no accessible material. */
    private fun SecretKey.zero() {
        val material = try { encoded } catch (_: Exception) { null } ?: return
        Arrays.fill(material, 0)
    }
}
