package com.nikhil.sentinelx.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.UUID

object ImageUtils {

    /**
     * 🛡️ THE VAULT SAVER
     * Copies an image into the app's private internal storage.
     * Returns ONLY the unique filename (e.g., "IMG_9a2b.webp").
     */
    fun saveToInternalVault(context: Context, uri: Uri): String? {
        return try {
            val inputStream: InputStream? = context.contentResolver.openInputStream(uri)
            val bitmap = BitmapFactory.decodeStream(inputStream)

            // 1. Create the private 'sentinel_vault' directory if it doesn't exist
            val vaultDir = File(context.filesDir, "sentinel_vault").apply { mkdirs() }

            // 2. Generate a unique filename to avoid overwriting
            val fileName = "IMG_${UUID.randomUUID()}.webp"
            val file = File(vaultDir, fileName)

            // 3. Save as WEBP (high quality, but efficient)
            val outputStream = FileOutputStream(file)
            bitmap.compress(Bitmap.CompressFormat.WEBP, 90, outputStream)

            outputStream.flush()
            outputStream.close()
            inputStream?.close()

            // 4. Return the name to be saved in the Room database
            fileName
        } catch (e: Exception) {
            Log.e("SENTINEL_X", "Vault Save Error: ${e.message}")
            null
        }
    }

    /**
     * 🛡️ THE VAULT RESOLVER
     * Converts a filename from the database back into a File for the UI to display.
     */
    fun resolveVaultFile(context: Context, fileName: String?): File? {
        if (fileName.isNullOrBlank()) return null
        // Check if the file exists in the private folder
        val file = File(File(context.filesDir, "sentinel_vault"), fileName)
        return if (file.exists()) file else null
    }
    // Add this inside your ImageUtils object
    fun saveBitmapToVault(context: Context, bitmap: Bitmap): String? {
        return try {
            val vaultDir = File(context.filesDir, "sentinel_vault").apply { mkdirs() }
            val fileName = "IMG_${UUID.randomUUID()}.webp"
            val file = File(vaultDir, fileName)

            val outputStream = FileOutputStream(file)
            bitmap.compress(Bitmap.CompressFormat.WEBP, 90, outputStream)
            outputStream.flush()
            outputStream.close()

            fileName
        } catch (e: Exception) {
            null
        }
    }
}