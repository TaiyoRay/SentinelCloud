package com.nikhil.sentinelx.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nikhil.sentinelx.data.CashBankHandoff
import com.nikhil.sentinelx.data.VaultMerge
import com.nikhil.sentinelx.data.VaultSection
import com.nikhil.sentinelx.data.countIn
import androidx.compose.ui.graphics.Brush
import com.nikhil.sentinelx.ui.theme.*
import com.nikhil.sentinelx.viewmodel.VaultViewModel

/**
 * Moving records in and out of the vault, a section at a time or all at once.
 *
 * The screen header action ([VaultTransferButton]) and the confirmation sheet
 * ([ImportConfirmSheet]) are the two halves. Both are scope-aware: opening them from
 * the Logins screen touches logins and leaves everything else alone, which is what
 * somebody tapping "import" inside a screen plainly means.
 */

// ── Screen header action ──────────────────────────────────────────────────────

/**
 * The transfer control every list screen carries, in the same place on each.
 *
 * Sets [VaultViewModel.transferScope] before handing off, because the file picker
 * lives in MainActivity and its callback carries nothing but a Uri — the scope has to
 * be parked where both sides can see it.
 */
@Composable
fun VaultTransferButton(
    section: String,
    vViewModel: VaultViewModel,
    onImport: () -> Unit,
    onExport: () -> Unit,
    tint: Color = GoldTarnished
) {
    var open by remember { mutableStateOf(false) }

    Box(
        Modifier.size(44.dp).clip(CircleShape)
            .background(Brush.linearGradient(listOf(ObsidianGlassTop, ObsidianGlassBottom)))
            .border(1.dp, GoldTarnished.copy(0.35f), CircleShape)
            .clickable { open = true },
        Alignment.Center
    ) {
        Icon(Icons.Default.SwapVert, "Import or export", tint = tint, modifier = Modifier.size(20.dp))
    }

    if (open) {
        TransferChoiceSheet(
            section = section,
            onDismiss = { open = false },
            onImport = {
                open = false
                vViewModel.transferScope = section
                onImport()
            },
            onExport = {
                open = false
                vViewModel.transferScope = section
                onExport()
            }
        )
    }
}

@Composable
private fun TransferChoiceSheet(
    section: String,
    onDismiss: () -> Unit,
    onImport: () -> Unit,
    onExport: () -> Unit
) {
    val label = VaultSection.label(section)
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = ObsidianGlassBottom,
        modifier = Modifier.border(1.dp, GoldTarnished.copy(0.3f), RoundedCornerShape(26.dp)),
        shape = RoundedCornerShape(26.dp),
        title = {
            Text(
                label.uppercase(),
                color = GoldTarnished, fontSize = 15.sp,
                fontFamily = CinzelFamily, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.5.sp
            )
        },
        text = {
            Column {
                Text(
                    "Move only your ${label.lowercase()} between this phone and the desktop app. " +
                        "Nothing else in the vault is read or written.",
                    color = TextSubtle, fontSize = 12.sp, lineHeight = 18.sp
                )
                Spacer(Modifier.height(16.dp))
                ChoiceRow(
                    title = "Export",
                    detail = "Write a password-protected .sxv holding just these records.",
                    accent = GoldIce,
                    onClick = onExport
                )
                ChoiceRow(
                    title = "Import",
                    detail = "Read an .sxv and choose how it lands.",
                    accent = CyanGlow,
                    onClick = onImport
                )
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("CANCEL", color = TextMuted) } }
    )
}

// ── Import confirmation ───────────────────────────────────────────────────────

/**
 * What an unsealed archive would do, and how the user wants it to land.
 *
 * Hosted once, above the nav graph, so it appears over whichever screen started the
 * import. Renders nothing until [VaultViewModel.pendingImport] is set.
 *
 * This replaces a single "Overwrite Vault?" prompt whose only options were destroy
 * everything or cancel. Carrying an archive between a phone and a desktop that were
 * both in use therefore meant losing whichever side you imported into; the counts
 * here, and the Merge option, are the fix for that.
 */
@Composable
fun ImportConfirmSheet(
    vViewModel: VaultViewModel,
    onDone: (String) -> Unit
) {
    val waiting = vViewModel.pendingImport ?: return
    val context = androidx.compose.ui.platform.LocalContext.current

    // Sentinel Cloud imports always merge: a Replace here would delete the account's
    // records on every device at the next sync.
    val mode = VaultMerge.Mode.MERGE
    var policy by remember(waiting) { mutableStateOf(VaultMerge.DuplicatePolicy.SKIP) }

    val carried = waiting.carried
    val plan = waiting.plan

    AlertDialog(
        onDismissRequest = { vViewModel.cancelImport() },
        containerColor = ObsidianGlassBottom,
        modifier = Modifier.border(1.dp, GoldTarnished.copy(0.3f), RoundedCornerShape(26.dp)),
        shape = RoundedCornerShape(26.dp),
        title = {
            Text(
                if (waiting.isEmpty) "NOTHING TO IMPORT" else "HOW SHOULD THIS LAND?",
                color = GoldTarnished, fontSize = 15.sp,
                fontFamily = CinzelFamily, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.2.sp
            )
        },
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState())) {
                if (waiting.isEmpty) {
                    Text(
                        "This archive holds no " +
                            (waiting.scope?.let { CashBankHandoff.labelOf(it).lowercase() } ?: "records") + ".",
                        color = AmberWarn, fontSize = 12.sp, lineHeight = 18.sp
                    )
                } else {
                    SectionLabelSmall("WHAT IS IN THE ARCHIVE")
                    carried.forEach { section ->
                        CountRow(VaultSection.label(section), waiting.archive.countIn(section))
                    }
                    if (waiting.imagesInArchive > 0) {
                        CountRow("Images", waiting.imagesInArchive, muted = true)
                    }

                    Spacer(Modifier.height(12.dp))
                    Text(
                        "Records are added to this account and reach your other devices at " +
                            "the next sync. Nothing already here is deleted.",
                        color = TextMuted, fontSize = 11.sp, lineHeight = 16.sp
                    )

                    run {
                        Spacer(Modifier.height(16.dp))
                        SectionLabelSmall("IF A RECORD ALREADY EXISTS")
                        ChoiceRow(
                            title = "Do not copy",
                            detail = "Keep the copy already on this phone.",
                            accent = CyanGlow,
                            selected = policy == VaultMerge.DuplicatePolicy.SKIP,
                            onClick = { policy = VaultMerge.DuplicatePolicy.SKIP }
                        )
                        ChoiceRow(
                            title = "Replace it",
                            detail = "Take the archive's copy instead.",
                            accent = CyanGlow,
                            selected = policy == VaultMerge.DuplicatePolicy.OVERWRITE,
                            onClick = { policy = VaultMerge.DuplicatePolicy.OVERWRITE }
                        )
                        ChoiceRow(
                            title = "Keep both",
                            detail = "The incoming copy is marked ${VaultMerge.IMPORT_MARK}.",
                            accent = CyanGlow,
                            selected = policy == VaultMerge.DuplicatePolicy.KEEP_BOTH,
                            onClick = { policy = VaultMerge.DuplicatePolicy.KEEP_BOTH }
                        )

                        Spacer(Modifier.height(16.dp))
                        SectionLabelSmall("WHAT WILL HAPPEN")
                        OutcomeList(plan, policy)
                    }
                }
            }
        },
        confirmButton = {
            if (waiting.isEmpty) {
                TextButton(onClick = { vViewModel.cancelImport() }) {
                    Text("CLOSE", color = GoldTarnished, fontFamily = CinzelFamily, fontWeight = FontWeight.Bold)
                }
            } else {
                Button(
                    onClick = {
                        vViewModel.commitImport(
                            context = context,
                            mode = mode,
                            policy = policy,
                            onSuccess = {
                                onDone("Merged ${plan.fresh} new · ${plan.identical} already here")
                            },
                            onError = { onDone(it) }
                        )
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = IncomeGreen),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(
                        "MERGE",
                        color = Color.Black, fontWeight = FontWeight.Bold
                    )
                }
            }
        },
        dismissButton = {
            if (!waiting.isEmpty) {
                TextButton(onClick = { vViewModel.cancelImport() }) {
                    Text("CANCEL", color = TextMuted)
                }
            }
        }
    )
}

@Composable
private fun OutcomeList(plan: VaultMerge.Plan, policy: VaultMerge.DuplicatePolicy) {
    val touched = plan.sections.filter { it.incoming > 0 }
    if (touched.isEmpty()) {
        Text("Nothing to add.", color = TextMuted, fontSize = 11.sp)
        return
    }
    touched.forEach { stats ->
        Column(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
            Text(
                VaultSection.label(stats.section),
                color = TextSubtle, fontSize = 11.sp, fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold
            )
            Row {
                Tally(stats.fresh, "new", IncomeGreen)
                Tally(stats.identical, "already here", TextMuted)
                Tally(stats.conflicting, conflictVerb(policy), AmberWarn)
            }
        }
    }
    if (plan.conflicting > 0) {
        Spacer(Modifier.height(8.dp))
        Text(
            when (policy) {
                VaultMerge.DuplicatePolicy.SKIP ->
                    "${plan.conflicting} record(s) already exist here with different contents and will be left alone."
                VaultMerge.DuplicatePolicy.OVERWRITE ->
                    "${plan.conflicting} record(s) here will be overwritten by the archive's version."
                VaultMerge.DuplicatePolicy.KEEP_BOTH ->
                    "${plan.conflicting} record(s) will be added alongside the ones already here."
            },
            color = TextMuted, fontSize = 10.sp, lineHeight = 15.sp
        )
    }
}

private fun conflictVerb(policy: VaultMerge.DuplicatePolicy): String = when (policy) {
    VaultMerge.DuplicatePolicy.SKIP -> "skipped"
    VaultMerge.DuplicatePolicy.OVERWRITE -> "overwritten"
    VaultMerge.DuplicatePolicy.KEEP_BOTH -> "kept as copies"
}

@Composable
private fun Tally(count: Int, label: String, tint: Color) {
    if (count == 0) return
    Row(Modifier.padding(end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("$count", color = tint, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.width(3.dp))
        Text(label, color = TextMuted, fontSize = 9.sp)
    }
}

// ── Shared bits ───────────────────────────────────────────────────────────────

@Composable
private fun SectionLabelSmall(text: String) {
    Text(
        text, color = GoldTarnished, fontSize = 9.sp,
        letterSpacing = 2.sp, fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold
    )
    Spacer(Modifier.height(6.dp))
}

@Composable
private fun CountRow(label: String, count: Int, muted: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(label, color = if (muted) TextMuted else TextSubtle, fontSize = 12.sp)
        Spacer(Modifier.weight(1f))
        Text(
            "$count",
            color = if (count == 0) TextMuted else GoldIce,
            fontSize = 12.sp, fontWeight = FontWeight.Bold
        )
    }
}

/** Radio-style row. [selected] null renders it as a plain tappable action. */
@Composable
private fun ChoiceRow(
    title: String,
    detail: String,
    accent: Color,
    selected: Boolean? = null,
    onClick: () -> Unit
) {
    val lit = selected != false
    Row(
        Modifier.fillMaxWidth().padding(vertical = 3.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (lit && selected != null) accent.copy(0.10f) else ObsidianGlassBottom)
            .border(
                1.dp,
                if (lit && selected != null) accent.copy(0.45f) else GoldTarnished.copy(0.12f),
                RoundedCornerShape(12.dp)
            )
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (selected != null) {
            Box(
                Modifier.size(15.dp).clip(CircleShape)
                    .border(1.dp, if (selected) accent else TextMuted, CircleShape),
                Alignment.Center
            ) {
                if (selected) Box(Modifier.size(8.dp).clip(CircleShape).background(accent))
            }
            Spacer(Modifier.width(11.dp))
        }
        Column {
            Text(
                title,
                color = if (selected == true || selected == null) GoldIce else TextParchment,
                fontSize = 13.sp, fontWeight = FontWeight.Bold
            )
            Text(detail, color = TextMuted, fontSize = 10.sp, lineHeight = 14.sp)
        }
    }
}
