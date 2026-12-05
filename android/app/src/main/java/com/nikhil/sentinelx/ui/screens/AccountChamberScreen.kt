package com.nikhil.sentinelx.ui.screens

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nikhil.sentinelx.data.AccountEntity
import com.nikhil.sentinelx.data.VaultSection
import com.nikhil.sentinelx.ui.components.*
import com.nikhil.sentinelx.ui.theme.*
import com.nikhil.sentinelx.viewmodel.VaultViewModel

// Obsidian Court surfaces for this screen: black glass at 160°, static gold hairlines
// on the many rows, the molten edge reserved for the one hero.
private val ChamberGlass = Brush.linearGradient(listOf(ObsidianGlassTop, ObsidianGlassBottom))
private val ChamberHairline = GoldTarnished.copy(alpha = 0.12f)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun AccountChamberScreen(
    vViewModel: VaultViewModel = viewModel(),
    onAccountClick: (Long) -> Unit,
    onAddAccountClick: () -> Unit,
    onTransferImport: () -> Unit = {},
    onTransferExport: () -> Unit = {}
) {
    val accounts       by vViewModel.allAccounts.collectAsState()
    val globalBalance  by vViewModel.globalNetBalance.collectAsState()
    val selectedAccount = vViewModel.selectedAccountForEdit

    var searchQuery     by remember { mutableStateOf("") }
    var isSearchVisible by remember { mutableStateOf(false) }
    var showActionMenu  by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    val filtered = accounts.filter { it.name.contains(searchQuery, ignoreCase = true) }.sortedBy { it.name }

    // Ambient life on the hero reads the shared clock (read only inside draw lambdas,
    // so it never recomposes), and holds still under reduced motion.
    val reduce = rememberReduceMotion()
    val ringTurn    = rememberClockPhase(20_000, frozen = reduce)
    val counterTurn = rememberClockPhase(32_000, frozen = reduce)
    val pulse       = rememberClockPhase(2_800, frozen = reduce, swing = true)

    val listState = rememberLazyListState()
    val scrollAware = rememberScrollAware()

    SentinelBackground {
        Box(Modifier.fillMaxSize().nestedScroll(scrollAware.connection)) {
            LazyColumn(
                Modifier.fillMaxSize().padding(horizontal = 22.dp),
                state = listState,
                contentPadding = PaddingValues(bottom = 120.dp)
            ) {
                item {
                    Spacer(Modifier.height(52.dp))

                    // ── Header ───────────────────────────────────────────────
                    Row(
                        Modifier.fillMaxWidth().collapseOnScroll(listState).staggeredEntrance(0),
                        Arrangement.SpaceBetween, Alignment.Top
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "CORE CHAMBER",
                                style = TextStyle(brush = GoldInscription),
                                fontSize = 26.sp,
                                fontWeight = FontWeight.ExtraBold,
                                fontFamily = CinzelFamily,
                                letterSpacing = 1.5.sp
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                "FINANCIAL SECTORS",
                                color = TextSubtle,
                                fontSize = 10.sp,
                                fontFamily = CinzelFamily,
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = 3.sp
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            VaultTransferButton(VaultSection.LEDGER, vViewModel, onTransferImport, onTransferExport)
                            Spacer(Modifier.width(8.dp))
                            Box(
                                Modifier.size(42.dp)
                                    .pressable(pressScale = 0.9f) { isSearchVisible = !isSearchVisible }
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(ChamberGlass)
                                    .border(
                                        1.dp,
                                        if (isSearchVisible) GoldTarnished.copy(0.55f) else GoldTarnished.copy(0.18f),
                                        RoundedCornerShape(12.dp)
                                    ),
                                Alignment.Center
                            ) {
                                Icon(
                                    Icons.Default.Search, null,
                                    tint = if (isSearchVisible) MoltenGold else GoldTarnished,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(24.dp))

                    // ── Global balance hero ──────────────────────────────────
                    // Black glass with the molten edge; two decorative rings turn
                    // against each other behind the odometer — gold one way, cyan
                    // the other — and a cyan pool breathes up from the foot.
                    val heroShape = RoundedCornerShape(24.dp)
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .staggeredEntrance(1)
                            .tiltOnTouch(4f)
                            .clip(heroShape)
                            .background(ChamberGlass)
                            .drawBehind {
                                val c = Offset(size.width / 2f, size.height / 2f)
                                val r = size.minDimension * 0.45f
                                // Gold ring, clockwise.
                                rotate(ringTurn.value * 360f, c) {
                                    drawCircle(
                                        Brush.sweepGradient(
                                            listOf(Color.Transparent, GoldBright.copy(0.24f), MoltenGold.copy(0.10f), Color.Transparent),
                                            center = c
                                        ),
                                        radius = r, center = c,
                                        style = Stroke(1.dp.toPx())
                                    )
                                }
                                // Cyan ring, counter-clockwise, inside it.
                                rotate(-counterTurn.value * 360f, c) {
                                    drawCircle(
                                        Brush.sweepGradient(
                                            listOf(Color.Transparent, CyanGlow.copy(0.16f), Color.Transparent),
                                            center = c
                                        ),
                                        radius = r * 0.78f, center = c,
                                        style = Stroke(1.dp.toPx())
                                    )
                                }
                                // Gold light from the upper left, cyan breathing from below.
                                drawRect(
                                    Brush.radialGradient(
                                        listOf(GoldDim.copy(0.30f), Color.Transparent),
                                        center = Offset(size.width * 0.18f, 0f),
                                        radius = size.width * 0.7f
                                    )
                                )
                                drawRect(
                                    Brush.radialGradient(
                                        listOf(CyanGlow.copy(0.05f + 0.05f * pulse.value), Color.Transparent),
                                        center = Offset(c.x, size.height),
                                        radius = size.width * 0.8f
                                    )
                                )
                            }
                            .moltenEdge(24.dp, rest = GoldTarnished.copy(0.16f))
                    ) {
                        Text(
                            "ᛚ",
                            modifier = Modifier.align(Alignment.TopEnd).padding(end = 18.dp, top = 4.dp),
                            color = GoldTarnished.copy(alpha = 0.08f),
                            fontSize = 60.sp,
                            fontFamily = CinzelFamily
                        )
                        Column(
                            Modifier.align(Alignment.Center).padding(horizontal = 20.dp, vertical = 32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                "TOTAL NET WORTH",
                                color = GoldTarnished,
                                fontSize = 11.sp,
                                fontFamily = CinzelFamily,
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = 3.sp
                            )
                            Spacer(Modifier.height(10.dp))
                            val isPos = globalBalance >= 0
                            // The net worth *counts* to its new value when a
                            // transaction lands — gold odometer digits over the
                            // glass; red only when the chamber is in deficit.
                            RollingMoneyText(
                                amount = kotlin.math.abs(globalBalance),
                                style = TextStyle(
                                    fontSize = 32.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace
                                ),
                                color = if (isPos) GoldIce else ExpenseRed,
                                modifier = Modifier.drawBehind {
                                    drawRect(
                                        Brush.radialGradient(
                                            listOf((if (isPos) MoltenGold else ExpenseRed).copy(0.10f), Color.Transparent),
                                            center = Offset(size.width / 2f, size.height / 2f),
                                            radius = size.width * 0.6f
                                        )
                                    )
                                }
                            )
                            if (!isPos) {
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    "DEFICIT",
                                    color = ExpenseRed.copy(0.75f),
                                    fontSize = 10.sp,
                                    fontFamily = CinzelFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    letterSpacing = 3.sp
                                )
                            }
                            Spacer(Modifier.height(12.dp))
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "${accounts.size} SECTORS",
                                    color = TextSubtle, fontSize = 10.sp,
                                    fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold, letterSpacing = 2.sp
                                )
                                Text("•", color = GoldDark, fontSize = 12.sp)
                                Text(
                                    "SEALED",
                                    color = CyanGlow.copy(0.7f), fontSize = 10.sp,
                                    fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold, letterSpacing = 2.sp
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(24.dp))

                    // Search bar
                    AnimatedVisibility(
                        isSearchVisible,
                        enter = expandVertically(SentinelMotion.default()) + fadeIn(SentinelMotion.default()),
                        exit  = shrinkVertically(SentinelMotion.default()) + fadeOut(SentinelMotion.default())
                    ) {
                        Column {
                            OutlinedTextField(
                                value = searchQuery,
                                onValueChange = { searchQuery = it },
                                modifier = Modifier.fillMaxWidth(),
                                placeholder = { Text("Filter sectors...", color = TextMuted, fontSize = 16.sp) },
                                textStyle = TextStyle(fontFamily = CormorantFamily, fontWeight = FontWeight.SemiBold, fontSize = 17.sp),
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                colors = chamberFieldColors(),
                                leadingIcon = { Icon(Icons.Default.Search, null, tint = GoldTarnished.copy(0.6f), modifier = Modifier.size(18.dp)) }
                            )
                            Spacer(Modifier.height(16.dp))
                        }
                    }

                    // Section label
                    if (filtered.isNotEmpty()) {
                        Row(
                            Modifier.fillMaxWidth().padding(bottom = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "SECTORS",
                                color = GoldTarnished,
                                fontSize = 11.sp,
                                fontFamily = CinzelFamily,
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = 3.sp
                            )
                            Spacer(Modifier.width(12.dp))
                            Box(
                                Modifier.weight(1f).height(1.dp).background(
                                    Brush.horizontalGradient(listOf(GoldTarnished.copy(0.3f), Color.Transparent))
                                )
                            )
                        }
                    }
                }

                // ── Account list ──────────────────────────────────────────────
                if (filtered.isEmpty()) {
                    item {
                        Box(Modifier.fillMaxWidth().padding(vertical = 56.dp), Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text("ᛚ", color = GoldDark.copy(0.35f), fontSize = 64.sp, fontFamily = CinzelFamily)
                                Spacer(Modifier.height(10.dp))
                                Text(
                                    "NO SECTORS FOUND",
                                    color = TextSubtle,
                                    fontSize = 13.sp,
                                    fontFamily = CinzelFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    letterSpacing = 3.sp
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    if (searchQuery.isBlank()) "Open your first sector with the + below."
                                    else "No sector answers to “$searchQuery”.",
                                    color = TextMuted,
                                    fontSize = 15.sp,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }

                itemsIndexed(filtered, key = { _, it -> it.id }) { idx, account ->
                    val haptic = LocalHapticFeedback.current
                    PremiumAccountTile(
                        account = account,
                        modifier = Modifier
                            .animateItem(placementSpec = SentinelMotion.default())
                            .staggeredEntrance(idx + 2),
                        onClick = { vViewModel.activeAccountId = account.id; onAccountClick(account.id) },
                        onLongClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            vViewModel.selectAccount(account)
                            showActionMenu = true
                        }
                    )
                    Spacer(Modifier.height(10.dp))
                }
            }

            // ── Add FAB ───────────────────────────────────────────────────────
            Box(Modifier.align(Alignment.BottomEnd).padding(24.dp)) {
                AnimatedVisibility(
                    visible = scrollAware.visible,
                    enter = scaleIn(SentinelMotion.arrive(), initialScale = 0.5f) + fadeIn(SentinelMotion.default()),
                    exit = scaleOut(SentinelMotion.default(), targetScale = 0.5f) + fadeOut(SentinelMotion.default())
                ) {
                    PremiumFab(Icons.Default.Add, onAddAccountClick)
                }
            }

            // ── Dialogs ───────────────────────────────────────────────────────
            if (showActionMenu && selectedAccount != null) {
                AccountActionDialog(
                    accountName = selectedAccount.name,
                    onRename = { showActionMenu = false; showRenameDialog = true },
                    onDelete = { showActionMenu = false; showDeleteConfirm = true },
                    onDismiss = { showActionMenu = false; vViewModel.selectAccount(null) }
                )
            }
            if (showRenameDialog && selectedAccount != null) {
                EditAccountDialog(
                    initialName = selectedAccount.name,
                    onDismiss = { showRenameDialog = false; vViewModel.selectAccount(null) },
                    onConfirm = { vViewModel.updateAccount(selectedAccount.copy(name = it)); showRenameDialog = false; vViewModel.selectAccount(null) }
                )
            }
            if (showDeleteConfirm && selectedAccount != null) {
                SentinelConfirmDelete(
                    itemName = selectedAccount.name,
                    onConfirm = { vViewModel.deleteAccount(selectedAccount); showDeleteConfirm = false; vViewModel.selectAccount(null) },
                    onDismiss = { showDeleteConfirm = false; vViewModel.selectAccount(null) }
                )
            }
        }
    }
}

@Composable
fun PremiumAccountTile(account: AccountEntity, modifier: Modifier = Modifier, onClick: () -> Unit, onLongClick: () -> Unit) {
    val accent = remember(account.colorHex) {
        try { Color(android.graphics.Color.parseColor(account.colorHex)) } catch (_: Exception) { CyanGlow }
    }
    val shape = RoundedCornerShape(18.dp)

    // A list row: black glass, a static gold hairline (no sweeping edge on every
    // row), and the sector's own colour kept as a tint — the rail and the avatar.
    Row(
        modifier = modifier
            .fillMaxWidth()
            .pressable(pressScale = 0.97f, onLongClick = onLongClick, onClick = onClick)
            .clip(shape)
            .background(ChamberGlass)
            .border(1.dp, ChamberHairline, shape)
            .drawBehind {
                drawRect(
                    Brush.verticalGradient(listOf(accent.copy(0.75f), accent.copy(0.15f))),
                    topLeft = Offset(0f, 0f),
                    size = Size(3.dp.toPx(), size.height)
                )
            }
            .padding(horizontal = 18.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Avatar
        Box(
            Modifier.size(46.dp).clip(RoundedCornerShape(14.dp))
                .background(accent.copy(0.10f))
                .border(1.dp, accent.copy(0.28f), RoundedCornerShape(14.dp)),
            Alignment.Center
        ) {
            Text(account.name.take(1).uppercase(), color = accent, fontSize = 21.sp, fontWeight = FontWeight.Bold, fontFamily = CinzelFamily)
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                account.name,
                color = TextParchment, fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            Text(
                account.sigilType.uppercase(),
                color = TextSubtle, fontSize = 10.sp,
                fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold, letterSpacing = 2.sp
            )
        }
        Icon(Icons.Default.ChevronRight, null, tint = GoldTarnished.copy(0.45f), modifier = Modifier.size(20.dp))
    }
}

// ── Dialogs ────────────────────────────────────────────────────────────────

@Composable
fun MasterWealthTicker(balance: Double) {
    RollingMoneyText(
        amount = balance,
        style = TextStyle(
            fontSize = 26.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace
        ),
        color = if (balance >= 0) GoldIce else ExpenseRed
    )
}

/** Inline-field colours, matching SentinelTextField: glass containers, gold focus, molten cursor. */
@Composable
private fun chamberFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor      = GoldTarnished.copy(0.7f),
    unfocusedBorderColor    = GoldDark.copy(0.3f),
    focusedTextColor        = TextParchment,
    unfocusedTextColor      = TextParchment,
    cursorColor             = MoltenGold,
    focusedContainerColor   = ObsidianGlassTop,
    unfocusedContainerColor = ObsidianGlassBottom,
    focusedLabelColor       = GoldTarnished,
    unfocusedLabelColor     = TextMuted
)

private val ChamberDialogShape = RoundedCornerShape(24.dp)
private val ChamberDialogEdge = Brush.linearGradient(listOf(GoldTarnished.copy(0.4f), GoldDark.copy(0.1f)))

@Composable
private fun ChamberDialogTitle(text: String) {
    Text(
        text,
        style = TextStyle(brush = GoldInscription),
        fontFamily = CinzelFamily,
        fontSize = 16.sp,
        fontWeight = FontWeight.ExtraBold,
        letterSpacing = 2.sp,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis
    )
}

@Composable
fun EditAccountDialog(initialName: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var name by remember { mutableStateOf(initialName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ObsidianGlassBottom,
        modifier = Modifier.popIn().border(1.dp, ChamberDialogEdge, ChamberDialogShape),
        shape = ChamberDialogShape,
        title = { ChamberDialogTitle("RENAME SECTOR") },
        text = {
            OutlinedTextField(
                value = name, onValueChange = { name = it },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                textStyle = TextStyle(fontFamily = CormorantFamily, fontWeight = FontWeight.SemiBold, fontSize = 17.sp),
                shape = RoundedCornerShape(12.dp),
                colors = chamberFieldColors()
            )
        },
        confirmButton = {
            TextButton({ if (name.isNotBlank()) onConfirm(name) }) {
                Text("UPDATE", color = CyanGlow, fontFamily = CinzelFamily, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
            }
        },
        dismissButton = {
            TextButton(onDismiss) {
                Text("CANCEL", color = TextSubtle, fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp)
            }
        }
    )
}

@Composable
fun AccountActionDialog(accountName: String, onRename: () -> Unit, onDelete: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ObsidianGlassBottom,
        modifier = Modifier.popIn().border(1.dp, ChamberDialogEdge, ChamberDialogShape),
        shape = ChamberDialogShape,
        title = { ChamberDialogTitle(accountName.uppercase()) },
        text = { Text("Select sector protocol", color = TextSubtle, fontSize = 16.sp) },
        confirmButton = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = onRename,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = ObsidianGlassTop),
                    border = BorderStroke(1.dp, GoldTarnished.copy(0.2f)),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Default.Edit, null, modifier = Modifier.size(16.dp), tint = CyanGlow); Spacer(Modifier.width(8.dp))
                    Text("RENAME", color = TextParchment, fontFamily = CinzelFamily, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                }
                Button(
                    onClick = onDelete,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = ExpenseRedDim),
                    border = BorderStroke(1.dp, ExpenseRed.copy(0.3f)),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Default.Delete, null, modifier = Modifier.size(16.dp), tint = ExpenseRed); Spacer(Modifier.width(8.dp))
                    Text("PURGE SECTOR", color = ExpenseRed, fontFamily = CinzelFamily, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
                }
            }
        }
    )
}

@Composable
fun AddAccountDialog(onDismiss: () -> Unit, onConfirm: (String, String, String) -> Unit) {
    var name by remember { mutableStateOf("") }
    var selectedColor by remember { mutableStateOf("#00FFFF") }
    // Stored sector colours (data written to AccountEntity.colorHex), not UI tokens.
    val colors = listOf("#00E5FF", "#D4A853", "#FF4757", "#BB86FC", "#2ED573")
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ObsidianGlassBottom,
        modifier = Modifier.popIn().border(1.dp, ChamberDialogEdge, ChamberDialogShape),
        shape = ChamberDialogShape,
        title = { ChamberDialogTitle("NEW SECTOR") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
                OutlinedTextField(
                    value = name, onValueChange = { name = it },
                    label = { Text("SECTOR NAME", fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold, fontSize = 10.sp, letterSpacing = 1.5.sp) },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                    textStyle = TextStyle(fontFamily = CormorantFamily, fontWeight = FontWeight.SemiBold, fontSize = 17.sp),
                    shape = RoundedCornerShape(12.dp),
                    colors = chamberFieldColors()
                )
                Text(
                    "SECTOR COLOR",
                    color = TextSubtle, fontSize = 10.sp,
                    fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold, letterSpacing = 2.sp
                )
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly) {
                    colors.forEach { hex ->
                        val c = try { Color(android.graphics.Color.parseColor(hex)) } catch (_: Exception) { CyanGlow }
                        Box(
                            Modifier.size(42.dp).clip(CircleShape)
                                .background(c.copy(0.15f))
                                .border(if (selectedColor == hex) 2.dp else 1.dp, c.copy(if (selectedColor == hex) 1f else 0.3f), CircleShape)
                                .clickable { selectedColor = hex }
                                .drawBehind { if (selectedColor == hex) drawCircle(c, size.minDimension / 4) }
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton({ if (name.isNotBlank()) onConfirm(name, selectedColor, "BUSINESS") }) {
                Text("INITIALIZE", color = GoldTarnished, fontFamily = CinzelFamily, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
            }
        },
        dismissButton = {
            TextButton(onDismiss) {
                Text("CANCEL", color = TextSubtle, fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp)
            }
        }
    )
}
