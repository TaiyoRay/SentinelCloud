package com.nikhil.sentinelx.autofill

import android.content.Intent
import android.os.Bundle
import android.service.autofill.Dataset
import android.view.WindowManager
import android.view.autofill.AutofillId
import android.view.autofill.AutofillManager
import android.view.autofill.AutofillValue
import android.widget.RemoteViews
import android.widget.Toast
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.nikhil.sentinelx.R
import com.nikhil.sentinelx.data.SentinelDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The gate between the vault and an autofill target. Invisible: the only UI is
 * the system biometric sheet over the app being filled. The credentials are
 * loaded and handed to the autofill framework only after authentication
 * succeeds; every other path — error, lockout, dismiss — returns CANCELED and
 * nothing leaves the vault.
 *
 * Mirrors the Seal's policy exactly: BIOMETRIC_STRONG or the device
 * credential, and no branch calls the success path without real
 * authentication.
 */
class AutofillAuthActivity : FragmentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)

        val loginId = intent.getIntExtra(EXTRA_LOGIN_ID, -1)
        val usernameIds = intent.getParcelableArrayListExtra<AutofillId>(EXTRA_USERNAME_IDS) ?: arrayListOf()
        val passwordIds = intent.getParcelableArrayListExtra<AutofillId>(EXTRA_PASSWORD_IDS) ?: arrayListOf()
        val requester = intent.getStringExtra(EXTRA_REQUESTER) ?: "unknown"

        if (loginId < 0 || (usernameIds.isEmpty() && passwordIds.isEmpty())) {
            finishCancelled(); return
        }

        val authenticators = BIOMETRIC_STRONG or DEVICE_CREDENTIAL
        if (BiometricManager.from(this).canAuthenticate(authenticators) !=
            BiometricManager.BIOMETRIC_SUCCESS
        ) {
            Toast.makeText(this, "Authentication unavailable — vault stays sealed.", Toast.LENGTH_SHORT).show()
            finishCancelled(); return
        }

        val prompt = BiometricPrompt(
            this,
            ContextCompat.getMainExecutor(this),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    deliver(loginId, usernameIds, passwordIds)
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    finishCancelled()
                }
            }
        )
        prompt.authenticate(
            BiometricPrompt.PromptInfo.Builder()
                .setTitle("SENTINEL CLOUD")
                .setSubtitle("Unseal login for $requester")
                .setAllowedAuthenticators(authenticators)
                .build()
        )
    }

    private fun deliver(loginId: Int, usernameIds: List<AutofillId>, passwordIds: List<AutofillId>) {
        lifecycleScope.launch(Dispatchers.IO) {
            val login = runCatching {
                SentinelDatabase.getDatabase(applicationContext).loginDao()
                    .getAllLoginsSync().firstOrNull { it.id == loginId }
            }.getOrNull()

            withContext(Dispatchers.Main) {
                if (login == null) {
                    finishCancelled()
                } else {
                    val presentation = RemoteViews(packageName, R.layout.autofill_dataset).apply {
                        setTextViewText(R.id.autofill_title, login.siteName)
                        setTextViewText(R.id.autofill_subtitle, login.username)
                    }
                    val dataset = Dataset.Builder().apply {
                        usernameIds.forEach {
                            setValue(it, AutofillValue.forText(login.username), presentation)
                        }
                        // OTP-only logins (and any legacy blank password) fill the
                        // username alone — writing "" would clear what the user typed.
                        if (login.password.isNotBlank()) passwordIds.forEach {
                            setValue(it, AutofillValue.forText(login.password), presentation)
                        }
                    }.build()
                    setResult(RESULT_OK, Intent().putExtra(AutofillManager.EXTRA_AUTHENTICATION_RESULT, dataset))
                    finish()
                }
            }
        }
    }

    private fun finishCancelled() {
        setResult(RESULT_CANCELED)
        finish()
    }

    companion object {
        const val EXTRA_LOGIN_ID = "sentinel.autofill.LOGIN_ID"
        const val EXTRA_USERNAME_IDS = "sentinel.autofill.USERNAME_IDS"
        const val EXTRA_PASSWORD_IDS = "sentinel.autofill.PASSWORD_IDS"
        const val EXTRA_REQUESTER = "sentinel.autofill.REQUESTER"
    }
}
