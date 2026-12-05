package com.nikhil.sentinelx.ui.screens

import android.media.MediaPlayer
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.airbnb.lottie.compose.*
import com.nikhil.sentinelx.R
import com.nikhil.sentinelx.data.*
import com.nikhil.sentinelx.ui.components.*
import com.nikhil.sentinelx.ui.theme.*
import com.nikhil.sentinelx.util.SentinelHaptics
import com.nikhil.sentinelx.ui.utils.RuneHelper
import com.nikhil.sentinelx.viewmodel.VaultViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun ProphecyForgeScreen(
    onSave: () -> Unit,
    onBack: () -> Unit,
    vViewModel: VaultViewModel = viewModel()
) {
    val editingProphecy = vViewModel.selectedProphecyForEdit
    val allNotes by vViewModel.allProphecies.collectAsState()
    val scope           = rememberCoroutineScope()
    val context         = LocalContext.current
    val view = LocalView.current
    val isEdit          = editingProphecy != null

    var title         by remember { mutableStateOf(editingProphecy?.title   ?: "") }
    var content       by remember { mutableStateOf(editingProphecy?.content ?: "") }
    var selectedSigil by remember { mutableStateOf(editingProphecy?.sigil   ?: "GENERAL") }
    var colorHex      by remember { mutableStateOf(editingProphecy?.colorHex) }
    // A new note forged from inside a tome starts filed in it.
    var folderText    by remember {
        mutableStateOf(editingProphecy?.folderName() ?: vViewModel.prefillNoteFolder ?: "")
    }
    LaunchedEffect(Unit) { vViewModel.prefillNoteFolder = null }
    var isPinned      by remember { mutableStateOf(editingProphecy?.isPinned ?: false) }
    var isLockedNote  by remember { mutableStateOf(editingProphecy?.isLocked ?: false) }
    var isChecklist   by remember { mutableStateOf(editingProphecy?.isChecklist() ?: false) }
    var items         by remember { mutableStateOf(editingProphecy?.checklistItems() ?: emptyList()) }
    var isRunicMode   by remember { mutableStateOf(false) }
    var isSealing     by remember { mutableStateOf(false) }
    var activeRune    by remember { mutableStateOf("Σ") }

    // The title is the note's identity on both apps (unique index + merge key), and
    // every insert is REPLACE — an unguarded duplicate would silently destroy the
    // other note rather than fail. So the clash is caught here, before the seal.
    val titleClash = remember(title, allNotes) {
        val trimmed = title.trim()
        if (trimmed.isEmpty()) null
        else allNotes.firstOrNull {
            it.title.trim().equals(trimmed, ignoreCase = true) && it.id != editingProphecy?.id
        }
    }
    val freeTitle = remember(titleClash, allNotes) {
        titleClash?.let { clash ->
            val base = clash.title.trim()
            (2..99).asSequence()
                .map { "$base ($it)" }
                .first { candidate -> allNotes.none { it.title.trim().equals(candidate, true) } }
        }
    }

    val audioPlayer = remember {
        runCatching { MediaPlayer.create(context, R.raw.parchment_scratch).apply { isLooping = true } }.getOrNull()
    }
    DisposableEffect(Unit) { onDispose { audioPlayer?.release() } }

    LaunchedEffect(isSealing) {
        if (isSealing) {
            val runes = listOf("Δ", "Ω", "Ψ", "Φ", "Σ", "Π", "Ξ", "Λ", "ᚠ", "ᛉ", "ᚱ")
            while (isSealing) { activeRune = runes.random(); delay(120) }
        }
    }

    val composition by rememberLottieComposition(LottieCompositionSpec.RawRes(R.raw.quill_writing))
    val lottieProgress by animateLottieCompositionAsState(
        composition, iterations = LottieConstants.IterateForever, isPlaying = isSealing
    )

    val currentSigil = sigilDefs.find { it.name == selectedSigil } ?: sigilDefs[0]
    val accentColor  = parseNoteColor(colorHex) ?: currentSigil.color

    fun seal() {
        scope.launch {
            isSealing = true
            audioPlayer?.start()
            delay(2400)
            val cleanItems = items.map { it.copy(text = it.text.trim()) }.filter { it.text.isNotEmpty() }
            vViewModel.saveProphecy(
                ProphecyEntity(
                    id         = editingProphecy?.id ?: 0,
                    uid        = editingProphecy?.uid,
                    title      = title.trim(),
                    // For a checklist, content is the plain-text mirror of the items —
                    // what search, copy-all and pre-v8 builds read.
                    content    = if (isChecklist) itemsToText(cleanItems) else content,
                    sigil      = selectedSigil,
                    type       = if (isChecklist) Notes.TYPE_CHECKLIST else Notes.TYPE_TEXT,
                    isPinned   = isPinned,
                    isArchived = editingProphecy?.isArchived ?: false,
                    isLocked   = isLockedNote,
                    colorHex   = colorHex,
                    checkItems = if (isChecklist) cleanItems.encodeCheckItems() else null,
                    folder     = folderText
                )
            )
            audioPlayer?.stop()
            SentinelHaptics.confirm(view)
            onSave()
        }
    }

    SentinelBackground {
        Box(Modifier.fillMaxSize()) {

            // ── EDITOR UI ────────────────────────────────────────────────────
            AnimatedVisibility(
                visible = !isSealing,
                exit = fadeOut(tween(350)) + scaleOut(targetScale = 0.93f, animationSpec = tween(350))
            ) {
                Column(Modifier.fillMaxSize().padding(horizontal = 22.dp)) {
                    Spacer(Modifier.height(52.dp))

                    // ── Header: back · title · pin · lock ────────────────────
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(42.dp)
                                .pressable(pressScale = 0.9f, onClick = onBack)
                                .clip(RoundedCornerShape(12.dp))
                                .background(ForgeGlass)
                                .border(1.dp, GoldTarnished.copy(0.18f), RoundedCornerShape(12.dp)),
                            Alignment.Center
                        ) {
                            Icon(Icons.Default.ArrowBack, null, tint = GoldTarnished, modifier = Modifier.size(20.dp))
                        }
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                if (isEdit) "ALTER PROPHECY" else "FORGE PROPHECY",
                                style = TextStyle(brush = GoldInscription),
                                fontSize = 21.sp,
                                fontWeight = FontWeight.ExtraBold,
                                fontFamily = CinzelFamily,
                                letterSpacing = 1.5.sp,
                                maxLines = 1
                            )
                            Text("Seal your inscription below", color = TextSubtle, fontSize = 14.sp)
                        }
                        ForgeToggleIcon(
                            icon = if (isPinned) Icons.Default.PushPin else Icons.Outlined.PushPin,
                            active = isPinned, tint = GoldBright
                        ) { isPinned = !isPinned }
                        Spacer(Modifier.width(8.dp))
                        ForgeToggleIcon(
                            icon = if (isLockedNote) Icons.Default.Lock else Icons.Default.LockOpen,
                            active = isLockedNote, tint = AmberWarn
                        ) { isLockedNote = !isLockedNote }
                    }

                    Spacer(Modifier.height(18.dp))

                    Column(
                        Modifier.weight(1f).verticalScroll(rememberScrollState())
                    ) {
                        // ── Title ────────────────────────────────────────────
                        // The title card is the forge's featured surface — the one
                        // molten edge on this screen, resting in the note's accent.
                        Column(
                            Modifier.fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(ForgeGlass)
                                .moltenEdge(14.dp, rest = accentColor.copy(0.22f))
                                .padding(horizontal = 16.dp, vertical = 14.dp)
                        ) {
                            Text(
                                "TITLE", color = accentColor.copy(0.85f), fontSize = 10.sp,
                                fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold, letterSpacing = 2.5.sp
                            )
                            Spacer(Modifier.height(6.dp))
                            BasicTextField(
                                value = title,
                                onValueChange = { title = it },
                                textStyle = TextStyle(
                                    color = GoldIce,
                                    fontSize = 20.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = CinzelFamily,
                                    letterSpacing = 0.5.sp
                                ),
                                cursorBrush = SolidColor(MoltenGold),
                                modifier = Modifier.fillMaxWidth(),
                                decorationBox = { inner ->
                                    if (title.isEmpty()) Text("Name this inscription...", color = TextMuted, fontSize = 20.sp, fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold)
                                    inner()
                                }
                            )
                        }

                        if (titleClash != null) {
                            Spacer(Modifier.height(8.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "⚠ \"${titleClash.title}\" already exists — the title is the note's identity.",
                                    color = ExpenseRed, fontSize = 14.sp, lineHeight = 18.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f)
                                )
                                if (freeTitle != null) {
                                    Spacer(Modifier.width(8.dp))
                                    Box(
                                        Modifier
                                            .pressable(pressScale = 0.92f, onClick = { title = freeTitle })
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(CyanGlow.copy(0.12f))
                                            .border(1.dp, CyanGlow.copy(0.35f), RoundedCornerShape(8.dp))
                                            .padding(horizontal = 10.dp, vertical = 6.dp)
                                    ) {
                                        Text(
                                            "USE \"$freeTitle\"", color = CyanGlow, fontSize = 10.sp,
                                            fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold, maxLines = 1
                                        )
                                    }
                                }
                            }
                        }

                        Spacer(Modifier.height(14.dp))

                        // ── Mode toggle ──────────────────────────────────────
                        Row(
                            Modifier.fillMaxWidth().height(42.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(ForgeGlass)
                                .border(1.dp, GoldTarnished.copy(0.12f), RoundedCornerShape(12.dp))
                                .padding(4.dp)
                        ) {
                            ModeSegment("✎  TEXT", selected = !isChecklist, accent = accentColor, modifier = Modifier.weight(1f)) {
                                if (isChecklist) {
                                    content = itemsToText(items.filter { it.text.isNotBlank() })
                                    isChecklist = false
                                }
                            }
                            ModeSegment("☑  CHECKLIST", selected = isChecklist, accent = accentColor, modifier = Modifier.weight(1f)) {
                                if (!isChecklist) {
                                    items = textToItems(content)
                                    isChecklist = true
                                }
                            }
                        }

                        Spacer(Modifier.height(12.dp))

                        // ── Content ──────────────────────────────────────────
                        Column(
                            Modifier.fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(ForgeGlass)
                                .drawBehind {
                                    // The note's accent as a rail down the page's spine.
                                    drawRect(
                                        Brush.verticalGradient(listOf(accentColor.copy(0.6f), accentColor.copy(0.08f))),
                                        size = androidx.compose.ui.geometry.Size(3.dp.toPx(), size.height)
                                    )
                                }
                                .border(1.dp, GoldTarnished.copy(0.12f), RoundedCornerShape(14.dp))
                                .padding(horizontal = 16.dp, vertical = 14.dp)
                        ) {
                            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                                Text(
                                    if (isChecklist) "STEPS" else "CONTENT",
                                    color = TextSubtle, fontSize = 10.sp,
                                    fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold, letterSpacing = 2.5.sp
                                )
                                if (!isChecklist) {
                                    Box(
                                        Modifier
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(if (isRunicMode) accentColor.copy(0.15f) else ObsidianGlassTop)
                                            .border(1.dp, if (isRunicMode) accentColor.copy(0.4f) else GoldTarnished.copy(0.12f), RoundedCornerShape(10.dp))
                                            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { isRunicMode = !isRunicMode }
                                            .padding(horizontal = 10.dp, vertical = 5.dp)
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(Icons.Default.AutoAwesome, null, tint = if (isRunicMode) accentColor else TextMuted, modifier = Modifier.size(11.dp))
                                            Spacer(Modifier.width(5.dp))
                                            Text(
                                                if (isRunicMode) "RUNIC" else "ENCODE",
                                                color = if (isRunicMode) accentColor else TextSubtle,
                                                fontSize = 10.sp, fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp
                                            )
                                        }
                                    }
                                } else {
                                    val done = items.count { it.done }
                                    Text(
                                        "$done OF ${items.size} DONE",
                                        color = if (done == items.size && items.isNotEmpty()) IncomeGreen else TextSubtle,
                                        fontSize = 10.sp, letterSpacing = 1.5.sp,
                                        fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }

                            Spacer(Modifier.height(10.dp))
                            Box(Modifier.fillMaxWidth().height(1.dp).background(Brush.horizontalGradient(listOf(GoldTarnished.copy(0.18f), Color.Transparent))))
                            Spacer(Modifier.height(12.dp))

                            if (!isChecklist) {
                                BasicTextField(
                                    value = content,
                                    onValueChange = { content = it },
                                    textStyle = TextStyle(
                                        color = if (isRunicMode) accentColor.copy(0.9f) else TextParchment,
                                        fontSize = if (isRunicMode) 15.sp else 18.sp,
                                        fontFamily = if (isRunicMode) FontFamily.Monospace else CormorantFamily,
                                        fontWeight = FontWeight.Medium,
                                        lineHeight = 27.sp
                                    ),
                                    cursorBrush = SolidColor(MoltenGold),
                                    modifier = Modifier.fillMaxWidth().heightIn(min = 170.dp),
                                    visualTransformation = { text ->
                                        if (isRunicMode)
                                            TransformedText(androidx.compose.ui.text.AnnotatedString(RuneHelper.encrypt(text.text)), OffsetMapping.Identity)
                                        else
                                            TransformedText(text, OffsetMapping.Identity)
                                    },
                                    decorationBox = { inner ->
                                        if (content.isEmpty()) Text("Write your prophecy here...", color = TextMuted, fontSize = 18.sp, lineHeight = 27.sp)
                                        inner()
                                    }
                                )
                            } else {
                                if (items.isNotEmpty()) {
                                    NoteProgressBar(
                                        items.count { it.done }.toFloat() / items.size, accentColor
                                    )
                                    Spacer(Modifier.height(10.dp))
                                }
                                items.forEachIndexed { index, item ->
                                    ChecklistEditRow(
                                        item = item,
                                        accent = accentColor,
                                        onToggle = {
                                            items = items.toMutableList().also { it[index] = item.copy(done = !item.done) }
                                        },
                                        onText = { text ->
                                            items = items.toMutableList().also { it[index] = item.copy(text = text) }
                                        },
                                        onRemove = {
                                            items = items.toMutableList().also { it.removeAt(index) }
                                        }
                                    )
                                }
                                Row(
                                    Modifier.fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .clickable { items = items + CheckItem("") }
                                        .padding(vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Default.Add, null, tint = accentColor, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        "ADD STEP", color = accentColor, fontSize = 11.sp,
                                        fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold, letterSpacing = 2.sp
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(6.dp))
                        if (!isChecklist) {
                            val words = remember(content) { content.split(Regex("\\s+")).count { it.isNotBlank() } }
                            Text(
                                "$words words · ${content.length} characters",
                                color = TextMuted, fontSize = 10.sp, letterSpacing = 1.sp,
                                fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(start = 4.dp)
                            )
                        }

                        Spacer(Modifier.height(18.dp))

                        // ── Sigil ────────────────────────────────────────────
                        ForgeSectionLabel("SIGIL", currentSigil.color)
                        Spacer(Modifier.height(8.dp))
                        PremiumSigilSelector(selectedSigil) { selectedSigil = it }

                        Spacer(Modifier.height(18.dp))

                        // ── Colour ───────────────────────────────────────────
                        ForgeSectionLabel("COLOR", accentColor)
                        Spacer(Modifier.height(8.dp))
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                            noteColorChoices.forEach { choice ->
                                val swatch = parseNoteColor(choice)
                                val selected = colorHex == choice
                                Box(
                                    Modifier.padding(end = 10.dp).size(34.dp)
                                        .pressable(pressScale = 0.88f, onClick = { colorHex = choice })
                                        .clip(CircleShape)
                                        .background(swatch?.copy(0.85f) ?: ObsidianGlassTop)
                                        .border(
                                            width = if (selected) 2.dp else 1.dp,
                                            color = if (selected) GoldIce else GoldTarnished.copy(0.18f),
                                            shape = CircleShape
                                        ),
                                    Alignment.Center
                                ) {
                                    if (swatch == null) {
                                        Text("⌀", color = if (selected) GoldIce else TextMuted, fontSize = 14.sp)
                                    } else if (selected) {
                                        Text("✓", color = TextParchment, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }

                        Spacer(Modifier.height(18.dp))

                        // ── Folder ───────────────────────────────────────────
                        ForgeSectionLabel("FOLDER", GoldTarnished)
                        Spacer(Modifier.height(8.dp))
                        val folderInteraction = remember { MutableInteractionSource() }
                        val folderFocused by folderInteraction.collectIsFocusedAsState()
                        val folderEdge by animateColorAsState(
                            if (folderFocused) GoldTarnished.copy(0.7f) else GoldTarnished.copy(0.12f),
                            SentinelMotion.default(), label = "folderEdge"
                        )
                        Row(
                            Modifier.fillMaxWidth().height(48.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(ForgeGlass)
                                .border(1.dp, folderEdge, RoundedCornerShape(12.dp))
                                .padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("▸", color = GoldTarnished.copy(0.7f), fontSize = 15.sp)
                            Spacer(Modifier.width(9.dp))
                            BasicTextField(
                                value = folderText,
                                onValueChange = { folderText = it },
                                singleLine = true,
                                textStyle = TextStyle(
                                    color = TextParchment,
                                    fontSize = 17.sp,
                                    fontFamily = CormorantFamily,
                                    fontWeight = FontWeight.SemiBold
                                ),
                                cursorBrush = SolidColor(MoltenGold),
                                interactionSource = folderInteraction,
                                modifier = Modifier.weight(1f),
                                decorationBox = { inner ->
                                    if (folderText.isEmpty()) Text("No folder — type or pick one", color = TextMuted, fontSize = 16.sp)
                                    inner()
                                }
                            )
                            if (folderText.isNotEmpty()) {
                                Icon(
                                    Icons.Default.Close, null, tint = TextSubtle,
                                    modifier = Modifier.size(16.dp).clickable { folderText = "" }
                                )
                            }
                        }
                        // Existing folders as one-tap chips — picking beats spelling,
                        // and a typo here would quietly start a second folder. Records
                        // come first so an empty (note-less) tome is still offered.
                        val folderRecords by vViewModel.allFolders.collectAsState()
                        val knownFolders = remember(allNotes, folderRecords) {
                            (folderRecords.map { it.name } + allNotes.mapNotNull { it.folderName() })
                                .distinctBy { it.lowercase() }
                                .sortedWith(String.CASE_INSENSITIVE_ORDER)
                        }
                        val folderSuggestions = remember(folderText, knownFolders) {
                            knownFolders.filter {
                                !it.equals(folderText.trim(), true) &&
                                    (folderText.isBlank() || it.contains(folderText.trim(), true))
                            }.take(6)
                        }
                        if (folderSuggestions.isNotEmpty()) {
                            Spacer(Modifier.height(8.dp))
                            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
                                folderSuggestions.forEach { name ->
                                    Box(
                                        Modifier.padding(end = 6.dp)
                                            .pressable(pressScale = 0.92f, onClick = { folderText = name })
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(GoldTarnished.copy(0.08f))
                                            .border(1.dp, GoldTarnished.copy(0.25f), RoundedCornerShape(8.dp))
                                            .padding(horizontal = 11.dp, vertical = 5.dp)
                                    ) {
                                        Text(name, color = GoldTarnished, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                    }
                                }
                            }
                        }

                        Spacer(Modifier.height(24.dp))
                    }

                    // ── Seal button ──────────────────────────────────────────
                    val btnInteraction = remember { MutableInteractionSource() }
                    val isBtnPressed by btnInteraction.collectIsPressedAsState()
                    val btnScale by animateFloatAsState(if (isBtnPressed) 0.96f else 1f, spring(0.6f, 3000f), label = "")
                    val canSeal = title.isNotBlank() && titleClash == null

                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(56.dp)
                            .graphicsLayer { scaleX = btnScale; scaleY = btnScale }
                            .clip(RoundedCornerShape(16.dp))
                            .background(if (canSeal) GoldInscription else ForgeGlass)
                            .drawBehind {
                                if (canSeal) {
                                    drawLine(
                                        Brush.horizontalGradient(listOf(Color.Transparent, GoldIce.copy(0.45f), Color.Transparent)),
                                        Offset(0f, 1.dp.toPx()), Offset(size.width, 1.dp.toPx()), 1.dp.toPx()
                                    )
                                }
                            }
                            .then(
                                if (canSeal) Modifier
                                else Modifier.border(1.dp, GoldTarnished.copy(0.12f), RoundedCornerShape(16.dp))
                            )
                            .clickable(btnInteraction, null, enabled = canSeal) { seal() },
                        Alignment.Center
                    ) {
                        Text(
                            if (isEdit) "UPDATE PROPHECY" else "SEAL PROPHECY",
                            color = if (canSeal) BackgroundVoid else TextMuted,
                            fontFamily = CinzelFamily,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 2.sp
                        )
                    }

                    Spacer(Modifier.height(28.dp))
                }
            }

            // ── SEALING OVERLAY ──────────────────────────────────────────────
            AnimatedVisibility(
                visible = isSealing,
                enter = fadeIn(tween(400)) + scaleIn(initialScale = 1.05f, animationSpec = tween(400))
            ) {
                // Ambient rings read the shared clock (and only while the overlay is
                // composed), and hold still under reduced motion.
                val reduce = rememberReduceMotion()
                val ringPhase = rememberClockPhase(2_000, frozen = reduce)
                val pulsePhase = rememberClockPhase(800, frozen = reduce, swing = true)
                Box(
                    Modifier.fillMaxSize()
                        .background(ObsidianVoid.copy(0.97f)),
                    Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {

                        Box(Modifier.size(260.dp), Alignment.Center) {
                            Canvas(Modifier.fillMaxSize()) {
                                val ringRotation = ringPhase.value * 360f
                                val sealPulse = 0.7f + 0.3f * pulsePhase.value
                                rotate(ringRotation) {
                                    drawCircle(
                                        Brush.sweepGradient(listOf(
                                            accentColor.copy(0f),
                                            accentColor.copy(0.8f * sealPulse),
                                            GoldBright.copy(0.5f * sealPulse),
                                            accentColor.copy(0f)
                                        )),
                                        radius = size.minDimension / 2f - 4.dp.toPx(),
                                        style = Stroke(2.dp.toPx())
                                    )
                                }
                                rotate(-ringRotation * 0.6f) {
                                    drawCircle(
                                        Brush.sweepGradient(listOf(
                                            Color.Transparent,
                                            GoldTarnished.copy(0.3f * sealPulse),
                                            Color.Transparent
                                        )),
                                        radius = size.minDimension / 2f - 16.dp.toPx(),
                                        style = Stroke(1.dp.toPx())
                                    )
                                }
                            }
                            LottieAnimation(
                                composition = composition,
                                progress = { lottieProgress },
                                modifier = Modifier.size(180.dp)
                            )
                        }

                        Spacer(Modifier.height(12.dp))

                        Text(
                            activeRune,
                            color = accentColor.copy(0.7f),
                            fontSize = 42.sp,
                            fontWeight = FontWeight.ExtraBold,
                            fontFamily = CinzelFamily,
                            modifier = Modifier.graphicsLayer { alpha = 0.7f + 0.3f * pulsePhase.value }
                        )

                        Spacer(Modifier.height(20.dp))

                        Text(
                            "ETCHING INTO ARCHIVE...",
                            style = TextStyle(brush = GoldInscription),
                            fontSize = 13.sp,
                            fontFamily = CinzelFamily,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 4.sp
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            title.uppercase().take(28),
                            color = TextSubtle,
                            fontSize = 11.sp,
                            fontFamily = CinzelFamily,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 2.sp
                        )
                    }
                }
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
//  Forge widgets
// ─────────────────────────────────────────────────────────────────────────────

/** Obsidian Court black glass for every forge surface. */
private val ForgeGlass = Brush.linearGradient(listOf(ObsidianGlassTop, ObsidianGlassBottom))

/** Engraved section label: Cinzel caps and a hairline fading out across the row. */
@Composable
private fun ForgeSectionLabel(text: String, tint: Color) {
    Row(Modifier.fillMaxWidth().padding(start = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text,
            color = tint.copy(0.85f),
            fontSize = 11.sp,
            fontFamily = CinzelFamily,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 3.sp
        )
        Spacer(Modifier.width(10.dp))
        Box(
            Modifier.weight(1f).height(1.dp)
                .background(Brush.horizontalGradient(listOf(tint.copy(0.25f), Color.Transparent)))
        )
    }
}

@Composable
private fun ForgeToggleIcon(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    active: Boolean,
    tint: Color,
    onClick: () -> Unit
) {
    Box(
        Modifier.size(40.dp)
            .pressable(pressScale = 0.88f, onClick = onClick)
            .clip(RoundedCornerShape(11.dp))
            .background(ForgeGlass)
            .background(if (active) tint.copy(0.16f) else Color.Transparent)
            .border(1.dp, if (active) tint.copy(0.5f) else GoldTarnished.copy(0.14f), RoundedCornerShape(11.dp)),
        Alignment.Center
    ) {
        Icon(icon, null, tint = if (active) tint else TextMuted, modifier = Modifier.size(17.dp))
    }
}

@Composable
private fun ModeSegment(label: String, selected: Boolean, accent: Color, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val bg by animateColorAsState(
        if (selected) accent.copy(0.18f) else Color.Transparent, SentinelMotion.default(), label = "bg"
    )
    val fg by animateColorAsState(
        if (selected) accent else TextMuted, SentinelMotion.default(), label = "fg"
    )
    Box(
        modifier
            .fillMaxHeight()
            .pressable(pressScale = 0.95f, onClick = onClick)
            .clip(RoundedCornerShape(9.dp))
            .background(bg),
        Alignment.Center
    ) {
        Text(
            label,
            color = fg,
            fontSize = 11.sp,
            fontFamily = CinzelFamily,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 1.5.sp
        )
    }
}

@Composable
private fun ChecklistEditRow(
    item: CheckItem,
    accent: Color,
    onToggle: () -> Unit,
    onText: (String) -> Unit,
    onRemove: () -> Unit
) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // The one checkbox — springs its fill and ticks on the same frame.
        SentinelCheckbox(checked = item.done, accent = accent, size = 24.dp, onToggle = onToggle)
        Spacer(Modifier.width(12.dp))
        BasicTextField(
            value = item.text,
            onValueChange = onText,
            textStyle = TextStyle(
                color = if (item.done) TextMuted else TextParchment,
                fontSize = 17.sp,
                fontFamily = CormorantFamily,
                fontWeight = FontWeight.SemiBold,
                textDecoration = if (item.done) TextDecoration.LineThrough else null
            ),
            cursorBrush = SolidColor(MoltenGold),
            modifier = Modifier.weight(1f),
            decorationBox = { inner ->
                if (item.text.isEmpty()) Text("Step…", color = TextMuted, fontSize = 17.sp)
                inner()
            }
        )
        Spacer(Modifier.width(8.dp))
        Icon(
            Icons.Default.Close, null, tint = TextMuted,
            modifier = Modifier.size(16.dp).clickable { onRemove() }
        )
    }
}

// ─────────────────────────────────────────────────────────────────────────────
//  PREMIUM SIGIL SELECTOR
// ─────────────────────────────────────────────────────────────────────────────

@Composable
fun PremiumSigilSelector(current: String, onSelect: (String) -> Unit) {
    // Two rows of 3
    val rows = sigilDefs.chunked(3)

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rows.forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { sigil ->
                    val isSelected = current == sigil.name
                    val scale by animateFloatAsState(
                        if (isSelected) 1.04f else 1f, spring(0.5f, 2500f), label = ""
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(46.dp)
                            .graphicsLayer { scaleX = scale; scaleY = scale }
                            .clip(RoundedCornerShape(12.dp))
                            .background(ForgeGlass)
                            .background(if (isSelected) sigil.color.copy(0.14f) else Color.Transparent)
                            .border(
                                width = if (isSelected) 1.5.dp else 1.dp,
                                color = if (isSelected) sigil.color.copy(0.6f) else GoldTarnished.copy(0.12f),
                                shape = RoundedCornerShape(12.dp)
                            )
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) { onSelect(sigil.name) },
                        Alignment.Center
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text(sigil.glyph, color = if (isSelected) sigil.color else TextMuted, fontSize = 16.sp, fontFamily = CinzelFamily)
                            Text(
                                sigil.name,
                                color = if (isSelected) sigil.color else TextSubtle,
                                fontSize = 9.sp,
                                fontFamily = CinzelFamily,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                                letterSpacing = 1.sp,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}
