package com.doppelganger.clone.ui

import android.os.Build
import java.text.DateFormat
import java.util.Date
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.doppelganger.clone.data.AppIconCache
import com.doppelganger.clone.model.AppFilter
import com.doppelganger.clone.model.AppSort
import com.doppelganger.clone.model.InstalledAppInfo
import com.doppelganger.clone.model.PrivacyPreset
import com.doppelganger.clone.model.SandboxState
import com.doppelganger.clone.sandbox.IdentityResetState
import com.doppelganger.clone.sandbox.IdentityResetStep
import com.doppelganger.clone.util.FormatUtils

private val CardShape = RoundedCornerShape(16.dp)
private val RowShape = RoundedCornerShape(12.dp)
private val IconShape = RoundedCornerShape(10.dp)
private val PillShape = RoundedCornerShape(6.dp)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DoppelgangerScreen(
    state: DoppelgangerUiState,
    snackbarHostState: SnackbarHostState,
    iconCache: AppIconCache?,
    onSearchChange: (String) -> Unit,
    onFilterChange: (AppFilter) -> Unit,
    onToggleSort: () -> Unit,
    onRefresh: () -> Unit,
    onStartProvisioning: () -> Unit,
    onRequestCrossProfileConsent: () -> Unit,
    onOpenSystemWorkSettings: () -> Unit,
    onOpenSystemDualApps: () -> Unit = {},
    onToggleQuietMode: (Boolean) -> Unit,
    onCloneApp: (InstalledAppInfo) -> Unit,
    onLaunchClone: (InstalledAppInfo) -> Unit,
    onSetCloneFrozen: (InstalledAppInfo, Boolean) -> Unit,
    onFreezeAllClones: () -> Unit,
    onPinShortcut: (InstalledAppInfo) -> Unit,
    onExportApk: (InstalledAppInfo) -> Unit,
    onOpenAppInfo: (InstalledAppInfo) -> Unit,
    onOpenAppLocaleSettings: (InstalledAppInfo) -> Unit = {},
    onOpenAdsSettings: () -> Unit = {},
    onRenameClone: (InstalledAppInfo, String) -> Unit,
    onRemoveClone: (InstalledAppInfo) -> Unit,
    onClearCloneData: (InstalledAppInfo) -> Unit = {},
    onSetPrivacyPreset: (InstalledAppInfo, PrivacyPreset) -> Unit = { _, _ -> },
    onStartIdentityReset: () -> Unit = {},
    onResumeIdentityReset: () -> Unit = {},
    onCancelIdentityReset: () -> Unit = {},
    onDismissIdentityResetSummary: () -> Unit = {},
    onDestroySandbox: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var selectedSheetApp by remember { mutableStateOf<InstalledAppInfo?>(null) }
    var renameDialogApp by remember { mutableStateOf<InstalledAppInfo?>(null) }
    var deleteDialogApp by remember { mutableStateOf<InstalledAppInfo?>(null) }
    var resetDataDialogApp by remember { mutableStateOf<InstalledAppInfo?>(null) }
    var privacyPresetDialogApp by remember { mutableStateOf<InstalledAppInfo?>(null) }
    var showSandboxInfoDialog by rememberSaveable { mutableStateOf(false) }
    var showIdentityInspector by rememberSaveable { mutableStateOf(false) }
    var showResetIdentityConfirm by rememberSaveable { mutableStateOf(false) }
    var showDestroySandboxConfirm by rememberSaveable { mutableStateOf(false) }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "Doppelganger",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                        )
                        val statsSubtitle = buildString {
                            append("${state.totalClonedCount} ")
                            append(if (state.totalClonedCount == 1) "clone" else "clones")
                            if (state.frozenClonedCount > 0) {
                                append(" (${state.frozenClonedCount} frozen)")
                            }
                            append(" • ${state.totalInstalledCount} apps")
                        }
                        Text(
                            text = statsSubtitle,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = {
                    TextButton(
                        onClick = onRefresh,
                        modifier = Modifier.testTag("refresh_button")
                    ) {
                        Text("Refresh")
                    }
                    TextButton(
                        onClick = { showSandboxInfoDialog = true },
                        modifier = Modifier.testTag("sandbox_settings_button")
                    ) {
                        Text("Sandbox")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                ),
            )
        },
    ) { innerPadding ->
        val canCloneNow = state.sandboxState is SandboxState.Provisioned &&
            !state.sandboxState.isQuietModeEnabled && state.sandboxState.isConnected && !state.isBusy
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .consumeWindowInsets(innerPadding)
                .imePadding()
                .testTag("app_lazy_list"),
            contentPadding = PaddingValues(
                top = innerPadding.calculateTopPadding() + 8.dp,
                bottom = innerPadding.calculateBottomPadding() + 24.dp,
                start = 16.dp,
                end = 16.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            state.errorMessage?.let { error ->
                item(key = "catalog_error", contentType = "catalog_error") {
                    Text(error, color = MaterialTheme.colorScheme.error, modifier = Modifier.testTag("catalog_error"))
                }
            }
            if (state.isBusy) {
                item(key = "busy_bar", contentType = "busy_bar") {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }

            state.identityResetState?.let { resetState ->
                item(key = "identity_reset_banner", contentType = "identity_reset_banner") {
                    IdentityResetBannerCard(
                        resetState = resetState,
                        isBusy = state.isBusy,
                        onResume = onResumeIdentityReset,
                        onCancel = onCancelIdentityReset,
                        onDismissSummary = onDismissIdentityResetSummary,
                    )
                }
            }

            item(key = "sandbox_banner", contentType = "sandbox_banner") {
                SandboxStatusCard(
                    sandboxState = state.sandboxState,
                    activeCloneCount = state.totalClonedCount - state.frozenClonedCount,
                    onStartProvisioning = onStartProvisioning,
                    onRequestConsent = onRequestCrossProfileConsent,
                    onToggleQuietMode = onToggleQuietMode,
                    onOpenSystemWorkSettings = onOpenSystemWorkSettings,
                    onFreezeAll = onFreezeAllClones,
                )
            }

            item(key = "search_and_filters", contentType = "search_and_filters") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = state.searchQuery,
                        onValueChange = onSearchChange,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("search_input"),
                        placeholder = { Text("Search apps or package names…") },
                        singleLine = true,
                        trailingIcon = {
                            if (state.searchQuery.isNotEmpty()) {
                                TextButton(onClick = { onSearchChange("") }) {
                                    Text("Clear")
                                }
                            }
                        },
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AppFilter.entries.forEach { filter ->
                            val label = when (filter) {
                                AppFilter.ALL -> "All"
                                AppFilter.CLONED -> "Cloned (${state.totalClonedCount})"
                                AppFilter.FROZEN -> "Frozen (${state.frozenClonedCount})"
                                AppFilter.USER -> "User"
                                AppFilter.SYSTEM -> "System"
                            }
                            FilterChip(
                                selected = state.selectedFilter == filter,
                                onClick = { onFilterChange(filter) },
                                label = { Text(label) },
                            )
                        }
                        AssistChip(
                            onClick = onToggleSort,
                            label = {
                                Text(
                                    when (state.selectedSort) {
                                        AppSort.NAME_ASC -> "Sort: A–Z"
                                        AppSort.SIZE_DESC -> "Sort: Size"
                                    }
                                )
                            },
                        )
                    }
                }
            }

            if (state.isLoading) {
                item(key = "loading_state", contentType = "loading_state") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 48.dp)
                            .testTag("loading_indicator"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator()
                            Spacer(Modifier.height(12.dp))
                            Text(
                                text = "Scanning installed & sandboxed apps…",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            } else {
                if (state.clonedApps.isNotEmpty()) {
                    item(key = "header_clones", contentType = "section_header") {
                        SectionHeader(
                            title = "ISOLATED CLONES",
                            trailing = FormatUtils.formatBytes(state.totalClonedBytes),
                        )
                    }
                    items(
                        items = state.clonedApps,
                        key = { "clone_${it.packageName}" },
                        contentType = { "clone_card" },
                    ) { app ->
                        CloneAppCard(
                            app = app,
                            canControl = canCloneNow,
                            iconCache = iconCache,
                            onCardClick = { selectedSheetApp = app },
                            onLaunch = { if (canCloneNow) onLaunchClone(app) },
                            onToggleFreeze = { if (canCloneNow) onSetCloneFrozen(app, !app.isFrozenInSandbox) },
                        )
                    }
                }

                if (state.availableApps.isNotEmpty()) {
                    item(key = "header_all_apps", contentType = "section_header") {
                        SectionHeader(
                            title = "INSTALLED APPS",
                            trailing = "${state.availableApps.size} shown",
                        )
                    }
                    items(
                        items = state.availableApps,
                        key = { "app_${it.packageName}" },
                        contentType = { "installed_app_row" },
                    ) { app ->
                        InstalledAppRow(
                            app = app,
                            iconCache = iconCache,
                            canCloneNow = canCloneNow,
                            onRowClick = { selectedSheetApp = app },
                            onCloneClick = { onCloneApp(app) },
                        )
                    }
                }

                if (state.clonedApps.isEmpty() && state.availableApps.isEmpty()) {
                    item(key = "empty_state", contentType = "empty_state") {
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 24.dp)
                                .testTag("empty_state_card"),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                            ),
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Text(
                                    text = "No matching apps found",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = "Try clearing your search query or switching filter chips.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    selectedSheetApp?.let { selected ->
        val app = (state.clonedApps + state.availableApps).firstOrNull { it.packageName == selected.packageName } ?: selected
        ModalBottomSheet(
            onDismissRequest = { selectedSheetApp = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            AppActionsBottomSheet(
                app = app,
                isBusy = state.isBusy,
                sandboxState = state.sandboxState,
                onLaunchClone = {
                    selectedSheetApp = null
                    onLaunchClone(app)
                },
                onToggleFreeze = {
                    selectedSheetApp = null
                    onSetCloneFrozen(app, !app.isFrozenInSandbox)
                },
                onPinShortcut = {
                    selectedSheetApp = null
                    onPinShortcut(app)
                },
                onCloneNow = {
                    selectedSheetApp = null
                    onCloneApp(app)
                },
                onExportApk = {
                    selectedSheetApp = null
                    onExportApk(app)
                },
                onOpenAppInfo = {
                    selectedSheetApp = null
                    onOpenAppInfo(app)
                },
                onOpenAppLocaleSettings = {
                    selectedSheetApp = null
                    onOpenAppLocaleSettings(app)
                },
                onOpenSystemDualApps = {
                    selectedSheetApp = null
                    onOpenSystemDualApps()
                },
                onOpenPrivacyPreset = {
                    selectedSheetApp = null
                    privacyPresetDialogApp = app
                },
                onResetCloneData = {
                    selectedSheetApp = null
                    resetDataDialogApp = app
                },
                onRenameClone = {
                    selectedSheetApp = null
                    renameDialogApp = app
                },
                onRemoveClone = {
                    selectedSheetApp = null
                    deleteDialogApp = app
                },
            )
        }
    }

    renameDialogApp?.let { app ->
        var text by remember(app.packageName) { mutableStateOf(app.displayCloneName) }
        AlertDialog(
            onDismissRequest = { renameDialogApp = null },
            title = { Text("Rename Clone") },
            text = {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    label = { Text("Display label") },
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val updated = text.trim()
                        if (updated.isNotEmpty()) {
                            onRenameClone(app, updated)
                        }
                        renameDialogApp = null
                    }
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { renameDialogApp = null }) {
                    Text("Cancel")
                }
            },
        )
    }

    deleteDialogApp?.let { app ->
        AlertDialog(
            onDismissRequest = { deleteDialogApp = null },
            title = { Text(if (app.isSystemApp) "Hide System Clone?" else "Remove Clone?") },
            text = {
                Text(
                    if (app.isSystemApp)
                        "This hides ${app.displayCloneName}. Its accounts and data are retained and will return if you clone it again. Your personal app is untouched."
                    else "This uninstalls ${app.displayCloneName} and its isolated data after Android confirms removal. Your personal ${app.label} app is untouched."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onRemoveClone(app)
                        deleteDialogApp = null
                    }
                ) {
                    Text(if (app.isSystemApp) "Hide (Keep Data)" else "Remove")
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteDialogApp = null }) {
                    Text("Cancel")
                }
            },
        )
    }

    resetDataDialogApp?.let { app ->
        AlertDialog(
            onDismissRequest = { resetDataDialogApp = null },
            title = { Text("Reset App Data?") },
            text = {
                Text(
                    "This deletes all sign-ins, cookies, and files for ${app.displayCloneName} inside the Work Sandbox. " +
                        "ANDROID_ID and Advertising ID do not change; use Sandbox → Reset Identity for new profile IDs."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onClearCloneData(app)
                        resetDataDialogApp = null
                    },
                    modifier = Modifier.testTag("confirm_reset_data_button"),
                ) {
                    Text("Reset Data")
                }
            },
            dismissButton = {
                TextButton(onClick = { resetDataDialogApp = null }) {
                    Text("Cancel")
                }
            },
        )
    }

    privacyPresetDialogApp?.let { app ->
        PrivacyPresetDialog(
            app = app,
            onDismiss = { privacyPresetDialogApp = null },
            onSelect = { preset ->
                onSetPrivacyPreset(app, preset)
                privacyPresetDialogApp = null
            },
        )
    }

    if (showSandboxInfoDialog) {
        SandboxInfoDialog(
            sandboxState = state.sandboxState,
            hasWorkAdsSettings = state.hasWorkAdsSettings,
            onDismiss = { showSandboxInfoDialog = false },
            onOpenIdentityInspector = {
                showSandboxInfoDialog = false
                showIdentityInspector = true
            },
            onOpenAdsSettings = {
                showSandboxInfoDialog = false
                onOpenAdsSettings()
            },
            onOpenSystemDualApps = {
                showSandboxInfoDialog = false
                onOpenSystemDualApps()
            },
            onRequestResetIdentity = {
                showSandboxInfoDialog = false
                showResetIdentityConfirm = true
            },
            onRequestDestroySandbox = {
                showSandboxInfoDialog = false
                showDestroySandboxConfirm = true
            },
        )
    }

    if (showIdentityInspector) {
        IdentityInspectorDialog(
            profileAndroidId = state.profileAndroidId,
            clonedApps = state.clonedApps,
            hasWorkAdsSettings = state.hasWorkAdsSettings,
            onOpenAdsSettings = {
                showIdentityInspector = false
                onOpenAdsSettings()
            },
            onDismiss = { showIdentityInspector = false },
        )
    }

    if (showResetIdentityConfirm) {
        AlertDialog(
            onDismissRequest = { showResetIdentityConfirm = false },
            title = { Text("Reset Sandbox Identity?") },
            text = {
                Text(
                    "All clone data, sign-ins, and files in the Work Sandbox will be permanently deleted and cannot be restored. " +
                        "Doppelganger will remove the old profile, guide you to create a fresh Work Profile (new ANDROID_ID & Advertising ID), and reinstall your clones."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showResetIdentityConfirm = false
                        onStartIdentityReset()
                    },
                    modifier = Modifier.testTag("confirm_reset_identity_button"),
                ) {
                    Text("Reset Identity")
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetIdentityConfirm = false }) {
                    Text("Cancel")
                }
            },
        )
    }

    if (showDestroySandboxConfirm) {
        AlertDialog(
            onDismissRequest = { showDestroySandboxConfirm = false },
            title = { Text("Destroy Work Sandbox?") },
            text = {
                Text(
                    "This permanently wipes the Doppelganger Work Profile and all cloned app accounts/data inside it. Personal apps are not affected."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showDestroySandboxConfirm = false
                        onDestroySandbox()
                    }
                ) {
                    Text("Destroy Sandbox")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDestroySandboxConfirm = false }) {
                    Text("Cancel")
                }
            },
        )
    }
}

@Composable
private fun SandboxStatusCard(
    sandboxState: SandboxState,
    activeCloneCount: Int,
    onStartProvisioning: () -> Unit,
    onRequestConsent: () -> Unit,
    onToggleQuietMode: (Boolean) -> Unit,
    onOpenSystemWorkSettings: () -> Unit,
    onFreezeAll: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("sandbox_status_card"),
        colors = CardDefaults.cardColors(
            containerColor = when (sandboxState) {
                is SandboxState.Provisioned -> MaterialTheme.colorScheme.primaryContainer
                else -> MaterialTheme.colorScheme.secondaryContainer
            }
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            when (sandboxState) {
                SandboxState.Checking -> {
                    Text(
                        text = "Checking OS Work Sandbox…",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }

                SandboxState.NotProvisioned -> {
                    Text(
                        text = "Work Sandbox Not Set Up",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "Create an OS-native Android Work Profile to run true, hardware-isolated second copies of your apps with separate data & intact signatures.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Button(
                        onClick = onStartProvisioning,
                        modifier = Modifier.testTag("provision_sandbox_button"),
                    ) {
                        Text("Create Work Sandbox")
                    }
                }

                is SandboxState.NeedsCrossProfileConsent -> {
                    Text(
                        text = "Connect Work Sandbox",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "Your Work Sandbox is created! Allow Doppelganger to communicate across profiles so you can 1-tap clone, launch, and freeze apps.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Button(
                        onClick = onRequestConsent,
                        modifier = Modifier.testTag("connect_sandbox_button"),
                    ) {
                        Text("Allow Cross-Profile Control")
                    }
                }

                is SandboxState.Provisioned -> {
                    val statusTitle = when {
                        sandboxState.isQuietModeEnabled -> "Work Sandbox Paused (Quiet Mode)"
                        sandboxState.isConnected -> "Work Sandbox Active"
                        else -> "Work Sandbox Ready (Connecting…)"
                    }
                    Text(
                        text = statusTitle,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = if (sandboxState.isQuietModeEnabled) {
                            "All cloned apps are suspended at the OS level (0% background CPU & battery)."
                        } else {
                            "Isolated Android profile active • Original APK signatures preserved • Split APKs supported."
                        },
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (sandboxState.isQuietModeEnabled) {
                            Button(
                                onClick = {
                                    if (sandboxState.canToggleQuietMode) onToggleQuietMode(false)
                                    else onOpenSystemWorkSettings()
                                }
                            ) {
                                Text("Resume Sandbox")
                            }
                        } else {
                            if (activeCloneCount > 0) {
                                FilledTonalButton(onClick = onFreezeAll) {
                                    Text("Freeze All ($activeCloneCount)")
                                }
                            }
                            OutlinedButton(
                                onClick = {
                                    if (sandboxState.canToggleQuietMode) onToggleQuietMode(true)
                                    else onOpenSystemWorkSettings()
                                }
                            ) {
                                Text(if (sandboxState.canToggleQuietMode) "Quiet Mode" else "Work Settings")
                            }
                        }
                    }
                }

                SandboxState.ForeignWorkProfileExists -> {
                    Text(
                        text = "Existing Work Profile Detected",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "Another app or organization already owns this device's single Work Profile slot. Split-APK export & app inspection remain available.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }

                is SandboxState.NotSupported -> {
                    Text(
                        text = "Sandbox Unavailable",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = sandboxState.reason,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String, trailing: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp, bottom = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
        )
        Text(
            text = trailing,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun CloneAppCard(
    app: InstalledAppInfo,
    canControl: Boolean,
    iconCache: AppIconCache?,
    onCardClick: () -> Unit,
    onLaunch: () -> Unit,
    onToggleFreeze: () -> Unit,
) {
    Card(
        onClick = onCardClick,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("clone_card_${app.packageName}"),
        shape = CardShape,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppIconView(packageName = app.packageName, label = app.label, iconCache = iconCache, badged = true)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text(
                        text = app.displayCloneName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    StatusPill(
                        text = when { app.isSandboxPaused -> "PAUSED"; !app.isSandboxStateKnown -> "UNKNOWN"; app.isFrozenInSandbox -> "FROZEN"; else -> "ACTIVE" },
                        isFrozen = app.isFrozenInSandbox,
                    )
                }
                Text(
                    text = app.cloneMeta,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(8.dp))
            OutlinedButton(
                onClick = onToggleFreeze,
                enabled = canControl,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
            ) {
                Text(if (app.isFrozenInSandbox) "Unfreeze" else "Freeze")
            }
            Spacer(Modifier.width(6.dp))
            Button(
                onClick = onLaunch,
                enabled = canControl,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Text("Launch")
            }
        }
    }
}

@Composable
private fun InstalledAppRow(
    app: InstalledAppInfo,
    iconCache: AppIconCache?,
    canCloneNow: Boolean,
    onRowClick: () -> Unit,
    onCloneClick: () -> Unit,
) {
    Surface(
        onClick = onRowClick,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("app_row_${app.packageName}"),
        tonalElevation = 1.dp,
        shape = RowShape,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AppIconView(packageName = app.packageName, label = app.label, iconCache = iconCache, badged = false)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = app.label,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = app.rowSubtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(8.dp))
            if (app.isClonedInSandbox) {
                StatusPill(text = "Cloned ✓", isFrozen = false)
            } else {
                FilledTonalButton(
                    onClick = onCloneClick,
                    enabled = canCloneNow,
                ) {
                    Text("Clone")
                }
            }
        }
    }
}

@Composable
private fun StatusPill(text: String, isFrozen: Boolean) {
    val bg = if (isFrozen) {
        MaterialTheme.colorScheme.tertiaryContainer
    } else {
        MaterialTheme.colorScheme.primaryContainer
    }
    val fg = if (isFrozen) {
        MaterialTheme.colorScheme.onTertiaryContainer
    } else {
        MaterialTheme.colorScheme.onPrimaryContainer
    }
    Surface(
        color = bg,
        contentColor = fg,
        shape = PillShape,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

@Composable
private fun AppIconView(
    packageName: String,
    label: String,
    iconCache: AppIconCache?,
    badged: Boolean,
) {
    val cached = iconCache?.getCached(packageName)
    val currentBitmap = cached ?: produceState<ImageBitmap?>(
        initialValue = null,
        key1 = packageName,
        key2 = iconCache,
    ) {
        if (iconCache != null) {
            value = iconCache.loadIcon(packageName)
        }
    }.value

    Box(modifier = Modifier.size(46.dp)) {
        if (currentBitmap != null) {
            Image(
                bitmap = currentBitmap,
                contentDescription = label,
                modifier = Modifier
                    .fillMaxSize()
                    .clip(IconShape),
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(IconShape)
                    .background(MaterialTheme.colorScheme.secondaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = label.take(1).uppercase(),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
            }
        }

        if (badged) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .size(16.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "2",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onPrimary,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

@Composable
private fun AppActionsBottomSheet(
    app: InstalledAppInfo,
    sandboxState: SandboxState,
    onLaunchClone: () -> Unit,
    onToggleFreeze: () -> Unit,
    onPinShortcut: () -> Unit,
    onCloneNow: () -> Unit,
    onExportApk: () -> Unit,
    onOpenAppInfo: () -> Unit,
    onOpenAppLocaleSettings: () -> Unit,
    onOpenSystemDualApps: () -> Unit,
    onOpenPrivacyPreset: () -> Unit,
    onResetCloneData: () -> Unit,
    onRenameClone: () -> Unit,
    onRemoveClone: () -> Unit,
    isBusy: Boolean = false,
) {
    val canControl = !isBusy && sandboxState is SandboxState.Provisioned &&
        sandboxState.isConnected && !sandboxState.isQuietModeEnabled
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(bottom = 24.dp),
    ) {
        Column(modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
            Text(
                text = if (app.isClonedInSandbox) app.displayCloneName else app.label,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = buildString {
                    append(app.packageName)
                    if (app.versionName.isNotBlank()) append(" • v${app.versionName}")
                    if (app.totalApkBytes > 0L) append(" • ${FormatUtils.formatBytes(app.totalApkBytes)}")
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        HorizontalDivider()

        if (app.isClonedInSandbox) {
            ListItem(
                headlineContent = { Text("Launch Isolated Clone") },
                supportingContent = { Text("Opens inside Work Sandbox (auto-unfreezes if frozen)") },
                modifier = Modifier.clickable(enabled = canControl, onClick = onLaunchClone),
            )
            ListItem(
                headlineContent = { Text(if (app.isFrozenInSandbox) "Unfreeze Clone" else "Freeze Clone") },
                supportingContent = { Text("Suspends background processes & notifications for 0% battery drain") },
                modifier = Modifier.clickable(enabled = canControl, onClick = onToggleFreeze),
            )
            ListItem(
                headlineContent = { Text("Pin Home Screen Shortcut") },
                supportingContent = { Text("Creates a badged launcher shortcut with auto-unfreeze") },
                modifier = Modifier.clickable(onClick = onPinShortcut),
            )
            ListItem(
                headlineContent = { Text("Privacy Preset (${app.privacyPreset.displayName})") },
                supportingContent = { Text("Deny sensitive permissions inside the Work Sandbox") },
                modifier = Modifier.clickable(enabled = canControl, onClick = onOpenPrivacyPreset),
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ListItem(
                    headlineContent = { Text("App Language") },
                    supportingContent = {
                        Text("Opens per-app language settings inside the Work Sandbox (if supported by the app)")
                    },
                    modifier = Modifier.clickable(enabled = canControl, onClick = onOpenAppLocaleSettings),
                )
            }
            ListItem(
                headlineContent = { Text("Reset App Data") },
                supportingContent = { Text("Clears sign-ins & cookies for this clone only (keeps ANDROID_ID)") },
                modifier = Modifier.clickable(enabled = canControl, onClick = onResetCloneData),
            )
            ListItem(
                headlineContent = { Text("Rename Clone") },
                supportingContent = { Text("Customize display name in Doppelganger") },
                modifier = Modifier.clickable(onClick = onRenameClone),
            )
            ListItem(
                headlineContent = { Text("Need a 3rd Copy? Open System Dual Apps") },
                supportingContent = {
                    Text("Opens device Dual Apps settings. Supported apps and banking compatibility depend on your device.")
                },
                modifier = Modifier.clickable(onClick = onOpenSystemDualApps),
            )
        } else if (sandboxState is SandboxState.Provisioned) {
            ListItem(
                headlineContent = { Text("Clone into Work Sandbox") },
                supportingContent = { Text("Installs isolated copy with separate storage & accounts") },
                modifier = Modifier.clickable(enabled = canControl, onClick = onCloneNow),
            )
        }

        if (app.isInstalledInPersonal) {
            val exportTitle = if (app.splitCount > 0) {
                "Export Split Bundle (.apks — base + ${app.splitCount} splits)"
            } else {
                "Export Standalone APK (.apk)"
            }
            ListItem(
                headlineContent = { Text(exportTitle) },
                supportingContent = { Text("Extracts & shares package archive in the background") },
                modifier = Modifier.clickable(onClick = onExportApk),
            )
        }

        ListItem(
            headlineContent = { Text(if (app.isClonedInSandbox) "Clone App Info" else "System App Info") },
            supportingContent = { Text("Inspect permissions, storage, and system details") },
            modifier = Modifier.clickable(onClick = onOpenAppInfo),
        )

        if (app.isClonedInSandbox) {
            ListItem(
                headlineContent = {
                    Text(if (app.isSystemApp) "Hide System Clone (Keep Data)" else "Remove Clone", color = MaterialTheme.colorScheme.error)
                },
                supportingContent = { Text("System clones are hidden with data retained; other clones are uninstalled after confirmation") },
                modifier = Modifier.clickable(enabled = canControl, onClick = onRemoveClone),
            )
        }
    }
}

@Composable
private fun SandboxInfoDialog(
    sandboxState: SandboxState,
    hasWorkAdsSettings: Boolean,
    onDismiss: () -> Unit,
    onOpenIdentityInspector: () -> Unit,
    onOpenAdsSettings: () -> Unit,
    onOpenSystemDualApps: () -> Unit,
    onRequestResetIdentity: () -> Unit,
    onRequestDestroySandbox: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Doppelganger v2 Sandbox") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    "Doppelganger uses Android's hardware-backed Managed Work Profile to run isolated second instances of apps with separate /data/user storage, intact APK signatures, and split-APK support."
                )
                Text(
                    "Power Tip (Optional 1-tap Quiet Mode):\nadb shell pm grant com.doppelganger.clone android.permission.MODIFY_QUIET_MODE",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                HorizontalDivider()
                TextButton(
                    onClick = onOpenIdentityInspector,
                    modifier = Modifier.testTag("identity_inspector_button"),
                ) {
                    Text("Identity Inspector")
                }
                if (sandboxState is SandboxState.Provisioned && !sandboxState.isQuietModeEnabled && hasWorkAdsSettings) {
                    TextButton(
                        onClick = onOpenAdsSettings,
                        modifier = Modifier.testTag("ads_settings_button"),
                    ) {
                        Text("Advertising ID Settings")
                    }
                }
                TextButton(onClick = onOpenSystemDualApps) {
                    Text("Open System Dual Apps (Copy #3)")
                }
                if (sandboxState is SandboxState.Provisioned && !sandboxState.isQuietModeEnabled) {
                    HorizontalDivider()
                    TextButton(
                        onClick = onRequestResetIdentity,
                        modifier = Modifier.testTag("reset_identity_button"),
                    ) {
                        Text("Reset Identity (New Profile & IDs)…")
                    }
                    TextButton(onClick = onRequestDestroySandbox) {
                        Text(
                            "Destroy Work Sandbox…",
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        },
    )
}

@Composable
private fun IdentityInspectorDialog(
    profileAndroidId: String?,
    clonedApps: List<InstalledAppInfo>,
    hasWorkAdsSettings: Boolean,
    onOpenAdsSettings: () -> Unit,
    onDismiss: () -> Unit,
) {
    val dateFormatter = remember { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Identity Inspector") },
        text = {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .testTag("identity_inspector_content"),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "Work Profile (Separate from Personal)",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
                Text(
                    text = "Profile ANDROID_ID: ${profileAndroidId ?: "Connect sandbox to read"}",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.testTag("inspector_android_id"),
                )
                Text(
                    text = "Changes when the profile is recreated; each clone has its own distinct value.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (hasWorkAdsSettings) {
                    OutlinedButton(onClick = onOpenAdsSettings) {
                        Text("Open Advertising ID Settings")
                    }
                }

                HorizontalDivider()
                Text(
                    text = "Clones (${clonedApps.size})",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                )
                if (clonedApps.isEmpty()) {
                    Text(
                        text = "No cloned apps yet.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    clonedApps.forEach { clone ->
                        val resetText = clone.lastDataResetEpochMs?.let {
                            dateFormatter.format(Date(it))
                        } ?: "Never"
                        val langText = clone.appLocale?.takeIf { it.isNotBlank() } ?: "System default"
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = clone.displayCloneName,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "Preset: ${clone.privacyPreset.displayName} • Language: $langText • Last data reset: $resetText",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                HorizontalDivider()
                Text(
                    text = "Shared with Personal Profile (Does Not Change)",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "Device (Shared): ${Build.BRAND} ${Build.MODEL} • Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(
                    text = "Build.FINGERPRINT (Shared): ${Build.FINGERPRINT}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = "Also shared: ro.* properties, MediaDrm/Widevine device ID, GPU & sensors, screen metrics, kernel, public IP, and Play Integrity verdict.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("inspector_shared_note"),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        },
    )
}

@Composable
private fun IdentityResetBannerCard(
    resetState: IdentityResetState,
    isBusy: Boolean,
    onResume: () -> Unit,
    onCancel: () -> Unit,
    onDismissSummary: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("identity_reset_banner"),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
        ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            when (resetState.step) {
                IdentityResetStep.DESTROYING -> {
                    Text(
                        text = "Identity Reset: Removing Old Profile",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "Waiting for the old Work Sandbox to finish removing before creating a fresh profile.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = onResume, enabled = !isBusy) { Text("Continue") }
                        OutlinedButton(onClick = onCancel, enabled = !isBusy) { Text("Cancel") }
                    }
                }

                IdentityResetStep.AWAITING_PROVISION -> {
                    Text(
                        text = "Identity Reset: Create Fresh Profile",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "Old sandbox removed. Create a new Work Profile to get fresh ANDROID_ID & Advertising ID, then ${resetState.clones.size} clone(s) will be restored.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = onResume, enabled = !isBusy) { Text("Create Fresh Profile") }
                        OutlinedButton(onClick = onCancel, enabled = !isBusy) { Text("Cancel") }
                    }
                }

                IdentityResetStep.REINSTALLING -> {
                    val done = resetState.processedPackages.size
                    val total = resetState.clones.size
                    Text(
                        text = "Identity Reset: Restoring Clones ($done/$total)",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "Confirm each Android install prompt as it appears. If interrupted, tap Resume to continue.",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = onResume, enabled = !isBusy) { Text("Resume") }
                        OutlinedButton(onClick = onCancel, enabled = !isBusy) { Text("Cancel") }
                    }
                }

                IdentityResetStep.COMPLETED -> {
                    Text(
                        text = "Identity Reset Complete",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = buildString {
                            append("Restored: ${resetState.restoredPackages.size}")
                            if (resetState.waitingPackages.isNotEmpty()) {
                                append(" • Waiting for confirmation: ${resetState.waitingPackages.size}")
                            }
                            if (resetState.failedPackages.isNotEmpty()) {
                                append(" • Failed: ${resetState.failedPackages.size}")
                            }
                        },
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Button(onClick = onDismissSummary) { Text("Done") }
                }
            }
        }
    }
}

@Composable
private fun PrivacyPresetDialog(
    app: InstalledAppInfo,
    onDismiss: () -> Unit,
    onSelect: (PrivacyPreset) -> Unit,
) {
    var chosen by remember(app.packageName, app.privacyPreset) { mutableStateOf(app.privacyPreset) }
    val options = listOf(
        Triple(
            PrivacyPreset.OFF,
            "Off (Default)",
            "Resets managed permissions to default. Does not auto-grant; the app can ask again.",
        ),
        Triple(
            PrivacyPreset.STANDARD,
            "Standard",
            "Denies Location, Contacts, Call Log, Phone, and Calendar.",
        ),
        Triple(
            PrivacyPreset.STRICT,
            "Strict",
            "Standard plus Camera, Microphone, Nearby Devices, and Body Sensors / Health.",
        ),
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Privacy Preset") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                options.forEach { (preset, title, subtitle) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { chosen = preset }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = chosen == preset,
                            onClick = { chosen = preset },
                        )
                        Spacer(Modifier.width(8.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(title, fontWeight = FontWeight.SemiBold)
                            Text(
                                subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                HorizontalDivider()
                Text(
                    text = "Warning: Denying Phone or Location can break apps that bind to the device, such as e-wallet and banking apps.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("privacy_preset_warning"),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSelect(chosen) },
                modifier = Modifier.testTag("apply_privacy_preset_button"),
            ) {
                Text("Apply")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}
