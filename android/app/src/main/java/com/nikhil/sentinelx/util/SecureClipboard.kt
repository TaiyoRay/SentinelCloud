package com.nikhil.sentinelx.util

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PersistableBundle

/**
 * 🛡️ Clipboard writes for secret material.
 *
 * The plain Compose LocalClipboardManager has two problems for a vault:
 *   1. On Android 13+ the OS shows a preview toast containing the copied text
 *      unless the clip is flagged sensitive — so passwords were being rendered
 *      on screen at the moment of copying.
 *   2. The value then sits on the global clipboard indefinitely, readable by any
 *      app that gains focus, and on some devices synced to other machines.
 *
 * This flags the clip and clears it after a timeout — but only if it is still
 * ours, so we never wipe something the user copied afterwards.
 */
object SecureClipboard {

    private const val CLEAR_DELAY_MS = 30_000L

    fun copySensitive(context: Context, label: String, value: String) {
        val manager = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return

        val clip = ClipData.newPlainText(label, value)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            clip.description.extras = PersistableBundle().apply {
                putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
            }
        }
        manager.setPrimaryClip(clip)

        Handler(Looper.getMainLooper()).postDelayed({
            runCatching {
                val current = manager.primaryClip
                val stillOurs = current != null &&
                        current.itemCount > 0 &&
                        current.getItemAt(0).text?.toString() == value

                if (stillOurs) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        manager.clearPrimaryClip()
                    } else {
                        manager.setPrimaryClip(ClipData.newPlainText("", ""))
                    }
                }
            }
        }, CLEAR_DELAY_MS)
    }
}
