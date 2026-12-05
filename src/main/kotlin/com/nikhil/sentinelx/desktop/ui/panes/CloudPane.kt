package com.nikhil.sentinelx.desktop.ui.panes

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nikhil.sentinelx.desktop.core.cloud.CloudApi
import com.nikhil.sentinelx.desktop.ui.AppState
import com.nikhil.sentinelx.desktop.ui.CloudController
import com.nikhil.sentinelx.desktop.ui.components.*
import com.nikhil.sentinelx.desktop.ui.theme.*
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private const val MIN_PASSWORD = 10

/**
 * Sentinel Cloud's Account pane: the sync status, signing in again when the server ends
 * this computer's session, the password, removing this computer — and, for the admin,
 * join codes and the people on the server.
 */
@Composable
fun CloudPane(state: AppState) {
    val cloud = state.cloud
    val account = cloud.account
    Column(Modifier.fillMaxSize()) {
        PaneHeader("Account", "Sentinel Cloud · one vault on every computer")
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(start = 32.dp, end = 32.dp, bottom = 32.dp)
        ) {
            Column(Modifier.widthIn(max = 720.dp)) {
                if (account == null) {
                    GemCard(accent = CyanGlow) { Body("Connecting to your account…", TextSubtle) }
                } else {
                    StatusCard(cloud, account)
                    if (cloud.needsSignIn) {
                        Spacer(Modifier.height(16.dp))
                        ReauthCard(cloud)
                    }
                    Spacer(Modifier.height(16.dp))
                    PasswordCard(cloud)
                    if (account.isAdmin) {
                        Spacer(Modifier.height(16.dp))
                        JoinCodesCard(cloud)
                        Spacer(Modifier.height(16.dp))
                        MembersCard(cloud, account.username)
                    }
                    Spacer(Modifier.height(16.dp))
                    RemoveComputerCard(state)
                }
            }
        }
    }
}

// ── session ───────────────────────────────────────────────────────────────────

@Composable
private fun ReauthCard(cloud: CloudController) {
    var password by remember { mutableStateOf("") }
    var working by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    GemCard(accent = AmberWarn) {
        CardTitle("SIGN IN AGAIN")
        Body("The server ended this computer's session: the password was changed on another computer, or the admin paused the account. Your copy here is safe; enter the account's current password to carry on syncing.")
        Spacer(Modifier.height(12.dp))
        Field(password, { password = it }, "Current password", secret = true)
        problem?.let { Spacer(Modifier.height(8.dp)); Text(it, color = ExpenseRed, fontSize = 13.sp) }
        Spacer(Modifier.height(12.dp))
        CourtPrimaryButton(if (working) "WORKING…" else "SIGN IN", enabled = !working && password.isNotEmpty()) {
            working = true
            problem = null
            cloud.reauth(password.toCharArray()) { err ->
                working = false
                problem = err
                if (err == null) password = ""
            }
        }
    }
}

@Composable
private fun RemoveComputerCard(state: AppState) {
    var asking by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf(0) }
    GemCard(accent = ExpenseRed.copy(0.6f)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CardTitle("REMOVE THIS COMPUTER", Modifier.weight(1f))
            if (!asking) GhostButton("REMOVE…") { pending = state.cloud.pendingChanges(); asking = true }
        }
        Body("Signs this computer out and deletes its copy of the vault. Your account and everything in the cloud stay as they are; sign in again any time to download it.", TextMuted)
        if (asking) {
            Spacer(Modifier.height(12.dp))
            if (pending > 0) {
                Text(
                    "$pending ${if (pending == 1) "change hasn't" else "changes haven't"} reached the cloud yet and would be lost. Sync first if you can.",
                    color = AmberWarn, fontSize = 13.sp, lineHeight = 19.sp
                )
                Spacer(Modifier.height(10.dp))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                DangerButton("REMOVE FROM THIS COMPUTER") { asking = false; state.removeThisComputer() }
                GhostButton("CANCEL") { asking = false }
            }
        }
    }
}

// ── signed in ─────────────────────────────────────────────────────────────────

@Composable
private fun StatusCard(cloud: CloudController, account: CloudController.Account) {
    // Re-render the "x min ago" text every so often.
    var tick by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) { while (true) { kotlinx.coroutines.delay(20_000); tick++ } }
    val status = cloud.status
    val (line, color) = when {
        status is CloudController.Status.Working -> "Syncing…" to CyanGlow
        status is CloudController.Status.Failed -> "Not synced: ${status.message}" to ExpenseRed
        cloud.lastSynced != null -> "Synced ${ago(cloud.lastSynced!!, tick)}" to IncomeGreen
        else -> "Waiting for the first sync…" to TextSubtle
    }
    GemCard(accent = if (status is CloudController.Status.Failed) ExpenseRed else IncomeGreen) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                CardTitle("SIGNED IN")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(account.username, color = GoldIce, fontSize = 22.sp, fontFamily = CormorantFamily, fontWeight = FontWeight.Bold)
                    if (account.isAdmin) { Spacer(Modifier.width(10.dp)); Pill("ADMIN", GoldTarnished) }
                }
                Text(account.server.removePrefix("https://"), color = TextMuted, fontSize = 12.sp)
            }
            CourtPrimaryButton("SYNC NOW", enabled = status !is CloudController.Status.Working && !cloud.needsSignIn) { cloud.syncNow() }
        }
        Spacer(Modifier.height(12.dp))
        Text(line, color = color, fontSize = 14.sp)
        cloud.lastReport?.let {
            Spacer(Modifier.height(4.dp))
            Text("Last change: $it", color = TextSubtle, fontSize = 12.sp, lineHeight = 17.sp)
        }
        Spacer(Modifier.height(12.dp))
        Body("Changes sync a few seconds after you make them, and every minute. Bringing records over from SentinelX: export a Migration Seal there, then Import it here; it is added to the account, nothing is overwritten.", TextMuted)
    }
}

@Composable
private fun PasswordCard(cloud: CloudController) {
    var open by remember { mutableStateOf(false) }
    var current by remember { mutableStateOf("") }
    var next by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var working by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<Pair<String, Color>?>(null) }
    GemCard(accent = GoldDark) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CardTitle("CLOUD PASSWORD", Modifier.weight(1f))
            if (!open) GhostButton("CHANGE") { open = true; message = null }
        }
        if (open) {
            Body("Your other computers are signed out and need the new password. Your records are not re-encrypted, so this is quick.", TextSubtle)
            Spacer(Modifier.height(10.dp))
            Field(current, { current = it }, "Current password", secret = true)
            Spacer(Modifier.height(8.dp))
            Field(next, { next = it }, "New password", secret = true)
            Spacer(Modifier.height(8.dp))
            Field(confirm, { confirm = it }, "Confirm new password", secret = true)
            val hint = when {
                next.isNotEmpty() && next.length < MIN_PASSWORD -> "Use at least $MIN_PASSWORD characters."
                confirm.isNotEmpty() && confirm != next -> "The passwords don't match."
                else -> null
            }
            (hint?.let { it to AmberWarn } ?: message)?.let { (text, color) ->
                Spacer(Modifier.height(8.dp)); Text(text, color = color, fontSize = 13.sp)
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                CourtPrimaryButton(if (working) "WORKING…" else "CHANGE PASSWORD",
                    enabled = !working && current.isNotEmpty() && next.length >= MIN_PASSWORD && next == confirm) {
                    working = true
                    cloud.changePassword(current.toCharArray(), next.toCharArray()) { err ->
                        working = false
                        if (err == null) {
                            message = "Password changed." to IncomeGreen
                            current = ""; next = ""; confirm = ""; open = false
                        } else message = err to ExpenseRed
                    }
                }
                GhostButton("CANCEL") { open = false; current = ""; next = ""; confirm = "" }
            }
        } else {
            message?.let { (text, color) -> Text(text, color = color, fontSize = 13.sp) }
        }
    }
}

// ── admin ─────────────────────────────────────────────────────────────────────

@Composable
private fun JoinCodesCard(cloud: CloudController) {
    var invites by remember { mutableStateOf<List<CloudApi.Invite>?>(null) }
    var note by remember { mutableStateOf("") }
    var fresh by remember { mutableStateOf<String?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    var working by remember { mutableStateOf(false) }
    fun reload() = cloud.admin({ it.invites() }) { r -> r.onSuccess { invites = it }.onFailure { problem = it.message } }
    LaunchedEffect(Unit) { reload() }

    GemCard(accent = CyanGlow) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CardTitle("JOIN CODES", Modifier.weight(1f))
            GhostButton("REFRESH") { reload() }
        }
        Body("Someone needs a join code to create an account. Each code works once and expires after 7 days. Send it to them yourself.", TextSubtle)
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { Field(note, { note = it.take(60) }, "Who is it for? (optional)") }
            Spacer(Modifier.width(12.dp))
            CourtPrimaryButton(if (working) "…" else "NEW JOIN CODE", enabled = !working) {
                working = true
                cloud.admin({ it.createInvite(7, note.trim()) }) { r ->
                    working = false
                    r.onSuccess { fresh = it.code; note = ""; reload() }.onFailure { problem = it.message }
                }
            }
        }
        fresh?.let { code ->
            Spacer(Modifier.height(14.dp))
            Row(
                Modifier.clip(RoundedCornerShape(12.dp)).background(GoldDim.copy(0.35f))
                    .border(1.dp, MoltenGold.copy(0.4f), RoundedCornerShape(12.dp)).padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(code, color = GoldIce, fontSize = 24.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                Spacer(Modifier.width(14.dp))
                CopyButton(code, "join code")
            }
        }
        problem?.let { Spacer(Modifier.height(8.dp)); Text(it, color = ExpenseRed, fontSize = 13.sp) }
        val list = invites
        if (!list.isNullOrEmpty()) {
            Spacer(Modifier.height(14.dp))
            list.take(20).forEach { inv ->
                Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(inv.code, color = if (inv.usedBy == null && !inv.expired) GoldIce else TextMuted,
                        fontSize = 14.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.width(170.dp))
                    Text(inv.note.ifBlank { "—" }, color = TextSubtle, fontSize = 13.sp, modifier = Modifier.weight(1f))
                    val (label, color) = when {
                        inv.usedBy != null -> "USED BY ${inv.usedBy.uppercase()}" to IncomeGreen
                        inv.expired -> "EXPIRED" to TextMuted
                        else -> "WAITING · ${daysLeft(inv.expiresAt)}" to AmberWarn
                    }
                    Pill(label, color)
                    if (inv.usedBy == null && !inv.expired) {
                        Spacer(Modifier.width(8.dp))
                        Text("revoke", color = ExpenseRed, fontSize = 12.sp, modifier = Modifier.clickable {
                            cloud.admin({ it.revokeInvite(inv.code) }) { reload() }
                        })
                    }
                }
            }
        }
    }
}

@Composable
private fun MembersCard(cloud: CloudController, me: String) {
    var members by remember { mutableStateOf<List<CloudApi.Member>?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    fun reload() = cloud.admin({ it.members() }) { r -> r.onSuccess { members = it }.onFailure { problem = it.message } }
    LaunchedEffect(Unit) { reload() }

    GemCard(accent = PurpleMystic) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CardTitle("ACCOUNTS", Modifier.weight(1f))
            GhostButton("REFRESH") { reload() }
        }
        Body("You can see sizes and when each account last synced. Nobody's records are readable here — not even yours.", TextSubtle)
        problem?.let { Spacer(Modifier.height(8.dp)); Text(it, color = ExpenseRed, fontSize = 13.sp) }
        Spacer(Modifier.height(10.dp))
        members?.forEach { m ->
            Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(m.username, color = if (m.disabled) TextMuted else GoldIce, fontSize = 16.sp, fontFamily = CormorantFamily, fontWeight = FontWeight.Bold)
                        if (m.isAdmin) { Spacer(Modifier.width(8.dp)); Pill("ADMIN", GoldTarnished) }
                        if (m.disabled) { Spacer(Modifier.width(8.dp)); Pill("DISABLED", ExpenseRed) }
                    }
                    Text(
                        "${m.items} records · ${m.images} picture${if (m.images == 1) "" else "s"} · ${size(m.bytes)} · last seen ${m.lastSeen?.let { ago(it, 0) } ?: "never"}",
                        color = TextMuted, fontSize = 12.sp
                    )
                }
                if (m.username != me) {
                    GhostButton(if (m.disabled) "ENABLE" else "DISABLE") {
                        cloud.admin({ it.setDisabled(m.username, !m.disabled) }) { reload() }
                    }
                }
            }
        }
    }
}

// ── bits ──────────────────────────────────────────────────────────────────────

@Composable
private fun CardTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, color = GoldTarnished, fontSize = 11.sp, fontFamily = CinzelFamily, fontWeight = FontWeight.Bold,
        letterSpacing = 2.sp, modifier = modifier.padding(bottom = 8.dp))
}

@Composable
private fun Body(text: String, color: Color = TextParchment) {
    Text(text, color = color, fontSize = 13.sp, lineHeight = 19.sp)
}

@Composable
private fun Field(value: String, onChange: (String) -> Unit, label: String, secret: Boolean = false, mono: Boolean = false, enabled: Boolean = true) {
    OutlinedTextField(
        value = value, onValueChange = onChange, singleLine = true, enabled = enabled,
        label = { Text(label, fontSize = 13.sp) },
        visualTransformation = if (secret) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        textStyle = if (mono) CourtFieldText.copy(fontFamily = FontFamily.Monospace, letterSpacing = 2.sp) else CourtFieldText,
        colors = courtFieldColors(),
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
private fun DangerButton(label: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Text(
        label,
        color = TextParchment, fontSize = 11.sp, fontFamily = CinzelFamily, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.5.sp,
        modifier = Modifier.clip(shape).background(ExpenseRed.copy(0.55f))
            .border(1.dp, ExpenseRed, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp)
    )
}

@Composable
private fun GhostButton(label: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Text(
        label,
        color = GoldBright, fontSize = 11.sp, fontFamily = CinzelFamily, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp,
        modifier = Modifier.clip(shape).background(GoldDim.copy(0.25f))
            .border(1.dp, GoldTarnished.copy(0.35f), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp)
    )
}

@Suppress("UNUSED_PARAMETER")
private fun ago(time: Long, tick: Int): String {
    val s = (System.currentTimeMillis() - time) / 1000
    return when {
        s < 45 -> "just now"
        s < 3600 -> "${(s + 30) / 60} min ago"
        s < 86_400 -> "${s / 3600} h ago"
        else -> DateTimeFormatter.ofPattern("d MMM yyyy").format(Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()))
    }
}

private fun daysLeft(expiresAt: Long): String {
    val h = (expiresAt - System.currentTimeMillis()) / 3_600_000
    return if (h >= 24) "${h / 24} DAYS LEFT" else "${maxOf(h, 0)} H LEFT"
}

private fun size(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "${bytes / 1024} KB"
    else -> "%.1f MB".format(bytes / 1048576.0)
}
