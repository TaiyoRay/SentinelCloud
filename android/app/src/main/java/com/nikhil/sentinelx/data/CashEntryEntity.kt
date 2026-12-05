package com.nikhil.sentinelx.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.google.gson.JsonParser
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.math.abs

/**
 * One movement of physical cash — the nightly "brought the takings home", the morning
 * "carried them back", or any ordinary balance-sheet line.
 *
 * ⚠️ FIELD NAMES ARE THE WIRE FORMAT. This class is serialised into `.sxv` archives by
 * Gson and mirrored property-for-property by `CashEntryEntity` in the desktop app
 * (`SentinelXDesktop/.../core/format/MasterBackup.kt`). Renaming one here silently
 * breaks the other: the field arrives absent and is filled with a default, losing data
 * with no error anywhere.
 *
 * [amount] is the authoritative figure. Every total, balance and export reads it and
 * never parses [denominations], so a malformed breakdown costs the note-by-note detail
 * and nothing else — the money is still right. That asymmetry is deliberate.
 *
 * **No unique index, on purpose.** Restore wipes every table before importing, so a
 * unique index would buy nothing there, while two genuinely identical entries (same
 * day, same amount, same direction) are perfectly plausible in a cash book and REPLACE
 * would silently merge them. That is the defect already logged against `ledger`'s
 * (accountId,title,amount,timestamp) index; it is not repeated here.
 */
@Entity(
    tableName = "cash_book",
    indices = [
        Index(value = ["entryDate"]),
        Index(value = ["book"])
    ]
)
data class CashEntryEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    /** Free-text book name. A filter tag, not a second table. */
    val book: String = CashBook.DEFAULT_BOOK,
    /** The business date, normalised to UTC midnight by [normaliseToBusinessDate]. */
    val entryDate: Long = 0L,
    /** [CashBook.IN] — cash enters this book's custody — or [CashBook.OUT]. */
    val direction: String = CashBook.IN,
    /** [CashBook.SLOT_EVENING] / [CashBook.SLOT_MORNING] / [CashBook.SLOT_OTHER]. */
    val slot: String = CashBook.SLOT_OTHER,
    val amount: Double = 0.0,
    /** JSON object of denomination to count, e.g. `{"500":12,"200":3}`. Null = no breakdown. */
    val denominations: String? = null,
    val particulars: String = "",
    val countedBy: String = "",
    val verifiedBy: String = "",
    /** [CashBook.STATUS_PENDING] or [CashBook.STATUS_VERIFIED]. */
    val status: String = CashBook.STATUS_PENDING,
    /** Comma-separated internal filenames, same convention as [TransactionEntity.billImageUris]. */
    val slipImageUris: String? = null,
    val notes: String? = null,
    val timestamp: Long = 0L
)

/**
 * The vocabulary of [CashEntryEntity]. Persisted strings that cross the `.sxv`
 * boundary, so constants rather than enums: an enum meeting an unrecognised name from
 * a newer build throws, while an unrecognised string just fails a comparison and falls
 * through to a sane branch.
 */
object CashBook {
    const val DEFAULT_BOOK = "MAIN"

    /** Cash enters this book's custody. In cash-book terms, a receipt (Dr). */
    const val IN = "IN"

    /** Cash leaves this book's custody. In cash-book terms, a payment (Cr). */
    const val OUT = "OUT"

    /** End of day — the takings come home. Pairs with [SLOT_MORNING]. */
    const val SLOT_EVENING = "EVENING"

    /** Start of day — the money goes back to the office. */
    const val SLOT_MORNING = "MORNING"

    /** Anything outside the daily ritual: a mid-day pickup, an ordinary ledger line. */
    const val SLOT_OTHER = "OTHER"

    const val STATUS_PENDING = "PENDING"
    const val STATUS_VERIFIED = "VERIFIED"

    /** Indian notes and coins, highest first. */
    val DENOMINATIONS = listOf(2000, 500, 200, 100, 50, 20, 10, 5, 2, 1)

    /** The six actually in daily circulation. The rest stay folded away until used. */
    val COMMON_DENOMINATIONS = listOf(500, 200, 100, 50, 20, 10)

    /** Rupee amounts land on whole units; this only absorbs Double representation drift. */
    const val EPSILON = 0.005
}

/**
 * Business dates are stored as **UTC midnight**, not local midnight.
 *
 * A cash book's date is a calendar day, not an instant, and local midnight would make
 * the same entry read as a different day on a device in another zone. Anything that
 * formats [CashEntryEntity.entryDate] must therefore format it in UTC — rendering it in
 * the device zone is the one trap here.
 */
fun normaliseToBusinessDate(millis: Long): Long =
    Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()
        .atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

/** The calendar day of a business-date value. Inverse of [normaliseToBusinessDate]. */
fun businessDateOf(millis: Long): LocalDate =
    Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()

fun todayBusinessDate(): Long =
    LocalDate.now().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

fun LocalDate.toBusinessDate(): Long =
    atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

/**
 * Decodes the denomination breakdown. **Never throws** — a corrupt or hand-edited value
 * yields an empty map, which the UI shows as "no breakdown recorded" while
 * [CashEntryEntity.amount] keeps every total correct.
 */
fun decodeDenominations(raw: String?): Map<Int, Int> {
    if (raw.isNullOrBlank()) return emptyMap()
    return runCatching {
        val obj = JsonParser.parseString(raw).asJsonObject
        buildMap {
            obj.entrySet().forEach { (key, value) ->
                val denomination = key.toIntOrNull() ?: return@forEach
                val count = runCatching { value.asInt }.getOrNull() ?: return@forEach
                if (denomination > 0 && count > 0) put(denomination, count)
            }
        }
    }.getOrDefault(emptyMap())
}

/**
 * Encodes a breakdown, or null when nothing was counted. Zero counts are dropped and
 * keys emitted highest-first, so the same tally always produces the same string.
 */
fun Map<Int, Int>.encodeDenominations(): String? {
    val kept = filter { (denomination, count) -> denomination > 0 && count > 0 }
    if (kept.isEmpty()) return null
    return kept.keys.sortedDescending()
        .joinToString(separator = ",", prefix = "{", postfix = "}") { "\"$it\":${kept.getValue(it)}" }
}

fun CashEntryEntity.denominationCounts(): Map<Int, Int> = decodeDenominations(denominations)

fun CashEntryEntity.hasBreakdown(): Boolean = denominationCounts().isNotEmpty()

/** What the notes actually add up to. Zero when no breakdown was recorded. */
fun CashEntryEntity.countedTotal(): Double =
    denominationCounts().entries.sumOf { (denomination, count) -> denomination.toDouble() * count }

/** Counted minus declared. Non-zero means the tally disagrees with the stated amount. */
fun CashEntryEntity.reconciliationDifference(): Double = countedTotal() - amount

/**
 * True when the tally matches the amount — or when there is no tally to check, since a
 * plain balance-sheet line has nothing to reconcile against.
 */
fun CashEntryEntity.isReconciled(): Boolean =
    !hasBreakdown() || abs(reconciliationDifference()) < CashBook.EPSILON

fun CashEntryEntity.isIn(): Boolean = direction == CashBook.IN

fun CashEntryEntity.isVerified(): Boolean = status == CashBook.STATUS_VERIFIED

fun CashEntryEntity.slipFilenames(): List<String> =
    slipImageUris?.split(',')?.filter { it.isNotBlank() } ?: emptyList()

/** Positive for money in, negative for money out, so a plain sum gives the net position. */
fun CashEntryEntity.signedAmount(): Double = if (isIn()) amount else -amount

fun List<CashEntryEntity>.netPosition(): Double = sumOf { it.signedAmount() }

/** Total received — the debit column of a traditional cash book. */
fun List<CashEntryEntity>.totalDebit(): Double = filter { it.isIn() }.sumOf { it.amount }

/** Total paid out — the credit column. */
fun List<CashEntryEntity>.totalCredit(): Double = filterNot { it.isIn() }.sumOf { it.amount }

/**
 * Notes currently held, denomination by denomination: everything that came in less
 * everything that went out. Denominations that net to zero or below are dropped.
 */
fun List<CashEntryEntity>.noteInventory(): Map<Int, Int> {
    val running = mutableMapOf<Int, Int>()
    forEach { entry ->
        val sign = if (entry.isIn()) 1 else -1
        entry.denominationCounts().forEach { (denomination, count) ->
            running[denomination] = (running[denomination] ?: 0) + sign * count
        }
    }
    return running.filterValues { it > 0 }.toSortedMap(compareByDescending { it })
}
