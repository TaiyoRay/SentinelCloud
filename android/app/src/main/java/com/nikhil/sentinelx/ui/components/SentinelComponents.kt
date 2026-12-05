package com.nikhil.sentinelx.ui.components

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.content.FileProvider
import com.nikhil.sentinelx.ui.theme.*
import com.nikhil.sentinelx.util.ImageUtils
import com.nikhil.sentinelx.util.SentinelHaptics
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// ─────────────────────────────────────────────────────────────────────────────
//  SHARED SENTINEL COMPONENTS
//
//  Every symbol here was previously declared in whichever screen file happened to
//  need it first, while being used by up to six others — SentinelConfirmDelete
//  lived in CardScreen.kt and was called from six unrelated screens. That coupling
//  is how the duplicate SentinelLaserCropper went unnoticed, and it means an
//  unrelated rewrite of one screen can silently break several more.
//
//  Anything used by more than one screen belongs in this package. Do not re-declare
//  these in a screen file.
// ─────────────────────────────────────────────────────────────────────────────

data class SigilDef(val name: String, val color: Color, val glyph: String)

val avatarPalette = listOf(
    Color(0xFF00B4D8), Color(0xFFD4A853), Color(0xFF7B2FBE),
    Color(0xFF2ED573), Color(0xFFFF4757), Color(0xFF5352ED),
    Color(0xFF00E5FF), Color(0xFFE8A830), Color(0xFFB01A2D),
)

@Composable
fun PremiumFab(icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    // Arrives with a pop after the screen has assembled, breathes a golden halo
    // while idle, and squashes under the finger. pressable() supplies the press
    // physics and the touch haptic.
    val entrance = remember { Animatable(0f) }
    LaunchedEffect(Unit) { entrance.animateTo(1f, SentinelMotion.arrive()) }

    Box(
        modifier = Modifier.graphicsLayer {
            val e = entrance.value
            scaleX = e; scaleY = e
            alpha = e.coerceIn(0f, 1f)
        },
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier
                .size(76.dp)
                .breathe(minScale = 0.90f, minAlpha = 0.45f, periodMillis = 4200)
                .background(Brush.radialGradient(listOf(GoldTarnished.copy(0.35f), Color.Transparent)))
        )
        Box(
            modifier = Modifier
                .size(56.dp)
                .pressable(pressScale = 0.88f, onClick = onClick)
                .clip(RoundedCornerShape(16.dp))
                .background(GoldInscription)
                .moltenEdge(16.dp, width = 1.5.dp, rest = GoldIce.copy(0.35f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, null, tint = BackgroundVoid, modifier = Modifier.size(26.dp))
        }
    }
}

// ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
//  LIVING NUMBERS
// ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

/**
 * Money as an odometer: when the amount changes, only the digits that changed
 * roll — upward when the number grew, downward when it shrank — because each
 * character cell is keyed by its distance from the units digit. A balance that
 * *counts* reads as a living quantity; one that blinks reads as a spreadsheet.
 *
 * Meant for monospace styles (every cell the same width); all the money in this
 * app already is.
 */
@Composable
fun RollingMoneyText(
    amount: Double,
    style: TextStyle,
    color: Color,
    modifier: Modifier = Modifier,
    fractionDigits: Int = 2,
    prefix: String = "₹"
) {
    val formatted = prefix + "%,.${fractionDigits}f".format(amount)
    val previous = remember { mutableStateOf(amount) }
    val rollUp = amount >= previous.value
    SideEffect { previous.value = amount }

    Row(modifier) {
        val length = formatted.length
        formatted.forEachIndexed { index, char ->
            key(length - index) {
                AnimatedContent(
                    targetState = char,
                    modifier = Modifier.clipToBounds(),
                    transitionSpec = {
                        val slide = SentinelMotion.default<IntOffset>()
                        val fade = SentinelMotion.default<Float>()
                        (slideInVertically(slide) { h -> if (rollUp) h else -h } + fadeIn(fade))
                            .togetherWith(
                                slideOutVertically(slide) { h -> if (rollUp) -h else h } + fadeOut(fade)
                            )
                    },
                    label = "digit"
                ) { c ->
                    Text(c.toString(), style = style, color = color, maxLines = 1, softWrap = false)
                }
            }
        }
    }
}

private enum class SealStage { Idle, Sealing, Sealed }

/**
 * The commit button as a state machine: IDLE → tap → SEALING (a rune ring
 * spins while the record is already written) → confirm haptic on the same
 * frame the ✓ pops in → SEALED → and only then does [onSealed] navigate away.
 * The write happens in [onCommit] at the instant of the tap, so backing out
 * mid-choreography can never lose data — the theatre is after the fact.
 *
 * [onCommit] returning false refuses the tap: reject haptic and a decaying
 * head-shake, which answers "why did nothing happen" without a toast. Keep
 * [enabled] for the visual state, but do the real validation in [onCommit].
 */
@Composable
fun SentinelSealButton(
    label: String,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    sealedLabel: String = "SEALED ✦",
    onCommit: () -> Boolean,
    onSealed: () -> Unit
) {
    var stage by remember { mutableStateOf(SealStage.Idle) }
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val shake = remember { Animatable(0f) }

    val live = enabled || stage != SealStage.Idle
    Box(
        modifier
            .fillMaxWidth()
            .height(54.dp)
            .graphicsLayer { translationX = shake.value }
            .pressable(enabled = stage == SealStage.Idle, onClick = {
                if (!enabled || !onCommit()) {
                    scope.launch {
                        SentinelHaptics.reject(view)
                        shake.snapTo(0f)
                        shake.animateTo(
                            0f,
                            spring(dampingRatio = 0.14f, stiffness = 900f),
                            initialVelocity = 2200f
                        )
                    }
                    return@pressable
                }
                stage = SealStage.Sealing
                scope.launch {
                    delay(620)
                    SentinelHaptics.confirm(view)
                    stage = SealStage.Sealed
                    delay(430)
                    onSealed()
                }
            })
            .clip(RoundedCornerShape(16.dp))
            .background(
                if (live) GoldInscription
                else Brush.linearGradient(listOf(ObsidianGlassTop, ObsidianGlassBottom))
            )
            .then(if (live) Modifier else Modifier.moltenEdge(16.dp, rest = GoldTarnished.copy(0.12f))),
        Alignment.Center
    ) {
        AnimatedContent(
            targetState = stage,
            transitionSpec = {
                (scaleIn(SentinelMotion.arrive(), initialScale = 0.8f) + fadeIn(SentinelMotion.default()))
                    .togetherWith(
                        scaleOut(SentinelMotion.default(), targetScale = 0.9f) + fadeOut(SentinelMotion.default())
                    )
            },
            label = "sealStage"
        ) { s ->
            when (s) {
                SealStage.Idle -> Row(verticalAlignment = Alignment.CenterVertically) {
                    if (icon != null) {
                        Icon(icon, null, tint = if (live) BackgroundVoid else TextMuted, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(10.dp))
                    }
                    Text(
                        label,
                        color = if (live) BackgroundVoid else TextMuted,
                        fontFamily = CinzelFamily, fontWeight = FontWeight.ExtraBold, letterSpacing = 2.sp
                    )
                }
                SealStage.Sealing -> Row(verticalAlignment = Alignment.CenterVertically) {
                    val spin by rememberInfiniteTransition(label = "sealSpin").animateFloat(
                        0f, 360f,
                        infiniteRepeatable(tween(700, easing = LinearEasing)),
                        label = "spin"
                    )
                    androidx.compose.foundation.Canvas(Modifier.size(16.dp)) {
                        drawArc(
                            color = BackgroundVoid,
                            startAngle = spin, sweepAngle = 270f, useCenter = false,
                            style = androidx.compose.ui.graphics.drawscope.Stroke(
                                width = 2.dp.toPx(),
                                cap = androidx.compose.ui.graphics.StrokeCap.Round
                            )
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Text("SEALING…", color = BackgroundVoid, fontFamily = CinzelFamily, fontWeight = FontWeight.ExtraBold, letterSpacing = 2.sp)
                }
                SealStage.Sealed -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Check, null, tint = BackgroundVoid, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(sealedLabel, color = BackgroundVoid, fontFamily = CinzelFamily, fontWeight = FontWeight.ExtraBold, letterSpacing = 2.sp)
                }
            }
        }
    }
}

/**
 * The one checkbox. Fills with a spring that pops past full and settles, ticks
 * the haptic on the same frame the state flips, and squashes under the finger.
 */
@Composable
fun SentinelCheckbox(
    checked: Boolean,
    accent: Color,
    size: androidx.compose.ui.unit.Dp = 22.dp,
    onToggle: () -> Unit
) {
    val view = LocalView.current
    val pop by animateFloatAsState(if (checked) 1f else 0f, SentinelMotion.arrive(), label = "check")
    val ring by animateColorAsState(
        if (checked) accent else TextMuted.copy(0.55f), SentinelMotion.default(), label = "ring"
    )
    Box(
        Modifier
            .size(size)
            .pressable(pressScale = 0.82f, haptic = false, onClick = {
                SentinelHaptics.tick(view)
                onToggle()
            })
            .clip(RoundedCornerShape(7.dp))
            .background(accent.copy(alpha = 0.85f * pop.coerceIn(0f, 1f)))
            .border(1.5.dp, ring, RoundedCornerShape(7.dp)),
        Alignment.Center
    ) {
        Icon(
            Icons.Default.Check, null,
            tint = BackgroundVoid,
            modifier = Modifier
                .size(size * 0.7f)
                .graphicsLayer {
                    scaleX = pop; scaleY = pop
                    alpha = pop.coerceIn(0f, 1f)
                }
        )
    }
}

@Composable
fun SentinelOptionDialog(onEdit: () -> Unit, onDeleteRequest: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ObsidianGlassBottom,
        modifier = Modifier.popIn().border(1.dp, Brush.linearGradient(listOf(GoldTarnished.copy(0.4f), GoldDark.copy(0.1f))), RoundedCornerShape(28.dp)),
        shape = RoundedCornerShape(28.dp),
        title = { Text("ARTIFACT PROTOCOL", style = TextStyle(brush = GoldInscription), fontFamily = CinzelFamily, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 2.sp) },
        text = { Text("Choose an action for this sealed artifact.", color = TextSubtle, fontSize = 16.sp) },
        confirmButton = {
            TextButton(onClick = onEdit) {
                Icon(Icons.Default.Edit, null, modifier = Modifier.size(14.dp), tint = CyanGlow)
                Spacer(Modifier.width(6.dp))
                Text("EDIT", color = CyanGlow, fontFamily = CinzelFamily, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
            }
        },
        dismissButton = {
            TextButton(onClick = onDeleteRequest) {
                Icon(Icons.Default.Delete, null, modifier = Modifier.size(14.dp), tint = ExpenseRed)
                Spacer(Modifier.width(6.dp))
                Text("PURGE", color = ExpenseRed, fontFamily = CinzelFamily, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
            }
        }
    )
}

@Composable
fun SentinelConfirmDelete(itemName: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ObsidianGlassBottom,
        modifier = Modifier.popIn().border(1.dp, ExpenseRed.copy(0.3f), RoundedCornerShape(28.dp)),
        shape = RoundedCornerShape(28.dp),
        title = { Text("PURGE DATA?", color = ExpenseRed, fontFamily = CinzelFamily, fontSize = 17.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.sp) },
        text = {
            Text(
                "This action is irreversible.\n\"$itemName\" will be permanently erased from the vault.",
                color = TextSubtle, fontSize = 16.sp, lineHeight = 22.sp
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(containerColor = ExpenseRed),
                shape = RoundedCornerShape(10.dp)
            ) { Text("CONFIRM PURGE", color = Color.White, fontFamily = CinzelFamily, fontWeight = FontWeight.Bold, letterSpacing = 1.sp) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("CANCEL", color = TextSubtle, fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold) }
        }
    )
}

@Composable
fun CopyIconButton(copied: Boolean, tint: Color = GoldTarnished, onClick: () -> Unit) {
    val view = LocalView.current
    val scale by animateFloatAsState(if (copied) 1.2f else 1f, SentinelMotion.arrive(), label = "")
    Box(
        Modifier.size(32.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .pressable(pressScale = 0.85f, haptic = false, onClick = {
                SentinelHaptics.tick(view)
                onClick()
            })
            .clip(RoundedCornerShape(8.dp))
            .background(tint.copy(0.08f))
            .border(1.dp, tint.copy(0.2f), RoundedCornerShape(8.dp)),
        Alignment.Center
    ) {
        Icon(
            if (copied) Icons.Default.Check else Icons.Default.ContentCopy,
            null,
            tint = if (copied) IncomeGreen else tint,
            modifier = Modifier.size(14.dp)
        )
    }
}

@Composable
fun SentinelActionButton(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector, bg: Brush, contentColor: Color, onClick: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().height(54.dp)
            .pressable(onClick = onClick)
            .clip(RoundedCornerShape(16.dp)).background(bg),
        Alignment.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = contentColor, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(10.dp))
            Text(text, color = contentColor, fontFamily = CinzelFamily, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
        }
    }
}

@Composable
fun SentinelTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    placeholder: String,
    keyboardType: KeyboardType = KeyboardType.Text,
    readOnly: Boolean = false,
    onFieldClick: (() -> Unit)? = null
) {
    val interactionSource = remember { MutableInteractionSource() }
    Column(
        Modifier
            .fillMaxWidth()
            .clickable(interactionSource, null, enabled = onFieldClick != null) { onFieldClick?.invoke() }
    ) {
        Text(label, color = GoldTarnished, fontSize = 10.sp, letterSpacing = 1.8.sp, fontFamily = CinzelFamily, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 2.dp, bottom = 5.dp))
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = Modifier.fillMaxWidth(),
            placeholder = { Text(placeholder, color = TextMuted, fontSize = 16.sp) },
            textStyle = TextStyle(fontFamily = CormorantFamily, fontWeight = FontWeight.SemiBold, fontSize = 17.sp),
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            readOnly = readOnly,
            enabled = onFieldClick == null,
            keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor    = GoldTarnished.copy(0.75f),
                unfocusedBorderColor  = GoldDark.copy(0.3f),
                disabledBorderColor   = GoldDark.copy(0.15f),
                focusedTextColor      = TextParchment,
                unfocusedTextColor    = TextParchment,
                disabledTextColor     = TextParchment.copy(0.8f),
                cursorColor           = MoltenGold,
                focusedContainerColor   = ObsidianGlassTop,
                unfocusedContainerColor = ObsidianGlassBottom,
                disabledContainerColor  = ObsidianGlassBottom.copy(0.6f)
            )
        )
    }
}

fun loadCorrectedBitmap(path: String): Bitmap? {
    val bitmap = BitmapFactory.decodeFile(path) ?: return null
    return try {
        val exif = androidx.exifinterface.media.ExifInterface(path)
        val orientation = exif.getAttributeInt(
            androidx.exifinterface.media.ExifInterface.TAG_ORIENTATION,
            androidx.exifinterface.media.ExifInterface.ORIENTATION_NORMAL
        )
        val matrix = Matrix()
        when (orientation) {
            androidx.exifinterface.media.ExifInterface.ORIENTATION_ROTATE_90  -> matrix.postRotate(90f)
            androidx.exifinterface.media.ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            androidx.exifinterface.media.ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            else -> return bitmap
        }
        Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    } catch (_: Exception) { bitmap }
}

/**
 * A rotation-corrected bitmap decoded at roughly [maxDim] on its longer side.
 *
 * List thumbnails must use this, never [loadCorrectedBitmap] — a full 12MP camera
 * capture per visible row is how a LazyColumn of day cards starts stuttering and
 * evicting itself out of memory. inSampleSize keeps the decode proportional to what
 * is actually drawn.
 */
fun loadCorrectedThumbnail(path: String, maxDim: Int = 384): Bitmap? {
    return try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxDim) sample *= 2

        val bitmap = BitmapFactory.decodeFile(
            path, BitmapFactory.Options().apply { inSampleSize = sample }
        ) ?: return null

        val exif = androidx.exifinterface.media.ExifInterface(path)
        val matrix = Matrix()
        when (exif.getAttributeInt(
            androidx.exifinterface.media.ExifInterface.TAG_ORIENTATION,
            androidx.exifinterface.media.ExifInterface.ORIENTATION_NORMAL
        )) {
            androidx.exifinterface.media.ExifInterface.ORIENTATION_ROTATE_90  -> matrix.postRotate(90f)
            androidx.exifinterface.media.ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            androidx.exifinterface.media.ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            else -> return bitmap
        }
        Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    } catch (_: Exception) { null }
}

val sigilDefs = listOf(
    SigilDef("GENERAL", GoldTarnished,  "ᚠ"),
    SigilDef("SECRET",  PurpleMystic,   "ᛉ"),
    SigilDef("BATTLE",  ExpenseRed,     "ᛏ"),
    SigilDef("WISDOM",  CyanGlow,       "ᚱ"),
    SigilDef("WEALTH",  IncomeGreen,    "ᚢ"),
    SigilDef("WARNING", AmberWarn,      "ᛜ"),
)

fun siteColor(name: String): Color =
    avatarPalette[(name.firstOrNull()?.code ?: 0) % avatarPalette.size]

// ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
//  NOTES  —  colour + checklist widgets
// ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

/**
 * Per-note colours. Muted jewel tones that read on near-black; the stored value is
 * the hex string, so a colour imported from the desktop renders even if it is not in
 * this palette. Null = the default surface.
 */
val noteColorChoices: List<String?> = listOf(
    null, "#B0413E", "#B07C3E", "#7A8C3E", "#3E8C6B",
    "#3E7A8C", "#4E5FA8", "#7B4E9E", "#9E4E7B"
)

/** Never throws — a hand-edited or foreign hex just falls back to no colour. */
fun parseNoteColor(hex: String?): Color? =
    hex?.let { runCatching { Color(android.graphics.Color.parseColor(it.trim())) }.getOrNull() }

/**
 * Thin checklist progress track, shared by the note card and the reader.
 * The fill sweeps to its new fraction — ticking a box moves the bar, visibly.
 */
@Composable
fun NoteProgressBar(fraction: Float, accent: Color, height: androidx.compose.ui.unit.Dp = 3.dp) {
    val animated by animateFloatAsState(
        fraction.coerceIn(0f, 1f), SentinelMotion.gentle(), label = "progress"
    )
    Box(
        Modifier.fillMaxWidth().height(height)
            .clip(RoundedCornerShape(2.dp))
            .background(SurfaceElevated)
    ) {
        Box(
            Modifier.fillMaxWidth(animated).fillMaxHeight()
                .clip(RoundedCornerShape(2.dp))
                .background(accent.copy(0.8f))
        )
    }
}

// ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
//  BILL VIEWER
// ━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━

/**
 * Full-screen pager over the images attached to a record — ledger bills, bill
 * photos. Lived in LedgerScreen.kt while a second screen also called it; shared
 * composables belong here, not in whichever screen needed them first.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun BillViewerPortal(
    uris: String,
    label: String = "BILL",
    /** Which image opens first — tapping the third thumbnail should show the third slip. */
    initialPage: Int = 0,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val imgs = remember(uris) { uris.split(",").filter { it.isNotBlank() } }
    val pager = rememberPagerState(
        initialPage = initialPage.coerceIn(0, (imgs.size - 1).coerceAtLeast(0))
    ) { imgs.size }

    Dialog(onDismissRequest = onDismiss) {
        Box(
            Modifier.fillMaxWidth().popIn().clip(RoundedCornerShape(24.dp))
                .background(BackgroundDeep)
                .border(1.dp, Brush.linearGradient(listOf(GoldTarnished.copy(0.4f), GoldDark.copy(0.1f))), RoundedCornerShape(24.dp))
                .padding(16.dp)
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Text("$label ${pager.currentPage + 1} / ${imgs.size}", color = GoldTarnished, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Row {
                        IconButton(onClick = {
                            val uriList = ArrayList<Uri>()
                            imgs.forEach { fileName ->
                                val file = ImageUtils.resolveVaultFile(context, fileName)
                                if (file != null) {
                                    uriList.add(FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file))
                                }
                            }
                            if (uriList.isNotEmpty()) {
                                val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                                    type = "image/*"
                                    putParcelableArrayListExtra(Intent.EXTRA_STREAM, uriList)
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                context.startActivity(Intent.createChooser(intent, "Share All"))
                            }
                        }) { Icon(Icons.Default.Share, null, tint = GoldDark) }
                        IconButton(onDismiss) { Icon(Icons.Default.Close, null, tint = GoldDark) }
                    }
                }
                Spacer(Modifier.height(8.dp))
                HorizontalPager(state = pager, Modifier.fillMaxWidth().height(440.dp)) { page ->
                    val file = remember(imgs[page]) { ImageUtils.resolveVaultFile(context, imgs[page]) }
                    val imageBitmap = remember(file) {
                        file?.absolutePath?.let { path ->
                            loadCorrectedBitmap(path)?.asImageBitmap()
                        }
                    }
                    if (imageBitmap != null) {
                        androidx.compose.ui.graphics.painter.BitmapPainter(imageBitmap).let { painter ->
                            androidx.compose.foundation.Image(
                                painter = painter,
                                contentDescription = null,
                                modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp)),
                                contentScale = ContentScale.Fit
                            )
                        }
                    } else {
                        Box(Modifier.fillMaxSize(), Alignment.Center) {
                            Text("DATA DEGRADED", color = ExpenseRed, fontSize = 11.sp)
                        }
                    }
                }
                if (imgs.size > 1) {
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        repeat(imgs.size) { i ->
                            Box(
                                Modifier.size(if (pager.currentPage == i) 20.dp else 6.dp, 4.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(if (pager.currentPage == i) GoldTarnished else SurfaceElevated)
                            )
                        }
                    }
                }
            }
        }
    }
}
