package com.nikhil.sentinelx.autofill

import android.app.PendingIntent
import android.app.assist.AssistStructure
import android.content.Intent
import android.os.Build
import android.os.CancellationSignal
import android.service.autofill.AutofillService
import android.service.autofill.Dataset
import android.service.autofill.FillCallback
import android.service.autofill.FillRequest
import android.service.autofill.FillResponse
import android.service.autofill.SaveCallback
import android.service.autofill.SaveInfo
import android.service.autofill.SaveRequest
import android.util.Log
import android.widget.RemoteViews
import com.nikhil.sentinelx.R
import com.nikhil.sentinelx.data.LoginEntity
import com.nikhil.sentinelx.data.SentinelDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * SentinelX as the device's autofill provider.
 *
 * Fill: when another app or a browser shows a login form, the vault's matching
 * logins appear as locked suggestions. Every dataset is authenticated — tapping
 * one launches [AutofillAuthActivity], and the credentials leave the vault only
 * after biometrics pass. Nothing is ever placed in a FillResponse in the clear.
 *
 * Save: when the user submits credentials the vault doesn't hold, the system's
 * "Save with SentinelX?" bar leads to [AutofillSaveActivity], where the site
 * name is confirmed (and editable) before anything is written.
 *
 * Offline guarantee: the framework is on-device OS IPC. This service opens no
 * sockets, adds no permissions (BIND_AUTOFILL_SERVICE is the system's right to
 * bind to us, not ours to do anything), and never logs credential values.
 */
class SentinelAutofillService : AutofillService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onDestroy() {
        super.onDestroy()
        scope.cancel()
    }

    override fun onFillRequest(
        request: FillRequest,
        cancellationSignal: CancellationSignal,
        callback: FillCallback
    ) {
        val structure = request.fillContexts.lastOrNull()?.structure
            ?: return callback.onSuccess(null)
        val requesterPackage = structure.activityComponent?.packageName ?: ""

        // Never offer to fill our own screens.
        if (requesterPackage == packageName) return callback.onSuccess(null)

        val work = scope.launch {
            val response = runCatching { buildFillResponse(structure, requesterPackage) }
                .onFailure { Log.w(TAG, "fill request failed: ${it.javaClass.simpleName}") }
                .getOrNull()
            runCatching { callback.onSuccess(response) }
        }
        cancellationSignal.setOnCancelListener { work.cancel() }
    }

    private fun buildFillResponse(structure: AssistStructure, requesterPackage: String): FillResponse? {
        val parsed = AutofillParser.parse(structure)
        val form = parsed.form
        if (!form.fillable) return null

        val usernameField = form.usernameForFill(parsed.ordered)
        val passwordIds = form.passwordFields.map { it.id }
        val fillIds = (listOfNotNull(usernameField?.id) + passwordIds).distinct()
        if (fillIds.isEmpty()) return null

        val matches =
            if (AutofillMatcher.isBrowser(requesterPackage) && form.webDomain.isNullOrBlank()) {
                // Inside a browser only the page's domain identifies the site;
                // without it, offering anything risks filling the wrong page.
                emptyList()
            } else {
                runCatching {
                    SentinelDatabase.getDatabase(applicationContext).loginDao().getAllLoginsSync()
                }.getOrDefault(emptyList())
                    .filter { AutofillMatcher.matches(it.siteName, form.webDomain, requesterPackage) }
                    .take(MAX_DATASETS)
            }

        val requesterLabel = form.webDomain ?: requesterPackage
        val builder = FillResponse.Builder()

        matches.forEach { login ->
            val dataset = Dataset.Builder()
            // Locked placeholders: values stay null until biometrics pass.
            fillIds.forEach { id -> dataset.setValue(id, null, presentationFor(login)) }
            dataset.setAuthentication(
                authIntentSender(login, usernameField?.id?.let { arrayListOf(it) } ?: arrayListOf(),
                    ArrayList(passwordIds), requesterLabel)
            )
            builder.addDataset(dataset.build())
        }

        // Offer to capture only when a password field is present — a lone
        // username field would make the save bar pure noise.
        var hasSaveInfo = false
        if (passwordIds.isNotEmpty()) {
            val required = passwordIds.toTypedArray()
            val save = SaveInfo.Builder(
                SaveInfo.SAVE_DATA_TYPE_USERNAME or SaveInfo.SAVE_DATA_TYPE_PASSWORD,
                required
            )
            usernameField?.let { save.setOptionalIds(arrayOf(it.id)) }
            // Web pages usually navigate away instead of committing the form.
            if (!form.webDomain.isNullOrBlank()) {
                save.setFlags(SaveInfo.FLAG_SAVE_ON_ALL_VIEWS_INVISIBLE)
            }
            builder.setSaveInfo(save.build())
            hasSaveInfo = true
        }

        if (matches.isEmpty() && !hasSaveInfo) return null
        return builder.build()
    }

    private fun presentationFor(login: LoginEntity): RemoteViews =
        RemoteViews(packageName, R.layout.autofill_dataset).apply {
            setTextViewText(R.id.autofill_title, login.siteName)
            setTextViewText(R.id.autofill_subtitle, login.username)
        }

    private fun authIntentSender(
        login: LoginEntity,
        usernameIds: ArrayList<android.view.autofill.AutofillId>,
        passwordIds: ArrayList<android.view.autofill.AutofillId>,
        requesterLabel: String
    ): android.content.IntentSender {
        val intent = Intent(this, AutofillAuthActivity::class.java).apply {
            putExtra(AutofillAuthActivity.EXTRA_LOGIN_ID, login.id)
            putParcelableArrayListExtra(AutofillAuthActivity.EXTRA_USERNAME_IDS, usernameIds)
            putParcelableArrayListExtra(AutofillAuthActivity.EXTRA_PASSWORD_IDS, passwordIds)
            putExtra(AutofillAuthActivity.EXTRA_REQUESTER, requesterLabel)
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
        return PendingIntent.getActivity(this, login.id, intent, flags).intentSender
    }

    override fun onSaveRequest(request: SaveRequest, callback: SaveCallback) {
        val structure = request.fillContexts.lastOrNull()?.structure
            ?: return callback.onSuccess()
        val requesterPackage = structure.activityComponent?.packageName ?: ""

        scope.launch {
            val parsed = runCatching { AutofillParser.parse(structure) }.getOrNull()
            val form = parsed?.form
            val password = form?.passwordFields?.firstNotNullOfOrNull { it.value }
            if (form == null || password.isNullOrBlank()) {
                runCatching { callback.onSuccess() }
                return@launch
            }
            val username = form.usernameForFill(parsed.ordered)?.value
                ?: form.usernameFields.firstNotNullOfOrNull { it.value }.orEmpty()

            val appLabel = runCatching {
                packageManager.getApplicationLabel(
                    packageManager.getApplicationInfo(requesterPackage, 0)
                ).toString()
            }.getOrNull()

            val intent = Intent(this@SentinelAutofillService, AutofillSaveActivity::class.java).apply {
                putExtra(AutofillSaveActivity.EXTRA_SITE,
                    AutofillMatcher.suggestedSiteName(form.webDomain, requesterPackage, appLabel))
                putExtra(AutofillSaveActivity.EXTRA_USERNAME, username)
                putExtra(AutofillSaveActivity.EXTRA_PASSWORD, password)
                putExtra(AutofillSaveActivity.EXTRA_SOURCE, form.webDomain ?: requesterPackage)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }

            runCatching {
                if (Build.VERSION.SDK_INT >= 28) {
                    val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                            (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                    val sender = PendingIntent
                        .getActivity(this@SentinelAutofillService, SAVE_REQUEST_CODE, intent, flags)
                        .intentSender
                    callback.onSuccess(sender)
                } else {
                    // Pre-28 there is no IntentSender variant; background activity
                    // launches were still permitted then.
                    callback.onSuccess()
                    startActivity(intent)
                }
            }
        }
    }

    private companion object {
        const val TAG = "SENTINEL_AUTOFILL"
        const val MAX_DATASETS = 5
        const val SAVE_REQUEST_CODE = 9101
    }
}
