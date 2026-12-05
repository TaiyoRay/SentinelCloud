package com.nikhil.sentinelx.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LocalFireDepartment
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.ReceiptLong
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material.icons.filled.WaterDrop
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nikhil.sentinelx.data.BillEntity
import com.nikhil.sentinelx.data.Bills
import com.nikhil.sentinelx.data.billFilenames
import com.nikhil.sentinelx.data.businessDateOf
import com.nikhil.sentinelx.data.isOverdue
import com.nikhil.sentinelx.data.isPaid
import com.nikhil.sentinelx.data.todayBusinessDate
import com.nikhil.sentinelx.ui.components.RollingMoneyText
import com.nikhil.sentinelx.ui.theme.*
import com.nikhil.sentinelx.util.SentinelHaptics
import com.nikhil.sentinelx.viewmodel.VaultViewModel
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

private val monthTitle = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)
private val dueShort = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)

internal fun billAccent(type: String): Color = when (type.uppercase()) {
    Bills.TYPE_ELECTRICITY -> AmberWarn
    Bills.TYPE_WIFI -> CyanGlow
    Bills.TYPE_PHONE -> IncomeGreen
    Bills.TYPE_GAS -> ExpenseRed
    Bills.TYPE_WATER -> CyanSoft
    Bills.TYPE_RENT -> GoldTarnished
    Bills.TYPE_TV -> PurpleMystic
    else -> GoldBright
}

internal fun billIcon(type: String): ImageVector = when (type.uppercase()) {
    Bills.TYPE_ELECTRICITY -> Icons.Default.Bolt
    Bills.TYPE_WIFI -> Icons.Default.Wifi
    Bills.TYPE_PHONE -> Icons.Default.Phone
    Bills.TYPE_GAS -> Icons.Default.LocalFireDepartment
    Bills.TYPE_WATER -> Icons.Default.WaterDrop
    Bills.TYPE_RENT -> Icons.Default.Home
    Bills.TYPE_TV -> Icons.Default.Tv
    else -> Icons.Default.ReceiptLong
}

/** Black glass, top-left to bottom-right — every row, chip and tile on this screen. */
private val billGlass = Brush.linearGradient(listOf(ObsidianGlassTop, ObsidianGlassBottom))

/**
 * Household bills, grouped by the month they fall due. The one-tap action is
 * the circle on each row: marking a bill paid stamps today as the payment
 * date. Deliberately not fed into the Ledger or Wealth Vision — the cash-book
 * rule; bills paid from tracked accounts would double-count.
 */
@Composable
fun BillsScreen(
    vViewModel: VaultViewModel = viewModel(),
    onAddBill: () -> Unit,
    onEditBill: () -> Unit,
    onBack: () -> Unit
) {
    val view = LocalView.current
    val all by vViewModel.allBills.collectAsState()
    var typeFilter by remember { mutableStateOf<String?>(null) }
    var statusFilter by remember { mutableStateOf<String?>(null) }

    val today = todayBusinessDate()
    val filtered = remember(all, typeFilter, statusFilter) {
        all.asSequence()
            .filter { typeFilter == null || it.billType.equals(typeFilter, true) }
            .filter { statusFilter == null || it.status == statusFilter }
            .sortedWith(
                compareByDescending<BillEntity> { YearMonth.from(businessDateOf(it.dueDate)) }
                    .thenBy { it.isPaid() }
                    .thenByDescending { it.dueDate }
            )
            .toList()
    }
    val byMonth = remember(filtered) { filtered.groupBy { YearMonth.from(businessDateOf(it.dueDate)) } }

    val unpaid = all.filterNot { it.isPaid() }
    val overdueCount = unpaid.count { it.isOverdue(today) }

    val listState = rememberLazyListState()
    val scrollAware = rememberScrollAware()

    SentinelBackground {
        Box(Modifier.fillMaxSize().nestedScroll(scrollAware.connection)) {
            Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
                Spacer(Modifier.height(50.dp))

                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, "Back", tint = GoldTarnished)
                    }
                    Spacer(Modifier.weight(1f))
                    Text("ᛚ", color = GoldTarnished.copy(0.08f), fontSize = 34.sp, fontFamily = CinzelFamily)
                }

                Column(Modifier.collapseOnScroll(listState)) {
                    Text(
                        "BILLS",
                        style = TextStyle(brush = GoldInscription),
                        fontSize = 30.sp,
                        fontWeight = FontWeight.ExtraBold, fontFamily = CinzelFamily,
                        letterSpacing = 3.sp
                    )
                    Text(
                        if (all.isEmpty()) "DUES, REMEMBERED"
                        else "${all.size} BILLS · ${unpaid.size} UNPAID" +
                            (if (overdueCount > 0) " · $overdueCount OVERDUE" else ""),
                        color = if (overdueCount > 0) ExpenseRed else TextSubtle,
                        fontSize = 10.sp, letterSpacing = 2.5.sp,
                        fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold
                    )
                }

                Spacer(Modifier.height(14.dp))

                // Totals — three engraved tiles; values sit on a common baseline.
                Row(
                    Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    BillStatTile("Unpaid", "ᛒ", 0f, Modifier.weight(1f)) {
                        BillTileMoney(unpaid.sumOf { it.amount }, AmberWarn)
                    }
                    BillStatTile("Overdue", "ᛀ", 0.33f, Modifier.weight(1f)) {
                        Text(
                            "$overdueCount",
                            color = if (overdueCount > 0) ExpenseRed else TextSubtle,
                            fontSize = 20.sp, fontWeight = FontWeight.SemiBold, fontFamily = CinzelFamily,
                            maxLines = 1
                        )
                    }
                    BillStatTile("Paid this month", "ᛟ", 0.66f, Modifier.weight(1f)) {
                        BillTileMoney(
                            all.filter {
                                it.isPaid() && it.paidDate
                                    ?.let { d -> YearMonth.from(businessDateOf(d)) == YearMonth.from(businessDateOf(today)) } == true
                            }.sumOf { it.amount },
                            IncomeGreen
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))

                // Filters
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    BillFilterChip("ALL", typeFilter == null, GoldTarnished) { typeFilter = null }
                    Bills.TYPES.forEach { type ->
                        Spacer(Modifier.width(6.dp))
                        BillFilterChip(Bills.label(type).uppercase(), typeFilter == type, billAccent(type)) {
                            typeFilter = if (typeFilter == type) null else type
                        }
                    }
                    // A hairline between the type chips and the status chips.
                    Spacer(Modifier.width(7.dp))
                    Box(Modifier.width(1.dp).height(18.dp).background(GoldTarnished.copy(0.22f)))
                    Spacer(Modifier.width(7.dp))
                    BillFilterChip("UNPAID", statusFilter == Bills.UNPAID, AmberWarn) {
                        statusFilter = if (statusFilter == Bills.UNPAID) null else Bills.UNPAID
                    }
                    Spacer(Modifier.width(6.dp))
                    BillFilterChip("PAID", statusFilter == Bills.PAID, IncomeGreen) {
                        statusFilter = if (statusFilter == Bills.PAID) null else Bills.PAID
                    }
                }

                Spacer(Modifier.height(8.dp))

                if (filtered.isEmpty()) {
                    Column(
                        Modifier.fillMaxSize().padding(bottom = 90.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Text("ᛚ", color = GoldDark.copy(0.35f), fontSize = 64.sp, fontFamily = CinzelFamily)
                        Spacer(Modifier.height(12.dp))
                        Text(
                            if (all.isEmpty()) "NO BILLS YET" else "NO MATCHES",
                            color = TextSubtle, fontSize = 14.sp, letterSpacing = 3.sp,
                            fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            if (all.isEmpty()) "Add electricity, Wi-Fi and phone bills once —\nthen just mark them paid each month"
                            else "Try a different filter",
                            color = TextMuted, fontSize = 15.sp, lineHeight = 20.sp,
                            textAlign = TextAlign.Center
                        )
                    }
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize()
                    ) {
                        var index = 0
                        byMonth.forEach { (month, bills) ->
                            item(key = "month-$month") {
                                Row(
                                    Modifier.fillMaxWidth()
                                        .animateItem(placementSpec = SentinelMotion.default())
                                        .padding(top = 16.dp, bottom = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        month.format(monthTitle).uppercase(),
                                        color = GoldTarnished, fontSize = 11.sp,
                                        fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold,
                                        letterSpacing = 2.5.sp
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Box(
                                        Modifier.weight(1f).height(1.dp).background(
                                            Brush.horizontalGradient(listOf(GoldTarnished.copy(0.28f), Color.Transparent))
                                        )
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Text(
                                        "₹" + "%,.0f".format(bills.sumOf { it.amount }),
                                        color = TextSubtle, fontSize = 11.sp,
                                        fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                            items(bills, key = { it.id }) { bill ->
                                BillRow(
                                    bill = bill,
                                    today = today,
                                    entranceIndex = index++,
                                    onTogglePaid = {
                                        SentinelHaptics.tick(view)
                                        vViewModel.setBillPaid(bill, !bill.isPaid())
                                    },
                                    onClick = {
                                        vViewModel.selectedBillForEdit = bill
                                        onEditBill()
                                    }
                                )
                            }
                        }
                        item { Spacer(Modifier.height(110.dp)) }
                    }
                }
            }

            AnimatedVisibility(
                visible = scrollAware.visible,
                enter = scaleIn(SentinelMotion.arrive()),
                exit = scaleOut(SentinelMotion.default()),
                modifier = Modifier.align(Alignment.BottomEnd).padding(24.dp)
            ) {
                com.nikhil.sentinelx.ui.components.PremiumFab(Icons.Default.Add) {
                    vViewModel.selectedBillForEdit = null
                    onAddBill()
                }
            }
        }
    }
}

/**
 * A summary tile: [ObsidianTile] glass with its molten edge, the value pushed to
 * the foot so all three tiles read along one line even when a label wraps.
 */
@Composable
private fun BillStatTile(
    label: String,
    rune: String,
    edgeOffset: Float,
    modifier: Modifier = Modifier,
    value: @Composable () -> Unit
) {
    ObsidianTile(label = label, modifier = modifier.fillMaxHeight(), rune = rune, edgeOffset = edgeOffset) {
        Spacer(Modifier.weight(1f))
        value()
    }
}

/**
 * Money in a third-width tile: the odometer, monospace, stepping its size down as
 * the figure grows so a six-digit total still fits a narrow phone.
 */
@Composable
private fun BillTileMoney(amount: Double, color: Color) {
    val chars = ("₹" + "%,.0f".format(amount)).length
    RollingMoneyText(
        amount = amount,
        style = TextStyle(
            fontSize = (112f / chars).coerceIn(10f, 16f).sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace
        ),
        color = color,
        fractionDigits = 0
    )
}

@Composable
private fun BillFilterChip(label: String, active: Boolean, tint: Color, onClick: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Box(
        Modifier
            .pressable(pressScale = 0.95f, onClick = onClick)
            .clip(shape)
            .background(
                if (active) Brush.linearGradient(listOf(tint.copy(0.20f), tint.copy(0.07f)))
                else billGlass
            )
            .border(1.dp, if (active) tint.copy(0.55f) else GoldTarnished.copy(0.14f), shape)
            .padding(horizontal = 11.dp, vertical = 8.dp)
    ) {
        Text(
            label, color = if (active) tint else TextSubtle,
            fontSize = 10.sp, letterSpacing = 1.2.sp,
            fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

@Composable
private fun androidx.compose.foundation.lazy.LazyItemScope.BillRow(
    bill: BillEntity,
    today: Long,
    entranceIndex: Int,
    onTogglePaid: () -> Unit,
    onClick: () -> Unit
) {
    val accent = billAccent(bill.billType)
    val overdue = bill.isOverdue(today)
    val paid = bill.isPaid()
    val shape = RoundedCornerShape(14.dp)
    // The rail on the left edge carries the row's state at a glance:
    // red when overdue, green once paid, the bill type's colour otherwise.
    val rail = when {
        overdue -> ExpenseRed
        paid -> IncomeGreen.copy(0.55f)
        else -> accent.copy(0.55f)
    }
    // The toggle fills with a spring that pops past full — the paid stamp landing.
    val fill by animateFloatAsState(if (paid) 1f else 0f, SentinelMotion.arrive(), label = "paid")

    Row(
        Modifier
            .fillMaxWidth()
            .animateItem(placementSpec = SentinelMotion.default())
            .staggeredEntrance(entranceIndex)
            .padding(vertical = 4.dp)
            .pressable(onClick = onClick)
            .clip(shape)
            .background(billGlass)
            .drawBehind { drawRect(rail, size = Size(3.dp.toPx(), size.height)) }
            .border(
                1.dp,
                if (overdue) ExpenseRed.copy(0.4f) else GoldTarnished.copy(0.12f),
                shape
            )
            .padding(start = 14.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Paid toggle — the daily interaction.
        Box(
            Modifier.size(26.dp)
                .pressable(pressScale = 0.85f, onClick = onTogglePaid)
                .clip(CircleShape)
                .background(ObsidianInk)
                .background(IncomeGreen.copy(alpha = fill.coerceIn(0f, 1f)))
                .border(
                    1.dp,
                    when {
                        paid -> IncomeGreen
                        overdue -> ExpenseRed.copy(0.6f)
                        else -> GoldTarnished.copy(0.35f)
                    },
                    CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            if (paid) Text(
                "✓", color = ObsidianVoid, fontSize = 14.sp, fontWeight = FontWeight.Black,
                modifier = Modifier.graphicsLayer { scaleX = fill; scaleY = fill }
            )
        }
        Spacer(Modifier.width(10.dp))

        Box(
            Modifier.size(34.dp).clip(RoundedCornerShape(10.dp))
                .background(accent.copy(0.12f))
                .border(1.dp, accent.copy(0.22f), RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(billIcon(bill.billType), null, tint = accent, modifier = Modifier.size(17.dp))
        }
        Spacer(Modifier.width(10.dp))

        Column(Modifier.weight(1f)) {
            Text(
                bill.provider.ifBlank { Bills.label(bill.billType) },
                color = TextParchment, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            Text(
                listOfNotNull(
                    Bills.label(bill.billType),
                    bill.refNo?.takeIf { it.isNotBlank() },
                    "🖼".takeIf { bill.billFilenames().isNotEmpty() }
                ).joinToString(" · "),
                color = TextMuted, fontSize = 14.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(8.dp))

        Column(horizontalAlignment = Alignment.End) {
            Text(
                "₹" + "%,.0f".format(bill.amount),
                color = if (paid) TextSubtle else accent,
                fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                fontFamily = CinzelFamily, maxLines = 1
            )
            when {
                paid -> Text(
                    "PAID" + (bill.paidDate?.let { " " + businessDateOf(it).format(dueShort) } ?: ""),
                    color = IncomeGreen, fontSize = 9.sp, letterSpacing = 0.8.sp,
                    fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold, maxLines = 1
                )
                overdue -> Text(
                    "OVERDUE · ${businessDateOf(bill.dueDate).format(dueShort)}",
                    color = ExpenseRed, fontSize = 9.sp, letterSpacing = 0.8.sp,
                    fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold, maxLines = 1
                )
                else -> Text(
                    "due ${businessDateOf(bill.dueDate).format(dueShort)}",
                    color = TextSubtle, fontSize = 14.sp, maxLines = 1
                )
            }
        }
    }
}
