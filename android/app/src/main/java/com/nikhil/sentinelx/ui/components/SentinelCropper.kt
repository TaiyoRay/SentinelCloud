package com.nikhil.sentinelx.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.nikhil.sentinelx.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.min

// ─────────────────────────────────────────────────────────────────────────────
//  🪄 THE UNIFIED SENTINEL CROPPER (Supports Cards & Documents)
//
//  Previously this existed TWICE: a 4-param version with isDocumentMode in
//  TestCropScreen.kt, and a stale 3-param card-only copy in AddArtifactScreen.kt,
//  each with its own copy of the perspective engine. Different arities meant the
//  compiler accepted both as overloads, so it never surfaced as an error — it
//  just silently bound the artifact scanner to the card-only engine, which is why
//  ID documents came out cropped to card proportions (1000x630 instead of A4).
//
//  Both copies now live here. Do not re-declare either symbol in a screen file.
// ─────────────────────────────────────────────────────────────────────────────

@Composable
fun SentinelLaserCropper(
    imageUri: Uri,
    onCropConfirmed: (Uri) -> Unit,
    onCancel: () -> Unit,
    isDocumentMode: Boolean = false
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    val points = remember { mutableStateListOf<Offset>() }
    var draggingIdx by remember { mutableStateOf(-1) }

    val infiniteTransition = rememberInfiniteTransition(label = "LaserPulse")
    val pulseAlpha by infiniteTransition.animateFloat(
        initialValue = 0.4f, targetValue = 0.8f,
        animationSpec = infiniteRepeatable(tween(1200, easing = FastOutSlowInEasing), repeatMode = RepeatMode.Reverse), label = ""
    )

    LaunchedEffect(imageUri) {
        withContext(Dispatchers.IO) {
            val inputStream = context.contentResolver.openInputStream(imageUri)
            bitmap = BitmapFactory.decodeStream(inputStream)
        }
    }

    LaunchedEffect(containerSize) {
        if (containerSize != IntSize.Zero && points.isEmpty()) {
            val cx = containerSize.width / 2f
            val cy = containerSize.height / 2f

            // Proportions: Vertical for Documents, Horizontal for Cards
            val halfW = if (isDocumentMode) 200f else 250f
            val halfH = if (isDocumentMode) 300f else 150f

            points.addAll(listOf(
                Offset(cx - halfW, cy - halfH),
                Offset(cx + halfW, cy - halfH),
                Offset(cx + halfW, cy + halfH),
                Offset(cx - halfW, cy + halfH)
            ))
        }
    }
    BackHandler { onCancel() }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black).zIndex(2000f)) {
        Canvas(modifier = Modifier.fillMaxSize().onSizeChanged { containerSize = it }
            .pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = { offset ->
                        draggingIdx = points.indices.minByOrNull { (points[it] - offset).getDistance() } ?: -1
                    },
                    onDragEnd = { draggingIdx = -1 },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        if (draggingIdx != -1) points[draggingIdx] += dragAmount
                    }
                )
            }
        ) {
            bitmap?.let { btm ->
                val scale = min(size.width / btm.width, size.height / btm.height)
                val dW = btm.width * scale; val dH = btm.height * scale
                val offset = IntOffset(((size.width - dW) / 2).toInt(), ((size.height - dH) / 2).toInt())
                drawImage(btm.asImageBitmap(), dstOffset = offset, dstSize = IntSize(dW.toInt(), dH.toInt()))

                // 🪄 TACTICAL ZOOM LENS WITH CENTER CROSSHAIR
                if (draggingIdx != -1) {
                    val activePoint = points[draggingIdx]
                    val zoomRadius = 60.dp.toPx()
                    val zoomCenter = Offset(activePoint.x, activePoint.y - 280f)

                    clipPath(Path().apply { addOval(Rect(center = zoomCenter, radius = zoomRadius)) }) {
                        val zoomScale = 0.3f
                        val srcX = (activePoint.x - offset.x) / scale
                        val srcY = (activePoint.y - offset.y) / scale

                        drawImage(
                            btm.asImageBitmap(),
                            dstOffset = IntOffset((zoomCenter.x - zoomRadius).toInt(), (zoomCenter.y - zoomRadius).toInt()),
                            dstSize = IntSize((btm.width * scale * zoomScale).toInt(), (btm.height * scale * zoomScale).toInt()),
                            srcOffset = IntOffset(srcX.toInt() - 50, srcY.toInt() - 50),
                            srcSize = IntSize(100, 100)
                        )

                        // 🪄 THE CENTER DOT (Tactical Crosshair)
                        drawCircle(CyanGlow, radius = 2.dp.toPx(), center = zoomCenter)
                        drawCircle(CyanGlow.copy(0.4f), radius = 5.dp.toPx(), center = zoomCenter)
                    }

                    // Zoom Lens Brackets
                    drawCircle(GoldDark, radius = zoomRadius, center = zoomCenter, style = Stroke(3.dp.toPx()))
                    drawCircle(CyanGlow.copy(0.3f), radius = zoomRadius + 4.dp.toPx(), center = zoomCenter, style = Stroke(1.dp.toPx()))
                }

                // Grid Path
                val path = Path().apply {
                    moveTo(points[0].x, points[0].y)
                    lineTo(points[1].x, points[1].y)
                    lineTo(points[2].x, points[2].y)
                    lineTo(points[3].x, points[3].y)
                    close()
                }
                drawPath(path, CyanGlow.copy(alpha = pulseAlpha), style = Stroke(3.dp.toPx(), join = StrokeJoin.Round))

                // Tactical Runic Handles
                points.forEach { pos ->
                    drawCircle(GoldDark, 6.dp.toPx(), pos, style = Stroke(1.dp.toPx()))
                    drawCircle(CyanGlow, 3.dp.toPx(), pos)
                }
            }
        }

        Row(
            modifier = Modifier.align(Alignment.BottomCenter).padding(40.dp).fillMaxWidth(),
            Arrangement.spacedBy(16.dp)
        ) {
            Button(
                onClick = onCancel,
                modifier = Modifier.weight(1f).height(48.dp),
                colors = ButtonDefaults.buttonColors(containerColor = SurfaceStone),
                shape = CircleShape
            ) { Text("ABORT", color = TextMuted) }

            Button(
                onClick = {
                    val currentBitmap = bitmap ?: return@Button
                    scope.launch {
                        val resultUri = processPerspectiveCrop(context, currentBitmap, points, containerSize, isDocumentMode)
                        onCropConfirmed(resultUri)
                    }
                },
                modifier = Modifier.weight(1.2f).height(48.dp),
                colors = ButtonDefaults.buttonColors(containerColor = GoldDark),
                shape = CircleShape
            ) { Text("SEAL SCAN", color = BackgroundDeep, fontWeight = FontWeight.Bold) }
        }
    }
}

// 🪄 PERSPECTIVE ENGINE (Handles A4 vs Card Aspect Ratios)
suspend fun processPerspectiveCrop(
    context: Context,
    src: Bitmap,
    canvasPoints: List<Offset>,
    canvasSize: IntSize,
    isDocumentMode: Boolean
): Uri = withContext(Dispatchers.IO) {
    val scale = min(canvasSize.width.toFloat() / src.width, canvasSize.height.toFloat() / src.height)
    val offsetX = (canvasSize.width - src.width * scale) / 2f
    val offsetY = (canvasSize.height - src.height * scale) / 2f
    val srcPts = FloatArray(8)
    for (i in 0..3) {
        srcPts[i * 2] = (canvasPoints[i].x - offsetX) / scale
        srcPts[i * 2 + 1] = (canvasPoints[i].y - offsetY) / scale
    }

    val w = if (isDocumentMode) 842f else 1000f
    val h = if (isDocumentMode) 1191f else 630f

    val dstPts = floatArrayOf(0f, 0f, w, 0f, w, h, 0f, h)
    val matrix = Matrix()
    matrix.setPolyToPoly(srcPts, 0, dstPts, 0, 4)
    val cropped = Bitmap.createBitmap(w.toInt(), h.toInt(), Bitmap.Config.ARGB_8888)
    android.graphics.Canvas(cropped).drawBitmap(src, matrix, android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG))

    val file = File(context.cacheDir, "sentinel_crop_${System.currentTimeMillis()}.jpg")
    FileOutputStream(file).use { cropped.compress(Bitmap.CompressFormat.JPEG, 90, it) }
    Uri.fromFile(file)
}
