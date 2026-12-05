package com.nikhil.sentinelx.desktop.snap

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import com.nikhil.sentinelx.desktop.core.cloud.LocalAccount
import com.nikhil.sentinelx.desktop.core.store.VaultStore
import com.nikhil.sentinelx.desktop.ui.AppState
import com.nikhil.sentinelx.desktop.ui.UnlockScreen
import com.nikhil.sentinelx.desktop.ui.theme.*
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import java.nio.file.Files
import kotlin.test.Test

/** Renders the three gate forms to /tmp/sc-gate-*.png at the default window size. */
class GateSnapshots {
    private fun snap(file: String, content: @Composable () -> Unit) {
        ImageComposeScene(1180, 730, Density(1f)) {
            MaterialTheme(typography = ObsidianTypography, colorScheme = darkColorScheme(primary = GoldTarnished, background = BackgroundDeep, surface = SurfaceStone)) {
                content()
            }
        }.use { scene ->
            var frame = scene.render(0)
            for (i in 1..60) frame = scene.render(i * 16_000_000L)
            File(file).writeBytes(frame.encodeToData(EncodedImageFormat.PNG)!!.bytes)
        }
    }

    @Test fun render() {
        val fresh = Files.createTempDirectory("sc-gate").toFile()
        val signedIn = Files.createTempDirectory("sc-gate2").toFile()
        try {
            snap("/tmp/sc-gate-signin.png") { UnlockScreen(AppState(VaultStore(fresh))) {} }
            snap("/tmp/sc-gate-create.png") { UnlockScreen(AppState(VaultStore(fresh)), startCreating = true) {} }
            LocalAccount.write(signedIn, LocalAccount("https://sentinelcloud.indraprasthaserver.in", "ray", true, "AAAA", "AAAA"))
            snap("/tmp/sc-gate-unlock.png") { UnlockScreen(AppState(VaultStore(signedIn))) {} }
        } finally {
            fresh.deleteRecursively(); signedIn.deleteRecursively()
        }
    }
}
