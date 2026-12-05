package com.nikhil.sentinelx.data

/**
 * Where the Cash Book and Bank Book live now. The one place the name appears —
 * rename it here once the standalone app is named.
 */
const val HANDOFF_APP_NAME = "Argus"

/**
 * The two books moved out of SentinelX into a standalone app.
 *
 * Only the screens left. The `cash_book` and `bank_txns` tables, their DAOs, the
 * `cashBook` / `bankTxns` wire fields and the `VaultMerge` identities all stay, so a
 * full backup still carries every record, every old archive still restores, and
 * nothing in this app deletes a single row. What remains is the one door out: a
 * password-sealed archive of exactly those two sections, which the other app imports.
 *
 * Password mode only. A Hardware Seal is bound to this app's own Keystore key, which
 * no other app can unwrap — it would produce a file nothing can open.
 */
object CashBankHandoff {
    /**
     * Transfer scope for the hand-off export. Not a wire tag: it is never written into
     * an archive's `sections`. [sectionsOf] expands it to the two real tags first, so
     * the file that lands on disk is an ordinary scoped archive.
     */
    const val SCOPE = "CASH_AND_BANK"

    val SECTIONS = listOf(VaultSection.CASHBOOK, VaultSection.BANK)

    const val LABEL = "Cash & Bank Books"

    private const val FILE_STEM = "CashBank"

    /** The wire sections a transfer scope covers; a null scope is the whole vault. */
    fun sectionsOf(scope: String?): List<String> = when (scope) {
        null -> VaultSection.ALL
        SCOPE -> SECTIONS
        else -> listOf(scope)
    }

    fun labelOf(scope: String): String =
        if (scope == SCOPE) LABEL else VaultSection.label(scope)

    fun fileStemOf(scope: String?): String =
        if (scope == SCOPE) FILE_STEM else VaultSection.fileStem(scope)
}
