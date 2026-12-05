package com.nikhil.sentinelx.ui.screens

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.rememberAsyncImagePainter
import com.nikhil.sentinelx.data.ArtifactEntity
import com.nikhil.sentinelx.data.SentinelDatabase
import com.nikhil.sentinelx.ui.components.*
import com.nikhil.sentinelx.ui.theme.*
import com.nikhil.sentinelx.util.SentinelHaptics
import com.nikhil.sentinelx.util.ImageUtils
import com.nikhil.sentinelx.viewmodel.VaultViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Calendar

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddArtifactScreen(onSave: () -> Unit, vViewModel: VaultViewModel = viewModel()) {
    val context = LocalContext.current
    val view = LocalView.current
    val scope   = rememberCoroutineScope()
    val db      = remember { SentinelDatabase.getDatabase(context) }

    // ── State — ALL LOGIC UNCHANGED ──────────────────────────────────────────
    var frontFileName by remember { mutableStateOf<String?>(null) }
    var backFileName  by remember { mutableStateOf<String?>(null) }
    var tempUri       by remember { mutableStateOf<Uri?>(null) }
    var isCapturingFront  by remember { mutableStateOf(true) }
    var showLaserCropper  by remember { mutableStateOf(false) }
    var showTacticalCamera by remember { mutableStateOf(false) }
    var artifactType   by remember { mutableStateOf("BANK") }
    var selectedIdRune by remember { mutableStateOf("AADHAR") }
    var l1 by remember { mutableStateOf("") }
    var l2 by remember { mutableStateOf("") }
    var l3 by remember { mutableStateOf("") }
    var l4 by remember { mutableStateOf("") }
    var l5 by remember { mutableStateOf("") }
    var l6 by remember { mutableStateOf("") }
    var secretText by remember { mutableStateOf("") }
    var dateTarget   by remember { mutableStateOf(0) }
    var genderTarget by remember { mutableStateOf(0) }
    var showDobPicker    by remember { mutableStateOf(false) }
    var showExpiryPicker by remember { mutableStateOf(false) }
    var showIdDropdown   by remember { mutableStateOf(false) }
    // (new artifact, artifact it would overwrite) — non-null while awaiting confirmation
    var pendingOverwrite by remember { mutableStateOf<Pair<ArtifactEntity, ArtifactEntity>?>(null) }
    var showGenderDropdown by remember { mutableStateOf(false) }

    val idRunes = mapOf(
        "AADHAR"          to listOf("FULL NAME", "AADHAR NUMBER", "DATE OF BIRTH"),
        "PAN"             to listOf("FULL NAME", "PAN NUMBER", "FATHER'S NAME", "DATE OF BIRTH"),
        "PASSPORT"        to listOf("FULL NAME", "PASSPORT NO.", "NATIONALITY", "DATE OF BIRTH", "EXPIRY DATE", "PLACE OF ISSUE"),
        "DRIVING LICENCE" to listOf("FULL NAME", "LICENSE NO.", "VALIDITY", "DATE OF BIRTH", "VEHICLE CLASS", "BLOOD GROUP"),
        "VOTER ID"        to listOf("FULL NAME", "EPIC NUMBER", "GENDER", "DATE OF BIRTH", "ASSEMBLY", "CONSTITUENCY"),
        "HEALTH CARD"     to listOf("FULL NAME", "ABHA NUMBER", "DATE OF BIRTH"),
        "RC"              to listOf("OWNER NAME", "REGISTRATION NO.", "VEHICLE (MAKER & MODEL)", "REGISTRATION DATE", "VALID UPTO", "CHASSIS NO.")
    )
    val currentLabels = if (artifactType == "BANK")
        listOf("BANK NAME", "CARD NUMBER", "HOLDER NAME", "EXPIRY")
    else idRunes[selectedIdRune]!!

    val editingArtifact = vViewModel.selectedArtifactForEdit

    // The same person's date of birth appears on every one of their documents —
    // after the first card it should never need typing (or a picker) again.
    val allArtifacts by vViewModel.allArtifacts.collectAsState()
    val knownDobs = remember(allArtifacts, editingArtifact?.id) {
        val dobs = LinkedHashSet<String>()
        allArtifacts.filter { it.id != editingArtifact?.id }.forEach { a ->
            val caps = if (a.type == "BANK") listOf("BANK NAME", "CARD NUMBER", "HOLDER NAME", "EXPIRY")
            else idRunes[a.type] ?: emptyList()
            val values = listOf(a.label1, a.label2, a.label3, a.label4 ?: "", a.label5 ?: "", a.label6 ?: "")
            caps.zip(values).forEach { (c, v) ->
                if (c.contains("DATE OF BIRTH") && v.isNotBlank()) dobs += v.trim()
            }
        }
        dobs.toList().take(4)
    }

    LaunchedEffect(editingArtifact) {
        editingArtifact?.let {
            artifactType = it.type
            if (it.type != "BANK") selectedIdRune = it.type
            l1 = it.label1; l2 = it.label2; l3 = it.label3
            l4 = it.label4 ?: ""; l5 = it.label5 ?: ""; l6 = it.label6 ?: ""
            secretText = it.secret
            frontFileName = it.frontImageUri
            backFileName  = it.backImageUri
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> if (granted) showTacticalCamera = true }

    fun handleCapture(isFront: Boolean) {
        isCapturingFront = isFront
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
            showTacticalCamera = true
        else permissionLauncher.launch(Manifest.permission.CAMERA)
    }

    fun isDateField(t: String) = t.contains("DATE") || t.contains("DOB") || t.contains("VALID")

    // ── Save button press state ──────────────────────────────────────────────
    val saveInteractionSource = remember { MutableInteractionSource() }
    val isSavePressed by saveInteractionSource.collectIsPressedAsState()
    val saveScale by animateFloatAsState(if (isSavePressed) 0.96f else 1f, spring(0.6f, 3000f), label = "")

    // ────────────────────────────────────────────────────────────────────────
    Box(Modifier.fillMaxSize()) {
        SentinelBackground {
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 22.dp)
            ) {
                Spacer(Modifier.height(56.dp))

                // ── Header ───────────────────────────────────────────────────
                Row(Modifier.fillMaxWidth().staggeredEntrance(0), Arrangement.SpaceBetween, Alignment.Bottom) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            if (editingArtifact == null) "FORGE ARTIFACT" else "ALTER ARTIFACT",
                            style = TextStyle(brush = GoldInscription),
                            fontSize = 28.sp,
                            fontWeight = FontWeight.ExtraBold,
                            fontFamily = CinzelFamily,
                            letterSpacing = 1.sp
                        )
                        Text(
                            "FORGE STATION INITIALIZED",
                            color = TextSubtle,
                            fontSize = 10.sp,
                            fontFamily = CinzelFamily,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 3.sp
                        )
                    }
                    Text("ᛗ", color = GoldTarnished.copy(0.08f), fontSize = 40.sp, fontFamily = CinzelFamily)
                }

                Spacer(Modifier.height(22.dp))

                // Gold divider
                Box(Modifier.fillMaxWidth().height(1.dp).background(
                    Brush.horizontalGradient(listOf(MoltenGold.copy(0.55f), GoldTarnished.copy(0.25f), Color.Transparent))
                ))
                Spacer(Modifier.height(20.dp))

                // ── Type toggle ──────────────────────────────────────────────
                Box(Modifier.fillMaxWidth(), Alignment.Center) {
                    PremiumArtifactToggle(artifactType) { artifactType = it }
                }

                Spacer(Modifier.height(22.dp))

                // ── Form fields ──────────────────────────────────────────────
                AnimatedContent(
                    targetState = artifactType,
                    transitionSpec = {
                        (fadeIn(SentinelMotion.default()) + slideInVertically(SentinelMotion.default()) { -it / 10 }) togetherWith
                                (fadeOut(SentinelMotion.default()))
                    },
                    label = "FormTransition"
                ) { type ->
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (type == "BANK") {
                            // ── Bank form ────────────────────────────────────
                            SentinelTextField(l1, { l1 = it }, "BANK NAME", "e.g. HDFC Bank")
                            SentinelTextField(l2, { l2 = it }, "CARD NUMBER", "**** **** **** ****", KeyboardType.Number)
                            SentinelTextField(l3, { l3 = it }, "HOLDER NAME", "Full Name as on card")
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Box(Modifier.weight(1.2f)) {
                                    SentinelTextField(l4, {}, "EXPIRY", "MM/YY", readOnly = true, onFieldClick = { showExpiryPicker = true })
                                }
                                Box(Modifier.weight(1f)) {
                                    SentinelTextField(
                                        secretText,
                                        { if (it.length <= 4) secretText = it.filter { ch -> ch.isDigit() } },
                                        "CVV", "***", KeyboardType.Number
                                    )
                                }
                            }
                        } else {
                            // ── Identity form ─────────────────────────────────
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                // ID type dropdown
                                Box(Modifier.fillMaxWidth()) {
                                    SentinelTextField(
                                        selectedIdRune, {}, "RUNE TYPE", "Select ID",
                                        readOnly = true, onFieldClick = { showIdDropdown = true }
                                    )
                                    DropdownMenu(
                                        expanded = showIdDropdown,
                                        onDismissRequest = { showIdDropdown = false },
                                        shape = RoundedCornerShape(14.dp),
                                        containerColor = ObsidianGlassBottom,
                                        border = BorderStroke(1.dp, GoldTarnished.copy(0.28f))
                                    ) {
                                        idRunes.keys.forEach { rune ->
                                            DropdownMenuItem(
                                                text = {
                                                    Text(
                                                        rune,
                                                        color = if (rune == selectedIdRune) MoltenGold else GoldTarnished,
                                                        fontSize = 13.sp, fontFamily = CinzelFamily,
                                                        fontWeight = FontWeight.SemiBold, letterSpacing = 1.5.sp
                                                    )
                                                },
                                                onClick = {
                                                    selectedIdRune = rune; showIdDropdown = false
                                                    l1=""; l2=""; l3=""; l4=""; l5=""; l6=""
                                                }
                                            )
                                        }
                                    }
                                }

                                // Dynamic label rows
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    if (currentLabels.size >= 1) Box(Modifier.weight(1f)) { SentinelTextField(l1, { l1 = it }, currentLabels[0], "Name") }
                                    if (currentLabels.size >= 2) Box(Modifier.weight(1f)) { SentinelTextField(l2, { l2 = it }, currentLabels[1], "Number") }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    if (currentLabels.size >= 3) Box(Modifier.weight(1f)) {
                                        val t = currentLabels[2]
                                        val isDate = isDateField(t); val isGender = t.contains("GENDER")
                                        SentinelTextField(l3, { l3 = it }, t, "Select",
                                            readOnly = isDate || isGender,
                                            onFieldClick = when {
                                                isDate   -> {{ dateTarget = 3; showDobPicker = true }}
                                                isGender -> {{ genderTarget = 3; showGenderDropdown = true }}
                                                else     -> null
                                            }
                                        )
                                        if (isGender && showGenderDropdown && genderTarget == 3)
                                            GenderDropdown({ l3 = it; showGenderDropdown = false }, { showGenderDropdown = false })
                                    }
                                    if (currentLabels.size >= 4) Box(Modifier.weight(1f)) {
                                        val t = currentLabels[3]
                                        val isDate = isDateField(t); val isGender = t.contains("GENDER")
                                        SentinelTextField(l4, { l4 = it }, t, "Select",
                                            readOnly = isDate || isGender,
                                            onFieldClick = when {
                                                isDate   -> {{ dateTarget = 4; showDobPicker = true }}
                                                isGender -> {{ genderTarget = 4; showGenderDropdown = true }}
                                                else     -> null
                                            }
                                        )
                                        if (isGender && showGenderDropdown && genderTarget == 4)
                                            GenderDropdown({ l4 = it; showGenderDropdown = false }, { showGenderDropdown = false })
                                    }
                                }
                                if (currentLabels.size >= 5) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        Box(Modifier.weight(1f)) { SentinelTextField(l5, { l5 = it }, currentLabels[4], "Entry") }
                                        if (currentLabels.size >= 6) Box(Modifier.weight(1f)) { SentinelTextField(l6, { l6 = it }, currentLabels[5], "Entry") }
                                        else Spacer(Modifier.weight(1f))
                                    }
                                }

                                // One-tap DOBs from documents already sealed.
                                val dobSlot = currentLabels.indexOfFirst { it.contains("DATE OF BIRTH") }
                                val dobEmpty = when (dobSlot) {
                                    2 -> l3.isBlank(); 3 -> l4.isBlank(); else -> false
                                }
                                if (dobSlot >= 0 && dobEmpty && knownDobs.isNotEmpty()) {
                                    Row(
                                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            "KNOWN DOB",
                                            color = TextSubtle, fontSize = 9.sp,
                                            fontFamily = CinzelFamily,
                                            fontWeight = FontWeight.SemiBold, letterSpacing = 2.sp
                                        )
                                        Spacer(Modifier.width(10.dp))
                                        knownDobs.forEach { dob ->
                                            Box(
                                                Modifier.padding(end = 6.dp)
                                                    .pressable(pressScale = 0.92f, onClick = {
                                                        if (dobSlot == 2) l3 = dob else if (dobSlot == 3) l4 = dob
                                                    })
                                                    .clip(RoundedCornerShape(10.dp))
                                                    .background(CyanGlow.copy(0.08f).compositeOver(ObsidianGlassBottom))
                                                    .border(1.dp, CyanGlow.copy(0.3f), RoundedCornerShape(10.dp))
                                                    .padding(horizontal = 11.dp, vertical = 5.dp)
                                            ) {
                                                Text(
                                                    dob, color = CyanGlow, fontSize = 15.sp,
                                                    fontFamily = CormorantFamily, fontWeight = FontWeight.SemiBold,
                                                    maxLines = 1
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(Modifier.height(28.dp))

                // ── Physical evidence ────────────────────────────────────────
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.width(3.dp).height(12.dp).clip(RoundedCornerShape(2.dp)).background(Brush.verticalGradient(listOf(MoltenGold, GoldDark))))
                    Spacer(Modifier.width(8.dp))
                    Text("PHYSICAL EVIDENCE", color = TextSubtle, fontSize = 11.sp, fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold, letterSpacing = 2.5.sp)
                }
                Spacer(Modifier.height(10.dp))

                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    PremiumCaptureSlot("FRONT", Modifier.weight(1f).height(110.dp), frontFileName) { handleCapture(true) }
                    PremiumCaptureSlot("BACK",  Modifier.weight(1f).height(110.dp), backFileName)  { handleCapture(false) }
                }

                Spacer(Modifier.height(24.dp))

                // ── Save button ───────────────────────────────────────────────
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .graphicsLayer { scaleX = saveScale; scaleY = saveScale }
                        .clip(RoundedCornerShape(16.dp))
                        .background(GoldInscription)
                        .clickable(saveInteractionSource, null) {
                            scope.launch {
                                val artifact = ArtifactEntity(
                                    id     = editingArtifact?.id ?: 0,
                                    uid    = editingArtifact?.uid,
                                    type   = if (artifactType == "BANK") "BANK" else selectedIdRune,
                                    label1 = l1, label2 = l2, label3 = l3,
                                    label4 = l4, label5 = l5, label6 = l6,
                                    secret = secretText,
                                    frontImageUri = frontFileName,
                                    backImageUri  = backFileName
                                )
                                if (editingArtifact == null) {
                                    // 🛡️ artifacts is UNIQUE on (label1, label2) and the
                                    // insert is REPLACE — i.e. DELETE+INSERT. Without this
                                    // check, committing a new artifact that happens to share
                                    // a name and ID number with an existing one silently
                                    // erases the original. Ask instead.
                                    val clash = db.artifactDao().findByLabels(l1, l2)
                                    if (clash != null) {
                                        pendingOverwrite = artifact to clash
                                        return@launch
                                    }
                                    db.artifactDao().insertArtifact(artifact)
                                } else {
                                    db.artifactDao().updateArtifact(artifact)
                                }
                                vViewModel.selectArtifact(null)
                                SentinelHaptics.confirm(view)
                                onSave()
                            }
                        },
                    Alignment.Center
                ) {
                    Text(
                        if (editingArtifact == null) "COMMIT TO VAULT" else "UPDATE ARTIFACT",
                        color = BackgroundVoid,
                        fontFamily = CinzelFamily,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 2.sp
                    )
                }

                Spacer(Modifier.height(32.dp))
            }
        }

        // ── Overlays — LOGIC UNCHANGED ────────────────────────────────────────
        if (showTacticalCamera) {
            SentinelCameraView(
                onImageCaptured = { uri -> tempUri = uri; showTacticalCamera = false; showLaserCropper = true },
                onClose = { showTacticalCamera = false }
            )
        }
        pendingOverwrite?.let { (incoming, existing) ->
            AlertDialog(
                onDismissRequest = { pendingOverwrite = null },
                containerColor = ObsidianGlassBottom,
                modifier = Modifier.popIn().border(1.dp, AmberWarn.copy(0.3f), RoundedCornerShape(28.dp)),
                shape = RoundedCornerShape(28.dp),
                title = { Text("ARTIFACT ALREADY EXISTS", color = AmberWarn, fontFamily = CinzelFamily, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp, letterSpacing = 1.sp) },
                text = {
                    Text(
                        "\"${existing.label1}\" with ID \"${existing.label2}\" is already sealed in the vault " +
                                "as ${existing.type}.\n\nSaving will REPLACE it permanently, including its images.",
                        color = TextSubtle, fontSize = 16.sp, lineHeight = 22.sp
                    )
                },
                confirmButton = {
                    Button(
                        onClick = {
                            scope.launch {
                                db.artifactDao().insertArtifact(incoming)
                                pendingOverwrite = null
                                vViewModel.selectArtifact(null)
                                SentinelHaptics.confirm(view)
                                onSave()
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = ExpenseRed),
                        shape = RoundedCornerShape(10.dp)
                    ) { Text("REPLACE", color = TextParchment, fontFamily = CinzelFamily, fontWeight = FontWeight.Bold, letterSpacing = 1.sp) }
                },
                dismissButton = {
                    TextButton(onClick = { pendingOverwrite = null }) { Text("CANCEL", color = TextSubtle, fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold) }
                }
            )
        }

        if (showLaserCropper && tempUri != null) {
            SentinelLaserCropper(
                imageUri = tempUri!!,
                onCropConfirmed = { croppedUri ->
                    val fileName = ImageUtils.saveToInternalVault(context, croppedUri)
                    if (isCapturingFront) frontFileName = fileName else backFileName = fileName
                    showLaserCropper = false
                },
                onCancel = { showLaserCropper = false }
            )
        }
        if (showExpiryPicker) SentinelExpiryPicker(onDismiss = { showExpiryPicker = false }, onDateSelected = { l4 = it })
        if (showDobPicker) SentinelDobPicker(
            onDismiss = { showDobPicker = false },
            onDateSelected = { date ->
                if (dateTarget == 3) l3 = date else if (dateTarget == 4) l4 = date
                showDobPicker = false
            }
        )
    }
}

// ─────────────────────────────────────────────────────────────────────────────
//  PREMIUM ARTIFACT TOGGLE  (BANK / IDENTITY)
// ─────────────────────────────────────────────────────────────────────────────

@Composable
fun PremiumArtifactToggle(selected: String, onSelect: (String) -> Unit) {
    val options = listOf("BANK", "IDENTITY")
    val selectedIndex = if (selected == "BANK") 0 else 1
    val transition = updateTransition(selectedIndex, label = "Toggle")
    val indicatorOffset by transition.animateDp(label = "Offset") { if (it == 0) 0.dp else 136.dp }

    Box(
        Modifier
            .width(280.dp)
            .height(48.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Brush.linearGradient(listOf(ObsidianGlassTop, ObsidianGlassBottom)))
            .border(1.dp, GoldTarnished.copy(0.16f), RoundedCornerShape(14.dp))
            .padding(4.dp)
    ) {
        // Sliding indicator
        Box(
            Modifier
                .offset(x = indicatorOffset)
                .fillMaxHeight()
                .width(132.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(GoldInscription)
        )
        Row(Modifier.fillMaxSize()) {
            options.forEachIndexed { idx, title ->
                Box(
                    Modifier
                        .weight(1f).fillMaxHeight()
                        .clickable(remember { MutableInteractionSource() }, null) { onSelect(title) },
                    Alignment.Center
                ) {
                    Text(
                        title,
                        color = if (selectedIndex == idx) BackgroundVoid else TextSubtle,
                        fontSize = 12.sp,
                        fontFamily = CinzelFamily,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 2.sp
                    )
                }
            }
        }
    }
}

// Keep old name for other callers
@Composable
fun ArtifactToggle(selected: String, onSelect: (String) -> Unit) = PremiumArtifactToggle(selected, onSelect)

// ─────────────────────────────────────────────────────────────────────────────
//  PREMIUM CAPTURE SLOT
// ─────────────────────────────────────────────────────────────────────────────

@Composable
fun PremiumCaptureSlot(label: String, modifier: Modifier, fileName: String? = null, onClick: () -> Unit = {}) {
    val context = LocalContext.current
    val imageFile = remember(fileName) { ImageUtils.resolveVaultFile(context, fileName) }
    val shape = RoundedCornerShape(14.dp)

    Box(
        modifier = modifier
            .pressable(pressScale = 0.95f, onClick = onClick)
            .clip(shape)
            .background(Brush.linearGradient(listOf(ObsidianGlassTop, ObsidianGlassBottom)))
            .border(
                width = 1.dp,
                brush = if (imageFile != null)
                    Brush.linearGradient(listOf(GoldTarnished.copy(0.5f), GoldDark.copy(0.2f)))
                else
                    Brush.linearGradient(listOf(GoldTarnished.copy(0.18f), GoldTarnished.copy(0.06f))),
                shape = shape
            ),
        Alignment.Center
    ) {
        if (imageFile != null) {
            androidx.compose.foundation.Image(
                painter = rememberAsyncImagePainter(imageFile),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
            // Overlay label badge on filled slot
            Box(
                Modifier
                    .align(Alignment.BottomStart)
                    .padding(8.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(ObsidianVoid.copy(0.72f))
                    .border(1.dp, GoldTarnished.copy(0.2f), RoundedCornerShape(6.dp))
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Text(label, color = GoldTarnished, fontSize = 9.sp, fontFamily = CinzelFamily, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
            }
        } else {
            // Faint rune engraved in the empty slot's corner.
            Text(
                "ᚱ",
                modifier = Modifier.align(Alignment.TopEnd).padding(end = 8.dp),
                color = GoldTarnished.copy(alpha = 0.07f),
                fontSize = 40.sp,
                fontFamily = CinzelFamily,
            )
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    Modifier.size(36.dp).clip(RoundedCornerShape(10.dp))
                        .background(GoldDim.copy(0.35f))
                        .border(1.dp, GoldTarnished.copy(0.25f), RoundedCornerShape(10.dp)),
                    Alignment.Center
                ) {
                    Icon(Icons.Default.CameraAlt, null, tint = GoldTarnished.copy(0.85f), modifier = Modifier.size(18.dp))
                }
                Spacer(Modifier.height(7.dp))
                Text(label, color = TextSubtle, fontSize = 11.sp, fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold, letterSpacing = 2.sp)
                Text("TAP TO CAPTURE", color = TextMuted, fontSize = 8.sp, fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp)
            }
        }
    }
}

// Keep old name for AddChronicleScreen which uses CaptureSlot
@Composable
fun CaptureSlot(label: String, modifier: Modifier, fileName: String? = null, onClick: () -> Unit = {}) =
    PremiumCaptureSlot(label, modifier, fileName, onClick)

// ─────────────────────────────────────────────────────────────────────────────
//  GENDER DROPDOWN  — logic unchanged, premium style
// ─────────────────────────────────────────────────────────────────────────────

@Composable
fun GenderDropdown(onSelected: (String) -> Unit, onDismiss: () -> Unit) {
    DropdownMenu(
        expanded = true,
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(14.dp),
        containerColor = ObsidianGlassBottom,
        border = BorderStroke(1.dp, GoldTarnished.copy(0.28f))
    ) {
        listOf("MALE", "FEMALE", "OTHER").forEach { gender ->
            DropdownMenuItem(
                text = { Text(gender, color = GoldTarnished, fontSize = 13.sp, fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold, letterSpacing = 1.5.sp) },
                onClick = { onSelected(gender) }
            )
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
//  SENTINEL TEXT FIELD  — upgraded to use premium style
// ─────────────────────────────────────────────────────────────────────────────


// ─────────────────────────────────────────────────────────────────────────────
//  EXPIRY PICKER  — logic unchanged, colors upgraded
// ─────────────────────────────────────────────────────────────────────────────

@Composable
fun SentinelExpiryPicker(onDismiss: () -> Unit, onDateSelected: (String) -> Unit) {
    var selectedMonth by remember { mutableStateOf(1) }
    var selectedYear  by remember { mutableStateOf(Calendar.getInstance().get(Calendar.YEAR)) }
    val years = (selectedYear..selectedYear + 15).toList()

    Dialog(onDismissRequest = onDismiss) {
        Box(
            Modifier
                .fillMaxWidth()
                .popIn()
                .clip(RoundedCornerShape(24.dp))
                .background(Brush.linearGradient(listOf(ObsidianGlassTop, ObsidianGlassBottom)))
                .border(1.dp, Brush.linearGradient(listOf(GoldTarnished.copy(0.4f), GoldDark.copy(0.1f))), RoundedCornerShape(24.dp))
                .padding(22.dp)
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("SELECT EXPIRY", style = TextStyle(brush = GoldInscription), fontSize = 16.sp, fontFamily = CinzelFamily, fontWeight = FontWeight.ExtraBold, letterSpacing = 3.sp)
                Spacer(Modifier.height(20.dp))

                // Months
                LazyVerticalGrid(GridCells.Fixed(4), Modifier.height(130.dp)) {
                    items((1..12).toList()) { m ->
                        val isSel = selectedMonth == m
                        Box(
                            Modifier.padding(4.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (isSel) GoldInscription else SolidColor(ObsidianGlassTop))
                                .border(1.dp, if (isSel) GoldBright.copy(0.4f) else GoldTarnished.copy(0.12f), RoundedCornerShape(8.dp))
                                .clickable { selectedMonth = m }
                                .padding(8.dp),
                            Alignment.Center
                        ) {
                            Text(m.toString().padStart(2, '0'), color = if (isSel) BackgroundVoid else TextParchment, fontSize = 14.sp, fontFamily = CinzelFamily, fontWeight = if (isSel) FontWeight.Bold else FontWeight.SemiBold)
                        }
                    }
                }

                Box(Modifier.fillMaxWidth().padding(vertical = 12.dp).height(1.dp).background(Brush.horizontalGradient(listOf(Color.Transparent, GoldTarnished.copy(0.3f), Color.Transparent))))

                // Years
                LazyVerticalGrid(GridCells.Fixed(4), Modifier.height(100.dp)) {
                    items(years) { y ->
                        val isSel = selectedYear == y
                        Box(Modifier.padding(4.dp).clickable { selectedYear = y }, Alignment.Center) {
                            Text(y.toString().takeLast(2), color = if (isSel) CyanGlow else TextSubtle, fontSize = 14.sp, fontFamily = CinzelFamily, fontWeight = if (isSel) FontWeight.Bold else FontWeight.SemiBold)
                        }
                    }
                }

                Spacer(Modifier.height(16.dp))
                Box(
                    Modifier.fillMaxWidth().height(48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(GoldInscription)
                        .clickable { onDateSelected("${selectedMonth.toString().padStart(2,'0')}/${selectedYear.toString().takeLast(2)}"); onDismiss() },
                    Alignment.Center
                ) { Text("CONFIRM", color = BackgroundVoid, fontFamily = CinzelFamily, fontWeight = FontWeight.ExtraBold, letterSpacing = 2.sp) }
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
//  DOB PICKER  — logic unchanged
// ─────────────────────────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SentinelDobPicker(onDismiss: () -> Unit, onDateSelected: (String) -> Unit) {
    val state = rememberDatePickerState(Calendar.getInstance().timeInMillis)
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = {
                state.selectedDateMillis?.let {
                    val cal = Calendar.getInstance().apply { timeInMillis = it }
                    onDateSelected(
                        "${cal.get(Calendar.DAY_OF_MONTH).toString().padStart(2,'0')}/" +
                                "${(cal.get(Calendar.MONTH)+1).toString().padStart(2,'0')}/" +
                                "${cal.get(Calendar.YEAR)}"
                    )
                }
                onDismiss()
            }, colors = ButtonDefaults.textButtonColors(contentColor = GoldTarnished)) {
                Text("SEAL", fontFamily = CinzelFamily, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
            }
        },
        colors = DatePickerDefaults.colors(containerColor = ObsidianGlassBottom)
    ) {
        DatePicker(
            state = state,
            colors = DatePickerDefaults.colors(
                containerColor            = ObsidianGlassBottom,
                titleContentColor         = GoldTarnished,
                headlineContentColor      = TextParchment,
                weekdayContentColor       = TextSubtle,
                subheadContentColor       = TextSubtle,
                navigationContentColor    = GoldTarnished,
                yearContentColor          = TextParchment,
                currentYearContentColor   = CyanGlow,
                selectedYearContentColor  = BackgroundVoid,
                selectedYearContainerColor = GoldTarnished,
                dayContentColor           = TextParchment,
                selectedDayContentColor   = BackgroundVoid,
                selectedDayContainerColor = GoldTarnished,
                todayContentColor         = CyanGlow,
                todayDateBorderColor      = CyanGlow,
                dividerColor              = GoldTarnished.copy(0.15f)
            )
        )
    }
}