package com.nikhil.sentinelx.util

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.core.graphics.drawable.toBitmap
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader

/** A UPI app on this phone. */
class UpiApp(val pkg: String, val label: String, val icon: ImageBitmap?)

/**
 * The hand-off to the phone's UPI apps. It is an ordinary intent: this app opens no
 * connection, holds no permission for it, and never learns more than what the UPI app
 * chooses to say when it closes. The PIN is typed there, never here.
 */
object UpiApps {

    /** Apps that answer `upi://pay`. Android only shows them because the manifest's <queries> asks for that. */
    fun installed(context: Context): List<UpiApp> {
        val pm = context.packageManager
        return pm.queryIntentActivities(Intent(Intent.ACTION_VIEW, Uri.parse("upi://pay")), 0)
            .distinctBy { it.activityInfo.packageName }
            .map { UpiApp(it.activityInfo.packageName, it.loadLabel(pm).toString(), runCatching { it.loadIcon(pm).toBitmap(96, 96).asImageBitmap() }.getOrNull()) }
            .sortedBy { it.label.lowercase() }
    }

    fun payIntent(link: String, app: UpiApp): Intent = Intent(Intent.ACTION_VIEW, Uri.parse(link)).setPackage(app.pkg)

    fun homeIntent(context: Context, app: UpiApp): Intent? = context.packageManager.getLaunchIntentForPackage(app.pkg)

    /** The text of a QR code in a picked photo, or null. Read in memory; the photo is not kept. */
    fun readQr(context: Context, photo: Uri): String? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(photo)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 1600) sample *= 2
        val bitmap: Bitmap = context.contentResolver.openInputStream(photo)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: return null
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        val source = RGBLuminanceSource(bitmap.width, bitmap.height, pixels)
        QRCodeReader().decode(BinaryBitmap(HybridBinarizer(source)), mapOf(DecodeHintType.TRY_HARDER to true)).text
    }.getOrNull()
}
