package com.nikhil.sentinelx.data

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * One note folder — a real container now, not a filter tag. The notes home screen
 * shows folders as tiles and only the *unfiled* notes loose; a folder's notes appear
 * when it is opened, and a locked folder demands a pass first.
 *
 * ⚠️ FIELD NAMES ARE THE WIRE FORMAT, mirrored by `FolderEntity` in the desktop app
 * (`SentinelXDesktop/.../core/format/MasterBackup.kt`). Rename one here and the other
 * silently loses the column.
 *
 * **The join to notes is the folder's `name`, not its id.** `ProphecyEntity.folder`
 * still holds the name string — ids are per-device autoincrements that Room reassigns
 * on every restore, while the name is already the folder's merge identity (the same
 * reason ledger rows follow their account by name). Renaming a folder therefore MUST
 * rename every member note's `folder` field in the same operation; the ViewModel /
 * AppState rename helpers are the only places that do this correctly.
 *
 * A folder may also exist *implicitly*: a note carrying a `folder` name with no
 * matching record (every pre-v9 archive is like this). Implicit folders are unlocked
 * and default-styled; a record is created the moment the user customises or locks one.
 *
 * ## What the lock actually is
 *
 * A **privacy gate over the screen, not encryption over the bytes.** The vault is
 * already SQLCipher-encrypted (phone) / Argon2id-sealed (desktop), and a folder's
 * notes travel in the same archive JSON as everything else — anyone who can decrypt
 * the vault can read them regardless. What the lock buys is that an *unlocked, handed
 * over* device does not show the folder's contents: not in the list, not in search,
 * not in the desktop command palette.
 *
 * A lock covers the folders inside it too. That is [FolderTree.gate]'s job.
 *
 * Two grades, one concept:
 * - `isLocked = true`, no passcode → sealed by the device's own owner check: a
 *   biometric prompt on the phone; a plain reveal-curtain on the desktop (which has no
 *   biometrics — the vault password already proved ownership there).
 * - `isLocked = true` + passcode → both apps demand the passcode. The phone's
 *   biometric still opens it (the owner can never be locked out), and the desktop
 *   accepts the vault master password as the recovery path for the same reason.
 *   Losing the passcode therefore never loses the notes on either device.
 */
@Entity(
    tableName = "note_folders",
    indices = [Index(value = ["name"], unique = true)]
)
data class FolderEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Int = 0,
    val name: String,
    /** `#RRGGBB`, same palette as note colours. Null = default gold. */
    val colorHex: String? = null,
    /** One rune from [NoteFolders.GLYPHS]. Null = the default folder rune. */
    val glyph: String? = null,
    @ColumnInfo(defaultValue = "0") val isLocked: Boolean = false,
    /** Hex SHA-256 of "salt:passcode". Null = no passcode set (owner-check lock only). */
    val passcodeHash: String? = null,
    val passcodeSalt: String? = null,
    val timestamp: Long = System.currentTimeMillis(),
    /**
     * Sentinel Cloud sync id: random, the same on every device (the local [id] is not).
     * Null until the first sync gives it one. Never part of a merge identity.
     */
    val uid: String? = null
)

object NoteFolders {
    /** Runes a folder can wear. First one is the default. */
    val GLYPHS = listOf("ᛝ", "ᚨ", "ᛟ", "ᛞ", "ᚷ", "ᛒ")
    const val DEFAULT_GLYPH = "ᛝ"
    const val MIN_PASSCODE = 4
}

fun FolderEntity.displayGlyph(): String = glyph?.takeIf { it.isNotBlank() } ?: NoteFolders.DEFAULT_GLYPH

fun FolderEntity.hasPasscode(): Boolean = !passcodeHash.isNullOrBlank() && !passcodeSalt.isNullOrBlank()

/**
 * Folder names compare case-insensitively everywhere — "Work" and "work" are one
 * folder — matching `VaultMerge.norm()`. The stored spelling is whatever the folder
 * record (or first note) used; save paths snap notes onto that spelling. The name is a
 * path ("Work › Clients"), so this is a path's key too — see [FolderTree].
 */
fun folderKey(name: String?): String? = FolderTree.canonical(name)?.lowercase()

// ── Passcode gate ────────────────────────────────────────────────────────────
// Deliberately a single salted SHA-256, not a KDF: this hash gates the UI of an
// already-encrypted vault. An attacker who can read the hash is holding the decrypted
// vault and can read the notes next to it — slowing them down here protects nothing,
// while a KDF would add a dependency and a cross-app parameter to keep in sync.

fun newFolderSalt(): String {
    val bytes = ByteArray(16)
    SecureRandom().nextBytes(bytes)
    return bytes.toHexString()
}

fun hashFolderPasscode(salt: String, passcode: String): String =
    MessageDigest.getInstance("SHA-256")
        .digest("$salt:$passcode".toByteArray(Charsets.UTF_8))
        .toHexString()

/** Constant-shape check; never throws. False when no passcode is set. */
fun FolderEntity.verifyPasscode(passcode: String): Boolean {
    val salt = passcodeSalt ?: return false
    val expected = passcodeHash ?: return false
    return runCatching {
        MessageDigest.isEqual(
            hashFolderPasscode(salt, passcode).toByteArray(Charsets.US_ASCII),
            expected.lowercase().toByteArray(Charsets.US_ASCII)
        )
    }.getOrDefault(false)
}

private fun ByteArray.toHexString(): String =
    joinToString("") { "%02x".format(it) }
