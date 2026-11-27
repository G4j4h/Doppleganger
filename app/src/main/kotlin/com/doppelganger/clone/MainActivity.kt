package com.doppelganger.clone

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.material3.SnackbarHostState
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
import com.doppelganger.clone.sandbox.AndroidSandboxController
import com.doppelganger.clone.shortcut.ShortcutHelper
import com.doppelganger.clone.ui.DoppelgangerScreen
import com.doppelganger.clone.ui.DoppelgangerViewModel
import com.doppelganger.clone.ui.UiEvent
import com.doppelganger.clone.ui.theme.DoppelgangerTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val metadataStore by lazy { FileCloneMetadataStore(filesDir) }
    private val sandboxController by lazy { AndroidSandboxController(applicationContext) }
    private val catalogRepository by lazy {
        AndroidAppCatalogRepository(applicationContext, metadataStore, sandboxController)
    }
    private val apkExporter by lazy { ApkExporter(applicationContext) }
    private val iconCache by lazy { AppIconCache(applicationContext) }

    private val viewModel: DoppelgangerViewModel by viewModels {
        DoppelgangerViewModel.factory(catalogRepository, metadataStore, sandboxController)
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
                    }
                }
            }

            DoppelgangerTheme {
                DoppelgangerScreen(
                    state = state,
                    snackbarHostState = snackbarHostState,
                    iconCache = iconCache,
                    onSearchChange = viewModel::onSearchQueryChange,
                    onFilterChange = viewModel::onFilterChange,
                    onToggleSort = viewModel::onToggleSort,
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
                    onToggleQuietMode = viewModel::toggleQuietMode,
                    onCloneApp = viewModel::cloneApp,
                    onLaunchClone = viewModel::launchClone,
                    onSetCloneFrozen = viewModel::setCloneFrozen,
                    onFreezeAllClones = viewModel::freezeAllClones,
                    onPinShortcut = { app ->
                        scope.launch {
                            val pinned = ShortcutHelper.requestPinCloneShortcut(this@MainActivity, app)
                            if (pinned) {
                                snackbarHostState.showSnackbar("Requested shortcut for ${app.displayCloneName}")
                            } else {
                                snackbarHostState.showSnackbar("Launcher does not support pinned shortcuts.")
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
                    onRenameClone = viewModel::renameClone,
                    onRemoveClone = viewModel::removeClone,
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
}
