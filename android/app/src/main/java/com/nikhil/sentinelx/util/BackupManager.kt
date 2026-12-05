package com.nikhil.sentinelx.util

import android.content.Context
import android.net.Uri
import android.util.Log
import java.io.*
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

object BackupManager {

    /**
     * 🛡️ Resolves [fileName] inside [vaultDir], or returns null if it would escape.
     *
     * A ZIP entry name is arbitrary attacker-controlled text. Anything containing a
     * path separator, a parent reference, or an absolute path is rejected outright,
     * and the resolved canonical path is then verified to still sit under the vault
     * directory. Both checks are kept: the first is clear about intent, the second
     * catches encodings and symlink tricks the first would miss.
     */
    fun safeVaultFile(vaultDir: File, fileName: String): File? {
        if (fileName.isBlank()) return null
        if (fileName.contains('/') || fileName.contains('\\')) return null
        if (fileName == "." || fileName == "..") return null

        val candidate = File(vaultDir, fileName)
        val vaultPath = vaultDir.canonicalPath + File.separator
        val candidatePath = try { candidate.canonicalPath } catch (_: Exception) { return null }

        return if (candidatePath.startsWith(vaultPath)) candidate else null
    }

    /**
     * Packs the encrypted payload and the vault's images into a `.sxv`.
     *
     * [imageFilter] null means "every image in the vault folder", which is what a full
     * backup wants — it sweeps up blobs no record points at any more, so nothing is
     * silently lost. A *scoped* export passes the filenames its own records reference,
     * because a Notes-only archive shipping the photographs of somebody's ID cards
     * would be a leak dressed up as a feature.
     */
    fun createZipBackup(
        context: Context,
        jsonContent: String,
        backupUri: Uri,
        imageFilter: Set<String>? = null
    ): Boolean {
        return try {
            val vaultDir = File(context.filesDir, "sentinel_vault")
            context.contentResolver.openOutputStream(backupUri)?.use { outputStream ->
                // 🪄 THE FIX: BufferedOutputStream ensures data isn't lost during the write
                ZipOutputStream(BufferedOutputStream(outputStream)).use { zos ->
                    zos.setMethod(ZipOutputStream.DEFLATED)

                    // 1. Add JSON
                    val jsonEntry = ZipEntry("vault_data.json")
                    zos.putNextEntry(jsonEntry)
                    zos.write(jsonContent.toByteArray())
                    zos.closeEntry()

                    // 2. Add Images
                    if (vaultDir.exists()) {
                        vaultDir.listFiles()?.forEach { file ->
                            if (file.isFile && (imageFilter == null || file.name in imageFilter)) {
                                val imageEntry = ZipEntry("images/${file.name}")
                                zos.putNextEntry(imageEntry)
                                file.inputStream().use { it.copyTo(zos) }
                                zos.closeEntry()
                            }
                        }
                    }
                    // 🪄 THE FIX: Explicitly finish the ZIP structure before closing the stream
                    zos.finish()
                }
            }
            true
        } catch (e: Exception) {
            Log.e("SENTINEL_BACKUP", "Pack Error: ${e.message}")
            false
        }
    }

    /** Result of unpacking an archive: the encrypted JSON, plus images held aside. */
    data class RestorePayload(val encryptedJson: String, val stagingDir: File)

    private fun stagingDir(context: Context) = File(context.filesDir, "sentinel_restore_staging")

    /**
     * Promotes staged images into the live vault. Call ONLY after the database
     * transaction has committed.
     */
    fun commitStagedImages(context: Context, staging: File): Boolean = try {
        val vaultDir = File(context.filesDir, "sentinel_vault").apply { mkdirs() }
        staging.listFiles()?.forEach { file ->
            if (file.isFile) file.copyTo(File(vaultDir, file.name), overwrite = true)
        }
        staging.deleteRecursively()
        true
    } catch (e: Exception) {
        Log.e("SENTINEL_BACKUP", "Could not commit restored images: ${e.message}")
        false
    }

    /** Throws away staged images when a restore fails or is abandoned. */
    fun discardStagedImages(staging: File) {
        runCatching { staging.deleteRecursively() }
    }

    /**
     * Unpacks an archive WITHOUT touching the live vault.
     *
     * Images previously went straight into sentinel_vault/ before the database
     * transaction ran, so a wrong password or a rolled-back transaction left the
     * image folder holding the archive's pictures while the database still pointed
     * at the old ones. They now land in a staging directory and are only promoted
     * once the transaction commits — see VaultViewModel.restoreZipBackup.
     */
    fun restoreFromZip(context: Context, backupUri: Uri): RestorePayload? {
        var jsonResult: String? = null
        // Staging lives under filesDir, not cacheDir, so it shares a filesystem with
        // the vault and cannot be evicted by the OS mid-restore.
        val vaultDir = stagingDir(context).apply { deleteRecursively(); mkdirs() }

        return try {
            context.contentResolver.openInputStream(backupUri)?.use { inputStream ->
                ZipInputStream(BufferedInputStream(inputStream)).use { zis ->
                    var entry: ZipEntry? = zis.nextEntry
                    while (entry != null) {
                        when {
                            entry.name == "vault_data.json" -> {
                                // 🪄 THE FIX: Using reader().readText() carefully
                                jsonResult = zis.bufferedReader().readText()
                            }
                            entry.name.startsWith("images/") -> {
                                val fileName = entry.name.removePrefix("images/")
                                val destFile = safeVaultFile(vaultDir, fileName)

                                if (destFile == null) {
                                    // 🛡️ Zip Slip blocked. An entry named
                                    // "images/../../databases/sentinel_vault.db" would
                                    // otherwise escape the vault directory and overwrite
                                    // the live database — and the archive is an arbitrary
                                    // user-picked file, so it is fully attacker-controlled.
                                    Log.w("SENTINEL_BACKUP", "Rejected unsafe zip entry: ${entry.name}")
                                } else {
                                    // Use a temporary buffer to prevent file corruption during extraction
                                    FileOutputStream(destFile).use { fos ->
                                        val buffer = ByteArray(4096)
                                        var len: Int
                                        while (zis.read(buffer).also { len = it } > 0) {
                                            fos.write(buffer, 0, len)
                                        }
                                    }
                                }
                            }
                        }
                        zis.closeEntry()
                        entry = zis.nextEntry
                    }
                }
            }
            jsonResult?.let { RestorePayload(it, vaultDir) }
        } catch (e: Exception) {
            Log.e("SENTINEL_BACKUP", "Unpack Error: ${e.message}")
            discardStagedImages(vaultDir)
            null
        }
    }
}