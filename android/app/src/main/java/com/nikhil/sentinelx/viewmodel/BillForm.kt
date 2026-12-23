package com.nikhil.sentinelx.viewmodel

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.nikhil.sentinelx.data.*
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * A bill being written. It lives on the ViewModel, not in the screen: the vault seals
 * itself whenever the app is left, and fetching a UPI ID or a photo means leaving. Kept
 * here (in memory only, behind the Seal) the half-written bill is still there afterwards.
 *
 * [source] is the bill being amended, or an unsaved draft (id 0), or null for a blank one.
 */
class BillForm(private val source: BillEntity? = null, startType: String? = null) {

    val isNew = (source?.id ?: 0L) == 0L

    var type by mutableStateOf(source?.billType ?: startType ?: Bills.TYPE_ELECTRICITY)
    var provider by mutableStateOf(source?.provider ?: "")
    var refNo by mutableStateOf(source?.refNo ?: "")
    var amount by mutableStateOf(source?.amount.asTyped())
    var dueText by mutableStateOf(businessDateOf(source?.dueDate ?: todayBusinessDate()).format(typed))
    var paid by mutableStateOf(source?.isPaid() ?: false)
    var notes by mutableStateOf(source?.notes ?: "")
    val photos = mutableStateListOf<String>().apply { addAll(source?.billFilenames().orEmpty()) }
    val details = mutableStateMapOf<String, String>().apply { putAll(source?.detailMap().orEmpty()) }

    val wasPaid get() = source?.isPaid() == true
    val parsedAmount get() = amount.replace(",", "").trim().toDoubleOrNull()?.takeIf { it > 0 }
    val parsedDue: LocalDate? get() = billDate(dueText)
    val repeat get() = details[BillKeys.REPEAT] ?: BillProfiles.of(type).defaultRepeat
    val autopay get() = details[BillKeys.AUTOPAY] == BillKeys.ON

    /** A UPI ID was typed but would not work; blank is fine, it is optional. */
    val badUpiId get() = details[BillKeys.UPI_ID]?.let { parseUpiPayee(it) == null } ?: false
    val canSave get() = provider.isNotBlank() && parsedAmount != null && parsedDue != null && !badUpiId

    fun put(key: String, value: String) { if (value.isBlank()) details.remove(key) else details[key] = value }

    /** Fills everything a known connection already knows, leaving what changes for the user. */
    fun fillFrom(last: BillEntity) {
        val next = last.draftNext()
        provider = next.provider
        refNo = next.refNo ?: ""
        if (amount.isBlank()) amount = next.amount.asTyped()
        dueText = businessDateOf(next.dueDate).format(typed)
        details.clear()
        details.putAll(next.detailMap())
    }

    /** The typed UPI ID, or the one inside a pasted or scanned `upi://` link. */
    fun takeUpi(text: String): Boolean {
        val payee = parseUpiPayee(text) ?: return false
        details[BillKeys.UPI_ID] = payee.id
        if (provider.isBlank()) payee.name?.let { provider = it }
        return true
    }

    /** The bill as it stands. Copies [source], so whatever this form does not show survives. */
    fun toBill(): BillEntity = (source ?: BillEntity()).copy(
        billType = type,
        provider = provider.trim(),
        refNo = refNo.trim().ifBlank { null },
        amount = parsedAmount ?: 0.0,
        dueDate = (parsedDue ?: businessDateOf(todayBusinessDate())).toBusinessDate(),
        status = if (paid) Bills.PAID else Bills.UNPAID,
        paidDate = when {
            !paid -> null
            wasPaid -> source?.paidDate      // already paid: keep the date it was
            else -> todayBusinessDate()
        },
        billImageUris = photos.joinToString(",").ifBlank { null },
        notes = notes.trim().ifBlank { null },
        details = encodeBillDetails(cleanBillDetails(type, assumed() + details.toMap() + (BillKeys.REPEAT to repeat))),
        timestamp = System.currentTimeMillis()
    )

    /** A choice nobody touched is shown on its first option, so that is what gets saved. */
    private fun assumed() = BillProfiles.fields(type, details)
        .mapNotNull { f -> f.options.firstOrNull()?.let { f.key to it.first } }.toMap()

    private fun snapshot() = listOf(type, provider, refNo, amount, dueText, paid, notes, photos.toList(), details.toMap())
    private val start = snapshot()
    val touched get() = snapshot() != start

    private companion object {
        val typed: DateTimeFormatter = DateTimeFormatter.ofPattern("dd/MM/yyyy")
        fun Double?.asTyped(): String = when {
            this == null || this <= 0 -> ""
            this == toLong().toDouble() -> toLong().toString()
            else -> toString()
        }
    }
}
