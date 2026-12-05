package com.nikhil.sentinelx

import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.WindowManager
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.compose.rememberNavController
import com.nikhil.sentinelx.data.CashBankHandoff
import com.nikhil.sentinelx.navigation.SentinelNavGraph
import com.nikhil.sentinelx.ui.theme.BackgroundDeep
import com.nikhil.sentinelx.ui.theme.SentinelXTheme
import com.nikhil.sentinelx.util.VaultCrypto
import com.nikhil.sentinelx.util.VaultEncryptionState
import com.nikhil.sentinelx.viewmodel.VaultViewModel
import kotlinx.coroutines.launch

class MainActivity : FragmentActivity() {

    private val viewModel: VaultViewModel by viewModels()

    // 🪄 Standard Launchers
    private val exportLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { it?.let { performExport(it) } }
    private val importLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let { performImport(it) } }

    // 🪄 Migration Launchers
    private val migrationExportLauncher = registerForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { it?.let { promptForPassword(it, isExport = true) } }
    private val migrationImportLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let { promptForPassword(it, isExport = false) } }

    /**
     * Names the file after what it holds.
     *
     * A pre-v8 build ignores the archive's `sections` tag and would treat a
     * logins-only file as a whole-vault backup, so the filename is the last thing
     * standing between the user and restoring one over a full install.
     */
    private fun suggestedArchiveName(): String =
        "Sentinel_${CashBankHandoff.fileStemOf(viewModel.transferScope)}_${System.currentTimeMillis()}.sxv"

    /** The sections a pending transfer covers: one, the cash & bank pair, or the whole vault. */
    private fun transferSections(): List<String> =
        CashBankHandoff.sectionsOf(viewModel.transferScope)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // 🛡️ Blocks screenshots, screen recording, and the app-switcher thumbnail.
        // Without this, passwords, CVVs and scanned ID documents are visible in the
        // recents preview and capturable by any screen-recording app.
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)

        // 🔒 Auto-lock. The biometric gate previously only ran on cold launch, so
        // home-then-return left the vault wide open. Re-arm whenever the whole
        // process goes to background; the nav graph sends us back to the Seal.
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStop(owner: LifecycleOwner) {
                viewModel.isLocked = true
            }
        })

        // The vault starts sealed — but only on genuine first creation. The
        // activity is recreated on every configuration change (rotation, dark
        // mode, split screen) while the ViewModel survives; sealing here
        // unconditionally threw the user back to the Seal mid-session for
        // flipping the theme. Backgrounding still locks via onStop above.
        if (savedInstanceState == null) {
            viewModel.isLocked = true
        }

        // The encryption migration now runs lazily on the first database open, on a
        // background thread, so it cannot be checked synchronously here. Observe the
        // outcome instead and warn only if it actually fell back to plaintext.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                VaultCrypto.encryptionState.collect { state ->
                    if (state == VaultEncryptionState.PLAINTEXT_FALLBACK) warnVaultUnencrypted()
                }
            }
        }

        setContent {
            SentinelXTheme {
                val navController = rememberNavController()
                Surface(modifier = Modifier.fillMaxSize(), color = BackgroundDeep) {
                    SentinelNavGraph(
                        navController = navController,
                        onBiometricPrompt = { showBiometricPrompt(it) },
                        onExportClick = { exportLauncher.launch(suggestedArchiveName()) },
                        onImportClick = { importLauncher.launch(arrayOf("*/*")) },
                        onMigrationExportClick = { migrationExportLauncher.launch(suggestedArchiveName()) },
                        onMigrationImportClick = { migrationImportLauncher.launch(arrayOf("*/*")) }
                    )
                }
            }
        }
    }

    // --- 🪄 STANDARD HARDWARE LOGIC ---

    private fun performExport(uri: Uri) {
        val sections = transferSections()
        viewModel.exportZipBackup(
            context = this,
            backupUri = uri,
            password = null,
            sections = sections,
            onSuccess = {
                viewModel.transferScope = null
                Toast.makeText(this, "Hardware Seal Created", Toast.LENGTH_SHORT).show()
            },
            onError = { Toast.makeText(this, "Seal Failed: $it", Toast.LENGTH_SHORT).show() }
        )
    }

    /**
     * Reads the archive and hands it to the confirmation sheet.
     *
     * No `confirmDestructiveRestore` here any more. That dialog existed because import
     * had exactly one behaviour — wipe everything — and the only protection possible
     * was asking twice. The sheet that replaces it shows what the archive holds, what
     * is already present, and lets the user choose Merge over Replace, which is a
     * better answer than a scarier prompt.
     */
    private fun performImport(uri: Uri) {
        viewModel.beginImport(
            context = this,
            backupUri = uri,
            password = null,
            onError = { Toast.makeText(this, it, Toast.LENGTH_LONG).show() }
        )
    }

    // --- 🪄 MIGRATION (PASSWORD) LOGIC ---

    private fun passwordField(hint: String) = EditText(this).apply {
        this.hint = hint
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
    }

    private fun promptForPassword(uri: Uri, isExport: Boolean) {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 0)
        }

        val input = passwordField("Password")
        container.addView(input)

        // Export gets a confirmation field — mistyping the password on export
        // produces an archive nobody can ever open.
        val confirm = if (isExport) passwordField("Confirm password").also { container.addView(it) } else null

        AlertDialog.Builder(this)
            .setTitle(if (isExport) "Set Migration Password" else "Enter Migration Password")
            .setMessage("This password is required to decrypt this archive on another device. It cannot be recovered.")
            .setView(container)
            .setPositiveButton("Confirm") { _, _ ->
                val pw = input.text.toString()

                when {
                    isExport && pw.length < MIN_PASSWORD_LENGTH ->
                        Toast.makeText(this, "Password must be at least $MIN_PASSWORD_LENGTH characters.", Toast.LENGTH_LONG).show()

                    isExport && pw != confirm?.text.toString() ->
                        Toast.makeText(this, "Passwords do not match.", Toast.LENGTH_LONG).show()

                    pw.isEmpty() ->
                        Toast.makeText(this, "Password required.", Toast.LENGTH_SHORT).show()

                    isExport -> performMigrationExport(uri, pw)

                    else -> performMigrationImport(uri, pw)
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun performMigrationExport(uri: Uri, password: String) {
        val sections = transferSections()
        viewModel.exportZipBackup(
            context = this,
            backupUri = uri,
            password = password,
            sections = sections,
            onSuccess = {
                viewModel.transferScope = null
                Toast.makeText(this, "Migration Seal Created", Toast.LENGTH_SHORT).show()
            },
            onError = { Toast.makeText(this, "Failed: $it", Toast.LENGTH_SHORT).show() }
        )
    }

    private fun performMigrationImport(uri: Uri, password: String) {
        viewModel.beginImport(
            context = this,
            backupUri = uri,
            password = password,
            onError = { Toast.makeText(this, it, Toast.LENGTH_LONG).show() }
        )
    }

    // --- 🛡️ THE SECURITY GATEKEEPER ---

    private fun showBiometricPrompt(onSuccess: () -> Unit) {
        val biometricManager = BiometricManager.from(this)
        val authenticators = BIOMETRIC_STRONG or DEVICE_CREDENTIAL

        when (biometricManager.canAuthenticate(authenticators)) {
            BiometricManager.BIOMETRIC_SUCCESS -> {
                val executor = ContextCompat.getMainExecutor(this)
                val biometricPrompt = BiometricPrompt(this, executor, object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                        viewModel.isLocked = false
                        onSuccess()
                    }
                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                        super.onAuthenticationError(errorCode, errString)
                        // 🛡️ Deliberately does NOT unlock. Every error path — including
                        // lockout after too many attempts — leaves the vault sealed.
                        Toast.makeText(this@MainActivity, "Auth Error: $errString", Toast.LENGTH_SHORT).show()
                    }
                })

                val promptInfo = BiometricPrompt.PromptInfo.Builder()
                    .setTitle("SENTINEL CLOUD")
                    .setSubtitle("Verify Identity to Unseal Vault")
                    // 🪄 If DEVICE_CREDENTIAL is allowed we CANNOT call setNegativeButtonText
                    .setAllowedAuthenticators(authenticators)
                    .build()

                biometricPrompt.authenticate(promptInfo)
            }

            BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> {
                // 🚨 WAS A FAIL-OPEN. The old code called onSuccess() here and in
                // every branch below, so a phone with no screen lock — or a sensor
                // that was merely busy — handed over the entire vault. A vault that
                // opens when authentication is unavailable is not a vault.
                promptDeviceSecuritySetup()
            }

            else -> {
                // HW_UNAVAILABLE / HW_NOT_PRESENT / SECURITY_UPDATE_REQUIRED / UNKNOWN.
                // HW_UNAVAILABLE in particular is transient, so this stays recoverable:
                // the user can retry, but nothing opens in the meantime.
                Toast.makeText(
                    this,
                    "Authentication unavailable. The vault stays sealed — try again in a moment.",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    /**
     * The encryption migration is written to fail safe — on any error it leaves the
     * original plaintext vault intact and the app keeps working. That is the right
     * behaviour for the data, but it must not be silent: a user who thinks the vault
     * is encrypted and is wrong makes worse decisions than one who knows.
     */
    private var unencryptedWarningShown = false

    private fun warnVaultUnencrypted() {
        if (unencryptedWarningShown) return
        unencryptedWarningShown = true

        AlertDialog.Builder(this)
            .setTitle("⚠ Vault Not Encrypted")
            .setMessage(
                "Sentinel Cloud could not encrypt the vault database, so it is still stored " +
                        "in plain text on this device.\n\n" +
                        "Your data is intact and the app works normally, but anything with " +
                        "filesystem access could read it.\n\n" +
                        "Check logcat for the tag SENTINEL_CRYPTO to see why."
            )
            .setPositiveButton("Continue", null)
            .show()
    }

    private fun promptDeviceSecuritySetup() {
        AlertDialog.Builder(this)
            .setTitle("Device Security Required")
            .setMessage(
                "Sentinel Cloud needs a screen lock or biometric enrolled before it can unseal the vault.\n\n" +
                        "Set up a PIN, pattern, password or fingerprint, then return here."
            )
            .setPositiveButton("Open Settings") { _, _ ->
                val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    Intent(Settings.ACTION_BIOMETRIC_ENROLL).putExtra(
                        Settings.EXTRA_BIOMETRIC_AUTHENTICATORS_ALLOWED,
                        BIOMETRIC_STRONG or DEVICE_CREDENTIAL
                    )
                } else {
                    Intent(Settings.ACTION_SECURITY_SETTINGS)
                }
                runCatching { startActivity(intent) }.onFailure {
                    startActivity(Intent(Settings.ACTION_SETTINGS))
                }
            }
            .setNegativeButton("Cancel", null)
            .setCancelable(false)
            .show()
    }

    private companion object {
        const val MIN_PASSWORD_LENGTH = 8
    }
}
