package com.nikhil.sentinelx.desktop.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nikhil.sentinelx.desktop.ui.components.requestWhenReady
import com.nikhil.sentinelx.desktop.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.nikhil.sentinelx.desktop.core.cloud.DEFAULT_CLOUD_SERVER

/** Same floor as the account pane's password change. Long, because there is no recovery. */
private const val MIN_PASSWORD = 10

private enum class GateMode { UNLOCK, SIGN_IN, CREATE }

/**
 * The gate — the desktop Seal, Obsidian Court edition, in Sentinel Cloud's three forms:
 *
 * - **UNLOCK**: this computer already holds a copy of an account. The account password
 *   unwraps the account's vault key from `account.json` and opens the copy — offline too.
 * - **SIGN IN**: first run on this computer; the copy is filled by the first sync.
 * - **CREATE**: a new account, made with a join code from an admin.
 *
 * The sigil's molten ring fills while Argon2id derives the key (about a second by
 * design, longer with the network round-trips of a sign-in). On success the sigil
 * flashes; [onUnlocked] then hands over to the shell, which opens under [SealCurtain]
 * drawing this exact frame split in two. A wrong password drains the ring and shakes.
 *
 * @param onUnlocked called once the flash has played, with how the gate looked.
 */
@Composable
fun UnlockScreen(state: AppState, startCreating: Boolean = false, onUnlocked: (GateLook) -> Unit) {
    val account = state.localAccount
    var mode by remember {
        mutableStateOf(if (account != null) GateMode.UNLOCK else if (startCreating) GateMode.CREATE else GateMode.SIGN_IN)
    }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var joinCode by remember { mutableStateOf("") }
    var server by remember { mutableStateOf(DEFAULT_CLOUD_SERVER) }
    var editingServer by remember { mutableStateOf(false) }
    var working by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    val progress = remember { Animatable(0f) }
    val flash = remember { Animatable(0f) }
    val shake = remember { Animatable(0f) }
    val emphasis by animateFloatAsState(if (working) 1f else 0f, spring(dampingRatio = 1f, stiffness = 160f), label = "emphasis")
    val compact = mode != GateMode.UNLOCK
    val subtitle = when (mode) {
        GateMode.UNLOCK -> "SPEAK THE WORD"
        GateMode.SIGN_IN -> "ENTER THE COURT"
        GateMode.CREATE -> "FORGE AN ACCOUNT"
    }

    LaunchedEffect(mode) { focus.requestWhenReady() }

    val creating = mode == GateMode.CREATE
    val tooShort = creating && password.isNotEmpty() && password.length < MIN_PASSWORD
    val mismatch = creating && confirm.isNotEmpty() && password != confirm
    val canSubmit = state.busy == null && !working && when (mode) {
        GateMode.UNLOCK -> password.isNotEmpty()
        GateMode.SIGN_IN -> username.isNotBlank() && password.isNotEmpty() && server.isNotBlank()
        GateMode.CREATE -> joinCode.isNotBlank() && username.isNotBlank() && server.isNotBlank() &&
                password.length >= MIN_PASSWORD && password == confirm
    }

    fun submit() {
        if (!canSubmit) return
        working = true
        val look = GateLook(subtitle, compact)
        scope.launch {
            // The ring runs ahead of the work and waits near the top for it, so a fast
            // machine never shows a ring that stalls halfway.
            val ring = launch { progress.animateTo(0.88f, tween(1_100, easing = FastOutSlowInEasing)) }
            // Argon2id (and, signing in, the network) — never on the UI thread.
            val ok = withContext(Dispatchers.Default) {
                when (mode) {
                    GateMode.UNLOCK -> state.unlockCloud(password.toCharArray())
                    GateMode.SIGN_IN -> state.joinCloud(server, username, password.toCharArray(), joinCode = null)
                    GateMode.CREATE -> state.joinCloud(server, username, password.toCharArray(), joinCode = joinCode)
                }
            }
            ring.cancel()
            password = ""
            confirm = ""
            if (ok) {
                progress.animateTo(1f, tween(180, easing = FastOutSlowInEasing))
                val rise = (ObsidianMotion.SEAL_FLASH_MS * 0.3f).toInt()
                flash.animateTo(1f, tween(rise, easing = FastOutSlowInEasing))
                flash.animateTo(0f, tween(ObsidianMotion.SEAL_FLASH_MS - rise, easing = LinearOutSlowInEasing))
                onUnlocked(look)
            } else {
                working = false
                launch { progress.animateTo(0f, spring(dampingRatio = 1f, stiffness = 340f)) }
                shake.snapTo(0f)
                shake.animateTo(0f, spring(dampingRatio = 0.12f, stiffness = 900f), initialVelocity = 2600f)
            }
        }
    }

    fun switchTo(next: GateMode) {
        mode = next
        password = ""; confirm = ""
        state.error = null
    }

    GateFace(
        progress = progress.value,
        flash = flash.value,
        emphasis = emphasis,
        subtitle = subtitle,
        compact = compact,
        sigil = Modifier.graphicsLayer { translationX = shake.value }
    ) {
        if (flash.value > 0f || (working && state.error == null && !state.locked)) {
            SealStatusUnsealed()
            return@GateFace
        }

        when (mode) {
            GateMode.UNLOCK -> {
                SealField(
                    value = password,
                    onValueChange = { password = it },
                    label = "PASSWORD",
                    secret = true,
                    modifier = Modifier.focusRequester(focus),
                    onSubmit = { submit() }
                )
            }
            GateMode.SIGN_IN, GateMode.CREATE -> {
                val nameField: @Composable (Modifier, Modifier) -> Unit = { field, outer ->
                    SealField(
                        value = username,
                        onValueChange = { username = it.lowercase().filter { c -> c.isLetterOrDigit() || c in "._-" }.take(32) },
                        label = "USERNAME",
                        modifier = field,
                        onSubmit = { submit() },
                        outer = outer
                    )
                }
                if (creating) {
                    Row(Modifier.fillMaxWidth()) {
                        SealField(joinCode, { joinCode = it.uppercase().take(20) }, "JOIN CODE",
                            modifier = Modifier.focusRequester(focus), onSubmit = { submit() }, outer = Modifier.weight(1f))
                        Spacer(Modifier.width(10.dp))
                        nameField(Modifier, Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(Modifier.fillMaxWidth()) {
                        SealField(password, { password = it }, "PASSWORD", secret = true,
                            onSubmit = { submit() }, outer = Modifier.weight(1f))
                        Spacer(Modifier.width(10.dp))
                        SealField(confirm, { confirm = it }, "CONFIRM", secret = true,
                            onSubmit = { submit() }, outer = Modifier.weight(1f))
                    }
                } else {
                    nameField(Modifier.focusRequester(focus), Modifier.fillMaxWidth())
                    Spacer(Modifier.height(10.dp))
                    SealField(password, { password = it }, "PASSWORD", secret = true, onSubmit = { submit() })
                }
            }
        }

        Spacer(Modifier.height(6.dp))
        val message: Pair<String, Color>? = when {
            state.error != null -> state.error!! to ExpenseRed
            mismatch -> "Passwords do not match." to ExpenseRed
            tooShort -> "At least $MIN_PASSWORD characters." to AmberWarn
            creating -> "No recovery: forget this password and the cloud copy is gone." to TextMuted
            mode == GateMode.SIGN_IN -> "Your vault downloads to this computer, encrypted." to TextMuted
            else -> null
        }
        Box(Modifier.height(34.dp), contentAlignment = Alignment.Center) {
            message?.let { (text, color) ->
                Text(text, color = color, fontSize = 12.5.sp, letterSpacing = 0.3.sp, maxLines = 2)
            }
        }

        GoldButton(
            text = when {
                state.busy != null -> state.busy!!.uppercase()
                mode == GateMode.UNLOCK -> "UNSEAL"
                mode == GateMode.SIGN_IN -> "SIGN IN"
                else -> "CREATE ACCOUNT"
            },
            enabled = canSubmit,
            onClick = { submit() }
        )

        Spacer(Modifier.height(14.dp))
        when (mode) {
            GateMode.UNLOCK -> account?.let {
                Text(
                    "Signed in as ${it.username} · ${it.server.removePrefix("https://").removePrefix("http://")}",
                    color = TextMuted.copy(0.85f),
                    fontSize = 11.sp
                )
            }
            GateMode.SIGN_IN, GateMode.CREATE -> {
                GateLink(
                    if (creating) "Have an account? Sign in" else "New? Create an account with a join code"
                ) { switchTo(if (creating) GateMode.SIGN_IN else GateMode.CREATE) }
                Spacer(Modifier.height(8.dp))
                if (editingServer) {
                    SealField(server, { server = it.trim() }, "SERVER", onSubmit = { editingServer = false })
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "Server: ${server.removePrefix("https://").removePrefix("http://")}",
                            color = TextMuted.copy(0.8f),
                            fontSize = 11.sp
                        )
                        Spacer(Modifier.width(8.dp))
                        GateLink("change", small = true) { editingServer = true }
                    }
                }
            }
        }
    }
}

@Composable
private fun GateLink(text: String, small: Boolean = false, onClick: () -> Unit) {
    Text(
        text,
        color = CyanGlow.copy(0.85f),
        fontSize = if (small) 11.sp else 12.sp,
        letterSpacing = 0.3.sp,
        modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable(onClick = onClick).padding(horizontal = 6.dp, vertical = 3.dp)
    )
}

@Composable
private fun SealField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    secret: Boolean = false,
    onSubmit: () -> Unit = {},
    outer: Modifier = Modifier.fillMaxWidth(),
) {
    Column(outer) {
        Text(
            label,
            color = GoldTarnished,
            fontSize = 10.sp,
            fontFamily = CinzelFamily,
            fontWeight = FontWeight.Bold,
            letterSpacing = 2.sp,
            modifier = Modifier.padding(start = 2.dp, bottom = 5.dp)
        )
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = modifier.fillMaxWidth(),
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { onSubmit() }),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = CyanGlow.copy(0.7f),
                unfocusedBorderColor = GoldDark.copy(0.3f),
                focusedTextColor = TextParchment,
                unfocusedTextColor = TextParchment,
                cursorColor = CyanGlow,
                focusedContainerColor = SurfaceGem,
                unfocusedContainerColor = SurfaceStone
            )
        )
    }
}

@Composable
private fun GoldButton(text: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(50.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(
                if (enabled) Brush.linearGradient(listOf(GoldBright, GoldTarnished))
                else Brush.linearGradient(listOf(SurfaceGem, SurfaceStone))
            )
            .border(
                1.dp,
                if (enabled) GoldIce.copy(0.35f) else GoldDark.copy(0.2f),
                RoundedCornerShape(14.dp)
            ),
        contentAlignment = Alignment.Center
    ) {
        TextButton(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxSize()) {
            Text(
                text,
                color = if (enabled) BackgroundVoid else TextMuted,
                fontFamily = CinzelFamily,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 3.sp,
                fontSize = 14.sp
            )
        }
    }
}
