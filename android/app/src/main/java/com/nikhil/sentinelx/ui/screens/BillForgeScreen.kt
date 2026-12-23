package com.nikhil.sentinelx.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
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
import androidx.compose.material.icons.filled.Autorenew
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
import androidx.compose.ui.graphics.Color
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
import com.nikhil.sentinelx.data.*
import com.nikhil.sentinelx.ui.components.*
import com.nikhil.sentinelx.ui.theme.*
import com.nikhil.sentinelx.util.ImageUtils
import com.nikhil.sentinelx.viewmodel.BillForm
import com.nikhil.sentinelx.viewmodel.VaultViewModel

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
 * Add or amend one bill. The form is the type's own ([BillProfiles]): an electricity bill
 * asks for units and a meter, a phone bill whose number it is. A connection the vault has
 * seen before fills itself in, leaving only what changes from month to month.
 */
@Composable
fun BillForgeScreen(
    vViewModel: VaultViewModel = viewModel(),
    onSave: () -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    // Held by the ViewModel so it outlives the Seal; see BillForm. Remembered here so the
    // screen keeps drawing its own form while it slides away after the save clears it.
    val form = remember { vViewModel.billForm ?: BillForm().also { vViewModel.billForm = it } }
    val allBills by vViewModel.allBills.collectAsState()
    val profile = BillProfiles.of(form.type)

    /** The date field being picked: null closed, "" the due date, else a detail's key. */
    var pickingDate by remember { mutableStateOf<String?>(null) }
    var showCapture by remember { mutableStateOf(false) }
    var isCameraActive by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var viewingPhoto by remember { mutableStateOf<Int?>(null) }

    val cameraPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> if (granted) isCameraActive = true }
    val galleryPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri -> uri?.let { ImageUtils.saveToInternalVault(context, it)?.let { name -> form.photos.add(name) } } }
    val qrPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) vViewModel.readUpiQr(context, uri, form) { found ->
            Toast.makeText(context, if (found) "UPI ID filled in" else "No UPI QR code found in that photo", Toast.LENGTH_SHORT).show()
        }
    }

    val known = remember(allBills, form.type) { knownConnections(allBills, form.type).take(6) }
    val previous = remember(allBills, form.type, form.provider, form.refNo, form.dueText) {
        form.toBill().previousIn(allBills)
    }

    if (isCameraActive) {
        SentinelCameraView(
            isDocumentMode = true,
            onImageCaptured = { uri ->
                ImageUtils.saveToInternalVault(context, uri)?.let { form.photos.add(it) }
                isCameraActive = false
            },
            onClose = { isCameraActive = false }
        )
        return
    }

    val accent = billAccent(form.type)
    // The paid stamp's fill, sprung so it pops past full and settles.
    val paidFill by animateFloatAsState(if (form.paid) 1f else 0f, SentinelMotion.arrive(), label = "paid")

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
                        if (form.isNew) "NEW BILL" else "EDIT BILL",
                        style = TextStyle(brush = GoldInscription),
                        fontSize = 20.sp,
                        fontWeight = FontWeight.ExtraBold, fontFamily = CinzelFamily, letterSpacing = 2.sp
                    )
                    if (!form.isNew) {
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
                            val active = form.type == type
                            val tint = billAccent(type)
                            val shape = RoundedCornerShape(12.dp)
                            Column(
                                Modifier.weight(1f)
                                    .pressable(pressScale = 0.95f) { form.type = type }
                                    .clip(shape)
                                    .background(
                                        if (active) Brush.linearGradient(listOf(tint.copy(0.20f), tint.copy(0.06f)))
                                        else BillGlass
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

                // ── The type's own form ──────────────────────────────────────────
                if (form.isNew && known.isNotEmpty() && form.provider.isBlank()) {
                    ForgeSectionLabel("FILL FROM LAST TIME")
                    Spacer(Modifier.height(10.dp))
                    ForgeChips { known.forEach { last ->
                        BillChip(listOfNotNull(last.provider, last.connectionTag()).joinToString(" · "), false, accent) { form.fillFrom(last) }
                    } }
                    Spacer(Modifier.height(16.dp))
                }

                SentinelTextField(form.provider, { form.provider = it }, profile.providerLabel, profile.providerHint)
                if (form.provider.isBlank() && known.isEmpty() && profile.companies.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    ForgeChips { profile.companies.forEach { name -> BillChip(name, false, accent) { form.provider = name } } }
                }
                Spacer(Modifier.height(12.dp))
                SentinelTextField(
                    form.refNo, { form.refNo = it }, profile.refLabel, profile.refHint,
                    if (form.type == Bills.TYPE_PHONE || form.type == Bills.TYPE_RENT) KeyboardType.Phone else KeyboardType.Text
                )
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.weight(1f)) {
                        SentinelTextField(form.amount, { form.amount = it }, "AMOUNT (₹)", "0", KeyboardType.Decimal)
                    }
                    Box(Modifier.weight(1f)) {
                        SentinelTextField(
                            form.dueText, {}, "DUE DATE", "dd/MM/yyyy",
                            readOnly = true, onFieldClick = { pickingDate = "" }
                        )
                    }
                }
                Spacer(Modifier.height(20.dp))

                ForgeSectionLabel("${Bills.label(form.type).uppercase()} DETAILS")
                Spacer(Modifier.height(10.dp))
                Column(Modifier.animateContentSize(SentinelMotion.default())) {
                    BillFields(form, accent) { pickingDate = it }
                }

                // What the numbers mean, as they are typed.
                val soFar = form.toBill()
                val insight = listOfNotNull(
                    soFar.rateInWords().takeIf { soFar.amount > 0 },
                    soFar.changeFrom(previous)
                ).joinToString(" · ")
                AnimatedVisibility(insight.isNotEmpty()) {
                    Text(insight, color = accent, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(bottom = 12.dp))
                }

                Text("COMES EVERY", color = GoldTarnished, fontSize = 10.sp, letterSpacing = 1.8.sp, fontFamily = CinzelFamily, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 2.dp, bottom = 7.dp))
                // The one already chosen leads, or it could sit out of sight at the end.
                val repeats = remember(form.type) { BillRepeat.OPTIONS.sortedBy { if (it.first == form.repeat) 0 else 1 } }
                ForgeChips { repeats.forEach { (code, label) ->
                    BillChip(label, form.repeat == code, accent) { form.put(BillKeys.REPEAT, code) }
                } }
                Spacer(Modifier.height(20.dp))

                // ── Paying ───────────────────────────────────────────────────────
                ForgeSectionLabel("HOW IT'S PAID")
                Spacer(Modifier.height(10.dp))
                SentinelTextField(
                    form.details[BillKeys.UPI_ID] ?: "",
                    { typed -> if (!typed.contains("upi://", true) || !form.takeUpi(typed)) form.put(BillKeys.UPI_ID, typed) },
                    "UPI ID", if (form.type == Bills.TYPE_RENT) "Landlord's, like name@okaxis" else "Optional, like name@okaxis",
                    KeyboardType.Email
                )
                Row(Modifier.padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        if (form.badUpiId) "That isn't a full UPI ID yet." else "Fills in the payment when you tap Pay.",
                        color = if (form.badUpiId) AmberWarn else TextMuted, fontSize = 14.sp, modifier = Modifier.weight(1f)
                    )
                    BillTextButton("FROM A QR PHOTO", accent) { qrPicker.launch("image/*") }
                }
                AutopayFields(form)
                Spacer(Modifier.height(12.dp))

                // Paid toggle
                Row(
                    Modifier.fillMaxWidth()
                        .pressable(pressScale = 0.98f) { form.paid = !form.paid }
                        .clip(RoundedCornerShape(12.dp))
                        .background(BillGlass)
                        .background(IncomeGreen.copy(0.10f * paidFill.coerceIn(0f, 1f)))
                        .border(1.dp, if (form.paid) IncomeGreen.copy(0.5f) else GoldTarnished.copy(0.12f), RoundedCornerShape(12.dp))
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier.size(22.dp).clip(CircleShape)
                            .background(ObsidianInk)
                            .background(IncomeGreen.copy(alpha = paidFill.coerceIn(0f, 1f)))
                            .border(1.dp, if (form.paid) IncomeGreen else GoldTarnished.copy(0.35f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        if (form.paid) Text(
                            "✓", color = ObsidianVoid, fontSize = 12.sp, fontWeight = FontWeight.Black,
                            modifier = Modifier.graphicsLayer { scaleX = paidFill; scaleY = paidFill }
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(
                            if (form.paid) "PAID" else "NOT PAID YET",
                            color = if (form.paid) IncomeGreen else TextSubtle,
                            fontSize = 12.sp, letterSpacing = 1.5.sp,
                            fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold
                        )
                        if (form.paid && !form.wasPaid) {
                            Text("Today becomes the payment date", color = TextMuted, fontSize = 14.sp)
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))

                SentinelTextField(form.notes, { form.notes = it }, "NOTES", "Optional")
                Spacer(Modifier.height(20.dp))

                // ── Bill photo ───────────────────────────────────────────────────
                ForgeSectionLabel("BILL PHOTO")
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                    form.photos.forEachIndexed { i, name ->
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
                                    .pressable(pressScale = 0.85f) { form.photos.removeAt(i) }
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
                            .background(BillGlass)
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
                        form.canSave -> if (form.isNew) "SAVE BILL" else "SAVE CHANGES"
                        form.provider.isBlank() -> "ADD THE ${profile.providerLabel}".takeIf { form.type != Bills.TYPE_OTHER } ?: "ADD WHO IT GOES TO"
                        form.parsedAmount == null -> "ENTER THE AMOUNT"
                        form.badUpiId -> "CHECK THE UPI ID"
                        else -> "PICK THE DUE DATE"
                    },
                    enabled = form.canSave,
                    onCommit = {
                        form.canSave.also {
                            if (it) {
                                vViewModel.upsertBill(form.toBill())
                                vViewModel.billForm = null
                            }
                        }
                    },
                    onSealed = onSave
                )
                Spacer(Modifier.height(32.dp))
            }
        }
    }

    pickingDate?.let { key ->
        SentinelDobPicker(
            onDismiss = { pickingDate = null },
            onDateSelected = { if (key.isEmpty()) form.dueText = it else form.put(key, it) }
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
            uris = form.photos.joinToString(","),
            label = "BILL",
            initialPage = page
        ) { viewingPhoto = null }
    }

    if (confirmDelete) {
        SentinelConfirmDelete(
            itemName = form.provider.ifBlank { Bills.label(form.type) },
            onConfirm = {
                confirmDelete = false
                vViewModel.deleteBill(form.toBill())
                onBack()
            },
            onDismiss = { confirmDelete = false }
        )
    }
}

/** A row of chips that scrolls sideways when they don't fit. */
@Composable
private fun ForgeChips(content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp), content = content
    )
}

/** The fields [BillProfiles] gives this type, two short ones to a line. */
@Composable
private fun BillFields(form: BillForm, accent: Color, onPickDate: (String) -> Unit) {
    val fields = BillProfiles.fields(form.type, form.details)
    var i = 0
    while (i < fields.size) {
        val pair = if (fields[i].half && fields.getOrNull(i + 1)?.half == true) fields.subList(i, i + 2) else fields.subList(i, i + 1)
        i += pair.size
        key(pair.joinToString { it.key }) {
            Row(Modifier.padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                pair.forEach { f -> Box(Modifier.weight(1f)) { BillFieldInput(f, form, accent, onPickDate) } }
            }
        }
    }
}

@Composable
private fun BillFieldInput(field: BillField, form: BillForm, accent: Color, onPickDate: (String) -> Unit) {
    val value = form.details[field.key] ?: ""
    when (field.kind) {
        BillFieldKind.CHOICE -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            field.options.forEachIndexed { n, (code, label) ->
                BillChip(label, value == code || (value.isEmpty() && n == 0), accent) { form.put(field.key, code) }
            }
        }
        BillFieldKind.DATE -> SentinelTextField(value, {}, field.label, field.hint, readOnly = true, onFieldClick = { onPickDate(field.key) })
        else -> SentinelTextField(
            value, { form.put(field.key, it) }, field.label, field.hint,
            when (field.kind) {
                BillFieldKind.NUMBER -> KeyboardType.Decimal
                BillFieldKind.PHONE -> KeyboardType.Phone
                else -> KeyboardType.Text
            }
        )
    }
}

/** Remembers that this bill pays itself, where, and up to how much. */
@Composable
private fun AutopayFields(form: BillForm) {
    val on = form.autopay
    Column(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(BillGlass)
            .border(1.dp, if (on) IncomeGreen.copy(0.4f) else GoldTarnished.copy(0.12f), RoundedCornerShape(12.dp))
            .animateContentSize(SentinelMotion.default())
    ) {
        Row(
            Modifier.fillMaxWidth()
                .pressable(pressScale = 0.98f) { form.put(BillKeys.AUTOPAY, if (on) "" else BillKeys.ON) }
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Default.Autorenew, null, tint = if (on) IncomeGreen else TextMuted, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(12.dp))
            Column {
                Text(
                    if (on) "AUTOPAY IS ON" else "NOT ON AUTOPAY", color = if (on) IncomeGreen else TextSubtle,
                    fontSize = 12.sp, letterSpacing = 1.5.sp, fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold
                )
                Text(
                    if (on) "Where did you set it up?" else "To set it up, save this bill and tap Pay on it",
                    color = TextMuted, fontSize = 14.sp
                )
            }
        }
        if (on) Column(Modifier.padding(start = 14.dp, end = 14.dp, bottom = 14.dp)) {
            ForgeChips { AUTOPAY_APPS.forEach { app ->
                val chosen = form.details[BillKeys.AUTOPAY_APP] == app
                BillChip(app, chosen, IncomeGreen) { form.put(BillKeys.AUTOPAY_APP, if (chosen) "" else app) }
            } }
            Spacer(Modifier.height(12.dp))
            SentinelTextField(
                form.details[BillKeys.AUTOPAY_LIMIT] ?: "", { form.put(BillKeys.AUTOPAY_LIMIT, it) },
                "MOST IT MAY TAKE (₹)", "Warns you when a bill is bigger", KeyboardType.Decimal
            )
        }
    }
}
