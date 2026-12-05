package com.nikhil.sentinelx.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

/**
 * The Obsidian Court backdrop: black glass with a gold nebula drifting one way and
 * a cyan one countering it, plus a faint lift at the centre.
 *
 * The drift runs on the shared clock ([rememberClockPhase]), not on a transition
 * owned by this composable — every screen draws the nebula at the same phase at the
 * same instant, so pushing, popping or unsealing never makes the sky jump. Holds
 * still under reduced motion.
 */
@Composable
fun SentinelBackground(content: @Composable () -> Unit) {
    val reduce = rememberReduceMotion()
    val drift = rememberClockPhase(ObsidianMotion.NEBULA_PERIOD_MS, frozen = reduce, swing = true)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(ObsidianVoid)
            .drawBehind {
                val p = drift.value
                // Gold nebula — upper left, slow drift.
                drawRect(
                    Brush.radialGradient(
                        colors = listOf(GoldDim.copy(alpha = 0.14f + p * 0.05f), Color.Transparent),
                        center = Offset(size.width * (0.15f + p * 0.12f), size.height * (0.20f + p * 0.15f)),
                        radius = size.width * 1.1f
                    )
                )
                // Cyan nebula — lower right, counter drift.
                drawRect(
                    Brush.radialGradient(
                        colors = listOf(CyanGlowDim.copy(alpha = 0.07f + p * 0.03f), Color.Transparent),
                        center = Offset(size.width * (0.85f - p * 0.18f), size.height * (0.78f - p * 0.1f)),
                        radius = size.width * 0.9f
                    )
                )
                // Subtle centre lift.
                drawRect(
                    Brush.radialGradient(
                        colors = listOf(Color(0xFF12121A).copy(alpha = 0.6f), Color.Transparent),
                        center = Offset(size.width * 0.5f, size.height * 0.45f),
                        radius = size.minDimension * 0.8f
                    )
                )
            }
    ) {
        content()
    }
}
