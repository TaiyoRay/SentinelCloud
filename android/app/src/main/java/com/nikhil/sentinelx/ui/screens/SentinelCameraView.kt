package com.nikhil.sentinelx.ui.screens

import android.net.Uri
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.nikhil.sentinelx.ui.components.*
import com.nikhil.sentinelx.ui.theme.*
import java.io.File
import java.util.concurrent.Executors

@Composable
fun SentinelCameraView(
    onImageCaptured: (Uri) -> Unit,
    onClose: () -> Unit,
    isDocumentMode: Boolean = false // 🪄 Determines if we show A4 Vertical or Card Horizontal
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val cameraExecutor = remember { Executors.newSingleThreadExecutor() }
    val previewView = remember { PreviewView(context) }
    val imageCapture = remember { ImageCapture.Builder().build() }

    val infiniteTransition = rememberInfiniteTransition(label = "LaserAnimation")
    val scanlineProgress by infiniteTransition.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(2500, easing = LinearEasing), RepeatMode.Reverse), label = "Scanline"
    )

    LaunchedEffect(Unit) {
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        cameraProviderFuture.addListener({
            val cameraProvider = cameraProviderFuture.get()
            val preview = Preview.Builder().build().also { it.setSurfaceProvider(previewView.surfaceProvider) }
            try {
                cameraProvider.unbindAll()
                cameraProvider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, imageCapture)
            } catch (e: Exception) { e.printStackTrace() }
        }, ContextCompat.getMainExecutor(context))
    }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())

        // 🪄 Tactical Scanner Overlay
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height

            // 🪄 DYNAMIC DIMENSIONS:
            // If Document: A4 Vertical Ratio (~1:1.41)
            // If Card: ID-1 Horizontal Ratio (~1.58:1)
            val rectW = if (isDocumentMode) w * 0.72f else w * 0.85f
            val rectH = if (isDocumentMode) rectW * 1.414f else rectW / 1.586f

            val left = (w - rectW) / 2f
            val top = if (isDocumentMode) (h - rectH) / 3f else (h - rectH) / 2.2f
            val right = left + rectW
            val bottom = top + rectH

            val bLen = 24.dp.toPx()

            // Tactical Runic Brackets
            val bracketPath = Path().apply {
                // Top Left
                moveTo(left, top + bLen); lineTo(left, top); lineTo(left + bLen, top)
                // Top Right
                moveTo(right - bLen, top); lineTo(right, top); lineTo(right, top + bLen)
                // Bottom Right
                moveTo(right, bottom - bLen); lineTo(right, bottom); lineTo(right - bLen, bottom)
                // Bottom Left
                moveTo(left + bLen, bottom); lineTo(left, bottom); lineTo(left, bottom - bLen)
            }

            // 🪄 LASER BRACKET EFFECTS
            drawPath(bracketPath, CyanGlow.copy(0.3f), style = Stroke(8.dp.toPx()))
            drawPath(bracketPath, CyanGlow, style = Stroke(2.dp.toPx()))

            // 🪄 MOVING SCANLINE
            val lineY = top + (rectH * scanlineProgress)
            drawLine(
                color = CyanGlow.copy(0.6f),
                start = Offset(left, lineY),
                end = Offset(right, lineY),
                strokeWidth = 2.dp.toPx()
            )
        }

        // --- UI CONTROLS ---

        // Capture Button
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 60.dp)
                .size(72.dp)
                .border(2.dp, GoldDark, CircleShape)
                .padding(6.dp)
                .clip(CircleShape)
                .background(GoldDark.copy(0.1f))
                .clickable {
                    val file = File(context.cacheDir, "sentinel_${System.currentTimeMillis()}.jpg")
                    val outputOptions = ImageCapture.OutputFileOptions.Builder(file).build()

                    imageCapture.takePicture(outputOptions, cameraExecutor,
                        object : ImageCapture.OnImageSavedCallback {
                            override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                                onImageCaptured(Uri.fromFile(file))
                            }
                            override fun onError(e: ImageCaptureException) {
                                e.printStackTrace()
                            }
                        }
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            Box(modifier = Modifier.size(44.dp).background(GoldDark, CircleShape))
        }

        // Abort Control
        Text(
            text = "ABORT",
            color = Color.White.copy(0.5f),
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(40.dp)
                .clickable { onClose() },
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 2.sp
        )
    }
}