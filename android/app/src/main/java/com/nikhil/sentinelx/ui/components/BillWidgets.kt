package com.nikhil.sentinelx.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.nikhil.sentinelx.data.*
import com.nikhil.sentinelx.ui.theme.*
import com.nikhil.sentinelx.util.UpiApp
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

private val shortDay = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)

fun billAccent(type: String): Color = when (type.uppercase()) {
    Bills.TYPE_ELECTRICITY -> AmberWarn
    Bills.TYPE_WIFI -> CyanGlow
    Bills.TYPE_PHONE -> IncomeGreen
    Bills.TYPE_GAS -> ExpenseRed
    Bills.TYPE_WATER -> CyanSoft
    Bills.TYPE_RENT -> GoldTarnished
    Bills.TYPE_TV -> PurpleMystic
    else -> GoldBright
}

fun billIcon(type: String): ImageVector = when (type.uppercase()) {
    Bills.TYPE_ELECTRICITY -> Icons.Default.Bolt
    Bills.TYPE_WIFI -> Icons.Default.Wifi
    Bills.TYPE_PHONE -> Icons.Default.Phone
    Bills.TYPE_GAS -> Icons.Default.LocalFireDepartment
    Bills.TYPE_WATER -> Icons.Default.WaterDrop
    Bills.TYPE_RENT -> Icons.Default.Home
    Bills.TYPE_TV -> Icons.Default.Tv
    else -> Icons.Default.ReceiptLong
}

/** Black glass, top-left to bottom-right: every row, chip and tile about bills. */
val BillGlass = Brush.linearGradient(listOf(ObsidianGlassTop, ObsidianGlassBottom))

/** Small engraved caps, the label voice of the bills screens. */
@Composable
fun BillCaps(text: String, color: Color, size: Int = 10, modifier: Modifier = Modifier) {
    Text(
        text, color = color, fontSize = size.sp, letterSpacing = 1.2.sp, modifier = modifier,
        fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis
    )
}

@Composable
fun BillTypeBubble(type: String, size: Dp = 38.dp, dim: Boolean = false) {
    val accent = billAccent(type)
    Box(
        Modifier.size(size).clip(RoundedCornerShape(size * 0.3f))
            .background(Brush.linearGradient(listOf(accent.copy(if (dim) 0.08f else 0.22f), accent.copy(0.05f))))
            .border(1.dp, accent.copy(if (dim) 0.16f else 0.34f), RoundedCornerShape(size * 0.3f)),
        contentAlignment = Alignment.Center
    ) { Icon(billIcon(type), null, tint = accent.copy(if (dim) 0.6f else 1f), modifier = Modifier.size(size * 0.5f)) }
}

/** A chip that is either on or off: filters, repeats, apps. */
@Composable
fun BillChip(label: String, active: Boolean, tint: Color, icon: ImageVector? = null, onClick: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Row(
        Modifier
            .pressable(pressScale = 0.95f, onClick = onClick)
            .clip(shape)
            .background(if (active) Brush.linearGradient(listOf(tint.copy(0.22f), tint.copy(0.07f))) else BillGlass)
            .border(1.dp, if (active) tint.copy(0.6f) else GoldTarnished.copy(0.14f), shape)
            .padding(horizontal = 11.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            Icon(icon, null, tint = if (active) tint else TextSubtle, modifier = Modifier.size(13.dp))
            Spacer(Modifier.width(6.dp))
        }
        BillCaps(label.uppercase(), if (active) tint else TextSubtle)
    }
}

// ── One type at a glance ─────────────────────────────────────────────────────

/**
 * What a type's own view opens with: its colour and glyph, the figures that matter for
 * it (units and rate for power, days a cylinder lasts, when the agreement ends) and what
 * the last months cost.
 */
@Composable
fun BillTypeHero(type: String, bills: List<BillEntity>, today: Long, modifier: Modifier = Modifier) {
    val accent = billAccent(type)
    val stats = remember(bills, type, today) { billInsights(type, bills, today) }
    val months = remember(bills, today) { monthlyTotals(bills, today) }
    Box(
        modifier.fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(BillGlass)
            .background(Brush.radialGradient(listOf(accent.copy(0.16f), Color.Transparent), center = Offset(0f, 0f), radius = 700f))
            .moltenEdge(18.dp, rest = accent.copy(0.28f))
    ) {
        Icon(
            billIcon(type), null, tint = accent.copy(0.06f),
            modifier = Modifier.align(Alignment.TopEnd).offset(x = 18.dp, y = (-14).dp).size(130.dp)
        )
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                BillTypeBubble(type, 40.dp)
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(
                        Bills.label(type), color = TextParchment, fontSize = 19.sp,
                        fontFamily = CinzelFamily, fontWeight = FontWeight.Bold
                    )
                    val open = bills.count { !it.isPaid() }
                    Text(
                        "${bills.size} bill${if (bills.size == 1) "" else "s"}" + if (open > 0) " · $open to pay" else " · all paid",
                        color = if (open > 0) accent else TextSubtle, fontSize = 14.sp
                    )
                }
            }
            if (stats.isNotEmpty()) {
                Spacer(Modifier.height(16.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    stats.forEach { s ->
                        Column(Modifier.weight(1f)) {
                            BillCaps(s.label, TextSubtle, 9)
                            Spacer(Modifier.height(3.dp))
                            Text(
                                s.value, color = GoldIce, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                fontSize = if (s.value.length > 9) 15.sp else 18.sp,
                                fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
            if (months.count { it.second > 0 } >= 2) {
                Spacer(Modifier.height(16.dp))
                BillBars(months, accent)
            }
        }
    }
}

/** Monthly totals as bars that rise into place, the newest one lit. */
@Composable
fun BillBars(months: List<Pair<YearMonth, Double>>, accent: Color) {
    val reduce = rememberReduceMotion()
    val rise = remember(months) { Animatable(if (reduce) 1f else 0f) }
    LaunchedEffect(months) { rise.animateTo(1f, SentinelMotion.gentle()) }
    val top = months.maxOf { it.second }.coerceAtLeast(1.0)
    val lit = months.indexOfLast { it.second > 0 }
    Canvas(Modifier.fillMaxWidth().height(54.dp)) {
        val slot = size.width / months.size
        val bar = (slot * 0.62f).coerceAtMost(30.dp.toPx())
        months.forEachIndexed { i, (_, total) ->
            val x = slot * i + (slot - bar) / 2
            val h = if (total <= 0) 2.dp.toPx() else ((total / top).toFloat() * size.height * rise.value).coerceAtLeast(4.dp.toPx())
            val on = i == lit
            drawRoundRect(
                if (total <= 0) Brush.verticalGradient(listOf(GoldTarnished.copy(0.14f), GoldTarnished.copy(0.14f)))
                else Brush.verticalGradient(
                    listOf(accent.copy(if (on) 0.95f else 0.42f), accent.copy(if (on) 0.35f else 0.10f)),
                    startY = size.height - h, endY = size.height
                ),
                topLeft = Offset(x, size.height - h), size = Size(bar, h), cornerRadius = CornerRadius(4.dp.toPx())
            )
        }
    }
    Spacer(Modifier.height(5.dp))
    Row(Modifier.fillMaxWidth()) {
        months.forEachIndexed { i, (m, _) ->
            Text(
                m.format(DateTimeFormatter.ofPattern("MMM", Locale.ENGLISH)),
                color = if (i == lit) accent else TextMuted, fontSize = 12.sp,
                textAlign = TextAlign.Center, modifier = Modifier.weight(1f), maxLines = 1
            )
        }
    }
}

/** This month split by type: one bar, one colour each, named underneath. */
@Composable
fun BillSplitBar(bills: List<BillEntity>, modifier: Modifier = Modifier) {
    val split = remember(bills) {
        bills.groupBy { BillProfiles.of(it.billType).type }.mapValues { (_, b) -> b.sumOf { it.amount } }
            .filterValues { it > 0 }.toList().sortedByDescending { it.second }
    }
    if (split.size < 2) return
    val total = split.sumOf { it.second }
    Column(modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().height(7.dp).clip(CircleShape), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            split.forEach { (type, sum) ->
                Box(Modifier.weight((sum / total).toFloat().coerceAtLeast(0.02f)).fillMaxHeight().background(billAccent(type).copy(0.8f)))
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            split.forEach { (type, sum) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(6.dp).clip(CircleShape).background(billAccent(type)))
                    Spacer(Modifier.width(5.dp))
                    Text("${Bills.label(type)} ${billMoney(sum)}", color = TextSubtle, fontSize = 14.sp, maxLines = 1)
                }
            }
        }
    }
}

// ── Coming up ────────────────────────────────────────────────────────────────

/** A bill that has not come yet: a ghost of a row, dashed until it is real. */
@Composable
fun UpcomingBillCard(item: UpcomingBill, today: Long, modifier: Modifier = Modifier, onAdd: () -> Unit) {
    val bill = item.draft
    val accent = billAccent(bill.billType)
    Row(
        modifier.fillMaxWidth()
            .pressable(onClick = onAdd)
            .clip(RoundedCornerShape(14.dp))
            .background(accent.copy(0.03f))
            .drawBehind {
                drawRoundRect(
                    accent.copy(0.32f), cornerRadius = CornerRadius(14.dp.toPx()),
                    style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 9f)))
                )
            }
            .padding(horizontal = 13.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        BillTypeBubble(bill.billType, 34.dp, dim = true)
        Spacer(Modifier.width(11.dp))
        Column(Modifier.weight(1f)) {
            Text(
                listOfNotNull(bill.provider, bill.connectionTag()).joinToString(" · "),
                color = TextParchment.copy(0.85f), fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            val late = bill.dueDate < today
            Text(
                (if (late) "Expected " else "Around ") + businessDateOf(bill.dueDate).format(shortDay) + " · usually ${billMoney(item.usual)}",
                color = TextSubtle, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(10.dp))
        BillCaps("ADD", accent, 11)
    }
}

/** The bill that was half-written when the vault sealed itself, or was backed out of. */
@Composable
fun UnfinishedBillCard(title: String, type: String, onContinue: () -> Unit, onDiscard: () -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(BillGlass)
            .moltenEdge(14.dp, rest = GoldTarnished.copy(0.30f))
            .padding(start = 13.dp, top = 6.dp, bottom = 6.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        BillTypeBubble(type, 30.dp)
        Spacer(Modifier.width(11.dp))
        Column(Modifier.weight(1f)) {
            Text("Not saved yet", color = TextSubtle, fontSize = 13.sp)
            Text(title, color = TextParchment, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        BillTextButton("DISCARD", TextSubtle, onDiscard)
        BillTextButton("CONTINUE", MoltenGold, onContinue)
    }
}

@Composable
fun BillTextButton(label: String, color: Color, onClick: () -> Unit) {
    Box(Modifier.pressable(pressScale = 0.94f, onClick = onClick).padding(horizontal = 10.dp, vertical = 12.dp)) { BillCaps(label, color, 11) }
}

/** The one gold button of a bill dialog. */
@Composable
fun BillPrimaryButton(label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier.pressable(onClick = onClick)
            .clip(RoundedCornerShape(12.dp))
            .background(Brush.linearGradient(listOf(GoldBright, GoldTarnished)))
            .padding(horizontal = 16.dp, vertical = 13.dp),
        contentAlignment = Alignment.Center
    ) { BillCaps(label, ObsidianVoid, 12) }
}

// ── Paying ───────────────────────────────────────────────────────────────────

/**
 * Pay this bill, or put it on AutoPay, in a UPI app on this phone.
 *
 * With a UPI ID the app opens with payee and amount filled in. Without one (an electricity
 * board has no UPI ID of its own; UPI apps reach it through their Bills section) the bill's
 * number is copied and the app opened. Either way the money moves there, on the user's PIN.
 */
@Composable
fun BillPayDialog(
    bill: BillEntity,
    today: Long,
    apps: List<UpiApp>,
    onPay: (UpiApp) -> Unit,
    onOpen: (UpiApp, autopay: Boolean) -> Unit,
    onCopy: (String) -> Unit,
    onMarkPaid: () -> Unit,
    onAutopay: (String?) -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        BillPaySheet(bill, today, apps, onPay, onOpen, onCopy, onMarkPaid, onAutopay, onDismiss)
    }
}

@Composable
fun BillPaySheet(
    bill: BillEntity,
    today: Long,
    apps: List<UpiApp>,
    onPay: (UpiApp) -> Unit,
    onOpen: (UpiApp, autopay: Boolean) -> Unit,
    onCopy: (String) -> Unit,
    onMarkPaid: () -> Unit,
    onAutopay: (String?) -> Unit,
    onDismiss: () -> Unit
) {
    val accent = billAccent(bill.billType)
    val profile = BillProfiles.of(bill.billType)
    val details = bill.detailMap()
    val payable = bill.upiLink() != null
    val on = bill.isAutopay()
    var autopayTab by remember { mutableStateOf(false) }
    val company = bill.provider.ifBlank { Bills.label(bill.billType) }
    val refName = profile.refLabel.lowercase().replaceFirstChar { it.uppercase() }

    Column(
        Modifier.padding(horizontal = 18.dp, vertical = 24.dp).widthIn(max = 460.dp).fillMaxWidth()
            .popIn()
            .clip(RoundedCornerShape(24.dp))
            .background(ObsidianInk)
            .background(Brush.radialGradient(listOf(accent.copy(0.14f), Color.Transparent), center = Offset(0f, 0f), radius = 800f))
            .border(1.dp, accent.copy(0.35f), RoundedCornerShape(24.dp))
            .verticalScroll(rememberScrollState())
            .padding(20.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            BillTypeBubble(bill.billType, 42.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(company, color = TextParchment, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(dueInWords(bill.dueDate, today).replaceFirstChar { it.uppercase() }, color = if (bill.isOverdue(today)) ExpenseRed else TextSubtle, fontSize = 15.sp)
            }
            Text(
                billMoney(bill.amount), style = TextStyle(brush = GoldInscription), fontSize = 24.sp,
                fontFamily = CinzelFamily, fontWeight = FontWeight.Bold, maxLines = 1
            )
        }
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BillChip("Pay now", !autopayTab, accent) { autopayTab = false }
            BillChip(if (on) "AutoPay is on" else "AutoPay", autopayTab, accent, Icons.Default.Autorenew) { autopayTab = true }
        }
        Spacer(Modifier.height(16.dp))

        if (!autopayTab) {
            if (payable) {
                Text(
                    "Pick your UPI app. It opens with ${billMoney(bill.amount)} filled in: check the name it shows, then enter your PIN there.",
                    color = TextSubtle, fontSize = 16.sp, lineHeight = 21.sp
                )
                Spacer(Modifier.height(12.dp))
                CopyLine("UPI ID", details.getValue(BillKeys.UPI_ID), onCopy)
                Spacer(Modifier.height(14.dp))
                UpiAppRow(apps, onPay)
                Spacer(Modifier.height(10.dp))
                Text(
                    "If your app refuses a payment started from here, copy the UPI ID and pay it there.",
                    color = TextMuted, fontSize = 14.sp, lineHeight = 18.sp
                )
            } else {
                Text(
                    if (profile.upiAutopay && bill.refNo != null) "Your UPI app pays $company from its Bills section. Pick the app: the number below is copied, ready to paste."
                    else "Add a UPI ID to this bill and the amount and name will be filled in for you. Or just open your UPI app.",
                    color = TextSubtle, fontSize = 16.sp, lineHeight = 21.sp
                )
                if (bill.refNo != null) {
                    Spacer(Modifier.height(12.dp))
                    CopyLine(refName, bill.refNo, onCopy)
                }
                Spacer(Modifier.height(14.dp))
                UpiAppRow(apps) { onOpen(it, false) }
            }
            Spacer(Modifier.height(18.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                BillTextButton("CLOSE", TextSubtle, onDismiss)
                Spacer(Modifier.weight(1f))
                BillPrimaryButton("MARK AS PAID", onClick = onMarkPaid)
            }
        } else if (on) {
            val where = details[BillKeys.AUTOPAY_APP]
            Text(
                "On" + (where?.let { " in $it" } ?: "") + (details[BillKeys.AUTOPAY_LIMIT]?.toDoubleOrNull()?.let { ", up to ${billMoney(it)}" } ?: "") + ".",
                color = IncomeGreen, fontSize = 18.sp, fontWeight = FontWeight.SemiBold
            )
            bill.autopayWarning()?.let {
                Spacer(Modifier.height(6.dp))
                Text("$it.", color = AmberWarn, fontSize = 15.sp, lineHeight = 20.sp)
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "This app can't see your payments, so after the due date it asks you whether it went through. Turning it off here doesn't stop the payments: cancel AutoPay ${where?.let { "in $it" } ?: "where you set it up"} too.",
                color = TextSubtle, fontSize = 15.sp, lineHeight = 20.sp
            )
            Spacer(Modifier.height(18.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                BillTextButton("CLOSE", TextSubtle, onDismiss)
                Spacer(Modifier.weight(1f))
                BillTextButton("TURN OFF HERE", ExpenseRed) { onAutopay(null) }
            }
        } else {
            if (profile.upiAutopay) {
                PayStep(1, "Open your UPI app below and find AutoPay or Bills." + if (bill.refNo != null) " Your number is copied for you." else "")
                PayStep(2, "Pick ${Bills.label(bill.billType)}, then $company, and paste the number.")
                PayStep(3, "Turn AutoPay on, set the most it may take, and approve it with your UPI PIN.")
                Spacer(Modifier.height(4.dp))
                Text(
                    "Some companies start it from their own app or website instead. The request then shows up in your UPI app.",
                    color = TextMuted, fontSize = 14.sp, lineHeight = 18.sp
                )
                if (bill.refNo != null) {
                    Spacer(Modifier.height(12.dp))
                    CopyLine(refName, bill.refNo, onCopy)
                }
                Spacer(Modifier.height(14.dp))
                UpiAppRow(apps) { onOpen(it, true) }
            } else {
                Text(
                    "UPI AutoPay is set up by companies, so it doesn't cover rent to a person. Your bank's app can send the same amount every month as a standing instruction. Set that up there, then turn this on so the bill knows.",
                    color = TextSubtle, fontSize = 16.sp, lineHeight = 21.sp
                )
            }
            Spacer(Modifier.height(18.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                BillTextButton("CLOSE", TextSubtle, onDismiss)
                Spacer(Modifier.weight(1f))
                BillPrimaryButton("IT'S ALREADY ON") { onAutopay(if (profile.upiAutopay) "" else "Bank") }
            }
        }
    }
}

@Composable
private fun PayStep(n: Int, text: String) {
    Row(Modifier.padding(bottom = 9.dp)) {
        Text("$n", color = MoltenGold, fontSize = 16.sp, fontFamily = CinzelFamily, fontWeight = FontWeight.Bold, modifier = Modifier.width(22.dp))
        Text(text, color = TextParchment, fontSize = 16.sp, lineHeight = 21.sp)
    }
}

@Composable
private fun CopyLine(label: String, value: String, onCopy: (String) -> Unit) {
    var copied by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(12.dp)).background(BillGlass)
            .border(1.dp, GoldTarnished.copy(0.16f), RoundedCornerShape(12.dp))
            .padding(start = 14.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, color = TextSubtle, fontSize = 13.sp)
            Text(value, color = TextParchment, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        BillTextButton(if (copied) "COPIED" else "COPY", if (copied) IncomeGreen else MoltenGold) { onCopy(value); copied = true }
    }
}

@Composable
private fun UpiAppRow(apps: List<UpiApp>, onPick: (UpiApp) -> Unit) {
    if (apps.isEmpty()) {
        Text("No UPI app found on this phone.", color = AmberWarn, fontSize = 15.sp)
        return
    }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        apps.forEach { app ->
            Column(
                Modifier.width(76.dp).pressable(pressScale = 0.93f) { onPick(app) }
                    .clip(RoundedCornerShape(14.dp)).background(BillGlass)
                    .border(1.dp, GoldTarnished.copy(0.18f), RoundedCornerShape(14.dp))
                    .padding(vertical = 11.dp, horizontal = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (app.icon != null) Image(app.icon, null, Modifier.size(34.dp).clip(RoundedCornerShape(9.dp)))
                else Box(Modifier.size(34.dp).clip(RoundedCornerShape(9.dp)).background(GoldDim))
                Spacer(Modifier.height(6.dp))
                Text(app.label, color = TextParchment, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Asked once the user is back from the UPI app and the vault is open again. */
@Composable
fun PaymentCheckCard(title: String, amount: Double, app: String, autopay: Boolean, outcome: UpiOutcome, onAnswer: (Boolean) -> Unit) {
    Column(
        Modifier.padding(24.dp).widthIn(max = 420.dp).fillMaxWidth()
            .popIn()
            .clip(RoundedCornerShape(24.dp)).background(ObsidianInk)
            .background(Brush.radialGradient(listOf(IncomeGreen.copy(0.12f), Color.Transparent), center = Offset(0f, 0f), radius = 700f))
            .border(1.dp, GoldTarnished.copy(0.30f), RoundedCornerShape(24.dp))
            .padding(22.dp)
    ) {
        Text(
            if (autopay) "Is AutoPay on now?" else "Did it go through?",
            style = TextStyle(brush = GoldInscription), fontSize = 20.sp, fontFamily = CinzelFamily, fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(8.dp))
        Text(
            when {
                autopay -> "$title, in $app."
                outcome == UpiOutcome.PAID -> "$app says ${billMoney(amount)} to $title was paid."
                outcome == UpiOutcome.FAILED -> "$app says ${billMoney(amount)} to $title did not go through."
                else -> "${billMoney(amount)} to $title, in $app."
            },
            color = if (outcome == UpiOutcome.FAILED && !autopay) ExpenseRed else TextParchment, fontSize = 17.sp, lineHeight = 23.sp
        )
        Spacer(Modifier.height(18.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            BillTextButton("NOT YET", TextSubtle) { onAnswer(false) }
            Spacer(Modifier.weight(1f))
            BillPrimaryButton(if (autopay) "YES, IT'S ON" else "YES, MARK PAID") { onAnswer(true) }
        }
    }
}
