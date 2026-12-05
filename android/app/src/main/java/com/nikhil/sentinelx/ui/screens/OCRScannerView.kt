package com.nikhil.sentinelx.ui.screens

import android.util.Log
import androidx.annotation.OptIn
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.nikhil.sentinelx.ui.components.*
import com.nikhil.sentinelx.ui.theme.CyanGlow
import java.util.concurrent.Executors

@OptIn(ExperimentalGetImage::class)
@Composable
fun OCRScannerView(
    onNumberDetected: (String) -> Unit,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val cameraExecutor = remember { Executors.newSingleThreadExecutor() }
    val recognizer = remember { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }

    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { ctx ->
                val previewView = PreviewView(ctx).apply {
                    scaleType = PreviewView.ScaleType.FILL_CENTER
                }
                val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)

                cameraProviderFuture.addListener({
                    val cameraProvider = cameraProviderFuture.get()
                    val preview = Preview.Builder().build().also {
                        it.setSurfaceProvider(previewView.surfaceProvider)
                    }

                    val imageAnalyzer = ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build()
                        .also { analysis ->
                            analysis.setAnalyzer(cameraExecutor) { imageProxy ->
                                val mediaImage = imageProxy.image
                                if (mediaImage != null) {
                                    val image = InputImage.fromMediaImage(
                                        mediaImage,
                                        imageProxy.imageInfo.rotationDegrees
                                    )
                                    recognizer.process(image)
                                        .addOnSuccessListener { visionText ->
                                            val rawText = visionText.text
                                            val cleanText = rawText.replace(Regex("[\\s-]"), "")

                                            val bankMatch = Regex("\\d{16}").find(cleanText)
                                            val aadhaarMatch = Regex("\\d{12}").find(cleanText)
                                            val panMatch = Regex("[A-Z]{5}\\d{4}[A-Z]{1}").find(rawText.uppercase())

                                            when {
                                                bankMatch != null -> onNumberDetected(bankMatch.value)
                                                aadhaarMatch != null -> onNumberDetected(aadhaarMatch.value)
                                                panMatch != null -> onNumberDetected(panMatch.value)
                                            }
                                        }
                                        .addOnCompleteListener { imageProxy.close() }
                                } else {
                                    imageProxy.close()
                                }
                            }
                        }

                    try {
                        cameraProvider.unbindAll()
                        cameraProvider.bindToLifecycle(
                            lifecycleOwner,
                            CameraSelector.DEFAULT_BACK_CAMERA,
                            preview,
                            imageAnalyzer
                        )
                    } catch (e: Exception) {
                        Log.e("SentinelOCR", "Binding failed", e)
                    }
                }, ContextCompat.getMainExecutor(ctx))
                previewView
            },
            modifier = Modifier.fillMaxSize()
        )

        ScannerOverlay(onClose)
    }
}

@Composable
fun ScannerOverlay(onClose: () -> Unit) {
    Box(modifier = Modifier.fillMaxSize()) {
        // --- THE SCANNING FRAME ---
        Canvas(modifier = Modifier.fillMaxSize().padding(40.dp)) {
            val strokeWidth = 2.dp.toPx()
            drawRoundRect(
                color = CyanGlow,
                // Card Ratio: 1.58:1 (Standard ID/Bank Card)
                size = size.copy(height = size.width * 0.63f),
                topLeft = center.copy(x = 0f, y = center.y - (size.width * 0.31f)),
                style = Stroke(width = strokeWidth)
            )
        }

        // 🪄 FIXED POSITION: Moved text to bottom-center to avoid overlap with the frame
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 120.dp), // Pushes text below the capture rectangle
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "READY FOR CAPTURE",
                color = CyanGlow,
                fontSize = 14.sp,
                letterSpacing = 2.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "Supports Bank, Aadhaar, & PAN",
                color = CyanGlow.copy(alpha = 0.5f),
                fontSize = 10.sp,
                modifier = Modifier.padding(top = 4.dp)
            )
        }

        // --- CANCEL BUTTON ---
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 60.dp, end = 24.dp)
                .clickable { onClose() }
        ) {
            Text("CANCEL", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
    }
}