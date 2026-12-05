package com.nikhil.sentinelx.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nikhil.sentinelx.data.CashBankHandoff
import com.nikhil.sentinelx.data.HANDOFF_APP_NAME
import com.nikhil.sentinelx.data.slipFilenames
import com.nikhil.sentinelx.ui.components.*
import com.nikhil.sentinelx.ui.theme.*
import com.nikhil.sentinelx.viewmodel.VaultViewModel

/**
 * The Cash Book and Bank Book moved to [HANDOFF_APP_NAME]. Their records are still in
 * this vault — nothing here deletes them, and every full backup still carries them —
 * but the screens are gone, so this is the one door left: a password-sealed archive of
 * just those two sections for the other app to import.
 *
 * The dashboard only shows the way here while something is left to carry over.
 */
@Composable
fun CashBankHandoffScreen(
    vViewModel: VaultViewModel = viewModel(),
    onExport: () -> Unit,
    onBack: () -> Unit
) {
    val cash by vViewModel.allCashEntries.collectAsState()
    val bank by vViewModel.allBankTxns.collectAsState()
    val slips = remember(cash) { cash.sumOf { it.slipFilenames().size } }

    SentinelBackground {
        Column(
            Modifier.fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp)
        ) {
            Spacer(Modifier.height(50.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(Icons.Default.ArrowBack, "Back", tint = GoldTarnished)
                }
                Spacer(Modifier.weight(1f))
                Text("ᛃ", color = GoldTarnished.copy(alpha = 0.09f), fontSize = 40.sp, fontFamily = CinzelFamily)
            }

            Column(Modifier.staggeredEntrance(0)) {
                Text(
                    "CASH & BANK BOOKS",
                    style = TextStyle(brush = GoldInscription),
                    fontSize = 28.sp, fontWeight = FontWeight.ExtraBold,
                    fontFamily = CinzelFamily, letterSpacing = 1.5.sp, lineHeight = 34.sp
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    "MOVED TO ${HANDOFF_APP_NAME.uppercase()}",
                    color = TextSubtle, fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold, fontFamily = CinzelFamily, letterSpacing = 3.sp
                )
            }

            Spacer(Modifier.height(24.dp))

            Row(
                Modifier.fillMaxWidth().staggeredEntrance(1),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                HandoffStat("Cash entries", cash.size, GoldIce, "ᚠ", 0f, Modifier.weight(1f))
                HandoffStat("Bank txns", bank.size, CyanGlow, "ᛒ", 0.5f, Modifier.weight(1f))
            }

            Spacer(Modifier.height(16.dp))

            val shape = RoundedCornerShape(18.dp)
            Column(
                Modifier.fillMaxWidth()
                    .staggeredEntrance(2)
                    .clip(shape)
                    .background(Brush.linearGradient(listOf(ObsidianGlassTop, ObsidianGlassBottom)))
                    .moltenEdge(18.dp, offset = 0.25f, rest = GoldIce.copy(alpha = 0.16f))
                    .padding(20.dp)
            ) {
                Text(
                    "CARRY THEM OVER",
                    color = GoldIce, fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold, fontFamily = CinzelFamily, letterSpacing = 2.5.sp
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    "The daily cash handover and the bank statements now live in " +
                        "$HANDOFF_APP_NAME. Export them here as a password-sealed archive, " +
                        "then open that app and import the file.",
                    color = TextParchment.copy(alpha = 0.88f), fontSize = 16.sp, lineHeight = 22.sp
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "The archive holds just these two books" +
                        (if (slips > 0) ", including the $slips slip photo${if (slips == 1) "" else "s"}" else "") +
                        " — nothing else in the vault goes into it. Use the same password in the other app.",
                    color = TextSubtle, fontSize = 15.sp, lineHeight = 21.sp
                )
                Spacer(Modifier.height(18.dp))
                SentinelActionButton(
                    text = "EXPORT CASH & BANK BOOKS",
                    icon = Icons.Default.Shield,
                    bg = GoldInscription,
                    contentColor = ObsidianVoid
                ) {
                    // Parked on the ViewModel because the SAF launcher lives in
                    // MainActivity and its callback carries nothing but a Uri.
                    vViewModel.transferScope = CashBankHandoff.SCOPE
                    onExport()
                }
            }

            Spacer(Modifier.height(16.dp))

            Text(
                "Nothing is deleted. The records stay in this vault and in every full " +
                    "backup, so an older build or the desktop app can still read them.",
                color = TextSubtle.copy(alpha = 0.8f), fontSize = 14.sp, lineHeight = 19.sp,
                fontStyle = FontStyle.Italic,
                modifier = Modifier.staggeredEntrance(3).padding(horizontal = 4.dp)
            )

            Spacer(Modifier.height(40.dp))
        }
    }
}

/** A count tile: black glass, a molten edge, the number engraved in Cinzel. */
@Composable
private fun HandoffStat(
    label: String,
    count: Int,
    accent: Color,
    rune: String,
    edgeOffset: Float,
    modifier: Modifier = Modifier
) {
    ObsidianTile(label = label, modifier = modifier, rune = rune, edgeOffset = edgeOffset) {
        Spacer(Modifier.height(10.dp))
        Text(
            "$count",
            color = accent, fontSize = 28.sp,
            fontWeight = FontWeight.SemiBold, fontFamily = CinzelFamily
        )
    }
}
