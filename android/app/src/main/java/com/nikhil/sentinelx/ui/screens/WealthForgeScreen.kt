package com.nikhil.sentinelx.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nikhil.sentinelx.ui.components.*
import com.nikhil.sentinelx.ui.theme.*
import com.nikhil.sentinelx.util.SentinelHaptics
import com.nikhil.sentinelx.util.ImageUtils
import com.nikhil.sentinelx.viewmodel.VaultViewModel
import java.io.File

// Obsidian Court surfaces for the forge: black glass and static gold hairlines; the
// amount card alone carries the molten edge.
private val ForgeGlass = Brush.linearGradient(listOf(ObsidianGlassTop, ObsidianGlassBottom))
private val ForgeHairline = GoldTarnished.copy(alpha = 0.12f)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WealthForgeScreen(
    onSave: () -> Unit,
    onBack: () -> Unit,
    vViewModel: VaultViewModel = viewModel()
) {
    val context   = LocalContext.current
    val view = LocalView.current
    val editingTx = vViewModel.selectedTransactionForEdit

    // ── Workflow states — LOGIC UNCHANGED ────────────────────────────────────
    var isCameraActive     by remember { mutableStateOf(false) }
    var showScanTypeChoice by remember { mutableStateOf(false) }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> if (granted) isCameraActive = true }

    // Transaction data
    var title            by remember { mutableStateOf("") }
    var amount           by remember { mutableStateOf("") }
    var isIncoming       by remember { mutableStateOf(true) }
    var selectedCategory by remember { mutableStateOf("BUSINESS") }
    val billImages       = remember { mutableStateListOf<String>() }

    val galleryPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        uri?.let {
            ImageUtils.saveToInternalVault(context, it)?.let { f -> billImages.add(f) }
        }
    }

    LaunchedEffect(editingTx) {
        editingTx?.let { tx ->
            title            = tx.title
            amount           = if (tx.amount == 0.0) "" else tx.amount.toString()
            isIncoming       = tx.isIncoming
            selectedCategory = tx.category
            billImages.clear()
            tx.billImageUris?.split(",")?.filter { it.isNotBlank() }?.let { billImages.addAll(it) }
        }
    }


    // The whole screen's colour language glides between green and red when the
    // flow flips — every surface reading accentColor sweeps together.
    val accentColor by animateColorAsState(
        if (isIncoming) IncomeGreen else ExpenseRed, SentinelMotion.gentle(), label = "flow"
    )

    // Ambient pulse on the amount card — the shared clock, read only in draw, still
    // under reduced motion.
    val reduce = rememberReduceMotion()
    val amountGlow = rememberClockPhase(1_800, frozen = reduce, swing = true)

    // ────────────────────────────────────────────────────────────────────────
    Box(Modifier.fillMaxSize()) {
        SentinelBackground {
            Column(
                Modifier.fillMaxSize().padding(horizontal = 22.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Spacer(Modifier.height(52.dp))

                // ── Header ───────────────────────────────────────────────────
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(42.dp).clip(RoundedCornerShape(12.dp))
                                .background(ForgeGlass)
                                .border(1.dp, GoldTarnished.copy(0.22f), RoundedCornerShape(12.dp))
                                .clickable { onBack() },
                            Alignment.Center
                        ) {
                            Icon(Icons.Default.ArrowBack, null, tint = GoldTarnished, modifier = Modifier.size(20.dp))
                        }
                        Spacer(Modifier.width(14.dp))
                        Column {
                            Text(
                                if (editingTx == null) "WEALTH FORGE" else "RE-FORGE WEALTH",
                                style = TextStyle(brush = GoldInscription),
                                fontSize = 22.sp,
                                fontWeight = FontWeight.ExtraBold,
                                fontFamily = CinzelFamily,
                                letterSpacing = 1.sp
                            )
                            Text("Seal a new record", color = TextSubtle, fontSize = 15.sp)
                        }
                    }
                    Text("ᚠ", color = GoldTarnished.copy(0.08f), fontSize = 38.sp, fontFamily = CinzelFamily)
                }

                Spacer(Modifier.height(20.dp))
                Box(Modifier.fillMaxWidth().height(1.dp).background(
                    Brush.horizontalGradient(listOf(GoldTarnished.copy(0.4f), GoldDark.copy(0.1f), Color.Transparent))
                ))
                Spacer(Modifier.height(20.dp))

                // ── Flow toggle (RECEIVED / GIVEN) ───────────────────────────
                PremiumFlowToggle(isIncoming = isIncoming, onToggle = { isIncoming = it })

                Spacer(Modifier.height(24.dp))

                // ── Amount display ────────────────────────────────────────────
                // Black glass with the molten edge; the edge's resting ring, the
                // eyebrow, the digits and the under-glow all take the flow colour,
                // so the card still sweeps green ↔ red with the toggle.
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(ForgeGlass)
                        .drawBehind {
                            drawRect(
                                Brush.radialGradient(
                                    listOf(accentColor.copy((0.4f + 0.4f * amountGlow.value) * 0.12f), Color.Transparent),
                                    center = Offset(size.width / 2, size.height),
                                    radius = size.width * 0.7f
                                )
                            )
                        }
                        .moltenEdge(20.dp, rest = accentColor.copy(0.30f))
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    Text(
                        "ᛟ",
                        modifier = Modifier.align(Alignment.TopEnd).padding(end = 4.dp),
                        color = GoldTarnished.copy(alpha = 0.07f),
                        fontSize = 44.sp,
                        fontFamily = CinzelFamily
                    )
                    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "AMOUNT",
                            color = accentColor.copy(0.8f), fontSize = 11.sp,
                            fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold, letterSpacing = 3.sp
                        )
                        TextField(
                            value = amount,
                            onValueChange = { if (it.all { c -> c.isDigit() || c == '.' }) amount = it },
                            textStyle = TextStyle(
                                color      = accentColor,
                                fontSize   = 44.sp,
                                fontWeight = FontWeight.SemiBold,
                                textAlign  = TextAlign.Center,
                                fontFamily = CinzelFamily
                            ),
                            placeholder = {
                                Text(
                                    "0.00",
                                    modifier  = Modifier.fillMaxWidth(),
                                    textAlign = TextAlign.Center,
                                    color     = TextMuted.copy(0.45f),
                                    fontSize  = 44.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    fontFamily = CinzelFamily
                                )
                            },
                            prefix = {
                                Text("₹", color = accentColor.copy(0.6f), fontSize = 28.sp, fontWeight = FontWeight.SemiBold, fontFamily = CinzelFamily)
                            },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor   = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent,
                                focusedIndicatorColor   = Color.Transparent,
                                unfocusedIndicatorColor = Color.Transparent,
                                cursorColor             = accentColor
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))

                // ── Source / Recipient field ──────────────────────────────────
                SentinelTextField(
                    value         = title,
                    onValueChange = { title = it },
                    label         = "SOURCE / RECIPIENT",
                    placeholder   = "Who sent or received this?"
                )

                Spacer(Modifier.height(14.dp))

                // ── Category chips ────────────────────────────────────────────
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("BUSINESS", "PERSONAL", "DEBT", "GIFT").forEach { cat ->
                        PremiumCategoryChip(
                            label      = cat,
                            isSelected = selectedCategory == cat,
                            modifier   = Modifier.weight(1f),
                            onClick    = { selectedCategory = cat }
                        )
                    }
                }

                Spacer(Modifier.height(20.dp))

                // ── Bill scans row ────────────────────────────────────────────
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(5.dp).graphicsLayer { rotationZ = 45f }.background(GoldTarnished.copy(0.7f)))
                        Spacer(Modifier.width(10.dp))
                        Text(
                            "RECEIPTS",
                            color = GoldTarnished, fontSize = 11.sp,
                            fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold, letterSpacing = 3.sp
                        )
                    }
                    if (billImages.isNotEmpty()) {
                        Box(
                            Modifier.clip(RoundedCornerShape(8.dp))
                                .background(GoldDim.copy(0.35f))
                                .border(1.dp, GoldTarnished.copy(0.3f), RoundedCornerShape(8.dp))
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Text(
                                "${billImages.size} SCANNED",
                                color = GoldBright, fontSize = 10.sp,
                                fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp
                            )
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))

                LazyRow(
                    Modifier.fillMaxWidth().height(100.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment     = Alignment.CenterVertically
                ) {
                    // Add button
                    item {
                        Box(
                            Modifier.size(88.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(ForgeGlass)
                                .border(1.dp, Brush.linearGradient(listOf(GoldTarnished.copy(0.3f), GoldDark.copy(0.1f))), RoundedCornerShape(14.dp))
                                .clickable { showScanTypeChoice = true },
                            Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Box(
                                    Modifier.size(32.dp).clip(RoundedCornerShape(8.dp))
                                        .background(GoldDim.copy(0.35f))
                                        .border(1.dp, GoldTarnished.copy(0.3f), RoundedCornerShape(8.dp)),
                                    Alignment.Center
                                ) {
                                    Icon(Icons.Default.AddPhotoAlternate, null, tint = GoldTarnished, modifier = Modifier.size(16.dp))
                                }
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    "ADD",
                                    color = TextSubtle, fontSize = 10.sp,
                                    fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold, letterSpacing = 1.5.sp
                                )
                            }
                        }
                    }

                    // Bill thumbnails
                    itemsIndexed(billImages) { idx, fileName ->
                        Box(Modifier.size(88.dp)) {
                            val file   = ImageUtils.resolveVaultFile(context, fileName)
                            val bitmap = remember(fileName) { file?.absolutePath?.let { loadCorrectedBitmap(it) } }
                            bitmap?.let {
                                Image(
                                    bitmap           = it.asImageBitmap(),
                                    contentDescription = null,
                                    modifier         = Modifier.fillMaxSize()
                                        .clip(RoundedCornerShape(14.dp))
                                        .border(1.dp, Brush.linearGradient(listOf(CyanGlow.copy(0.5f), GoldDark.copy(0.2f))), RoundedCornerShape(14.dp)),
                                    contentScale     = ContentScale.Crop
                                )
                            }
                            // Remove button
                            Box(
                                Modifier.align(Alignment.TopEnd).padding(5.dp)
                                    .size(20.dp)
                                    .clip(CircleShape)
                                    .background(ObsidianVoid.copy(0.8f))
                                    .border(1.dp, ExpenseRed.copy(0.4f), CircleShape)
                                    .clickable { billImages.removeAt(idx) },
                                Alignment.Center
                            ) {
                                Icon(Icons.Default.Close, null, tint = ExpenseRed, modifier = Modifier.size(10.dp))
                            }
                        }
                    }
                }

                Spacer(Modifier.weight(1f))

                // ── Save button ───────────────────────────────────────────────
                val canSave = title.isNotBlank() && (amount.toDoubleOrNull() ?: 0.0) > 0
                SentinelSealButton(
                    label = if (editingTx == null) "SEAL TRANSACTION" else "RE-SEAL WEALTH",
                    enabled = canSave,
                    onCommit = {
                        if (!canSave) false
                        else {
                            val amtVal = amount.toDoubleOrNull() ?: 0.0
                            val joinedUris = if (billImages.isEmpty()) null else billImages.joinToString(",")
                            vViewModel.addTransaction(title, amtVal, isIncoming, selectedCategory, joinedUris)
                            true
                        }
                    },
                    onSealed = onSave
                )

                Spacer(Modifier.height(28.dp))
            }
        }

        // ── Scan source dialog ─────────────────────────────────────────────────
        if (showScanTypeChoice) {
            AlertDialog(
                onDismissRequest = { showScanTypeChoice = false },
                containerColor   = ObsidianGlassBottom,
                modifier         = Modifier.popIn().border(
                    1.dp,
                    Brush.linearGradient(listOf(GoldTarnished.copy(0.4f), GoldDark.copy(0.1f))),
                    RoundedCornerShape(24.dp)
                ),
                shape = RoundedCornerShape(24.dp),
                title = {
                    Text(
                        "RECEIPT INPUT",
                        style = TextStyle(brush = GoldInscription),
                        fontFamily = CinzelFamily, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 2.sp
                    )
                },
                text  = { Text("Select scan acquisition protocol", color = TextSubtle, fontSize = 16.sp) },
                confirmButton = {
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        // Camera
                        Box(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                                .background(ForgeGlass)
                                .border(1.dp, CyanGlow.copy(0.2f), RoundedCornerShape(14.dp))
                                .clickable {
                                    showScanTypeChoice = false
                                    if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
                                        isCameraActive = true
                                    else cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                                }
                                .padding(14.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    Modifier.size(36.dp).clip(RoundedCornerShape(10.dp))
                                        .background(CyanGlow.copy(0.1f))
                                        .border(1.dp, CyanGlow.copy(0.2f), RoundedCornerShape(10.dp)),
                                    Alignment.Center
                                ) {
                                    Icon(Icons.Default.PhotoCamera, null, tint = CyanGlow, modifier = Modifier.size(18.dp))
                                }
                                Spacer(Modifier.width(12.dp))
                                Column {
                                    Text("SCAN WITH LASER", color = TextParchment, fontSize = 12.sp, fontFamily = CinzelFamily, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                                    Text("Capture receipt with camera", color = TextSubtle, fontSize = 14.sp)
                                }
                            }
                        }

                        // Gallery
                        Box(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                                .background(ForgeGlass)
                                .border(1.dp, GoldTarnished.copy(0.2f), RoundedCornerShape(14.dp))
                                .clickable {
                                    showScanTypeChoice = false
                                    galleryPicker.launch("image/*")
                                }
                                .padding(14.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    Modifier.size(36.dp).clip(RoundedCornerShape(10.dp))
                                        .background(GoldDim.copy(0.35f))
                                        .border(1.dp, GoldTarnished.copy(0.25f), RoundedCornerShape(10.dp)),
                                    Alignment.Center
                                ) {
                                    Icon(Icons.Default.Collections, null, tint = GoldTarnished, modifier = Modifier.size(18.dp))
                                }
                                Spacer(Modifier.width(12.dp))
                                Column {
                                    Text(
                                        "EXTRACT FROM STORAGE",
                                        color = TextParchment, fontSize = 12.sp, fontFamily = CinzelFamily, fontWeight = FontWeight.Bold, letterSpacing = 1.sp,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis
                                    )
                                    Text("Import from device gallery", color = TextSubtle, fontSize = 14.sp)
                                }
                            }
                        }
                    }
                }
            )
        }

        // ── Camera overlay — LOGIC UNCHANGED ─────────────────────────────────
        AnimatedVisibility(
            visible = isCameraActive,
            enter   = fadeIn() + slideInVertically { it },
            exit    = fadeOut() + slideOutVertically { it }
        ) {
            SentinelCameraView(
                isDocumentMode  = true,
                onImageCaptured = { uri ->
                    ImageUtils.saveToInternalVault(context, uri)?.let { billImages.add(it) }
                    isCameraActive = false
                },
                onClose = { isCameraActive = false }
            )
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
//  PREMIUM FLOW TOGGLE  (RECEIVED / GIVEN)
// ─────────────────────────────────────────────────────────────────────────────

@Composable
fun PremiumFlowToggle(isIncoming: Boolean, onToggle: (Boolean) -> Unit) {
    val view = LocalView.current
    Row(
        Modifier
            .fillMaxWidth()
            .height(52.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(ForgeGlass)
            .border(1.dp, ForgeHairline, RoundedCornerShape(16.dp))
            .padding(4.dp)
    ) {
        FlowSegment(
            label = "RECEIVED", icon = Icons.Default.ArrowDownward,
            active = isIncoming, tint = IncomeGreen, modifier = Modifier.weight(1f)
        ) { SentinelHaptics.tick(view); onToggle(true) }
        FlowSegment(
            label = "GIVEN", icon = Icons.Default.ArrowUpward,
            active = !isIncoming, tint = ExpenseRed, modifier = Modifier.weight(1f)
        ) { SentinelHaptics.tick(view); onToggle(false) }
    }
}

@Composable
private fun FlowSegment(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    active: Boolean,
    tint: Color,
    modifier: Modifier,
    onClick: () -> Unit
) {
    val bg by animateColorAsState(
        if (active) tint.copy(0.14f) else Color.Transparent, SentinelMotion.default(), label = "bg"
    )
    val edge by animateColorAsState(
        if (active) tint.copy(0.5f) else Color.Transparent, SentinelMotion.default(), label = "edge"
    )
    val fg by animateColorAsState(
        if (active) tint else TextSubtle, SentinelMotion.default(), label = "fg"
    )
    Box(
        modifier
            .fillMaxHeight()
            .pressable(pressScale = 0.95f, haptic = false, onClick = onClick)
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .border(1.dp, edge, RoundedCornerShape(12.dp)),
        Alignment.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = fg, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(6.dp))
            Text(label, color = fg, fontSize = 12.sp, fontFamily = CinzelFamily, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
        }
    }
}

// Keep old name for any callers
@Composable
fun FlowToggle(isIncoming: Boolean, onToggle: (Boolean) -> Unit) = PremiumFlowToggle(isIncoming, onToggle)

// ─────────────────────────────────────────────────────────────────────────────
//  PREMIUM CATEGORY CHIP
// ─────────────────────────────────────────────────────────────────────────────

@Composable
fun PremiumCategoryChip(label: String, isSelected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val scale by animateFloatAsState(if (isSelected) 1.04f else 1f, spring(0.5f, 2500f), label = "")
    Box(
        modifier
            .height(36.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(RoundedCornerShape(10.dp))
            .background(ForgeGlass)
            .background(if (isSelected) GoldDim.copy(0.35f) else Color.Transparent)
            .border(
                width = if (isSelected) 1.5.dp else 1.dp,
                color = if (isSelected) GoldTarnished.copy(0.6f) else ForgeHairline,
                shape = RoundedCornerShape(10.dp)
            )
            .clickable { onClick() },
        Alignment.Center
    ) {
        Text(
            label,
            color      = if (isSelected) MoltenGold else TextSubtle,
            fontSize   = 10.sp,
            fontFamily = CinzelFamily,
            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
            letterSpacing = 0.5.sp,
            maxLines   = 1,
            softWrap   = false
        )
    }
}

// Keep old RowScope version for callers using that signature
@Composable
fun RowScope.CategoryChip(label: String, isSelected: Boolean, onClick: () -> Unit) {
    PremiumCategoryChip(label, isSelected, Modifier.weight(1f), onClick)
}

// ─────────────────────────────────────────────────────────────────────────────
//  EXIF-CORRECTED BITMAP LOADER — UNCHANGED
// ─────────────────────────────────────────────────────────────────────────────
