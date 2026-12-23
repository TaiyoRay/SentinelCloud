package com.nikhil.sentinelx.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * One household bill — electricity, Wi-Fi, phone, gas, water, rent or other,
 * one record per billing cycle. Mirrored property-for-property in
 * `SentinelXDesktop/.../core/format/MasterBackup.kt` — the field names are the
 * wire format.
 *
 * Follows the cash book's contracts: [dueDate]/[paidDate] are business dates
 * (UTC midnight, `normaliseToBusinessDate`), and there is **deliberately no
 * unique index** — two identical bills are legitimate (two SIMs on the same
 * plan, due the same day) and REPLACE would silently merge them. The merge
 * identity in both apps' `VaultMerge` is the content tuple
 * (type + provider + due date + amount + ref), the cash book's convention.
 */
@Entity(
    tableName = "bills",
    indices = [
        Index(value = ["dueDate"]),
        Index(value = ["billType"])
    ]
)
data class BillEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    /** One of [Bills.TYPES]; free text still renders under the OTHER styling. */
    val billType: String = Bills.TYPE_OTHER,
    /** Who the bill is from — "MSEB", "Airtel Fiber", the landlord's name. */
    val provider: String = "",
    /** Consumer / account number printed on the bill. */
    val refNo: String? = null,
    val amount: Double = 0.0,
    /** Due date, UTC midnight — the business-date convention. */
    val dueDate: Long = 0L,
    /** [Bills.UNPAID] or [Bills.PAID]. */
    val status: String = Bills.UNPAID,
    /** When it was actually paid, UTC midnight; null while unpaid. */
    val paidDate: Long? = null,
    /** Comma-separated image filenames — the photographed bill. */
    val billImageUris: String? = null,
    val notes: String? = null,
    val timestamp: Long = System.currentTimeMillis(),
    /**
     * What this type of bill knows about itself (units, plan, whose number…), how often
     * it comes, and how it is paid: a flat JSON map, see [BillKeys]. Null on every bill
     * saved before it existed, and dropped by older builds.
     */
    val details: String? = null,
    /**
     * Sentinel Cloud sync id: random, the same on every device (the local [id] is not).
     * Null until the first sync gives it one. Never part of a merge identity.
     */
    val uid: String? = null
)

/** The [BillEntity] vocabulary. Persisted strings crossing the `.sxv` boundary — constants, not enums. */
object Bills {
    const val TYPE_ELECTRICITY = "ELECTRICITY"
    const val TYPE_WIFI = "WIFI"
    const val TYPE_PHONE = "PHONE"
    const val TYPE_GAS = "GAS"
    const val TYPE_WATER = "WATER"
    const val TYPE_RENT = "RENT"
    const val TYPE_TV = "TV"
    const val TYPE_OTHER = "OTHER"

    val TYPES = listOf(
        TYPE_ELECTRICITY, TYPE_WIFI, TYPE_PHONE, TYPE_GAS, TYPE_WATER, TYPE_RENT, TYPE_TV, TYPE_OTHER
    )

    const val UNPAID = "UNPAID"
    const val PAID = "PAID"

    fun label(type: String): String = when (type) {
        TYPE_ELECTRICITY -> "Electricity"
        TYPE_WIFI -> "Wi-Fi"
        TYPE_PHONE -> "Phone"
        TYPE_GAS -> "Gas"
        TYPE_WATER -> "Water"
        TYPE_RENT -> "Rent"
        TYPE_TV -> "TV / DTH"
        TYPE_OTHER -> "Other"
        else -> type.lowercase().replaceFirstChar { it.uppercase() }
    }
}

fun BillEntity.isPaid(): Boolean = status == Bills.PAID

/** Unpaid and past due. [today] defaults to the current business date. */
fun BillEntity.isOverdue(today: Long = todayBusinessDate()): Boolean =
    !isPaid() && dueDate < today

fun BillEntity.billFilenames(): List<String> =
    billImageUris?.split(',')?.filter { it.isNotBlank() } ?: emptyList()
