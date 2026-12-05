package com.nikhil.sentinelx.ui.screens

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nikhil.sentinelx.data.LoginEntity
import com.nikhil.sentinelx.ui.components.*
import com.nikhil.sentinelx.ui.theme.*
import com.nikhil.sentinelx.util.SecureClipboard
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoginDetailScreen(
    siteName: String,
    entries: List<LoginEntity>,
    onBack: () -> Unit,
    onEdit: (LoginEntity) -> Unit,
    onDelete: (LoginEntity) -> Unit,
    onAddClick: () -> Unit
) {
    var loginToDelete by remember { mutableStateOf<LoginEntity?>(null) }
    val accent = remember(siteName) { siteColor(siteName) }

    SentinelBackground {
        Box(Modifier.fillMaxSize()) {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(horizontal = 22.dp),
                contentPadding = PaddingValues(bottom = 110.dp)
            ) {
                // ── Header ──────────────────────────────────────────────────
                item {
                    Spacer(Modifier.height(56.dp))

                    Box(Modifier.fillMaxWidth()) {
                        // Engraved rune, faint, behind the title row.
                        Text(
                            "ᚠ",
                            modifier = Modifier.align(Alignment.CenterEnd),
                            color = GoldTarnished.copy(0.08f),
                            fontSize = 52.sp,
                            fontFamily = CinzelFamily
                        )

                        // Back + title row
                        Row(Modifier.staggeredEntrance(0), verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier.size(42.dp)
                                    .pressable(pressScale = 0.9f, haptic = false, onClick = onBack)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(Brush.linearGradient(listOf(ObsidianGlassTop, ObsidianGlassBottom)))
                                    .border(1.dp, GoldTarnished.copy(0.2f), RoundedCornerShape(12.dp)),
                                Alignment.Center
                            ) {
                                Icon(Icons.Default.ArrowBack, null, tint = GoldTarnished, modifier = Modifier.size(20.dp))
                            }

                            Spacer(Modifier.width(16.dp))

                            // Site avatar bubble — the site colour as a tint
                            Box(
                                Modifier.size(44.dp).clip(CircleShape)
                                    .background(accent.copy(0.10f))
                                    .border(1.dp, accent.copy(0.35f), CircleShape),
                                Alignment.Center
                            ) {
                                Text(
                                    siteName.take(1).uppercase(),
                                    color = accent,
                                    fontSize = 20.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontFamily = CinzelFamily
                                )
                            }

                            Spacer(Modifier.width(14.dp))

                            Column(Modifier.padding(end = 44.dp)) {
                                Text(
                                    siteName.uppercase(),
                                    style = TextStyle(brush = GoldInscription),
                                    fontSize = 22.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontFamily = CinzelFamily,
                                    letterSpacing = 1.5.sp
                                )
                                Text(
                                    "${entries.size} RECORD${if (entries.size != 1) "S" else ""}",
                                    color = TextSubtle,
                                    fontSize = 10.sp,
                                    fontFamily = CinzelFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    letterSpacing = 2.5.sp
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(20.dp))

                    // Engraved divider, warmed by the site colour at its root
                    Box(
                        Modifier.fillMaxWidth().height(1.dp).background(
                            Brush.horizontalGradient(
                                listOf(accent.copy(0.45f), GoldTarnished.copy(0.22f), Color.Transparent)
                            )
                        )
                    )
                    Spacer(Modifier.height(20.dp))
                }

                // ── Login entry cards ────────────────────────────────────────
                itemsIndexed(entries, key = { _, it -> it.id }) { index, login ->
                    PremiumLoginDetailCard(
                        login = login,
                        accent = accent,
                        // Neighbouring cards lap out of phase so the column never pulses in unison.
                        edgeOffset = (index * 0.23f) % 1f,
                        modifier = Modifier
                            .animateItem(placementSpec = SentinelMotion.default())
                            .staggeredEntrance(index + 1),
                        onEdit = { onEdit(login) },
                        onDeleteRequest = { loginToDelete = login }
                    )
                    Spacer(Modifier.height(12.dp))
                }
            }

            // ── FAB ─────────────────────────────────────────────────────────
            Box(Modifier.align(Alignment.BottomEnd).padding(24.dp)) {
                PremiumFab(Icons.Default.Add, onAddClick)
            }

            // ── Delete dialog ────────────────────────────────────────────────
            if (loginToDelete != null) {
                SentinelConfirmDelete(
                    itemName = loginToDelete?.username ?: "",
                    onConfirm = { onDelete(loginToDelete!!); loginToDelete = null },
                    onDismiss = { loginToDelete = null }
                )
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
//  PREMIUM LOGIN DETAIL CARD
//
//  The hero of the screen: black glass with a molten edge lapping it. The site
//  colour stays a tint (the stripe and the edge's rest); a revealed secret turns
//  the rest cyan — the keyhole's colour — so a decrypted card reads at a glance.
// ─────────────────────────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PremiumLoginDetailCard(
    login: LoginEntity,
    accent: Color,
    modifier: Modifier = Modifier,
    edgeOffset: Float = 0f,
    onEdit: () -> Unit,
    onDeleteRequest: () -> Unit
) {
    val haptic     = LocalHapticFeedback.current
    val context    = LocalContext.current
    val scope      = rememberCoroutineScope()

    var showPassword  by remember { mutableStateOf(false) }
    var copiedField   by remember { mutableStateOf<String?>(null) }  // "user" | "pass"

    // Pulsing glow on password reveal — on the shared clock, and only while revealed.
    val reduce = rememberReduceMotion()
    val glow = rememberClockPhase(2_400, frozen = reduce || !showPassword, swing = true)

    val shape = RoundedCornerShape(18.dp)

    // Swipe dismiss state
    val dismissState = rememberSwipeToDismissBoxState(
        confirmValueChange = { value ->
            when (value) {
                SwipeToDismissBoxValue.StartToEnd -> {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onEdit(); false
                }
                SwipeToDismissBoxValue.EndToStart -> {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onDeleteRequest(); false
                }
                else -> false
            }
        },
        positionalThreshold = { it * 0.45f }
    )

    SwipeToDismissBox(
        state = dismissState,
        modifier = modifier,
        backgroundContent = {
            val dir = dismissState.dismissDirection
            val bgColor = when (dir) {
                SwipeToDismissBoxValue.StartToEnd -> CyanGlow.copy(0.12f)
                SwipeToDismissBoxValue.EndToStart -> ExpenseRed.copy(0.12f)
                else -> Color.Transparent
            }
            Box(
                Modifier.fillMaxSize().clip(shape).background(bgColor).padding(horizontal = 24.dp)
            ) {
                if (dir == SwipeToDismissBoxValue.StartToEnd) {
                    Icon(Icons.Default.Edit, null, tint = CyanGlow, modifier = Modifier.align(Alignment.CenterStart).size(22.dp))
                } else if (dir == SwipeToDismissBoxValue.EndToStart) {
                    Icon(Icons.Default.Delete, null, tint = ExpenseRed, modifier = Modifier.align(Alignment.CenterEnd).size(22.dp))
                }
            }
        }
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(Brush.linearGradient(listOf(ObsidianGlassTop, ObsidianGlassBottom)))
                .drawBehind {
                    // Left accent stripe
                    drawRect(
                        Brush.verticalGradient(listOf(accent.copy(0.7f), accent.copy(0.15f))),
                        topLeft = Offset.Zero,
                        size = Size(3.dp.toPx(), size.height)
                    )
                    // Subtle keyhole glow while the secret is revealed
                    if (showPassword) {
                        drawRect(
                            Brush.radialGradient(
                                listOf(CyanGlow.copy(0.05f + 0.07f * glow.value), Color.Transparent),
                                center = Offset(size.width / 2, size.height / 2),
                                radius = size.maxDimension
                            )
                        )
                    }
                }
                .moltenEdge(
                    18.dp,
                    offset = edgeOffset,
                    rest = if (showPassword) CyanGlow.copy(0.28f) else accent.copy(0.16f)
                )
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    showPassword = !showPassword
                }
                .padding(20.dp)
        ) {
            Column {
                // ── Username row ───────────────────────────────────────────
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "IDENTIFIER",
                            color = TextSubtle,
                            fontSize = 10.sp,
                            fontFamily = CinzelFamily,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 2.5.sp
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(login.username, color = TextParchment, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    }

                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        // Copy username
                        CopyIconButton(
                            copied = copiedField == "user",
                            onClick = {
                                SecureClipboard.copySensitive(context, "username", login.username)
                                copiedField = "user"
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                scope.launch { delay(2000); if (copiedField == "user") copiedField = null }
                            }
                        )

                        // Edit button
                        Box(
                            Modifier.size(32.dp)
                                .pressable(pressScale = 0.85f, haptic = false, onClick = onEdit)
                                .clip(RoundedCornerShape(8.dp))
                                .background(GoldTarnished.copy(0.08f))
                                .border(1.dp, GoldTarnished.copy(0.2f), RoundedCornerShape(8.dp)),
                            Alignment.Center
                        ) {
                            Icon(Icons.Default.Edit, null, tint = GoldTarnished, modifier = Modifier.size(14.dp))
                        }
                    }
                }

                // ── Expand / collapse divider ──────────────────────────────
                Spacer(Modifier.height(14.dp))
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Box(
                        Modifier.weight(1f).height(1.dp).background(
                            Brush.horizontalGradient(
                                listOf(
                                    if (showPassword) CyanGlow.copy(0.3f) else GoldTarnished.copy(0.16f),
                                    Color.Transparent
                                )
                            )
                        )
                    )
                    Spacer(Modifier.width(10.dp))
                    val cyanChip = showPassword || login.isOtpOnly
                    Box(
                        Modifier.clip(RoundedCornerShape(6.dp))
                            .background(if (cyanChip) CyanGlow.copy(0.07f) else GoldTarnished.copy(0.06f))
                            .border(
                                1.dp,
                                if (cyanChip) CyanGlow.copy(0.3f) else GoldTarnished.copy(0.18f),
                                RoundedCornerShape(6.dp)
                            )
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text(
                            when {
                                login.isOtpOnly -> "OTP LOGIN"
                                showPassword -> "DECRYPTED"
                                else -> "TAP TO DECRYPT"
                            },
                            color = if (cyanChip) CyanGlow else TextSubtle,
                            fontSize = 10.sp,
                            fontFamily = CinzelFamily,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 1.5.sp
                        )
                    }
                }

                // ── Password reveal ────────────────────────────────────────
                AnimatedVisibility(
                    visible = showPassword,
                    enter = expandVertically(SentinelMotion.default()) + fadeIn(SentinelMotion.default()),
                    exit  = shrinkVertically(SentinelMotion.default()) + fadeOut(SentinelMotion.default())
                ) {
                    Column {
                        Spacer(Modifier.height(14.dp))
                        if (login.isOtpOnly) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "Signs in with a one-time code — no password stored.",
                                    color = TextSubtle, fontSize = 15.sp, lineHeight = 20.sp,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        } else
                        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.Top) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    "SECRET ACCESS KEY",
                                    color = TextSubtle,
                                    fontSize = 10.sp,
                                    fontFamily = CinzelFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    letterSpacing = 2.5.sp
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    login.password,
                                    color = CyanGlow,
                                    fontSize = 18.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 1.5.sp,
                                    // The pulse reads the clock in the layer, so it never recomposes.
                                    modifier = Modifier.graphicsLayer { alpha = if (reduce) 1f else 0.55f + 0.45f * glow.value }
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            // Copy password
                            CopyIconButton(
                                copied = copiedField == "pass",
                                tint = CyanGlow,
                                onClick = {
                                    SecureClipboard.copySensitive(context, "password", login.password)
                                    copiedField = "pass"
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    scope.launch { delay(2000); if (copiedField == "pass") copiedField = null }
                                }
                            )
                        }

                        Spacer(Modifier.height(14.dp))

                        // Delete row at bottom
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .pressable(pressScale = 0.97f, haptic = false, onClick = onDeleteRequest)
                                .clip(RoundedCornerShape(10.dp))
                                .background(ExpenseRed.copy(0.08f))
                                .border(1.dp, ExpenseRed.copy(0.22f), RoundedCornerShape(10.dp))
                                .padding(horizontal = 14.dp, vertical = 10.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.Delete, null, tint = ExpenseRed, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    "PURGE RECORD",
                                    color = ExpenseRed,
                                    fontSize = 11.sp,
                                    fontFamily = CinzelFamily,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 1.5.sp
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
