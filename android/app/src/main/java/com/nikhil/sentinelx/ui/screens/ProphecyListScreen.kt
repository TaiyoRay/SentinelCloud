package com.nikhil.sentinelx.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.lazy.staggeredgrid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nikhil.sentinelx.data.*
import com.nikhil.sentinelx.ui.components.*
import com.nikhil.sentinelx.ui.theme.*
import com.nikhil.sentinelx.viewmodel.VaultViewModel
import java.text.SimpleDateFormat
import java.util.*

private fun sigilColor(sigil: String) = sigilDefs.firstOrNull { it.name == sigil }?.color ?: GoldTarnished

/** Obsidian Court black glass — every surface on this screen sits on it. */
private val NoteGlass = Brush.linearGradient(listOf(ObsidianGlassTop, ObsidianGlassBottom))

/** How note lists are ordered. Cycled by the sort chip; pinned always float first. */
private val sortModes = listOf("RECENT", "TITLE", "SIGIL")

/** One tome as the screen sees it. The tree, the counts and the seals are worked out there. */
private typealias FolderView = FolderNode

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ProphecyListScreen(
    vViewModel: VaultViewModel = viewModel(),
    onAddClick: () -> Unit,
    onOpenNote: (ProphecyEntity) -> Unit,
    onBiometricPrompt: (onSuccess: () -> Unit) -> Unit,
    onTransferImport: () -> Unit = {},
    onTransferExport: () -> Unit = {}
) {
    val prophecies by vViewModel.allProphecies.collectAsState()
    val folderRecords by vViewModel.allFolders.collectAsState()
    val unlockedFolders = vViewModel.unlockedFolders
    val haptic = LocalHapticFeedback.current

    var query by rememberSaveable { mutableStateOf("") }
    var showArchive by rememberSaveable { mutableStateOf(false) }
    var sortIndex by rememberSaveable { mutableStateOf(0) }
    var openFolderKey by rememberSaveable { mutableStateOf<String?>(null) }
    var selection by remember { mutableStateOf(setOf<Int>()) }

    var passcodeAsk by remember { mutableStateOf<FolderView?>(null) }
    var lockDialogFor by remember { mutableStateOf<FolderView?>(null) }
    var settingsFor by remember { mutableStateOf<FolderView?>(null) }
    var showNewFolder by remember { mutableStateOf(false) }
    var showMovePicker by remember { mutableStateOf(false) }
    var deleteNotesAsk by remember { mutableStateOf<Set<Int>?>(null) }

    // ── Derived folder + note structure ────────────────────────────────────────
    val folderViews = remember(prophecies, folderRecords, unlockedFolders) {
        FolderTree.build(folderRecords, prophecies.filter { !it.isArchived }, unlockedFolders)
    }
    val sealedKeys = remember(folderRecords, unlockedFolders) {
        FolderTree.closedKeys(folderRecords, unlockedFolders)
    }
    val openFolder = folderViews.firstOrNull { it.key == openFolderKey && !it.sealed && !it.hidden }
    // The tomes on show: those at the top, or those directly inside the open one.
    val shelf = folderViews.filter { it.parentKey == openFolder?.key }

    // A folder that vanished (deleted, renamed elsewhere, emptied implicit) or re-sealed
    // closes, back to the nearest one around it that is still open.
    LaunchedEffect(folderViews.map { Triple(it.key, it.sealed, it.hidden) }) {
        val open = folderViews.filter { !it.sealed && !it.hidden }.map { it.key }.toSet()
        while (openFolderKey != null && openFolderKey !in open) openFolderKey = FolderTree.parent(openFolderKey)
    }
    // Changing view drops any half-made selection — its notes may no longer be visible.
    LaunchedEffect(openFolderKey, showArchive) { selection = setOf() }

    fun sort(list: List<ProphecyEntity>): List<ProphecyEntity> = when (sortModes[sortIndex]) {
        "TITLE" -> list.sortedBy { it.title.lowercase() }
        "SIGIL" -> list.sortedWith(compareBy({ it.sigil }, { -it.timestamp }))
        else -> list.sortedByDescending { it.timestamp }
    }

    val active = remember(prophecies) { prophecies.filter { !it.isArchived } }
    val archived = remember(prophecies) { prophecies.filter { it.isArchived } }

    // The one visibility rule: what is behind a seal appears nowhere — not in search,
    // not in the Crypt, not as pinned — until the folder is opened. A seal on a tome
    // covers the tomes inside it, which is why this asks gate() and nothing simpler.
    val visibleActive = remember(active, sealedKeys) { active.filter { FolderTree.gate(it.folder, sealedKeys) == null } }
    val visibleArchived = remember(archived, sealedKeys) { archived.filter { FolderTree.gate(it.folder, sealedKeys) == null } }

    val searching = query.isNotBlank()

    // What the grid shows, per view.
    val pinnedNotes: List<ProphecyEntity>
    val plainNotes: List<ProphecyEntity>
    when {
        showArchive -> {
            pinnedNotes = emptyList()
            plainNotes = sort(visibleArchived.filter { it.matchesQuery(query) })
        }
        openFolder != null -> {
            // A search in here reaches into the tomes inside; browsing shows only its own.
            val members = visibleActive.filter {
                (folderKey(it.folder) == openFolder.key ||
                    (searching && FolderTree.isInside(it.folder, openFolder.name))) && it.matchesQuery(query)
            }
            val split = sort(members).partition { it.isPinned }
            pinnedNotes = split.first
            plainNotes = split.second
        }
        searching -> {
            pinnedNotes = emptyList()
            plainNotes = sort(visibleActive.filter { it.matchesQuery(query) })
        }
        else -> {
            // Home: pinned float up from any (unsealed) folder; the rest of the grid
            // is only the unfiled notes — filed ones live behind their folder tile.
            pinnedNotes = sort(visibleActive.filter { it.isPinned })
            plainNotes = sort(visibleActive.filter { !it.isPinned && it.folderName() == null })
        }
    }

    // Sealed folders whose hidden notes match the current view — shown as one
    // aggregate row each, so the seal hides the contents without lying about them.
    val sealedMatches = remember(folderViews, prophecies, query, showArchive, openFolderKey) {
        if (!searching && !showArchive) emptyList()
        else {
            // Counted against the outermost seal: a tome inside it is not even named.
            val hidden = prophecies.filter {
                it.isArchived == showArchive && it.matchesQuery(query) &&
                    (openFolder == null || FolderTree.isInside(it.folder, openFolder.name))
            }.mapNotNull { FolderTree.gate(it.folder, sealedKeys) }.groupingBy { it }.eachCount()
            folderViews.mapNotNull { view -> hidden[view.key]?.let { view to it } }
        }
    }

    fun unseal(view: FolderView, then: () -> Unit) {
        val record = view.record
        if (record != null && record.hasPasscode()) {
            passcodeAsk = view
        } else {
            onBiometricPrompt {
                vViewModel.markFolderUnlocked(view.name)
                then()
            }
        }
    }

    fun openFolderView(view: FolderView) {
        if (view.sealed) unseal(view) { openFolderKey = view.key; showArchive = false }
        else { openFolderKey = view.key; showArchive = false }
    }

    fun toggleSelect(note: ProphecyEntity) {
        selection = if (note.id in selection) selection - note.id else selection + note.id
    }

    BackHandler(enabled = selection.isNotEmpty() || openFolderKey != null || showArchive) {
        when {
            selection.isNotEmpty() -> selection = setOf()
            // Up one level, not all the way out.
            openFolderKey != null -> openFolderKey = FolderTree.parent(openFolderKey)
            else -> showArchive = false
        }
    }

    val scrollAware = rememberScrollAware()

    SentinelBackground {
        Box(Modifier.fillMaxSize().nestedScroll(scrollAware.connection)) {
            Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
                Spacer(Modifier.height(56.dp))

                // ── Header / selection bar ─────────────────────────────────
                // The three header states cross-slide into each other: entering
                // selection mode drops the bar in from above; leaving lifts it out.
                val headerState = when {
                    selection.isNotEmpty() -> 2
                    openFolder != null -> 1
                    else -> 0
                }
                AnimatedContent(
                    targetState = headerState,
                    transitionSpec = {
                        (slideInVertically(SentinelMotion.default()) { -it / 2 } + fadeIn(SentinelMotion.default<Float>()))
                            .togetherWith(
                                slideOutVertically(SentinelMotion.default()) { -it / 2 } + fadeOut(SentinelMotion.default<Float>())
                            )
                    },
                    label = "header"
                ) { state ->
                    when (state) {
                        2 -> SelectionBar(
                            count = selection.size,
                            inArchive = showArchive,
                            allPinned = selection.all { id -> prophecies.firstOrNull { it.id == id }?.isPinned == true },
                            onClose = { selection = setOf() },
                            onPin = { pin ->
                                vViewModel.bulkPin(selection, pin); selection = setOf()
                            },
                            onArchive = {
                                if (showArchive) vViewModel.bulkUnarchive(selection)
                                else vViewModel.bulkArchive(selection)
                                selection = setOf()
                            },
                            onMove = { showMovePicker = true },
                            onDelete = { deleteNotesAsk = selection }
                        )
                        1 -> openFolder?.let { folder ->
                            FolderHeaderBar(
                                folder = folder,
                                onBack = { openFolderKey = folder.parentKey },
                                onLock = { lockDialogFor = folder },
                                onSettings = { settingsFor = folder }
                            )
                        }
                        else -> Row(
                            Modifier.fillMaxWidth().staggeredEntrance(0),
                            Arrangement.SpaceBetween, Alignment.Bottom
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    if (showArchive) "THE CRYPT" else "PROPHECIES",
                                    style = TextStyle(brush = GoldInscription),
                                    fontSize = 30.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontFamily = CinzelFamily,
                                    letterSpacing = 2.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    if (showArchive) "${archived.size} INSCRIPTIONS AT REST"
                                    else "${active.size} INSCRIPTIONS · ${folderViews.count { !it.hidden }} TOMES",
                                    color = if (showArchive) PurpleMystic.copy(0.8f) else TextSubtle,
                                    fontSize = 10.sp,
                                    fontFamily = CinzelFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    letterSpacing = 2.5.sp
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                VaultTransferButton(VaultSection.NOTES, vViewModel, onTransferImport, onTransferExport)
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    if (showArchive) "ᛟ" else "ᛗ",
                                    color = GoldTarnished.copy(0.09f),
                                    fontSize = 44.sp,
                                    fontFamily = CinzelFamily
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(16.dp))

                // ── Search ─────────────────────────────────────────────────
                // Black glass; the hairline warms to gold while it has focus or a query.
                val searchInteraction = remember { MutableInteractionSource() }
                val searchFocused by searchInteraction.collectIsFocusedAsState()
                val searchLive = searching || searchFocused
                val searchEdge by animateColorAsState(
                    if (searchLive) GoldTarnished.copy(0.6f) else GoldTarnished.copy(0.12f),
                    SentinelMotion.default(), label = "searchEdge"
                )
                Row(
                    Modifier.fillMaxWidth().height(48.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(NoteGlass)
                        .border(1.dp, searchEdge, RoundedCornerShape(14.dp))
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.Search, null, tint = if (searchLive) MoltenGold else TextMuted, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(10.dp))
                    BasicTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        textStyle = TextStyle(
                            color = TextParchment,
                            fontSize = 17.sp,
                            fontFamily = CormorantFamily,
                            fontWeight = FontWeight.SemiBold
                        ),
                        cursorBrush = SolidColor(MoltenGold),
                        interactionSource = searchInteraction,
                        modifier = Modifier.weight(1f),
                        decorationBox = { inner ->
                            if (query.isEmpty()) Text(
                                if (openFolder != null) "Search this tome…" else "Search everywhere…",
                                color = TextMuted, fontSize = 16.sp, fontFamily = CormorantFamily
                            )
                            inner()
                        }
                    )
                    if (query.isNotEmpty()) {
                        Icon(
                            Icons.Default.Close, null, tint = TextSubtle,
                            modifier = Modifier.size(16.dp).clickable { query = "" }
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))

                // ── Crypt + sort row ───────────────────────────────────────
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    if (openFolder == null) {
                        SmallChip(
                            label = if (archived.isEmpty()) "⚰ CRYPT" else "⚰ CRYPT · ${archived.size}",
                            selected = showArchive,
                            tint = PurpleMystic
                        ) { showArchive = !showArchive }
                    } else {
                        SmallChip("＋ SUB-TOME", selected = false, tint = GoldTarnished) { showNewFolder = true }
                    }
                    Spacer(Modifier.weight(1f))
                    SortChip(sortModes[sortIndex]) { sortIndex = (sortIndex + 1) % sortModes.size }
                }

                Spacer(Modifier.height(14.dp))

                // ── Grid ───────────────────────────────────────────────────
                val showFolders = !showArchive && !searching && (openFolder == null || shelf.isNotEmpty())
                if (pinnedNotes.isEmpty() && plainNotes.isEmpty() && sealedMatches.isEmpty() &&
                    !(showFolders && folderViews.isNotEmpty())
                ) {
                    EmptyProphecies(
                        inFolder = openFolder != null,
                        archive = showArchive,
                        hasAny = if (showArchive) archived.isNotEmpty() else active.isNotEmpty(),
                        searching = searching
                    )
                } else {
                    LazyVerticalStaggeredGrid(
                        columns = StaggeredGridCells.Fixed(2),
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = 110.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalItemSpacing = 10.dp
                    ) {
                        // Every item carries animateItem(): pinning, filing, archiving
                        // and searching physically reflow the grid — cards spring to
                        // their new places instead of teleporting.
                        if (showFolders) {
                            item(key = "folders-label", span = StaggeredGridItemSpan.FullLine) {
                                SectionTag(if (openFolder == null) "TOMES" else "SUB-TOMES", GoldTarnished, Modifier.animateItem())
                            }
                            itemsIndexed(shelf, key = { _, it -> "folder:${it.key}" }) { index, view ->
                                FolderTile(
                                    view = view,
                                    index = index,
                                    modifier = Modifier
                                        .animateItem(placementSpec = SentinelMotion.default())
                                        .staggeredEntrance(1),
                                    onClick = { if (selection.isEmpty()) openFolderView(view) },
                                    onLongClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        if (view.sealed) unseal(view) { settingsFor = view }
                                        else settingsFor = view
                                    }
                                )
                            }
                            // Inside a tome the "＋ SUB-TOME" chip above does this job.
                            if (openFolder == null) item(key = "folder-new") {
                                NewFolderTile(
                                    Modifier
                                        .animateItem(placementSpec = SentinelMotion.default())
                                        .staggeredEntrance(1)
                                ) { showNewFolder = true }
                            }
                        }

                        sealedMatches.forEach { (view, hidden) ->
                            item(key = "sealed:${view.key}", span = StaggeredGridItemSpan.FullLine) {
                                SealedMatchesRow(view, hidden, Modifier.animateItem()) {
                                    unseal(view) { /* recompose reveals them in place */ }
                                }
                            }
                        }

                        if (pinnedNotes.isNotEmpty()) {
                            item(key = "pinned-label", span = StaggeredGridItemSpan.FullLine) {
                                SectionTag("ᛘ PINNED", GoldBright, Modifier.animateItem())
                            }
                            items(pinnedNotes, key = { it.id }) { prophecy ->
                                PremiumProphecyCard(
                                    prophecy = prophecy,
                                    showFolder = openFolder?.key != folderKey(prophecy.folder),
                                    selected = if (selection.isEmpty()) null else prophecy.id in selection,
                                    modifier = Modifier
                                        .animateItem(placementSpec = SentinelMotion.default())
                                        .staggeredEntrance(2),
                                    onClick = {
                                        if (selection.isEmpty()) onOpenNote(prophecy) else toggleSelect(prophecy)
                                    },
                                    onLongClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        toggleSelect(prophecy)
                                    }
                                )
                            }
                        }
                        if (plainNotes.isNotEmpty()) {
                            if (showFolders || pinnedNotes.isNotEmpty()) {
                                item(key = "notes-label", span = StaggeredGridItemSpan.FullLine) {
                                    SectionTag(
                                        when {
                                            showArchive -> "AT REST"
                                            openFolder != null && pinnedNotes.isNotEmpty() -> "OTHERS"
                                            openFolder != null -> "INSCRIPTIONS"
                                            searching -> "MATCHES"
                                            else -> "LOOSE PAGES"
                                        },
                                        TextSubtle,
                                        Modifier.animateItem()
                                    )
                                }
                            }
                            items(plainNotes, key = { it.id }) { prophecy ->
                                PremiumProphecyCard(
                                    prophecy = prophecy,
                                    showFolder = openFolder?.key != folderKey(prophecy.folder),
                                    selected = if (selection.isEmpty()) null else prophecy.id in selection,
                                    modifier = Modifier
                                        .animateItem(placementSpec = SentinelMotion.default())
                                        .staggeredEntrance(3),
                                    onClick = {
                                        if (selection.isEmpty()) onOpenNote(prophecy) else toggleSelect(prophecy)
                                    },
                                    onLongClick = {
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                        toggleSelect(prophecy)
                                    }
                                )
                            }
                        }
                    }
                }
            }

            // ── FAB ────────────────────────────────────────────────────────
            Box(Modifier.align(Alignment.BottomEnd).padding(24.dp)) {
                AnimatedVisibility(
                    visible = !showArchive && scrollAware.visible,
                    enter = scaleIn(SentinelMotion.arrive(), initialScale = 0.5f) + fadeIn(SentinelMotion.default()),
                    exit = scaleOut(SentinelMotion.default(), targetScale = 0.5f) + fadeOut(SentinelMotion.default())
                ) {
                    PremiumFab(Icons.Default.Add) {
                        vViewModel.selectProphecy(null)
                        // A note forged inside a tome belongs to it.
                        vViewModel.prefillNoteFolder = openFolder?.name
                        onAddClick()
                    }
                }
            }

            // ── Dialogs ────────────────────────────────────────────────────
            passcodeAsk?.let { view ->
                PasscodeDialog(
                    folder = view,
                    onUnsealed = {
                        vViewModel.markFolderUnlocked(view.name)
                        passcodeAsk = null
                        openFolderKey = view.key
                        showArchive = false
                    },
                    onBiometric = {
                        passcodeAsk = null
                        onBiometricPrompt {
                            vViewModel.markFolderUnlocked(view.name)
                            openFolderKey = view.key
                            showArchive = false
                        }
                    },
                    onDismiss = { passcodeAsk = null }
                )
            }

            lockDialogFor?.let { view ->
                FolderLockDialog(
                    folder = view,
                    onApply = { locked, passcode ->
                        vViewModel.setFolderLock(view.entity(), locked, passcode)
                        if (locked) vViewModel.markFolderUnlocked(view.name)
                        lockDialogFor = null
                    },
                    onDismiss = { lockDialogFor = null }
                )
            }

            // A tome can go into any that is open to you, except itself and its own inside.
            val homes = folderViews.filter { !it.sealed && !it.hidden }

            settingsFor?.let { view ->
                FolderSettingsDialog(
                    folder = view,
                    homes = homes.filter { it.key != view.key && !FolderTree.isInside(it.name, view.name) },
                    takenKeys = folderViews.map { it.key }.toSet() - view.key,
                    onApply = { newName, glyph, colorHex ->
                        val styled = view.entity().copy(glyph = glyph, colorHex = colorHex)
                        if (newName != view.name && newName.isNotBlank()) {
                            vViewModel.renameFolder(styled, newName)
                            if (openFolderKey == view.key) openFolderKey = folderKey(newName)
                        } else {
                            vViewModel.saveFolder(styled)
                        }
                        settingsFor = null
                    },
                    onDelete = {
                        vViewModel.deleteFolder(view.entity())
                        if (openFolderKey == view.key) openFolderKey = view.parentKey
                        settingsFor = null
                    },
                    onDismiss = { settingsFor = null }
                )
            }

            if (showNewFolder) {
                NewFolderDialog(
                    homes = homes,
                    startIn = openFolder?.name,
                    takenKeys = folderViews.map { it.key }.toSet(),
                    onCreate = { name, glyph, colorHex ->
                        vViewModel.saveFolder(FolderEntity(name = name, glyph = glyph, colorHex = colorHex))
                        showNewFolder = false
                    },
                    onDismiss = { showNewFolder = false }
                )
            }

            if (showMovePicker) {
                MovePickerDialog(
                    folders = folderViews.filter { !it.hidden },
                    inside = openFolder,
                    count = selection.size,
                    onPick = { folderName ->
                        vViewModel.bulkMoveToFolder(selection, folderName)
                        selection = setOf()
                        showMovePicker = false
                    },
                    onDismiss = { showMovePicker = false }
                )
            }

            deleteNotesAsk?.let { ids ->
                SentinelConfirmDelete(
                    itemName = if (ids.size == 1)
                        prophecies.firstOrNull { it.id == ids.first() }?.title ?: "prophecy"
                    else "${ids.size} prophecies",
                    onConfirm = {
                        vViewModel.bulkDelete(ids)
                        selection = setOf()
                        deleteNotesAsk = null
                    },
                    onDismiss = { deleteNotesAsk = null }
                )
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
//  Bars
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun SelectionBar(
    count: Int,
    inArchive: Boolean,
    allPinned: Boolean,
    onClose: () -> Unit,
    onPin: (Boolean) -> Unit,
    onArchive: () -> Unit,
    onMove: () -> Unit,
    onDelete: () -> Unit
) {
    // Selection is the screen's active state: gold wash, a gold rail, and the one
    // molten edge on the header — the bar reads as "something is held".
    Row(
        Modifier.fillMaxWidth().height(56.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(NoteGlass)
            .drawBehind {
                drawRect(GoldDim.copy(0.35f))
                val inset = 12.dp.toPx()
                drawRoundRect(
                    Brush.verticalGradient(listOf(MoltenGold, GoldDark), startY = inset, endY = size.height - inset),
                    topLeft = Offset(0f, inset),
                    size = Size(3.dp.toPx(), size.height - 2 * inset),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(2.dp.toPx())
                )
            }
            .moltenEdge(16.dp, rest = GoldTarnished.copy(0.3f))
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        BarIcon(Icons.Default.Close, TextSubtle, "cancel", onClose)
        Spacer(Modifier.width(8.dp))
        Text(
            "$count MARKED",
            style = TextStyle(brush = GoldInscription),
            fontSize = 14.sp, fontFamily = CinzelFamily, fontWeight = FontWeight.ExtraBold, letterSpacing = 2.sp,
            maxLines = 1,
            modifier = Modifier.weight(1f)
        )
        if (!inArchive) {
            BarIcon(
                if (allPinned) Icons.Default.PushPin else Icons.Outlined.PushPin,
                GoldBright, "pin"
            ) { onPin(!allPinned) }
            Spacer(Modifier.width(6.dp))
        }
        BarIcon(Icons.Default.DriveFileMove, GoldTarnished, "move", onMove)
        Spacer(Modifier.width(6.dp))
        BarIcon(
            if (inArchive) Icons.Default.Restore else Icons.Default.Inventory2,
            PurpleMystic, "archive", onArchive
        )
        Spacer(Modifier.width(6.dp))
        BarIcon(Icons.Default.Delete, ExpenseRed, "delete", onDelete)
    }
}

@Composable
private fun BarIcon(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tint: Color,
    description: String,
    onClick: () -> Unit
) {
    Box(
        Modifier.size(38.dp)
            .pressable(pressScale = 0.85f, onClick = onClick)
            .clip(RoundedCornerShape(11.dp))
            .background(NoteGlass)
            .background(tint.copy(0.10f))
            .border(1.dp, tint.copy(0.22f), RoundedCornerShape(11.dp)),
        Alignment.Center
    ) {
        Icon(icon, description, tint = tint, modifier = Modifier.size(17.dp))
    }
}

/** Back affordance for the header — black glass, gold hairline. */
@Composable
private fun GlassBackButton(onBack: () -> Unit) {
    Box(
        Modifier.size(42.dp)
            .pressable(pressScale = 0.9f, onClick = onBack)
            .clip(RoundedCornerShape(12.dp))
            .background(NoteGlass)
            .border(1.dp, GoldTarnished.copy(0.18f), RoundedCornerShape(12.dp)),
        Alignment.Center
    ) {
        Icon(Icons.Default.ArrowBack, null, tint = GoldTarnished, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun FolderHeaderBar(
    folder: FolderView,
    onBack: () -> Unit,
    onLock: () -> Unit,
    onSettings: () -> Unit
) {
    val accent = parseNoteColor(folder.colorHex) ?: GoldTarnished
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        GlassBackButton(onBack)
        Spacer(Modifier.width(12.dp))
        Box(
            Modifier.size(42.dp).clip(RoundedCornerShape(12.dp))
                .background(NoteGlass)
                .background(accent.copy(0.14f))
                .border(1.dp, accent.copy(0.4f), RoundedCornerShape(12.dp)),
            Alignment.Center
        ) {
            Text(folder.glyph, color = accent, fontSize = 19.sp, fontFamily = CinzelFamily)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            // Where this tome sits, so two called "Bills" can be told apart.
            folder.parent?.let {
                Text(
                    "$it ›", color = GoldTarnished.copy(0.75f), fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                folder.leaf.uppercase(),
                style = TextStyle(brush = GoldInscription),
                fontSize = 21.sp,
                fontWeight = FontWeight.ExtraBold,
                fontFamily = CinzelFamily,
                letterSpacing = 1.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                "${folder.count} INSCRIPTION${if (folder.count == 1) "" else "S"}" +
                    if (folder.locked) " · SEALED" else "",
                color = if (folder.locked) AmberWarn.copy(0.85f) else TextSubtle,
                fontSize = 10.sp,
                fontFamily = CinzelFamily,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 2.sp
            )
        }
        BarIcon(
            if (folder.locked) Icons.Default.Lock else Icons.Default.LockOpen,
            if (folder.locked) AmberWarn else TextMuted, "lock", onLock
        )
        Spacer(Modifier.width(6.dp))
        BarIcon(Icons.Default.Tune, GoldTarnished, "settings", onSettings)
    }
}

// ─────────────────────────────────────────────────────────────────────────────
//  Chips & labels
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun SmallChip(label: String, selected: Boolean, tint: Color, onClick: () -> Unit) {
    val wash by animateColorAsState(if (selected) tint.copy(0.16f) else Color.Transparent, SentinelMotion.default(), label = "bg")
    val edge by animateColorAsState(if (selected) tint.copy(0.5f) else GoldTarnished.copy(0.12f), SentinelMotion.default(), label = "edge")
    val fg by animateColorAsState(if (selected) tint else TextSubtle, SentinelMotion.default(), label = "fg")
    Box(
        Modifier
            .pressable(pressScale = 0.92f, onClick = onClick)
            .clip(RoundedCornerShape(10.dp))
            .background(NoteGlass)
            .background(wash)
            .border(1.dp, edge, RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp, vertical = 7.dp)
    ) {
        Text(
            label,
            color = fg,
            fontSize = 10.sp,
            fontFamily = CinzelFamily,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
            letterSpacing = 1.5.sp
        )
    }
}

@Composable
private fun SortChip(mode: String, onClick: () -> Unit) {
    Row(
        Modifier
            .pressable(pressScale = 0.92f, onClick = onClick)
            .clip(RoundedCornerShape(10.dp))
            .background(NoteGlass)
            .border(1.dp, CyanGlow.copy(0.22f), RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Default.SwapVert, null, tint = CyanGlow, modifier = Modifier.size(12.dp))
        Spacer(Modifier.width(5.dp))
        // The mode name rolls upward on each cycle — the chip visibly *cycles*.
        AnimatedContent(
            targetState = mode,
            transitionSpec = {
                (slideInVertically(SentinelMotion.default()) { it } + fadeIn(SentinelMotion.default<Float>()))
                    .togetherWith(slideOutVertically(SentinelMotion.default()) { -it } + fadeOut(SentinelMotion.default<Float>()))
            },
            label = "sortMode"
        ) { m ->
            Text(m, color = CyanGlow, fontSize = 10.sp, fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold, letterSpacing = 1.5.sp)
        }
    }
}

/** Engraved section label: Cinzel caps, then a hairline that fades out across the row. */
@Composable
private fun SectionTag(label: String, tint: Color, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().padding(top = 4.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            label,
            color = tint.copy(0.85f),
            fontSize = 11.sp,
            fontFamily = CinzelFamily,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 3.sp
        )
        Spacer(Modifier.width(10.dp))
        Box(
            Modifier.weight(1f).height(1.dp)
                .background(Brush.horizontalGradient(listOf(tint.copy(0.28f), Color.Transparent)))
        )
    }
}

@Composable
private fun EmptyProphecies(inFolder: Boolean, archive: Boolean, hasAny: Boolean, searching: Boolean) {
    Box(Modifier.fillMaxSize().padding(horizontal = 12.dp), Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                if (archive) "ᛟ" else "ᚦ",
                color = GoldDark.copy(0.35f),
                fontSize = 84.sp,
                fontFamily = CinzelFamily,
                modifier = Modifier.breathe()
            )
            Spacer(Modifier.height(14.dp))
            Text(
                when {
                    searching -> "NO MATCHES"
                    inFolder -> "THIS TOME IS EMPTY"
                    archive && !hasAny -> "THE CRYPT IS EMPTY"
                    archive -> "NO MATCHES"
                    !hasAny -> "NO INSCRIPTIONS"
                    else -> "NO MATCHES"
                },
                color = TextSubtle,
                fontSize = 14.sp,
                fontFamily = CinzelFamily,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 3.sp,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(6.dp))
            Text(
                when {
                    searching -> "Try different words"
                    inFolder -> "Forge one with + or mark notes and move them here"
                    archive && !hasAny -> "Archived prophecies rest here"
                    !hasAny -> "Seal your first prophecy"
                    else -> "Try a different search"
                },
                color = TextMuted, fontSize = 15.sp, textAlign = TextAlign.Center
            )
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
//  Folder tiles
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun FolderTile(
    view: FolderView,
    index: Int,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val accent = parseNoteColor(view.colorHex) ?: GoldTarnished
    val shape = RoundedCornerShape(18.dp)
    // Tomes are the featured surfaces here, so they carry the molten edge — but a
    // light lapping every tile on a long shelf is noise, not meaning. The first four
    // burn (with the FAB and the selection bar that keeps the screen at ~6 edges);
    // the rest keep a static hairline in the same rest colour.
    val molten = index < 4

    Box(
        modifier
            .pressable(pressScale = 0.95f, onLongClick = onLongClick, onClick = onClick)
            .tiltOnTouch(4f)
            .padding(top = 8.dp)
    ) {
        // Pages peeking out behind — this is a container, and it should look like one.
        Box(
            Modifier.matchParentSize().padding(horizontal = 14.dp)
                .offset(y = (-8).dp)
                .clip(RoundedCornerShape(16.dp))
                .background(ObsidianGlassBottom)
                .border(1.dp, accent.copy(0.14f), RoundedCornerShape(16.dp))
        )
        Box(
            Modifier.matchParentSize().padding(horizontal = 7.dp)
                .offset(y = (-4).dp)
                .clip(RoundedCornerShape(17.dp))
                .background(ObsidianGlassTop)
                .border(1.dp, accent.copy(0.2f), RoundedCornerShape(17.dp))
        )
        Box(
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(NoteGlass)
                .drawBehind {
                    // The tome's own colour, as light caught in the top corner.
                    drawRect(
                        Brush.radialGradient(
                            listOf(accent.copy(0.10f), Color.Transparent),
                            center = Offset(size.width, 0f),
                            radius = size.maxDimension
                        )
                    )
                }
                .then(
                    if (molten) Modifier.moltenEdge(18.dp, offset = (index * 0.17f) % 1f, rest = accent.copy(0.16f))
                    else Modifier.border(1.dp, accent.copy(0.16f), shape)
                )
        ) {
            // The tome's rune, engraved large and faint in the corner.
            Text(
                view.glyph,
                color = accent.copy(0.09f),
                fontSize = 54.sp,
                fontFamily = CinzelFamily,
                modifier = Modifier.align(Alignment.BottomEnd).offset(x = 4.dp, y = 12.dp)
            )
            Column(Modifier.fillMaxWidth().padding(14.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(38.dp).clip(RoundedCornerShape(11.dp))
                            .background(accent.copy(0.14f))
                            .border(1.dp, accent.copy(0.4f), RoundedCornerShape(11.dp)),
                        Alignment.Center
                    ) {
                        Text(view.glyph, color = accent, fontSize = 18.sp, fontFamily = CinzelFamily)
                    }
                    Spacer(Modifier.weight(1f))
                    if (view.children > 0 && !view.sealed) {
                        Icon(Icons.Default.Folder, null, tint = accent.copy(0.75f), modifier = Modifier.size(13.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(
                            "${view.children}", color = accent.copy(0.9f), fontSize = 11.sp,
                            fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold
                        )
                        if (view.locked) Spacer(Modifier.width(8.dp))
                    }
                    if (view.locked) {
                        Icon(
                            Icons.Default.Lock, null,
                            tint = if (view.sealed) AmberWarn else AmberWarn.copy(0.5f),
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    view.leaf,
                    color = GoldIce,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = CinzelFamily,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    if (view.sealed) "SEALED · ${view.count}"
                    else "${view.count} NOTE${if (view.count == 1) "" else "S"}",
                    color = if (view.sealed) AmberWarn.copy(0.85f) else TextSubtle,
                    fontSize = 10.sp,
                    fontFamily = CinzelFamily,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.5.sp
                )
            }
        }
    }
}

@Composable
private fun NewFolderTile(modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(
        modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .pressable(pressScale = 0.95f, onClick = onClick)
            .clip(RoundedCornerShape(18.dp))
            .background(NoteGlass)
            .border(1.dp, GoldTarnished.copy(0.2f), RoundedCornerShape(18.dp))
            .padding(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            Modifier.size(38.dp).clip(RoundedCornerShape(11.dp))
                .background(GoldTarnished.copy(0.08f))
                .border(1.dp, GoldTarnished.copy(0.3f), RoundedCornerShape(11.dp)),
            Alignment.Center
        ) {
            Icon(Icons.Default.CreateNewFolder, null, tint = GoldTarnished.copy(0.8f), modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.height(10.dp))
        Text(
            "NEW TOME",
            color = GoldTarnished.copy(0.85f),
            fontSize = 10.sp,
            fontFamily = CinzelFamily,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 2.sp
        )
    }
}

@Composable
private fun SealedMatchesRow(view: FolderView, hidden: Int, modifier: Modifier = Modifier, onUnseal: () -> Unit) {
    val accent = parseNoteColor(view.colorHex) ?: AmberWarn
    Row(
        modifier.fillMaxWidth()
            .pressable(onClick = onUnseal)
            .clip(RoundedCornerShape(14.dp))
            .background(NoteGlass)
            .background(AmberWarn.copy(0.05f))
            .border(1.dp, AmberWarn.copy(0.3f), RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Default.Lock, null, tint = AmberWarn, modifier = Modifier.size(15.dp))
        Spacer(Modifier.width(10.dp))
        Text(view.glyph, color = accent, fontSize = 16.sp, fontFamily = CinzelFamily)
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(
                view.name, color = TextParchment, fontSize = 14.sp,
                fontFamily = CinzelFamily, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            Text(
                "$hidden sealed match${if (hidden == 1) "" else "es"} — tap to unseal",
                color = TextSubtle, fontSize = 14.sp
            )
        }
        Icon(Icons.Default.ChevronRight, null, tint = AmberWarn.copy(0.6f), modifier = Modifier.size(16.dp))
    }
}

// ─────────────────────────────────────────────────────────────────────────────
//  Folder dialogs
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun DialogShell(
    title: String,
    tint: Color = GoldTarnished,
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth()
                .popIn()
                .clip(RoundedCornerShape(22.dp))
                .background(NoteGlass)
                .border(1.dp, Brush.linearGradient(listOf(tint.copy(0.4f), GoldDark.copy(0.1f))), RoundedCornerShape(22.dp))
                .padding(horizontal = 22.dp, vertical = 20.dp)
        ) {
            // Gold dialogs take the inscription; seal (amber) dialogs keep their warning hue.
            Text(
                title,
                style = if (tint == GoldTarnished) TextStyle(brush = GoldInscription) else TextStyle(color = tint),
                fontSize = 15.sp,
                fontFamily = CinzelFamily,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 2.sp
            )
            Spacer(Modifier.height(14.dp))
            content()
        }
    }
}

@Composable
private fun DialogField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    accent: Color = GoldTarnished,
    masked: Boolean = false
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val edge by animateColorAsState(
        if (focused) accent.copy(0.7f) else accent.copy(0.22f), SentinelMotion.default(), label = "fieldEdge"
    )
    Row(
        Modifier.fillMaxWidth().height(48.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (focused) ObsidianGlassTop else ObsidianGlassBottom)
            .border(1.dp, edge, RoundedCornerShape(12.dp))
            .padding(horizontal = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = TextStyle(
                color = TextParchment,
                fontSize = 17.sp,
                fontFamily = CormorantFamily,
                fontWeight = FontWeight.SemiBold
            ),
            cursorBrush = SolidColor(MoltenGold),
            visualTransformation = if (masked) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
            keyboardOptions = if (masked) KeyboardOptions(keyboardType = KeyboardType.Password) else KeyboardOptions.Default,
            interactionSource = interaction,
            modifier = Modifier.weight(1f),
            decorationBox = { inner ->
                if (value.isEmpty()) Text(placeholder, color = TextMuted, fontSize = 16.sp, fontFamily = CormorantFamily)
                inner()
            }
        )
    }
}

@Composable
private fun DialogActions(
    confirmLabel: String,
    confirmEnabled: Boolean = true,
    confirmTint: Color = GoldTarnished,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
        Text(
            "CANCEL", color = TextSubtle, fontSize = 11.sp, letterSpacing = 1.5.sp,
            fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.clickable { onDismiss() }.padding(10.dp)
        )
        Spacer(Modifier.width(6.dp))
        Box(
            Modifier
                .pressable(enabled = confirmEnabled, pressScale = 0.94f, onClick = onConfirm)
                .clip(RoundedCornerShape(11.dp))
                .background(
                    when {
                        !confirmEnabled -> NoteGlass
                        confirmTint == GoldTarnished -> GoldInscription
                        else -> Brush.verticalGradient(listOf(GoldBright, confirmTint))
                    }
                )
                .then(
                    if (confirmEnabled) Modifier
                    else Modifier.border(1.dp, GoldTarnished.copy(0.12f), RoundedCornerShape(11.dp))
                )
                .padding(horizontal = 18.dp, vertical = 10.dp)
        ) {
            Text(
                confirmLabel,
                color = if (confirmEnabled) BackgroundVoid else TextMuted,
                fontSize = 11.sp, fontFamily = CinzelFamily, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.5.sp
            )
        }
    }
}

@Composable
private fun GlyphRow(selected: String, accent: Color, onSelect: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
        NoteFolders.GLYPHS.forEach { glyph ->
            val on = glyph == selected
            Box(
                Modifier.padding(end = 8.dp).size(40.dp)
                    .pressable(pressScale = 0.9f, onClick = { onSelect(glyph) })
                    .clip(RoundedCornerShape(11.dp))
                    .background(NoteGlass)
                    .background(if (on) accent.copy(0.16f) else Color.Transparent)
                    .border(1.dp, if (on) accent.copy(0.55f) else GoldTarnished.copy(0.12f), RoundedCornerShape(11.dp)),
                Alignment.Center
            ) {
                Text(glyph, color = if (on) accent else TextMuted, fontSize = 18.sp, fontFamily = CinzelFamily)
            }
        }
    }
}

@Composable
private fun ColorRow(selected: String?, onSelect: (String?) -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())) {
        noteColorChoices.forEach { choice ->
            val swatch = parseNoteColor(choice)
            val on = selected == choice
            Box(
                Modifier.padding(end = 8.dp).size(32.dp)
                    .pressable(pressScale = 0.88f, onClick = { onSelect(choice) })
                    .clip(CircleShape)
                    .background(swatch?.copy(0.85f) ?: ObsidianGlassTop)
                    .border(if (on) 2.dp else 1.dp, if (on) GoldIce else GoldTarnished.copy(0.18f), CircleShape),
                Alignment.Center
            ) {
                if (swatch == null) Text("⌀", color = if (on) GoldIce else TextMuted, fontSize = 13.sp)
                else if (on) Text("✓", color = TextParchment, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

/** Which tome this one sits in — how a sub-tome is made, moved and brought back out. */
@Composable
private fun HomeRow(homes: List<FolderView>, selected: String?, onSelect: (String?) -> Unit) {
    if (homes.isEmpty()) return
    Text(
        "INSIDE", color = GoldTarnished.copy(0.85f), fontSize = 10.sp, letterSpacing = 1.5.sp,
        fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold
    )
    Spacer(Modifier.height(7.dp))
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        SmallChip("NONE", selected == null, GoldTarnished) { onSelect(null) }
        homes.forEach { home ->
            SmallChip(home.name, folderKey(selected) == home.key, GoldTarnished) { onSelect(home.name) }
        }
    }
    Spacer(Modifier.height(14.dp))
}

@Composable
private fun NewFolderDialog(
    homes: List<FolderView>,
    /** The open tome, where a new one starts; null on the home screen. */
    startIn: String?,
    takenKeys: Set<String>,
    onCreate: (name: String, glyph: String, colorHex: String?) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf("") }
    var glyph by remember { mutableStateOf(NoteFolders.DEFAULT_GLYPH) }
    var colorHex by remember { mutableStateOf<String?>(null) }
    var home by remember { mutableStateOf(startIn) }
    val path = FolderTree.child(home, name)
    val clash = folderKey(name) != null && folderKey(path) in takenKeys

    DialogShell(if (home == null) "FORGE A TOME" else "FORGE A SUB-TOME", onDismiss = onDismiss) {
        DialogField(name, { name = it }, "Name this tome…")
        if (clash) {
            Spacer(Modifier.height(6.dp))
            Text(
                "A tome with this name already exists " + (home?.let { "in $it." } ?: "here."),
                color = ExpenseRed, fontSize = 14.sp, fontWeight = FontWeight.SemiBold
            )
        }
        Spacer(Modifier.height(14.dp))
        HomeRow(homes, home) { home = it }
        GlyphRow(glyph, parseNoteColor(colorHex) ?: GoldTarnished) { glyph = it }
        Spacer(Modifier.height(12.dp))
        ColorRow(colorHex) { colorHex = it }
        Spacer(Modifier.height(18.dp))
        DialogActions(
            "CREATE",
            confirmEnabled = folderKey(name) != null && !clash,
            onConfirm = { onCreate(path, glyph, colorHex) },
            onDismiss = onDismiss
        )
    }
}

@Composable
private fun FolderSettingsDialog(
    folder: FolderView,
    homes: List<FolderView>,
    takenKeys: Set<String>,
    /** The new name is the full path. */
    onApply: (newName: String, glyph: String, colorHex: String?) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf(folder.leaf) }
    var home by remember { mutableStateOf(folder.parent) }
    var glyph by remember { mutableStateOf(folder.glyph) }
    var colorHex by remember { mutableStateOf(folder.colorHex) }
    var confirmDelete by remember { mutableStateOf(false) }
    val path = FolderTree.child(home, name)
    val clash = folderKey(name) != null && folderKey(path) in takenKeys

    DialogShell("TOME OF ${folder.leaf.uppercase().take(18)}", onDismiss = onDismiss) {
        DialogField(name, { name = it }, "Name")
        if (clash) {
            Spacer(Modifier.height(6.dp))
            Text(
                "Another tome already bears this name " + (home?.let { "in $it." } ?: "here."),
                color = ExpenseRed, fontSize = 14.sp, fontWeight = FontWeight.SemiBold
            )
        }
        Spacer(Modifier.height(14.dp))
        HomeRow(homes, home) { home = it }
        GlyphRow(glyph, parseNoteColor(colorHex) ?: GoldTarnished) { glyph = it }
        Spacer(Modifier.height(12.dp))
        ColorRow(colorHex) { colorHex = it }
        Spacer(Modifier.height(16.dp))
        Row(
            Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(11.dp))
                .clickable { confirmDelete = true }
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Default.Delete, null, tint = ExpenseRed.copy(0.85f), modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                "DISSOLVE TOME — " + when {
                    folder.parent != null -> "what it holds moves up to ${folder.parent}"
                    folder.children > 0 -> "its notes and sub-tomes come out"
                    else -> "its notes go loose"
                } + ", nothing is deleted",
                color = ExpenseRed.copy(0.85f), fontSize = 14.sp, fontWeight = FontWeight.SemiBold
            )
        }
        Spacer(Modifier.height(10.dp))
        DialogActions(
            "APPLY",
            confirmEnabled = folderKey(name) != null && !clash,
            onConfirm = { onApply(path, glyph, colorHex) },
            onDismiss = onDismiss
        )
    }

    if (confirmDelete) {
        SentinelConfirmDelete(
            itemName = "the tome \"${folder.leaf}\" (notes survive)",
            onConfirm = { confirmDelete = false; onDelete() },
            onDismiss = { confirmDelete = false }
        )
    }
}

@Composable
private fun FolderLockDialog(
    folder: FolderView,
    onApply: (locked: Boolean, passcode: String?) -> Unit,
    onDismiss: () -> Unit
) {
    var locked by remember { mutableStateOf(folder.locked) }
    var passcode by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    val hasExistingPasscode = folder.record?.hasPasscode() == true

    val passcodeError = when {
        !locked || passcode.isEmpty() -> null
        passcode.length < NoteFolders.MIN_PASSCODE -> "At least ${NoteFolders.MIN_PASSCODE} characters."
        passcode != confirm -> "The two entries differ."
        else -> null
    }

    DialogShell("SEAL THIS TOME", tint = AmberWarn, onDismiss = onDismiss) {
        Row(
            Modifier.fillMaxWidth()
                .pressable(pressScale = 0.97f, onClick = { locked = !locked })
                .clip(RoundedCornerShape(12.dp))
                .background(NoteGlass)
                .background(if (locked) AmberWarn.copy(0.12f) else Color.Transparent)
                .border(1.dp, if (locked) AmberWarn.copy(0.45f) else GoldTarnished.copy(0.12f), RoundedCornerShape(12.dp))
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                if (locked) Icons.Default.Lock else Icons.Default.LockOpen, null,
                tint = if (locked) AmberWarn else TextMuted, modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(10.dp))
            Text(
                if (locked) "SEALED" else "UNSEALED",
                color = if (locked) AmberWarn else TextSubtle,
                fontSize = 12.sp, fontFamily = CinzelFamily, fontWeight = FontWeight.Bold, letterSpacing = 2.sp
            )
        }

        if (locked) {
            Spacer(Modifier.height(14.dp))
            Text(
                if (hasExistingPasscode) "PASSCODE — leave blank to keep the current one"
                else "PASSCODE — optional",
                color = AmberWarn.copy(0.85f), fontSize = 10.sp, letterSpacing = 1.5.sp,
                fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(8.dp))
            DialogField(passcode, { passcode = it }, "Passcode", AmberWarn, masked = true)
            Spacer(Modifier.height(8.dp))
            DialogField(confirm, { confirm = it }, "Confirm passcode", AmberWarn, masked = true)
            if (passcodeError != null) {
                Spacer(Modifier.height(6.dp))
                Text(passcodeError, color = ExpenseRed, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(10.dp))
            Text(
                "Your fingerprint always opens this tome — a lost passcode never loses notes. " +
                    "The passcode is what seals it on the desktop too; without one, the desktop " +
                    "shows only a curtain. It guards the screen — the vault itself is already encrypted.",
                color = TextSubtle, fontSize = 14.sp, lineHeight = 19.sp
            )
        }

        Spacer(Modifier.height(16.dp))
        DialogActions(
            if (locked) "SEAL" else "UNSEAL",
            confirmEnabled = passcodeError == null,
            confirmTint = AmberWarn,
            // Blank passcode means "keep whatever is set" — setFolderLock treats null
            // as keep, so an existing passcode survives a plain re-seal.
            onConfirm = { onApply(locked, passcode.takeIf { it.isNotEmpty() }) },
            onDismiss = onDismiss
        )
    }
}

@Composable
private fun PasscodeDialog(
    folder: FolderView,
    onUnsealed: () -> Unit,
    onBiometric: () -> Unit,
    onDismiss: () -> Unit
) {
    var passcode by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }

    DialogShell("SEALED TOME", tint = AmberWarn, onDismiss = onDismiss) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(folder.glyph, color = parseNoteColor(folder.colorHex) ?: AmberWarn, fontSize = 22.sp, fontFamily = CinzelFamily)
            Spacer(Modifier.width(10.dp))
            Text(
                folder.name, color = GoldIce, fontSize = 16.sp,
                fontFamily = CinzelFamily, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.height(14.dp))
        DialogField(passcode, { passcode = it; wrong = false }, "Passcode", AmberWarn, masked = true)
        if (wrong) {
            Spacer(Modifier.height(6.dp))
            Text("That is not the passcode.", color = ExpenseRed, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(12.dp))
        Row(
            Modifier.clip(RoundedCornerShape(10.dp))
                .clickable { onBiometric() }
                .padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Default.Fingerprint, null, tint = CyanGlow, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                "USE FINGERPRINT INSTEAD", color = CyanGlow, fontSize = 10.sp,
                fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold, letterSpacing = 1.5.sp
            )
        }
        Spacer(Modifier.height(12.dp))
        DialogActions(
            "UNSEAL",
            confirmEnabled = passcode.isNotEmpty(),
            confirmTint = AmberWarn,
            onConfirm = {
                if (folder.record?.verifyPasscode(passcode) == true) onUnsealed() else wrong = true
            },
            onDismiss = onDismiss
        )
    }
}

// ─────────────────────────────────────────────────────────────────────────────
//  Move picker
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun MovePickerDialog(
    folders: List<FolderView>,
    /** The open tome: a new one typed here is made inside it. */
    inside: FolderView?,
    count: Int,
    onPick: (String?) -> Unit,
    onDismiss: () -> Unit
) {
    var newName by remember { mutableStateOf("") }

    DialogShell("MOVE $count NOTE${if (count == 1) "" else "S"}", onDismiss = onDismiss) {
        Column(Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState())) {
            Row(
                Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(11.dp))
                    .clickable { onPick(null) }
                    .padding(horizontal = 6.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Default.FolderOff, null, tint = TextSubtle, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(12.dp))
                Text("No tome — loose pages", color = TextSubtle, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
            folders.forEach { view ->
                val accent = parseNoteColor(view.colorHex) ?: GoldTarnished
                Row(
                    Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(11.dp))
                        .clickable { onPick(view.name) }
                        // Sub-tomes step in under their parent; the list is already in tree order.
                        .padding(start = 6.dp + 18.dp * (view.depth - 1).coerceAtMost(5), end = 6.dp)
                        .padding(vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(view.glyph, color = accent, fontSize = 17.sp, fontFamily = CinzelFamily)
                    Spacer(Modifier.width(12.dp))
                    Text(
                        view.leaf, color = TextParchment, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                    if (view.locked) {
                        Icon(Icons.Default.Lock, null, tint = AmberWarn.copy(0.7f), modifier = Modifier.size(12.dp))
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(
                        "${view.count}", color = TextSubtle, fontSize = 12.sp,
                        fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        HorizontalDivider(color = GoldTarnished.copy(0.12f))
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                DialogField(
                    newName, { newName = it },
                    if (inside == null) "…or forge a new tome" else "…or a new sub-tome of ${inside.leaf}"
                )
            }
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier
                    .pressable(enabled = newName.isNotBlank(), pressScale = 0.94f, onClick = {
                        onPick(FolderTree.child(inside?.name, newName))
                    })
                    .clip(RoundedCornerShape(11.dp))
                    .background(if (newName.isNotBlank()) GoldInscription else NoteGlass)
                    .then(
                        if (newName.isNotBlank()) Modifier
                        else Modifier.border(1.dp, GoldTarnished.copy(0.12f), RoundedCornerShape(11.dp))
                    )
                    .padding(horizontal = 14.dp, vertical = 14.dp)
            ) {
                Text(
                    "MOVE",
                    color = if (newName.isNotBlank()) BackgroundVoid else TextMuted,
                    fontSize = 11.sp, fontFamily = CinzelFamily, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.5.sp
                )
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
//  The note card
// ─────────────────────────────────────────────────────────────────────────────

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PremiumProphecyCard(
    prophecy: ProphecyEntity,
    showFolder: Boolean = true,
    /** Null = not in selection mode; true/false = this card's marked state. */
    selected: Boolean? = null,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val sdf = SimpleDateFormat("dd MMM yy", Locale.getDefault())
    val noteColor = parseNoteColor(prophecy.colorHex)
    val accent = noteColor ?: sigilColor(prophecy.sigil)
    val sigilTint = sigilColor(prophecy.sigil)
    val sigilGlyph = sigilDefs.firstOrNull { it.name == prophecy.sigil }?.glyph ?: sigilDefs[0].glyph
    val shape = RoundedCornerShape(18.dp)

    // Cards are list rows, so they stay still: black glass and a static hairline.
    // The note's own colour lives in the stripe and the edge. Marking a card
    // springs in the gold wash and rail — selecting reads as stamping.
    val mark by animateFloatAsState(
        if (selected == true) 1f else 0f, SentinelMotion.arrive(), label = "markWash"
    )
    val edge by animateColorAsState(
        when {
            selected == true -> GoldTarnished.copy(0.6f)
            noteColor != null -> noteColor.copy(0.3f)
            else -> GoldTarnished.copy(0.12f)
        },
        SentinelMotion.default(), label = "cardEdge"
    )

    Box(
        modifier = modifier
            .pressable(pressScale = 0.95f, onLongClick = onLongClick, onClick = onClick)
            .clip(shape)
            .background(NoteGlass)
            .drawBehind {
                if (noteColor != null) drawRect(noteColor.copy(0.07f))
                drawRect(
                    Brush.radialGradient(
                        listOf(accent.copy(0.06f), Color.Transparent),
                        center = Offset.Zero,
                        radius = size.minDimension * 0.8f
                    )
                )
                drawRect(
                    Brush.horizontalGradient(listOf(accent.copy(0.75f), accent.copy(0.12f), Color.Transparent)),
                    size = Size(size.width, 3.dp.toPx())
                )
                val m = mark.coerceIn(0f, 1f)
                if (m > 0f) {
                    drawRect(GoldDim.copy(0.35f * m))
                    val inset = 14.dp.toPx()
                    drawRoundRect(
                        Brush.verticalGradient(listOf(MoltenGold, GoldDark), startY = inset, endY = size.height - inset),
                        topLeft = Offset(0f, inset),
                        size = Size(3.dp.toPx(), (size.height - 2 * inset).coerceAtLeast(0f)),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(2.dp.toPx()),
                        alpha = m
                    )
                }
            }
            .border(1.dp, edge, shape)
            .padding(16.dp)
    ) {
        // The sigil's rune, engraved faintly in the corner.
        Text(
            sigilGlyph,
            color = sigilTint.copy(0.08f),
            fontSize = 46.sp,
            fontFamily = CinzelFamily,
            modifier = Modifier.align(Alignment.BottomEnd).offset(x = 6.dp, y = 14.dp)
        )
        Column {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(sigilTint.copy(0.1f))
                        .border(1.dp, sigilTint.copy(0.25f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    Text(
                        prophecy.sigil, color = sigilTint, fontSize = 10.sp,
                        fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp,
                        maxLines = 1
                    )
                }
                Spacer(Modifier.weight(1f))
                if (selected != null) {
                    // The mark pops in with a spring — selecting feels like stamping.
                    val markBg by animateColorAsState(
                        if (selected) MoltenGold else ObsidianGlassTop, SentinelMotion.default(), label = "markBg"
                    )
                    Box(
                        Modifier.size(20.dp)
                            .clip(CircleShape)
                            .background(markBg)
                            .border(1.dp, if (selected) GoldTarnished else TextMuted.copy(0.5f), CircleShape),
                        Alignment.Center
                    ) {
                        Text(
                            "✓", color = BackgroundVoid, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.graphicsLayer {
                                scaleX = mark; scaleY = mark; alpha = mark.coerceIn(0f, 1f)
                            }
                        )
                    }
                } else {
                    if (prophecy.isLocked) {
                        Icon(Icons.Default.Lock, null, tint = AmberWarn.copy(0.8f), modifier = Modifier.size(12.dp))
                        Spacer(Modifier.width(5.dp))
                    }
                    if (prophecy.isPinned) {
                        Icon(Icons.Default.PushPin, null, tint = GoldBright.copy(0.85f), modifier = Modifier.size(12.dp))
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            Text(
                prophecy.title,
                color = GoldIce,
                fontSize = 14.sp,
                fontFamily = CinzelFamily,
                fontWeight = FontWeight.Bold,
                lineHeight = 19.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            Spacer(Modifier.height(8.dp))

            when {
                prophecy.isLocked -> Text(
                    "🔒 Sealed inscription",
                    color = TextMuted, fontSize = 14.sp, fontStyle = androidx.compose.ui.text.font.FontStyle.Italic
                )

                prophecy.isChecklist() -> {
                    val items = prophecy.checklistItems()
                    Column {
                        items.take(4).forEach { item ->
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 1.dp)) {
                                Text(
                                    if (item.done) "☑" else "☐",
                                    color = if (item.done) accent.copy(0.8f) else TextMuted,
                                    fontSize = 12.sp
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    item.text,
                                    color = if (item.done) TextMuted else TextSubtle,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    textDecoration = if (item.done) TextDecoration.LineThrough else null
                                )
                            }
                        }
                        if (items.size > 4) {
                            Text("+ ${items.size - 4} more", color = TextMuted, fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp))
                        }
                        if (items.isNotEmpty()) {
                            Spacer(Modifier.height(8.dp))
                            NoteProgressBar(prophecy.checklistProgress(), accent)
                        }
                    }
                }

                else -> Text(
                    prophecy.content.replace("\n", " "),
                    color = TextSubtle,
                    fontSize = 15.sp,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    lineHeight = 19.sp
                )
            }

            Spacer(Modifier.height(12.dp))

            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    sdf.format(Date(prophecy.timestamp)),
                    color = TextMuted,
                    fontSize = 10.sp,
                    fontFamily = CinzelFamily,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.8.sp,
                    maxLines = 1
                )
                Spacer(Modifier.weight(1f))
                val folder = prophecy.folderName()
                if (showFolder && folder != null) {
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "▸ $folder",
                        color = accent.copy(0.75f),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
