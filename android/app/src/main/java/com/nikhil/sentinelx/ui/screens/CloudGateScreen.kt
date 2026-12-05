package com.nikhil.sentinelx.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nikhil.sentinelx.R
import com.nikhil.sentinelx.cloud.DEFAULT_CLOUD_SERVER
import com.nikhil.sentinelx.cloud.PhoneCloud
import com.nikhil.sentinelx.ui.components.*
import com.nikhil.sentinelx.ui.theme.*
import com.nikhil.sentinelx.util.SentinelHaptics

private const val MIN_PASSWORD = 10

/**
 * First run: sign in to a Sentinel Cloud account, or create one with a join code from
 * the account's admin. There is nothing on this phone before an account; the first
 * sync after this screen brings the whole vault down.
 *
 * Zero-knowledge, so creating an account says plainly that a forgotten password is a
 * lost vault.
 */
@Composable
fun CloudGateScreen(cloud: PhoneCloud, onSignedIn: () -> Unit) {
    val view = LocalView.current
    var creating by remember { mutableStateOf(false) }
    var server by remember { mutableStateOf(DEFAULT_CLOUD_SERVER) }
    var editingServer by remember { mutableStateOf(false) }
    var code by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    val problem = when {
        creating && code.isBlank() -> "Enter the join code from your admin."
        username.isBlank() -> "Enter your username."
        password.isEmpty() -> "Enter your password."
        creating && password.length < MIN_PASSWORD -> "The password needs at least $MIN_PASSWORD characters."
        creating && password != confirm -> "The passwords don't match."
        server.isBlank() -> "Enter the server address."
        else -> null
    }

    fun submit() {
        if (problem != null) { error = problem; SentinelHaptics.reject(view); return }
        busy = true; error = null
        cloud.signIn(server, username, password.toCharArray(), if (creating) code else null) { e ->
            busy = false
            if (e == null) {
                password = ""; confirm = ""
                SentinelHaptics.confirm(view)
                onSignedIn()
            } else {
                error = e
                SentinelHaptics.reject(view)
            }
        }
    }

    Box(Modifier.fillMaxSize().background(ObsidianVoid)) {
        SentinelBackground {}
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding()
                .padding(horizontal = 26.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(64.dp))
            Box(
                Modifier.size(104.dp).clip(CircleShape)
                    .background(Brush.radialGradient(listOf(GoldTarnished.copy(0.22f), Color.Transparent)))
                    .staggeredEntrance(0),
                Alignment.Center
            ) {
                Image(painterResource(R.drawable.sentinel_logo), null, Modifier.size(84.dp))
            }
            Spacer(Modifier.height(18.dp))
            Text("SENTINEL CLOUD", style = TextStyle(brush = GoldInscription), fontSize = 22.sp,
                fontWeight = FontWeight.ExtraBold, fontFamily = CinzelFamily, letterSpacing = 5.sp, maxLines = 1,
                modifier = Modifier.staggeredEntrance(1))
            Spacer(Modifier.height(6.dp))
            Text(if (creating) "Create your account" else "Your vault, on every device",
                color = TextSubtle, fontSize = 15.sp, fontFamily = CormorantFamily, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.staggeredEntrance(2))

            Spacer(Modifier.height(26.dp))
            ModeSwitch(creating, enabled = !busy) { creating = it; error = null }
            Spacer(Modifier.height(20.dp))

            Column(Modifier.staggeredEntrance(3), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                AnimatedVisibility(creating, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                    CloudField(code, { code = it.uppercase(); error = null }, "JOIN CODE", "From your admin", capitalize = true, enabled = !busy)
                }
                CloudField(username, { username = it.trim().lowercase(); error = null }, "USERNAME", "e.g. ravi", enabled = !busy)
                CloudField(password, { password = it; error = null }, "PASSWORD", if (creating) "At least $MIN_PASSWORD characters" else "",
                    password = true, enabled = !busy)
                AnimatedVisibility(creating, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                    CloudField(confirm, { confirm = it; error = null }, "CONFIRM PASSWORD", password = true, enabled = !busy)
                }
            }

            AnimatedVisibility(error != null) {
                Text(error.orEmpty(), color = ExpenseRed, fontSize = 13.sp, lineHeight = 18.sp, textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(top = 14.dp))
            }

            Spacer(Modifier.height(22.dp))
            CloudButton(if (creating) "CREATE ACCOUNT" else "SIGN IN", busy = busy, modifier = Modifier.staggeredEntrance(4)) { submit() }

            if (busy) {
                Spacer(Modifier.height(10.dp))
                CloudCenteredNote("Securing your password… this takes a few seconds.")
            }
            if (creating) {
                Spacer(Modifier.height(16.dp))
                CloudCenteredNote(
                    "There is no password recovery. Sentinel Cloud never sees your password — " +
                        "forget it and the vault cannot be opened.",
                    AmberWarn.copy(0.85f)
                )
            }

            Spacer(Modifier.height(28.dp))
            if (editingServer) {
                CloudField(server, { server = it.trim(); error = null }, "SERVER", DEFAULT_CLOUD_SERVER, enabled = !busy)
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(server.removePrefix("https://").removePrefix("http://"), color = TextMuted, fontSize = 12.sp)
                    Spacer(Modifier.width(8.dp))
                    Text("CHANGE", color = GoldDark, fontSize = 11.sp, fontFamily = CinzelFamily, fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp, modifier = Modifier.pressable(enabled = !busy) { editingServer = true }.padding(6.dp))
                }
            }
            Spacer(Modifier.height(40.dp))
        }
    }
}

/** SIGN IN | JOIN WITH A CODE, as one segmented control. */
@Composable
private fun ModeSwitch(creating: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(ObsidianGlassBottom).border(1.dp, GoldDark.copy(0.3f), shape).padding(4.dp)
    ) {
        listOf(false to "SIGN IN", true to "JOIN WITH A CODE").forEach { (mode, label) ->
            val selected = creating == mode
            val bg by animateColorAsState(if (selected) GoldTarnished.copy(0.18f) else Color.Transparent, SentinelMotion.default(), label = "seg")
            Box(
                Modifier.weight(1f).height(40.dp).clip(RoundedCornerShape(10.dp)).background(bg)
                    .pressable(enabled = enabled && !selected) { onChange(mode) },
                Alignment.Center
            ) {
                Text(label, color = if (selected) GoldBright else TextMuted, fontSize = 11.sp, fontFamily = CinzelFamily,
                    fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
            }
        }
    }
}
