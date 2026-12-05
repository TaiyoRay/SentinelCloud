package com.nikhil.sentinelx.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontFamily.Companion.Monospace
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import com.nikhil.sentinelx.data.ArtifactEntity
import com.nikhil.sentinelx.ui.components.*
import com.nikhil.sentinelx.ui.theme.*
import com.nikhil.sentinelx.util.ImageUtils

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArtifactDetailScreen(artifact: ArtifactEntity?, onBack: () -> Unit) {
    val context = LocalContext.current
    if (artifact == null) { onBack(); return }

    // Ambient motion reads the shared clock; both hold still under reduced motion.
    val reduce = rememberReduceMotion()
    val shimmer = rememberClockPhase(3500, frozen = reduce)
    val ringTurn = rememberClockPhase(18000, frozen = reduce)
    val accent = CyanGlow
    val heroShape = RoundedCornerShape(22.dp)

    SentinelBackground {
        Box(Modifier.fillMaxSize()) {
            // Corner rune, engraved into the court behind the card.
            Text(
                artifactRune(artifact.type),
                modifier = Modifier.align(Alignment.BottomStart).padding(start = 6.dp, bottom = 120.dp),
                color = GoldTarnished.copy(alpha = 0.06f),
                fontSize = 200.sp,
                fontFamily = CinzelFamily,
            )

            Column(Modifier.fillMaxSize().padding(horizontal = 22.dp)) {
                Spacer(Modifier.statusBarsPadding())
                Spacer(Modifier.height(16.dp))

                // ── Top bar ────────────────────────────────────────────────────
                Row(Modifier.fillMaxWidth().staggeredEntrance(0), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    DetailBarButton(Icons.Default.ArrowBack) { onBack() }

                    Column(
                        Modifier.weight(1f).padding(horizontal = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            "DECRYPTED ARTIFACT",
                            style = TextStyle(brush = GoldInscription),
                            fontSize = 13.sp,
                            fontFamily = CinzelFamily,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 1.5.sp,
                            maxLines = 1
                        )
                        Text(
                            "CLASSIFIED · HANDLE WITH CARE",
                            color = TextSubtle,
                            fontSize = 8.sp,
                            fontFamily = CinzelFamily,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 1.2.sp,
                            maxLines = 1
                        )
                    }

                    DetailBarButton(Icons.Default.Share) { shareArtifact(context, artifact) }
                }

                // The record scrolls between the fixed bar and the fixed actions, so a
                // passport's six fields never push the buttons off a small screen.
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                    Spacer(Modifier.height(28.dp))

                    // ── Holographic card ───────────────────────────────────────────
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(220.dp)
                            .staggeredEntrance(1)
                            // A physical artifact: it tips toward the touch and tracks
                            // the finger, springing flat on release.
                            .tiltOnTouch()
                            .clip(heroShape)
                            .background(Brush.linearGradient(
                                listOf(
                                    accent.copy(alpha = 0.16f).compositeOver(ObsidianGlassTop),
                                    ObsidianGlassBottom,
                                    accent.copy(alpha = 0.09f).compositeOver(ObsidianGlassTop)
                                ),
                                Offset(0f, 0f), Offset(Float.MAX_VALUE, 500f)
                            ))
                            .drawBehind {
                                // Shimmer sweep
                                val sx = shimmer.value * size.width * 2f - size.width * 0.5f
                                drawRect(
                                    Brush.linearGradient(
                                        listOf(Color.Transparent, GoldIce.copy(0.05f), GoldIce.copy(0.08f), GoldIce.copy(0.05f), Color.Transparent),
                                        start = Offset(sx, 0f), end = Offset(sx + size.width * 0.4f, size.height)
                                    )
                                )
                                // Rotating decorative ring overlay
                                rotate(ringTurn.value * 360f, Offset(size.width / 2, size.height / 2)) {
                                    drawCircle(
                                        Brush.sweepGradient(listOf(GoldTarnished.copy(0f), GoldBright.copy(0.15f), CyanGlow.copy(0.08f), GoldTarnished.copy(0f))),
                                        radius = size.minDimension * 0.6f,
                                        style = Stroke(1.dp.toPx())
                                    )
                                }
                                // Top highlight
                                drawLine(
                                    Brush.horizontalGradient(listOf(Color.Transparent, GoldIce.copy(0.18f), Color.Transparent)),
                                    Offset(0f, 1.dp.toPx()), Offset(size.width, 1.dp.toPx()), 1.dp.toPx()
                                )
                            }
                            .moltenEdge(22.dp, offset = 0.25f, rest = accent.copy(alpha = 0.16f))
                    ) {
                        Text(
                            artifactRune(artifact.type),
                            modifier = Modifier.align(Alignment.CenterEnd).padding(end = 20.dp, top = 14.dp),
                            color = GoldTarnished.copy(alpha = 0.08f),
                            fontSize = 116.sp,
                            fontFamily = CinzelFamily,
                        )
                        Column(Modifier.fillMaxSize().padding(26.dp)) {
                            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                                Text(
                                    if (artifact.type == "BANK") artifact.label1.uppercase() else artifact.type,
                                    modifier = Modifier.weight(1f, fill = false),
                                    color = GoldIce.copy(0.9f), fontSize = 14.sp,
                                    fontFamily = CinzelFamily, fontWeight = FontWeight.Bold, letterSpacing = 2.sp,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis
                                )
                                Spacer(Modifier.width(10.dp))
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(Modifier.size(7.dp).clip(CircleShape).background(CyanGlow.copy(0.75f)))
                                    Spacer(Modifier.width(5.dp))
                                    Text("DECRYPTED", color = CyanGlow.copy(0.75f), fontSize = 9.sp, fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold, letterSpacing = 1.5.sp)
                                }
                            }
                            Spacer(Modifier.weight(1f))
                            Text(artifact.label2, color = TextParchment.copy(0.92f), fontSize = 20.sp, fontFamily = Monospace, letterSpacing = 3.sp)
                            Spacer(Modifier.height(18.dp))
                            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.Bottom) {
                                if (artifact.type == "BANK") {
                                    CardDetailSlot("HOLDER", artifact.label3.uppercase(), modifier = Modifier.weight(1f, fill = false))
                                    Spacer(Modifier.width(12.dp))
                                    CardDetailSlot("EXPIRY", artifact.label4 ?: "--/--")
                                    Spacer(Modifier.width(12.dp))
                                    CardDetailSlot("CVV", artifact.secret, isSecret = true)
                                } else {
                                    CardDetailSlot("NAME", artifact.label1.uppercase(), modifier = Modifier.weight(1f, fill = false))
                                    if (!artifact.label3.isNullOrBlank()) {
                                        Spacer(Modifier.width(12.dp))
                                        CardDetailSlot("DOB / INFO", artifact.label3)
                                    }
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(24.dp))

                    // ── Additional fields for Identity ─────────────────────────────
                    if (artifact.type != "BANK") {
                        Box(Modifier.staggeredEntrance(2)) { PremiumDetailSection(artifact) }
                        Spacer(Modifier.height(20.dp))
                    }

                    // ── Physical evidence ──────────────────────────────────────────
                    Column(Modifier.staggeredEntrance(3)) {
                        Text(
                            "PHYSICAL EVIDENCE",
                            color = TextSubtle, fontSize = 11.sp,
                            fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold, letterSpacing = 2.5.sp
                        )
                        Spacer(Modifier.height(12.dp))
                        Row(Modifier.fillMaxWidth().height(150.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                            DetailImageSlot("FRONT", artifact.frontImageUri, Modifier.weight(1f))
                            DetailImageSlot("BACK",  artifact.backImageUri,  Modifier.weight(1f))
                        }
                    }
                    Spacer(Modifier.height(20.dp))
                }

                // ── Action buttons ─────────────────────────────────────────────
                Column(Modifier.staggeredEntrance(4)) {
                    Spacer(Modifier.height(8.dp))
                    SentinelActionButton("SHARE ARTIFACT", Icons.Default.Share, GoldInscription, BackgroundVoid) {
                        shareArtifact(context, artifact)
                    }
                    Spacer(Modifier.height(10.dp))
                    SentinelOutlineButton("RE-SEAL DATA") { onBack() }
                    Spacer(Modifier.height(28.dp))
                }
            }
        }
    }
}

/** Square black-glass button for the detail screen's top bar. */
@Composable
private fun DetailBarButton(icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    Box(
        Modifier.size(42.dp)
            .pressable(pressScale = 0.9f, onClick = onClick)
            .clip(RoundedCornerShape(12.dp))
            .background(Brush.linearGradient(listOf(ObsidianGlassTop, ObsidianGlassBottom)))
            .border(1.dp, GoldTarnished.copy(0.18f), RoundedCornerShape(12.dp)),
        Alignment.Center
    ) {
        Icon(icon, null, tint = GoldTarnished, modifier = Modifier.size(20.dp))
    }
}

@Composable
fun CardDetailSlot(header: String, value: String, isSecret: Boolean = false, modifier: Modifier = Modifier) {
    Column(modifier) {
        Text(header, color = TextSubtle.copy(0.75f), fontSize = 9.sp, fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold, letterSpacing = 1.5.sp)
        Text(
            if (value.isBlank()) "—" else value,
            color = if (isSecret) GoldBright else TextParchment.copy(0.92f),
            fontSize = if (isSecret) 14.sp else 15.sp,
            fontWeight = if (isSecret) FontWeight.Bold else FontWeight.SemiBold,
            fontFamily = if (isSecret) Monospace else CormorantFamily,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun PremiumDetailSection(artifact: ArtifactEntity) {
    val idHeaders = mapOf(
        "AADHAR"          to listOf("NAME", "AADHAR NUMBER", "DATE OF BIRTH"),
        "PAN"             to listOf("NAME", "PAN NUMBER", "FATHER'S NAME", "DATE OF BIRTH"),
        "PASSPORT"        to listOf("NAME", "PASSPORT NO.", "NATIONALITY", "DATE OF BIRTH", "EXPIRY", "PLACE OF ISSUE"),
        "DRIVING LICENCE" to listOf("NAME", "LICENSE NO.", "VALIDITY", "DATE OF BIRTH", "VEHICLE CLASS", "BLOOD GROUP"),
        "VOTER ID"        to listOf("NAME", "EPIC NUMBER", "GENDER", "DATE OF BIRTH", "ASSEMBLY", "CONSTITUENCY"),
        "HEALTH CARD"     to listOf("NAME", "ABHA NUMBER", "DATE OF BIRTH"),
        "RC"              to listOf("OWNER", "REGISTRATION NO.", "VEHICLE", "REG. DATE", "VALID UPTO", "CHASSIS NO."),
    )
    val headers = idHeaders[artifact.type] ?: return
    val values  = listOf(artifact.label1, artifact.label2, artifact.label3, artifact.label4 ?: "", artifact.label5 ?: "", artifact.label6 ?: "")
    val shape = RoundedCornerShape(16.dp)

    Box(
        Modifier.fillMaxWidth().clip(shape)
            .background(Brush.linearGradient(listOf(ObsidianGlassTop, ObsidianGlassBottom)))
            .border(1.dp, GoldTarnished.copy(0.14f), shape)
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            headers.zip(values).filter { it.second.isNotBlank() }.chunked(2).forEach { pair ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    pair.forEach { (h, v) ->
                        Column(Modifier.weight(1f)) {
                            Text(h, color = TextSubtle, fontSize = 10.sp, fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold, letterSpacing = 1.5.sp)
                            Spacer(Modifier.height(2.dp))
                            Text(v, color = TextParchment, fontSize = 16.sp, fontFamily = CormorantFamily, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    // A lone last field keeps its column, not the whole row.
                    if (pair.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
fun DetailImageSlot(label: String, data: String?, modifier: Modifier) {
    val context = LocalContext.current
    val file = remember(data) { ImageUtils.resolveVaultFile(context, data) }
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier
            .clip(shape)
            .background(Brush.linearGradient(listOf(ObsidianGlassTop, ObsidianGlassBottom)))
            .border(1.dp, GoldTarnished.copy(if (file != null) 0.22f else 0.12f), shape),
        Alignment.Center
    ) {
        if (file != null) {
            AsyncImage(file, label, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        } else {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Default.Shield, null, tint = GoldDark.copy(0.35f), modifier = Modifier.size(28.dp))
                Spacer(Modifier.height(6.dp))
                Text(label, color = TextMuted, fontSize = 10.sp, fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold, letterSpacing = 2.sp)
            }
        }
    }
}


@Composable
fun SentinelOutlineButton(text: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Box(
        Modifier.fillMaxWidth().height(54.dp)
            .pressable(onClick = onClick)
            .clip(shape)
            .background(Brush.linearGradient(listOf(ObsidianGlassTop, ObsidianGlassBottom)))
            .border(1.dp, Brush.linearGradient(listOf(GoldTarnished.copy(0.4f), GoldDark.copy(0.2f))), shape),
        Alignment.Center
    ) {
        Text(text, color = GoldTarnished, fontFamily = CinzelFamily, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
    }
}

// Kept for back-compat
@Composable
fun SentinelNoRippleButton(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector? = null, containerColor: Color, contentColor: Color, border: androidx.compose.foundation.BorderStroke? = null, onClick: () -> Unit) {
    SentinelActionButton(text, icon ?: Icons.Default.Check, Brush.linearGradient(listOf(containerColor, containerColor)), contentColor, onClick)
}

@Composable
fun SentinelNoRippleIconButton(icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(if (isPressed) 0.8f else 1f, label = "")
    Box(
        Modifier.padding(start = 12.dp).size(40.dp).graphicsLayer { scaleX = scale; scaleY = scale }
            .clickable(interactionSource, null) { onClick() },
        Alignment.Center
    ) { Icon(icon, null, tint = GoldTarnished) }
}

@Composable
fun StaticRevealedCard(artifact: ArtifactEntity) {
    // Delegates to the new premium card detail view
    PremiumDetailSection(artifact)
}

@Composable
fun DetailSlot(header: String, value: String, isSecret: Boolean = false, alignment: Alignment.Horizontal = Alignment.Start) {
    Column(horizontalAlignment = alignment) {
        Text(header, color = TextSubtle, fontSize = 10.sp, fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold, letterSpacing = 1.5.sp)
        Text(
            if (value.isBlank()) "—" else value,
            color = if (isSecret) GoldBright else TextParchment,
            fontSize = 15.sp,
            fontWeight = if (isSecret) FontWeight.Bold else FontWeight.SemiBold,
            fontFamily = if (isSecret) Monospace else CormorantFamily
        )
    }
}

fun shareArtifact(context: Context, artifact: ArtifactEntity) {
    val uris = ArrayList<Uri>()
    fun resolve(fn: String?) {
        val f = ImageUtils.resolveVaultFile(context, fn) ?: return
        uris.add(FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", f))
    }
    resolve(artifact.frontImageUri); resolve(artifact.backImageUri)
    val intent = Intent().apply {
        action = Intent.ACTION_SEND_MULTIPLE
        putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
        type = "image/webp"
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(intent, "Secure Share Artifact"))
}