package com.nikhil.sentinelx.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Autorenew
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
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nikhil.sentinelx.data.*
import com.nikhil.sentinelx.ui.components.*
import com.nikhil.sentinelx.ui.theme.*
import com.nikhil.sentinelx.util.SecureClipboard
import com.nikhil.sentinelx.util.SentinelHaptics
import com.nikhil.sentinelx.util.UpiApp
import com.nikhil.sentinelx.util.UpiApps
import com.nikhil.sentinelx.viewmodel.BillForm
import com.nikhil.sentinelx.viewmodel.VaultViewModel
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

private val monthTitle = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)
private val dueShort = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)

/** What the user went to a UPI app to do. */
enum class UpiErrand { PAY, OPEN, SET_UP_AUTOPAY }

/**
 * Household bills. "All" is the month at a glance; picking a type opens that type's own
 * view, with its own figures. Below it: what to pay, soonest first; what is on its way;
 * then what is paid, by month.
 *
 * Deliberately not fed into the Ledger or Wealth Vision, the cash-book rule: bills paid
 * from tracked accounts would be counted twice.
 */
@Composable
fun BillsScreen(
    vViewModel: VaultViewModel = viewModel(),
    onOpenForge: () -> Unit,
    onUpi: (BillEntity, UpiApp, UpiErrand) -> Unit,
    onBack: () -> Unit
) {
    val view = LocalView.current
    val context = LocalContext.current
    val all by vViewModel.allBills.collectAsState()
    var typeFilter by remember { mutableStateOf<String?>(null) }
    var payingId by remember { mutableStateOf<Long?>(null) }

    val today = todayBusinessDate()
    // Types the app has never heard of are shown and filtered as Other.
    fun BillEntity.kind() = BillProfiles.of(billType).type
    val ofType = remember(all, typeFilter) { if (typeFilter == null) all else all.filter { it.kind() == typeFilter } }
    val toPay = remember(ofType) { ofType.filterNot { it.isPaid() }.sortedBy { it.dueDate } }
    val paidByMonth = remember(ofType) {
        ofType.filter { it.isPaid() }.sortedByDescending { it.dueDate }.groupBy { YearMonth.from(businessDateOf(it.dueDate)) }
    }
    val upcoming = remember(ofType, today) { upcomingBills(ofType, today) }
    val counts = remember(all) { all.groupingBy { it.kind() }.eachCount() }

    val unpaid = all.filterNot { it.isPaid() }
    val overdueCount = unpaid.count { it.isOverdue(today) }

    val listState = rememberLazyListState()
    val scrollAware = rememberScrollAware()

    fun openForge(form: BillForm) {
        vViewModel.billForm = form
        onOpenForge()
    }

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

                // Types you have bills for come first; the rest stay one swipe away.
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    BillChip("All", typeFilter == null, GoldTarnished) { typeFilter = null }
                    Bills.TYPES.sortedBy { if (counts[it] != null) 0 else 1 }.forEach { type ->
                        BillChip(Bills.label(type), typeFilter == type, billAccent(type), billIcon(type)) {
                            typeFilter = if (typeFilter == type) null else type
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))

                LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                    val form = vViewModel.billForm
                    if (form != null && form.touched) item(key = "unfinished") {
                        Box(Modifier.animateItem(placementSpec = SentinelMotion.default()).padding(bottom = 10.dp)) {
                            UnfinishedBillCard(
                                form.provider.ifBlank { "${Bills.label(form.type)} bill" }, form.type,
                                onContinue = onOpenForge,
                                onDiscard = { vViewModel.billForm = null }
                            )
                        }
                    }

                    if (ofType.isNotEmpty()) item(key = "glance") {
                        AnimatedContent(
                            targetState = typeFilter,
                            transitionSpec = {
                                (fadeIn(SentinelMotion.default()) + scaleIn(SentinelMotion.default(), initialScale = 0.97f))
                                    .togetherWith(fadeOut(SentinelMotion.default()))
                            },
                            label = "glance"
                        ) { type ->
                            if (type == null) BillOverview(all, today)
                            else BillTypeHero(type, all.filter { it.kind() == type }, today)
                        }
                    }

                    @Composable
                    fun LazyItemScope.Row(bill: BillEntity, index: Int) = BillRow(
                        bill = bill,
                        change = remember(all, bill) { bill.changeFrom(bill.previousIn(all)) },
                        today = today,
                        entranceIndex = index,
                        onTogglePaid = {
                            SentinelHaptics.tick(view)
                            vViewModel.setBillPaid(bill, !bill.isPaid())
                        },
                        onPay = { payingId = bill.id },
                        onClick = { openForge(BillForm(bill)) }
                    )

                    if (toPay.isNotEmpty()) {
                        item(key = "to-pay") { SectionTitle("TO PAY", toPay.sumOf { it.amount }) }
                        itemsIndexed(toPay, key = { _, b -> b.id }) { i, bill -> Row(bill, i) }
                    }
                    if (upcoming.isNotEmpty()) {
                        item(key = "upcoming") { SectionTitle("COMING UP", upcoming.sumOf { it.usual }) }
                        itemsIndexed(upcoming, key = { _, u -> "up-" + u.draft.connection() }) { i, u ->
                            UpcomingBillCard(
                                u, today,
                                Modifier.animateItem(placementSpec = SentinelMotion.default()).staggeredEntrance(toPay.size + i).padding(vertical = 4.dp)
                            ) { openForge(BillForm(u.draft)) }
                        }
                    }
                    var index = toPay.size + upcoming.size
                    paidByMonth.forEach { (month, bills) ->
                        item(key = "month-$month") { SectionTitle(month.format(monthTitle).uppercase(), bills.sumOf { it.amount }) }
                        items(bills, key = { it.id }) { bill -> Row(bill, index++) }
                    }

                    if (ofType.isEmpty()) item(key = "empty") {
                        EmptyBills(typeFilter) { openForge(BillForm(startType = typeFilter)) }
                    }
                    item(key = "foot") { Spacer(Modifier.height(110.dp)) }
                }
            }

            AnimatedVisibility(
                visible = scrollAware.visible,
                enter = scaleIn(SentinelMotion.arrive()),
                exit = scaleOut(SentinelMotion.default()),
                modifier = Modifier.align(Alignment.BottomEnd).padding(24.dp)
            ) {
                PremiumFab(Icons.Default.Add) { openForge(BillForm(startType = typeFilter)) }
            }
        }
    }

    // Looked up live, so turning AutoPay on repaints the sheet; gone if the bill is.
    all.firstOrNull { it.id == payingId }?.let { bill ->
        val apps = remember { UpiApps.installed(context) }
        fun copy(value: String) = SecureClipboard.copySensitive(context, "Bill", value)
        BillPayDialog(
            bill = bill, today = today, apps = apps,
            onPay = { app -> payingId = null; onUpi(bill, app, UpiErrand.PAY) },
            onOpen = { app, autopay ->
                bill.refNo?.let { copy(it) }
                payingId = null
                onUpi(bill, app, if (autopay) UpiErrand.SET_UP_AUTOPAY else UpiErrand.OPEN)
            },
            onCopy = { copy(it); SentinelHaptics.tick(view) },
            onMarkPaid = {
                SentinelHaptics.confirm(view)
                vViewModel.setBillPaid(bill, true)
                payingId = null
            },
            onAutopay = { app -> SentinelHaptics.tick(view); vViewModel.setAutopay(bill, app) },
            onDismiss = { payingId = null }
        )
    }
}

/** Everything at once: what is owed, what is late, what is done, and where the month goes. */
@Composable
private fun BillOverview(all: List<BillEntity>, today: Long) {
    val unpaid = all.filterNot { it.isPaid() }
    val overdue = unpaid.count { it.isOverdue(today) }
    val month = YearMonth.from(businessDateOf(today))
    Column {
        // Values sit on a common baseline.
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BillStatTile("To pay", "ᛒ", 0f, Modifier.weight(1f)) { BillTileMoney(unpaid.sumOf { it.amount }, AmberWarn) }
            BillStatTile("Overdue", "ᛀ", 0.33f, Modifier.weight(1f)) {
                Text(
                    "$overdue", color = if (overdue > 0) ExpenseRed else TextSubtle,
                    fontSize = 20.sp, fontWeight = FontWeight.SemiBold, fontFamily = CinzelFamily, maxLines = 1
                )
            }
            BillStatTile("Paid this month", "ᛟ", 0.66f, Modifier.weight(1f)) {
                BillTileMoney(
                    all.filter { b -> b.isPaid() && b.paidDate?.let { YearMonth.from(businessDateOf(it)) == month } == true }.sumOf { it.amount },
                    IncomeGreen
                )
            }
        }
        BillSplitBar(
            all.filter { YearMonth.from(businessDateOf(it.dueDate)) == month },
            Modifier.padding(top = 14.dp)
        )
    }
}

@Composable
private fun LazyItemScope.SectionTitle(title: String, total: Double) {
    Row(Modifier.fillMaxWidth().animateItem(placementSpec = SentinelMotion.default()).padding(top = 18.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            title, color = GoldTarnished, fontSize = 11.sp,
            fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold, letterSpacing = 2.5.sp
        )
        Spacer(Modifier.width(10.dp))
        Box(Modifier.weight(1f).height(1.dp).background(Brush.horizontalGradient(listOf(GoldTarnished.copy(0.28f), Color.Transparent))))
        Spacer(Modifier.width(10.dp))
        Text(billMoney(total), color = TextSubtle, fontSize = 11.sp, fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun EmptyBills(type: String?, onAdd: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 70.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        if (type == null) Text("ᛚ", color = GoldDark.copy(0.35f), fontSize = 64.sp, fontFamily = CinzelFamily)
        else BillTypeBubble(type, 64.dp)
        Spacer(Modifier.height(14.dp))
        Text(
            if (type == null) "NO BILLS YET" else "NO ${Bills.label(type).uppercase()} BILLS YET",
            color = TextSubtle, fontSize = 14.sp, letterSpacing = 3.sp,
            fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold
        )
        Spacer(Modifier.height(6.dp))
        Text(
            "Add a bill once and mark it paid.\nThe next one then shows up here, already filled in.",
            color = TextMuted, fontSize = 15.sp, lineHeight = 20.sp, textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(18.dp))
        BillPrimaryButton(if (type == null) "ADD A BILL" else "ADD ${Bills.label(type).uppercase()}", onClick = onAdd)
    }
}

/**
 * A summary tile: [ObsidianTile] glass with its molten edge, the value pushed to
 * the foot so all three tiles read along one line even when a label wraps.
 */
@Composable
private fun BillStatTile(label: String, rune: String, edgeOffset: Float, modifier: Modifier = Modifier, value: @Composable () -> Unit) {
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
private fun LazyItemScope.BillRow(
    bill: BillEntity,
    change: String?,
    today: Long,
    entranceIndex: Int,
    onTogglePaid: () -> Unit,
    onPay: () -> Unit,
    onClick: () -> Unit
) {
    val accent = billAccent(bill.billType)
    val paid = bill.isPaid()
    val autopay = bill.isAutopay()
    val overdue = bill.isOverdue(today)
    // Past its date with AutoPay on, it has most likely been paid: ask, don't alarm.
    val check = overdue && autopay
    val warning = bill.autopayWarning()
    val shape = RoundedCornerShape(14.dp)
    // The rail carries the row's state at a glance: red when late, green once paid,
    // the type's own colour otherwise.
    val rail = when {
        check -> AmberWarn
        overdue -> ExpenseRed
        paid -> IncomeGreen.copy(0.55f)
        else -> accent.copy(0.55f)
    }
    // The toggle fills with a spring that pops past full: the paid stamp landing.
    val fill by animateFloatAsState(if (paid) 1f else 0f, SentinelMotion.arrive(), label = "paid")

    Column(
        Modifier
            .fillMaxWidth()
            .animateItem(placementSpec = SentinelMotion.default())
            .staggeredEntrance(entranceIndex)
            .padding(vertical = 4.dp)
            .pressable(onClick = onClick)
            .clip(shape)
            .background(BillGlass)
            .drawBehind { drawRect(rail, size = Size(3.dp.toPx(), size.height)) }
            .border(1.dp, if (overdue && !check) ExpenseRed.copy(0.4f) else GoldTarnished.copy(0.12f), shape)
            .padding(start = 14.dp, end = 12.dp, top = 12.dp, bottom = 12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // Paid toggle: the everyday tap.
            Box(
                Modifier.size(26.dp)
                    .pressable(pressScale = 0.85f, onClick = onTogglePaid)
                    .clip(CircleShape)
                    .background(ObsidianInk)
                    .background(IncomeGreen.copy(alpha = fill.coerceIn(0f, 1f)))
                    .border(1.dp, if (paid) IncomeGreen else if (overdue) rail.copy(0.6f) else GoldTarnished.copy(0.35f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                if (paid) Text(
                    "✓", color = ObsidianVoid, fontSize = 14.sp, fontWeight = FontWeight.Black,
                    modifier = Modifier.graphicsLayer { scaleX = fill; scaleY = fill }
                )
            }
            Spacer(Modifier.width(10.dp))
            BillTypeBubble(bill.billType, 34.dp, dim = paid)
            Spacer(Modifier.width(10.dp))

            Column(Modifier.weight(1f)) {
                Text(
                    bill.provider.ifBlank { Bills.label(bill.billType) },
                    color = if (paid) TextSubtle else TextParchment, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                Text(
                    bill.headline() + if (bill.billFilenames().isNotEmpty()) " · 🖼" else "",
                    color = TextSubtle, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(8.dp))

            Column(horizontalAlignment = Alignment.End) {
                Text(
                    billMoney(bill.amount), color = if (paid) TextSubtle else accent,
                    fontSize = 15.sp, fontWeight = FontWeight.SemiBold, fontFamily = CinzelFamily, maxLines = 1
                )
                if (paid) Text(
                    "paid" + (bill.paidDate?.let { " " + businessDateOf(it).format(dueShort) } ?: ""),
                    color = IncomeGreen, fontSize = 14.sp, maxLines = 1
                )
            }
        }

        // Second line, while there is still something to do.
        if (!paid) {
            Spacer(Modifier.height(9.dp))
            Row(Modifier.padding(start = 36.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    buildAnnotatedString {
                        withStyle(SpanStyle(color = if (check) AmberWarn else if (overdue) ExpenseRed else TextParchment, fontWeight = FontWeight.SemiBold)) {
                            append(if (check) "Was due " + businessDateOf(bill.dueDate).format(dueShort) else dueInWords(bill.dueDate, today).replaceFirstChar { it.uppercase() })
                        }
                        when {
                            check -> append(". Did autopay go through? Tap the circle if it did.")
                            warning != null -> withStyle(SpanStyle(color = AmberWarn)) { append(". $warning.") }
                            change != null -> append(" · " + change.replaceFirstChar { it.lowercase() })
                        }
                    },
                    color = TextSubtle, fontSize = 14.sp, lineHeight = 17.sp,
                    maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                Row(
                    Modifier.pressable(pressScale = 0.93f, onClick = onPay)
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (autopay) IncomeGreen.copy(0.10f) else accent.copy(0.14f))
                        .border(1.dp, if (autopay) IncomeGreen.copy(0.35f) else accent.copy(0.45f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 13.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (autopay) {
                        Icon(Icons.Default.Autorenew, null, tint = IncomeGreen, modifier = Modifier.size(13.dp))
                        Spacer(Modifier.width(5.dp))
                    }
                    BillCaps(if (autopay) "AUTOPAY" else "PAY", if (autopay) IncomeGreen else accent, 11)
                }
            }
        }
    }
}
