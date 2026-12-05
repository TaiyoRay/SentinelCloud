package com.nikhil.sentinelx.ui.screens

import android.content.Intent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nikhil.sentinelx.data.*
import com.nikhil.sentinelx.ui.components.*
import com.nikhil.sentinelx.ui.theme.*
import com.nikhil.sentinelx.util.SecureClipboard
import com.nikhil.sentinelx.util.SentinelHaptics
import com.nikhil.sentinelx.viewmodel.VaultViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.*

@Composable
fun ProphecyReadScreen(
    vViewModel: VaultViewModel = viewModel(),
    onBack: () -> Unit,
    onEdit: () -> Unit
) {
    val opened = vViewModel.selectedProphecyForEdit
    if (opened == null) { onBack(); return }

    // Observe the live row rather than the snapshot the list handed over — a checkbox
    // tick writes to Room, and the screen must show what came back, not what it opened
    // with. If the note vanishes mid-read (imported over, purged elsewhere), leave.
    val notes by vViewModel.allProphecies.collectAsState()
    val prophecy = notes.firstOrNull { it.id == opened.id } ?: opened

    val scope   = rememberCoroutineScope()
    val context = LocalContext.current

    var showDeleteDialog by remember { mutableStateOf(false) }
    var showShareDialog  by remember { mutableStateOf(false) }
    var isDeleting       by remember { mutableStateOf(false) }
    var copied           by remember { mutableStateOf(false) }

    val sigil       = sigilDefs.find { it.name == prophecy.sigil } ?: sigilDefs[0]
    val accentColor = parseNoteColor(prophecy.colorHex) ?: sigil.color
    val checklist   = prophecy.isChecklist()
    val items       = if (checklist) prophecy.checklistItems() else emptyList()

    // ── Void deletion animation ──────────────────────────────────────────────
    val contentAlpha by animateFloatAsState(
        if (isDeleting) 0f else 1f, tween(550), label = "alpha"
    )
    val contentScale by animateFloatAsState(
        if (isDeleting) 0.85f else 1f, tween(550, easing = FastOutSlowInEasing), label = "scale"
    )

    // ── Ambient sigil glow ───────────────────────────────────────────────────
    // On the shared clock, read only inside draw lambdas (no recomposition per
    // frame), and still under reduced motion.
    val reduce = rememberReduceMotion()
    val glowPhase = rememberClockPhase(3_000, frozen = reduce, swing = true)
    val ringPhase = rememberClockPhase(25_000, frozen = reduce)
    val glass = Brush.linearGradient(listOf(ObsidianGlassTop, ObsidianGlassBottom))

    val sdf = SimpleDateFormat("dd MMM yyyy · HH:mm", Locale.getDefault())
    val shareText = "${prophecy.title}\n\n${prophecy.content}"

    SentinelBackground {
        Box(Modifier.fillMaxSize()) {

            Canvas(Modifier.fillMaxSize()) {
                val ambientPulse = 0.04f + 0.06f * glowPhase.value
                drawCircle(
                    Brush.radialGradient(
                        listOf(accentColor.copy(ambientPulse), Color.Transparent),
                        center = Offset(size.width * 0.8f, size.height * 0.15f),
                        radius = size.minDimension * 0.7f
                    )
                )
            }

            Column(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = contentAlpha; scaleX = contentScale; scaleY = contentScale }
                    .padding(horizontal = 22.dp)
            ) {
                Spacer(Modifier.height(52.dp))

                // ── Top bar ──────────────────────────────────────────────────
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(42.dp)
                            .pressable(pressScale = 0.9f, onClick = onBack)
                            .clip(RoundedCornerShape(12.dp))
                            .background(glass)
                            .border(1.dp, GoldTarnished.copy(0.18f), RoundedCornerShape(12.dp)),
                        Alignment.Center
                    ) {
                        Icon(Icons.Default.ArrowBack, null, tint = GoldTarnished, modifier = Modifier.size(20.dp))
                    }

                    Spacer(Modifier.weight(1f))

                    // Sigil badge
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(glass)
                            .background(sigil.color.copy(0.12f))
                            .border(1.dp, sigil.color.copy(0.35f), RoundedCornerShape(10.dp))
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(sigil.glyph, color = sigil.color, fontSize = 15.sp, fontFamily = CinzelFamily)
                            Spacer(Modifier.width(6.dp))
                            Text(
                                prophecy.sigil, color = sigil.color, fontSize = 11.sp,
                                fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold, letterSpacing = 1.5.sp
                            )
                        }
                    }

                    Spacer(Modifier.weight(1f))

                    // Pin toggle
                    Box(
                        Modifier.size(42.dp)
                            .pressable(pressScale = 0.9f, onClick = { vViewModel.toggleNotePinned(prophecy) })
                            .clip(RoundedCornerShape(12.dp))
                            .background(glass)
                            .background(if (prophecy.isPinned) GoldBright.copy(0.14f) else Color.Transparent)
                            .border(1.dp, if (prophecy.isPinned) GoldBright.copy(0.45f) else GoldTarnished.copy(0.14f), RoundedCornerShape(12.dp)),
                        Alignment.Center
                    ) {
                        Icon(
                            if (prophecy.isPinned) Icons.Default.PushPin else Icons.Outlined.PushPin,
                            null,
                            tint = if (prophecy.isPinned) GoldBright else TextMuted,
                            modifier = Modifier.size(17.dp)
                        )
                    }

                    Spacer(Modifier.width(8.dp))

                    // Delete button
                    Box(
                        Modifier.size(42.dp)
                            .pressable(pressScale = 0.9f, onClick = { showDeleteDialog = true })
                            .clip(RoundedCornerShape(12.dp))
                            .background(glass)
                            .background(ExpenseRed.copy(0.10f))
                            .border(1.dp, ExpenseRed.copy(0.28f), RoundedCornerShape(12.dp)),
                        Alignment.Center
                    ) {
                        Icon(Icons.Default.Delete, null, tint = ExpenseRed, modifier = Modifier.size(18.dp))
                    }
                }

                Spacer(Modifier.height(24.dp))

                // ── Title block ──────────────────────────────────────────────
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(glass)
                        .background(accentColor.copy(if (prophecy.colorHex == null) 0f else 0.08f))
                        // The page's hero: the one molten edge here, resting in the accent.
                        .moltenEdge(20.dp, rest = accentColor.copy(0.2f))
                        .drawBehind {
                            val ambientPulse = 0.04f + 0.06f * glowPhase.value
                            rotate(ringPhase.value * 360f) {
                                drawCircle(
                                    Brush.sweepGradient(listOf(
                                        accentColor.copy(0f), accentColor.copy(0.15f), accentColor.copy(0f)
                                    )),
                                    radius = size.minDimension * 0.6f,
                                    style = Stroke(1.dp.toPx())
                                )
                            }
                            drawRect(
                                Brush.radialGradient(
                                    listOf(accentColor.copy(ambientPulse * 0.8f), Color.Transparent),
                                    center = Offset(size.width / 2, size.height),
                                    radius = size.width * 0.7f
                                )
                            )
                        }
                        .padding(24.dp)
                ) {
                    Column {
                        Text(
                            prophecy.title.uppercase(),
                            style = TextStyle(brush = GoldInscription),
                            fontSize = 25.sp,
                            fontWeight = FontWeight.ExtraBold,
                            fontFamily = CinzelFamily,
                            letterSpacing = 1.5.sp,
                            lineHeight = 32.sp
                        )

                        Spacer(Modifier.height(10.dp))

                        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (prophecy.isLocked) {
                                    Icon(Icons.Default.Lock, null, tint = AmberWarn.copy(0.8f), modifier = Modifier.size(11.dp))
                                    Spacer(Modifier.width(5.dp))
                                }
                                Text(
                                    sdf.format(Date(prophecy.timestamp)) +
                                        (prophecy.folderName()?.let { "  ·  ▸ $it" } ?: ""),
                                    color = TextSubtle,
                                    fontSize = 10.sp,
                                    fontFamily = CinzelFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    letterSpacing = 0.8.sp
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                // Share leaves the vault as plain text — confirmed first.
                                Box(
                                    Modifier.size(32.dp)
                                        .pressable(pressScale = 0.85f, onClick = { showShareDialog = true })
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(accentColor.copy(0.08f))
                                        .border(1.dp, accentColor.copy(0.2f), RoundedCornerShape(8.dp)),
                                    Alignment.Center
                                ) {
                                    Icon(Icons.Default.Share, null, tint = accentColor, modifier = Modifier.size(14.dp))
                                }
                                Spacer(Modifier.width(8.dp))
                                CopyIconButton(
                                    copied = copied,
                                    tint = accentColor,
                                    onClick = {
                                        SecureClipboard.copySensitive(context, "note", shareText)
                                        copied = true
                                        scope.launch { delay(2000); copied = false }
                                    }
                                )
                            }
                        }

                        if (checklist && items.isNotEmpty()) {
                            Spacer(Modifier.height(14.dp))
                            val done = items.count { it.done }
                            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                                Text(
                                    "$done OF ${items.size} COMPLETE",
                                    color = if (done == items.size) IncomeGreen else accentColor.copy(0.85f),
                                    fontSize = 10.sp, fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold, letterSpacing = 2.sp
                                )
                                if (done > 0) {
                                    Row {
                                        Text(
                                            "UNCHECK ALL",
                                            color = TextSubtle, fontSize = 10.sp, letterSpacing = 1.sp,
                                            fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier
                                                .clickable {
                                                    vViewModel.updateNoteChecklist(prophecy, items.map { it.copy(done = false) })
                                                }
                                                .padding(horizontal = 4.dp)
                                        )
                                        Spacer(Modifier.width(10.dp))
                                        Text(
                                            "CLEAR DONE",
                                            color = ExpenseRed.copy(0.85f), fontSize = 10.sp, letterSpacing = 1.sp,
                                            fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier
                                                .clickable {
                                                    vViewModel.updateNoteChecklist(prophecy, items.filter { !it.done })
                                                }
                                                .padding(horizontal = 4.dp)
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.height(7.dp))
                            NoteProgressBar(prophecy.checklistProgress(), accentColor, height = 4.dp)
                        }
                    }
                }

                Spacer(Modifier.height(20.dp))

                // ── Body ─────────────────────────────────────────────────────
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(glass)
                        .border(1.dp, GoldTarnished.copy(0.12f), RoundedCornerShape(16.dp))
                        .drawBehind {
                            drawRect(
                                Brush.verticalGradient(listOf(accentColor.copy(0.6f), accentColor.copy(0.15f))),
                                topLeft = Offset(0f, 0f),
                                size = androidx.compose.ui.geometry.Size(3.dp.toPx(), size.height)
                            )
                        }
                ) {
                    if (checklist) {
                        Column(
                            Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(horizontal = 16.dp, vertical = 16.dp)
                        ) {
                            val view = LocalView.current
                            items.forEachIndexed { index, item ->
                                // The tick haptic fires on the same frame the check
                                // springs in — the box, the strike-through and the
                                // progress bar all move together as one event.
                                Row(
                                    Modifier.fillMaxWidth()
                                        .pressable(pressScale = 0.98f, haptic = false, onClick = {
                                            SentinelHaptics.tick(view)
                                            vViewModel.updateNoteChecklist(
                                                prophecy,
                                                items.toMutableList().also { it[index] = item.copy(done = !item.done) }
                                            )
                                        })
                                        .clip(RoundedCornerShape(10.dp))
                                        .padding(horizontal = 6.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    val pop by animateFloatAsState(
                                        if (item.done) 1f else 0f, SentinelMotion.arrive(), label = "check"
                                    )
                                    val boxBg by animateColorAsState(
                                        if (item.done) accentColor.copy(0.18f) else ObsidianGlassTop,
                                        SentinelMotion.default(), label = "boxBg"
                                    )
                                    val boxEdge by animateColorAsState(
                                        if (item.done) accentColor.copy(0.55f) else GoldTarnished.copy(0.25f),
                                        SentinelMotion.default(), label = "boxEdge"
                                    )
                                    val textTint by animateColorAsState(
                                        if (item.done) TextMuted else TextParchment.copy(0.92f),
                                        SentinelMotion.default(), label = "textTint"
                                    )
                                    Box(
                                        Modifier.size(24.dp)
                                            .clip(RoundedCornerShape(7.dp))
                                            .background(boxBg)
                                            .border(1.dp, boxEdge, RoundedCornerShape(7.dp)),
                                        Alignment.Center
                                    ) {
                                        Text(
                                            "✓", color = accentColor, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                                            modifier = Modifier.graphicsLayer {
                                                scaleX = pop; scaleY = pop
                                                alpha = pop.coerceIn(0f, 1f)
                                            }
                                        )
                                    }
                                    Spacer(Modifier.width(12.dp))
                                    Text(
                                        item.text,
                                        color = textTint,
                                        fontSize = 18.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        lineHeight = 24.sp,
                                        textDecoration = if (item.done) TextDecoration.LineThrough else null
                                    )
                                }
                            }
                            if (items.isEmpty()) {
                                Text(
                                    "This checklist is empty — re-forge it to add steps.",
                                    color = TextMuted, fontSize = 16.sp,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                            Spacer(Modifier.height(20.dp))
                        }
                    } else {
                        SelectionContainer {
                            Column(
                                Modifier
                                    .fillMaxSize()
                                    .verticalScroll(rememberScrollState())
                                    .padding(horizontal = 20.dp, vertical = 20.dp)
                            ) {
                                // Cormorant at a book's reading size — it runs small on
                                // the x-height, so it sits well above a sans body.
                                Text(
                                    prophecy.content,
                                    color = TextParchment.copy(0.92f),
                                    fontSize = 19.sp,
                                    fontFamily = CormorantFamily,
                                    fontWeight = FontWeight.Medium,
                                    lineHeight = 30.sp,
                                    letterSpacing = 0.2.sp
                                )
                                Spacer(Modifier.height(24.dp))
                            }
                        }
                    }
                }

                Spacer(Modifier.height(16.dp))

                SentinelActionButton(
                    text = "RE-FORGE PROPHECY",
                    icon = Icons.Default.Edit,
                    bg = GoldInscription,
                    contentColor = BackgroundVoid
                ) { onEdit() }

                Spacer(Modifier.height(28.dp))
            }

            // ── Delete confirm ───────────────────────────────────────────────
            if (showDeleteDialog) {
                SentinelConfirmDelete(
                    itemName = prophecy.title,
                    onConfirm = {
                        scope.launch {
                            isDeleting = true
                            delay(560)
                            vViewModel.deleteProphecy(prophecy)
                            showDeleteDialog = false
                            onBack()
                        }
                    },
                    onDismiss = { showDeleteDialog = false }
                )
            }

            // ── Share confirm ────────────────────────────────────────────────
            // The only other plaintext exits are the cash-book exports, and they warn
            // too. Clipboard copy is different — it is flagged sensitive and clears
            // itself after 30 seconds; a share intent has no such leash.
            if (showShareDialog) {
                AlertDialog(
                    onDismissRequest = { showShareDialog = false },
                    containerColor = ObsidianGlassBottom,
                    shape = RoundedCornerShape(24.dp),
                    modifier = Modifier.popIn().border(1.dp, AmberWarn.copy(0.3f), RoundedCornerShape(24.dp)),
                    title = {
                        Text(
                            "SHARE AS PLAIN TEXT?", color = AmberWarn, fontSize = 16.sp,
                            fontFamily = CinzelFamily, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.5.sp
                        )
                    },
                    text = {
                        Text(
                            "The note leaves the vault unencrypted, into whichever app you pick. The vault cannot take it back.",
                            color = TextSubtle, fontSize = 16.sp, lineHeight = 22.sp
                        )
                    },
                    confirmButton = {
                        Button(
                            onClick = {
                                showShareDialog = false
                                val send = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, shareText)
                                }
                                context.startActivity(Intent.createChooser(send, prophecy.title))
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = AmberWarn),
                            shape = RoundedCornerShape(10.dp)
                        ) {
                            Text(
                                "SHARE", color = BackgroundVoid,
                                fontFamily = CinzelFamily, fontWeight = FontWeight.Bold, letterSpacing = 1.sp
                            )
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { showShareDialog = false }) {
                            Text("CANCEL", color = TextSubtle, fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold)
                        }
                    }
                )
            }
        }
    }
}
