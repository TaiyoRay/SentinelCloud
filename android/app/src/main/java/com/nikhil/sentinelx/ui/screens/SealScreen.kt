package com.nikhil.sentinelx.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.sp
import com.nikhil.sentinelx.ui.theme.*
import com.nikhil.sentinelx.util.SentinelHaptics
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private enum class GateState { IDLE, HOLDING, UNSEALED }

/**
 * The gate ritual, Obsidian Court edition.
 *
 * Hold the sigil while the molten ring closes ([ObsidianMotion.SEAL_HOLD_MS]); the
 * haptic detents quicken as it fills so the hand feels how close the gate is. A tap
 * without a hold is refused with one under-damped spring — a physical head-shake.
 * After the biometric sheet succeeds the sigil flashes cyan
 * ([ObsidianMotion.SEAL_FLASH_MS]); the nav graph then cuts to the Vault, which
 * opens with [SealCurtain] drawing this exact final frame and splitting it apart.
 *
 * Everything drawn lives in [SealFace], shared with the curtain, which is what makes
 * the cut between the two screens invisible.
 */
@Composable
fun SealScreen(onUnsealRequest: (onSuccess: () -> Unit) -> Unit) {
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    // Physical depth: tipping the phone drifts the ring and the logo apart.
    val deviceTilt by rememberDeviceTilt()

    var isHolding by remember { mutableStateOf(false) }
    var isUnsealing by remember { mutableStateOf(false) }

    val progress = remember { Animatable(0f) }
    val flash = remember { Animatable(0f) }
    val pressScale = remember { Animatable(1f) }
    val shake = remember { Animatable(0f) }
    val emphasis by animateFloatAsState(
        if (isHolding || isUnsealing) 1f else 0f, SentinelMotion.gentle(), label = "emphasis"
    )

    // ── The hold: a timer, so linear ───────────────────────────────────────────
    LaunchedEffect(isHolding) {
        if (isHolding && !isUnsealing) {
            progress.snapTo(0f)
            progress.animateTo(1f, tween(ObsidianMotion.SEAL_HOLD_MS, easing = LinearEasing))
            // Only reached if the thumb stayed down the whole way.
            if (isHolding) {
                launch {
                    pressScale.animateTo(1.05f, SentinelMotion.arrive())
                    pressScale.animateTo(1f, SentinelMotion.default())
                }
                onUnsealRequest {
                    isUnsealing = true
                    SentinelHaptics.confirm(view)
                    // The thumb lifted while the biometric sheet was up, so the ring
                    // has drained. Refill it alongside the flash: the curtain draws a
                    // full ring, and the cut to it must not jump.
                    scope.launch { progress.animateTo(1f, tween((ObsidianMotion.SEAL_FLASH_MS * 0.3f).toInt(), easing = FastOutSlowInEasing)) }
                    // Flash in fast, decay slower: light, not a blink.
                    scope.launch {
                        val rise = (ObsidianMotion.SEAL_FLASH_MS * 0.3f).toInt()
                        flash.animateTo(1f, tween(rise, easing = FastOutSlowInEasing))
                        flash.animateTo(0f, tween(ObsidianMotion.SEAL_FLASH_MS - rise, easing = LinearOutSlowInEasing))
                    }
                }
            }
        } else if (!isUnsealing) {
            // Let go early: the ring drains from wherever it got to.
            progress.animateTo(0f, SentinelMotion.default())
        }
    }

    // ── The sigil is a physical object under the thumb ─────────────────────────
    LaunchedEffect(isHolding) {
        if (isUnsealing) return@LaunchedEffect
        if (isHolding) pressScale.animateTo(0.965f, SentinelMotion.press())
        else pressScale.animateTo(1f, SentinelMotion.release())
    }

    // ── Haptic detents that quicken as the ring closes ─────────────────────────
    LaunchedEffect(isHolding) {
        if (isHolding && !isUnsealing) {
            while (isHolding) {
                SentinelHaptics.tick(view)
                delay((150L - (110L * progress.value).toLong()).coerceAtLeast(40L))
            }
        }
    }

    val state = when {
        isUnsealing -> GateState.UNSEALED
        isHolding -> GateState.HOLDING
        else -> GateState.IDLE
    }

    SealFace(
        progress = progress.value,
        flash = flash.value,
        emphasis = emphasis,
        tilt = deviceTilt,
        showMethods = state == GateState.IDLE,
        sigil = Modifier
            .graphicsLayer {
                val s = pressScale.value
                scaleX = s; scaleY = s
                translationX = shake.value
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = {
                        if (isUnsealing) return@detectTapGestures
                        isHolding = true
                        tryAwaitRelease()
                        isHolding = false
                    },
                    onTap = {
                        if (isUnsealing) return@detectTapGestures
                        // Refused: one under-damped spring kicked with velocity —
                        // a decaying head-shake, physics not choreography.
                        scope.launch {
                            SentinelHaptics.reject(view)
                            shake.snapTo(0f)
                            shake.animateTo(0f, spring(dampingRatio = 0.12f, stiffness = 900f), initialVelocity = 2600f)
                        }
                    }
                )
            }
    ) {
        AnimatedContent(
            targetState = state,
            transitionSpec = {
                (slideInVertically(SentinelMotion.default<IntOffset>()) { it / 2 } + fadeIn(SentinelMotion.default()))
                    .togetherWith(slideOutVertically(SentinelMotion.default<IntOffset>()) { -it / 2 } + fadeOut(SentinelMotion.default()))
            },
            label = "status"
        ) { s ->
            when (s) {
                GateState.UNSEALED -> SealStatusUnsealed()
                GateState.HOLDING -> Text(
                    "AUTHORIZING IDENTITY…",
                    color = CyanGlow,
                    fontSize = 12.sp,
                    fontFamily = CinzelFamily,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 3.sp,
                    textAlign = TextAlign.Center
                )
                GateState.IDLE -> Text(
                    "PRESS & HOLD TO UNSEAL",
                    color = GoldDark,
                    fontSize = 12.sp,
                    fontFamily = CinzelFamily,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 3.sp,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}
