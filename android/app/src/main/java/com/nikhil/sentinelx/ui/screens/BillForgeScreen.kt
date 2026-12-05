package com.nikhil.sentinelx.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nikhil.sentinelx.data.BillEntity
import com.nikhil.sentinelx.data.Bills
import com.nikhil.sentinelx.data.billFilenames
import com.nikhil.sentinelx.data.businessDateOf
import com.nikhil.sentinelx.data.isPaid
import com.nikhil.sentinelx.data.toBusinessDate
import com.nikhil.sentinelx.data.todayBusinessDate
import com.nikhil.sentinelx.ui.components.SentinelConfirmDelete
import com.nikhil.sentinelx.ui.components.SentinelSealButton
import com.nikhil.sentinelx.ui.components.SentinelTextField
import com.nikhil.sentinelx.ui.components.BillViewerPortal
import com.nikhil.sentinelx.ui.components.loadCorrectedThumbnail
import com.nikhil.sentinelx.ui.theme.*
import com.nikhil.sentinelx.util.ImageUtils
import com.nikhil.sentinelx.viewmodel.VaultViewModel
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val forgeDate = DateTimeFormatter.ofPattern("dd/MM/yyyy")

/** Black glass for every tile, chip and row in the forge. */
private val forgeGlass = Brush.linearGradient(listOf(ObsidianGlassTop, ObsidianGlassBottom))

/** Section label: Cinzel eyebrow led by a short molten rail. */
@Composable
private fun ForgeSectionLabel(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(width = 3.dp, height = 12.dp).clip(RoundedCornerShape(2.dp))
                .background(Brush.verticalGradient(listOf(MoltenGold, GoldDark)))
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text, color = TextSubtle, fontSize = 11.sp, letterSpacing = 2.5.sp,
            fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold
        )
    }
}

/**
 * Add or amend one bill. The provider chips are the vault talking back — the
 * same few billers recur every month, so after the first entry the rest is
 * two taps and an amount.
 */
@Composable
fun BillForgeScreen(
    vViewModel: VaultViewModel = viewModel(),
    onSave: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val existing = vViewModel.selectedBillForEdit
    val allBills by vViewModel.allBills.collectAsState()

    var billType by remember { mutableStateOf(existing?.billType ?: Bills.TYPE_ELECTRICITY) }
    var provider by remember { mutableStateOf(existing?.provider ?: "") }
    var refNo by remember { mutableStateOf(existing?.refNo ?: "") }
    var amount by remember {
        mutableStateOf(existing?.amount?.takeIf { it > 0 }?.let {
            if (it == it.toLong().toDouble()) it.toLong().toString() else it.toString()
        } ?: "")
    }
    var dueText by remember {
        mutableStateOf(
            businessDateOf(existing?.dueDate ?: todayBusinessDate()).format(forgeDate)
        )
    }
    var paid by remember { mutableStateOf(existing?.isPaid() ?: false) }
    var notes by remember { mutableStateOf(existing?.notes ?: "") }
    val photos = remember {
        mutableStateListOf<String>().apply { addAll(existing?.billFilenames() ?: emptyList()) }
    }

    var showDuePicker by remember { mutableStateOf(false) }
    var showCapture by remember { mutableStateOf(false) }
    var isCameraActive by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var viewingPhoto by remember { mutableStateOf<Int?>(null) }

    val cameraPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> if (granted) isCameraActive = true }
    val galleryPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri -> uri?.let { ImageUtils.saveToInternalVault(context, it)?.let { name -> photos.add(name) } } }

    val parsedAmount = amount.replace(",", "").trim().toDoubleOrNull()
    val parsedDue = remember(dueText) {
        runCatching { LocalDate.parse(dueText.trim(), forgeDate) }.getOrNull()
    }
    val canSave = provider.isNotBlank() && parsedAmount != null && parsedAmount > 0 && parsedDue != null

    // The same few billers recur; offer what the vault already knows for this type.
    val knownProviders = remember(allBills, billType, existing?.id) {
        allBills.filter { it.billType.equals(billType, true) && it.id != existing?.id }
            .map { it.provider }.filter { it.isNotBlank() }.distinct().take(5)
    }

    if (isCameraActive) {
        SentinelCameraView(
            isDocumentMode = true,
            onImageCaptured = { uri ->
                ImageUtils.saveToInternalVault(context, uri)?.let { photos.add(it) }
                isCameraActive = false
            },
            onClose = { isCameraActive = false }
        )
        return
    }

    val accent = billAccent(billType)
    // The paid stamp's fill, sprung so it pops past full and settles.
    val paidFill by animateFloatAsState(if (paid) 1f else 0f, SentinelMotion.arrive(), label = "paid")

    SentinelBackground {
        Box(Modifier.fillMaxSize()) {
            // Rune watermark, fixed in the corner while the form scrolls beneath it.
            Text(
                "ᛚ",
                modifier = Modifier.align(Alignment.TopEnd).padding(top = 96.dp, end = 12.dp),
                color = GoldTarnished.copy(0.06f),
                fontSize = 110.sp,
                fontFamily = CinzelFamily
            )

            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)
            ) {
                Spacer(Modifier.height(50.dp))
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, "Back", tint = GoldTarnished)
                    }
                    Text(
                        if (existing == null) "RECORD BILL" else "AMEND BILL",
                        style = TextStyle(brush = GoldInscription),
                        fontSize = 20.sp,
                        fontWeight = FontWeight.ExtraBold, fontFamily = CinzelFamily, letterSpacing = 2.sp
                    )
                    if (existing != null) {
                        IconButton(onClick = { confirmDelete = true }) {
                            Icon(Icons.Default.Delete, "Delete", tint = ExpenseRed.copy(0.8f))
                        }
                    } else Spacer(Modifier.width(48.dp))
                }
                Spacer(Modifier.height(18.dp))

                // ── Type grid ────────────────────────────────────────────────────
                ForgeSectionLabel("BILL TYPE")
                Spacer(Modifier.height(10.dp))
                Bills.TYPES.chunked(4).forEach { row ->
                    Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { type ->
                            val active = billType == type
                            val tint = billAccent(type)
                            val shape = RoundedCornerShape(12.dp)
                            Column(
                                Modifier.weight(1f)
                                    .pressable(pressScale = 0.95f) { billType = type }
                                    .clip(shape)
                                    .background(
                                        if (active) Brush.linearGradient(listOf(tint.copy(0.20f), tint.copy(0.06f)))
                                        else forgeGlass
                                    )
                                    // The chosen type wears the molten edge; the rest stay quiet.
                                    .then(
                                        if (active) Modifier.moltenEdge(12.dp, rest = tint.copy(0.45f))
                                        else Modifier.border(1.dp, GoldTarnished.copy(0.12f), shape)
                                    )
                                    .padding(vertical = 10.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Box(
                                    Modifier.size(28.dp).clip(RoundedCornerShape(8.dp))
                                        .background(tint.copy(if (active) 0.18f else 0.07f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(billIcon(type), null, tint = if (active) tint else TextMuted, modifier = Modifier.size(16.dp))
                                }
                                Spacer(Modifier.height(5.dp))
                                Text(
                                    Bills.label(type).uppercase(),
                                    color = if (active) tint else TextSubtle,
                                    fontSize = 9.sp, letterSpacing = 0.4.sp,
                                    fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold,
                                    maxLines = 1, softWrap = false
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))

                // ── Fields ───────────────────────────────────────────────────────
                SentinelTextField(provider, { provider = it }, "PROVIDER", "MSEB, Airtel, the landlord…")
                if (knownProviders.isNotEmpty() && provider.isBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                        knownProviders.forEach { name ->
                            Box(
                                Modifier.padding(end = 6.dp)
                                    .pressable(pressScale = 0.95f) { provider = name }
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(forgeGlass)
                                    .border(1.dp, CyanGlow.copy(0.32f), RoundedCornerShape(10.dp))
                                    .padding(horizontal = 12.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    name, color = CyanGlow, fontSize = 15.sp,
                                    fontFamily = CormorantFamily, fontWeight = FontWeight.SemiBold,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))

                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.weight(1f)) {
                        SentinelTextField(amount, { amount = it }, "AMOUNT", "0", KeyboardType.Number)
                    }
                    Box(Modifier.weight(1f)) {
                        SentinelTextField(
                            dueText, {}, "DUE DATE", "dd/MM/yyyy",
                            readOnly = true, onFieldClick = { showDuePicker = true }
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                SentinelTextField(refNo, { refNo = it }, "CONSUMER / ACCOUNT NO.", "Optional — printed on the bill")
                Spacer(Modifier.height(12.dp))

                // Paid toggle
                Row(
                    Modifier.fillMaxWidth()
                        .pressable(pressScale = 0.98f) { paid = !paid }
                        .clip(RoundedCornerShape(12.dp))
                        .background(forgeGlass)
                        .background(IncomeGreen.copy(0.10f * paidFill.coerceIn(0f, 1f)))
                        .border(1.dp, if (paid) IncomeGreen.copy(0.5f) else GoldTarnished.copy(0.12f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier.size(22.dp).clip(CircleShape)
                            .background(ObsidianInk)
                            .background(IncomeGreen.copy(alpha = paidFill.coerceIn(0f, 1f)))
                            .border(1.dp, if (paid) IncomeGreen else GoldTarnished.copy(0.35f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        if (paid) Text(
                            "✓", color = ObsidianVoid, fontSize = 12.sp, fontWeight = FontWeight.Black,
                            modifier = Modifier.graphicsLayer { scaleX = paidFill; scaleY = paidFill }
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(
                            if (paid) "PAID" else "NOT PAID YET",
                            color = if (paid) IncomeGreen else TextSubtle,
                            fontSize = 12.sp, letterSpacing = 1.5.sp,
                            fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold
                        )
                        if (paid && existing?.isPaid() != true) {
                            Text("Today becomes the payment date", color = TextMuted, fontSize = 14.sp)
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))

                SentinelTextField(notes, { notes = it }, "NOTES", "Optional")
                Spacer(Modifier.height(20.dp))

                // ── Bill photo ───────────────────────────────────────────────────
                ForgeSectionLabel("BILL PHOTO")
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                    photos.forEachIndexed { i, name ->
                        Box(Modifier.padding(end = 10.dp).size(92.dp)) {
                            val bmp = remember(name) {
                                ImageUtils.resolveVaultFile(context, name)?.absolutePath
                                    ?.let { loadCorrectedThumbnail(it) }
                            }
                            if (bmp != null) {
                                Image(
                                    bmp.asImageBitmap(), "Bill photo",
                                    modifier = Modifier.fillMaxSize()
                                        .pressable { viewingPhoto = i }
                                        .clip(RoundedCornerShape(12.dp))
                                        .border(1.dp, GoldTarnished.copy(0.28f), RoundedCornerShape(12.dp)),
                                    contentScale = ContentScale.Crop
                                )
                            }
                            Box(
                                Modifier.align(Alignment.TopEnd).padding(4.dp).size(20.dp)
                                    .pressable(pressScale = 0.85f) { photos.removeAt(i) }
                                    .clip(CircleShape)
                                    .background(ObsidianInk.copy(0.85f))
                                    .border(1.dp, ExpenseRed.copy(0.35f), CircleShape),
                                contentAlignment = Alignment.Center
                            ) { Text("×", color = ExpenseRed, fontSize = 14.sp) }
                        }
                    }
                    Box(
                        Modifier.size(92.dp)
                            .pressable { showCapture = true }
                            .clip(RoundedCornerShape(12.dp))
                            .background(forgeGlass)
                            .border(1.dp, GoldTarnished.copy(0.18f), RoundedCornerShape(12.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            Modifier.size(44.dp).clip(RoundedCornerShape(12.dp))
                                .background(GoldDim.copy(0.25f))
                                .border(1.dp, GoldTarnished.copy(0.25f), RoundedCornerShape(12.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Default.CameraAlt, "Add bill photo", tint = MoltenGold, modifier = Modifier.size(22.dp))
                        }
                    }
                }

                Spacer(Modifier.height(26.dp))

                SentinelSealButton(
                    label = when {
                        canSave -> if (existing == null) "SEAL BILL" else "UPDATE BILL"
                        provider.isBlank() -> "NAME THE PROVIDER"
                        else -> "ENTER AN AMOUNT"
                    },
                    enabled = canSave,
                    onCommit = {
                        if (!canSave) false
                        else {
                            vViewModel.upsertBill(
                                BillEntity(
                                    id = existing?.id ?: 0L,
                                    uid = existing?.uid,
                                    billType = billType,
                                    provider = provider.trim(),
                                    refNo = refNo.trim().ifBlank { null },
                                    amount = parsedAmount!!,
                                    dueDate = parsedDue!!.toBusinessDate(),
                                    status = if (paid) Bills.PAID else Bills.UNPAID,
                                    paidDate = when {
                                        !paid -> null
                                        existing?.isPaid() == true -> existing.paidDate
                                        else -> todayBusinessDate()
                                    },
                                    billImageUris = photos.joinToString(",").ifBlank { null },
                                    notes = notes.trim().ifBlank { null },
                                    timestamp = System.currentTimeMillis()
                                )
                            )
                            true
                        }
                    },
                    onSealed = {
                        vViewModel.selectedBillForEdit = null
                        onSave()
                    }
                )
                Spacer(Modifier.height(32.dp))
            }
        }
    }

    if (showDuePicker) {
        SentinelDobPicker(
            onDismiss = { showDuePicker = false },
            onDateSelected = { dueText = it }
        )
    }

    if (showCapture) {
        AlertDialog(
            onDismissRequest = { showCapture = false },
            containerColor = ObsidianGlassBottom,
            modifier = Modifier.popIn().border(
                1.dp,
                Brush.linearGradient(listOf(GoldTarnished.copy(0.4f), GoldDark.copy(0.1f))),
                RoundedCornerShape(22.dp)
            ),
            shape = RoundedCornerShape(22.dp),
            title = {
                Text(
                    "ADD BILL PHOTO",
                    style = TextStyle(brush = GoldInscription),
                    fontFamily = CinzelFamily, fontWeight = FontWeight.ExtraBold,
                    fontSize = 16.sp, letterSpacing = 1.5.sp
                )
            },
            text = { Text("Photograph the bill, or pick it from the gallery.", color = TextSubtle, fontSize = 16.sp) },
            confirmButton = {
                TextButton(onClick = {
                    showCapture = false
                    if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA)
                        == PackageManager.PERMISSION_GRANTED
                    ) isCameraActive = true else cameraPermission.launch(Manifest.permission.CAMERA)
                }) {
                    Text("CAMERA", color = GoldTarnished, fontFamily = CinzelFamily, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                }
            },
            dismissButton = {
                TextButton(onClick = { showCapture = false; galleryPicker.launch("image/*") }) {
                    Text("GALLERY", color = CyanGlow, fontFamily = CinzelFamily, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                }
            }
        )
    }

    viewingPhoto?.let { page ->
        BillViewerPortal(
            uris = photos.joinToString(","),
            label = "BILL",
            initialPage = page
        ) { viewingPhoto = null }
    }

    if (confirmDelete && existing != null) {
        SentinelConfirmDelete(
            itemName = existing.provider.ifBlank { Bills.label(existing.billType) },
            onConfirm = {
                confirmDelete = false
                vViewModel.deleteBill(existing)
                vViewModel.selectedBillForEdit = null
                onBack()
            },
            onDismiss = { confirmDelete = false }
        )
    }
}
