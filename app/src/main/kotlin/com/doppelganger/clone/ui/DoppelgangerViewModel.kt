package com.doppelganger.clone.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.doppelganger.clone.data.AppCatalogDataSource
import com.doppelganger.clone.data.CloneMetadataRepository
import com.doppelganger.clone.data.ThemePreferenceRepository
import com.doppelganger.clone.model.AppFilter
import com.doppelganger.clone.model.AppSort
import com.doppelganger.clone.model.BadgeColor
import com.doppelganger.clone.model.CloneMetadata
import com.doppelganger.clone.model.InstalledAppInfo
import com.doppelganger.clone.model.PrivacyPreset
import com.doppelganger.clone.model.SandboxState
import com.doppelganger.clone.model.ThemeMode
import com.doppelganger.clone.sandbox.CloneSandboxManager
import com.doppelganger.clone.sandbox.CrossProfileGuard
import com.doppelganger.clone.sandbox.IdentityResetState
import com.doppelganger.clone.sandbox.IdentityResetStep
import com.doppelganger.clone.sandbox.IdentityResetStore
import com.doppelganger.clone.sandbox.ResetCloneOutcome
import com.doppelganger.clone.sandbox.ResetCloneSnapshot
import com.doppelganger.clone.security.CloneLabelSanitizer
import java.util.Locale
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class DoppelgangerUiState(
    val isLoading: Boolean = true,
    val isBusy: Boolean = false,
    val sandboxState: SandboxState = SandboxState.Checking,
    val searchQuery: String = "",
    val selectedFilter: AppFilter = AppFilter.ALL,
    val selectedSort: AppSort = AppSort.NAME_ASC,
    val clonedApps: List<InstalledAppInfo> = emptyList(),
    val availableApps: List<InstalledAppInfo> = emptyList(),
    val totalInstalledCount: Int = 0,
    val totalClonedCount: Int = 0,
    val frozenClonedCount: Int = 0,
    val totalClonedBytes: Long = 0L,
    val errorMessage: String? = null,
    val identityResetState: IdentityResetState? = null,
    val profileAndroidId: String? = null,
    val hasWorkAdsSettings: Boolean = false,
    val crossProfileGuard: Int? = null,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
)

sealed interface UiEvent {
    data class ShowMessage(val message: String) : UiEvent
    data class OpenPersonalAppInfo(val packageName: String) : UiEvent
    data class RequestPinShortcut(val app: InstalledAppInfo) : UiEvent
    data object LaunchProvisioning : UiEvent
}

interface ShortcutSync {
    suspend fun onCloneStyleChanged(app: InstalledAppInfo)
    suspend fun onClonesRemoved(packages: List<String>)
}

class DoppelgangerViewModel(
    private val catalogDataSource: AppCatalogDataSource,
    private val metadataRepo: CloneMetadataRepository,
    private val sandboxManager: CloneSandboxManager,
    private val resetStore: IdentityResetStore? = null,
    private val themeRepo: ThemePreferenceRepository? = null,
    private val shortcutSync: ShortcutSync? = null,
) : ViewModel() {

    private val isLoadingFlow = MutableStateFlow(true)
    private val isBusyFlow = MutableStateFlow(false)
    private val sandboxStateFlow = MutableStateFlow<SandboxState>(SandboxState.Checking)
    private val allAppsFlow = MutableStateFlow<List<InstalledAppInfo>>(emptyList())
    private val queryFlow = MutableStateFlow("")
    private val filterFlow = MutableStateFlow(AppFilter.ALL)
    private val sortFlow = MutableStateFlow(AppSort.NAME_ASC)
    private val errorFlow = MutableStateFlow<String?>(null)
    private val identityResetFlow = MutableStateFlow<IdentityResetState?>(resetStore?.load())
    private val profileIdentityFlow = MutableStateFlow(ProfileIdentitySnapshot())
    private val themeModeFlow = MutableStateFlow(themeRepo?.loadThemeMode() ?: ThemeMode.SYSTEM)

    private val _events = MutableSharedFlow<UiEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<UiEvent> = _events.asSharedFlow()

    val uiState: StateFlow<DoppelgangerUiState> = combine(
        isLoadingFlow,
        isBusyFlow,
        sandboxStateFlow,
        allAppsFlow,
        combine(
            combine(queryFlow, filterFlow, sortFlow, ::Triple),
            errorFlow,
            identityResetFlow,
            profileIdentityFlow,
            themeModeFlow,
        ) { choices, error, resetState, profileIdentity, themeMode ->
            UiExtras(
                choices = choices,
                error = error,
                resetState = resetState,
                profileAndroidId = profileIdentity.androidId,
                hasWorkAdsSettings = profileIdentity.hasWorkAdsSettings,
                crossProfileGuard = profileIdentity.crossProfileGuard,
                themeMode = themeMode,
            )
        }
    ) { isLoading, isBusy, sandbox, allApps, extras ->
        val (query, filter, sort) = extras.choices
        val error = extras.error
        val resetState = extras.resetState
        val normalizedQuery = query.trim().lowercase(Locale.ROOT)

        val matchingApps = allApps.filter { app ->
            val matchesQuery = normalizedQuery.isEmpty() ||
                app.label.lowercase(Locale.ROOT).contains(normalizedQuery) ||
                app.displayCloneName.lowercase(Locale.ROOT).contains(normalizedQuery) ||
                app.packageName.lowercase(Locale.ROOT).contains(normalizedQuery)

            val matchesFilter = when (filter) {
                AppFilter.ALL -> true
                AppFilter.CLONED -> app.isClonedInSandbox
                AppFilter.FROZEN -> app.isClonedInSandbox && app.isFrozenInSandbox
                AppFilter.USER -> !app.isSystemApp
                AppFilter.SYSTEM -> app.isSystemApp
            }
            matchesQuery && matchesFilter
        }

        val sorted = when (sort) {
            AppSort.NAME_ASC -> matchingApps.sortedBy { it.label.lowercase(Locale.ROOT) }
            AppSort.SIZE_DESC -> matchingApps.sortedByDescending { it.totalApkBytes }
        }

        val cloned = sorted.filter { it.isClonedInSandbox }
        val available = if (filter == AppFilter.CLONED || filter == AppFilter.FROZEN) {
            emptyList()
        } else {
            sorted.filter { it.isInstalledInPersonal }
        }

        val allClones = allApps.filter { it.isClonedInSandbox }
        DoppelgangerUiState(
            isLoading = isLoading,
            isBusy = isBusy,
            sandboxState = sandbox,
            searchQuery = query,
            selectedFilter = filter,
            selectedSort = sort,
            clonedApps = cloned,
            availableApps = available,
            totalInstalledCount = allApps.count { it.isInstalledInPersonal },
            totalClonedCount = allClones.size,
            frozenClonedCount = allClones.count { it.isFrozenInSandbox },
            totalClonedBytes = allClones.sumOf { it.totalApkBytes },
            errorMessage = error,
            identityResetState = resetState,
            profileAndroidId = extras.profileAndroidId,
            hasWorkAdsSettings = extras.hasWorkAdsSettings,
            crossProfileGuard = extras.crossProfileGuard,
            themeMode = extras.themeMode,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = DoppelgangerUiState(themeMode = themeModeFlow.value),
    )

    // Guard toggles are never dropped while another mutation runs: they queue here (latest value per bit)
    // and are written one after another once the VM is free. Declared before init: refresh() may run inline.
    private val pendingGuardWrites = LinkedHashMap<Int, Boolean>()
    private var guardWriteVersion = 0L

    init {
        refresh()
    }

    private var refreshGeneration = 0L
    private var mutationInFlight = false

    fun refresh() {
        if (mutationInFlight) return
        viewModelScope.launch { refreshInternal() }
    }

    fun onSearchQueryChange(newQuery: String) { queryFlow.value = newQuery }
    fun onFilterChange(filter: AppFilter) { filterFlow.value = filter }
    fun onToggleSort() {
        sortFlow.value = if (sortFlow.value == AppSort.NAME_ASC) AppSort.SIZE_DESC else AppSort.NAME_ASC
    }

    private fun message(text: String) { _events.tryEmit(UiEvent.ShowMessage(text)) }

    private fun ready(): Boolean {
        val state = sandboxStateFlow.value
        val ready = state is SandboxState.Provisioned && state.isConnected && !state.isQuietModeEnabled
        if (!ready) message("Connect and resume the Work Sandbox before changing clones.")
        return ready
    }

    // Acquire synchronously: two taps cannot both enter before the first coroutine starts.
    private fun mutate(block: suspend () -> Unit) {
        if (mutationInFlight) return
        mutationInFlight = true
        isBusyFlow.value = true
        refreshGeneration++
        viewModelScope.launch {
            try {
                block()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                errorFlow.value = e.message ?: "Operation failed."
                message(e.message ?: "Operation failed. Please refresh and try again.")
            } finally {
                mutationInFlight = false
                isBusyFlow.value = false
                drainPendingGuardWrites()
            }
        }
    }

    fun cloneApp(app: InstalledAppInfo) = mutate {
        if (!ready()) return@mutate
        val previous = metadataRepo.loadAll()[app.packageName]
        if (sandboxManager.clonePackage(app.packageName)) {
            metadataRepo.upsert((previous ?: CloneMetadata(app.packageName)).copy(
                label = app.label, versionName = app.versionName, isSystemApp = app.isSystemApp,
            ))
            refreshInternal()
            val updatedApp = allAppsFlow.value.firstOrNull { it.packageName == app.packageName }
                ?: app.copy(isClonedInSandbox = true)
            shortcutSync?.onCloneStyleChanged(updatedApp)
            message("Isolated clone created: ${app.label}")
        } else {
            message("Clone was not completed for ${app.label}. No clone metadata was added.")
        }
    }

    fun launchClone(app: InstalledAppInfo) = mutate {
        if (!ready()) return@mutate
        if (!sandboxManager.launchPackage(app.packageName, autoUnfreeze = true)) {
            message("Unable to launch ${app.displayCloneName}")
        }
        refreshInternal()
    }

    fun setCloneFrozen(app: InstalledAppInfo, frozen: Boolean) = mutate {
        if (!ready()) return@mutate
        if (sandboxManager.setPackageFrozen(app.packageName, frozen)) {
            refreshInternal()
            message("${if (frozen) "Frozen" else "Unfrozen"} ${app.displayCloneName}")
        } else message("Failed to update freeze state")
    }

    fun freezeAllClones() = mutate {
        if (!ready()) return@mutate
        val packages = allAppsFlow.value.filter { it.isClonedInSandbox && !it.isFrozenInSandbox }.map { it.packageName }
        if (packages.isEmpty()) { message("All clones are already frozen."); return@mutate }
        val count = sandboxManager.freezePackages(packages)
        refreshInternal()
        message("Frozen $count active clone(s)")
    }

    fun renameClone(app: InstalledAppInfo, newName: String) = mutate {
        val sanitized = CloneLabelSanitizer.label(newName) ?: return@mutate
        metadataRepo.rename(app.packageName, sanitized)
        refreshInternal()
        val updatedApp = allAppsFlow.value.firstOrNull { it.packageName == app.packageName }
            ?: app.copy(customCloneLabel = sanitized)
        shortcutSync?.onCloneStyleChanged(updatedApp)
        message("Renamed clone to $sanitized")
    }

    fun saveAndPinShortcut(
        app: InstalledAppInfo,
        label: String?,
        badgeColor: BadgeColor,
        badgeChar: String?,
    ) = mutate {
        val sanitizedLabel = app.shortcutLabelOverride(label)
        val sanitizedChar = CloneLabelSanitizer.badgeChar(badgeChar)
        val saved = metadataRepo.updateShortcutStyle(
            packageName = app.packageName,
            label = sanitizedLabel,
            badgeColorKey = badgeColor.key,
            badgeChar = sanitizedChar,
        )
        if (!saved) {
            message("Clone is no longer installed.")
            return@mutate
        }
        refreshInternal()
        val updatedApp = allAppsFlow.value.firstOrNull { it.packageName == app.packageName }
            ?: app.copy(
                shortcutLabel = sanitizedLabel,
                badgeColor = badgeColor,
                badgeChar = sanitizedChar ?: "2",
            )
        _events.tryEmit(UiEvent.RequestPinShortcut(updatedApp))
    }

    fun removeClone(app: InstalledAppInfo) = mutate {
        if (!ready()) return@mutate
        metadataRepo.loadAll() // Check readability before changing the OS state.
        if (sandboxManager.removeClone(app.packageName)) {
            metadataRepo.remove(app.packageName)
            refreshInternal()
            shortcutSync?.onClonesRemoved(listOf(app.packageName))
            message(if (app.isSystemApp) "System clone hidden. Its accounts and data are retained." else "Removed ${app.displayCloneName}")
        } else {
            message("Removal was not completed. Clone metadata was preserved.")
            refreshInternal()
        }
    }

    fun openAppDetails(app: InstalledAppInfo) = mutate {
        if (app.isClonedInSandbox) {
            if (!ready()) return@mutate
            if (!sandboxManager.openWorkAppDetails(app.packageName)) message("Unable to open Work Profile app info.")
        } else _events.tryEmit(UiEvent.OpenPersonalAppInfo(app.packageName))
    }

    fun openAppLocaleSettings(app: InstalledAppInfo) = mutate {
        if (!ready()) return@mutate
        if (!sandboxManager.openWorkAppLocaleSettings(app.packageName)) {
            message("This app does not expose per-app language settings.")
        }
    }

    fun openAdsSettings() = mutate {
        if (!ready()) return@mutate
        if (!sandboxManager.openWorkAdsSettings()) {
            message("Advertising ID settings are not available in the Work Sandbox.")
        }
    }

    fun refreshCrossProfileGuard() {
        if (mutationInFlight || pendingGuardWrites.isNotEmpty()) return
        viewModelScope.launch {
            val version = guardWriteVersion
            val sandbox = sandboxStateFlow.value
            if (sandbox is SandboxState.Provisioned &&
                sandbox.isConnected &&
                !sandbox.isQuietModeEnabled
            ) {
                val guardMask = try {
                    sandboxManager.getCrossProfileGuard()
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
                // A toggle tapped while this read was in flight is newer than the mask we just read.
                if (version != guardWriteVersion || mutationInFlight || pendingGuardWrites.isNotEmpty()) return@launch
                profileIdentityFlow.value = profileIdentityFlow.value.copy(
                    crossProfileGuard = guardMask,
                )
            }
        }
    }

    fun setCrossProfileGuard(bit: Int, enabled: Boolean) {
        if (CrossProfileGuard.restrictionFor(bit) == null) return
        guardWriteVersion++
        // Show the tapped state right away; refreshInternal() replaces it with what Android really applied.
        val snapshot = profileIdentityFlow.value
        snapshot.crossProfileGuard?.let { mask ->
            profileIdentityFlow.value = snapshot.copy(
                crossProfileGuard = if (enabled) mask or bit else mask and bit.inv(),
            )
        }
        pendingGuardWrites.remove(bit)
        pendingGuardWrites[bit] = enabled
        if (!mutationInFlight) drainPendingGuardWrites()
    }

    private fun drainPendingGuardWrites() {
        if (pendingGuardWrites.isEmpty() || mutationInFlight) return
        mutate {
            try {
                if (ready()) {
                    while (pendingGuardWrites.isNotEmpty()) {
                        val (bit, enabled) = pendingGuardWrites.entries.first().let { it.key to it.value }
                        pendingGuardWrites.remove(bit)
                        if (!sandboxManager.setCrossProfileGuard(bit, enabled)) {
                            message("Android did not apply this policy.")
                        }
                    }
                } else {
                    pendingGuardWrites.clear()
                }
            } finally {
                // Re-read from Android after the writes instead of trusting the optimistic mask.
                refreshInternal()
            }
        }
    }

    fun toggleQuietMode(enabled: Boolean) = mutate {
        if (sandboxStateFlow.value !is SandboxState.Provisioned) return@mutate
        if (!sandboxManager.requestQuietMode(enabled)) message("Grant MODIFY_QUIET_MODE via ADB or toggle Work Apps in Quick Settings.")
        refreshInternal()
    }

    fun destroySandbox() = mutate {
        if (!ready()) return@mutate
        val storedPackages = metadataRepo.loadAll().keys
        val clonePackages = (storedPackages + allAppsFlow.value.filter { it.isClonedInSandbox }.map { it.packageName }).distinct()
        if (sandboxManager.destroySandbox()) {
            metadataRepo.clearAll()
            clearResetState()
            if (clonePackages.isNotEmpty()) {
                shortcutSync?.onClonesRemoved(clonePackages)
            }
            message("Work Sandbox removed.")
            refreshInternal()
        } else message("Work Sandbox removal was not confirmed. Metadata was preserved.")
    }

    fun clearCloneData(app: InstalledAppInfo) = mutate {
        if (!ready()) return@mutate
        if (sandboxManager.clearCloneData(app.packageName)) {
            if (app.privacyPreset != PrivacyPreset.OFF) {
                sandboxManager.setPrivacyPreset(app.packageName, app.privacyPreset)
            }
            val existing = metadataRepo.loadAll()[app.packageName]
            metadataRepo.upsert(
                (existing ?: CloneMetadata(
                    packageName = app.packageName,
                    label = app.label,
                    versionName = app.versionName,
                    isSystemApp = app.isSystemApp,
                    isFrozen = app.isFrozenInSandbox,
                    privacyPreset = app.privacyPreset,
                )).copy(lastDataResetEpochMs = System.currentTimeMillis())
            )
            refreshInternal()
            message(
                "Reset app data for ${app.displayCloneName}. ANDROID_ID & Advertising ID are unchanged; use Reset Identity for new IDs."
            )
        } else {
            message("Could not reset data for ${app.displayCloneName}.")
        }
    }

    fun setPrivacyPreset(app: InstalledAppInfo, preset: PrivacyPreset) = mutate {
        if (!ready()) return@mutate
        if (sandboxManager.setPrivacyPreset(app.packageName, preset)) {
            val existing = metadataRepo.loadAll()[app.packageName]
            metadataRepo.upsert(
                (existing ?: CloneMetadata(
                    packageName = app.packageName,
                    label = app.label,
                    versionName = app.versionName,
                    isSystemApp = app.isSystemApp,
                    isFrozen = app.isFrozenInSandbox,
                )).copy(privacyPreset = preset)
            )
            refreshInternal()
            val detail = if (preset == PrivacyPreset.OFF) {
                "Privacy preset set to Off for ${app.displayCloneName}. Permissions reset to default; re-grant when the app asks."
            } else {
                "Applied ${preset.displayName} privacy preset to ${app.displayCloneName}."
            }
            message(detail)
        } else {
            message("Could not apply privacy preset to ${app.displayCloneName}.")
        }
    }

    fun startIdentityReset() = mutate {
        if (!ready()) return@mutate
        val currentGuardMask = try {
            sandboxManager.getCrossProfileGuard()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        if (currentGuardMask == null) {
            message("Could not read Cross-Profile Guard settings from the Work Sandbox. Please refresh and try again.")
            return@mutate
        }
        val metadataMap = metadataRepo.loadAll()
        // Snapshot live frozen states + metadata before destroying the profile.
        val snapshots = allAppsFlow.value
            .filter { it.isClonedInSandbox && it.isInstalledInPersonal }
            .map { app ->
                val meta = metadataMap[app.packageName]
                ResetCloneSnapshot(
                    packageName = app.packageName,
                    label = app.label,
                    customLabel = meta?.customLabel ?: app.customCloneLabel,
                    shortcutLabel = meta?.shortcutLabel ?: app.shortcutLabel,
                    isSystemApp = app.isSystemApp,
                    wasFrozen = app.isFrozenInSandbox,
                    privacyPreset = meta?.privacyPreset ?: app.privacyPreset,
                    badgeColorKey = meta?.badgeColorKey ?: app.badgeColor.key,
                    badgeChar = meta?.badgeChar ?: app.badgeChar.takeIf { it != "2" },
                    appLocale = meta?.appLocale ?: app.appLocale,
                )
            }
        val initial = IdentityResetState(
            step = IdentityResetStep.DESTROYING,
            clones = snapshots,
            crossProfileGuard = currentGuardMask,
        )
        persistResetState(initial)
        if (!sandboxManager.destroySandbox()) {
            clearResetState()
            message("Could not remove the existing Work Sandbox. Identity reset canceled.")
            return@mutate
        }
        val awaiting = initial.copy(step = IdentityResetStep.AWAITING_PROVISION)
        persistResetState(awaiting)
        refreshInternal()
        _events.tryEmit(UiEvent.LaunchProvisioning)
    }

    fun resumeIdentityReset() = mutate {
        val current = identityResetFlow.value ?: resetStore?.load() ?: return@mutate
        when (current.step) {
            IdentityResetStep.DESTROYING -> {
                val sandbox = sandboxManager.detectState()
                sandboxStateFlow.value = sandbox
                if (sandbox is SandboxState.NotProvisioned) {
                    persistResetState(current.copy(step = IdentityResetStep.AWAITING_PROVISION))
                    _events.tryEmit(UiEvent.LaunchProvisioning)
                } else {
                    if (sandboxManager.destroySandbox()) {
                        persistResetState(current.copy(step = IdentityResetStep.AWAITING_PROVISION))
                        refreshInternal()
                        _events.tryEmit(UiEvent.LaunchProvisioning)
                    } else {
                        message("Previous Work Sandbox is still present. Try again or cancel reset.")
                    }
                }
            }
            IdentityResetStep.AWAITING_PROVISION -> {
                val sandbox = sandboxManager.detectState()
                sandboxStateFlow.value = sandbox
                if (sandbox is SandboxState.Provisioned && sandbox.isConnected && !sandbox.isQuietModeEnabled) {
                    runResetReinstallLocked(current.copy(step = IdentityResetStep.REINSTALLING))
                } else {
                    _events.tryEmit(UiEvent.LaunchProvisioning)
                }
            }
            IdentityResetStep.REINSTALLING -> {
                if (!ready()) return@mutate
                runResetReinstallLocked(current)
            }
            IdentityResetStep.COMPLETED -> {
                clearResetState()
            }
        }
    }

    fun cancelIdentityReset() = mutate {
        clearResetState()
        refreshInternal()
        message("Identity reset canceled.")
    }

    fun dismissIdentityResetSummary() {
        clearResetState()
    }

    private suspend fun runResetReinstallLocked(startState: IdentityResetState) {
        var state = startState
        persistResetState(state)
        if (state.crossProfileGuard != 0) {
            var failedGuardMask = state.failedGuardBits
            for (bit in CrossProfileGuard.ALL_BITS) {
                if ((state.crossProfileGuard and bit) != 0) {
                    val applied = try {
                        sandboxManager.setCrossProfileGuard(bit, true)
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        false
                    }
                    failedGuardMask = if (applied) {
                        failedGuardMask and bit.inv()
                    } else {
                        failedGuardMask or bit
                    }
                }
            }
            if (failedGuardMask != state.failedGuardBits) {
                state = state.copy(failedGuardBits = failedGuardMask)
                persistResetState(state)
            }
            if (failedGuardMask != 0) {
                val failedCount = Integer.bitCount(failedGuardMask)
                message("Some Cross-Profile Guard settings could not be restored ($failedCount).")
            }
        }
        for (clone in state.remainingClones) {
            val outcome = sandboxManager.clonePackageForReset(clone.packageName)
            when (outcome) {
                ResetCloneOutcome.SUCCEEDED -> {
                    val existing = metadataRepo.loadAll()[clone.packageName]
                    metadataRepo.upsert(
                        (existing ?: CloneMetadata(packageName = clone.packageName)).copy(
                            customLabel = clone.customLabel,
                            shortcutLabel = clone.shortcutLabel,
                            label = clone.label,
                            isSystemApp = clone.isSystemApp,
                            isFrozen = clone.wasFrozen,
                            privacyPreset = clone.privacyPreset,
                            badgeColorKey = clone.badgeColorKey,
                            badgeChar = clone.badgeChar,
                            appLocale = clone.appLocale,
                        )
                    )
                    if (clone.privacyPreset != PrivacyPreset.OFF) {
                        sandboxManager.setPrivacyPreset(clone.packageName, clone.privacyPreset)
                    }
                    if (clone.wasFrozen) {
                        sandboxManager.setPackageFrozen(clone.packageName, true)
                    }
                    state = state.copy(restoredPackages = state.restoredPackages + clone.packageName)
                }
                ResetCloneOutcome.WAITING_CONFIRMATION -> {
                    state = state.copy(waitingPackages = state.waitingPackages + clone.packageName)
                }
                ResetCloneOutcome.FAILED -> {
                    state = state.copy(failedPackages = state.failedPackages + clone.packageName)
                }
            }
            persistResetState(state)
        }
        val completed = state.copy(step = IdentityResetStep.COMPLETED)
        persistResetState(completed)
        refreshInternal()
    }

    private fun persistResetState(state: IdentityResetState) {
        resetStore?.save(state)
        identityResetFlow.value = state
    }

    private fun clearResetState() {
        resetStore?.clear()
        identityResetFlow.value = null
    }

    private suspend fun refreshInternal() {
        val generation = ++refreshGeneration
        if (allAppsFlow.value.isEmpty()) isLoadingFlow.value = true
        try {
            val sandbox = sandboxManager.detectState()
            if (generation == refreshGeneration) sandboxStateFlow.value = sandbox
            val apps = catalogDataSource.loadCatalog(sandbox)
            val profileIdentity = if (sandbox is SandboxState.Provisioned &&
                sandbox.isConnected &&
                !sandbox.isQuietModeEnabled
            ) {
                val androidId = try {
                    sandboxManager.getProfileAndroidId()
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
                val adsAvailable = try {
                    sandboxManager.hasWorkAdsSettings()
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: Exception) {
                    false
                }
                val guardMask = try {
                    sandboxManager.getCrossProfileGuard()
                } catch (e: kotlinx.coroutines.CancellationException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
                ProfileIdentitySnapshot(
                    androidId = androidId,
                    hasWorkAdsSettings = adsAvailable,
                    crossProfileGuard = guardMask,
                )
            } else {
                ProfileIdentitySnapshot()
            }
            if (generation == refreshGeneration) {
                sandboxStateFlow.value = sandbox
                allAppsFlow.value = apps
                profileIdentityFlow.value = profileIdentity
                errorFlow.value = null
            }
            // Auto-advance durable identity reset once the new Work Profile connects.
            val pendingReset = identityResetFlow.value
            if (pendingReset != null &&
                pendingReset.step == IdentityResetStep.AWAITING_PROVISION &&
                sandbox is SandboxState.Provisioned &&
                sandbox.isConnected &&
                !sandbox.isQuietModeEnabled &&
                !mutationInFlight
            ) {
                resumeIdentityReset()
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            if (generation == refreshGeneration) {
                errorFlow.value = e.message ?: "Could not refresh apps."
                message(errorFlow.value!!)
            }
        } finally {
            if (generation == refreshGeneration) isLoadingFlow.value = false
        }
    }

    fun onThemeModeChange(mode: ThemeMode) {
        themeModeFlow.value = mode
        themeRepo?.saveThemeMode(mode)
    }

    override fun onCleared() {
        sandboxManager.disconnect()
        super.onCleared()
    }

    private data class ProfileIdentitySnapshot(
        val androidId: String? = null,
        val hasWorkAdsSettings: Boolean = false,
        val crossProfileGuard: Int? = null,
    )

    private data class UiExtras(
        val choices: Triple<String, AppFilter, AppSort>,
        val error: String?,
        val resetState: IdentityResetState?,
        val profileAndroidId: String?,
        val hasWorkAdsSettings: Boolean,
        val crossProfileGuard: Int?,
        val themeMode: ThemeMode,
    )

    companion object {
        fun factory(
            catalogDataSource: AppCatalogDataSource,
            metadataRepo: CloneMetadataRepository,
            sandboxManager: CloneSandboxManager,
            resetStore: IdentityResetStore? = null,
            themeRepo: ThemePreferenceRepository? = null,
            shortcutSync: ShortcutSync? = null,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return DoppelgangerViewModel(
                    catalogDataSource,
                    metadataRepo,
                    sandboxManager,
                    resetStore,
                    themeRepo,
                    shortcutSync,
                ) as T
            }
        }
    }
}
