package com.nikhil.sentinelx.ui.screens

import android.media.MediaPlayer
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontFamily.Companion.Monospace
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nikhil.sentinelx.R
import com.nikhil.sentinelx.data.ArtifactEntity
import com.nikhil.sentinelx.data.VaultSection
import com.nikhil.sentinelx.ui.components.*
import com.nikhil.sentinelx.ui.theme.*
import com.nikhil.sentinelx.viewmodel.VaultViewModel

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CardsScreen(
    vViewModel: VaultViewModel = viewModel(),
    onAddClick: () -> Unit,
    onEditClick: () -> Unit,
    onArtifactDetailClick: () -> Unit,
    onBiometricPrompt: (onSuccess: () -> Unit) -> Unit,
    onTransferImport: () -> Unit = {},
    onTransferExport: () -> Unit = {}
) {
    val cardList by vViewModel.allArtifacts.collectAsState()
    var expandedIndex by remember { mutableStateOf(-1) }
    var artifactForDelete by remember { mutableStateOf<ArtifactEntity?>(null) }
    var artifactForOptions by remember { mutableStateOf<ArtifactEntity?>(null) }
    val context = LocalContext.current
    val haptic = LocalHapticFeedback.current
    val mediaPlayer = remember { runCatching { MediaPlayer.create(context, R.raw.card_click) }.getOrNull() }
    DisposableEffect(Unit) { onDispose { mediaPlayer?.release() } }
    // Real holographic cards catch the light when you tip them; these tip with
    // the device, on top of the finger-tracking tilt.
    val deviceTilt by rememberDeviceTilt()

    SentinelBackground {
        Box(Modifier.fillMaxSize()) {
            // Engraved in the corner of the court, behind everything.
            Text(
                "ᛗ",
                modifier = Modifier.align(Alignment.BottomStart).padding(start = 8.dp, bottom = 4.dp),
                color = GoldTarnished.copy(alpha = 0.06f),
                fontSize = 220.sp,
                fontFamily = CinzelFamily,
            )

            if (cardList.isEmpty()) {
                // ── Empty state: the rune, the name, the hint ─────────────────────
                Column(
                    Modifier.fillMaxSize().staggeredEntrance(0),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        "ᛗ",
                        modifier = Modifier.breathe(),
                        color = GoldDark.copy(alpha = 0.35f),
                        fontSize = 96.sp,
                        fontFamily = CinzelFamily,
                    )
                    Spacer(Modifier.height(14.dp))
                    Text(
                        "OMNI-VAULT",
                        style = TextStyle(brush = GoldInscription),
                        fontSize = 18.sp,
                        fontFamily = CinzelFamily,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 4.sp
                    )
                    Spacer(Modifier.height(6.dp))
                    Text("No seals forged yet", color = TextSubtle, fontSize = 16.sp)
                }
            } else {
                Column(Modifier.fillMaxSize()) {
                    Spacer(Modifier.height(56.dp))
                    // Header
                    Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp).staggeredEntrance(0), Arrangement.SpaceBetween, Alignment.Bottom) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "OMNI-VAULT",
                                style = TextStyle(brush = GoldInscription),
                                fontSize = 28.sp,
                                fontWeight = FontWeight.ExtraBold,
                                fontFamily = CinzelFamily,
                                letterSpacing = 1.5.sp,
                                maxLines = 1
                            )
                            Text(
                                "${cardList.size} ARTIFACT${if (cardList.size != 1) "S" else ""} SEALED",
                                color = TextSubtle,
                                fontSize = 11.sp,
                                fontFamily = CinzelFamily,
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = 3.sp
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            VaultTransferButton(VaultSection.CARDS, vViewModel, onTransferImport, onTransferExport)
                            Spacer(Modifier.width(10.dp))
                            Text("ᛗ", color = GoldTarnished.copy(0.08f), fontSize = 40.sp, fontFamily = CinzelFamily)
                        }
                    }
                    Spacer(Modifier.height(36.dp))

                    // Stacked card deck
                    Box(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
                        cardList.forEachIndexed { index, artifact ->
                            val isExpanded = expandedIndex == index
                            val interactionSource = remember { MutableInteractionSource() }
                            val isPressed by interactionSource.collectIsPressedAsState()

                            val yOffset by animateDpAsState(
                                targetValue = when {
                                    isExpanded                          -> 0.dp
                                    expandedIndex != -1 && index > expandedIndex -> (index * 48 + 180).dp
                                    else                                -> (index * 48).dp
                                },
                                animationSpec = spring(Spring.DampingRatioLowBouncy, Spring.StiffnessLow),
                                label = "yOff"
                            )
                            val cardScale by animateFloatAsState(
                                targetValue = if (isPressed) 0.97f else if (isExpanded) 1.02f else 1f,
                                animationSpec = spring(Spring.DampingRatioMediumBouncy), label = "cardScale"
                            )
                            val cardAlpha by animateFloatAsState(
                                targetValue = if (expandedIndex != -1 && !isExpanded) 0.5f else 1f,
                                SentinelMotion.default(), label = "cardAlpha"
                            )

                            Box(
                                modifier = Modifier
                                    .offset(y = yOffset)
                                    .staggeredEntrance(index)
                                    .graphicsLayer {
                                        scaleX = cardScale; scaleY = cardScale; alpha = cardAlpha
                                        rotationY = deviceTilt.x * 3f
                                        rotationX = -deviceTilt.y * 3f
                                        cameraDistance = 24f * density
                                    }
                                    .zIndex(if (isExpanded) 100f else index.toFloat())
                                    // The holographic card is a physical object: the
                                    // touched corner presses into the screen and tracks
                                    // the finger 1:1, springing flat on release.
                                    .tiltOnTouch()
                                    .combinedClickable(
                                        interactionSource = interactionSource,
                                        indication = null,
                                        onClick = {
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            mediaPlayer?.start()
                                            expandedIndex = if (isExpanded) -1 else index
                                        },
                                        onDoubleClick = {
                                            if (isExpanded) {
                                                onBiometricPrompt {
                                                    vViewModel.selectArtifact(artifact)
                                                    onArtifactDetailClick()
                                                }
                                            }
                                        },
                                        onLongClick = {
                                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                            artifactForOptions = artifact
                                        }
                                    )
                            ) {
                                PremiumArtifactCard(
                                    artifact = artifact,
                                    isExpanded = isExpanded,
                                    cardIndex = index,
                                    // A deck is many cards; only the first few (and the
                                    // one drawn out) carry a live molten edge, so the
                                    // motion stays a signal rather than noise.
                                    molten = isExpanded || index < MOLTEN_DECK_LIMIT
                                )
                            }
                        }
                    }
                }
            }

            // ── Premium FAB ────────────────────────────────────────────────────
            Box(
                Modifier.align(Alignment.BottomEnd).padding(24.dp)
            ) {
                PremiumFab(icon = Icons.Default.Add, onClick = onAddClick)
            }
        }

        if (artifactForOptions != null) {
            SentinelOptionDialog(
                onEdit = { vViewModel.selectArtifact(artifactForOptions); onEditClick(); artifactForOptions = null },
                onDeleteRequest = { artifactForDelete = artifactForOptions; artifactForOptions = null },
                onDismiss = { artifactForOptions = null }
            )
        }
        if (artifactForDelete != null) {
            SentinelConfirmDelete(
                itemName = artifactForDelete?.label1 ?: "",
                onConfirm = { artifactForDelete?.let { vViewModel.deleteArtifact(it) }; artifactForDelete = null },
                onDismiss = { artifactForDelete = null }
            )
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
//  HOLOGRAPHIC CARD DESIGN
// ─────────────────────────────────────────────────────────────────────────────

/** How many cards in the collapsed deck keep a live molten edge (≤ ~6 on screen). */
private const val MOLTEN_DECK_LIMIT = 6

/**
 * Each card's own hue, laid over black glass as a tint rather than a fill — so
 * every card in the deck is still unmistakably itself, and a theme swap moves
 * them with the tokens. Ocean, ember, violet, forest, garnet.
 */
private val cardAccents = listOf(CyanGlow, AmberWarn, PurpleMystic, IncomeGreen, CrimsonDied)

/** The holographic face: tinted glass top-left, the void in the middle, a softer tint at the far corner. */
val cardGradients: List<List<Color>> = cardAccents.map { accent ->
    listOf(
        accent.copy(alpha = 0.20f).compositeOver(ObsidianGlassTop),
        ObsidianGlassBottom,
        accent.copy(alpha = 0.13f).compositeOver(ObsidianGlassTop),
    )
}

/** Fehu (wealth) for bank cards, Mannaz (the person) for identity documents. */
internal fun artifactRune(type: String): String = if (type == "BANK") "ᚠ" else "ᛗ"

@Composable
fun PremiumArtifactCard(artifact: ArtifactEntity, isExpanded: Boolean, cardIndex: Int, molten: Boolean = true) {
    // Ambient sheen reads the shared clock — no per-card infinite transition.
    val reduce = rememberReduceMotion()
    val shimmer = rememberClockPhase(3000 + cardIndex * 400, frozen = reduce)

    val isBank = artifact.type == "BANK"
    val accent = cardAccents[cardIndex % cardAccents.size]
    val gradColors = cardGradients[cardIndex % cardGradients.size]
    val shape = RoundedCornerShape(20.dp)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(210.dp)
            .clip(shape)
            .background(Brush.linearGradient(gradColors, Offset(0f, 0f), Offset(Float.POSITIVE_INFINITY, 500f)))
            .drawBehind {
                // Holographic shimmer sweep
                val sweepX = shimmer.value * size.width * 2f - size.width * 0.5f
                drawRect(
                    brush = Brush.linearGradient(
                        listOf(Color.Transparent, GoldIce.copy(0.04f), GoldIce.copy(0.07f), GoldIce.copy(0.04f), Color.Transparent),
                        start = Offset(sweepX, 0f),
                        end = Offset(sweepX + size.width * 0.4f, size.height)
                    )
                )
                // Top highlight line — light catching the bevel
                drawLine(
                    Brush.horizontalGradient(listOf(Color.Transparent, GoldIce.copy(0.16f), Color.Transparent)),
                    Offset(0f, 1.dp.toPx()), Offset(size.width, 1.dp.toPx()),
                    strokeWidth = 1.dp.toPx()
                )
            }
            .then(
                if (molten) Modifier.moltenEdge(20.dp, offset = (cardIndex * 0.17f) % 1f, rest = accent.copy(alpha = 0.22f))
                else Modifier.border(
                    1.dp,
                    Brush.linearGradient(listOf(GoldTarnished.copy(0.40f), accent.copy(0.18f), GoldTarnished.copy(0.22f))),
                    shape
                )
            )
    ) {
        // The card's rune, engraved faintly behind the number.
        Text(
            artifactRune(artifact.type),
            modifier = Modifier.align(Alignment.CenterEnd).padding(end = 18.dp, top = 14.dp),
            color = GoldTarnished.copy(alpha = 0.08f),
            fontSize = 110.sp,
            fontFamily = CinzelFamily,
        )

        Column(Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 22.dp)) {
            // ── Card header ────────────────────────────────────────────────────
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Text(
                    if (isBank) artifact.label1.uppercase() else artifact.type,
                    modifier = Modifier.weight(1f, fill = false),
                    color = GoldIce.copy(0.9f),
                    fontSize = 14.sp,
                    fontFamily = CinzelFamily,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 2.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.width(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(7.dp).clip(CircleShape).background(CyanGlow.copy(0.75f)))
                    Spacer(Modifier.width(5.dp))
                    Text("SECURED", color = CyanGlow.copy(0.7f), fontSize = 9.sp, fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold, letterSpacing = 2.sp)
                }
            }

            Spacer(Modifier.weight(1f))

            // ── Card number / ID ────────────────────────────────────────────────
            val rawNum = artifact.label2.replace(" ", "")
            val masked = if (rawNum.length > 4) "•••• •••• •••• ${rawNum.takeLast(4)}" else "•••• ${rawNum}"
            Text(
                masked,
                color = TextParchment.copy(0.92f),
                fontSize = 18.sp,
                fontFamily = Monospace,
                letterSpacing = 3.sp,
                maxLines = 1
            )

            Spacer(Modifier.height(18.dp))

            // ── Card footer ─────────────────────────────────────────────────────
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.Bottom) {
                if (isBank) {
                    Column(Modifier.weight(1f, fill = false)) {
                        CardCaption("CARDHOLDER")
                        CardName(artifact.label3.uppercase())
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(horizontalAlignment = Alignment.End) {
                        CardCaption("EXPIRES")
                        Text("••/••", color = TextParchment.copy(0.75f), fontSize = 12.sp, fontFamily = Monospace)
                    }
                } else {
                    Column(Modifier.weight(1f, fill = false)) {
                        CardCaption("IDENTITY")
                        CardName(artifact.label1.uppercase())
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(horizontalAlignment = Alignment.End) {
                        CardCaption("STATUS")
                        Text("ENCRYPTED", color = CyanGlow.copy(0.7f), fontSize = 10.sp, fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold, letterSpacing = 1.5.sp)
                    }
                }
            }
        }
    }
}

/** The small engraved caption above a value on a card face. */
@Composable
private fun CardCaption(text: String) {
    Text(text, color = TextSubtle.copy(0.75f), fontSize = 9.sp, fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold, letterSpacing = 1.5.sp)
}

/** A name on a card face — Cinzel, as it would be embossed. */
@Composable
private fun CardName(text: String) {
    Text(
        text,
        color = TextParchment.copy(0.9f),
        fontSize = 13.sp,
        fontFamily = CinzelFamily,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 1.sp,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
}


@Composable
fun SentinelBouncyFab(onClick: () -> Unit) {
    PremiumFab(Icons.Default.Add, onClick)
}

