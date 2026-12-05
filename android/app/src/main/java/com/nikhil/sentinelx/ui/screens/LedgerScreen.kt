package com.nikhil.sentinelx.ui.screens

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nikhil.sentinelx.data.TransactionEntity
import com.nikhil.sentinelx.ui.components.*
import com.nikhil.sentinelx.ui.theme.*
import com.nikhil.sentinelx.viewmodel.VaultViewModel
import java.text.SimpleDateFormat
import java.util.*

// Obsidian Court surfaces: black glass, static gold hairlines on rows, the molten
// edge kept for the balance sheet and its two value tiles.
private val LedgerGlass = Brush.linearGradient(listOf(ObsidianGlassTop, ObsidianGlassBottom))
private val LedgerHairline = GoldTarnished.copy(alpha = 0.12f)

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun LedgerScreen(
    vViewModel: VaultViewModel = viewModel(),
    onAddClick: () -> Unit,
    onEditClick: () -> Unit,
    onGraphClick: () -> Unit
) {
    val transactions  by vViewModel.filteredTransactions.collectAsState()
    val netBalance    by vViewModel.netBalance.collectAsState()
    val activeAccount by vViewModel.activeAccount.collectAsState()

    val totalIn  = transactions.filter { it.isIncoming }.sumOf { it.amount }
    val totalOut = transactions.filter { !it.isIncoming }.sumOf { it.amount }

    var txToDelete     by remember { mutableStateOf<TransactionEntity?>(null) }
    var showDatePicker by remember { mutableStateOf(false) }
    var billUris       by remember { mutableStateOf<String?>(null) }

    // The sheet's under-glow breathes on the shared clock; read only in draw.
    val reduce = rememberReduceMotion()
    val ambientPulse = rememberClockPhase(3_000, frozen = reduce, swing = true)

    val listState = rememberLazyListState()
    val scrollAware = rememberScrollAware()

    SentinelBackground {
        Scaffold(
            modifier = Modifier.nestedScroll(scrollAware.connection),
            containerColor = Color.Transparent,
            floatingActionButton = {
                AnimatedVisibility(
                    visible = scrollAware.visible,
                    enter = scaleIn(SentinelMotion.arrive(), initialScale = 0.5f) + fadeIn(SentinelMotion.default()),
                    exit = scaleOut(SentinelMotion.default(), targetScale = 0.5f) + fadeOut(SentinelMotion.default())
                ) {
                    PremiumFab(Icons.Default.Add) { vViewModel.selectTransaction(null); onAddClick() }
                }
            }
        ) { padding ->
            LazyColumn(
                modifier = Modifier.padding(padding).fillMaxSize().padding(horizontal = 20.dp),
                state = listState,
                contentPadding = PaddingValues(bottom = 100.dp)
            ) {
                item {
                    Spacer(Modifier.height(48.dp))

                    // ── Account header row ─────────────────────────────────
                    Row(
                        Modifier.fillMaxWidth().collapseOnScroll(listState).staggeredEntrance(0),
                        Arrangement.SpaceBetween, Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                activeAccount?.name?.uppercase() ?: "ACCOUNT",
                                style = TextStyle(brush = GoldInscription),
                                fontSize = 26.sp,
                                fontWeight = FontWeight.ExtraBold,
                                fontFamily = CinzelFamily,
                                letterSpacing = 1.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                "TRANSACTION LEDGER",
                                color = TextSubtle, fontSize = 10.sp,
                                fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold, letterSpacing = 3.sp
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        // Graph button
                        Box(
                            Modifier.size(44.dp)
                                .pressable(pressScale = 0.9f) { onGraphClick() }
                                .clip(RoundedCornerShape(12.dp))
                                .background(LedgerGlass)
                                .border(1.dp, GoldTarnished.copy(0.22f), RoundedCornerShape(12.dp)),
                            Alignment.Center
                        ) {
                            Icon(Icons.Default.ShowChart, null, tint = MoltenGold, modifier = Modifier.size(22.dp))
                        }
                    }

                    Spacer(Modifier.height(20.dp))

                    // ── Balance sheet ──────────────────────────────────────
                    // Gold odometer digits over a dark glass sheet; the digits
                    // turn red, and the under-glow with them, only in deficit.
                    val sheetShape = RoundedCornerShape(24.dp)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .staggeredEntrance(1)
                            .tiltOnTouch(4f)
                            .clip(sheetShape)
                            .background(LedgerGlass)
                            .drawBehind {
                                val glow = if (netBalance >= 0) MoltenGold else ExpenseRed
                                drawRect(
                                    Brush.radialGradient(
                                        listOf(glow.copy(0.07f * (0.8f + 0.3f * ambientPulse.value)), Color.Transparent),
                                        center = Offset(size.width / 2, size.height),
                                        radius = size.width * 0.8f
                                    )
                                )
                                drawRect(
                                    Brush.radialGradient(
                                        listOf(GoldDim.copy(0.28f), Color.Transparent),
                                        center = Offset(size.width * 0.15f, 0f),
                                        radius = size.width * 0.65f
                                    )
                                )
                            }
                            .moltenEdge(24.dp, rest = GoldTarnished.copy(0.16f))
                    ) {
                        Text(
                            "ᛚ",
                            modifier = Modifier.align(Alignment.TopEnd).padding(end = 18.dp, top = 2.dp),
                            color = GoldTarnished.copy(alpha = 0.08f),
                            fontSize = 60.sp,
                            fontFamily = CinzelFamily
                        )
                        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 26.dp)) {
                            Text(
                                "CURRENT BALANCE",
                                color = GoldTarnished, fontSize = 11.sp,
                                fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold, letterSpacing = 3.sp
                            )
                            Spacer(Modifier.height(8.dp))
                            val isPos = netBalance >= 0
                            RollingMoneyText(
                                amount = kotlin.math.abs(netBalance),
                                prefix = if (isPos) "₹" else "-₹",
                                style = TextStyle(
                                    fontSize = 34.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace
                                ),
                                color = if (isPos) GoldIce else ExpenseRed
                            )
                            Spacer(Modifier.height(14.dp))
                            Box(
                                Modifier.fillMaxWidth(0.55f).height(1.dp).background(
                                    Brush.horizontalGradient(listOf(GoldTarnished.copy(0.45f), Color.Transparent))
                                )
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                if (isPos) "IN THE BLACK" else "IN DEFICIT",
                                color = if (isPos) TextSubtle else ExpenseRed.copy(0.75f),
                                fontSize = 10.sp,
                                fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold, letterSpacing = 2.sp
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))

                    // In / Out value tiles
                    Row(
                        Modifier.fillMaxWidth().staggeredEntrance(2),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        LedgerStatCard("INCOME", totalIn, IncomeGreen, Modifier.weight(1f), rune = "ᚠ", edgeOffset = 0.33f)
                        LedgerStatCard("EXPENSES", totalOut, ExpenseRed, Modifier.weight(1f), rune = "ᚦ", edgeOffset = 0.66f)
                    }

                    Spacer(Modifier.height(20.dp))

                    // ── Filters ────────────────────────────────────────────
                    OutlinedTextField(
                        value = vViewModel.filterQuery,
                        onValueChange = { vViewModel.filterQuery = it },
                        placeholder = { Text("Search transactions...", color = TextMuted, fontSize = 16.sp) },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        textStyle = TextStyle(color = TextParchment, fontFamily = CormorantFamily, fontWeight = FontWeight.SemiBold, fontSize = 17.sp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = GoldTarnished.copy(0.7f), unfocusedBorderColor = GoldDark.copy(0.3f),
                            focusedTextColor = TextParchment, unfocusedTextColor = TextParchment,
                            cursorColor = MoltenGold,
                            focusedContainerColor = ObsidianGlassTop, unfocusedContainerColor = ObsidianGlassBottom
                        ),
                        leadingIcon = { Icon(Icons.Default.Search, null, tint = GoldTarnished.copy(0.6f), modifier = Modifier.size(18.dp)) },
                        trailingIcon = {
                            if (vViewModel.filterQuery.isNotEmpty())
                                Icon(Icons.Default.Close, null, tint = GoldTarnished, modifier = Modifier.size(16.dp).clickable { vViewModel.filterQuery = "" })
                        }
                    )

                    Spacer(Modifier.height(10.dp))

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        LedgerChip("ALL", vViewModel.filterType == null) { vViewModel.filterType = null }
                        LedgerChip("IN", vViewModel.filterType == true, IncomeGreen) { vViewModel.filterType = true }
                        LedgerChip("OUT", vViewModel.filterType == false, ExpenseRed) { vViewModel.filterType = false }
                        Spacer(Modifier.weight(1f))
                        val dated = vViewModel.filterStartDate != null
                        Box(
                            Modifier.size(36.dp).clip(CircleShape)
                                .background(LedgerGlass)
                                .background(if (dated) CyanGlow.copy(0.08f) else Color.Transparent)
                                .border(1.dp, if (dated) CyanGlow.copy(0.5f) else GoldTarnished.copy(0.18f), CircleShape)
                                .clickable { showDatePicker = true },
                            Alignment.Center
                        ) {
                            Icon(Icons.Default.DateRange, null, tint = if (dated) CyanGlow else GoldTarnished.copy(0.6f), modifier = Modifier.size(16.dp))
                        }
                        Text(
                            "CLEAR",
                            color = ExpenseRed.copy(0.75f), fontSize = 10.sp,
                            fontFamily = CinzelFamily, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp,
                            modifier = Modifier.clickable { vViewModel.clearFilters() }.padding(horizontal = 4.dp, vertical = 8.dp)
                        )
                    }

                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        AmountFilterField("MIN ₹", vViewModel.filterMinAmount, Modifier.weight(1f)) { vViewModel.filterMinAmount = it }
                        AmountFilterField("MAX ₹", vViewModel.filterMaxAmount, Modifier.weight(1f)) { vViewModel.filterMaxAmount = it }
                    }

                    Spacer(Modifier.height(22.dp))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "TRANSACTIONS",
                            color = GoldTarnished, fontSize = 11.sp,
                            fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold, letterSpacing = 3.sp
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "${transactions.size}",
                            color = TextSubtle, fontSize = 11.sp,
                            fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold
                        )
                        Spacer(Modifier.width(12.dp))
                        Box(
                            Modifier.weight(1f).height(1.dp).background(
                                Brush.horizontalGradient(listOf(GoldTarnished.copy(0.3f), Color.Transparent))
                            )
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                }

                if (transactions.isEmpty()) {
                    item {
                        val filtering = vViewModel.filterQuery.isNotEmpty() || vViewModel.filterType != null ||
                            vViewModel.filterStartDate != null || vViewModel.filterMinAmount != null ||
                            vViewModel.filterMaxAmount != null
                        Box(Modifier.fillMaxWidth().padding(vertical = 40.dp), Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("ᛚ", color = GoldDark.copy(0.35f), fontSize = 64.sp, fontFamily = CinzelFamily)
                                Spacer(Modifier.height(10.dp))
                                Text(
                                    if (filtering) "NO ENTRY MATCHES" else "THE LEDGER IS BLANK",
                                    color = TextSubtle, fontSize = 13.sp,
                                    fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold, letterSpacing = 3.sp
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    if (filtering) "Loosen the filters, or clear them." else "Inscribe the first transaction with the + below.",
                                    color = TextMuted, fontSize = 15.sp, textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }

                // Transaction rows with swipe-to-dismiss. animateItem() springs rows
                // into place when a filter narrows the list and fades removals out.
                itemsIndexed(transactions, key = { _, it -> it.id }) { idx, tx ->
                    val dismissState = rememberSwipeToDismissBoxState(
                        confirmValueChange = { value ->
                            when (value) {
                                SwipeToDismissBoxValue.StartToEnd -> { vViewModel.selectTransaction(tx); onEditClick(); false }
                                SwipeToDismissBoxValue.EndToStart -> { txToDelete = tx; false }
                                else -> false
                            }
                        }
                    )
                    SwipeToDismissBox(
                        state = dismissState,
                        backgroundContent = { SwipeBackground(dismissState) },
                        modifier = Modifier
                            .animateItem(placementSpec = SentinelMotion.default())
                            .staggeredEntrance(idx + 3)
                    ) {
                        PremiumTransactionRow(tx = tx, onViewBills = { billUris = it })
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }
        }

        if (billUris != null) BillViewerPortal(uris = billUris!!, onDismiss = { billUris = null })

        if (showDatePicker) {
            val state = rememberDateRangePickerState()
            val pickerColors = DatePickerDefaults.colors(
                containerColor = ObsidianGlassBottom,
                titleContentColor = GoldTarnished,
                headlineContentColor = TextParchment,
                weekdayContentColor = TextSubtle,
                subheadContentColor = TextSubtle,
                navigationContentColor = GoldTarnished,
                yearContentColor = TextParchment,
                currentYearContentColor = GoldBright,
                selectedYearContentColor = ObsidianVoid,
                selectedYearContainerColor = GoldTarnished,
                dayContentColor = TextParchment,
                selectedDayContentColor = ObsidianVoid,
                selectedDayContainerColor = GoldTarnished,
                todayContentColor = GoldBright,
                todayDateBorderColor = GoldTarnished,
                dayInSelectionRangeContentColor = GoldIce,
                dayInSelectionRangeContainerColor = GoldDim.copy(0.7f),
                dividerColor = GoldTarnished.copy(0.15f)
            )
            DatePickerDialog(
                onDismissRequest = { showDatePicker = false },
                confirmButton = {
                    TextButton({ vViewModel.filterStartDate = state.selectedStartDateMillis; vViewModel.filterEndDate = state.selectedEndDateMillis; showDatePicker = false }) {
                        Text("SEAL DATES", color = GoldTarnished, fontFamily = CinzelFamily, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                    }
                },
                dismissButton = {
                    TextButton({ showDatePicker = false }) {
                        Text("CANCEL", color = TextSubtle, fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp)
                    }
                },
                modifier = Modifier.border(1.dp, Brush.linearGradient(listOf(GoldTarnished.copy(0.4f), GoldDark.copy(0.1f))), RoundedCornerShape(28.dp)),
                shape = RoundedCornerShape(28.dp),
                colors = pickerColors
            ) {
                DateRangePicker(state = state, modifier = Modifier.weight(1f), showModeToggle = false,
                    title = {
                        Text(
                            "SELECT DATE RANGE",
                            style = TextStyle(brush = GoldInscription),
                            modifier = Modifier.padding(16.dp),
                            fontSize = 12.sp, fontFamily = CinzelFamily, fontWeight = FontWeight.Bold, letterSpacing = 2.sp
                        )
                    },
                    headline = null,
                    colors = pickerColors
                )
            }
        }

        if (txToDelete != null) {
            SentinelConfirmDelete(
                itemName = txToDelete?.title ?: "",
                onConfirm = { txToDelete?.let { vViewModel.deleteTransaction(it) }; txToDelete = null },
                onDismiss = { txToDelete = null }
            )
        }
    }
}

/**
 * An income or expense value tile: Obsidian glass, molten edge, the rune engraved
 * in the corner, and the sum rolling as an odometer in the flow's own colour.
 */
@Composable
fun LedgerStatCard(
    label: String,
    amount: Double,
    color: Color,
    modifier: Modifier,
    rune: String? = null,
    edgeOffset: Float = 0f
) {
    ObsidianTile(label = label, modifier = modifier, rune = rune, edgeOffset = edgeOffset) {
        RollingMoneyText(
            amount = amount,
            fractionDigits = 0,
            style = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace),
            color = color
        )
    }
}

@Composable
fun LedgerChip(text: String, selected: Boolean, color: Color = GoldTarnished, onClick: () -> Unit) {
    // Selection glides between states instead of blinking: a tinted wash over the
    // glass, the edge warming to the chip's own colour.
    val wash by animateColorAsState(if (selected) color.copy(0.15f) else Color.Transparent, SentinelMotion.default(), label = "chipBg")
    val edge by animateColorAsState(if (selected) color.copy(0.55f) else GoldTarnished.copy(0.14f), SentinelMotion.default(), label = "chipEdge")
    val textColor by animateColorAsState(if (selected) color else TextSubtle, SentinelMotion.default(), label = "chipText")
    Box(
        Modifier
            .pressable(pressScale = 0.92f, onClick = onClick)
            .clip(RoundedCornerShape(10.dp))
            .background(LedgerGlass)
            .background(wash)
            .border(1.dp, edge, RoundedCornerShape(10.dp))
            .padding(horizontal = 14.dp, vertical = 7.dp)
    ) {
        Text(
            text,
            color = textColor, fontSize = 11.sp,
            fontFamily = CinzelFamily,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
            letterSpacing = 1.5.sp
        )
    }
}

@Composable
fun LedgerFilterChip(text: String, selected: Boolean, onClick: () -> Unit) = LedgerChip(text, selected, onClick = onClick)

/**
 * The compact MIN / MAX amount field. Same value contract as before
 * (`value?.toString()` in, `toDoubleOrNull()` out); drawn as a glass slot so the
 * text sits cleanly inside a 48 dp row at a readable size.
 */
@Composable
fun AmountFilterField(label: String, value: Double?, modifier: Modifier, onValueChange: (Double?) -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val edge by animateColorAsState(
        if (focused) GoldTarnished.copy(0.7f) else GoldDark.copy(0.3f), SentinelMotion.default(), label = "amountEdge"
    )
    val shape = RoundedCornerShape(12.dp)
    val text = value?.toString() ?: ""
    BasicTextField(
        value = text,
        onValueChange = { onValueChange(it.toDoubleOrNull()) },
        modifier = modifier.height(48.dp),
        singleLine = true,
        textStyle = TextStyle(color = TextParchment, fontFamily = CormorantFamily, fontWeight = FontWeight.SemiBold, fontSize = 16.sp),
        cursorBrush = SolidColor(MoltenGold),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        interactionSource = interaction,
        decorationBox = { inner ->
            Box(
                Modifier
                    .fillMaxSize()
                    .clip(shape)
                    .background(LedgerGlass)
                    .border(1.dp, edge, shape)
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                if (text.isEmpty()) {
                    Text(
                        label,
                        color = TextMuted, fontSize = 11.sp,
                        fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold, letterSpacing = 1.5.sp
                    )
                }
                inner()
            }
        }
    )
}

@Composable
fun PremiumTransactionRow(tx: TransactionEntity, onViewBills: (String) -> Unit) {
    val sdf = SimpleDateFormat("dd MMM · hh:mm a", Locale.getDefault())
    val color = if (tx.isIncoming) IncomeGreen else ExpenseRed
    val hasReceipt = !tx.billImageUris.isNullOrBlank()
    val shape = RoundedCornerShape(16.dp)

    // Many on screen at once: glass with a static hairline, the flow colour as a
    // rail and in the category bubble — no sweeping edge per row.
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(LedgerGlass)
            .border(1.dp, LedgerHairline, shape)
            .drawBehind {
                drawRect(
                    Brush.verticalGradient(listOf(color.copy(0.7f), color.copy(0.12f))),
                    topLeft = Offset(0f, 0f),
                    size = Size(3.dp.toPx(), size.height)
                )
            }
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Category bubble
        Box(
            Modifier.size(40.dp).clip(RoundedCornerShape(12.dp))
                .background(color.copy(0.10f))
                .border(1.dp, color.copy(0.22f), RoundedCornerShape(12.dp)),
            Alignment.Center
        ) {
            Icon(
                if (tx.isIncoming) Icons.Default.ArrowDownward else Icons.Default.ArrowUpward,
                null, tint = color, modifier = Modifier.size(20.dp)
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(tx.title, color = TextParchment, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sdf.format(Date(tx.timestamp)), color = TextSubtle, fontSize = 14.sp, maxLines = 1)
        }
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(
                "${if (tx.isIncoming) "+" else "-"}₹${"%,.2f".format(tx.amount)}",
                color = color, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, fontFamily = CinzelFamily,
                maxLines = 1
            )
            if (tx.isSettled) {
                Text("SETTLED", color = TextMuted, fontSize = 10.sp, fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold, letterSpacing = 1.5.sp)
            } else {
                Text(
                    tx.category.uppercase(),
                    color = GoldTarnished.copy(0.6f), fontSize = 10.sp,
                    fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold, letterSpacing = 1.5.sp,
                    maxLines = 1
                )
            }
        }
        if (hasReceipt) {
            Spacer(Modifier.width(10.dp))
            Box(
                Modifier.size(34.dp)
                    .pressable(pressScale = 0.85f) { onViewBills(tx.billImageUris!!) }
                    .clip(CircleShape)
                    .background(color.copy(0.10f))
                    .border(1.dp, color.copy(0.25f), CircleShape),
                Alignment.Center
            ) {
                Icon(Icons.Default.ReceiptLong, null, tint = color, modifier = Modifier.size(16.dp))
            }
        }
    }
}

@Composable
fun SwipeBackground(state: SwipeToDismissBoxState) {
    val dir = state.dismissDirection
    // The action icon pops and the hand feels a tick the moment the drag
    // crosses the commit threshold — the drag itself tells you what release
    // will do, before you release.
    val view = androidx.compose.ui.platform.LocalView.current
    val engaged = state.targetValue != SwipeToDismissBoxValue.Settled
    val iconScale by animateFloatAsState(
        if (engaged) 1.25f else 0.8f, SentinelMotion.arrive(), label = "swipeIcon"
    )
    LaunchedEffect(engaged) { if (engaged) com.nikhil.sentinelx.util.SentinelHaptics.tick(view) }
    val tint = if (dir == SwipeToDismissBoxValue.StartToEnd) CyanGlow else ExpenseRed
    Box(
        Modifier.fillMaxSize().clip(RoundedCornerShape(16.dp))
            .background(tint.copy(0.15f))
            .border(1.dp, tint.copy(0.25f), RoundedCornerShape(16.dp)),
        Alignment.Center
    ) {
        Row(Modifier.fillMaxSize().padding(horizontal = 24.dp), if (dir == SwipeToDismissBoxValue.StartToEnd) Arrangement.Start else Arrangement.End, Alignment.CenterVertically) {
            Icon(
                if (dir == SwipeToDismissBoxValue.StartToEnd) Icons.Default.Edit else Icons.Default.Delete,
                null,
                tint = tint,
                modifier = Modifier.graphicsLayer { scaleX = iconScale; scaleY = iconScale }
            )
        }
    }
}

@Composable
fun BalanceOrb(balance: Double, accountName: String) {
    // Kept for back compat; delegates to inline display
    Text("₹${"%,.2f".format(balance)}", color = if (balance >= 0) GoldIce else ExpenseRed, fontSize = 28.sp, fontWeight = FontWeight.SemiBold, fontFamily = CinzelFamily)
}

@Composable
fun SummaryItem(label: String, amount: Double, color: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, color = TextSubtle, fontSize = 10.sp, fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold, letterSpacing = 1.5.sp)
        Text("₹${"%,.2f".format(amount)}", color = color, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, fontFamily = CinzelFamily)
    }
}

// BillViewerPortal moved to ui/components/SentinelComponents.kt — it is called from
// this screen and another, and shared composables do not live in screen files.
