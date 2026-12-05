package com.nikhil.sentinelx.ui.screens

import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.nikhil.sentinelx.data.HANDOFF_APP_NAME
import com.nikhil.sentinelx.ui.components.*
import com.nikhil.sentinelx.ui.theme.*

/**
 * One section of the vault as the dashboard shows it.
 *
 * [title] is the route key handed to `onCategoryClick` — the nav graph switches on
 * it, so it never changes. [display] is what the tile engraves, [epithet] the short
 * eyebrow on a half-width tile, [lore] the full line a wide tile has room for.
 */
data class VaultCategory(
    val title: String,
    val lore: String,
    val icon: ImageVector,
    val accentColor: Color,
    val rune: String,
    val display: String = title,
    val epithet: String = lore,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VaultDashboardScreen(
    onCategoryClick: (String) -> Unit,
    onExportClick: (android.content.Context) -> Unit,
    onImportClick: () -> Unit,
    onMigrationExportClick: (android.content.Context) -> Unit,
    onMigrationImportClick: () -> Unit,
    /** Cash entries + bank transactions still in the vault; the hand-off tile hides at zero. */
    handoffRecords: Int = 0,
    onHandoffClick: () -> Unit = {},
    /** One figure per section, keyed by [VaultCategory.title] ("LOGINS" → "38", "BILLS" → "5 overdue"). */
    stats: Map<String, String> = emptyMap(),
    /** Section titles whose figure reads as a warning (overdue bills). */
    alerts: Set<String> = emptySet(),
    /** Sentinel Cloud's one-line sync status ("Synced 2 min ago"); null hides the tile. */
    cloudStatus: String? = null,
    /** The sync needs attention (failed, or the session ended). */
    cloudAlert: Boolean = false,
    onCloudClick: () -> Unit = {}
) {
    var showArchiveSheet by remember { mutableStateOf(false) }
    val context = LocalContext.current

    // The bento: four half-width sections in two rows, then Ledger and Bills wide.
    val pairs = remember {
        listOf(
            VaultCategory("LOGINS", "Ancient Runes of Access", Icons.Default.VpnKey, CyanGlow, "ᚠ",
                display = "Logins", epithet = "Access runes") to
            VaultCategory("CARDS", "Wealth Seals & Identity Runes", Icons.Default.CreditCard, GoldTarnished, "ᛗ",
                display = "Cards", epithet = "Artifacts"),
            VaultCategory("NOTES", "Lost Prophecies & Inscriptions", Icons.Default.EditNote, AmberWarn, "ᚦ",
                display = "Notes", epithet = "Prophecies") to
            VaultCategory("CHRONICLE", "The Library of Eternal Records", Icons.Default.AutoStories, PurpleMystic, "ᚱ",
                display = "Chronicles", epithet = "The library"),
        )
    }
    val wides = remember {
        listOf(
            VaultCategory("LEDGER", "The Merchant's Financial Tome", Icons.Default.AccountBalance, IncomeGreen, "ᛚ",
                display = "Ledger"),
            VaultCategory("BILLS", "Dues Remembered, Never Late", Icons.Default.ReceiptLong, ExpenseRed, "ᛒ",
                display = "Bills"),
        )
    }
    // Entrance order and molten-edge phase both follow reading order.
    val sectionCount = pairs.size * 2 + wides.size

    SentinelBackground {
        Box(Modifier.fillMaxSize()) {

            // An engraving in the low corner, under everything.
            Text(
                "ᛟ",
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 4.dp, bottom = 12.dp),
                color = GoldTarnished.copy(alpha = 0.06f),
                fontSize = 190.sp,
                fontFamily = CinzelFamily,
            )

            val listState = rememberLazyListState()
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(horizontal = 18.dp),
                state = listState,
                contentPadding = PaddingValues(bottom = 40.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // ── Header ──────────────────────────────────────────────────
                item(key = "header") {
                    Column {
                        Spacer(Modifier.height(56.dp))
                        VaultHeader(
                            modifier = Modifier.collapseOnScroll(listState).staggeredEntrance(0),
                            onArchiveClick = { showArchiveSheet = true }
                        )
                        Spacer(Modifier.height(20.dp))
                        RuneDivider()
                        Spacer(Modifier.height(10.dp))
                    }
                }

                // ── Sentinel Cloud: where this vault syncs, and how it's going ──
                if (cloudStatus != null) {
                    item(key = "cloud") {
                        CloudTile(
                            status = cloudStatus,
                            alert = cloudAlert,
                            modifier = Modifier
                                .animateItem(placementSpec = SentinelMotion.default())
                                .staggeredEntrance(1),
                            onClick = onCloudClick
                        )
                    }
                }

                // ── Bento: the half-width sections ──────────────────────────
                pairs.forEachIndexed { row, (left, right) ->
                    item(key = "pair-${left.title}") {
                        BentoRow(Modifier.animateItem(placementSpec = SentinelMotion.default())) {
                            listOf(left, right).forEachIndexed { col, cat ->
                                val i = row * 2 + col
                                SectionTile(
                                    cat,
                                    stat = stats[cat.title],
                                    alert = cat.title in alerts,
                                    wide = false,
                                    index = i,
                                    edgeOffset = i.toFloat() / sectionCount,
                                    modifier = Modifier.weight(1f).fillMaxHeight()
                                ) { onCategoryClick(cat.title) }
                            }
                        }
                    }
                }

                // ── Ledger and Bills, wide ──────────────────────────────────
                wides.forEachIndexed { k, cat ->
                    item(key = cat.title) {
                        val i = pairs.size * 2 + k
                        BentoRow(Modifier.animateItem(placementSpec = SentinelMotion.default())) {
                            SectionTile(
                                cat,
                                stat = stats[cat.title],
                                alert = cat.title in alerts,
                                wide = true,
                                index = i,
                                edgeOffset = i.toFloat() / sectionCount,
                                modifier = Modifier.weight(1f).fillMaxHeight()
                            ) { onCategoryClick(cat.title) }
                        }
                    }
                }

                // ── Cash & Bank hand-off — only while there is something to move ──
                // Those two books live in the standalone app now. The records are
                // still here (and in every full backup); this tile is the way out.
                if (handoffRecords > 0) {
                    item(key = "cash-bank-handoff") {
                        HandoffTile(
                            records = handoffRecords,
                            modifier = Modifier
                                .animateItem(placementSpec = SentinelMotion.default())
                                .staggeredEntrance(sectionCount + 1),
                            onClick = onHandoffClick
                        )
                    }
                }

                // ── Autofill invitation — until SentinelX is the provider ────
                item(key = "autofill-promo") {
                    AutofillPromoTile(
                        Modifier
                            .animateItem(placementSpec = SentinelMotion.default())
                            .staggeredEntrance(sectionCount + 2)
                    )
                }
            }
        }

        if (showArchiveSheet) {
            ArchiveBottomSheet(
                onExport           = { onExportClick(context) },
                onImport           = onImportClick,
                onMigrationExport  = { onMigrationExportClick(context) },
                onMigrationImport  = onMigrationImportClick,
                onDismiss          = { showArchiveSheet = false }
            )
        }
    }
}

// ── Header ───────────────────────────────────────────────────────────────────

@Composable
private fun VaultHeader(modifier: Modifier = Modifier, onArchiveClick: () -> Unit) {
    Row(
        modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Bottom
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                "VAULT",
                style = TextStyle(brush = GoldInscription),
                fontSize = 36.sp,
                fontWeight = FontWeight.ExtraBold,
                fontFamily = CinzelFamily,
                letterSpacing = 4.sp,
                lineHeight = 40.sp
            )
            Spacer(Modifier.height(2.dp))
            Text(
                "INVENTORY & SEALS",
                color = TextSubtle,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = CinzelFamily,
                letterSpacing = 3.sp
            )
        }
        // The archive chamber — black glass, a hairline of gold.
        val shape = RoundedCornerShape(12.dp)
        Box(
            modifier = Modifier
                .padding(bottom = 2.dp)
                .size(44.dp)
                .pressable(pressScale = 0.9f, onClick = onArchiveClick)
                .clip(shape)
                .background(Brush.linearGradient(listOf(ObsidianGlassTop, ObsidianGlassBottom)))
                .border(
                    width = 1.dp,
                    brush = Brush.linearGradient(listOf(GoldTarnished.copy(0.5f), GoldDark.copy(0.12f))),
                    shape = shape
                ),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Default.HistoryEdu, null, tint = GoldTarnished, modifier = Modifier.size(22.dp))
        }
    }
}

/** A hairline that fades in from both edges, with the vault's runes engraved at its centre. */
@Composable
private fun RuneDivider() {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.weight(1f).height(1.dp)
                .background(Brush.horizontalGradient(listOf(Color.Transparent, GoldDark.copy(0.55f))))
        )
        Text(
            "ᚠ ᛗ ᚦ ᚱ ᛚ ᛒ",
            modifier = Modifier.padding(horizontal = 12.dp),
            color = GoldTarnished.copy(alpha = 0.3f),
            fontSize = 12.sp,
            fontFamily = CinzelFamily,
            letterSpacing = 3.sp
        )
        Box(
            Modifier.weight(1f).height(1.dp)
                .background(Brush.horizontalGradient(listOf(GoldDark.copy(0.55f), Color.Transparent)))
        )
    }
}

// ── Bento ────────────────────────────────────────────────────────────────────

/**
 * One row of the bento. Tiles in it share the tallest tile's height (so a pair never
 * steps), and that bounded height is what lets a tile push its name to the foot.
 */
@Composable
private fun BentoRow(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    Row(
        modifier.fillMaxWidth().height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        content = content
    )
}

@Composable
private fun SectionTile(
    category: VaultCategory,
    stat: String?,
    alert: Boolean,
    wide: Boolean,
    index: Int,
    edgeOffset: Float,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    ObsidianTile(
        label = if (wide) category.lore else category.epithet,
        modifier = modifier
            .staggeredEntrance(index + 1)
            .heightIn(min = if (wide) 84.dp else 118.dp),
        rune = category.rune,
        edgeOffset = edgeOffset,
        onClick = onClick,
    ) {
        // Label rides the top edge; the name settles at the foot of the glass.
        Spacer(Modifier.weight(1f))
        if (wide) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionGlyph(category.icon, category.accentColor, 36.dp)
                Spacer(Modifier.width(12.dp))
                SectionName(category.display, 22.sp, Modifier.weight(1f))
                if (stat != null) { Spacer(Modifier.width(10.dp)); SectionStat(stat, 20.sp, alert) }
            }
        } else {
            SectionGlyph(category.icon, category.accentColor, 30.dp)
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                SectionName(category.display, 19.sp, Modifier.weight(1f))
                if (stat != null) { Spacer(Modifier.width(6.dp)); SectionStat(stat, 24.sp, alert) }
            }
        }
    }
}

/** A tile's figure in Cinzel — molten gold, or warning red when [alert]. */
@Composable
private fun SectionStat(text: String, size: TextUnit, alert: Boolean) {
    Text(text, color = if (alert) ExpenseRed else MoltenGold, fontSize = size, fontWeight = FontWeight.SemiBold,
        fontFamily = CinzelFamily, maxLines = 1, softWrap = false)
}

@Composable
private fun SectionName(text: String, size: TextUnit, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier = modifier,
        color = GoldIce,
        fontSize = size,
        fontWeight = FontWeight.SemiBold,
        fontFamily = CinzelFamily,
        letterSpacing = 1.sp,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
}

/** The per-section accent, carried as a tint: an icon in a faint bubble. */
@Composable
private fun SectionGlyph(icon: ImageVector, accent: Color, size: Dp) {
    val shape = RoundedCornerShape(size * 0.3f)
    Box(
        Modifier
            .size(size)
            .clip(shape)
            .background(accent.copy(alpha = 0.10f))
            .border(1.dp, accent.copy(alpha = 0.28f), shape),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, null, tint = accent, modifier = Modifier.size(size * 0.52f))
    }
}

// ── Cash & Bank hand-off ─────────────────────────────────────────────────────

/**
 * A notice rather than a section, so it wears a still hairline instead of a molten
 * edge — the sweep stays on the six things you actually open every day.
 */
@Composable
private fun HandoffTile(records: Int, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier
            .fillMaxWidth()
            .pressable(pressScale = 0.97f, onClick = onClick)
            .clip(shape)
            .background(Brush.linearGradient(listOf(ObsidianGlassTop, ObsidianGlassBottom)))
            .border(1.dp, GoldIce.copy(alpha = 0.26f), shape)
    ) {
        Text(
            "ᛃ",
            modifier = Modifier.align(Alignment.TopEnd).padding(end = 10.dp),
            color = GoldTarnished.copy(alpha = 0.09f),
            fontSize = 46.sp,
            fontFamily = CinzelFamily,
        )
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SectionGlyph(Icons.Default.Payments, GoldIce, 36.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    "HAND-OFF",
                    color = GoldTarnished,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = CinzelFamily,
                    letterSpacing = 3.sp
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    "Cash & Bank Books",
                    color = GoldIce,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = CinzelFamily,
                    letterSpacing = 0.5.sp
                )
                Text(
                    "Moved to $HANDOFF_APP_NAME — export to carry over",
                    color = TextSubtle,
                    fontSize = 14.sp,
                    lineHeight = 18.sp
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    "$records",
                    color = GoldIce,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = CinzelFamily
                )
                Text(
                    if (records == 1) "RECORD" else "RECORDS",
                    color = TextSubtle,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = CinzelFamily,
                    letterSpacing = 2.sp
                )
            }
        }
    }
}

// ── Sentinel Cloud ───────────────────────────────────────────────────────────

/** A slim glass row: the sync state, tinted amber when it needs attention. Opens the Account screen. */
@Composable
private fun CloudTile(status: String, alert: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    val accent = if (alert) AmberWarn else CyanGlow
    Row(
        modifier
            .fillMaxWidth()
            .pressable(pressScale = 0.98f, onClick = onClick)
            .clip(shape)
            .background(Brush.linearGradient(listOf(ObsidianGlassTop, ObsidianGlassBottom)))
            .border(1.dp, accent.copy(alpha = 0.22f), shape)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SectionGlyph(Icons.Default.Cloud, accent, 32.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                "SENTINEL CLOUD",
                color = GoldTarnished,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                fontFamily = CinzelFamily,
                letterSpacing = 3.sp
            )
            Text(status, color = if (alert) AmberWarn else TextSubtle, fontSize = 14.sp, lineHeight = 18.sp, maxLines = 2)
        }
        Icon(Icons.Default.ChevronRight, null, tint = GoldDark, modifier = Modifier.size(20.dp))
    }
}

// ── Autofill invitation ──────────────────────────────────────────────────────

/**
 * Invites the user to make SentinelX the device's autofill provider; vanishes
 * once it is. The system dialog does the actual switch — this only asks. The
 * enabled state is re-checked on every resume, so returning from Settings
 * dismisses the tile by itself.
 */
@Composable
private fun AutofillPromoTile(modifier: Modifier = Modifier) {
    val context = LocalContext.current

    fun isProvider(): Boolean = runCatching {
        context.getSystemService(android.view.autofill.AutofillManager::class.java)
            ?.hasEnabledAutofillServices() == true
    }.getOrDefault(false)

    var enabled by remember { mutableStateOf(isProvider()) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) enabled = isProvider()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // The caller's modifier (item animation, entrance) goes on the outermost layout,
    // where the lazy list can see it.
    AnimatedVisibility(
        visible = !enabled,
        modifier = modifier,
        exit = shrinkVertically(SentinelMotion.default()) + fadeOut(SentinelMotion.default())
    ) {
        val shape = RoundedCornerShape(16.dp)
        Row(
            Modifier
                .fillMaxWidth()
                .pressable {
                    val request = android.content.Intent(
                        android.provider.Settings.ACTION_REQUEST_SET_AUTOFILL_SERVICE,
                        android.net.Uri.parse("package:${context.packageName}")
                    )
                    runCatching { context.startActivity(request) }.onFailure {
                        runCatching {
                            context.startActivity(android.content.Intent(android.provider.Settings.ACTION_SETTINGS))
                        }
                    }
                }
                .clip(shape)
                .background(Brush.linearGradient(listOf(ObsidianGlassTop, ObsidianGlassBottom)))
                .border(
                    1.dp,
                    Brush.linearGradient(listOf(CyanGlow.copy(0.34f), CyanGlow.copy(0.08f))),
                    shape
                )
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SectionGlyph(Icons.Default.Key, CyanGlow, 36.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    "ENABLE AUTOFILL",
                    color = CyanGlow,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = CinzelFamily,
                    letterSpacing = 2.sp
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    "Fill sealed logins in other apps — fingerprint required each time",
                    color = TextSubtle,
                    fontSize = 14.sp,
                    lineHeight = 18.sp
                )
            }
            Spacer(Modifier.width(8.dp))
            Icon(Icons.Default.ChevronRight, null, tint = CyanGlow.copy(0.5f), modifier = Modifier.size(16.dp))
        }
    }
}

// ── Archive chamber ──────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArchiveBottomSheet(
    onExport: () -> Unit,
    onImport: () -> Unit,
    onMigrationExport: () -> Unit,
    onMigrationImport: () -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = ObsidianGlassBottom,
        scrimColor = ObsidianVoid.copy(0.85f),
        dragHandle = {
            // A gold rim along the sheet's top edge (the sheet's shape clips its
            // corners), then the handle.
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    Modifier.fillMaxWidth().height(1.dp).background(
                        Brush.horizontalGradient(
                            listOf(Color.Transparent, GoldTarnished.copy(0.45f), Color.Transparent)
                        )
                    )
                )
                Box(
                    Modifier.padding(vertical = 10.dp).width(36.dp).height(3.dp)
                        .clip(RoundedCornerShape(2.dp)).background(GoldDark.copy(0.5f))
                )
            }
        },
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        Box(Modifier.fillMaxWidth()) {
            Text(
                "ᛟ",
                modifier = Modifier.align(Alignment.TopEnd).padding(end = 18.dp),
                color = GoldTarnished.copy(alpha = 0.07f),
                fontSize = 64.sp,
                fontFamily = CinzelFamily,
            )
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 48.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "ARCHIVE CHAMBER",
                    style = TextStyle(brush = GoldInscription),
                    fontSize = 20.sp,
                    fontWeight = FontWeight.ExtraBold,
                    fontFamily = CinzelFamily,
                    letterSpacing = 3.sp
                )
                Spacer(Modifier.height(4.dp))
                Text("Seal & Unseal vault records", color = TextSubtle, fontSize = 15.sp)
                Spacer(Modifier.height(26.dp))

                SectionLabel("STANDARD SEALS")
                Spacer(Modifier.height(10.dp))
                ArchiveOption("SEAL MASTER BACKUP", "Hardware-bound with images", Icons.Default.Inventory, GoldTarnished) { onExport(); onDismiss() }
                Spacer(Modifier.height(8.dp))
                ArchiveOption("UNSEAL RECORDS", "Restore from hardware key", Icons.Default.ReceiptLong, CyanGlow) { onImport(); onDismiss() }

                Spacer(Modifier.height(20.dp))
                SectionLabel("MIGRATION SEALS")
                Spacer(Modifier.height(10.dp))
                ArchiveOption("CREATE MIGRATION SEAL", "Password-protected for new device", Icons.Default.Shield, AmberWarn) { onMigrationExport(); onDismiss() }
                Spacer(Modifier.height(8.dp))
                ArchiveOption("OPEN MIGRATION SEAL", "Import password-sealed archive", Icons.Default.LockOpen, IncomeGreen) { onMigrationImport(); onDismiss() }
            }
        }
    }
}

@Composable
fun SectionLabel(text: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f).height(1.dp).background(Brush.horizontalGradient(listOf(Color.Transparent, GoldDark.copy(0.45f)))))
        Text(
            text,
            modifier = Modifier.padding(horizontal = 10.dp),
            color = GoldTarnished,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            fontFamily = CinzelFamily,
            letterSpacing = 3.sp
        )
        Box(Modifier.weight(1f).height(1.dp).background(Brush.horizontalGradient(listOf(GoldDark.copy(0.45f), Color.Transparent))))
    }
}

/** A row in the archive chamber: black glass, a still hairline, the accent in the bubble. */
@Composable
fun ArchiveOption(title: String, subtitle: String, icon: ImageVector, accent: Color, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .pressable(onClick = onClick)
            .clip(shape)
            .background(Brush.linearGradient(listOf(ObsidianGlassTop, ObsidianGlassBottom)))
            .border(1.dp, GoldTarnished.copy(alpha = 0.12f), shape)
            .padding(horizontal = 14.dp, vertical = 13.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SectionGlyph(icon, accent, 38.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    title,
                    color = TextParchment,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    fontFamily = CinzelFamily,
                    letterSpacing = 1.sp
                )
                Text(subtitle, color = TextSubtle, fontSize = 14.sp, lineHeight = 18.sp)
            }
            Icon(Icons.Default.ChevronRight, null, tint = GoldDark.copy(0.55f), modifier = Modifier.size(16.dp))
        }
    }
}
