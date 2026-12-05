package com.nikhil.sentinelx.ui.screens

import android.net.Uri
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import coil.compose.AsyncImage
import com.nikhil.sentinelx.data.ChronicleEntity
import com.nikhil.sentinelx.ui.components.*
import com.nikhil.sentinelx.ui.theme.*
import com.nikhil.sentinelx.util.ImageUtils
import kotlin.math.absoluteValue

@Composable
fun ChronicleReaderScreen(
    artifact: ChronicleEntity,
    onExit: () -> Unit
) {
    val context = LocalContext.current

    // ── Page resolution — LOGIC UNCHANGED ────────────────────────────────────
    val pages = remember<List<Any>>(artifact) {
        val list = mutableListOf<Any>()
        fun processImageData(data: String?) {
            if (data.isNullOrEmpty()) return
            val vaultFile = ImageUtils.resolveVaultFile(context, data)
            if (vaultFile != null) { list.add(vaultFile); return }
            if (data.startsWith("content://") || data.startsWith("file://") || data.startsWith("/")) {
                try { list.add(Uri.parse(data)) } catch (_: Exception) {}
            }
        }
        processImageData(artifact.frontImageUri)
        artifact.pages.split("|").filter { it.isNotEmpty() }.forEach { processImageData(it) }
        list
    }

    val pagerState = rememberPagerState(pageCount = { pages.size })
    var showHud    by remember { mutableStateOf(true) }

    // Ambient HUD pulse on the shared clock: 0.5 → 0.8 → 0.5 over five seconds,
    // read only inside draw/layer lambdas. Still under reduced motion.
    val reduce = rememberReduceMotion()
    val pulseSwing = rememberClockPhase(2_500, frozen = reduce, swing = true)
    val hudPulse: () -> Float = { 0.5f + 0.3f * pulseSwing.value }

    Box(Modifier.fillMaxSize().background(ObsidianVoid)) {

        // ── Blurred parallax background ──────────────────────────────────────
        if (pages.isNotEmpty()) {
            AsyncImage(
                model = pages[pagerState.currentPage],
                contentDescription = null,
                modifier = Modifier.fillMaxSize().blur(60.dp).graphicsLayer { alpha = 0.25f },
                contentScale = ContentScale.Crop
            )
        }

        // ── Ambient vignette ──────────────────────────────────────────────────
        Canvas(Modifier.fillMaxSize()) {
            drawRect(
                Brush.radialGradient(
                    listOf(Color.Transparent, ObsidianVoid.copy(0.72f)),
                    center = Offset(size.width / 2, size.height / 2),
                    radius = size.maxDimension * 0.65f
                )
            )
        }

        // ── Pager ─────────────────────────────────────────────────────────────
        HorizontalPager(
            state       = pagerState,
            modifier    = Modifier.fillMaxSize(),
            pageSpacing = 0.dp
        ) { pageIndex ->
            val pageOffset = ((pagerState.currentPage - pageIndex) + pagerState.currentPageOffsetFraction).absoluteValue

            var scale  by remember { mutableStateOf(1f) }
            var offset by remember { mutableStateOf(Offset.Zero) }

            val zoomState = rememberTransformableState { zoomChange, offsetChange, _ ->
                scale = (scale * zoomChange).coerceIn(1f, 5f)
                if (scale > 1f) offset += offsetChange else offset = Offset.Zero
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        alpha  = lerp(0.35f, 1f, 1f - pageOffset.coerceIn(0f, 1f))
                        val s  = lerp(0.82f, 1f, 1f - pageOffset.coerceIn(0f, 1f))
                        scaleX = s; scaleY = s
                    }
                    .clickable(remember { MutableInteractionSource() }, null) { showHud = !showHud }
                    .then(if (scale > 1f) Modifier.transformable(zoomState) else Modifier),
                contentAlignment = Alignment.Center
            ) {
                // Document shadow glow — molten light pooling under the leaf
                Box(
                    Modifier
                        .fillMaxWidth(0.95f)
                        .fillMaxHeight(0.88f)
                        .drawBehind {
                            drawRect(
                                Brush.radialGradient(
                                    listOf(MoltenGold.copy(0.10f), Color.Transparent),
                                    center = Offset(size.width / 2, size.height + 20.dp.toPx()),
                                    radius = size.width * 0.7f
                                )
                            )
                        }
                )

                // Document card
                Card(
                    modifier = Modifier
                        .fillMaxWidth(0.92f)
                        .fillMaxHeight(0.85f)
                        .graphicsLayer {
                            scaleX       = scale
                            scaleY       = scale
                            translationX = offset.x
                            translationY = offset.y
                        }
                        .drawBehind {
                            // Gilt hairline around the leaf
                            drawRoundRect(
                                Brush.linearGradient(
                                    listOf(MoltenGold.copy(0.45f), GoldDark.copy(0.2f), CyanGlow.copy(0.15f))
                                ),
                                cornerRadius = androidx.compose.ui.geometry.CornerRadius(4.dp.toPx()),
                                style = Stroke(1.dp.toPx())
                            )
                        },
                    shape  = RoundedCornerShape(4.dp),
                    colors = CardDefaults.cardColors(containerColor = ObsidianInk),
                    elevation = CardDefaults.cardElevation(defaultElevation = 20.dp)
                ) {
                    AsyncImage(
                        model              = pages[pageIndex],
                        contentDescription = "Page ${pageIndex + 1}",
                        modifier           = Modifier.fillMaxSize(),
                        contentScale       = ContentScale.Fit
                    )
                }

                // Page index dots at bottom of card area
                if (pages.size > 1) {
                    Row(
                        Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 60.dp),
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        repeat(pages.size) { i ->
                            val active = pagerState.currentPage == i
                            val width by animateDpAsState(
                                if (active) 20.dp else 5.dp, SentinelMotion.default(), label = "dot"
                            )
                            Box(
                                Modifier
                                    .size(width, 4.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(
                                        if (active) Brush.horizontalGradient(listOf(MoltenGold, GoldTarnished, GoldDark))
                                        else SolidColor(GoldTarnished.copy(0.22f))
                                    )
                            )
                        }
                    }
                }
            }
        }

        // ── Top HUD ───────────────────────────────────────────────────────────
        AnimatedVisibility(
            visible = showHud,
            enter   = slideInVertically(SentinelMotion.default()) { -it } + fadeIn(SentinelMotion.default()),
            exit    = slideOutVertically(SentinelMotion.default()) { -it } + fadeOut(SentinelMotion.default())
        ) {
            PremiumTopHud(
                title      = artifact.title,
                current    = pagerState.currentPage + 1,
                total      = pages.size,
                hudPulse   = hudPulse,
                onExit     = onExit
            )
        }

        // ── Bottom HUD ────────────────────────────────────────────────────────
        AnimatedVisibility(
            visible  = showHud,
            enter    = slideInVertically(SentinelMotion.default()) { it } + fadeIn(SentinelMotion.default()),
            exit     = slideOutVertically(SentinelMotion.default()) { it } + fadeOut(SentinelMotion.default()),
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            PremiumBottomHud(year = artifact.year, authority = artifact.authority)
        }

        // ── Zoom indicator ─────────────────────────────────────────────────────
        // Shown only when the user zoomed in
        val currentPageZoomed = false // Scale is per-page, handled inside pager
        AnimatedVisibility(
            visible  = !showHud,
            modifier = Modifier.align(Alignment.Center),
            enter    = fadeIn(SentinelMotion.default()),
            exit     = fadeOut(SentinelMotion.default())
        ) {
            Text(
                "TAP TO TOGGLE HUD",
                color = TextParchment.copy(0.28f),
                fontSize = 10.sp,
                letterSpacing = 3.sp,
                fontFamily = CinzelFamily,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
//  PREMIUM TOP HUD — black glass bar, gilt title, the exit ring breathing on the
//  shared clock
// ─────────────────────────────────────────────────────────────────────────────

@Composable
fun PremiumTopHud(
    title: String,
    current: Int,
    total: Int,
    hudPulse: () -> Float,
    onExit: () -> Unit
) {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(top = 52.dp, start = 20.dp, end = 20.dp)
    ) {
        // Glassmorphism background bar
        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(
                    Brush.linearGradient(listOf(ObsidianGlassTop.copy(0.86f), ObsidianGlassBottom.copy(0.90f)))
                )
                .border(
                    1.dp,
                    Brush.linearGradient(listOf(GoldTarnished.copy(0.35f), Color.Transparent, GoldDark.copy(0.18f))),
                    RoundedCornerShape(18.dp)
                )
                .padding(horizontal = 14.dp, vertical = 12.dp)
        ) {
            Row(
                Modifier.fillMaxWidth(),
                Arrangement.SpaceBetween,
                Alignment.CenterVertically
            ) {
                // Close button — its ring breathes with the HUD pulse.
                Box(
                    Modifier.size(38.dp)
                        .pressable(pressScale = 0.9f, onClick = onExit)
                        .clip(CircleShape)
                        .background(ObsidianInk)
                        .drawWithContent {
                            drawContent()
                            val a = hudPulse()
                            drawCircle(
                                Brush.sweepGradient(
                                    listOf(MoltenGold.copy(a * 0.7f), GoldDark.copy(0.1f), MoltenGold.copy(a * 0.7f))
                                ),
                                radius = size.minDimension / 2f - 0.5.dp.toPx(),
                                style = Stroke(1.dp.toPx())
                            )
                        },
                    Alignment.Center
                ) {
                    Icon(Icons.Default.Close, null, tint = GoldTarnished, modifier = Modifier.size(18.dp))
                }

                // Title + status
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(
                        title.uppercase(),
                        style = TextStyle(brush = GoldInscription),
                        fontSize = 13.sp,
                        fontFamily = CinzelFamily,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(Modifier.height(3.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(5.dp)
                                .graphicsLayer { alpha = hudPulse() }
                                .clip(CircleShape)
                                .background(CyanGlow)
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            "SECURE ARCHIVE ACCESS",
                            color = CyanGlow.copy(0.7f), fontSize = 9.sp, letterSpacing = 1.sp,
                            fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                    }
                }

                // Page counter pill
                Box(
                    Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(ObsidianInk.copy(0.85f))
                        .border(1.dp, GoldTarnished.copy(0.3f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text(
                        "$current / $total",
                        color = GoldIce,
                        fontSize = 13.sp,
                        fontFamily = CinzelFamily,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
//  PREMIUM BOTTOM HUD
// ─────────────────────────────────────────────────────────────────────────────

@Composable
fun BottomInfoLayer(year: String, authority: String) = PremiumBottomHud(year, authority)

@Composable
fun PremiumBottomHud(year: String, authority: String) {
    Box(
        Modifier
            .padding(bottom = 48.dp, start = 24.dp, end = 24.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(
                Brush.linearGradient(listOf(ObsidianGlassTop.copy(0.86f), ObsidianGlassBottom.copy(0.92f)))
            )
            .border(
                1.dp,
                Brush.linearGradient(listOf(GoldDark.copy(0.35f), Color.Transparent, GoldTarnished.copy(0.2f))),
                RoundedCornerShape(18.dp)
            )
            .padding(horizontal = 16.dp, vertical = 14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // Shield icon in accent box
            Box(
                Modifier.size(40.dp).clip(RoundedCornerShape(12.dp))
                    .background(GoldDim.copy(0.35f))
                    .border(1.dp, GoldTarnished.copy(0.28f), RoundedCornerShape(12.dp)),
                Alignment.Center
            ) {
                Icon(Icons.Default.Shield, null, tint = GoldTarnished, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    authority.uppercase().ifBlank { "AUTHORITY UNKNOWN" },
                    style = TextStyle(brush = GoldInscription),
                    fontSize = 12.sp,
                    fontFamily = CinzelFamily,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    "DATED: ${year.ifBlank { "—" }}  ·  SEALED BY SENTINEL CORE",
                    color = TextSubtle,
                    fontSize = 9.sp,
                    lineHeight = 13.sp,
                    letterSpacing = 0.8.sp,
                    fontFamily = CinzelFamily,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2
                )
            }
            Spacer(Modifier.width(8.dp))
            // Locked badge
            Box(
                Modifier.clip(RoundedCornerShape(8.dp))
                    .background(CyanGlowDim)
                    .border(1.dp, CyanGlow.copy(0.25f), RoundedCornerShape(8.dp))
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Text(
                    "SEALED",
                    color = CyanGlow, fontSize = 9.sp, letterSpacing = 1.5.sp,
                    fontFamily = CinzelFamily, fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

// Keep old name for any lingering callers
@Composable
fun TopHudLayer(title: String, current: Int, total: Int, onExit: () -> Unit) =
    PremiumTopHud(title, current, total, { 0.6f }, onExit)
