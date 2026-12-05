package com.nikhil.sentinelx.autofill

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nikhil.sentinelx.data.LoginEntity
import com.nikhil.sentinelx.data.SentinelDatabase
import com.nikhil.sentinelx.ui.components.SentinelSealButton
import com.nikhil.sentinelx.ui.components.SentinelTextField
import com.nikhil.sentinelx.ui.screens.SentinelPremiumField
import com.nikhil.sentinelx.ui.theme.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person

/**
 * The capture confirmation: Android caught credentials being submitted
 * somewhere, and this sheet asks the one question that matters — *is this the
 * right place to store it?* The site name is pre-filled from the domain or app
 * label but stays editable, and if the vault already holds this site+username
 * pair, the sheet says plainly that sealing will replace the old password
 * (the logins table REPLACEs on that unique pair — this makes the silent
 * overwrite loud).
 *
 * The write outlives this floating window: it runs on an application-scoped
 * job, so dismissing the sheet the instant after tapping SEAL cannot abort a
 * half-finished insert.
 */
class AutofillSaveActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)

        val prefillSite = intent.getStringExtra(EXTRA_SITE).orEmpty()
        val prefillUser = intent.getStringExtra(EXTRA_USERNAME).orEmpty()
        val prefillPass = intent.getStringExtra(EXTRA_PASSWORD).orEmpty()
        val source = intent.getStringExtra(EXTRA_SOURCE).orEmpty()

        if (prefillPass.isBlank()) { finish(); return }

        setContent {
            SentinelXTheme {
                SaveSheet(
                    prefillSite = prefillSite,
                    prefillUser = prefillUser,
                    prefillPass = prefillPass,
                    source = source,
                    onDismiss = { finish() }
                )
            }
        }
    }

    @androidx.compose.runtime.Composable
    private fun SaveSheet(
        prefillSite: String,
        prefillUser: String,
        prefillPass: String,
        source: String,
        onDismiss: () -> Unit
    ) {
        var site by remember { mutableStateOf(prefillSite) }
        var username by remember { mutableStateOf(prefillUser) }
        var password by remember { mutableStateOf(prefillPass) }
        var showPass by remember { mutableStateOf(false) }

        val appContext = applicationContext
        val existingLogins by produceState(initialValue = emptyList<LoginEntity>()) {
            value = runCatching {
                SentinelDatabase.getDatabase(appContext).loginDao().getAllLoginsSync()
            }.getOrDefault(emptyList())
        }
        val duplicate = existingLogins.firstOrNull {
            it.siteName.equals(site.trim(), ignoreCase = true) &&
                    it.username.equals(username.trim(), ignoreCase = true)
        }

        Box(
            Modifier
                .fillMaxSize()
                .background(ObsidianVoid.copy(0.78f)),
            Alignment.Center
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(20.dp)
                    .popIn()
                    .clip(RoundedCornerShape(24.dp))
                    .background(Brush.linearGradient(listOf(ObsidianGlassTop, ObsidianGlassBottom)))
                    .moltenEdge(24.dp, rest = GoldTarnished.copy(0.22f))
                    .padding(22.dp)
            ) {
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.Top) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "SEAL THIS LOGIN?",
                            style = TextStyle(brush = GoldInscription), fontSize = 17.sp,
                            fontWeight = FontWeight.ExtraBold, fontFamily = CinzelFamily, letterSpacing = 2.sp
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Captured from $source",
                            color = TextSubtle, fontSize = 15.sp
                        )
                    }
                    Text("ᚠ", color = GoldTarnished.copy(0.08f), fontSize = 40.sp, fontFamily = CinzelFamily)
                }

                Spacer(Modifier.height(18.dp))
                SentinelTextField(
                    value = site, onValueChange = { site = it },
                    label = "SITE / SERVICE", placeholder = "Where does this belong?"
                )
                Spacer(Modifier.height(12.dp))
                SentinelPremiumField(
                    value = username, onValueChange = { username = it },
                    label = "Username / Email", placeholder = "username",
                    leadingIcon = Icons.Default.Person
                )
                Spacer(Modifier.height(12.dp))
                SentinelPremiumField(
                    value = password, onValueChange = { password = it },
                    label = "Password", placeholder = "••••••••",
                    leadingIcon = Icons.Default.Lock,
                    isPassword = true,
                    showPassword = showPass,
                    onToggleVisibility = { showPass = !showPass }
                )

                if (duplicate != null) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "⚠ \"${duplicate.siteName}\" already holds a password for this username — " +
                                "sealing will replace it.",
                        color = AmberWarn, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(AmberWarn.copy(0.07f))
                            .border(1.dp, AmberWarn.copy(0.25f), RoundedCornerShape(10.dp))
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                    )
                }

                Spacer(Modifier.height(20.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "NOT NOW",
                        color = TextSubtle, fontSize = 12.sp, letterSpacing = 1.5.sp,
                        fontFamily = CinzelFamily, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .pressable(haptic = false, onClick = onDismiss)
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Box(Modifier.weight(1f)) {
                        SentinelSealButton(
                            label = if (duplicate != null) "REPLACE & SEAL" else "SEAL TO VAULT",
                            enabled = site.isNotBlank() && password.isNotBlank(),
                            onCommit = {
                                if (site.isBlank() || password.isBlank()) false
                                else {
                                    val entity = LoginEntity(
                                        id = duplicate?.id ?: 0,
                                        uid = duplicate?.uid,
                                        siteName = site.trim(),
                                        username = username.trim(),
                                        password = password
                                    )
                                    writeScope.launch {
                                        runCatching {
                                            SentinelDatabase.getDatabase(appContext)
                                                .loginDao().insertLogin(entity)
                                        }
                                    }
                                    true
                                }
                            },
                            onSealed = onDismiss
                        )
                    }
                }
            }
        }
    }

    companion object {
        const val EXTRA_SITE = "sentinel.autofill.SITE"
        const val EXTRA_USERNAME = "sentinel.autofill.USERNAME"
        const val EXTRA_PASSWORD = "sentinel.autofill.PASSWORD"
        const val EXTRA_SOURCE = "sentinel.autofill.SOURCE"

        /** Outlives the activity so a quick dismiss cannot cancel the insert. */
        private val writeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    }
}
