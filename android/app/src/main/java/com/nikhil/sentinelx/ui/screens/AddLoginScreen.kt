package com.nikhil.sentinelx.ui.screens

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.nikhil.sentinelx.data.LoginEntity
import com.nikhil.sentinelx.ui.components.*
import com.nikhil.sentinelx.ui.theme.*
import com.nikhil.sentinelx.util.SentinelHaptics
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun AddLoginScreen(
    existingLogin: LoginEntity? = null,
    existingSites: List<String> = emptyList(),
    prefillName: String? = null,
    onSaveClick: (String, String, String, Boolean) -> Unit
) {
    val scope       = rememberCoroutineScope()
    val view        = LocalView.current
    val isEdit      = existingLogin != null

    var siteName    by remember { mutableStateOf(existingLogin?.siteName ?: prefillName ?: "") }
    var username    by remember { mutableStateOf(existingLogin?.username ?: "") }
    var password    by remember { mutableStateOf(existingLogin?.password ?: "") }
    var otpOnly     by remember { mutableStateOf(existingLogin?.isOtpOnly ?: false) }
    var showPass    by remember { mutableStateOf(false) }
    var isCommitting by remember { mutableStateOf(false) }

    val suggestions = remember(siteName, existingSites) {
        if (siteName.length >= 1) existingSites.filter { it.startsWith(siteName, true) && it != siteName }.take(4)
        else emptyList()
    }

    // While the seal button plays its choreography the form recedes behind it —
    // far enough to read as "leaving", not so far the SEALED ✓ becomes unreadable.
    val screenScale by animateFloatAsState(
        if (isCommitting) 0.95f else 1f, SentinelMotion.gentle(), label = "scale"
    )
    val screenAlpha by animateFloatAsState(
        if (isCommitting) 0.45f else 1f, SentinelMotion.gentle(), label = "alpha"
    )

    // Password strength
    val strength = remember(password) {
        when {
            password.isEmpty()           -> 0
            password.length < 8          -> 1
            password.length < 12         -> 2
            password.any { it.isDigit() } && password.any { it.isUpperCase() } && password.length >= 14 -> 4
            else                         -> 3
        }
    }
    // Obsidian Court ramp: refusal red → warning amber → aged gold → molten gold.
    val strengthColor = listOf(Color.Transparent, ExpenseRed, AmberWarn, GoldTarnished, MoltenGold)[strength]
    val strengthLabel = listOf("", "WEAK", "FAIR", "STRONG", "FORTRESS")[strength]

    SentinelBackground {
        Column(
            Modifier
                .fillMaxSize()
                .graphicsLayer { scaleX = screenScale; scaleY = screenScale; alpha = screenAlpha }
                .padding(horizontal = 24.dp)
        ) {
            Spacer(Modifier.height(60.dp))

            // Header
            Row(
                Modifier.fillMaxWidth().staggeredEntrance(0),
                Arrangement.SpaceBetween, Alignment.Bottom
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        if (isEdit) "ALTER RECORD" else "NEW RECORD",
                        style = TextStyle(brush = GoldInscription),
                        fontSize = 32.sp,
                        fontWeight = FontWeight.ExtraBold,
                        fontFamily = CinzelFamily,
                        letterSpacing = 2.sp
                    )
                    Text(
                        if (isEdit) "Modify vault entry" else "Seal a new access rune",
                        color = TextSubtle,
                        fontSize = 16.sp,
                        fontStyle = FontStyle.Italic
                    )
                }
                Text("ᚠ", color = GoldTarnished.copy(0.08f), fontSize = 46.sp, fontFamily = CinzelFamily)
            }

            Spacer(Modifier.height(28.dp))

            // ── Site field with autocomplete ─────────────────────────────────
            Box(Modifier.staggeredEntrance(1)) {
                SentinelPremiumField(
                    value = siteName,
                    onValueChange = { siteName = it },
                    label = "Site / Service",
                    placeholder = "e.g. Google, Netflix",
                    leadingIcon = Icons.Default.Language,
                    enabled = !isCommitting
                )
                // Suggestion dropdown
                if (suggestions.isNotEmpty()) {
                    Column(
                        modifier = Modifier
                            .padding(top = 70.dp)
                            .fillMaxWidth()
                            .zIndex(10f)
                            .popIn()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Brush.linearGradient(listOf(ObsidianGlassTop, ObsidianGlassBottom)))
                            .border(1.dp, GoldTarnished.copy(0.25f), RoundedCornerShape(12.dp))
                    ) {
                        suggestions.forEachIndexed { i, s ->
                            if (i > 0) Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(1.dp).background(GoldTarnished.copy(0.08f)))
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable { siteName = s }
                                    .padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.History, null, tint = GoldTarnished.copy(0.6f), modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(10.dp))
                                Text(s, color = TextParchment, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            Box(Modifier.staggeredEntrance(2)) {
                SentinelPremiumField(
                    value = username,
                    onValueChange = { username = it },
                    label = "Username / Email",
                    placeholder = "your@email.com",
                    leadingIcon = Icons.Default.Person,
                    keyboardType = KeyboardType.Email,
                    enabled = !isCommitting
                )
            }

            Spacer(Modifier.height(16.dp))

            // ── OTP-only accounts have no password to store ───────────────────
            // Black glass with a static hairline; ticking it washes the row in the
            // keyhole cyan (the OTP colour on the detail screen) and pops the box.
            val otpBorder by animateColorAsState(
                if (otpOnly) CyanGlow.copy(0.4f) else GoldTarnished.copy(0.14f),
                SentinelMotion.default(), label = "otpBorder"
            )
            val otpWash by animateFloatAsState(
                if (otpOnly) 1f else 0f, SentinelMotion.default(), label = "otpWash"
            )
            val otpPop by animateFloatAsState(
                if (otpOnly) 1f else 0f, SentinelMotion.arrive(), label = "otpPop"
            )
            Row(
                Modifier.fillMaxWidth()
                    .staggeredEntrance(3)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Brush.linearGradient(listOf(ObsidianGlassTop, ObsidianGlassBottom)))
                    .drawBehind { drawRect(CyanGlow.copy(0.06f * otpWash)) }
                    .border(1.dp, otpBorder, RoundedCornerShape(12.dp))
                    .clickable(enabled = !isCommitting) { otpOnly = !otpOnly }
                    .padding(horizontal = 14.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier.size(20.dp).clip(RoundedCornerShape(6.dp))
                        .background(CyanGlow.copy(0.85f * otpPop.coerceIn(0f, 1f)))
                        .border(1.5.dp, if (otpOnly) CyanGlow else GoldTarnished.copy(0.35f), RoundedCornerShape(6.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Default.Check, null,
                        tint = ObsidianVoid,
                        modifier = Modifier.size(14.dp).graphicsLayer {
                            scaleX = otpPop; scaleY = otpPop
                            alpha = otpPop.coerceIn(0f, 1f)
                        }
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(
                        "LOGS IN WITH OTP",
                        color = if (otpOnly) CyanGlow else TextSubtle,
                        fontSize = 11.sp, fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold, letterSpacing = 2.sp
                    )
                    Text(
                        "For accounts that only send a one-time code — no password saved",
                        color = TextMuted, fontSize = 14.sp, lineHeight = 18.sp
                    )
                }
            }

            Spacer(Modifier.height(16.dp))

            // ── Password field with strength indicator ───────────────────────
            Box(Modifier.staggeredEntrance(4)) {
                SentinelPremiumField(
                    value = password,
                    onValueChange = { if (!otpOnly) password = it },
                    label = if (otpOnly) "Password — not needed" else "Password",
                    placeholder = if (otpOnly) "OTP account" else "••••••••",
                    leadingIcon = Icons.Default.Lock,
                    isPassword = true,
                    showPassword = showPass,
                    onToggleVisibility = { showPass = !showPass },
                    enabled = !isCommitting && !otpOnly
                )
            }

            // Strength meter
            AnimatedVisibility(visible = password.isNotEmpty() && !otpOnly) {
                Column {
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            repeat(4) { i ->
                                // Each bar lights with a colour sweep and a small pop
                                // as the password crosses the next threshold.
                                val lit = i < strength
                                val barColor by animateColorAsState(
                                    if (lit) strengthColor else GoldTarnished.copy(0.10f),
                                    SentinelMotion.default(), label = "bar$i"
                                )
                                val pop by animateFloatAsState(
                                    if (lit) 1f else 0.6f, SentinelMotion.arrive(), label = "pop$i"
                                )
                                Box(
                                    Modifier
                                        .weight(1f)
                                        .height(4.dp)
                                        .graphicsLayer { scaleY = pop.coerceAtLeast(0.6f) }
                                        .clip(RoundedCornerShape(2.dp))
                                        .background(barColor)
                                )
                            }
                        }
                        Spacer(Modifier.width(10.dp))
                        // The verdict rolls up as it improves.
                        AnimatedContent(
                            targetState = strengthLabel,
                            transitionSpec = {
                                (slideInVertically(SentinelMotion.default()) { it } + fadeIn(SentinelMotion.default<Float>()))
                                    .togetherWith(slideOutVertically(SentinelMotion.default()) { -it } + fadeOut(SentinelMotion.default<Float>()))
                            },
                            label = "strengthLabel"
                        ) { label ->
                            Text(label, color = strengthColor, fontSize = 10.sp, fontFamily = CinzelFamily, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
                        }
                    }
                }
            }

            Spacer(Modifier.weight(1f))

            // ── Commit button ────────────────────────────────────────────────
            // onSaveClick both writes and navigates (the nav graph owns it), so
            // the commit itself happens in onSealed — same timing the old
            // isCommitting/delay(900) flow shipped, now with the shared
            // SEALING → ✓ choreography and a refusal shake when a field is empty.
            val canSave = siteName.isNotBlank() && username.isNotBlank() && (otpOnly || password.isNotBlank())
            // Values are captured at the tap, so editing a field during the
            // sealing choreography cannot change what gets saved.
            var sealed by remember { mutableStateOf<List<String>?>(null) }
            SentinelSealButton(
                label = if (isEdit) "UPDATE VAULT" else "COMMIT TO VAULT",
                enabled = canSave,
                onCommit = {
                    if (!canSave) false
                    else {
                        sealed = listOf(siteName, username, if (otpOnly) "" else password, otpOnly.toString())
                        isCommitting = true
                        true
                    }
                },
                onSealed = { sealed?.let { v -> onSaveClick(v[0], v[1], v[2], v[3].toBoolean()) } }
            )

            Spacer(Modifier.height(32.dp))
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
//  PREMIUM TEXT FIELD
// ─────────────────────────────────────────────────────────────────────────────

@Composable
fun SentinelPremiumField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    placeholder: String,
    leadingIcon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    keyboardType: KeyboardType = KeyboardType.Text,
    isPassword: Boolean = false,
    showPassword: Boolean = false,
    onToggleVisibility: (() -> Unit)? = null,
    enabled: Boolean = true
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()

    // A molten halo breathes around the focused field — on the shared clock, and
    // only while focused, so idle fields cost nothing.
    val reduce = rememberReduceMotion()
    val halo = rememberClockPhase(3_600, frozen = reduce || !isFocused, swing = true)
    val labelColor by animateColorAsState(
        if (isFocused) GoldTarnished else TextSubtle, SentinelMotion.default(), label = "fieldLabel"
    )
    val iconTint by animateColorAsState(
        if (isFocused) GoldTarnished else GoldDark, SentinelMotion.default(), label = "fieldIcon"
    )

    Column {
        Text(
            label.uppercase(),
            color = labelColor,
            fontSize = 10.sp,
            fontFamily = CinzelFamily,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 2.sp,
            modifier = Modifier.padding(start = 4.dp, bottom = 6.dp)
        )

        Box(
            Modifier
                .fillMaxWidth()
                .drawBehind {
                    if (isFocused) {
                        val grow = 2.dp.toPx()
                        drawRoundRect(
                            color = MoltenGold.copy(alpha = 0.10f + 0.20f * halo.value),
                            topLeft = Offset(-grow, -grow),
                            size = androidx.compose.ui.geometry.Size(size.width + 2 * grow, size.height + 2 * grow),
                            cornerRadius = androidx.compose.ui.geometry.CornerRadius(16.dp.toPx()),
                            style = androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx())
                        )
                    }
                }
        ) {
            OutlinedTextField(
                value = value,
                onValueChange = onValueChange,
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text(placeholder, color = TextMuted, fontSize = 16.sp) },
                textStyle = TextStyle(fontFamily = CormorantFamily, fontWeight = FontWeight.SemiBold, fontSize = 17.sp),
                singleLine = true,
                enabled = enabled,
                shape = RoundedCornerShape(14.dp),
                keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
                visualTransformation = if (isPassword && !showPassword) PasswordVisualTransformation() else VisualTransformation.None,
                interactionSource = interactionSource,
                leadingIcon = leadingIcon?.let {{ Icon(leadingIcon, null, tint = iconTint, modifier = Modifier.size(20.dp)) }},
                trailingIcon = if (isPassword && onToggleVisibility != null) ({
                    // The eye morphs open/closed instead of hard-swapping.
                    val eyeView = LocalView.current
                    AnimatedContent(
                        targetState = showPassword,
                        transitionSpec = {
                            (scaleIn(SentinelMotion.arrive(), initialScale = 0.5f) + fadeIn(SentinelMotion.default()))
                                .togetherWith(scaleOut(SentinelMotion.default(), targetScale = 0.5f) + fadeOut(SentinelMotion.default()))
                        },
                        label = "eye"
                    ) { revealed ->
                        Icon(
                            if (revealed) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                            null,
                            tint = if (revealed) CyanGlow.copy(0.8f) else GoldDark,
                            modifier = Modifier.size(20.dp).clickable {
                                SentinelHaptics.tick(eyeView)
                                onToggleVisibility()
                            }
                        )
                    }
                }) else null,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor      = GoldTarnished.copy(0.7f),
                    unfocusedBorderColor    = GoldDark.copy(0.3f),
                    disabledBorderColor     = GoldDark.copy(0.15f),
                    focusedTextColor        = TextParchment,
                    unfocusedTextColor      = TextParchment,
                    disabledTextColor       = TextParchment.copy(0.4f),
                    cursorColor             = MoltenGold,
                    focusedContainerColor   = ObsidianGlassTop,
                    unfocusedContainerColor = ObsidianGlassBottom,
                    disabledContainerColor  = ObsidianGlassBottom.copy(0.6f)
                )
            )
        }
    }
}

// Kept for backward compatibility with other screens that use this
@Composable
fun GlowingTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    suggestions: List<String> = emptyList(),
    onSuggestionClick: (String) -> Unit = {},
    enabled: Boolean = true
) {
    SentinelPremiumField(value = value, onValueChange = onValueChange, label = label, placeholder = "", enabled = enabled)
}