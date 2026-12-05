package com.nikhil.sentinelx.ui.theme

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.provider.Settings
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import com.nikhil.sentinelx.util.SentinelHaptics
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * The Sentinel motion system.
 *
 * One physics, everywhere: motion starts from the current on-screen value,
 * inherits whatever velocity it already has, and can be grabbed or re-targeted
 * mid-flight — which is exactly what a spring does and a fixed-duration tween
 * cannot. So state-driven motion in this app uses these springs, and tween
 * survives only for looping ambience (shimmers, nebulae) where nothing is ever
 * interrupted.
 *
 * The parameters are Apple's damping/response pairs translated to Compose
 * stiffness (response T → stiffness (2π/T)²): critically damped at ~0.35s for
 * ordinary UI, a touch of bounce only where the gesture itself carried
 * momentum. Overshoot on a menu that merely faded in feels wrong; overshoot on
 * a card the thumb just flicked feels inevitable.
 */
object SentinelMotion {
    /** House default — damping 1.0, response ≈ 0.35s. Settles like a stone in silk. */
    fun <T> default(): SpringSpec<T> = spring(dampingRatio = 1f, stiffness = 340f)

    /** Large/ambient moves — damping 1.0, response ≈ 0.5s. */
    fun <T> gentle(): SpringSpec<T> = spring(dampingRatio = 1f, stiffness = 160f)

    /** Momentum arrivals (something the user threw or summoned) — slight overshoot. */
    fun <T> arrive(): SpringSpec<T> = spring(dampingRatio = 0.8f, stiffness = 340f)

    /** Pointer-down feedback — response ≈ 0.15s, no bounce. Instant or it's dead. */
    fun <T> press(): SpringSpec<T> = spring(dampingRatio = 1f, stiffness = 1800f)

    /** Pointer-up — the press gesture earned a little life on the way back. */
    fun <T> release(): SpringSpec<T> = spring(dampingRatio = 0.55f, stiffness = 480f)

    /** Sheets, dialogs, modal surfaces — damping 0.85, response ≈ 0.3s. */
    fun <T> modal(): SpringSpec<T> = spring(dampingRatio = 0.85f, stiffness = 430f)
}

/**
 * True when the user has switched animations off in system settings
 * (developer options / accessibility set the animator scale to zero).
 * Compose ignores that toggle by itself, so the decorative primitives below
 * honour it here: entrances land instantly, idle motion holds still.
 * Feedback that carries meaning — press scale, state changes — stays.
 */
@Composable
fun rememberReduceMotion(): Boolean {
    val context = LocalContext.current
    return remember {
        runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE, 1f
            ) == 0f
        }.getOrDefault(false)
    }
}

/**
 * The one press interaction. Scale drops the instant the finger lands (with a
 * feather-light haptic), springs back with a little life on release, and the
 * two animations interrupt each other cleanly because they share one
 * [Animatable] — a quick tap mid-press simply re-targets, no jump, no queue.
 *
 * Replaces the per-screen `animateFloatAsState(if (pressed)…)` pattern and the
 * old `bounceClick`: this one owns the click too, so a card is made
 * interactive in a single modifier instead of a scale stacked on a clickable.
 */
@OptIn(ExperimentalFoundationApi::class)
fun Modifier.pressable(
    enabled: Boolean = true,
    pressScale: Float = 0.96f,
    haptic: Boolean = true,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit
): Modifier = composed {
    val interaction = remember { MutableInteractionSource() }
    val view = LocalView.current
    val scale = remember { Animatable(1f) }

    LaunchedEffect(interaction, pressScale, haptic) {
        interaction.interactions.collect { event ->
            when (event) {
                is PressInteraction.Press -> {
                    if (haptic) SentinelHaptics.touch(view)
                    launch { scale.animateTo(pressScale, SentinelMotion.press()) }
                }
                is PressInteraction.Release, is PressInteraction.Cancel ->
                    launch { scale.animateTo(1f, SentinelMotion.release()) }
            }
        }
    }

    this
        .graphicsLayer { scaleX = scale.value; scaleY = scale.value }
        .combinedClickable(
            interactionSource = interaction,
            indication = null,
            enabled = enabled,
            onLongClick = onLongClick,
            onClick = onClick
        )
}

/**
 * Choreographed entrance: rise, fade, settle. Give list items their index and
 * the screen assembles front-to-back instead of blinking into existence.
 *
 * Plays once per appearance of the host screen — `rememberSaveable` keeps an
 * item that scrolled away from re-performing when it scrolls back. Items deep
 * in a list (index > [lastAnimatedIndex]) render instantly: the stagger is an
 * arrival curtain, not a per-row tax on fast scrolling. Under reduced motion
 * everything lands already settled.
 */
fun Modifier.staggeredEntrance(
    index: Int = 0,
    lastAnimatedIndex: Int = 14
): Modifier = composed {
    val reduce = rememberReduceMotion()
    var played by rememberSaveable { mutableStateOf(false) }
    val skip = reduce || played || index > lastAnimatedIndex
    val progress = remember { Animatable(if (skip) 1f else 0f) }

    LaunchedEffect(Unit) {
        if (!skip) {
            delay(minOf(index, 8) * 45L)
            progress.animateTo(1f, spring(dampingRatio = 0.85f, stiffness = 340f))
            played = true
        }
    }

    graphicsLayer {
        val p = progress.value
        alpha = p
        translationY = (1f - p) * 28.dp.toPx()
        val s = 0.97f + 0.03f * p
        scaleX = s
        scaleY = s
    }
}

/**
 * Dialog / overlay content arriving as a material, not a fade: slight scale-up
 * with the modal spring, opacity leading the way. Put it on the dialog's
 * surface (the thing with the background), not the scrim.
 */
fun Modifier.popIn(): Modifier = composed {
    val reduce = rememberReduceMotion()
    val progress = remember { Animatable(if (reduce) 1f else 0f) }
    LaunchedEffect(Unit) {
        if (progress.value < 1f) progress.animateTo(1f, SentinelMotion.modal())
    }
    graphicsLayer {
        val p = progress.value
        alpha = (p * 1.6f).coerceAtMost(1f)
        val s = 0.92f + 0.08f * p
        scaleX = s
        scaleY = s
    }
}

/**
 * The touched corner of the surface presses into the screen and follows the
 * finger 1:1 while it moves — direct manipulation, not an effect played *at*
 * the user. Release springs it home with the bounce the gesture earned.
 * Consumes nothing, so taps and long-presses underneath keep working.
 *
 * Made for the holographic cards; anything with visual depth qualifies.
 */
fun Modifier.tiltOnTouch(maxTiltDegrees: Float = 6f): Modifier = composed {
    val reduce = rememberReduceMotion()
    if (reduce) return@composed this

    val rotX = remember { Animatable(0f) }
    val rotY = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()

    this
        .pointerInput(maxTiltDegrees) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)

                fun retarget(position: Offset, spec: SpringSpec<Float>) {
                    val nx = ((position.x / size.width) - 0.5f) * 2f
                    val ny = ((position.y / size.height) - 0.5f) * 2f
                    scope.launch { rotX.animateTo(-ny * maxTiltDegrees, spec) }
                    scope.launch { rotY.animateTo(nx * maxTiltDegrees, spec) }
                }

                retarget(down.position, SentinelMotion.press())
                drag(down.id) { change -> retarget(change.position, SentinelMotion.press()) }

                scope.launch { rotX.animateTo(0f, SentinelMotion.release()) }
                scope.launch { rotY.animateTo(0f, SentinelMotion.release()) }
            }
        }
        .graphicsLayer {
            rotationX = rotX.value
            rotationY = rotY.value
            cameraDistance = 24f * density
        }
}

/**
 * Scroll-aware visibility for floating controls: scrolling down tucks the FAB
 * away, the first upward pull brings it back. Attach [connection] with
 * `Modifier.nestedScroll` on the container that holds the scrolling list, and
 * wrap the FAB in `AnimatedVisibility(state.visible, enter = scaleIn(...))` so
 * a hidden button also stops taking taps.
 */
@Stable
class ScrollAwareState {
    var visible by mutableStateOf(true)
        private set

    val connection = object : NestedScrollConnection {
        override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
            // Small dead zone so finger tremor while reading doesn't flicker it.
            if (available.y < -8f) visible = false
            else if (available.y > 8f) visible = true
            return Offset.Zero
        }
    }
}

@Composable
fun rememberScrollAware(): ScrollAwareState = remember { ScrollAwareState() }

/**
 * The large-title collapse: as the list scrolls, the header shrinks toward its
 * top-left corner, fades a little, and travels slower than the content —
 * scroll position *is* the animation progress, so it tracks the finger 1:1 and
 * reverses for free. Put it on the big serif header when the header is the
 * first item of the given [listState]'s list.
 */
fun Modifier.collapseOnScroll(
    listState: LazyListState,
    collapseOverPx: Float = 340f
): Modifier = graphicsLayer {
    val offset =
        if (listState.firstVisibleItemIndex == 0) listState.firstVisibleItemScrollOffset.toFloat()
        else collapseOverPx
    val p = (offset / collapseOverPx).coerceIn(0f, 1f)
    transformOrigin = TransformOrigin(0f, 0f)
    val s = 1f - 0.12f * p
    scaleX = s
    scaleY = s
    alpha = 1f - 0.38f * p
    // Parallax: the title leaves at 80% of content speed, so it reads as a
    // layer above the list rather than a row inside it.
    translationY = offset * 0.2f
}

/**
 * How far the device is tilted away from where the user was just holding it,
 * as an Offset in -1..1 per axis. The baseline follows slowly, so any resting
 * grip becomes neutral and only *movement* registers — tip the phone and the
 * layers that consume this drift apart, giving screens physical depth.
 *
 * Uses the game rotation vector (no magnetometer, no permissions); returns a
 * static zero when the sensor is missing or the user has motion reduced.
 * Registered only while the calling composable is on screen.
 */
@Composable
fun rememberDeviceTilt(sensitivity: Float = 6f): State<Offset> {
    val context = LocalContext.current
    val reduce = rememberReduceMotion()
    val tilt = remember { mutableStateOf(Offset.Zero) }
    if (reduce) return tilt

    DisposableEffect(sensitivity) {
        val manager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val sensor = manager?.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
            ?: manager?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        if (manager == null || sensor == null) {
            onDispose { }
        } else {
            val rotation = FloatArray(9)
            val orientation = FloatArray(3)
            var basePitch = Float.NaN
            var baseRoll = Float.NaN
            val listener = object : SensorEventListener {
                override fun onSensorChanged(event: SensorEvent) {
                    SensorManager.getRotationMatrixFromVector(rotation, event.values)
                    SensorManager.getOrientation(rotation, orientation)
                    val pitch = orientation[1]
                    val roll = orientation[2]
                    if (basePitch.isNaN()) { basePitch = pitch; baseRoll = roll }
                    // The neutral grip drifts toward wherever the hand settles…
                    basePitch += (pitch - basePitch) * 0.02f
                    baseRoll += (roll - baseRoll) * 0.02f
                    val x = ((roll - baseRoll) * sensitivity).coerceIn(-1f, 1f)
                    val y = ((pitch - basePitch) * sensitivity).coerceIn(-1f, 1f)
                    // …and the output is smoothed so it glides instead of jittering.
                    val prev = tilt.value
                    tilt.value = Offset(
                        prev.x + (x - prev.x) * 0.15f,
                        prev.y + (y - prev.y) * 0.15f
                    )
                }
                override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
            }
            manager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
            onDispose { manager.unregisterListener(listener) }
        }
    }
    return tilt
}

/**
 * Idle life for the few elements that should visibly breathe while nothing is
 * happening — the Seal's ring, a FAB's glow. Slow (well clear of the 0.2 Hz
 * vestibular trigger zone), subtle, and completely still under reduced motion.
 */
fun Modifier.breathe(
    minScale: Float = 0.985f,
    maxAlpha: Float = 1f,
    minAlpha: Float = 0.82f,
    periodMillis: Int = 3600
): Modifier = composed {
    val reduce = rememberReduceMotion()
    if (reduce) return@composed this

    // Looping ambience is the one place tween belongs: nothing interrupts it.
    val transition = rememberInfiniteTransition(label = "breathe")
    val p by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(periodMillis / 2, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "breathePhase"
    )
    graphicsLayer {
        val s = minScale + (1f - minScale) * p
        scaleX = s
        scaleY = s
        alpha = minAlpha + (maxAlpha - minAlpha) * p
    }
}
