package com.nikhil.sentinelx.ui.screens

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.*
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nikhil.sentinelx.data.TransactionEntity
import com.nikhil.sentinelx.ui.components.*
import com.nikhil.sentinelx.ui.theme.*
import com.nikhil.sentinelx.util.SentinelHaptics
import com.nikhil.sentinelx.viewmodel.VaultViewModel
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.*

data class GraphPoint(val timestamp: Long, val balance: Double)

// Obsidian Court surfaces for the dashboard: black glass; the molten edge on the
// hero, the two value tiles and the graph — every other panel and row gets a
// static hairline, so no more than four edges ever sweep at once.
private val VisionGlass = Brush.linearGradient(listOf(ObsidianGlassTop, ObsidianGlassBottom))
private val VisionHairline = GoldTarnished.copy(alpha = 0.12f)

@Composable
fun WealthVisionScreen(
    vViewModel: VaultViewModel = viewModel(),
    onBack: () -> Unit
) {
    val transactions by vViewModel.allTransactions.collectAsState()
    val netBalance   by vViewModel.netBalance.collectAsState()

    val totalIn  = transactions.filter { it.isIncoming }.sumOf { it.amount }
    val totalOut = transactions.filter { !it.isIncoming }.sumOf { it.amount }
    val txCount  = transactions.size

    // Top 3 categories by spend
    val topCategories = remember(transactions) {
        transactions.groupBy { it.category }
            .mapValues { (_, list) -> list.sumOf { it.amount } }
            .entries.sortedByDescending { it.value }.take(4)
    }

    SentinelBackground {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
        ) {
            Spacer(Modifier.height(52.dp))

            // ── Header ─────────────────────────────────────────────────────
            Row(Modifier.fillMaxWidth().staggeredEntrance(0), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(42.dp)
                            .pressable(pressScale = 0.9f, onClick = onBack)
                            .clip(RoundedCornerShape(12.dp))
                            .background(VisionGlass)
                            .border(1.dp, GoldTarnished.copy(0.22f), RoundedCornerShape(12.dp)),
                        Alignment.Center
                    ) {
                        Icon(Icons.Default.ArrowBack, null, tint = GoldTarnished, modifier = Modifier.size(20.dp))
                    }
                    Spacer(Modifier.width(14.dp))
                    Column {
                        Text(
                            "WEALTH VISION",
                            style = TextStyle(brush = GoldInscription),
                            fontSize = 24.sp,
                            fontWeight = FontWeight.ExtraBold,
                            fontFamily = CinzelFamily,
                            letterSpacing = 1.5.sp,
                            maxLines = 1
                        )
                        Text("Financial Rune Analysis", color = TextSubtle, fontSize = 15.sp)
                    }
                }
                Text("ᚠ", color = GoldTarnished.copy(0.08f), fontSize = 38.sp, fontFamily = CinzelFamily)
            }

            Spacer(Modifier.height(20.dp))
            Box(Modifier.fillMaxWidth().height(1.dp).background(
                Brush.horizontalGradient(listOf(GoldTarnished.copy(0.4f), GoldDark.copy(0.1f), Color.Transparent))
            ))
            Spacer(Modifier.height(20.dp))

            if (transactions.isEmpty()) {
                // ── Empty state ────────────────────────────────────────────
                Box(Modifier.fillMaxWidth().height(300.dp), Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            "ᛚ",
                            modifier = Modifier.breathe(),
                            color = GoldDark.copy(0.35f),
                            fontSize = 72.sp,
                            fontFamily = CinzelFamily
                        )
                        Spacer(Modifier.height(14.dp))
                        Text(
                            "NO DATA TO FORGE",
                            color = TextSubtle, fontSize = 13.sp,
                            fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold, letterSpacing = 3.sp
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Add transactions to unlock the vision",
                            color = TextMuted, fontSize = 15.sp, textAlign = TextAlign.Center
                        )
                    }
                }
            } else {
                // ── 1. Net balance hero ────────────────────────────────────
                Box(Modifier.staggeredEntrance(1)) {
                    BalanceHeroCard(netBalance = netBalance, txCount = txCount)
                }

                Spacer(Modifier.height(12.dp))

                // ── 2. Income vs Expense stat tiles ───────────────────────
                Row(Modifier.fillMaxWidth().staggeredEntrance(2), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    VisionStatTile("TOTAL IN", totalIn, IncomeGreen, Icons.Default.ArrowDownward, Modifier.weight(1f), rune = "ᚠ", edgeOffset = 0.25f)
                    VisionStatTile("TOTAL OUT", totalOut, ExpenseRed, Icons.Default.ArrowUpward, Modifier.weight(1f), rune = "ᚦ", edgeOffset = 0.5f)
                }

                Spacer(Modifier.height(18.dp))

                // ── 3. Balance trend graph ─────────────────────────────────
                if (transactions.size >= 2) {
                    Column(Modifier.staggeredEntrance(3)) {
                        VisionSectionLabel("BALANCE TREND")
                        Spacer(Modifier.height(10.dp))
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(220.dp)
                                .clip(RoundedCornerShape(20.dp))
                                .background(VisionGlass)
                                .moltenEdge(20.dp, offset = 0.75f, rest = GoldTarnished.copy(0.16f))
                        ) {
                            AnimatedRunicGraph(transactions = transactions)
                        }
                    }
                    Spacer(Modifier.height(18.dp))
                }

                // ── 4. Income / Expense flow bar ───────────────────────────
                Column(Modifier.staggeredEntrance(4)) {
                    VisionSectionLabel("FLOW RATIO")
                    Spacer(Modifier.height(10.dp))
                    FlowRatioBar(totalIn = totalIn, totalOut = totalOut)
                }

                Spacer(Modifier.height(18.dp))

                // ── 5. Category breakdown ──────────────────────────────────
                if (topCategories.isNotEmpty()) {
                    Column(Modifier.staggeredEntrance(5)) {
                        VisionSectionLabel("CATEGORY BREAKDOWN")
                        Spacer(Modifier.height(10.dp))
                        CategoryBreakdownCard(categories = topCategories, total = totalOut.coerceAtLeast(1.0))
                    }
                    Spacer(Modifier.height(18.dp))
                }

                // ── 6. Recent activity mini-list ───────────────────────────
                Box(Modifier.staggeredEntrance(6)) { VisionSectionLabel("RECENT ACTIVITY") }
                Spacer(Modifier.height(10.dp))
                transactions.sortedByDescending { it.timestamp }.take(5).forEachIndexed { i, tx ->
                    Box(Modifier.staggeredEntrance(7 + i)) { MiniTransactionRow(tx) }
                    Spacer(Modifier.height(8.dp))
                }

                Spacer(Modifier.height(32.dp))
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
//  BALANCE HERO CARD
// ─────────────────────────────────────────────────────────────────────────────

@Composable
fun BalanceHeroCard(netBalance: Double, txCount: Int) {
    val isPos = netBalance >= 0
    val accent = if (isPos) IncomeGreen else ExpenseRed

    // Under-glow breathes on the shared clock; read only in draw.
    val reduce = rememberReduceMotion()
    val pulse = rememberClockPhase(2_800, frozen = reduce, swing = true)
    val shape = RoundedCornerShape(20.dp)

    // Gold odometer digits over the dark glass sheet; red only in deficit. The
    // trend bubble keeps the income/expense colour language.
    Box(
        Modifier.fillMaxWidth()
            .tiltOnTouch(4f)
            .clip(shape)
            .background(VisionGlass)
            .drawBehind {
                val glow = if (isPos) MoltenGold else ExpenseRed
                drawRect(
                    Brush.radialGradient(
                        listOf(glow.copy(0.05f + 0.05f * pulse.value), Color.Transparent),
                        center = Offset(size.width / 2, size.height),
                        radius = size.width * 0.7f
                    )
                )
                drawRect(
                    Brush.radialGradient(
                        listOf(GoldDim.copy(0.28f), Color.Transparent),
                        center = Offset(size.width * 0.15f, 0f),
                        radius = size.width * 0.6f
                    )
                )
            }
            .moltenEdge(20.dp, rest = GoldTarnished.copy(0.16f))
            .padding(24.dp)
    ) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    "NET BALANCE",
                    color = GoldTarnished, fontSize = 11.sp,
                    fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold, letterSpacing = 3.sp
                )
                Spacer(Modifier.height(8.dp))
                RollingMoneyText(
                    amount = abs(netBalance),
                    prefix = if (isPos) "₹" else "-₹",
                    style = TextStyle(
                        fontSize = 30.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    ),
                    color = if (isPos) GoldIce else ExpenseRed
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "$txCount TRANSACTIONS RECORDED",
                    color = TextSubtle, fontSize = 10.sp,
                    fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.width(12.dp))
            Box(
                Modifier.size(52.dp).clip(RoundedCornerShape(16.dp))
                    .background(accent.copy(0.1f))
                    .border(1.dp, accent.copy(0.25f), RoundedCornerShape(16.dp)),
                Alignment.Center
            ) {
                Icon(if (isPos) Icons.Default.TrendingUp else Icons.Default.TrendingDown, null, tint = accent, modifier = Modifier.size(26.dp))
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
//  VISION STAT TILE
// ─────────────────────────────────────────────────────────────────────────────

@Composable
fun VisionStatTile(
    label: String,
    amount: Double,
    color: Color,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    modifier: Modifier,
    rune: String? = null,
    edgeOffset: Float = 0f
) {
    ObsidianTile(label = label, modifier = modifier, rune = rune, edgeOffset = edgeOffset) {
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, null, tint = color, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(6.dp))
            RollingMoneyText(
                amount = amount,
                fractionDigits = 0,
                style = TextStyle(
                    fontSize = 16.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace
                ),
                color = color
            )
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
//  ANIMATED RUNIC GRAPH
// ─────────────────────────────────────────────────────────────────────────────

@Composable
fun AnimatedRunicGraph(transactions: List<TransactionEntity>) {
    val sortedTx = remember(transactions) { transactions.sortedBy { it.timestamp } }
    val graphData = remember(sortedTx) {
        var running = 0.0
        sortedTx.map { tx ->
            running += if (tx.isIncoming) tx.amount else -tx.amount
            GraphPoint(tx.timestamp, running)
        }
    }

    val minB   = graphData.minOf { it.balance }.toFloat()
    val maxB   = graphData.maxOf { it.balance }.toFloat()
    val yExtra = (maxB - minB).coerceAtLeast(100f) * 0.15f
    val yMin   = minB - yExtra
    val yMax   = maxB + yExtra
    val yRange = (yMax - yMin).coerceAtLeast(1f)

    val xMin   = graphData.first().timestamp
    val xMax   = graphData.last().timestamp
    val xRange = (xMax - xMin).coerceAtLeast(1L).toFloat()

    val reduce = rememberReduceMotion()

    // Draw-in: the molten line traces itself along its own length, the fill
    // following the tip. Lands drawn under reduced motion.
    val drawProgress = remember { Animatable(0f) }
    LaunchedEffect(graphData) {
        if (reduce) drawProgress.snapTo(1f)
        else { drawProgress.snapTo(0f); drawProgress.animateTo(1f, tween(1200, easing = EaseOutCubic)) }
    }

    // Ambient life on the shared clock (pulsing tip, shimmer across the fill),
    // read only inside the draw so it never recomposes.
    val dotPulse = rememberClockPhase(1_000, frozen = reduce, swing = true)
    val shimmer  = rememberClockPhase(2_500, frozen = reduce)

    // Axis and readout text in the house faces, measured once per data set.
    val measurer = rememberTextMeasurer(cacheSize = 16)
    val axisStyle  = remember { TextStyle(color = TextMuted, fontSize = 10.sp, fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold) }
    val zeroStyle  = remember { TextStyle(color = GoldTarnished, fontSize = 10.sp, fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold) }
    val valueStyle = remember { TextStyle(color = TextParchment, fontSize = 13.sp, fontFamily = CinzelFamily, fontWeight = FontWeight.Bold) }
    val dateStyle  = remember { TextStyle(color = TextSubtle, fontSize = 14.sp, fontFamily = CormorantFamily, fontWeight = FontWeight.SemiBold) }
    val axisLabels = remember(yMin, yRange, measurer) {
        (0..4).map { i -> measurer.measure("₹${(yMin + (i / 4f) * yRange).toInt()}", axisStyle) }
    }
    val zeroLabel = remember(measurer) { measurer.measure("₹0", zeroStyle) }

    val endsPositive = graphData.last().balance >= 0

    // ── Scrubbing: touch the graph and the crosshair follows the finger, one
    //    haptic tick per data point crossed. While touching, the chart owns
    //    the gesture; release lets the page scroll again.
    val view = LocalView.current
    var scrubIndex by remember(graphData) { mutableStateOf<Int?>(null) }
    val scrubDateFormat = remember { SimpleDateFormat("d MMM yy", Locale.getDefault()) }

    Canvas(
        Modifier.fillMaxSize().padding(start = 58.dp, end = 16.dp, top = 20.dp, bottom = 44.dp)
            .pointerInput(graphData) {
                fun indexAt(x: Float): Int {
                    val w = size.width.toFloat().coerceAtLeast(1f)
                    val target = xMin + (x.coerceIn(0f, w) / w * xRange).toLong()
                    return graphData.indices.minByOrNull { abs(graphData[it].timestamp - target) } ?: 0
                }
                awaitEachGesture {
                    val down = awaitFirstDown()
                    scrubIndex = indexAt(down.position.x)
                    SentinelHaptics.tick(view)
                    drag(down.id) { change ->
                        val next = indexAt(change.position.x)
                        if (next != scrubIndex) {
                            SentinelHaptics.tick(view)
                            scrubIndex = next
                        }
                        change.consume()
                    }
                    scrubIndex = null
                }
            }
    ) {
        val w = size.width; val h = size.height

        fun xOf(ts: Long)  = ((ts - xMin).toFloat() / xRange) * w
        fun yOf(bal: Double) = h - ((bal.toFloat() - yMin) / yRange) * h

        // ── Grid lines + axis ───────────────────────────────────────────────
        for (i in 0..4) {
            val frac = i.toFloat() / 4f
            val yPos = h - (frac * h)
            drawLine(GoldTarnished.copy(0.07f), Offset(0f, yPos), Offset(w, yPos), 0.5.dp.toPx())
            val label = axisLabels[i]
            drawText(label, topLeft = Offset(-8.dp.toPx() - label.size.width, yPos - label.size.height / 2f))
        }
        // Zero line if in range
        if (yMin < 0 && yMax > 0) {
            val zeroY = yOf(0.0)
            drawLine(
                GoldDark.copy(0.6f), Offset(0f, zeroY), Offset(w, zeroY), 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))
            )
            drawText(zeroLabel, topLeft = Offset(-8.dp.toPx() - zeroLabel.size.width, zeroY - zeroLabel.size.height))
        }

        // ── Paths: the full line, then the part drawn so far ────────────────
        val full = Path()
        val fillPath = Path()
        graphData.forEachIndexed { idx, pt ->
            val x = xOf(pt.timestamp); val y = yOf(pt.balance)
            if (idx == 0) {
                full.moveTo(x, y)
                fillPath.moveTo(x, h); fillPath.lineTo(x, y)
            } else {
                full.lineTo(x, y); fillPath.lineTo(x, y)
            }
        }
        fillPath.lineTo(xOf(graphData.last().timestamp), h); fillPath.close()

        val lastPoint = Offset(xOf(graphData.last().timestamp), yOf(graphData.last().balance))
        val progress = drawProgress.value
        val measure = PathMeasure().apply { setPath(full, false) }
        val length = measure.length
        val drawn: Path
        val tip: Offset
        if (progress >= 1f || length <= 0f) {
            drawn = full
            tip = lastPoint
        } else {
            drawn = Path().also { measure.getSegment(0f, length * progress, it, true) }
            val p = measure.getPosition(length * progress)
            tip = if (p.isSpecified) p else lastPoint
        }

        // ── Area fill, revealed up to the tip ───────────────────────────────
        clipRect(right = tip.x + 1f) {
            drawPath(fillPath, Brush.verticalGradient(listOf(MoltenGold.copy(0.22f), Color.Transparent), 0f, h))
            if (!reduce) {
                val sx = shimmer.value * w * 2f - w * 0.3f
                drawPath(
                    fillPath,
                    Brush.linearGradient(
                        listOf(Color.Transparent, GoldIce.copy(0.05f), Color.Transparent),
                        Offset(sx, 0f), Offset(sx + w * 0.3f, h)
                    )
                )
            }
        }

        // ── The molten line: soft under-glow, then the crisp stroke ─────────
        val lineW = 2.5.dp.toPx()
        drawPath(drawn, MoltenGold.copy(0.07f), style = Stroke(lineW * 5f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawPath(drawn, MoltenGold.copy(0.18f), style = Stroke(lineW * 2.4f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        drawPath(
            drawn,
            Brush.horizontalGradient(listOf(GoldTarnished, MoltenGold), 0f, w),
            style = Stroke(lineW, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )

        // ── Data point dots (sparse data only) — red below zero ─────────────
        if (graphData.size <= 20) {
            graphData.forEach { pt ->
                val x = xOf(pt.timestamp)
                if (x <= tip.x + 0.5f) {
                    drawCircle(if (pt.balance >= 0) GoldBright else ExpenseRed, 3.dp.toPx(), Offset(x, yOf(pt.balance)))
                }
            }
        }

        // ── Pulsing tip: gold while the vault ends in the black, red in deficit
        val tipColor = if (endsPositive) MoltenGold else ExpenseRed
        drawCircle(tipColor.copy(0.2f), (4f + 8f * dotPulse.value).dp.toPx(), tip)
        drawCircle(tipColor.copy(0.5f), 5.dp.toPx(), tip)
        drawCircle(GoldIce, 3.dp.toPx(), tip)

        // ── Scrub crosshair + glass readout ─────────────────────────────────
        scrubIndex?.let { idx ->
            val pt = graphData[idx.coerceIn(0, graphData.lastIndex)]
            val sxp = xOf(pt.timestamp); val syp = yOf(pt.balance)
            drawLine(GoldTarnished.copy(0.55f), Offset(sxp, 0f), Offset(sxp, h), 1.dp.toPx())
            drawCircle(GoldBright.copy(0.25f), 11.dp.toPx(), Offset(sxp, syp))
            drawCircle(GoldBright, 4.5.dp.toPx(), Offset(sxp, syp))

            val valueText = measurer.measure("₹${"%,.0f".format(pt.balance)}", valueStyle)
            val dateText = measurer.measure(scrubDateFormat.format(Date(pt.timestamp)), dateStyle)
            val padH = 8.dp.toPx(); val padV = 5.dp.toPx()
            val boxW = max(valueText.size.width, dateText.size.width) + padH * 2
            val boxH = valueText.size.height + dateText.size.height + padV * 2
            // Keep the readout inside the plot, whichever side has room.
            val onLeft = sxp > w * 0.6f
            val left = if (onLeft) sxp - 8.dp.toPx() - boxW else sxp + 8.dp.toPx()
            val top = -12.dp.toPx()
            drawRoundRect(ObsidianGlassBottom.copy(0.9f), Offset(left, top), Size(boxW, boxH), CornerRadius(8.dp.toPx()))
            drawRoundRect(GoldTarnished.copy(0.3f), Offset(left, top), Size(boxW, boxH), CornerRadius(8.dp.toPx()), style = Stroke(1.dp.toPx()))
            fun textX(width: Int) = if (onLeft) left + boxW - padH - width else left + padH
            drawText(valueText, topLeft = Offset(textX(valueText.size.width), top + padV))
            drawText(dateText, topLeft = Offset(textX(dateText.size.width), top + padV + valueText.size.height))
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
//  FLOW RATIO BAR
// ─────────────────────────────────────────────────────────────────────────────

@Composable
fun FlowRatioBar(totalIn: Double, totalOut: Double) {
    val total = (totalIn + totalOut).coerceAtLeast(1.0)
    val inFraction = (totalIn / total).toFloat().coerceIn(0f, 1f)

    val animFrac = remember { Animatable(0f) }
    LaunchedEffect(inFraction) { animFrac.animateTo(inFraction, tween(900, easing = EaseOutCubic)) }

    Box(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .background(VisionGlass)
            .border(1.dp, VisionHairline, RoundedCornerShape(16.dp))
            .padding(18.dp)
    ) {
        Column {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                Text(
                    "INCOME  ${"%,.0f".format(totalIn * 100 / total)}%",
                    color = IncomeGreen, fontSize = 11.sp,
                    fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp
                )
                Text(
                    "EXPENSE  ${"%,.0f".format(totalOut * 100 / total)}%",
                    color = ExpenseRed, fontSize = 11.sp,
                    fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp
                )
            }
            Spacer(Modifier.height(12.dp))
            // Segmented bar
            Box(
                Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(5.dp)).background(GoldTarnished.copy(0.08f))
            ) {
                Row(Modifier.fillMaxSize()) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(animFrac.value).clip(RoundedCornerShape(5.dp)).background(
                        Brush.horizontalGradient(listOf(IncomeGreen, IncomeGreen.copy(0.7f)))
                    ))
                    Box(Modifier.fillMaxHeight().fillMaxWidth().clip(RoundedCornerShape(5.dp)).background(
                        Brush.horizontalGradient(listOf(ExpenseRed.copy(0.7f), ExpenseRed))
                    ))
                }
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
//  CATEGORY BREAKDOWN
// ─────────────────────────────────────────────────────────────────────────────

@Composable
fun CategoryBreakdownCard(categories: List<Map.Entry<String, Double>>, total: Double) {
    val catColors = listOf(GoldTarnished, CyanGlow, PurpleMystic, AmberWarn, IncomeGreen)

    Box(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
            .background(VisionGlass)
            .border(1.dp, VisionHairline, RoundedCornerShape(16.dp))
            .padding(18.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            categories.forEachIndexed { idx, entry ->
                val fraction = (entry.value / total).toFloat().coerceIn(0f, 1f)
                val color = catColors[idx % catColors.size]

                val animFrac = remember(entry.key) { Animatable(0f) }
                LaunchedEffect(fraction) { animFrac.animateTo(fraction, tween(800 + idx * 100, easing = EaseOutCubic)) }

                Column {
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(8.dp).clip(CircleShape).background(color))
                            Spacer(Modifier.width(10.dp))
                            Text(
                                entry.key,
                                color = TextParchment, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                                maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "₹${"%,.0f".format(entry.value)}",
                            color = color, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, fontFamily = CinzelFamily
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(GoldTarnished.copy(0.08f))) {
                        Box(
                            Modifier.fillMaxHeight().fillMaxWidth(animFrac.value)
                                .clip(RoundedCornerShape(2.dp))
                                .background(Brush.horizontalGradient(listOf(color, color.copy(0.5f))))
                        )
                    }
                }
            }
        }
    }
}

// ─────────────────────────────────────────────────────────────────────────────
//  MINI TRANSACTION ROW  (recent activity)
// ─────────────────────────────────────────────────────────────────────────────

@Composable
fun MiniTransactionRow(tx: TransactionEntity) {
    val sdf   = SimpleDateFormat("dd MMM", Locale.getDefault())
    val color = if (tx.isIncoming) IncomeGreen else ExpenseRed
    val shape = RoundedCornerShape(14.dp)

    Row(
        Modifier.fillMaxWidth()
            .clip(shape)
            .background(VisionGlass)
            .border(1.dp, VisionHairline, shape)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(34.dp).clip(RoundedCornerShape(10.dp))
                .background(color.copy(0.1f))
                .border(1.dp, color.copy(0.22f), RoundedCornerShape(10.dp)),
            Alignment.Center
        ) {
            Icon(
                if (tx.isIncoming) Icons.Default.ArrowDownward else Icons.Default.ArrowUpward,
                null, tint = color, modifier = Modifier.size(16.dp)
            )
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(tx.title, color = TextParchment, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sdf.format(Date(tx.timestamp)), color = TextSubtle, fontSize = 14.sp)
        }
        Spacer(Modifier.width(8.dp))
        Text(
            "${if (tx.isIncoming) "+" else "-"}₹${"%,.0f".format(tx.amount)}",
            color = color, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, fontFamily = CinzelFamily,
            maxLines = 1
        )
    }
}

// ─────────────────────────────────────────────────────────────────────────────
//  SECTION LABEL
// ─────────────────────────────────────────────────────────────────────────────

@Composable
private fun VisionSectionLabel(text: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(5.dp).graphicsLayer { rotationZ = 45f }.background(GoldTarnished.copy(0.7f)))
        Spacer(Modifier.width(10.dp))
        Text(
            text,
            color = GoldTarnished, fontSize = 11.sp,
            fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold, letterSpacing = 3.sp
        )
        Spacer(Modifier.width(12.dp))
        Box(
            Modifier.weight(1f).height(1.dp).background(
                Brush.horizontalGradient(listOf(GoldTarnished.copy(0.3f), Color.Transparent))
            )
        )
    }
}

// Keep old name
@Composable
fun RunicStockGraph(transactions: List<TransactionEntity>) = AnimatedRunicGraph(transactions)
