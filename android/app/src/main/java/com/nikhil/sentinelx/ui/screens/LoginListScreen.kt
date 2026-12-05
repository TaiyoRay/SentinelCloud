package com.nikhil.sentinelx.ui.screens

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nikhil.sentinelx.data.LoginEntity
import com.nikhil.sentinelx.data.VaultSection
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nikhil.sentinelx.ui.components.*
import com.nikhil.sentinelx.ui.theme.*
import com.nikhil.sentinelx.viewmodel.VaultViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoginListScreen(
    groupedLogins: Map<String, List<LoginEntity>>,
    onSiteClick: (String) -> Unit,
    onAddClick: () -> Unit,
    vViewModel: VaultViewModel = viewModel(),
    onTransferImport: () -> Unit = {},
    onTransferExport: () -> Unit = {}
) {
    var searchQuery by remember { mutableStateOf("") }
    val filteredSites = remember(searchQuery, groupedLogins) {
        groupedLogins.keys
            .filter { it.contains(searchQuery, ignoreCase = true) }
            .sorted()
    }

    val searchSource = remember { MutableInteractionSource() }
    val isSearchFocused by searchSource.collectIsFocusedAsState()

    // The search bar's hairline warms to gold under focus — a spring, so a quick
    // tap-away mid-transition simply reverses.
    val searchBorder by animateColorAsState(
        if (isSearchFocused) GoldTarnished.copy(0.7f) else GoldTarnished.copy(0.14f),
        SentinelMotion.default(), label = "searchBorder"
    )
    val searchIconTint by animateColorAsState(
        if (isSearchFocused) MoltenGold else GoldDark,
        SentinelMotion.default(), label = "searchIcon"
    )

    val listState = rememberLazyListState()
    val scrollAware = rememberScrollAware()

    SentinelBackground {
        Box(Modifier.fillMaxSize().nestedScroll(scrollAware.connection)) {
            LazyColumn(
                Modifier.fillMaxSize().padding(horizontal = 22.dp),
                state = listState,
                contentPadding = PaddingValues(bottom = 100.dp)
            ) {
                // Header — the large title shrinks and parallaxes with the scroll.
                item {
                    Spacer(Modifier.height(56.dp))
                    Row(
                        Modifier.fillMaxWidth().collapseOnScroll(listState).staggeredEntrance(0),
                        Arrangement.SpaceBetween, Alignment.Bottom
                    ) {
                        Column {
                            Text(
                                "LOGINS",
                                style = TextStyle(brush = GoldInscription),
                                fontSize = 36.sp,
                                fontWeight = FontWeight.ExtraBold,
                                fontFamily = CinzelFamily,
                                letterSpacing = 2.sp
                            )
                            Text(
                                "${groupedLogins.size} SITES SEALED",
                                color = TextSubtle,
                                fontSize = 11.sp,
                                fontFamily = CinzelFamily,
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = 3.sp
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            VaultTransferButton(VaultSection.LOGINS, vViewModel, onTransferImport, onTransferExport)
                            Spacer(Modifier.width(10.dp))
                            Text("ᚠ", color = GoldTarnished.copy(0.08f), fontSize = 44.sp, fontFamily = CinzelFamily)
                        }
                    }
                    Spacer(Modifier.height(22.dp))

                    // ── Glass search bar ────────────────────────────────────
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .staggeredEntrance(1)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Brush.linearGradient(listOf(ObsidianGlassTop, ObsidianGlassBottom)))
                            .border(1.dp, searchBorder, RoundedCornerShape(16.dp))
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = {
                                Text("Search vaults...", color = TextMuted, fontSize = 16.sp)
                            },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            textStyle = TextStyle(
                                fontFamily = CormorantFamily,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 17.sp
                            ),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = Color.Transparent,
                                unfocusedBorderColor = Color.Transparent,
                                focusedTextColor = TextParchment,
                                unfocusedTextColor = TextParchment,
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent,
                                cursorColor = MoltenGold
                            ),
                            leadingIcon = {
                                Icon(Icons.Default.Search, null, tint = searchIconTint, modifier = Modifier.size(20.dp))
                            },
                            trailingIcon = {
                                AnimatedVisibility(
                                    searchQuery.isNotEmpty(),
                                    enter = scaleIn(SentinelMotion.arrive(), initialScale = 0.5f) + fadeIn(SentinelMotion.default()),
                                    exit = scaleOut(SentinelMotion.default(), targetScale = 0.5f) + fadeOut(SentinelMotion.default())
                                ) {
                                    Icon(
                                        Icons.Default.Close, null,
                                        tint = GoldTarnished.copy(0.7f),
                                        modifier = Modifier.size(18.dp).clickable { searchQuery = "" }
                                    )
                                }
                            },
                            interactionSource = searchSource
                        )
                    }

                    Spacer(Modifier.height(24.dp))
                    // Engraved divider
                    Box(Modifier.fillMaxWidth().height(1.dp).background(
                        Brush.horizontalGradient(listOf(Color.Transparent, GoldTarnished.copy(0.28f), Color.Transparent))
                    ))
                    Spacer(Modifier.height(16.dp))
                }

                // Empty state
                if (filteredSites.isEmpty()) {
                    item {
                        Box(Modifier.fillMaxWidth().padding(vertical = 72.dp), Alignment.Center) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(
                                    "ᚠ",
                                    color = GoldDark.copy(0.35f),
                                    fontSize = 72.sp,
                                    fontFamily = CinzelFamily
                                )
                                Spacer(Modifier.height(10.dp))
                                Text(
                                    if (searchQuery.isEmpty()) "NO SEALS FORGED" else "NO MATCHES",
                                    color = TextSubtle,
                                    fontSize = 13.sp,
                                    fontFamily = CinzelFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    letterSpacing = 3.sp
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    if (searchQuery.isEmpty()) "Seal your first login with the + below."
                                    else "No site carries “$searchQuery”.",
                                    color = TextMuted,
                                    fontSize = 15.sp,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }

                // Staggered entrance on arrival; animateItem() makes search results
                // glide into their new positions while typing instead of snapping.
                itemsIndexed(filteredSites, key = { _, it -> it }) { idx, site ->
                    val count = groupedLogins[site]?.size ?: 0
                    LoginSiteRow(
                        siteName = site,
                        count = count,
                        modifier = Modifier
                            .animateItem(placementSpec = SentinelMotion.default())
                            .staggeredEntrance(idx + 2),
                        onClick = { onSiteClick(site) }
                    )
                    Spacer(Modifier.height(10.dp))
                }
            }

            // FAB — tucks away while scrolling down, springs back on the first pull up.
            Box(Modifier.align(Alignment.BottomEnd).padding(24.dp)) {
                AnimatedVisibility(
                    visible = scrollAware.visible,
                    enter = scaleIn(SentinelMotion.arrive(), initialScale = 0.5f) + fadeIn(SentinelMotion.default()),
                    exit = scaleOut(SentinelMotion.default(), targetScale = 0.5f) + fadeOut(SentinelMotion.default())
                ) {
                    PremiumFab(Icons.Default.Add, onAddClick)
                }
            }
        }
    }
}

/**
 * One site in the directory: black glass with a static gold hairline — a list
 * this long must not shimmer on every row. The site's own colour survives only as
 * tints: the left stripe, the avatar bubble and the count chip.
 */
@Composable
fun LoginSiteRow(siteName: String, count: Int, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val accent = remember(siteName) { siteColor(siteName) }
    val shape = RoundedCornerShape(16.dp)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .pressable(pressScale = 0.97f, onClick = onClick)
            .clip(shape)
            .background(Brush.linearGradient(listOf(ObsidianGlassTop, ObsidianGlassBottom)))
            .border(1.dp, GoldTarnished.copy(0.12f), shape)
            .drawBehind {
                drawRect(
                    Brush.verticalGradient(listOf(accent.copy(0.65f), accent.copy(0.12f))),
                    topLeft = Offset.Zero,
                    size = Size(3.dp.toPx(), size.height)
                )
            }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Avatar bubble with the site's initial
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(accent.copy(0.10f))
                .border(1.dp, accent.copy(0.32f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Text(
                siteName.take(1).uppercase(),
                color = accent,
                fontSize = 18.sp,
                fontWeight = FontWeight.ExtraBold,
                fontFamily = CinzelFamily
            )
        }

        Spacer(Modifier.width(14.dp))

        Column(Modifier.weight(1f)) {
            Text(
                siteName,
                color = TextParchment,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                "$count RECORD${if (count != 1) "S" else ""}",
                color = TextSubtle,
                fontSize = 10.sp,
                fontFamily = CinzelFamily,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 2.sp
            )
        }

        // Count chip
        if (count > 1) {
            Box(
                Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(accent.copy(0.10f))
                    .border(1.dp, accent.copy(0.25f), CircleShape),
                Alignment.Center
            ) {
                Text("$count", color = accent, fontSize = 12.sp, fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.width(8.dp))
        }

        Icon(Icons.Default.ChevronRight, null, tint = GoldTarnished.copy(0.45f), modifier = Modifier.size(18.dp))
    }
}
