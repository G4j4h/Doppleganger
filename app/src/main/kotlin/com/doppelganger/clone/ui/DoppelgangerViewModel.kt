package com.doppelganger.clone.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.doppelganger.clone.data.AppCatalogDataSource
import com.doppelganger.clone.data.CloneMetadataRepository
import com.doppelganger.clone.model.AppFilter
import com.doppelganger.clone.model.AppSort
import com.doppelganger.clone.model.CloneMetadata
import com.doppelganger.clone.model.InstalledAppInfo
import com.doppelganger.clone.model.SandboxState
import com.doppelganger.clone.sandbox.CloneSandboxManager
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
)

sealed interface UiEvent {
    data class ShowMessage(val message: String) : UiEvent
    data class OpenPersonalAppInfo(val packageName: String) : UiEvent
}

class DoppelgangerViewModel(
    private val catalogDataSource: AppCatalogDataSource,
    private val metadataRepo: CloneMetadataRepository,
    private val sandboxManager: CloneSandboxManager,
) : ViewModel() {

    private val isLoadingFlow = MutableStateFlow(true)
    private val isBusyFlow = MutableStateFlow(false)
    private val sandboxStateFlow = MutableStateFlow<SandboxState>(SandboxState.Checking)
    private val allAppsFlow = MutableStateFlow<List<InstalledAppInfo>>(emptyList())
    private val queryFlow = MutableStateFlow("")
    private val filterFlow = MutableStateFlow(AppFilter.ALL)
    private val sortFlow = MutableStateFlow(AppSort.NAME_ASC)

    private val _events = MutableSharedFlow<UiEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<UiEvent> = _events.asSharedFlow()

    val uiState: StateFlow<DoppelgangerUiState> = combine(
        isLoadingFlow,
        isBusyFlow,
        sandboxStateFlow,
        allAppsFlow,
        combine(queryFlow, filterFlow, sortFlow, ::Triple)
    ) { isLoading, isBusy, sandbox, allApps, (query, filter, sort) ->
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
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = DoppelgangerUiState(),
    )

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            if (allAppsFlow.value.isEmpty()) {
                isLoadingFlow.value = true
            }
            val sandbox = sandboxManager.detectState()
            sandboxStateFlow.value = sandbox
            val apps = catalogDataSource.loadCatalog(sandbox)
            allAppsFlow.value = apps
            isLoadingFlow.value = false
        }
    }

    fun onSearchQueryChange(newQuery: String) {
        queryFlow.value = newQuery
    }

    fun onFilterChange(filter: AppFilter) {
        filterFlow.value = filter
    }

    fun onToggleSort() {
        sortFlow.value = when (sortFlow.value) {
            AppSort.NAME_ASC -> AppSort.SIZE_DESC
            AppSort.SIZE_DESC -> AppSort.NAME_ASC
        }
    }

    fun cloneApp(app: InstalledAppInfo) {
        viewModelScope.launch {
            val sandbox = sandboxStateFlow.value
            if (sandbox !is SandboxState.Provisioned) {
                _events.tryEmit(
                    UiEvent.ShowMessage("Set up & connect the Work Sandbox first to create an isolated clone.")
                )
                return@launch
            }
            if (sandbox.isQuietModeEnabled) {
                _events.tryEmit(UiEvent.ShowMessage("Resume the Work Sandbox before cloning apps."))
                return@launch
            }
            isBusyFlow.value = true
            try {
                val ok = sandboxManager.clonePackage(app.packageName)
                if (ok) {
                    metadataRepo.upsert(CloneMetadata(packageName = app.packageName))
                    refreshInternal()
                    _events.tryEmit(UiEvent.ShowMessage("Isolated clone created: ${app.label}"))
                } else {
                    _events.tryEmit(UiEvent.ShowMessage("Could not clone ${app.label} into Work Sandbox"))
                }
            } finally {
                isBusyFlow.value = false
            }
        }
    }

    fun launchClone(app: InstalledAppInfo) {
        viewModelScope.launch {
            val sandbox = sandboxStateFlow.value
            if (sandbox !is SandboxState.Provisioned || sandbox.isQuietModeEnabled) {
                _events.tryEmit(UiEvent.ShowMessage("Work Sandbox is paused or not connected."))
                return@launch
            }
            val wasFrozen = app.isFrozenInSandbox
            val ok = sandboxManager.launchPackage(app.packageName, autoUnfreeze = true)
            if (ok) {
                if (wasFrozen) refreshInternal()
            } else {
                _events.tryEmit(UiEvent.ShowMessage("Unable to launch ${app.displayCloneName}"))
            }
        }
    }

    fun setCloneFrozen(app: InstalledAppInfo, frozen: Boolean) {
        viewModelScope.launch {
            isBusyFlow.value = true
            try {
                val ok = sandboxManager.setPackageFrozen(app.packageName, frozen)
                if (ok) {
                    refreshInternal()
                    val verb = if (frozen) "Frozen" else "Unfrozen"
                    _events.tryEmit(UiEvent.ShowMessage("$verb ${app.displayCloneName}"))
                } else {
                    _events.tryEmit(UiEvent.ShowMessage("Failed to update freeze state"))
                }
            } finally {
                isBusyFlow.value = false
            }
        }
    }

    fun freezeAllClones() {
        viewModelScope.launch {
            val activePackages = allAppsFlow.value
                .filter { it.isClonedInSandbox && !it.isFrozenInSandbox }
                .map { it.packageName }
            if (activePackages.isEmpty()) {
                _events.tryEmit(UiEvent.ShowMessage("All clones are already frozen."))
                return@launch
            }
            isBusyFlow.value = true
            try {
                val count = sandboxManager.freezePackages(activePackages)
                refreshInternal()
                _events.tryEmit(UiEvent.ShowMessage("Frozen $count active clone(s)"))
            } finally {
                isBusyFlow.value = false
            }
        }
    }

    fun renameClone(app: InstalledAppInfo, newName: String) {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            metadataRepo.rename(app.packageName, trimmed)
            refreshInternal()
            _events.tryEmit(UiEvent.ShowMessage("Renamed clone to $trimmed"))
        }
    }

    fun removeClone(app: InstalledAppInfo) {
        viewModelScope.launch {
            isBusyFlow.value = true
            try {
                val sandbox = sandboxStateFlow.value
                val removed = if (sandbox is SandboxState.Provisioned && !sandbox.isQuietModeEnabled) {
                    sandboxManager.removeClone(app.packageName)
                } else {
                    true
                }
                if (removed) {
                    metadataRepo.remove(app.packageName)
                    refreshInternal()
                    _events.tryEmit(UiEvent.ShowMessage("Removed clone profile for ${app.label}"))
                } else {
                    _events.tryEmit(UiEvent.ShowMessage("Could not remove ${app.displayCloneName}"))
                }
            } finally {
                isBusyFlow.value = false
            }
        }
    }

    fun openAppDetails(app: InstalledAppInfo) {
        viewModelScope.launch {
            if (app.isClonedInSandbox && sandboxStateFlow.value is SandboxState.Provisioned) {
                val opened = sandboxManager.openWorkAppDetails(app.packageName)
                if (!opened) {
                    _events.tryEmit(UiEvent.OpenPersonalAppInfo(app.packageName))
                }
            } else {
                _events.tryEmit(UiEvent.OpenPersonalAppInfo(app.packageName))
            }
        }
    }

    fun toggleQuietMode(enabled: Boolean) {
        viewModelScope.launch {
            isBusyFlow.value = true
            try {
                val ok = sandboxManager.requestQuietMode(enabled)
                refreshInternal()
                if (!ok) {
                    _events.tryEmit(
                        UiEvent.ShowMessage("Grant MODIFY_QUIET_MODE via ADB or toggle Work Apps in Quick Settings.")
                    )
                }
            } finally {
                isBusyFlow.value = false
            }
        }
    }

    fun destroySandbox() {
        viewModelScope.launch {
            isBusyFlow.value = true
            try {
                val ok = sandboxManager.destroySandbox()
                if (ok) {
                    metadataRepo.clearAll()
                    _events.tryEmit(UiEvent.ShowMessage("Destroying Work Sandbox…"))
                    refreshInternal()
                } else {
                    _events.tryEmit(UiEvent.ShowMessage("Could not reach Work Sandbox to wipe."))
                }
            } finally {
                isBusyFlow.value = false
            }
        }
    }

    private suspend fun refreshInternal() {
        val sandbox = sandboxManager.detectState()
        sandboxStateFlow.value = sandbox
        allAppsFlow.value = catalogDataSource.loadCatalog(sandbox)
    }

    override fun onCleared() {
        sandboxManager.disconnect()
        super.onCleared()
    }

    companion object {
        fun factory(
            catalogDataSource: AppCatalogDataSource,
            metadataRepo: CloneMetadataRepository,
            sandboxManager: CloneSandboxManager,
        ): ViewModelProvider.Factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T {
                return DoppelgangerViewModel(catalogDataSource, metadataRepo, sandboxManager) as T
            }
        }
    }
}
