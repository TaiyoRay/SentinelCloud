package com.nikhil.sentinelx.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * One bank transaction, as imported from a statement. Mirrored property-for-
 * property in `SentinelXDesktop/.../core/format/MasterBackup.kt` — the field
 * names are the wire format.
 *
 * [narration] is the untouched original line — the labelled fields beside it
 * ([mode], [party], [reference]…) are *extracted commentary*, chosen by the
 * user in the import wizard, and losing one costs a label while the narration
 * still holds the truth. The same authoritative/commentary split as the cash
 * book's `amount`/`denominations`.
 *
 * [fingerprint] is the dedup identity (`StatementParse.fingerprintOf` — date,
 * amount, direction, reference, narration, balance, with deterministic `#n`
 * suffixes for intra-statement twins): re-importing an overlapping statement
 * produces the same fingerprints and the duplicates collapse instead of
 * doubling the book. **The unique index is `(book, fingerprint)`** and it is
 * the merge identity in both apps' `VaultMerge` — the book name stays outside
 * the hash so renaming a book never rewrites fingerprints. Every insert here
 * is REPLACE, so this index is what "already imported" *means*; change it and
 * the identity key in both `VaultMerge.kt` files must change in the same pair
 * of commits.
 */
@Entity(
    tableName = "bank_txns",
    indices = [
        Index(value = ["book", "fingerprint"], unique = true),
        Index(value = ["txnDate"]),
        Index(value = ["book"])
    ]
)
data class BankTxnEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    /** The account this statement belongs to, e.g. "HDFC ••1234". Free text — the `book` pattern. */
    val book: String = "",
    /** Business date, UTC midnight — the cash book's convention. */
    val txnDate: Long = 0L,
    /** The statement's full narration line, never trimmed down. */
    val narration: String = "",
    /** Positive magnitude; [direction] carries the sign. */
    val amount: Double = 0.0,
    /** [BankBook.DEBIT] or [BankBook.CREDIT]. */
    val direction: String = BankBook.DEBIT,
    /** Running balance after this transaction, when the statement had a balance column. */
    val balance: Double? = null,
    /** UPI / NEFT / IMPS / ATM…, extracted from the narration. */
    val mode: String? = null,
    /** P2M (merchant) / P2A / P2P (person). */
    val channel: String? = null,
    /** RRN / UTR / cheque number. */
    val reference: String? = null,
    /** Counterparty name. */
    val party: String? = null,
    /** The free-text remark the payer typed. */
    val remark: String? = null,
    /** Counterparty's bank, when the narration names it. */
    val bankName: String? = null,
    val category: String = BankBook.CAT_OTHER,
    val fingerprint: String = "",
    /** Imported / last-edited at. */
    val timestamp: Long = 0L
)

/**
 * The [BankTxnEntity] vocabulary. Persisted strings that cross the `.sxv`
 * boundary — constants, not enums, as everywhere else in the format. The
 * canonical DEBIT/CREDIT strings originate in the statement engine's
 * `BankVocab` (the parser decides them); these aliases keep data-layer code
 * reading naturally without importing across packages.
 */
object BankBook {
    const val DEBIT = "DEBIT"
    const val CREDIT = "CREDIT"
    const val CAT_OTHER = "Other"
}

fun BankTxnEntity.isCredit(): Boolean = direction == BankBook.CREDIT

/** Positive for money in, negative for money out — a plain sum gives the net. */
fun BankTxnEntity.signedAmount(): Double = if (isCredit()) amount else -amount

/** What a list row leads with: the party if one was extracted, else the narration. */
fun BankTxnEntity.displayParty(): String =
    party?.takeIf { it.isNotBlank() } ?: narration.take(48).ifBlank { "Transaction" }

fun List<BankTxnEntity>.totalIn(): Double = filter { it.isCredit() }.sumOf { it.amount }
fun List<BankTxnEntity>.totalOut(): Double = filterNot { it.isCredit() }.sumOf { it.amount }

/** Book names present, most recently touched first. */
fun List<BankTxnEntity>.bankBooks(): List<String> =
    sortedByDescending { it.timestamp }.map { it.book }.filter { it.isNotBlank() }.distinct()
