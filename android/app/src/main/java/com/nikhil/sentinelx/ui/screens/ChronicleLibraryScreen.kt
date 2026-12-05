package com.nikhil.sentinelx.ui.screens

import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nikhil.sentinelx.data.ChronicleEntity
import com.nikhil.sentinelx.data.VaultSection
import com.nikhil.sentinelx.ui.components.*
import com.nikhil.sentinelx.ui.theme.*
import com.nikhil.sentinelx.viewmodel.VaultViewModel

// Each volume keeps its own colour — now the leather of its raised bands on a black
// glass spine, not the whole spine. Tokens only, so a theme switch re-dyes the shelf.
private val spineTints = listOf(
    CyanSoft,      // was deep navy
    CrimsonDied,   // deep crimson
    IncomeGreen,   // forest
    AmberWarn,     // amber leather
    PurpleMystic,  // deep violet
    CyanGlow,      // teal
    ExpenseRed,    // maroon
    GoldBright,    // olive
)

/** One gilt glint cycle for the whole shelf; each spine reads it at its own offset. */
private const val GILT_PERIOD_MS = 5_200

@Composable
fun ChronicleLibraryScreen(
    vViewModel: VaultViewModel = viewModel(),
    onBack: () -> Unit,
    onAddDocument: () -> Unit,
    onEditDocument: () -> Unit,
    onViewDocument: (ChronicleEntity) -> Unit,
    onTransferImport: () -> Unit = {},
    onTransferExport: () -> Unit = {}
) {
    val books = vViewModel.allChronicles.collectAsState().value
    val haptic = LocalHapticFeedback.current
    var bookForOptions by remember { mutableStateOf<ChronicleEntity?>(null) }
    var bookForDelete  by remember { mutableStateOf<ChronicleEntity?>(null) }

    val scrollAware = rememberScrollAware()
    val reduce = rememberReduceMotion()
    // The shared clock, read only inside each spine's draw — the grid never recomposes for it.
    val gilt = rememberClockPhase(GILT_PERIOD_MS, frozen = reduce)

    SentinelBackground {
        Box(Modifier.fillMaxSize().nestedScroll(scrollAware.connection)) {
            // Rune watermark, engraved into the corner of the library.
            Text(
                "ᚱ",
                modifier = Modifier.align(Alignment.TopEnd).padding(top = 24.dp, end = 10.dp),
                color = GoldTarnished.copy(alpha = 0.06f),
                fontSize = 120.sp,
                fontFamily = CinzelFamily
            )

            Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
                Spacer(Modifier.height(56.dp))

                // ── Header ─────────────────────────────────────────────────
                Row(Modifier.fillMaxWidth().staggeredEntrance(0), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(38.dp)
                                .pressable(pressScale = 0.9f, onClick = onBack)
                                .clip(RoundedCornerShape(10.dp))
                                .background(Brush.linearGradient(listOf(ObsidianGlassTop, ObsidianGlassBottom)))
                                .border(1.dp, GoldTarnished.copy(0.18f), RoundedCornerShape(10.dp)),
                            Alignment.Center
                        ) {
                            Icon(Icons.Default.ArrowBack, null, tint = GoldTarnished, modifier = Modifier.size(18.dp))
                        }
                        Spacer(Modifier.width(14.dp))
                        Column {
                            Text(
                                "CHRONICLE",
                                style = TextStyle(brush = GoldInscription),
                                fontSize = 28.sp,
                                fontWeight = FontWeight.ExtraBold,
                                fontFamily = CinzelFamily,
                                letterSpacing = 2.sp,
                                maxLines = 1,
                                softWrap = false
                            )
                            Text(
                                "ETERNAL LIBRARY",
                                color = TextSubtle,
                                fontSize = 10.sp,
                                fontFamily = CinzelFamily,
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = 3.sp
                            )
                        }
                    }
                    Spacer(Modifier.width(10.dp))
                    VaultTransferButton(VaultSection.CHRONICLES, vViewModel, onTransferImport, onTransferExport)
                }

                Spacer(Modifier.height(20.dp))
                Box(Modifier.fillMaxWidth().height(1.dp).background(
                    Brush.horizontalGradient(listOf(Color.Transparent, GoldTarnished.copy(0.35f), Color.Transparent))
                ))
                Spacer(Modifier.height(20.dp))

                if (books.isEmpty()) {
                    EmptyShelfState()
                } else {
                    // ── Stats — three engraved tiles ────────────────────────
                    Row(
                        Modifier.fillMaxWidth().height(IntrinsicSize.Min).staggeredEntrance(1),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        ObsidianTile(
                            label = "Volumes",
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                            rune = "ᚱ",
                            edgeOffset = 0f
                        ) {
                            Spacer(Modifier.weight(1f))
                            Text(
                                "${books.size}",
                                color = GoldIce, fontSize = 22.sp,
                                fontWeight = FontWeight.SemiBold, fontFamily = CinzelFamily
                            )
                        }
                        ObsidianTile(
                            label = "Pages",
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                            rune = "ᛗ",
                            edgeOffset = 0.33f
                        ) {
                            Spacer(Modifier.weight(1f))
                            Text(
                                books.sumOf { it.pages.split("|").filter { p -> p.isNotBlank() }.size + 1 }.toString(),
                                color = CyanGlow, fontSize = 22.sp,
                                fontWeight = FontWeight.SemiBold, fontFamily = CinzelFamily
                            )
                        }
                        ObsidianTile(
                            label = "Archive",
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                            rune = "ᛟ",
                            edgeOffset = 0.66f
                        ) {
                            Spacer(Modifier.weight(1f))
                            Text(
                                "SEALED",
                                color = IncomeGreen, fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold, fontFamily = CinzelFamily,
                                letterSpacing = 1.5.sp, maxLines = 1
                            )
                        }
                    }

                    Spacer(Modifier.height(22.dp))
                    Text(
                        "VOLUMES",
                        color = GoldTarnished, fontSize = 11.sp, letterSpacing = 3.sp,
                        fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(14.dp))

                    LazyVerticalGrid(
                        columns = GridCells.Fixed(3),
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = 110.dp),
                        verticalArrangement = Arrangement.spacedBy(20.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        itemsIndexed(books, key = { _, it -> it.id }) { idx, book ->
                            PremiumBookSpine(
                                chronicle = book,
                                spineColor = spineTints[book.id.toInt() % spineTints.size],
                                modifier = Modifier
                                    .animateItem(placementSpec = SentinelMotion.default())
                                    .staggeredEntrance(idx + 2),
                                glint = { gilt.value },
                                onClick = { onViewDocument(book) },
                                onLongClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    bookForOptions = book
                                }
                            )
                        }
                    }
                }
            }

            // FAB
            Box(Modifier.align(Alignment.BottomEnd).padding(24.dp)) {
                AnimatedVisibility(
                    visible = scrollAware.visible,
                    enter = scaleIn(SentinelMotion.arrive(), initialScale = 0.5f) + fadeIn(SentinelMotion.default()),
                    exit = scaleOut(SentinelMotion.default(), targetScale = 0.5f) + fadeOut(SentinelMotion.default())
                ) {
                    PremiumFab(Icons.Default.Add, onAddDocument)
                }
            }

            if (bookForOptions != null) {
                SentinelOptionDialog(
                    onEdit = { vViewModel.selectChronicleForEdit(bookForOptions); onEditDocument(); bookForOptions = null },
                    onDeleteRequest = { bookForDelete = bookForOptions; bookForOptions = null },
                    onDismiss = { bookForOptions = null }
                )
            }
            if (bookForDelete != null) {
                SentinelConfirmDelete(
                    itemName = bookForDelete?.title ?: "",
                    onConfirm = { bookForDelete?.let { vViewModel.deleteChronicle(it) }; bookForDelete = null },
                    onDismiss = { bookForDelete = null }
                )
            }
        }
    }
}

/**
 * A volume on the shelf: a black glass spine with hinge grooves, two raised bands
 * dyed in the volume's own colour and ruled in gold, and gilt at head and tail that
 * glints on the shared clock — each spine at its own phase, so the shelf shimmers
 * book by book instead of pulsing as one. [glint] is read only while drawing.
 */
@Composable
fun PremiumBookSpine(
    chronicle: ChronicleEntity,
    spineColor: Color,
    modifier: Modifier = Modifier,
    glint: () -> Float = { 0.5f },
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val pageCount = 1 + chronicle.pages.split("|").filter { it.isNotBlank() }.size
    val shape = RoundedCornerShape(topStart = 4.dp, topEnd = 12.dp, bottomEnd = 12.dp, bottomStart = 4.dp)
    val phaseOffset = remember(chronicle.id) { ((chronicle.id * 0.137f) % 1f + 1f) % 1f }

    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier
            .pressable(pressScale = 0.93f, onLongClick = onLongClick, onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(160.dp)
                .clip(shape)
                // Rounded spine: darkest at the hinge and the far edge, lit across the middle.
                .background(
                    Brush.horizontalGradient(
                        listOf(ObsidianInk, ObsidianGlassTop, ObsidianGlassBottom, ObsidianInk)
                    )
                )
                // The volume's colour, as a faint stain through the glass.
                .background(
                    Brush.verticalGradient(
                        listOf(spineColor.copy(0.10f), spineColor.copy(0.03f), spineColor.copy(0.10f))
                    )
                )
                .border(1.dp, GoldTarnished.copy(0.14f), shape)
                .drawBehind {
                    val w = size.width
                    val h = size.height
                    val hinge = 12.dp.toPx()
                    val board = 16.dp.toPx()

                    // Hinge grooves, where the board meets the spine.
                    drawLine(GoldDark.copy(0.45f), Offset(hinge, 0f), Offset(hinge, h), 1.dp.toPx())
                    drawLine(GoldDark.copy(0.18f), Offset(board, 0f), Offset(board, h), 0.5.dp.toPx())

                    // Raised bands in the volume's leather, ruled in gold.
                    val bandH = 8.dp.toPx()
                    val rule = 0.6.dp.toPx()
                    listOf(26.dp.toPx(), h - 34.dp.toPx()).forEach { y ->
                        drawRect(spineColor.copy(0.30f), Offset(board, y), Size(w - board, bandH))
                        drawLine(GoldTarnished.copy(0.45f), Offset(board, y), Offset(w, y), rule)
                        drawLine(GoldTarnished.copy(0.45f), Offset(board, y + bandH), Offset(w, y + bandH), rule)
                    }

                    // Gilt head and tail: molten, glinting on the shared clock.
                    val p = (glint() + phaseOffset) % 1f
                    val t = 1f - kotlin.math.abs(2f * p - 1f)
                    val g = t * t * (3f - 2f * t)
                    val gilt = Brush.horizontalGradient(
                        listOf(
                            Color.Transparent,
                            MoltenGold.copy(0.30f + 0.55f * g),
                            GoldTarnished.copy(0.25f + 0.2f * g),
                            Color.Transparent
                        )
                    )
                    val edge = 1.5.dp.toPx()
                    drawLine(gilt, Offset(0f, edge), Offset(w, edge), 2.dp.toPx())
                    drawLine(gilt, Offset(0f, h - edge), Offset(w, h - edge), 2.dp.toPx())
                },
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.padding(start = 16.dp, end = 6.dp)
            ) {
                Icon(Icons.Default.AutoStories, null, tint = GoldTarnished.copy(0.45f), modifier = Modifier.size(22.dp))
                Spacer(Modifier.height(8.dp))
                Text(
                    chronicle.year.take(4),
                    color = GoldIce, fontSize = 13.sp,
                    fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "$pageCount P",
                    color = TextSubtle, fontSize = 10.sp,
                    fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        Text(
            chronicle.title.uppercase(),
            color = TextParchment,
            fontSize = 11.sp,
            fontFamily = CinzelFamily,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            textAlign = TextAlign.Center,
            overflow = TextOverflow.Ellipsis,
            lineHeight = 14.sp,
            letterSpacing = 0.5.sp
        )
        if (chronicle.authority.isNotBlank()) {
            Text(
                chronicle.authority,
                color = TextMuted, fontSize = 14.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
fun EmptyShelfState() {
    Box(Modifier.fillMaxSize().padding(bottom = 90.dp), Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                "ᚱ",
                modifier = Modifier.breathe(),
                color = GoldDark.copy(0.35f),
                fontSize = 72.sp,
                fontFamily = CinzelFamily
            )
            Spacer(Modifier.height(16.dp))
            Text(
                "SHELVES EMPTY",
                color = TextSubtle, fontSize = 14.sp, letterSpacing = 4.sp,
                fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "Begin archiving your chronicles",
                color = TextMuted, fontSize = 15.sp, textAlign = TextAlign.Center
            )
        }
    }
}
