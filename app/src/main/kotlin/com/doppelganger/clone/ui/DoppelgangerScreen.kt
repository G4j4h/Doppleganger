package com.doppelganger.clone.ui

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import java.text.DateFormat
import java.util.Date
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.AddToHomeScreen
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.AddModerator
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.BrightnessAuto
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SettingsApplications
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.doppelganger.clone.data.AppIconCache
import com.doppelganger.clone.model.AppFilter
import com.doppelganger.clone.model.AppSort
import com.doppelganger.clone.model.BadgeColor
import com.doppelganger.clone.model.InstalledAppInfo
import com.doppelganger.clone.model.PrivacyPreset
import com.doppelganger.clone.model.SandboxState
import com.doppelganger.clone.model.ThemeMode
import com.doppelganger.clone.sandbox.CrossProfileGuard
import com.doppelganger.clone.sandbox.IdentityResetState
import com.doppelganger.clone.sandbox.IdentityResetStep
import com.doppelganger.clone.security.CloneLabelSanitizer
import com.doppelganger.clone.shortcut.ShortcutHelper
import com.doppelganger.clone.util.FormatUtils
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val CardShape = RoundedCornerShape(16.dp)
private val RowShape = RoundedCornerShape(14.dp)
private val IconShape = RoundedCornerShape(12.dp)
private val PillShape = RoundedCornerShape(8.dp)
private val SearchShape = RoundedCornerShape(14.dp)
private const val QUIET_MODE_ADB_CMD =
    "adb shell pm grant com.doppelganger.clone android.permission.MODIFY_QUIET_MODE"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DoppelgangerScreen(
    state: DoppelgangerUiState,
    snackbarHostState: SnackbarHostState,
    iconCache: AppIconCache?,
    onSearchChange: (String) -> Unit,
    onFilterChange: (AppFilter) -> Unit,
    onToggleSort: () -> Unit,
    onThemeModeChange: (ThemeMode) -> Unit = {},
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
    onConfirmPinShortcut: (InstalledAppInfo, String?, BadgeColor, String) -> Unit = { _, _, _, _ -> },
    onExportApk: (InstalledAppInfo) -> Unit,
    onOpenAppInfo: (InstalledAppInfo) -> Unit,
    onOpenAppLocaleSettings: (InstalledAppInfo) -> Unit = {},
    onOpenAdsSettings: () -> Unit = {},
    onRefreshCrossProfileGuard: () -> Unit = {},
    onSetCrossProfileGuard: (Int, Boolean) -> Unit = { _, _ -> },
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
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var selectedSheetApp by remember { mutableStateOf<InstalledAppInfo?>(null) }
    var customizeShortcutDialogApp by remember { mutableStateOf<InstalledAppInfo?>(null) }
    var renameDialogApp by remember { mutableStateOf<InstalledAppInfo?>(null) }
    var deleteDialogApp by remember { mutableStateOf<InstalledAppInfo?>(null) }
    var resetDataDialogApp by remember { mutableStateOf<InstalledAppInfo?>(null) }
    var privacyPresetDialogApp by remember { mutableStateOf<InstalledAppInfo?>(null) }
    var showSandboxHubSheet by rememberSaveable { mutableStateOf(false) }
    var showIdentityInspector by rememberSaveable { mutableStateOf(false) }
    var showResetIdentityConfirm by rememberSaveable { mutableStateOf(false) }
    var showDestroySandboxConfirm by rememberSaveable { mutableStateOf(false) }

    fun copyToClipboard(label: String, text: String, sensitive: Boolean = false) {
        copyTextToClipboard(context, label, text, sensitive)
        scope.launch { snackbarHostState.showSnackbar("Copied $label to clipboard") }
    }

    LaunchedEffect(showSandboxHubSheet) {
        if (showSandboxHubSheet) {
            onRefreshCrossProfileGuard()
        }
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            Column {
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
                                fontFamily = FontFamily.Monospace,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = onRefresh,
                            modifier = Modifier.testTag("refresh_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Refresh",
                            )
                        }
                        IconButton(
                            onClick = { showSandboxHubSheet = true },
                            modifier = Modifier.testTag("sandbox_settings_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Shield,
                                contentDescription = "Sandbox & Identity",
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                    ),
                )
                if (state.isBusy) {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("busy_indicator"),
                    )
                }
            }
        },
    ) { innerPadding ->
        val canCloneNow = state.sandboxState is SandboxState.Provisioned &&
            !state.sandboxState.isQuietModeEnabled && state.sandboxState.isConnected && !state.isBusy

        PullToRefreshBox(
            isRefreshing = state.isLoading,
            onRefresh = onRefresh,
            modifier = Modifier
                .fillMaxSize()
                .padding(top = innerPadding.calculateTopPadding())
                .consumeWindowInsets(innerPadding)
                .imePadding(),
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("app_lazy_list"),
                contentPadding = PaddingValues(
                    top = 8.dp,
                    bottom = innerPadding.calculateBottomPadding() + 24.dp,
                    start = 16.dp,
                    end = 16.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                state.errorMessage?.let { error ->
                    item(key = "catalog_error", contentType = "catalog_error") {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                            shape = RowShape,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.WarningAmber,
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp),
                                )
                                Text(
                                    text = error,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.testTag("catalog_error"),
                                )
                            }
                        }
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
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = state.searchQuery,
                            onValueChange = onSearchChange,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("search_input"),
                            shape = SearchShape,
                            placeholder = { Text("Search apps or package names…") },
                            singleLine = true,
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.Search,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            },
                            trailingIcon = {
                                if (state.searchQuery.isNotEmpty()) {
                                    IconButton(onClick = { onSearchChange("") }) {
                                        Icon(
                                            imageVector = Icons.Rounded.Close,
                                            contentDescription = "Clear search",
                                        )
                                    }
                                }
                            },
                            colors = OutlinedTextFieldDefaults.colors(
                                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                                unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                            ),
                        )

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            AppFilter.entries.forEach { filter ->
                                val (label, icon) = when (filter) {
                                    AppFilter.ALL -> "All" to Icons.Rounded.GridView
                                    AppFilter.CLONED -> "Cloned (${state.totalClonedCount})" to Icons.Rounded.ContentCopy
                                    AppFilter.FROZEN -> "Frozen (${state.frozenClonedCount})" to Icons.Rounded.AcUnit
                                    AppFilter.USER -> "User" to Icons.Rounded.Person
                                    AppFilter.SYSTEM -> "System" to Icons.Rounded.SettingsApplications
                                }
                                FilterChip(
                                    selected = state.selectedFilter == filter,
                                    onClick = { onFilterChange(filter) },
                                    label = { Text(label) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = icon,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                        )
                                    },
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
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.SwapVert,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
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
                                shape = CardShape,
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                ),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(24.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Search,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(32.dp),
                                    )
                                    Text(
                                        text = "No matching apps found",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                    )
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
    }

    selectedSheetApp?.let { selected ->
        val app = (state.clonedApps + state.availableApps).firstOrNull { it.packageName == selected.packageName } ?: selected
        ModalBottomSheet(
            onDismissRequest = { selectedSheetApp = null },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        ) {
            AppActionsBottomSheet(
                app = app,
                iconCache = iconCache,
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
                    customizeShortcutDialogApp = app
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

    if (showSandboxHubSheet) {
        ModalBottomSheet(
            onDismissRequest = { showSandboxHubSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        ) {
            SandboxIdentityHubSheet(
                state = state,
                onThemeModeChange = onThemeModeChange,
                onCopyText = ::copyToClipboard,
                onSetCrossProfileGuard = onSetCrossProfileGuard,
                onOpenIdentityInspector = {
                    showSandboxHubSheet = false
                    showIdentityInspector = true
                },
                onOpenAdsSettings = {
                    showSandboxHubSheet = false
                    onOpenAdsSettings()
                },
                onOpenSystemDualApps = {
                    showSandboxHubSheet = false
                    onOpenSystemDualApps()
                },
                onRequestResetIdentity = {
                    showSandboxHubSheet = false
                    showResetIdentityConfirm = true
                },
                onRequestDestroySandbox = {
                    showSandboxHubSheet = false
                    showDestroySandboxConfirm = true
                },
                onDismiss = { showSandboxHubSheet = false },
            )
        }
    }

    customizeShortcutDialogApp?.let { app ->
        CustomizeShortcutDialog(
            app = app,
            iconCache = iconCache,
            isBusy = state.isBusy,
            onDismiss = { customizeShortcutDialogApp = null },
            onConfirm = { label, color, badgeChar ->
                customizeShortcutDialogApp = null
                onConfirmPinShortcut(app, label, color, badgeChar)
            },
        )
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
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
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
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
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
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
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
    val isProvisioned = sandboxState is SandboxState.Provisioned
    val isQuiet = (sandboxState as? SandboxState.Provisioned)?.isQuietModeEnabled == true
    val badgeIcon = when {
        isQuiet -> Icons.Rounded.Bedtime
        isProvisioned -> Icons.Rounded.VerifiedUser
        sandboxState is SandboxState.NeedsCrossProfileConsent -> Icons.Rounded.Link
        sandboxState is SandboxState.NotSupported || sandboxState is SandboxState.ForeignWorkProfileExists -> Icons.Rounded.WarningAmber
        else -> Icons.Rounded.Security
    }
    val containerColor = when {
        isQuiet -> MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f)
        isProvisioned -> MaterialTheme.colorScheme.surfaceContainerLowest
        else -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f)
    }
    val borderColor = when {
        isQuiet -> MaterialTheme.colorScheme.tertiary.copy(alpha = 0.45f)
        isProvisioned -> MaterialTheme.colorScheme.secondary.copy(alpha = 0.35f)
        else -> MaterialTheme.colorScheme.outlineVariant
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("sandbox_status_card"),
        shape = CardShape,
        colors = CardDefaults.cardColors(containerColor = containerColor),
        border = BorderStroke(1.dp, borderColor),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    shape = IconShape,
                    color = if (isQuiet) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.primaryContainer,
                    contentColor = if (isQuiet) MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(40.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = badgeIcon,
                            contentDescription = null,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    val title = when (sandboxState) {
                        SandboxState.Checking -> "Checking OS Work Sandbox…"
                        SandboxState.NotProvisioned -> "Work Sandbox Not Set Up"
                        is SandboxState.NeedsCrossProfileConsent -> "Connect Work Sandbox"
                        is SandboxState.Provisioned -> when {
                            sandboxState.isQuietModeEnabled -> "Work Sandbox Paused (Quiet Mode)"
                            sandboxState.isConnected -> "Work Sandbox Active"
                            else -> "Work Sandbox Ready (Connecting…)"
                        }
                        SandboxState.ForeignWorkProfileExists -> "Existing Work Profile Detected"
                        is SandboxState.NotSupported -> "Sandbox Unavailable"
                    }
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    val subtitle = when (sandboxState) {
                        SandboxState.Checking -> "Verifying managed profile availability…"
                        SandboxState.NotProvisioned -> "Create an OS-native Android Work Profile to run true, hardware-isolated second copies of your apps with separate data & intact signatures."
                        is SandboxState.NeedsCrossProfileConsent -> "Your Work Sandbox is created! Allow Doppelganger to communicate across profiles so you can 1-tap clone, launch, and freeze apps."
                        is SandboxState.Provisioned -> if (sandboxState.isQuietModeEnabled) {
                            "All cloned apps are suspended at the OS level (0% background CPU & battery)."
                        } else {
                            "Hardware-isolated profile • Intact APK signatures • Split APKs"
                        }
                        SandboxState.ForeignWorkProfileExists -> "Another app or organization already owns this device's single Work Profile slot. Split-APK export & app inspection remain available."
                        is SandboxState.NotSupported -> sandboxState.reason
                    }
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            when (sandboxState) {
                SandboxState.NotProvisioned -> {
                    Button(
                        onClick = onStartProvisioning,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("provision_sandbox_button"),
                    ) {
                        Icon(Icons.Rounded.AddModerator, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Create Work Sandbox")
                    }
                }

                is SandboxState.NeedsCrossProfileConsent -> {
                    Button(
                        onClick = onRequestConsent,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("connect_sandbox_button"),
                    ) {
                        Icon(Icons.Rounded.Link, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Allow Cross-Profile Control")
                    }
                }

                is SandboxState.Provisioned -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (sandboxState.isQuietModeEnabled) {
                            Button(
                                onClick = {
                                    if (sandboxState.canToggleQuietMode) onToggleQuietMode(false)
                                    else onOpenSystemWorkSettings()
                                },
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Resume Sandbox")
                            }
                        } else {
                            if (activeCloneCount > 0) {
                                FilledTonalButton(
                                    onClick = onFreezeAll,
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(Icons.Rounded.AcUnit, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Freeze All ($activeCloneCount)", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            OutlinedButton(
                                onClick = {
                                    if (sandboxState.canToggleQuietMode) onToggleQuietMode(true)
                                    else onOpenSystemWorkSettings()
                                },
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Rounded.Bedtime, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    if (sandboxState.canToggleQuietMode) "Quiet Mode" else "Work Settings",
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }

                else -> Unit
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String, trailing: String = "") {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp, bottom = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (trailing.isNotEmpty()) {
            Text(
                text = trailing,
                style = MaterialTheme.typography.labelMedium,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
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
    val isFrozen = app.isFrozenInSandbox
    val cardColor = if (isFrozen) {
        MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.30f)
    } else {
        MaterialTheme.colorScheme.surfaceContainerLowest
    }
    val borderColor = if (isFrozen) {
        MaterialTheme.colorScheme.tertiary.copy(alpha = 0.40f)
    } else {
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.70f)
    }

    Card(
        onClick = onCardClick,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("clone_card_${app.packageName}"),
        shape = CardShape,
        colors = CardDefaults.cardColors(containerColor = cardColor),
        border = BorderStroke(1.dp, borderColor),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AppIconView(
                    packageName = app.packageName,
                    label = app.label,
                    iconCache = iconCache,
                    badged = true,
                    badgeColor = app.badgeColor,
                    badgeChar = app.badgeChar,
                )
                Spacer(Modifier.width(12.dp))
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        text = app.displayCloneName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = app.cloneMeta,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    StatusPill(
                        text = when {
                            app.isSandboxPaused -> "PAUSED"
                            !app.isSandboxStateKnown -> "UNKNOWN"
                            app.isFrozenInSandbox -> "FROZEN"
                            else -> "ACTIVE"
                        },
                        isFrozen = app.isFrozenInSandbox,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(
                    onClick = onToggleFreeze,
                    enabled = canControl,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AcUnit,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(if (app.isFrozenInSandbox) "Unfreeze" else "Freeze")
                }
                Button(
                    onClick = onLaunch,
                    enabled = canControl,
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("Launch")
                }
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
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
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
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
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
                    fontFamily = FontFamily.Monospace,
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
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp),
                    )
                    Spacer(Modifier.width(6.dp))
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
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (isFrozen) {
                Icon(
                    imageVector = Icons.Rounded.AcUnit,
                    contentDescription = null,
                    modifier = Modifier.size(11.dp),
                )
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
private fun AppIconView(
    packageName: String,
    label: String,
    iconCache: AppIconCache?,
    badged: Boolean,
    badgeColor: BadgeColor = BadgeColor.INDIGO,
    badgeChar: String = "2",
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

    Box(modifier = Modifier.size(48.dp)) {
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
                    .size(18.dp)
                    .clip(CircleShape)
                    .background(Color(badgeColor.argb)),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = badgeChar,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

@Composable
private fun AppActionsBottomSheet(
    app: InstalledAppInfo,
    iconCache: AppIconCache?,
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
    val sheetItemColors = ListItemDefaults.colors(containerColor = Color.Transparent)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(bottom = 24.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            AppIconView(
                packageName = app.packageName,
                label = app.label,
                iconCache = iconCache,
                badged = app.isClonedInSandbox,
                badgeColor = app.badgeColor,
                badgeChar = app.badgeChar,
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = if (app.isClonedInSandbox) app.displayCloneName else app.label,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = buildString {
                        append(app.packageName)
                        if (app.versionName.isNotBlank()) append(" • v${app.versionName}")
                        if (app.totalApkBytes > 0L) append(" • ${FormatUtils.formatBytes(app.totalApkBytes)}")
                    },
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

        if (app.isClonedInSandbox) {
            SheetGroupTitle("PRIMARY CONTROLS")
            ActionRow(
                icon = Icons.Rounded.PlayArrow,
                title = "Launch Isolated Clone",
                subtitle = "Opens inside Work Sandbox (auto-unfreezes if frozen)",
                enabled = canControl,
                colors = sheetItemColors,
                onClick = onLaunchClone,
            )
            ActionRow(
                icon = Icons.Rounded.AcUnit,
                iconTint = MaterialTheme.colorScheme.tertiary,
                title = if (app.isFrozenInSandbox) "Unfreeze Clone" else "Freeze Clone",
                subtitle = "Suspends background processes & notifications for 0% battery drain",
                enabled = canControl,
                colors = sheetItemColors,
                onClick = onToggleFreeze,
            )
            ActionRow(
                icon = Icons.AutoMirrored.Rounded.AddToHomeScreen,
                title = "Pin Home Screen Shortcut",
                subtitle = "Creates a badged launcher shortcut with auto-unfreeze",
                colors = sheetItemColors,
                onClick = onPinShortcut,
            )

            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
            )
            SheetGroupTitle("PRIVACY & DATA")
            ActionRow(
                icon = Icons.Rounded.Shield,
                title = "Privacy Preset (${app.privacyPreset.displayName})",
                subtitle = "Deny sensitive permissions inside the Work Sandbox",
                enabled = canControl,
                showChevron = true,
                colors = sheetItemColors,
                onClick = onOpenPrivacyPreset,
            )
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ActionRow(
                    icon = Icons.Rounded.Translate,
                    title = "App Language",
                    subtitle = "Opens per-app language settings inside the Work Sandbox (if supported)",
                    enabled = canControl,
                    showChevron = true,
                    colors = sheetItemColors,
                    onClick = onOpenAppLocaleSettings,
                )
            }
            ActionRow(
                icon = Icons.Rounded.RestartAlt,
                title = "Reset App Data",
                subtitle = "Clears sign-ins & cookies for this clone only (keeps ANDROID_ID)",
                enabled = canControl,
                colors = sheetItemColors,
                onClick = onResetCloneData,
            )
            ActionRow(
                icon = Icons.Rounded.Edit,
                title = "Rename Clone",
                subtitle = "Customize display name in Doppelganger",
                colors = sheetItemColors,
                onClick = onRenameClone,
            )
        } else if (sandboxState is SandboxState.Provisioned) {
            SheetGroupTitle("CLONING")
            ActionRow(
                icon = Icons.Rounded.ContentCopy,
                title = "Clone into Work Sandbox",
                subtitle = "Installs isolated copy with separate storage & accounts",
                enabled = canControl,
                colors = sheetItemColors,
                onClick = onCloneNow,
            )
        }

        HorizontalDivider(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
        )
        SheetGroupTitle("ADVANCED & DANGER")

        if (app.isInstalledInPersonal) {
            val exportTitle = if (app.splitCount > 0) {
                "Export Split Bundle (.apks — base + ${app.splitCount} splits)"
            } else {
                "Export Standalone APK (.apk)"
            }
            ActionRow(
                icon = Icons.Rounded.Archive,
                title = exportTitle,
                subtitle = "Extracts & shares package archive in the background",
                colors = sheetItemColors,
                onClick = onExportApk,
            )
        }

        ActionRow(
            icon = Icons.Rounded.Info,
            title = if (app.isClonedInSandbox) "Clone App Info" else "System App Info",
            subtitle = if (app.isClonedInSandbox) {
                "Storage, clear cache, force stop"
            } else {
                "Inspect permissions, storage, and system details"
            },
            colors = sheetItemColors,
            onClick = onOpenAppInfo,
        )

        if (app.isClonedInSandbox) {
            ActionRow(
                icon = Icons.Rounded.ContentCopy,
                title = "Need a 3rd Copy? Open System Dual Apps",
                subtitle = "Opens device Dual Apps settings (device-dependent)",
                showChevron = true,
                colors = sheetItemColors,
                onClick = onOpenSystemDualApps,
            )

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                shape = RowShape,
                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.35f)),
            ) {
                ListItem(
                    leadingContent = {
                        Icon(
                            imageVector = if (app.isSystemApp) Icons.Rounded.VisibilityOff else Icons.Rounded.DeleteOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                        )
                    },
                    headlineContent = {
                        Text(
                            text = if (app.isSystemApp) "Hide System Clone (Keep Data)" else "Remove Clone",
                            color = MaterialTheme.colorScheme.error,
                            fontWeight = FontWeight.SemiBold,
                        )
                    },
                    supportingContent = {
                        Text(
                            text = "System clones are hidden with data retained; other clones are uninstalled after confirmation",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                    },
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    modifier = Modifier.clickable(enabled = canControl, role = Role.Button, onClick = onRemoveClone),
                )
            }
        }
    }
}

@Composable
private fun SheetGroupTitle(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 4.dp),
    )
}

@Composable
private fun ActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    showChevron: Boolean = false,
    iconTint: Color = MaterialTheme.colorScheme.primary,
    colors: androidx.compose.material3.ListItemColors = ListItemDefaults.colors(containerColor = Color.Transparent),
) {
    ListItem(
        leadingContent = {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (enabled) iconTint else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
            )
        },
        headlineContent = {
            Text(
                text = title,
                fontWeight = FontWeight.Medium,
            )
        },
        supportingContent = {
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        trailingContent = if (showChevron) {
            {
                Icon(
                    imageVector = Icons.Rounded.ChevronRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        } else {
            null
        },
        colors = colors,
        modifier = Modifier.clickable(enabled = enabled, role = Role.Button, onClick = onClick),
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SandboxIdentityHubSheet(
    state: DoppelgangerUiState,
    onThemeModeChange: (ThemeMode) -> Unit,
    onCopyText: (String, String, Boolean) -> Unit,
    onSetCrossProfileGuard: (Int, Boolean) -> Unit,
    onOpenIdentityInspector: () -> Unit,
    onOpenAdsSettings: () -> Unit,
    onOpenSystemDualApps: () -> Unit,
    onRequestResetIdentity: () -> Unit,
    onRequestDestroySandbox: () -> Unit,
    onDismiss: () -> Unit,
) {
    val sandboxState = state.sandboxState
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Sandbox & Identity",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        }

        // Work Profile Summary Card
        val isQuiet = (sandboxState as? SandboxState.Provisioned)?.isQuietModeEnabled == true
        val hubStatusIcon = when {
            isQuiet -> Icons.Rounded.Bedtime
            sandboxState is SandboxState.Provisioned -> Icons.Rounded.VerifiedUser
            sandboxState is SandboxState.NeedsCrossProfileConsent -> Icons.Rounded.Link
            sandboxState is SandboxState.NotSupported || sandboxState is SandboxState.ForeignWorkProfileExists -> Icons.Rounded.WarningAmber
            else -> Icons.Rounded.Security
        }
        val hubIconContainerColor = when {
            isQuiet -> MaterialTheme.colorScheme.tertiaryContainer
            sandboxState is SandboxState.NotSupported || sandboxState is SandboxState.ForeignWorkProfileExists -> MaterialTheme.colorScheme.errorContainer
            sandboxState is SandboxState.Provisioned -> MaterialTheme.colorScheme.primaryContainer
            else -> MaterialTheme.colorScheme.secondaryContainer
        }
        val hubIconContentColor = when {
            isQuiet -> MaterialTheme.colorScheme.onTertiaryContainer
            sandboxState is SandboxState.NotSupported || sandboxState is SandboxState.ForeignWorkProfileExists -> MaterialTheme.colorScheme.onErrorContainer
            sandboxState is SandboxState.Provisioned -> MaterialTheme.colorScheme.onPrimaryContainer
            else -> MaterialTheme.colorScheme.onSecondaryContainer
        }
        val hubStatusTitle = when (sandboxState) {
            SandboxState.Checking -> "Checking OS Work Sandbox…"
            SandboxState.NotProvisioned -> "Work Sandbox Not Set Up"
            is SandboxState.NeedsCrossProfileConsent -> "Connect Work Sandbox"
            is SandboxState.Provisioned -> when {
                sandboxState.isQuietModeEnabled -> "Work Sandbox Paused (Quiet Mode)"
                sandboxState.isConnected -> "Hardware-backed Managed Profile"
                else -> "Work Sandbox Ready (Connecting…)"
            }
            SandboxState.ForeignWorkProfileExists -> "Existing Work Profile Detected"
            is SandboxState.NotSupported -> "Sandbox Unavailable"
        }
        val hubStatusSubtitle = when (sandboxState) {
            SandboxState.Checking -> "Verifying managed profile availability…"
            SandboxState.NotProvisioned -> "No managed profile is provisioned yet. Create a Work Sandbox from the home screen to isolate clones."
            is SandboxState.NeedsCrossProfileConsent -> "Managed profile created. Allow cross-profile consent to control clones."
            is SandboxState.Provisioned -> if (sandboxState.isQuietModeEnabled) {
                "All cloned apps are suspended at the OS level (0% background CPU & battery)."
            } else {
                "Isolated /data/user storage • Intact APK signatures • Split-APK support."
            }
            SandboxState.ForeignWorkProfileExists -> "Another app or organization already owns this device's single Work Profile slot."
            is SandboxState.NotSupported -> sandboxState.reason
        }
        Card(
            shape = CardShape,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    shape = IconShape,
                    color = hubIconContainerColor,
                    contentColor = hubIconContentColor,
                    modifier = Modifier.size(40.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(hubStatusIcon, contentDescription = null, modifier = Modifier.size(22.dp))
                    }
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = hubStatusTitle,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = hubStatusSubtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        // Appearance / Theme Mode Selector (System / Light / Dark)
        SectionHeader(title = "APPEARANCE")
        Card(
            shape = CardShape,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.testTag("appearance_section"),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    val modes = ThemeMode.entries
                    modes.forEachIndexed { index, mode ->
                        val icon = when (mode) {
                            ThemeMode.SYSTEM -> Icons.Rounded.BrightnessAuto
                            ThemeMode.LIGHT -> Icons.Rounded.LightMode
                            ThemeMode.DARK -> Icons.Rounded.DarkMode
                        }
                        SegmentedButton(
                            selected = state.themeMode == mode,
                            onClick = { onThemeModeChange(mode) },
                            shape = SegmentedButtonDefaults.itemShape(index = index, count = modes.size),
                            icon = {
                                Icon(
                                    imageVector = icon,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                            },
                            modifier = Modifier.testTag("theme_mode_${mode.storageValue}"),
                        ) {
                            Text(mode.displayName, maxLines = 1)
                        }
                    }
                }
                Text(
                    text = when (state.themeMode) {
                        ThemeMode.SYSTEM -> "Follows device theme & Material You dynamic colors."
                        ThemeMode.LIGHT -> "Always uses Doppelganger crisp light palette."
                        ThemeMode.DARK -> "Always uses Doppelganger obsidian dark palette."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // Identity Inspector Card
        SectionHeader(title = "IDENTITY INSPECTOR")
        Card(
            shape = CardShape,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "Profile ANDROID_ID",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Surface(
                    shape = RowShape,
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = state.profileAndroidId ?: "Connect sandbox to read",
                            style = MaterialTheme.typography.bodyMedium,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (!state.profileAndroidId.isNullOrBlank()) {
                            IconButton(
                                onClick = { onCopyText("ANDROID_ID", state.profileAndroidId, true) },
                                modifier = Modifier
                                    .size(32.dp)
                                    .testTag("copy_android_id_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ContentCopy,
                                    contentDescription = "Copy ANDROID_ID",
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilledTonalButton(
                        onClick = onOpenIdentityInspector,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("identity_inspector_button"),
                    ) {
                        Icon(Icons.Rounded.Fingerprint, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Identity Inspector", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (sandboxState is SandboxState.Provisioned && !sandboxState.isQuietModeEnabled && state.hasWorkAdsSettings) {
                        OutlinedButton(
                            onClick = onOpenAdsSettings,
                            modifier = Modifier.testTag("ads_settings_button"),
                        ) {
                            Text("Ads ID")
                        }
                    }
                }
            }
        }

        // Cross-Profile Guard Card
        SectionHeader(title = "CROSS-PROFILE GUARD")
        val guardMask = state.crossProfileGuard
        // Not gated on isBusy: the VM queues toggles while another operation runs, so no tap is lost.
        val canEditGuard = guardMask != null &&
            sandboxState is SandboxState.Provisioned &&
            sandboxState.isConnected &&
            !sandboxState.isQuietModeEnabled
        Card(
            shape = CardShape,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.testTag("cross_profile_guard_section"),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Block Work → Personal clipboard",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(
                            text = "Requests Android to stop clones' copied text from reaching Personal apps.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = ((guardMask ?: 0) and CrossProfileGuard.BLOCK_WORK_TO_PERSONAL_CLIPBOARD) != 0,
                        onCheckedChange = { enabled ->
                            onSetCrossProfileGuard(CrossProfileGuard.BLOCK_WORK_TO_PERSONAL_CLIPBOARD, enabled)
                        },
                        enabled = canEditGuard,
                        modifier = Modifier.testTag("guard_block_work_to_personal_clipboard"),
                    )
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Block Personal → Work data",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(
                            text = "Requests Android to block sharing, file picking and copied text from Personal into clones. Some device makers handle this differently.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = ((guardMask ?: 0) and CrossProfileGuard.BLOCK_PERSONAL_TO_WORK_DATA) != 0,
                        onCheckedChange = { enabled ->
                            onSetCrossProfileGuard(CrossProfileGuard.BLOCK_PERSONAL_TO_WORK_DATA, enabled)
                        },
                        enabled = canEditGuard,
                        modifier = Modifier.testTag("guard_block_personal_to_work_data"),
                    )
                }
            }
        }

        // Power Tip Card
        SectionHeader(title = "POWER TIP")
        Card(
            shape = CardShape,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Terminal,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = "Optional 1-tap Quiet Mode via ADB",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Surface(
                    shape = RowShape,
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = QUIET_MODE_ADB_CMD,
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(
                            onClick = { onCopyText("ADB command", QUIET_MODE_ADB_CMD, false) },
                            modifier = Modifier
                                .size(32.dp)
                                .testTag("copy_adb_command_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ContentCopy,
                                contentDescription = "Copy ADB command",
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
                TextButton(
                    onClick = onOpenSystemDualApps,
                    contentPadding = PaddingValues(horizontal = 4.dp),
                ) {
                    Text("Open System Dual Apps (Copy #3)")
                }
            }
        }

        // Danger Zone
        if (sandboxState is SandboxState.Provisioned && !sandboxState.isQuietModeEnabled) {
            SectionHeader(title = "DANGER ZONE")
            Surface(
                shape = CardShape,
                color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.30f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.40f)),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    ListItem(
                        leadingContent = {
                            Icon(
                                imageVector = Icons.Rounded.Fingerprint,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                            )
                        },
                        headlineContent = {
                            Text(
                                text = "Reset Identity (New Profile & IDs)…",
                                color = MaterialTheme.colorScheme.error,
                                fontWeight = FontWeight.SemiBold,
                            )
                        },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = Modifier
                            .clickable(role = Role.Button, onClick = onRequestResetIdentity)
                            .testTag("reset_identity_button"),
                    )
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        color = MaterialTheme.colorScheme.error.copy(alpha = 0.25f),
                    )
                    ListItem(
                        leadingContent = {
                            Icon(
                                imageVector = Icons.Rounded.DeleteForever,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                            )
                        },
                        headlineContent = {
                            Text(
                                text = "Destroy Work Sandbox…",
                                color = MaterialTheme.colorScheme.error,
                                fontWeight = FontWeight.SemiBold,
                            )
                        },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = Modifier.clickable(role = Role.Button, onClick = onRequestDestroySandbox),
                    )
                }
            }
        }
    }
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
                    fontFamily = FontFamily.Monospace,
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
                    fontFamily = FontFamily.Monospace,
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
        shape = CardShape,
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
                    if (resetState.failedGuardBits != 0) {
                        val failedCount = Integer.bitCount(resetState.failedGuardBits)
                        Text(
                            text = "Cross-Profile Guard: $failedCount setting${if (failedCount == 1) "" else "s"} could not be restored. Review them in Sandbox & Identity.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.testTag("identity_reset_failed_guard_note"),
                        )
                    }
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

@Composable
private fun CustomizeShortcutDialog(
    app: InstalledAppInfo,
    iconCache: AppIconCache?,
    isBusy: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (label: String?, color: BadgeColor, badgeChar: String) -> Unit,
) {
    var labelText by remember(app.packageName) { mutableStateOf(app.shortcutDisplayLabel) }
    var selectedColor by remember(app.packageName) { mutableStateOf(app.badgeColor) }
    var badgeCharText by remember(app.packageName) { mutableStateOf(app.badgeChar) }

    val cachedIcon = iconCache?.getCached(app.packageName)
    val loadedIcon = cachedIcon ?: produceState<ImageBitmap?>(
        initialValue = null,
        key1 = app.packageName,
        key2 = iconCache,
    ) {
        if (iconCache != null) {
            value = iconCache.loadIcon(app.packageName)
        }
    }.value

    var previewBitmap by remember(app.packageName) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(
        app.packageName,
        app.label,
        loadedIcon,
        selectedColor,
        badgeCharText,
    ) {
        val sourceBitmap = loadedIcon?.asAndroidBitmap()
        val rendered = withContext(Dispatchers.Default) {
            val full = ShortcutHelper.renderShortcutBitmap(
                source = sourceBitmap,
                label = app.label,
                color = selectedColor,
                char = badgeCharText,
            )
            val viewport = ShortcutHelper.cropAdaptiveViewport(full)
            full.recycle()
            viewport
        }
        previewBitmap = rendered.asImageBitmap()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier
            .padding(horizontal = 24.dp)
            .widthIn(min = 280.dp, max = 560.dp),
        title = { Text("Customize Shortcut") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.size(72.dp),
                    ) {
                        val preview = previewBitmap
                        if (preview != null) {
                            Image(
                                bitmap = preview,
                                contentDescription = "Shortcut icon preview",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .testTag("shortcut_preview_image"),
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .background(MaterialTheme.colorScheme.surfaceContainerLow),
                            )
                        }
                    }
                    Text(
                        text = CloneLabelSanitizer.ellipsizedLabel(labelText) ?: app.shortcutDisplayLabel,
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("shortcut_preview_label"),
                    )
                }

                OutlinedTextField(
                    value = labelText,
                    onValueChange = { labelText = it },
                    singleLine = true,
                    label = { Text("Shortcut label") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("shortcut_label_input"),
                )

                Text(
                    text = "Badge color",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .selectableGroup(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    BadgeColor.entries.forEach { color ->
                        val isSelected = selectedColor == color
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(Color(color.argb))
                                .then(
                                    if (isSelected) {
                                        Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                                    } else {
                                        Modifier
                                    }
                                )
                                .selectable(
                                    selected = isSelected,
                                    onClick = { selectedColor = color },
                                    role = Role.RadioButton,
                                )
                                .semantics {
                                    contentDescription = color.key
                                }
                                .testTag("badge_color_${color.key}"),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = badgeCharText,
                    onValueChange = { input ->
                        val filtered = input.trim().uppercase(Locale.ROOT)
                            .filter { it in 'A'..'Z' || it in '0'..'9' }
                        badgeCharText = when {
                            filtered.isEmpty() -> ""
                            filtered.length == 1 -> filtered
                            badgeCharText.length == 1 && filtered.startsWith(badgeCharText) -> filtered.takeLast(1)
                            badgeCharText.length == 1 && filtered.endsWith(badgeCharText) -> filtered.take(1)
                            else -> filtered.takeLast(1)
                        }
                    },
                    singleLine = true,
                    label = { Text("Badge character (A–Z or 0–9)") },
                    placeholder = { Text("2") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("badge_char_input"),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val sanitizedLabel = app.shortcutLabelOverride(labelText)
                    val sanitizedChar = CloneLabelSanitizer.badgeChar(badgeCharText) ?: "2"
                    onConfirm(sanitizedLabel, selectedColor, sanitizedChar)
                },
                enabled = !isBusy,
                modifier = Modifier.testTag("confirm_pin_shortcut_button"),
            ) {
                Text("Pin to Home Screen")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
    )
}

@SuppressLint("InlinedApi")
private fun copyTextToClipboard(
    context: Context,
    label: String,
    text: String,
    sensitive: Boolean,
) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
    val clip = ClipData.newPlainText(label, text).apply {
        if (sensitive) {
            description.extras = PersistableBundle().apply {
                putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
            }
        }
    }
    cm?.setPrimaryClip(clip)
}
