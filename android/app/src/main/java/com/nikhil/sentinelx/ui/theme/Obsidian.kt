package com.nikhil.sentinelx.ui.theme

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nikhil.sentinelx.R
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

// ═════════════════════════════════════════════════════════════════════════════
//  OBSIDIAN COURT — the shared visual primitives.
//
//  The approved concept lives at branding/concepts/index.html (direction 01).
//  The desktop app carries a mirror of this file (ui/theme/Obsidian.kt) built on
//  the same names, tokens and timings, so both apps move the same way. Keep the
//  numbers in step when changing either.
// ═════════════════════════════════════════════════════════════════════════════

// ── Tokens ───────────────────────────────────────────────────────────────────

/** Black glass — the page itself. */
val ObsidianVoid = Color(0xFF06060A)
/** Tile glass, top-left of its 160° gradient. */
val ObsidianGlassTop = Color(0xFF17171E)
/** Tile glass, bottom-right. */
val ObsidianGlassBottom = Color(0xFF0D0D12)
/** The sigil's inner disc. */
val ObsidianInk = Color(0xFF0B0B10)
/** Gold at its hottest — the molten edge, the hold ring, display gradients. */
val MoltenGold = GoldShimmer

/** Gold display text: molten at the top, aged at the foot. */
val GoldInscription = Brush.verticalGradient(listOf(GoldShimmer, GoldTarnished, GoldDark))

// ── Timings ──────────────────────────────────────────────────────────────────

object ObsidianMotion {
    /** One lap of the molten highlight around a tile. */
    const val EDGE_PERIOD_MS = 7_000
    /** The Seal's dashed tick ring. */
    const val TICKS_PERIOD_MS = 30_000
    /** The Seal's rune ring. */
    const val RUNES_PERIOD_MS = 90_000
    /** Nebula drift, one way (it ping-pongs). */
    const val NEBULA_PERIOD_MS = 18_000
    /** How long the thumb holds before the biometric sheet. */
    const val SEAL_HOLD_MS = 1_000
    /** The sigil's flash after a successful unseal. */
    const val SEAL_FLASH_MS = 600
    /** The two halves of the seal sliding apart. */
    const val SEAL_SPLIT_MS = 550
    /** Expo-out with a hard start: a curtain yanked, not drifted. */
    val Split = CubicBezierEasing(0.7f, 0f, 0.2f, 1f)
}

// ── Shared clock ─────────────────────────────────────────────────────────────

/**
 * Where a repeating cycle of [periodMillis] stands right now, 0..1, read from the
 * monotonic clock rather than from when the caller was composed.
 *
 * That is the point: every screen that draws the nebula, the rune ring or a molten
 * edge reads the same phase at the same instant, so a navigation that swaps one
 * screen for another (the Seal handing over to the curtain) cannot make ambient
 * motion jump.
 */
fun clockPhase(periodMillis: Int): Float =
    ((System.nanoTime() / 1_000_000L) % periodMillis).toFloat() / periodMillis

/** [clockPhase] folded into a 0→1→0 swing, eased at both ends. */
fun clockSwing(periodMillis: Int): Float {
    val p = clockPhase(periodMillis * 2)
    val t = 1f - abs(2f * p - 1f)
    return t * t * (3f - 2f * t)
}

/**
 * A per-frame [clockPhase]. Read `.value` inside a draw or graphicsLayer lambda so
 * only the drawing reruns, never the composition. Holds still when [frozen].
 */
@Composable
fun rememberClockPhase(periodMillis: Int, frozen: Boolean = false, swing: Boolean = false): State<Float> {
    val read = { if (swing) clockSwing(periodMillis) else clockPhase(periodMillis) }
    val phase = remember { mutableFloatStateOf(read()) }
    if (!frozen) {
        LaunchedEffect(periodMillis, swing) {
            while (true) withFrameMillis { phase.floatValue = read() }
        }
    }
    return phase
}

// ── Molten edge ──────────────────────────────────────────────────────────────

/**
 * A hairline gold border with a molten highlight that laps it forever.
 *
 * The ring is clipped as an even-odd path (outer rounded rect minus inner), then a
 * sweep gradient is rotated around the centre inside that clip — so the highlight
 * travels and the border itself never moves. [offset] (0..1) staggers neighbouring
 * tiles so a grid never pulses in unison. Still, but present, under reduced motion.
 */
fun Modifier.moltenEdge(
    corner: Dp = 16.dp,
    width: Dp = 1.dp,
    periodMillis: Int = ObsidianMotion.EDGE_PERIOD_MS,
    offset: Float = 0f,
    rest: Color = GoldTarnished.copy(alpha = 0.16f),
): Modifier = composed {
    val reduce = rememberReduceMotion()
    val phase = rememberClockPhase(periodMillis, frozen = reduce)
    drawWithCache {
        val w = width.toPx()
        val r = corner.toPx()
        val ring = Path().apply {
            fillType = PathFillType.EvenOdd
            addRoundRect(RoundRect(Rect(Offset.Zero, size), CornerRadius(r)))
            addRoundRect(
                RoundRect(
                    Rect(Offset(w, w), Size(size.width - 2 * w, size.height - 2 * w)),
                    CornerRadius((r - w).coerceAtLeast(0f))
                )
            )
        }
        val mid = Offset(size.width / 2f, size.height / 2f)
        val sweep = Brush.sweepGradient(
            0f to Color.Transparent, 0.68f to Color.Transparent,
            0.80f to MoltenGold, 0.86f to GoldTarnished,
            0.96f to Color.Transparent, 1f to Color.Transparent,
            center = mid
        )
        val reach = hypot(size.width, size.height)
        onDrawWithContent {
            drawContent()
            clipPath(ring) {
                drawRect(rest)
                rotate(((phase.value + offset) % 1f) * 360f, pivot = mid) {
                    drawRect(sweep, topLeft = Offset(mid.x - reach, mid.y - reach), size = Size(reach * 2, reach * 2))
                }
            }
        }
    }
}

// ── Rune tile ────────────────────────────────────────────────────────────────

/**
 * The Obsidian Court tile: black glass at 160°, a molten edge, a rune engraved
 * faintly in the corner, an uppercase label, and whatever value [content] draws.
 * Tilts under the finger and presses like every other card in the app.
 */
@Composable
fun ObsidianTile(
    label: String,
    modifier: Modifier = Modifier,
    rune: String? = null,
    edgeOffset: Float = 0f,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier
            .then(if (onClick != null) Modifier.pressable(onClick = onClick) else Modifier)
            .tiltOnTouch(5f)
            .clip(shape)
            .background(Brush.linearGradient(listOf(ObsidianGlassTop, ObsidianGlassBottom)))
            .moltenEdge(16.dp, offset = edgeOffset)
    ) {
        if (rune != null) {
            Text(
                rune,
                modifier = Modifier.align(Alignment.TopEnd).padding(end = 10.dp),
                color = GoldTarnished.copy(alpha = 0.09f),
                fontSize = 46.sp,
                fontFamily = CinzelFamily,
            )
        }
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 13.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                label.uppercase(),
                color = TextSubtle,
                fontSize = 11.sp,
                fontFamily = CormorantFamily,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 2.sp,
            )
            content()
        }
    }
}

// ── The sealed face ──────────────────────────────────────────────────────────

private const val RUNES = "ᚠᚢᚦᚨᚱᚲᚷᚹᚺᚾᛁᛃᛇᛈᛉᛊᛏᛒᛖᛗᛚᛜᛞᛟ"

/**
 * Everything the Seal shows: the nebula, the slow rune ring, the dashed tick ring,
 * the molten hold ring, the logo, and the words beneath.
 *
 * It is a pure function of its arguments plus the shared clock — which is what lets
 * [SealCurtain] redraw the Seal's last frame exactly and split it open after the
 * navigation has already swapped screens.
 *
 * @param progress the hold ring, 0..1.
 * @param flash the unseal flash, 0..1 (the Seal drives it up and back down).
 * @param emphasis 0 at rest, 1 while held or unsealing: runes brighten, glow swells.
 * @param sigil modifier for the logo — where the Seal hangs its pointer input,
 *   press scale and refusal shake.
 * @param status the line under the title (the Seal animates it; the curtain doesn't).
 */
@Composable
fun SealFace(
    progress: Float,
    flash: Float,
    emphasis: Float,
    modifier: Modifier = Modifier,
    tilt: Offset = Offset.Zero,
    sigil: Modifier = Modifier,
    showMethods: Boolean = true,
    status: @Composable () -> Unit,
) {
    val reduce = rememberReduceMotion()
    val ticks = rememberClockPhase(ObsidianMotion.TICKS_PERIOD_MS, frozen = reduce)
    val runeTurn = rememberClockPhase(ObsidianMotion.RUNES_PERIOD_MS, frozen = reduce)
    val pulse = rememberClockPhase(2_400, frozen = reduce, swing = true)
    val measurer = rememberTextMeasurer()
    // Measured once: the hold recomposes this every frame and the runes never change.
    val runeLayouts = remember(measurer) {
        val style = TextStyle(fontSize = 14.sp, color = GoldTarnished)
        RUNES.map { measurer.measure(it.toString(), style) }
    }

    SentinelBackground {
        Column(
            modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(300.dp)
                    .graphicsLayer {
                        val s = 1f + 0.08f * flash
                        scaleX = s; scaleY = s
                    }
            ) {
                // Rings: ticks, base, molten hold arc, flash bloom.
                Box(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            translationX = tilt.x * 10.dp.toPx()
                            translationY = tilt.y * 10.dp.toPx()
                        }
                        .drawWithCache {
                            onDrawBehind {
                                val c = center
                                val outer = size.minDimension / 2f - 6.dp.toPx()

                                // Dashed tick ring, slow.
                                rotate(ticks.value * 360f, c) {
                                    val n = 96
                                    for (i in 0 until n) {
                                        val a = (i * 2 * PI / n).toFloat()
                                        val r1 = outer - 3.dp.toPx(); val r2 = outer
                                        drawLine(
                                            GoldTarnished.copy(alpha = 0.32f + 0.25f * emphasis),
                                            Offset(c.x + cos(a) * r1, c.y + sin(a) * r1),
                                            Offset(c.x + cos(a) * r2, c.y + sin(a) * r2),
                                            strokeWidth = 1.2.dp.toPx()
                                        )
                                    }
                                }

                                // Rune ring, slower still, counter to the ticks.
                                val runeR = outer - 26.dp.toPx()
                                rotate(-runeTurn.value * 360f, c) {
                                    runeLayouts.forEachIndexed { i, layout ->
                                        rotate(i * (360f / runeLayouts.size), c) {
                                            drawText(
                                                layout,
                                                topLeft = Offset(c.x - layout.size.width / 2f, c.y - runeR - layout.size.height / 2f),
                                                alpha = 0.45f + 0.45f * emphasis
                                            )
                                        }
                                    }
                                }

                                // Base ring + molten hold arc.
                                val ringR = outer - 46.dp.toPx()
                                val tl = Offset(c.x - ringR, c.y - ringR)
                                val sz = Size(ringR * 2, ringR * 2)
                                drawCircle(GoldTarnished.copy(alpha = 0.18f), ringR, c, style = Stroke(3.dp.toPx()))
                                val sweep = progress * 360f
                                if (sweep > 0.5f) {
                                    // Soft under-glow, then the crisp molten line on top.
                                    drawArc(MoltenGold.copy(alpha = 0.22f), -90f, sweep, false, tl, sz, style = Stroke(9.dp.toPx(), cap = StrokeCap.Round))
                                    drawArc(
                                        Brush.sweepGradient(listOf(GoldTarnished, MoltenGold, GoldTarnished), center = c),
                                        -90f, sweep, false, tl, sz, style = Stroke(3.dp.toPx(), cap = StrokeCap.Round)
                                    )
                                    // The tip burns brightest — the eye follows it home.
                                    val tip = ((-90f + sweep) * PI / 180f).toFloat()
                                    val tp = Offset(c.x + cos(tip) * ringR, c.y + sin(tip) * ringR)
                                    drawCircle(MoltenGold.copy(alpha = 0.35f), 9.dp.toPx(), tp)
                                    drawCircle(Color.White.copy(alpha = 0.9f), 3.dp.toPx(), tp)
                                }

                                // Unseal bloom: cyan light from the keyhole outward.
                                if (flash > 0f) {
                                    drawCircle(
                                        Brush.radialGradient(
                                            listOf(CyanGlow.copy(alpha = 0.55f * flash), Color.Transparent),
                                            center = c, radius = ringR * 1.25f
                                        ),
                                        ringR * 1.25f, c
                                    )
                                }
                            }
                        }
                )

                // The logo — the brand's own keyhole is the sigil's heart.
                Image(
                    painter = painterResource(R.drawable.sentinel_logo),
                    contentDescription = "The Seal",
                    modifier = sigil
                        .size(176.dp)
                        .graphicsLayer {
                            translationX = -tilt.x * 5.dp.toPx()
                            translationY = -tilt.y * 5.dp.toPx()
                        }
                        .clip(CircleShape)
                        .drawBehind {
                            drawCircle(
                                Brush.radialGradient(
                                    listOf(
                                        GoldTarnished.copy(alpha = 0.10f + 0.12f * pulse.value + 0.30f * emphasis),
                                        CyanGlow.copy(alpha = 0.10f * flash),
                                        Color.Transparent
                                    )
                                ),
                                radius = size.maxDimension * 0.8f
                            )
                        }
                )
            }

            Spacer(Modifier.height(44.dp))
            Text(
                "SENTINEL CLOUD",
                style = TextStyle(brush = GoldInscription),
                fontSize = 22.sp,
                fontWeight = FontWeight.ExtraBold,
                fontFamily = CinzelFamily,
                letterSpacing = 5.sp,
                maxLines = 1
            )
            Spacer(Modifier.height(14.dp))
            status()
            Spacer(Modifier.height(8.dp))
            Text(
                "FINGERPRINT · FACE · PIN",
                color = TextMuted.copy(0.5f),
                fontSize = 10.sp,
                fontFamily = CormorantFamily,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 2.sp,
                modifier = Modifier.graphicsLayer { alpha = if (showMethods) 1f else 0f }
            )
        }
    }
}

/** The words under the title once the gate has accepted you. */
@Composable
fun SealStatusUnsealed() {
    Text(
        "UNSEALED",
        color = MoltenGold,
        fontSize = 12.sp,
        fontFamily = CinzelFamily,
        fontWeight = FontWeight.Bold,
        letterSpacing = 4.sp,
    )
}

// ── The curtain ──────────────────────────────────────────────────────────────

private val LeftHalf = GenericShape { size, _ -> addRect(Rect(0f, 0f, size.width / 2f, size.height)) }
private val RightHalf = GenericShape { size, _ -> addRect(Rect(size.width / 2f, 0f, size.width, size.height)) }

/**
 * The seal cracking open. Drawn over the Vault the moment the navigation lands:
 * two copies of the Seal's final frame, each clipped to one half, slide out to the
 * screen edges while the dashboard's own entrance plays underneath. Calls [onOpened]
 * when the halves have left the screen (immediately under reduced motion).
 */
@Composable
fun SealCurtain(onOpened: () -> Unit) {
    val reduce = rememberReduceMotion()
    val open = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        if (!reduce) open.animateTo(1f, tween(ObsidianMotion.SEAL_SPLIT_MS, easing = ObsidianMotion.Split))
        onOpened()
    }
    if (reduce) return
    Box(Modifier.fillMaxSize()) {
        listOf(-1f to LeftHalf, 1f to RightHalf).forEach { (side, half) ->
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        translationX = side * open.value * size.width / 2f
                        shape = half
                        clip = true
                    }
                    .drawWithCache {
                        // A gold seam on the inner edge of each half, like a cut through metal.
                        val x = size.width / 2f - side * 0.5.dp.toPx()
                        onDrawWithContent {
                            drawContent()
                            drawLine(GoldTarnished.copy(alpha = 0.35f), Offset(x, 0f), Offset(x, size.height), 1.dp.toPx())
                        }
                    }
            ) {
                SealFace(progress = 1f, flash = 0f, emphasis = 1f, showMethods = false) { SealStatusUnsealed() }
            }
        }
    }
}
