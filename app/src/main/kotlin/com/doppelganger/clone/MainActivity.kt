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
import androidx.compose.runtime.mutableStateOf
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
import com.doppelganger.clone.model.ThemeMode
import com.doppelganger.clone.sandbox.AndroidSandboxController
import com.doppelganger.clone.sandbox.IdentityResetStore
import com.doppelganger.clone.shortcut.ShortcutHelper
import com.doppelganger.clone.shortcut.ShortcutHelperSync
import com.doppelganger.clone.shortcut.ShortcutPinnedReceiver
import com.doppelganger.clone.ui.DoppelgangerScreen
import com.doppelganger.clone.ui.DoppelgangerViewModel
import com.doppelganger.clone.ui.UiEvent
import com.doppelganger.clone.ui.theme.DoppelgangerTheme
import com.doppelganger.clone.ui.theme.resolveDarkTheme
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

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
    private val shortcutSync by lazy { ShortcutHelperSync(applicationContext) }
    private val hasWindowFocusFlow = MutableStateFlow(true)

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

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        hasWindowFocusFlow.value = hasFocus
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

            val pendingPinPkg = remember { mutableStateOf<String?>(null) }
            val pinHintJob = remember { mutableStateOf<Job?>(null) }
            val isResumedFlow = remember {
                MutableStateFlow(lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
            }

            DisposableEffect(lifecycleOwner) {
                val observer = LifecycleEventObserver { _, event ->
                    when (event) {
                        Lifecycle.Event.ON_RESUME -> {
                            isResumedFlow.value = true
                            viewModel.refresh()
                        }
                        Lifecycle.Event.ON_PAUSE -> {
                            isResumedFlow.value = false
                        }
                        else -> Unit
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose {
                    pinHintJob.value?.cancel()
                    lifecycleOwner.lifecycle.removeObserver(observer)
                }
            }

            LaunchedEffect(Unit) {
                ShortcutPinnedReceiver.pinnedPackages.collect { pinnedPkg ->
                    if (pendingPinPkg.value == pinnedPkg) {
                        pendingPinPkg.value = null
                        pinHintJob.value?.cancel()
                        pinHintJob.value = null
                    }
                    snackbarHostState.currentSnackbarData?.dismiss()
                    snackbarHostState.showSnackbar("Pinned to home screen")
                }
            }

            LaunchedEffect(viewModel) {
                viewModel.events.collect { event ->
                    when (event) {
                        is UiEvent.ShowMessage -> snackbarHostState.showSnackbar(event.message)
                        is UiEvent.OpenPersonalAppInfo -> openPersonalAppInfo(event.packageName)
                        is UiEvent.RequestPinShortcut -> {
                            val styledApp = event.app
                            scope.launch {
                                pinHintJob.value?.cancel()
                                pinHintJob.value = null
                                pendingPinPkg.value = styledApp.packageName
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
                                        pendingPinPkg.value = null
                                        snackbarHostState.showSnackbar(
                                            "Updated home screen shortcut for ${styledApp.displayCloneName}"
                                        )
                                    }
                                    ShortcutHelper.PinResult.UPDATE_FAILED -> {
                                        pendingPinPkg.value = null
                                        snackbarHostState.showSnackbar(
                                            message = "Could not update shortcut. Remove it from your home screen and pin again.",
                                            duration = SnackbarDuration.Long,
                                        )
                                    }
                                    ShortcutHelper.PinResult.UNSUPPORTED -> {
                                        pendingPinPkg.value = null
                                        snackbarHostState.showSnackbar(
                                            "Launcher does not support pinned shortcuts."
                                        )
                                    }
                                    ShortcutHelper.PinResult.REQUESTED -> {
                                        val expectedPkg = styledApp.packageName
                                        val isForeground = combine(isResumedFlow, hasWindowFocusFlow) { resumed, focused ->
                                            resumed && focused
                                        }
                                        pinHintJob.value = scope.launch {
                                            // Wait for 5 continuous seconds while MainActivity is resumed and focused
                                            // so the fallback hint never fires while the OS pin sheet is open.
                                            var elapsedActiveMs = 0L
                                            val tickMs = 250L
                                            val thresholdMs = 5_000L
                                            while (elapsedActiveMs < thresholdMs && pendingPinPkg.value == expectedPkg) {
                                                val active = isResumedFlow.value && hasWindowFocusFlow.value
                                                if (!active) {
                                                    isForeground.first { it }
                                                    elapsedActiveMs = 0L
                                                } else {
                                                    delay(tickMs)
                                                    if (isResumedFlow.value && hasWindowFocusFlow.value) {
                                                        elapsedActiveMs += tickMs
                                                    } else {
                                                        elapsedActiveMs = 0L
                                                    }
                                                }
                                            }
                                            if (pendingPinPkg.value == expectedPkg) {
                                                pendingPinPkg.value = null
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
                                }
                            }
                        }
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
                    onConfirmPinShortcut = viewModel::saveAndPinShortcut,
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
                    onRefreshCrossProfileGuard = viewModel::refreshCrossProfileGuard,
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
