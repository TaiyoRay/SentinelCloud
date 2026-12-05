package com.nikhil.sentinelx.ui.screens

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nikhil.sentinelx.cloud.CloudApi
import com.nikhil.sentinelx.cloud.PhoneCloud
import com.nikhil.sentinelx.ui.components.*
import com.nikhil.sentinelx.ui.theme.*
import com.nikhil.sentinelx.util.SecureClipboard
import kotlinx.coroutines.delay
import java.text.DateFormat
import java.util.Date

/**
 * The Sentinel Cloud account on this phone: sync status, the account password, and —
 * for the admin — join codes and members. Ends with removing this phone, which deletes
 * its copy (never the account).
 */
@Composable
fun CloudAccountScreen(cloud: PhoneCloud, onBack: () -> Unit, onRemoved: () -> Unit) {
    val account = cloud.account ?: return
    // Re-render the "x min ago" text.
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(15_000); now = System.currentTimeMillis() } }

    SentinelBackground {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().padding(horizontal = 22.dp)
        ) {
            Spacer(Modifier.height(50.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, "Back", tint = GoldTarnished) }
                Spacer(Modifier.weight(1f))
                Text("ᛉ", color = GoldTarnished.copy(alpha = 0.09f), fontSize = 40.sp, fontFamily = CinzelFamily)
            }
            Column(Modifier.staggeredEntrance(0)) {
                Text("SENTINEL CLOUD", style = TextStyle(brush = GoldInscription), fontSize = 26.sp,
                    fontWeight = FontWeight.ExtraBold, fontFamily = CinzelFamily, letterSpacing = 1.5.sp)
                Spacer(Modifier.height(4.dp))
                Text(account.username.uppercase() + if (account.isAdmin) " · ADMIN" else "", color = TextSubtle, fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold, fontFamily = CinzelFamily, letterSpacing = 3.sp)
            }
            Spacer(Modifier.height(22.dp))

            StatusCard(cloud, account, now, Modifier.staggeredEntrance(1))
            if (cloud.needsSignIn) {
                Spacer(Modifier.height(14.dp))
                ReauthCard(cloud)
            }
            Spacer(Modifier.height(14.dp))
            PasswordCard(cloud, Modifier.staggeredEntrance(2))
            if (account.isAdmin) {
                Spacer(Modifier.height(14.dp))
                JoinCodesCard(cloud, Modifier.staggeredEntrance(3))
                Spacer(Modifier.height(14.dp))
                MembersCard(cloud, account.username, Modifier.staggeredEntrance(4))
            }
            Spacer(Modifier.height(14.dp))
            RemovePhoneCard(cloud, onRemoved, Modifier.staggeredEntrance(5))
            Spacer(Modifier.height(40.dp))
        }
    }
}

@Composable
private fun Card(title: String, modifier: Modifier = Modifier, edge: Float = 0f, accent: Color = GoldIce, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Column(
        modifier.fillMaxWidth().clip(shape)
            .background(Brush.linearGradient(listOf(ObsidianGlassTop, ObsidianGlassBottom)))
            .moltenEdge(18.dp, offset = edge, rest = accent.copy(alpha = 0.16f))
            .padding(18.dp)
    ) {
        Text(title, color = accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, fontFamily = CinzelFamily, letterSpacing = 2.5.sp)
        Spacer(Modifier.height(12.dp))
        content()
    }
}

@Composable
private fun StatusCard(cloud: PhoneCloud, account: PhoneCloud.Account, now: Long, modifier: Modifier) {
    val status = cloud.status
    val (dot, line) = when (status) {
        PhoneCloud.Status.Working -> CyanGlow to "Syncing…"
        is PhoneCloud.Status.Failed -> ExpenseRed to status.message
        PhoneCloud.Status.Idle -> IncomeGreen to "Synced ${cloudAgo(cloud.lastSynced, now)}"
    }
    Card("SYNC", modifier, 0f) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(9.dp).clip(CircleShape).background(dot))
            Spacer(Modifier.width(10.dp))
            Text(line, color = TextParchment, fontSize = 15.sp, lineHeight = 20.sp, modifier = Modifier.weight(1f))
        }
        cloud.lastReport?.let {
            Spacer(Modifier.height(6.dp))
            Text(it, color = TextSubtle, fontSize = 13.sp, lineHeight = 18.sp)
        }
        Spacer(Modifier.height(6.dp))
        Text(account.server.removePrefix("https://"), color = TextMuted, fontSize = 12.sp)
        Spacer(Modifier.height(14.dp))
        CloudButton("SYNC NOW", busy = status == PhoneCloud.Status.Working, enabled = !cloud.needsSignIn) { cloud.syncNow() }
        Spacer(Modifier.height(10.dp))
        Text("Syncs while the app is open: when you unseal it, a few seconds after each change, and every minute.",
            color = TextMuted, fontSize = 12.sp, lineHeight = 17.sp)
    }
}

@Composable
private fun ReauthCard(cloud: PhoneCloud) {
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    Card("SIGN IN AGAIN", edge = 0.15f, accent = AmberWarn) {
        Text("The server ended this phone's session — usually because the password was changed on another device. " +
            "Enter the account's current password.", color = TextSubtle, fontSize = 13.sp, lineHeight = 18.sp)
        Spacer(Modifier.height(12.dp))
        CloudField(password, { password = it; error = null }, "PASSWORD", password = true, enabled = !busy)
        error?.let { Spacer(Modifier.height(8.dp)); Text(it, color = ExpenseRed, fontSize = 12.sp) }
        Spacer(Modifier.height(12.dp))
        CloudButton("SIGN IN", busy = busy, enabled = password.isNotEmpty()) {
            busy = true
            cloud.reauth(password.toCharArray()) { e -> busy = false; if (e == null) password = "" else error = e }
        }
    }
}

@Composable
private fun PasswordCard(cloud: PhoneCloud, modifier: Modifier) {
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }
    var current by remember { mutableStateOf("") }
    var next by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    Card("ACCOUNT PASSWORD", modifier, 0.3f) {
        Text("Changing it signs your other devices out; they sign in again with the new one. There is no recovery — keep it safe.",
            color = TextSubtle, fontSize = 13.sp, lineHeight = 18.sp)
        Spacer(Modifier.height(12.dp))
        if (!open) {
            CloudGhostButton("CHANGE PASSWORD") { open = true }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                CloudField(current, { current = it; error = null }, "CURRENT PASSWORD", password = true, enabled = !busy)
                CloudField(next, { next = it; error = null }, "NEW PASSWORD", "At least 10 characters", password = true, enabled = !busy)
                CloudField(confirm, { confirm = it; error = null }, "CONFIRM NEW PASSWORD", password = true, enabled = !busy)
                error?.let { Text(it, color = ExpenseRed, fontSize = 12.sp) }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    CloudGhostButton("CANCEL", enabled = !busy) { open = false; current = ""; next = ""; confirm = ""; error = null }
                    CloudButton("CHANGE", busy = busy, modifier = Modifier.weight(1f)) {
                        error = when {
                            current.isEmpty() -> "Enter the current password."
                            next.length < 10 -> "The new password needs at least 10 characters."
                            next != confirm -> "The new passwords don't match."
                            else -> null
                        }
                        if (error == null) {
                            busy = true
                            cloud.changePassword(current.toCharArray(), next.toCharArray()) { e ->
                                busy = false
                                if (e == null) {
                                    open = false; current = ""; next = ""; confirm = ""
                                    Toast.makeText(context, "Password changed", Toast.LENGTH_SHORT).show()
                                } else error = e
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun JoinCodesCard(cloud: PhoneCloud, modifier: Modifier) {
    val context = LocalContext.current
    var invites by remember { mutableStateOf<List<CloudApi.Invite>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var note by remember { mutableStateOf("") }
    var days by remember { mutableIntStateOf(7) }
    var busy by remember { mutableStateOf(false) }
    fun reload() = cloud.admin({ it.invites() }) { r -> r.onSuccess { invites = it; error = null }.onFailure { error = it.message } }
    LaunchedEffect(Unit) { reload() }

    Card("JOIN CODES", modifier, 0.45f, CyanGlow) {
        Text("Each code lets one person create an account on this server. Single use.",
            color = TextSubtle, fontSize = 13.sp, lineHeight = 18.sp)
        Spacer(Modifier.height(12.dp))
        CloudField(note, { note = it }, "WHO IS IT FOR? (OPTIONAL)", "e.g. Ravi's laptop", enabled = !busy)
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("VALID FOR", color = TextMuted, fontSize = 10.sp, fontFamily = CinzelFamily, letterSpacing = 1.5.sp)
            listOf(1, 7, 30).forEach { d ->
                val sel = d == days
                Box(
                    Modifier.clip(RoundedCornerShape(10.dp))
                        .background(if (sel) CyanGlow.copy(0.16f) else Color.Transparent)
                        .border(1.dp, CyanGlow.copy(if (sel) 0.5f else 0.18f), RoundedCornerShape(10.dp))
                        .pressable { days = d }
                        .padding(horizontal = 12.dp, vertical = 7.dp)
                ) { Text(if (d == 1) "1 DAY" else "$d DAYS", color = if (sel) CyanGlow else TextMuted, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
            }
        }
        Spacer(Modifier.height(12.dp))
        CloudButton("CREATE A CODE", busy = busy) {
            busy = true
            cloud.admin({ it.createInvite(days, note.trim()) }) { r ->
                busy = false
                r.onSuccess { inv ->
                    note = ""
                    SecureClipboard.copySensitive(context, "Join code", inv.code)
                    Toast.makeText(context, "Code created and copied", Toast.LENGTH_SHORT).show()
                    reload()
                }.onFailure { error = it.message }
            }
        }
        error?.let { Spacer(Modifier.height(8.dp)); Text(it, color = ExpenseRed, fontSize = 12.sp) }
        val open = invites.orEmpty().filter { it.usedBy == null && !it.expired }
        val used = invites.orEmpty().filter { it.usedBy != null }
        if (open.isNotEmpty() || used.isNotEmpty()) Spacer(Modifier.height(14.dp))
        open.forEach { inv ->
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(inv.code, color = TextParchment, fontSize = 15.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold)
                    Text(listOfNotNull(inv.note.takeIf { it.isNotBlank() }, "until " + DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(inv.expiresAt)))
                        .joinToString(" · "), color = TextMuted, fontSize = 12.sp)
                }
                IconButton(onClick = {
                    SecureClipboard.copySensitive(context, "Join code", inv.code)
                    Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
                }) { Icon(Icons.Default.ContentCopy, "Copy", tint = CyanGlow, modifier = Modifier.size(18.dp)) }
                Text("REVOKE", color = ExpenseRed.copy(0.85f), fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp,
                    modifier = Modifier.pressable { cloud.admin({ it.revokeInvite(inv.code) }) { r -> r.onSuccess { reload() }.onFailure { error = it.message } } }
                        .padding(8.dp))
            }
        }
        used.take(5).forEach { inv ->
            Text("${inv.code} — used by ${inv.usedBy}", color = TextMuted, fontSize = 12.sp, modifier = Modifier.padding(vertical = 3.dp))
        }
    }
}

@Composable
private fun MembersCard(cloud: PhoneCloud, me: String, modifier: Modifier) {
    var members by remember { mutableStateOf<List<CloudApi.Member>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    fun reload() = cloud.admin({ it.members() }) { r -> r.onSuccess { members = it; error = null }.onFailure { error = it.message } }
    LaunchedEffect(Unit) { reload() }

    Card("MEMBERS", modifier, 0.6f) {
        if (members == null && error == null) Text("Loading…", color = TextMuted, fontSize = 13.sp)
        error?.let { Text(it, color = ExpenseRed, fontSize = 12.sp) }
        members.orEmpty().forEach { m ->
            Row(Modifier.fillMaxWidth().padding(vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(m.username + (if (m.isAdmin) " · admin" else "") + (if (m.disabled) " · disabled" else ""),
                        color = if (m.disabled) TextMuted else TextParchment, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Text("${m.items} records · ${m.images} pictures · last seen ${cloudAgo(m.lastSeen)}", color = TextMuted, fontSize = 12.sp)
                }
                if (m.username != me) {
                    Text(if (m.disabled) "ENABLE" else "DISABLE", color = if (m.disabled) IncomeGreen else AmberWarn,
                        fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp,
                        modifier = Modifier.pressable {
                            cloud.admin({ it.setDisabled(m.username, !m.disabled) }) { r -> r.onSuccess { reload() }.onFailure { error = it.message } }
                        }.padding(8.dp))
                }
            }
        }
    }
}

@Composable
private fun RemovePhoneCard(cloud: PhoneCloud, onRemoved: () -> Unit, modifier: Modifier) {
    var pending by remember { mutableStateOf<Int?>(null) }
    var confirming by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    Card("REMOVE THIS PHONE", modifier, 0.8f, ExpenseRed) {
        Text("Signs this phone out and deletes its copy of the vault. The account, and everything already synced, stay in the cloud and on your other devices.",
            color = TextSubtle, fontSize = 13.sp, lineHeight = 18.sp)
        Spacer(Modifier.height(12.dp))
        CloudGhostButton("REMOVE THIS PHONE", color = ExpenseRed) {
            cloud.pendingChanges { pending = it; confirming = true }
        }
    }
    if (confirming) {
        AlertDialog(
            onDismissRequest = { if (!busy) confirming = false },
            containerColor = ObsidianGlassBottom,
            modifier = Modifier.border(1.dp, ExpenseRed.copy(0.35f), RoundedCornerShape(26.dp)),
            shape = RoundedCornerShape(26.dp),
            title = { Text("REMOVE THIS PHONE?", color = ExpenseRed, fontSize = 15.sp, fontFamily = CinzelFamily, fontWeight = FontWeight.ExtraBold) },
            text = {
                val n = pending ?: 0
                Text(
                    if (n > 0) "$n change${if (n == 1) " hasn't" else "s haven't"} reached the cloud yet and will be lost. " +
                        "Sync first if you can.\n\nEverything else stays in your account."
                    else "Everything on this phone is already in the cloud. Its copy — records and pictures — is deleted from this phone.",
                    color = TextSubtle, fontSize = 14.sp, lineHeight = 20.sp
                )
            },
            confirmButton = {
                CloudButton("REMOVE", busy = busy, danger = true, modifier = Modifier.width(140.dp)) {
                    busy = true
                    cloud.removeThisPhone { busy = false; confirming = false; onRemoved() }
                }
            },
            dismissButton = { TextButton(onClick = { confirming = false }, enabled = !busy) { Text("CANCEL", color = TextMuted) } }
        )
    }
}
