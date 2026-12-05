package com.nikhil.sentinelx.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nikhil.sentinelx.data.ChronicleEntity
import com.nikhil.sentinelx.ui.components.*
import com.nikhil.sentinelx.ui.theme.*
import com.nikhil.sentinelx.util.SentinelHaptics
import com.nikhil.sentinelx.util.ImageUtils
import com.nikhil.sentinelx.viewmodel.VaultViewModel
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddChronicleScreen(onSave: () -> Unit, vViewModel: VaultViewModel = viewModel()) {
    val context = LocalContext.current
    val view = LocalView.current
    val scope   = rememberCoroutineScope()

    // ── State — ALL LOGIC UNCHANGED ──────────────────────────────────────────
    var mainPageFileName   by remember { mutableStateOf<String?>(null) }
    val secondaryPageFiles = remember { mutableStateListOf<String>() }
    var tempUri            by remember { mutableStateOf<Uri?>(null) }
    var captureIndex       by remember { mutableStateOf(-1) }
    var showLaserCropper   by remember { mutableStateOf(false) }
    var showTacticalCamera by remember { mutableStateOf(false) }
    var showProtocolChoice by remember { mutableStateOf(false) }

    var title     by remember { mutableStateOf("") }
    var year      by remember { mutableStateOf("") }
    var authority by remember { mutableStateOf("") }

    val editingChronicle = vViewModel.selectedChronicleForEdit

    LaunchedEffect(editingChronicle) {
        editingChronicle?.let { c ->
            title     = c.title
            year      = c.year
            authority = c.authority
            mainPageFileName = c.frontImageUri
            if (c.pages.isNotEmpty()) {
                secondaryPageFiles.clear()
                secondaryPageFiles.addAll(c.pages.split("|").filter { it.isNotEmpty() })
            }
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> if (granted) showTacticalCamera = true }

    val galleryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? -> uri?.let { tempUri = it; showLaserCropper = true } }

    fun triggerCaptureProtocol(index: Int) {
        captureIndex = index; showProtocolChoice = true
    }

    // Save button state

    val pageCount = 1 + secondaryPageFiles.size

    // ────────────────────────────────────────────────────────────────────────
    Box(Modifier.fillMaxSize()) {
        SentinelBackground {
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(horizontal = 22.dp)
            ) {
                Spacer(Modifier.height(56.dp))

                // ── Header ───────────────────────────────────────────────────
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(42.dp)
                            .pressable(pressScale = 0.9f) { vViewModel.selectChronicleForEdit(null); onSave() }
                            .clip(RoundedCornerShape(12.dp))
                            .background(Brush.linearGradient(listOf(ObsidianGlassTop, ObsidianGlassBottom)))
                            .border(1.dp, GoldTarnished.copy(0.18f), RoundedCornerShape(12.dp)),
                        Alignment.Center
                    ) {
                        Icon(Icons.Default.ArrowBack, null, tint = GoldTarnished, modifier = Modifier.size(20.dp))
                    }
                    Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            if (editingChronicle == null) "FORGE CHRONICLE" else "ALTER CHRONICLE",
                            style = TextStyle(brush = GoldInscription),
                            fontSize = 20.sp,
                            fontWeight = FontWeight.ExtraBold,
                            fontFamily = CinzelFamily,
                            letterSpacing = 1.5.sp,
                            maxLines = 1,
                            softWrap = false
                        )
                        Text(
                            "ARCHIVE PROTOCOL",
                            color = TextSubtle, fontSize = 10.sp, letterSpacing = 3.sp,
                            fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold
                        )
                    }
                    Text("ᚱ", color = GoldTarnished.copy(0.08f), fontSize = 34.sp, fontFamily = CinzelFamily)
                }

                Spacer(Modifier.height(20.dp))
                Box(Modifier.fillMaxWidth().height(1.dp).background(
                    Brush.horizontalGradient(listOf(GoldTarnished.copy(0.4f), GoldDark.copy(0.1f), Color.Transparent))
                ))
                Spacer(Modifier.height(22.dp))

                // ── Metadata fields ──────────────────────────────────────────
                SentinelTextField(title, { title = it }, "DOCUMENT TITLE", "e.g. Graduation Degree")
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.weight(1f)) { SentinelTextField(year, { year = it }, "YEAR", "YYYY") }
                    Box(Modifier.weight(1.5f)) { SentinelTextField(authority, { authority = it }, "AUTHORITY", "e.g. University") }
                }

                Spacer(Modifier.height(28.dp))

                // ── Section label ─────────────────────────────────────────────
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(width = 3.dp, height = 12.dp).clip(RoundedCornerShape(2.dp))
                            .background(Brush.verticalGradient(listOf(MoltenGold, GoldDark)))
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "CHRONICLE LEAVES",
                        color = TextSubtle, fontSize = 11.sp, letterSpacing = 2.5.sp,
                        fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.width(10.dp))
                    // Page count badge
                    if (mainPageFileName != null) {
                        Box(
                            Modifier.clip(RoundedCornerShape(8.dp))
                                .background(PurpleMystic.copy(0.10f))
                                .border(1.dp, PurpleMystic.copy(0.30f), RoundedCornerShape(8.dp))
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Text(
                                "$pageCount PAGE${if (pageCount != 1) "S" else ""}",
                                color = PurpleMystic, fontSize = 10.sp, letterSpacing = 1.sp,
                                fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))

                // ── Horizontal page scroll ────────────────────────────────────
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Main page slot
                    ChroniclePageSlot(
                        label     = "MAIN PAGE",
                        index     = 1,
                        fileName  = mainPageFileName,
                        isMain    = true,
                        modifier  = Modifier.width(130.dp).height(175.dp),
                        onClick   = { triggerCaptureProtocol(-1) }
                    )

                    // Secondary pages
                    secondaryPageFiles.forEachIndexed { idx, fileName ->
                        ChroniclePageSlot(
                            label    = "PAGE ${idx + 2}",
                            index    = idx + 2,
                            fileName = fileName,
                            isMain   = false,
                            modifier = Modifier.width(130.dp).height(175.dp),
                            onClick  = { triggerCaptureProtocol(idx) }
                        )
                    }

                    // Add page slot — only if main exists
                    if (mainPageFileName != null) {
                        AddPageSlot(
                            modifier = Modifier.width(130.dp).height(175.dp),
                            onClick  = { triggerCaptureProtocol(secondaryPageFiles.size) }
                        )
                    }
                }

                Spacer(Modifier.weight(1f))

                // ── Seal button ───────────────────────────────────────────────
                SentinelSealButton(
                    label = "SEAL TO LIBRARY",
                    icon = Icons.Default.AutoStories,
                    onCommit = {
                        scope.launch {
                            val entity = ChronicleEntity(
                                id            = editingChronicle?.id ?: 0,
                                uid           = editingChronicle?.uid,
                                title         = title,
                                year          = year,
                                authority     = authority,
                                pages         = secondaryPageFiles.joinToString("|"),
                                frontImageUri = mainPageFileName
                            )
                            vViewModel.addChronicle(entity)
                            vViewModel.selectChronicleForEdit(null)
                        }
                        true
                    },
                    onSealed = onSave
                )

                Spacer(Modifier.height(28.dp))
            }
        }

        // ── Protocol choice dialog ────────────────────────────────────────────
        if (showProtocolChoice) {
            AlertDialog(
                onDismissRequest = { showProtocolChoice = false },
                containerColor = ObsidianGlassBottom,
                modifier = Modifier.popIn().border(
                    1.dp,
                    Brush.linearGradient(listOf(GoldTarnished.copy(0.4f), GoldDark.copy(0.1f))),
                    RoundedCornerShape(24.dp)
                ),
                shape = RoundedCornerShape(24.dp),
                title = {
                    Text(
                        "ACQUISITION PROTOCOL",
                        style = TextStyle(brush = GoldInscription),
                        fontFamily = CinzelFamily, fontSize = 15.sp,
                        fontWeight = FontWeight.ExtraBold, letterSpacing = 1.5.sp
                    )
                },
                text = {
                    Text("Select document input source", color = TextSubtle, fontSize = 16.sp)
                },
                confirmButton = {
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        // Camera option
                        ChronicleSourceOption(
                            icon = Icons.Default.PhotoCamera,
                            tint = CyanGlow,
                            title = "TACTICAL CAMERA",
                            hint = "Capture with device camera"
                        ) {
                            showProtocolChoice = false
                            if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
                                showTacticalCamera = true
                            else permissionLauncher.launch(Manifest.permission.CAMERA)
                        }

                        // Gallery option
                        ChronicleSourceOption(
                            icon = Icons.Default.Collections,
                            tint = GoldTarnished,
                            title = "VAULT STORAGE",
                            hint = "Import from device gallery"
                        ) {
                            showProtocolChoice = false
                            galleryLauncher.launch("image/*")
                        }
                    }
                }
            )
        }

        // ── Camera + cropper overlays — UNCHANGED ─────────────────────────────
        if (showTacticalCamera) {
            SentinelCameraView(
                onImageCaptured = { uri -> tempUri = uri; showTacticalCamera = false; showLaserCropper = true },
                onClose         = { showTacticalCamera = false },
                isDocumentMode  = true
            )
        }
        if (showLaserCropper && tempUri != null) {
            SentinelLaserCropper(
                imageUri       = tempUri!!,
                isDocumentMode = true,
                onCropConfirmed = { croppedUri ->
                    val fileName = ImageUtils.saveToInternalVault(context, croppedUri)
                    when {
                        captureIndex == -1                          -> mainPageFileName = fileName
                        captureIndex < secondaryPageFiles.size      -> fileName?.let { secondaryPageFiles[captureIndex] = it }
                        else                                        -> fileName?.let { secondaryPageFiles.add(it) }
                    }
                    showLaserCropper = false
                },
                onCancel = { showLaserCropper = false }
            )
        }
    }
}

/** One input source in the acquisition sheet: glass row, tinted icon bubble, Cinzel name. */
@Composable
private fun ChronicleSourceOption(
    icon: ImageVector,
    tint: Color,
    title: String,
    hint: String,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(14.dp)
    Box(
        Modifier.fillMaxWidth()
            .pressable(pressScale = 0.97f, onClick = onClick)
            .clip(shape)
            .background(Brush.linearGradient(listOf(ObsidianGlassTop, ObsidianGlassBottom)))
            .border(1.dp, tint.copy(0.22f), shape)
            .padding(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(36.dp).clip(RoundedCornerShape(10.dp))
                    .background(tint.copy(0.10f))
                    .border(1.dp, tint.copy(0.22f), RoundedCornerShape(10.dp)),
                Alignment.Center
            ) {
                Icon(icon, null, tint = tint, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column {
                Text(
                    title,
                    color = TextParchment, fontSize = 12.sp, letterSpacing = 1.sp,
                    fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold
                )
                Text(hint, color = TextMuted, fontSize = 14.sp)
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
//  CHRONICLE PAGE SLOT  — a leaf held in black glass
// ─────────────────────────────────────────────────────────────────────────────

@Composable
fun ChroniclePageSlot(
    label: String,
    index: Int,
    fileName: String?,
    isMain: Boolean,
    modifier: Modifier,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    val imageFile = remember(fileName) { ImageUtils.resolveVaultFile(context, fileName) }
    val accent = if (isMain) GoldTarnished else PurpleMystic
    val shape = RoundedCornerShape(14.dp)

    Box(
        modifier = modifier
            .pressable(pressScale = 0.95f, onClick = onClick)
            .clip(shape)
            .background(Brush.linearGradient(listOf(ObsidianGlassTop, ObsidianGlassBottom)))
            .drawBehind {
                // Top accent stripe
                drawRect(
                    Brush.horizontalGradient(listOf(accent.copy(0.5f), accent.copy(0.1f), Color.Transparent)),
                    topLeft = Offset(0f, 0f),
                    size    = Size(size.width, 3.dp.toPx())
                )
            }
            .border(
                width = 1.dp,
                color = if (imageFile != null) accent.copy(0.45f) else GoldTarnished.copy(0.14f),
                shape = shape
            )
    ) {
        if (imageFile != null) {
            androidx.compose.foundation.Image(
                painter         = coil.compose.rememberAsyncImagePainter(imageFile),
                contentDescription = null,
                modifier        = Modifier.fillMaxSize(),
                contentScale    = androidx.compose.ui.layout.ContentScale.Crop
            )
            // Page number badge overlay
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(ObsidianInk.copy(0.82f))
                    .border(1.dp, accent.copy(0.35f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(
                    "P$index",
                    color = accent, fontSize = 10.sp, letterSpacing = 0.5.sp,
                    fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold
                )
            }
            // Bottom label
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, ObsidianVoid.copy(0.85f))))
                    .padding(8.dp)
            ) {
                Text(
                    label,
                    color = TextParchment, fontSize = 10.sp, letterSpacing = 1.5.sp,
                    fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold
                )
            }
        } else {
            // Empty slot
            Column(
                Modifier.fillMaxSize(),
                verticalArrangement   = Arrangement.Center,
                horizontalAlignment   = Alignment.CenterHorizontally
            ) {
                Box(
                    Modifier.size(40.dp).clip(RoundedCornerShape(12.dp))
                        .background(accent.copy(0.08f))
                        .border(1.dp, accent.copy(0.25f), RoundedCornerShape(12.dp)),
                    Alignment.Center
                ) {
                    Icon(Icons.Default.CameraAlt, null, tint = accent.copy(0.7f), modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    label,
                    color = TextSubtle, fontSize = 10.sp, letterSpacing = 1.5.sp,
                    fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "TAP TO ADD",
                    color = TextMuted, fontSize = 10.sp, letterSpacing = 1.5.sp,
                    fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
//  ADD PAGE SLOT  — dashed gold border "+" that breathes on the shared clock
// ─────────────────────────────────────────────────────────────────────────────

@Composable
fun AddPageSlot(modifier: Modifier, onClick: () -> Unit) {
    val reduce = rememberReduceMotion()
    // 0→1→0 over four seconds; read only while drawing.
    val pulse = rememberClockPhase(2_000, frozen = reduce, swing = true)
    val shape = RoundedCornerShape(14.dp)

    Box(
        modifier = modifier
            .pressable(pressScale = 0.95f, onClick = onClick)
            .clip(shape)
            .background(Brush.linearGradient(listOf(ObsidianGlassTop.copy(0.7f), ObsidianGlassBottom.copy(0.7f))))
            .drawBehind {
                val inset = 0.5.dp.toPx()
                drawRoundRect(
                    color = GoldTarnished.copy(0.22f + 0.33f * pulse.value),
                    topLeft = Offset(inset, inset),
                    size = Size(size.width - inset * 2, size.height - inset * 2),
                    cornerRadius = CornerRadius(14.dp.toPx() - inset),
                    style = Stroke(
                        width = 1.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx()))
                    )
                )
            },
        Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier.size(44.dp).clip(RoundedCornerShape(12.dp))
                    .background(GoldDim.copy(0.25f))
                    .border(1.dp, GoldTarnished.copy(0.25f), RoundedCornerShape(12.dp)),
                Alignment.Center
            ) {
                Text(
                    "+",
                    color = MoltenGold, fontSize = 28.sp, fontFamily = CormorantFamily,
                    modifier = Modifier.graphicsLayer { alpha = 0.55f + 0.45f * pulse.value }
                )
            }
            Spacer(Modifier.height(10.dp))
            Text(
                "ADD PAGE",
                color = TextSubtle, fontSize = 10.sp, letterSpacing = 1.5.sp,
                fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold
            )
        }
    }
}
