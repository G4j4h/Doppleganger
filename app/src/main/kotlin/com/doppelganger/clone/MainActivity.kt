package com.doppelganger.clone

import android.content.Intent
import android.net.Uri
import android.graphics.Color as AndroidColor
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.doppelganger.clone.data.AndroidAppCatalogRepository
import com.doppelganger.clone.data.ApkExporter
import com.doppelganger.clone.data.AppIconCache
import com.doppelganger.clone.data.FileCloneMetadataStore
import com.doppelganger.clone.data.SharedPrefsThemePreferenceStore
import com.doppelganger.clone.model.BadgeColor
import com.doppelganger.clone.model.InstalledAppInfo
import com.doppelganger.clone.model.ThemeMode
import com.doppelganger.clone.sandbox.AndroidSandboxController
import com.doppelganger.clone.sandbox.IdentityResetStore
import com.doppelganger.clone.security.CloneLabelSanitizer
import com.doppelganger.clone.shortcut.ShortcutHelper
import com.doppelganger.clone.shortcut.ShortcutPinnedReceiver
import com.doppelganger.clone.ui.DoppelgangerScreen
import com.doppelganger.clone.ui.DoppelgangerViewModel
import com.doppelganger.clone.ui.ShortcutSync
import com.doppelganger.clone.ui.UiEvent
import com.doppelganger.clone.ui.theme.DoppelgangerTheme
import com.doppelganger.clone.ui.theme.resolveDarkTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

class MainActivity : ComponentActivity() {

    private val metadataStore by lazy { FileCloneMetadataStore(filesDir) }
    private val resetStore by lazy { IdentityResetStore(noBackupFilesDir) }
    private val themePreferenceStore by lazy { SharedPrefsThemePreferenceStore(applicationContext) }
    private val sandboxController by lazy { AndroidSandboxController(applicationContext) }
    private val catalogRepository by lazy {
        AndroidAppCatalogRepository(applicationContext, metadataStore, sandboxController)
    }
    private val apkExporter by lazy { ApkExporter(applicationContext) }
    private val iconCache by lazy { AppIconCache(applicationContext) }
    private val shortcutSync by lazy {
        val appContext = applicationContext
        val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        object : ShortcutSync {
            override fun onCloneStyleChanged(app: InstalledAppInfo) {
                ioScope.launch {
                    ShortcutHelper.updateIfPinned(appContext, app)
                }
            }

            override fun onClonesRemoved(packages: List<String>) {
                ioScope.launch {
                    ShortcutHelper.disable(
                        appContext,
                        packages,
                        "Clone was removed from Doppelganger.",
                    )
                }
            }
        }
    }

    private val viewModel: DoppelgangerViewModel by viewModels {
        DoppelgangerViewModel.factory(
            catalogRepository,
            metadataStore,
            sandboxController,
            resetStore,
            themePreferenceStore,
            shortcutSync,
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        // If launched inside the Work Profile, ensure DPC policies are synced and redirect to Personal UI
        val dpm = getSystemService(android.app.admin.DevicePolicyManager::class.java)
        if (dpm?.isProfileOwnerApp(packageName) == true) {
            com.doppelganger.clone.sandbox.WorkProfileInitializer.finalizeWorkProfile(this)
            val crossProfile = getSystemService(android.content.pm.CrossProfileApps::class.java)
            val personalTarget = crossProfile?.targetUserProfiles?.firstOrNull()
            if (personalTarget != null) {
                runCatching {
                    crossProfile.startMainActivity(
                        android.content.ComponentName(this, MainActivity::class.java),
                        personalTarget
                    )
                    finish()
                    return
                }
            }
        }

        setContent {
            val state by viewModel.uiState.collectAsStateWithLifecycle()
            val snackbarHostState = remember { SnackbarHostState() }
            val scope = rememberCoroutineScope()
            val lifecycleOwner = LocalLifecycleOwner.current

            val activityLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.StartActivityForResult()
            ) {
                viewModel.refresh()
            }

            DisposableEffect(lifecycleOwner) {
                val observer = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_RESUME) {
                        viewModel.refresh()
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
            }

            LaunchedEffect(viewModel) {
                viewModel.events.collect { event ->
                    when (event) {
                        is UiEvent.ShowMessage -> snackbarHostState.showSnackbar(event.message)
                        is UiEvent.OpenPersonalAppInfo -> openPersonalAppInfo(event.packageName)
                        UiEvent.LaunchProvisioning -> {
                            val intent = sandboxController.createProvisioningIntent()
                            if (intent != null) {
                                activityLauncher.launch(intent)
                            } else {
                                snackbarHostState.showSnackbar(
                                    "Managed profile provisioning is not supported on this device."
                                )
                            }
                        }
                    }
                }
            }

            val darkTheme = resolveDarkTheme(state.themeMode)
            LaunchedEffect(darkTheme) {
                val barStyle = if (darkTheme) {
                    SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                } else {
                    SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                }
                enableEdgeToEdge(statusBarStyle = barStyle, navigationBarStyle = barStyle)
            }

            DoppelgangerTheme(
                themeMode = state.themeMode,
                darkTheme = darkTheme,
                dynamicColor = (state.themeMode == ThemeMode.SYSTEM),
            ) {
                DoppelgangerScreen(
                    state = state,
                    snackbarHostState = snackbarHostState,
                    iconCache = iconCache,
                    onSearchChange = viewModel::onSearchQueryChange,
                    onFilterChange = viewModel::onFilterChange,
                    onToggleSort = viewModel::onToggleSort,
                    onThemeModeChange = viewModel::onThemeModeChange,
                    onRefresh = viewModel::refresh,
                    onStartProvisioning = {
                        val intent = sandboxController.createProvisioningIntent()
                        if (intent != null) {
                            activityLauncher.launch(intent)
                        } else {
                            scope.launch {
                                snackbarHostState.showSnackbar("Managed profile provisioning is not supported on this device.")
                            }
                        }
                    },
                    onRequestCrossProfileConsent = {
                        val intent = sandboxController.createCrossProfileConsentIntent()
                        if (intent != null) {
                            activityLauncher.launch(intent)
                        } else {
                            viewModel.refresh()
                        }
                    },
                    onOpenSystemWorkSettings = {
                        openSystemWorkSettings(snackbarHostState, scope)
                    },
                    onOpenSystemDualApps = {
                        openSystemDualApps(snackbarHostState, scope)
                    },
                    onToggleQuietMode = viewModel::toggleQuietMode,
                    onCloneApp = viewModel::cloneApp,
                    onLaunchClone = viewModel::launchClone,
                    onSetCloneFrozen = viewModel::setCloneFrozen,
                    onFreezeAllClones = viewModel::freezeAllClones,
                    onPinShortcut = { _ -> },
                    onConfirmPinShortcut = { app, label, badgeColor, badgeChar ->
                        val sanitizedLabel = CloneLabelSanitizer.label(label)
                        val sanitizedChar = CloneLabelSanitizer.badgeChar(badgeChar) ?: "2"
                        val styledApp = app.copy(
                            customCloneLabel = sanitizedLabel,
                            badgeColor = badgeColor,
                            badgeChar = sanitizedChar,
                        )
                        viewModel.saveShortcutStyle(app, sanitizedLabel, badgeColor.key, sanitizedChar)
                        scope.launch {
                            val confirmed = CompletableDeferred<Boolean>()
                            val listenJob = launch(start = CoroutineStart.UNDISPATCHED) {
                                ShortcutPinnedReceiver.pinnedPackages.first { it == styledApp.packageName }
                                confirmed.complete(true)
                            }
                            try {
                                val callback = ShortcutHelper.createPinnedCallback(
                                    this@MainActivity,
                                    styledApp.packageName,
                                )
                                when (
                                    ShortcutHelper.requestPinCloneShortcut(
                                        this@MainActivity,
                                        styledApp,
                                        callback = callback,
                                    )
                                ) {
                                    ShortcutHelper.PinResult.UPDATED_EXISTING -> {
                                        snackbarHostState.showSnackbar(
                                            "Updated home screen shortcut for ${styledApp.displayCloneName}"
                                        )
                                    }
                                    ShortcutHelper.PinResult.UNSUPPORTED -> {
                                        snackbarHostState.showSnackbar(
                                            "Launcher does not support pinned shortcuts."
                                        )
                                    }
                                    ShortcutHelper.PinResult.REQUESTED -> {
                                        val pinned = withTimeoutOrNull(5_000L) { confirmed.await() } == true
                                        if (pinned) {
                                            snackbarHostState.showSnackbar("Pinned to home screen")
                                        } else {
                                            val result = snackbarHostState.showSnackbar(
                                                message = "If nothing appeared, allow 'Home screen shortcuts' for Doppelganger",
                                                actionLabel = "App Info",
                                                duration = SnackbarDuration.Long,
                                            )
                                            if (result == SnackbarResult.ActionPerformed) {
                                                openPersonalAppInfo(packageName)
                                            }
                                        }
                                    }
                                }
                            } finally {
                                listenJob.cancel()
                            }
                        }
                    },
                    onExportApk = { app ->
                        scope.launch {
                            snackbarHostState.showSnackbar("Exporting ${app.label}…")
                            apkExporter.exportPackage(app.packageName)
                                .onSuccess { result ->
                                    val chooser = apkExporter.buildShareChooserIntent(
                                        result,
                                        getString(R.string.action_export_apk)
                                    )
                                    startActivity(chooser)
                                }
                                .onFailure { err ->
                                    snackbarHostState.showSnackbar("Export failed: ${err.message ?: "Unknown error"}")
                                }
                        }
                    },
                    onOpenAppInfo = viewModel::openAppDetails,
                    onOpenAppLocaleSettings = viewModel::openAppLocaleSettings,
                    onOpenAdsSettings = viewModel::openAdsSettings,
                    onSetCrossProfileGuard = viewModel::setCrossProfileGuard,
                    onRenameClone = viewModel::renameClone,
                    onRemoveClone = viewModel::removeClone,
                    onClearCloneData = viewModel::clearCloneData,
                    onSetPrivacyPreset = viewModel::setPrivacyPreset,
                    onStartIdentityReset = viewModel::startIdentityReset,
                    onResumeIdentityReset = viewModel::resumeIdentityReset,
                    onCancelIdentityReset = viewModel::cancelIdentityReset,
                    onDismissIdentityResetSummary = viewModel::dismissIdentityResetSummary,
                    onDestroySandbox = viewModel::destroySandbox,
                )
            }
        }
    }

    private fun openPersonalAppInfo(packageName: String) {
        val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", packageName, null)
        }
        if (intent.resolveActivity(packageManager) != null) {
            startActivity(intent)
        }
    }

    private fun openSystemWorkSettings(
        snackbarHostState: SnackbarHostState,
        scope: kotlinx.coroutines.CoroutineScope,
    ) {
        val syncSettings = Intent(Settings.ACTION_SYNC_SETTINGS)
        val generalSettings = Intent(Settings.ACTION_SETTINGS)
        when {
            syncSettings.resolveActivity(packageManager) != null -> startActivity(syncSettings)
            generalSettings.resolveActivity(packageManager) != null -> startActivity(generalSettings)
            else -> scope.launch {
                snackbarHostState.showSnackbar("Unable to open system settings.")
            }
        }
    }

    private fun openSystemDualApps(
        snackbarHostState: SnackbarHostState,
        scope: kotlinx.coroutines.CoroutineScope,
    ) {
        val candidates = listOf(
            // Xiaomi / Redmi / Poco (HyperOS / MIUI Dual Apps / XSpace)
            Intent("miui.intent.action.XSPACE_SETTING"),
            Intent().setClassName(
                "com.miui.securitycore",
                "com.miui.xspace.ui.activity.XSpaceSettingActivity",
            ),
            // Samsung One UI Dual Messenger
            Intent().setClassName(
                "com.android.settings",
                "com.samsung.android.settings.dualapp.DualAppSettingsActivity",
            ),
            // OPPO / OnePlus / Realme App Cloner
            Intent("oplus.intent.action.MULTI_APP_SETTINGS"),
            Intent().setClassName(
                "com.oplus.multiapp",
                "com.oplus.multiapp.ui.MultiAppSettingActivity",
            ),
            // Vivo / iQOO App Clone
            Intent().setClassName(
                "com.vivo.doubleinstance",
                "com.vivo.doubleinstance.DoubleInstanceActivity",
            ),
            // Generic Android fallback
            Intent(Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS),
            Intent(Settings.ACTION_SETTINGS),
        )
        for (intent in candidates) {
            if (intent.resolveActivity(packageManager) != null) {
                val launched = runCatching { startActivity(intent) }.isSuccess
                if (launched) return
            }
        }
        scope.launch {
            snackbarHostState.showSnackbar("System Dual Apps settings are not available on this device.")
        }
    }
}
