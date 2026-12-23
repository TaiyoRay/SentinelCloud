package com.nikhil.sentinelx.navigation

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.navArgument
import android.widget.Toast
import androidx.compose.ui.platform.LocalContext
import com.nikhil.sentinelx.data.BillEntity
import com.nikhil.sentinelx.data.upiLink
import com.nikhil.sentinelx.util.UpiApp
import com.nikhil.sentinelx.util.UpiApps
import com.nikhil.sentinelx.ui.components.ImportConfirmSheet
import com.nikhil.sentinelx.ui.components.PaymentCheckCard
import com.nikhil.sentinelx.ui.components.CloudPasswordSheet
import com.nikhil.sentinelx.ui.components.cloudAgo
import com.nikhil.sentinelx.cloud.PhoneCloud
import com.nikhil.sentinelx.ui.screens.*
import com.nikhil.sentinelx.ui.theme.ObsidianMotion
import com.nikhil.sentinelx.data.folderKey
import com.nikhil.sentinelx.data.isOverdue
import com.nikhil.sentinelx.data.isPaid
import com.nikhil.sentinelx.ui.theme.SealCurtain
import com.nikhil.sentinelx.viewmodel.VaultViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

sealed class Screen(val route: String) {
    object Seal           : Screen("seal")
    object Vault          : Screen("vault")
    object Logins         : Screen("logins")
    object AddLogin       : Screen("add_login")
    object Cards          : Screen("cards")
    object AddArtifact    : Screen("add_artifact")
    object ArtifactDetail : Screen("artifact_detail")
    object Prophecies     : Screen("prophecies")
    object ProphecyRead   : Screen("prophecy_read")
    object ProphecyForge  : Screen("prophecy_forge")
    object Ledger         : Screen("ledger")
    object WealthForge    : Screen("wealth_forge")
    object WealthVision   : Screen("wealth_vision")
    object ChronicleLibrary : Screen("chronicle_library")
    object AddChronicle   : Screen("add_chronicle")
    object AccountChamber : Screen("account_chamber")
    object BillsBook       : Screen("bills")
    object BillForge       : Screen("bill_forge")
    object CashBankHandoff : Screen("cash_bank_handoff")
    object CloudAccount    : Screen("cloud_account")

    object LoginDetail : Screen("login_detail/{siteName}") {
        fun createRoute(siteName: String) = "login_detail/$siteName"
    }
}

// ─── The spatial system ──────────────────────────────────────────────────────
//
// Navigation is a place, so every move keeps its geometry, and back always
// retraces the exact path forward took:
//
//   · Deeper into the hierarchy: the new screen slides in from the right; the
//     old one parallaxes a third of the way left and dims beneath it. Popping
//     mirrors it — the covered screen slides back from the left, the popped
//     one exits right.
//   · Editors and readers are sheets: they rise from the bottom and fall back
//     down, while the screen underneath is pushed back (scale + dim) instead
//     of sliding sideways — a sheet covers a place, it doesn't move it.
//   · The Seal is a gate, not a sibling. Unsealing cuts straight to the Vault,
//     which opens under SealCurtain — the Seal's last frame split down the
//     middle and pulled to the edges (Obsidian Court). Locking descends the
//     Seal onto a receding screen.
//
// Everything runs on interruptible springs (damping 1.0, response ≈ 0.35 s),
// which is also what lets the Android 14 predictive-back gesture drag the pop
// transition in real time and release it in either direction.

/** Routes that present as sheets rising over their parent. */
private val sheetRoutes = setOf(
    Screen.AddLogin.route,
    Screen.AddArtifact.route,
    Screen.AddChronicle.route,
    Screen.ProphecyForge.route,
    Screen.ProphecyRead.route,
    Screen.WealthForge.route,
    Screen.BillForge.route
)

private val navSlide: FiniteAnimationSpec<IntOffset> =
    spring(dampingRatio = 1f, stiffness = 340f, visibilityThreshold = IntOffset.VisibilityThreshold)
private val navFloat: FiniteAnimationSpec<Float> =
    spring(dampingRatio = 1f, stiffness = 340f)

private fun AnimatedContentTransitionScope<NavBackStackEntry>.sentinelEnter(): EnterTransition {
    val target = targetState.destination.route
    return when {
        // Out of the Seal: a hard cut. The Vault opens with SealCurtain drawing the
        // Seal's final frame and splitting it apart, so no transition is wanted here.
        initialState.destination.route == Screen.Seal.route ->
            EnterTransition.None
        target in sheetRoutes ->
            slideInVertically(navSlide) { it }
        // The Seal descending on lock.
        target == Screen.Seal.route ->
            fadeIn(navFloat) + scaleIn(initialScale = 1.08f, animationSpec = navFloat)
        else ->
            slideInHorizontally(navSlide) { it }
    }
}

private fun AnimatedContentTransitionScope<NavBackStackEntry>.sentinelExit(): ExitTransition {
    val target = targetState.destination.route
    return when {
        // The unseal: see sentinelEnter — the curtain takes over on the next frame.
        initialState.destination.route == Screen.Seal.route ->
            ExitTransition.None
        // Locking: content recedes under the descending Seal.
        target == Screen.Seal.route ->
            scaleOut(targetScale = 0.96f, animationSpec = navFloat) + fadeOut(navFloat)
        // A sheet is rising over this screen: push it back, don't move it.
        target in sheetRoutes ->
            scaleOut(targetScale = 0.94f, animationSpec = navFloat) +
                    fadeOut(navFloat, targetAlpha = 0.55f)
        else ->
            slideOutHorizontally(navSlide) { -it / 3 } + fadeOut(navFloat, targetAlpha = 0.4f)
    }
}

private fun AnimatedContentTransitionScope<NavBackStackEntry>.sentinelPopEnter(): EnterTransition =
    if (initialState.destination.route in sheetRoutes)
        // The sheet fell away: this screen comes forward again.
        scaleIn(initialScale = 0.94f, animationSpec = navFloat) +
                fadeIn(navFloat, initialAlpha = 0.55f)
    else
        slideInHorizontally(navSlide) { -it / 3 } + fadeIn(navFloat, initialAlpha = 0.4f)

private fun AnimatedContentTransitionScope<NavBackStackEntry>.sentinelPopExit(): ExitTransition =
    if (initialState.destination.route in sheetRoutes)
        slideOutVertically(navSlide) { it }
    else
        slideOutHorizontally(navSlide) { it }

@Composable
fun SentinelNavGraph(
    navController: NavHostController,
    onBiometricPrompt: (onSuccess: () -> Unit) -> Unit,
    onExportClick: (Context) -> Unit,
    onImportClick: () -> Unit,
    onMigrationExportClick: (Context) -> Unit,
    onMigrationImportClick: () -> Unit,
    vViewModel: VaultViewModel = viewModel()
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var showAccountForge by remember { mutableStateOf(false) }
    // Set on unseal, cleared by the curtain once its halves have left the screen.
    var playCurtain by remember { mutableStateOf(false) }

    // 🔒 AUTO-LOCK
    // MainActivity flips isLocked when the process backgrounds. Snap back to the
    // Seal and clear the back stack so the unlocked screens cannot be reached with
    // the back gesture.
    val currentRoute = navController.currentBackStackEntryAsState().value?.destination?.route
    LaunchedEffect(vViewModel.isLocked, currentRoute) {
        if (vViewModel.isLocked && currentRoute != null && currentRoute != Screen.Seal.route) {
            navController.navigate(Screen.Seal.route) {
                popUpTo(navController.graph.startDestinationId) { inclusive = true }
                launchSingleTop = true
            }
        }
    }

    // Above the NavHost so it renders over whichever screen started the import, and
    // survives the screen behind it recomposing. Draws nothing until an archive has
    // actually been unsealed.
    ImportConfirmSheet(vViewModel) { message ->
        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
    }

    // 💸 PAYING A BILL. Registered here, above every screen, because leaving for the UPI
    // app seals the vault and tears the bills screen down before the answer comes back.
    val upiLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        // Another app's extras: a malformed parcel must not crash the vault.
        vViewModel.onUpiResponse(runCatching { result.data?.getStringExtra("response") }.getOrNull())
    }
    fun runUpiErrand(bill: BillEntity, app: UpiApp, errand: UpiErrand) {
        runCatching {
            if (errand == UpiErrand.PAY) upiLauncher.launch(UpiApps.payIntent(bill.upiLink()!!, app))
            else context.startActivity(UpiApps.homeIntent(context, app)!!)
        }.onSuccess {
            vViewModel.leavingFor(bill, app.label, autopay = errand == UpiErrand.SET_UP_AUTOPAY)
        }.onFailure {
            Toast.makeText(context, "${app.label} didn't open", Toast.LENGTH_LONG).show()
        }
    }
    // Never over the Seal: it names a payee and an amount.
    if (!vViewModel.isLocked && currentRoute != Screen.Seal.route) vViewModel.paymentCheck?.let { c ->
        Dialog(onDismissRequest = { vViewModel.answerPaymentCheck(false) }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            PaymentCheckCard(c.title, c.amount, c.app, c.autopay, c.outcome) { vViewModel.answerPaymentCheck(it) }
        }
    }

    NavHost(
        navController        = navController,
        startDestination     = Screen.Seal.route,
        enterTransition      = { sentinelEnter() },
        exitTransition       = { sentinelExit() },
        popEnterTransition   = { sentinelPopEnter() },
        popExitTransition    = { sentinelPopExit() }
    ) {

        // ── 1. SEAL (Lock screen) ─────────────────────────────────────────────
        composable(Screen.Seal.route) {
            val cloud = vViewModel.cloud
            // Opens the vault: the unseal flash, then the cut to the curtain.
            val openVault: (() -> Unit) -> Unit = { onAnimationTrigger ->
                onAnimationTrigger()
                scope.launch {
                    // Let the sigil's flash finish, then cut to the curtain.
                    delay(ObsidianMotion.SEAL_FLASH_MS.toLong())
                    playCurtain = true
                    navController.navigate(Screen.Vault.route) {
                        popUpTo(Screen.Seal.route) { inclusive = true }
                    }
                }
            }
            // Set while the account password is being asked for (fingerprints changed).
            var passwordFor by remember { mutableStateOf<(() -> Unit)?>(null) }

            if (cloud.account == null) {
                // No account on this phone yet: the gate is sign-in, not the Seal.
                CloudGateScreen(cloud) {
                    vViewModel.isLocked = false
                    navController.navigate(Screen.Vault.route) {
                        popUpTo(Screen.Seal.route) { inclusive = true }
                    }
                }
            } else {
                SealScreen(
                    onUnsealRequest = { onAnimationTrigger ->
                        if (cloud.passwordRequired()) {
                            // The promise: password again whenever the fingerprints change.
                            passwordFor = onAnimationTrigger
                        } else {
                            onBiometricPrompt { openVault(onAnimationTrigger) }
                        }
                    }
                )
            }
            passwordFor?.let { trigger ->
                CloudPasswordSheet(
                    cloud = cloud,
                    onUnsealed = {
                        passwordFor = null
                        vViewModel.isLocked = false
                        openVault(trigger)
                    },
                    onDismiss = { passwordFor = null }
                )
            }
        }

        // ── 2. VAULT DASHBOARD ────────────────────────────────────────────────
        composable(Screen.Vault.route) {
            // The hand-off tile shows only while the moved books still hold records.
            val cashEntries by vViewModel.allCashEntries.collectAsState()
            val bankTxns by vViewModel.allBankTxns.collectAsState()
            // The dashboard's figures. Notes in sealed folders are not counted: a sealed
            // folder hides its notes everywhere, and a count is a disclosure too.
            val loginCount by vViewModel.loginCount.collectAsState()
            val artifacts by vViewModel.allArtifacts.collectAsState()
            val notes by vViewModel.allProphecies.collectAsState()
            val folders by vViewModel.allFolders.collectAsState()
            val chronicles by vViewModel.allChronicles.collectAsState()
            val net by vViewModel.vaultNet.collectAsState()
            val bills by vViewModel.allBills.collectAsState()
            val sealedFolders = folders.filter { it.isLocked }.mapNotNull { folderKey(it.name) }.toSet()
            val visibleNotes = notes.count { !it.isArchived && folderKey(it.folder) !in sealedFolders }
            val unpaid = bills.count { !it.isPaid() }
            val overdue = bills.count { !it.isPaid() && it.isOverdue() }
            Box(Modifier.fillMaxSize()) {
            VaultDashboardScreen(
                stats = mapOf(
                    "LOGINS" to "$loginCount",
                    "CARDS" to "${artifacts.size}",
                    "NOTES" to "$visibleNotes",
                    "CHRONICLE" to "${chronicles.size}",
                    "LEDGER" to "₹%,.2f".format(net),
                    "BILLS" to when { overdue > 0 -> "$overdue overdue"; unpaid > 0 -> "$unpaid unpaid"; else -> "all paid" }
                ),
                alerts = if (overdue > 0) setOf("BILLS") else emptySet(),
                handoffRecords = cashEntries.size + bankTxns.size,
                onHandoffClick = { navController.navigate(Screen.CashBankHandoff.route) },
                cloudStatus = cloudStatusLine(vViewModel.cloud),
                cloudAlert = vViewModel.cloud.needsSignIn || vViewModel.cloud.status is PhoneCloud.Status.Failed,
                onCloudClick = { navController.navigate(Screen.CloudAccount.route) },
                onCategoryClick = { categoryName ->
                    when (categoryName.uppercase()) {
                        "LOGINS"             -> navController.navigate(Screen.Logins.route)
                        "CARDS", "IDENTITY"  -> navController.navigate(Screen.Cards.route)
                        "CHRONICLE"          -> navController.navigate(Screen.ChronicleLibrary.route)
                        "NOTES", "PROPHECIES"-> navController.navigate(Screen.Prophecies.route)
                        "LEDGER", "FINANCE"  -> navController.navigate(Screen.AccountChamber.route)
                        "BILLS"              -> navController.navigate(Screen.BillsBook.route)
                    }
                },
                // Clear the scope first. A screen sets it before opening the file
                // picker and only clears it once the transfer finishes — so cancelling
                // the picker in Logins and then using a dashboard button here would
                // otherwise silently export or import logins alone.
                onExportClick          = { ctx -> vViewModel.transferScope = null; onExportClick(ctx) },
                onImportClick          = { vViewModel.transferScope = null; onImportClick() },
                onMigrationExportClick = { ctx -> vViewModel.transferScope = null; onMigrationExportClick(ctx) },
                onMigrationImportClick = { vViewModel.transferScope = null; onMigrationImportClick() }
            )
            if (playCurtain) SealCurtain(onOpened = { playCurtain = false })
            }
        }

        // ── 3. ACCOUNT CHAMBER ────────────────────────────────────────────────
        composable(Screen.AccountChamber.route) {
            Box {
                AccountChamberScreen(
                    vViewModel = vViewModel,
                    onAccountClick = { accountId ->
                        // ✅ FIX: Set the active account BEFORE navigating.
                        // Previously 'accountId' was received but immediately discarded,
                        // so LedgerScreen always loaded with activeAccountId = null → empty list.
                        vViewModel.activeAccountId = accountId
                        navController.navigate(Screen.Ledger.route)
                    },
                    onAddAccountClick = { showAccountForge = true },
                    onTransferImport = onMigrationImportClick,
                    onTransferExport = { onMigrationExportClick(context) }
                )

                if (showAccountForge) {
                    AddAccountDialog(
                        onDismiss = { showAccountForge = false },
                        onConfirm = { name, color, sigil ->
                            vViewModel.addAccount(name, color, sigil)
                            showAccountForge = false
                        }
                    )
                }
            }
        }

        // ── 4. CHRONICLE LIBRARY ──────────────────────────────────────────────
        composable(Screen.ChronicleLibrary.route) {
            val activeBook = vViewModel.activeChronicle
            Box(Modifier.fillMaxSize()) {
                ChronicleLibraryScreen(
                    vViewModel      = vViewModel,
                    onBack          = { navController.popBackStack() },
                    onAddDocument   = {
                        vViewModel.selectChronicleForEdit(null)
                        navController.navigate(Screen.AddChronicle.route)
                    },
                    onEditDocument  = { navController.navigate(Screen.AddChronicle.route) },
                    onViewDocument  = { vViewModel.selectActiveChronicle(it) },
                    onTransferImport = onMigrationImportClick,
                    onTransferExport = { onMigrationExportClick(context) }
                )
                AnimatedVisibility(
                    visible = activeBook != null,
                    // The reader is a sheet in all but route: same spring, same path
                    // up and back down as the real sheet destinations.
                    enter   = slideInVertically(navSlide) { it } + fadeIn(navFloat),
                    exit    = slideOutVertically(navSlide) { it } + fadeOut(navFloat)
                ) {
                    activeBook?.let { book ->
                        ChronicleReaderScreen(
                            artifact = book,
                            onExit   = { vViewModel.selectActiveChronicle(null) }
                        )
                    }
                }
            }
        }

        // ── 5. CHRONICLE FORGE ────────────────────────────────────────────────
        composable(Screen.AddChronicle.route) {
            AddChronicleScreen(
                vViewModel = vViewModel,
                onSave     = { navController.popBackStack() }
            )
        }

        // ── 6. LOGIN LIST ─────────────────────────────────────────────────────
        composable(Screen.Logins.route) {
            val groupedLogins by vViewModel.groupedLogins.collectAsState()
            LoginListScreen(
                groupedLogins = groupedLogins,
                onSiteClick   = { siteName -> navController.navigate(Screen.LoginDetail.createRoute(siteName)) },
                onAddClick    = {
                    vViewModel.selectLogin(null)
                    vViewModel.prefillSiteName = null
                    navController.navigate(Screen.AddLogin.route)
                },
                onTransferImport = onMigrationImportClick,
                onTransferExport = { onMigrationExportClick(context) }
            )
        }

        // ── 7. CARDS / ARTIFACTS ──────────────────────────────────────────────
        composable(Screen.Cards.route) {
            CardsScreen(
                vViewModel          = vViewModel,
                onAddClick          = {
                    vViewModel.selectArtifact(null)
                    navController.navigate(Screen.AddArtifact.route)
                },
                onEditClick         = { navController.navigate(Screen.AddArtifact.route) },
                onBiometricPrompt   = onBiometricPrompt,
                onArtifactDetailClick = { navController.navigate(Screen.ArtifactDetail.route) },
                onTransferImport = onMigrationImportClick,
                onTransferExport = { onMigrationExportClick(context) }
            )
        }

        // ── 8. PROPHECY LIST ──────────────────────────────────────────────────
        composable(Screen.Prophecies.route) {
            ProphecyListScreen(
                vViewModel  = vViewModel,
                onAddClick  = {
                    vViewModel.selectProphecy(null)
                    navController.navigate(Screen.ProphecyForge.route)
                },
                // The biometric gate is per-note now, not blanket: the vault Seal
                // already guards the app, so an ordinary note opens on a tap and only
                // a note the user chose to lock demands a second pass. Passing once
                // is remembered until the vault re-seals (unlockedNoteIds).
                onOpenNote = { prophecy ->
                    vViewModel.selectProphecy(prophecy)
                    if (prophecy.isLocked && prophecy.id !in vViewModel.unlockedNoteIds) {
                        onBiometricPrompt {
                            vViewModel.markNoteUnlocked(prophecy.id)
                            navController.navigate(Screen.ProphecyRead.route)
                        }
                    } else {
                        navController.navigate(Screen.ProphecyRead.route)
                    }
                },
                // Sealed folders reuse the same prompt: passcode-less seals open with
                // the owner's biometrics, exactly like a locked note.
                onBiometricPrompt = onBiometricPrompt,
                onTransferImport = onMigrationImportClick,
                onTransferExport = { onMigrationExportClick(context) }
            )
        }

        // ── 9. PROPHECY READ ──────────────────────────────────────────────────
        composable(Screen.ProphecyRead.route) {
            ProphecyReadScreen(
                vViewModel = vViewModel,
                onBack     = { navController.popBackStack() },
                onEdit     = { navController.navigate(Screen.ProphecyForge.route) }
            )
        }

        // ── 10. PROPHECY FORGE ────────────────────────────────────────────────
        composable(Screen.ProphecyForge.route) {
            ProphecyForgeScreen(
                vViewModel = vViewModel,
                onSave     = { navController.popBackStack(Screen.Prophecies.route, false) },
                onBack     = { navController.popBackStack() }
            )
        }

        // ── 11. ARTIFACT DETAIL ───────────────────────────────────────────────
        composable(Screen.ArtifactDetail.route) {
            ArtifactDetailScreen(
                artifact = vViewModel.selectedArtifactForEdit,
                onBack   = { navController.popBackStack() }
            )
        }

        // ── 12. ARTIFACT FORGE ────────────────────────────────────────────────
        composable(Screen.AddArtifact.route) {
            AddArtifactScreen(
                vViewModel = vViewModel,
                onSave     = { navController.popBackStack() }
            )
        }

        // ── 13. LOGIN DETAIL ──────────────────────────────────────────────────
        composable(
            route     = Screen.LoginDetail.route,
            arguments = listOf(navArgument("siteName") { type = androidx.navigation.NavType.StringType })
        ) { backStackEntry ->
            val siteName     = backStackEntry.arguments?.getString("siteName") ?: ""
            val groupedLogins by vViewModel.groupedLogins.collectAsState()
            val entries      = groupedLogins[siteName] ?: emptyList()
            LoginDetailScreen(
                siteName  = siteName,
                entries   = entries,
                onBack    = { navController.popBackStack() },
                onEdit    = { login ->
                    vViewModel.selectLogin(login)
                    navController.navigate(Screen.AddLogin.route)
                },
                onDelete  = { login -> vViewModel.deleteLogin(login) },
                onAddClick = {
                    vViewModel.selectLogin(null)
                    vViewModel.prefillSiteName = siteName
                    navController.navigate(Screen.AddLogin.route)
                }
            )
        }

        // ── 14. ADD / EDIT LOGIN ──────────────────────────────────────────────
        composable(Screen.AddLogin.route) {
            val loginToEdit   = vViewModel.selectedLoginForEdit
            val siteSuggestions by vViewModel.existingSiteNames.collectAsState()
            AddLoginScreen(
                existingLogin = loginToEdit,
                existingSites = siteSuggestions,
                prefillName   = vViewModel.prefillSiteName,
                onSaveClick   = { site, user, pass, otp ->
                    if (loginToEdit == null) vViewModel.addLogin(site, user, pass, otp)
                    else vViewModel.updateLogin(loginToEdit.copy(siteName = site, username = user, password = pass, isOtpOnly = otp))
                    vViewModel.prefillSiteName = null
                    navController.popBackStack()
                }
            )
        }

        // ── 15. LEDGER ────────────────────────────────────────────────────────
        composable(Screen.Ledger.route) {
            LedgerScreen(
                vViewModel  = vViewModel,
                onAddClick  = { navController.navigate(Screen.WealthForge.route) },
                onEditClick = { navController.navigate(Screen.WealthForge.route) },
                onGraphClick = { navController.navigate(Screen.WealthVision.route) }
            )
        }

        // ── 16. WEALTH FORGE ──────────────────────────────────────────────────
        composable(Screen.WealthForge.route) {
            WealthForgeScreen(
                vViewModel = vViewModel,
                onSave     = { navController.popBackStack() },
                onBack     = { navController.popBackStack() }
            )
        }

        // ── 17. WEALTH VISION ─────────────────────────────────────────────────
        composable(Screen.WealthVision.route) {
            WealthVisionScreen(
                vViewModel = vViewModel,
                onBack     = { navController.popBackStack() }
            )
        }

        // ── 18. BILLS ────────────────────────────────────────────────────────
        composable(Screen.BillsBook.route) {
            BillsScreen(
                vViewModel = vViewModel,
                onOpenForge = { navController.navigate(Screen.BillForge.route) },
                onUpi      = ::runUpiErrand,
                onBack     = { navController.popBackStack() }
            )
        }

        // ── 19. BILL FORGE (sheet) ───────────────────────────────────────────
        composable(Screen.BillForge.route) {
            BillForgeScreen(
                vViewModel = vViewModel,
                onSave = { navController.popBackStack() },
                onBack = {
                    vViewModel.billForm = null
                    navController.popBackStack()
                }
            )
        }

        // ── 20. CASH & BANK HAND-OFF ──────────────────────────────────────────
        // The books moved to the standalone app; this is their export-only door.
        composable(Screen.CashBankHandoff.route) {
            CashBankHandoffScreen(
                vViewModel = vViewModel,
                onExport   = { onMigrationExportClick(context) },
                onBack     = { navController.popBackStack() }
            )
        }

        // ── SENTINEL CLOUD ACCOUNT ────────────────────────────────────────────
        composable(Screen.CloudAccount.route) {
            CloudAccountScreen(
                cloud = vViewModel.cloud,
                onBack = { navController.popBackStack() },
                // The copy is gone: re-seal, which lands on the sign-in gate.
                onRemoved = { vViewModel.isLocked = true }
            )
        }
    }
}

/** One line for the dashboard's cloud tile. */
@Composable
private fun cloudStatusLine(cloud: PhoneCloud): String {
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(cloud.lastSynced) { while (true) { now = System.currentTimeMillis(); delay(15_000) } }
    if (cloud.needsSignIn) return "Sign in again to keep syncing"
    return when (val st = cloud.status) {
        PhoneCloud.Status.Working -> "Syncing…"
        is PhoneCloud.Status.Failed -> st.message
        PhoneCloud.Status.Idle -> "Synced ${cloudAgo(cloud.lastSynced, now)}"
    }
}
