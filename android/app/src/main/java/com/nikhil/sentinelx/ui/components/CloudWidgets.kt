package com.nikhil.sentinelx.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nikhil.sentinelx.cloud.PhoneCloud
import com.nikhil.sentinelx.ui.theme.*

/** Sentinel Cloud's text field: the house field, plus masking for passwords. */
@Composable
fun CloudField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    placeholder: String = "",
    password: Boolean = false,
    capitalize: Boolean = false,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
) {
    var shown by remember { mutableStateOf(false) }
    Column(modifier.fillMaxWidth()) {
        Text(label, color = GoldTarnished, fontSize = 10.sp, letterSpacing = 1.8.sp, fontFamily = CinzelFamily,
            fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 2.dp, bottom = 5.dp))
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxWidth(),
            enabled = enabled,
            placeholder = { Text(placeholder, color = TextMuted, fontSize = 16.sp) },
            textStyle = TextStyle(fontFamily = CormorantFamily, fontWeight = FontWeight.SemiBold, fontSize = 17.sp),
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            visualTransformation = if (password && !shown) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = KeyboardOptions(
                keyboardType = if (password) KeyboardType.Password else KeyboardType.Text,
                capitalization = if (capitalize) KeyboardCapitalization.Characters else KeyboardCapitalization.None,
                autoCorrectEnabled = false,
                imeAction = ImeAction.Next,
            ),
            trailingIcon = if (password) {
                {
                    IconButton(onClick = { shown = !shown }) {
                        Icon(if (shown) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                            if (shown) "Hide" else "Show", tint = GoldDark)
                    }
                }
            } else null,
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = GoldTarnished.copy(0.75f),
                unfocusedBorderColor = GoldDark.copy(0.3f),
                disabledBorderColor = GoldDark.copy(0.15f),
                focusedTextColor = TextParchment,
                unfocusedTextColor = TextParchment,
                disabledTextColor = TextParchment.copy(0.6f),
                cursorColor = MoltenGold,
                focusedContainerColor = ObsidianGlassTop,
                unfocusedContainerColor = ObsidianGlassBottom,
                disabledContainerColor = ObsidianGlassBottom.copy(0.6f),
            ),
        )
    }
}

/** The gold commit button, with a working state for calls that take a moment (Argon2 + network). */
@Composable
fun CloudButton(text: String, busy: Boolean = false, enabled: Boolean = true, danger: Boolean = false, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val live = enabled && !busy
    val bg = when {
        danger -> Brush.linearGradient(listOf(ExpenseRed, ExpenseRed.copy(0.7f)))
        else -> Brush.linearGradient(listOf(GoldBright, GoldTarnished))
    }
    Box(
        modifier.fillMaxWidth().height(52.dp)
            .pressable(enabled = live, onClick = onClick)
            .clip(RoundedCornerShape(14.dp))
            .background(if (live || busy) bg else Brush.linearGradient(listOf(GoldDark.copy(0.35f), GoldDark.copy(0.25f)))),
        Alignment.Center
    ) {
        if (busy) CircularProgressIndicator(Modifier.size(22.dp), color = Color.Black, strokeWidth = 2.5.dp)
        else Text(text, color = if (live) Color.Black else TextMuted, fontFamily = CinzelFamily, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp, fontSize = 14.sp)
    }
}

/** A quiet outlined button for secondary actions. */
@Composable
fun CloudGhostButton(text: String, enabled: Boolean = true, color: Color = GoldTarnished, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier.height(44.dp)
            .pressable(enabled = enabled, onClick = onClick)
            .clip(RoundedCornerShape(12.dp))
            .border(1.dp, color.copy(if (enabled) 0.45f else 0.15f), RoundedCornerShape(12.dp))
            .padding(horizontal = 16.dp),
        Alignment.Center
    ) {
        Text(text, color = if (enabled) color else TextMuted, fontFamily = CinzelFamily, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp, fontSize = 12.sp)
    }
}

/**
 * The fingerprints on this phone changed since the account password was last entered:
 * ask for it before the vault opens. Proven password = unsealed (no second prompt).
 */
@Composable
fun CloudPasswordSheet(cloud: PhoneCloud, onUnsealed: () -> Unit, onDismiss: () -> Unit) {
    var password by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        containerColor = ObsidianGlassBottom,
        modifier = Modifier.border(1.dp, GoldTarnished.copy(0.3f), RoundedCornerShape(26.dp)).popIn(),
        shape = RoundedCornerShape(26.dp),
        title = {
            Text("ACCOUNT PASSWORD", color = GoldTarnished, fontSize = 15.sp, fontFamily = CinzelFamily,
                fontWeight = FontWeight.ExtraBold, letterSpacing = 1.2.sp)
        },
        text = {
            Column {
                Text(
                    "The fingerprints on this phone have changed since you last signed in. " +
                        "Enter your Sentinel Cloud password to open the vault.",
                    color = TextSubtle, fontSize = 13.sp, lineHeight = 19.sp
                )
                Spacer(Modifier.height(16.dp))
                CloudField(password, { password = it; error = null }, "PASSWORD", password = true, enabled = !busy)
                error?.let {
                    Spacer(Modifier.height(10.dp))
                    Text(it, color = ExpenseRed, fontSize = 12.sp, lineHeight = 17.sp)
                }
            }
        },
        confirmButton = {
            CloudButton("UNSEAL", busy = busy, enabled = password.isNotEmpty(), modifier = Modifier.width(140.dp)) {
                busy = true
                cloud.verifyPassword(password.toCharArray()) { e ->
                    busy = false
                    if (e == null) { password = ""; onUnsealed() } else error = e
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !busy) { Text("CANCEL", color = TextMuted) }
        }
    )
}

/** "3 min ago" for the sync status. */
fun cloudAgo(at: Long?, now: Long = System.currentTimeMillis()): String {
    if (at == null) return "not yet"
    val s = (now - at) / 1000
    return when {
        s < 10 -> "just now"
        s < 60 -> "${s}s ago"
        s < 3600 -> "${s / 60} min ago"
        s < 86_400 -> "${s / 3600} h ago"
        else -> "${s / 86_400} d ago"
    }
}

@Composable
fun CloudCenteredNote(text: String, color: Color = TextMuted) {
    Text(text, color = color, fontSize = 12.sp, lineHeight = 17.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
}
