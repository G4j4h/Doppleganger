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
    val errorMessage: String? = null,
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
    private val errorFlow = MutableStateFlow<String?>(null)

    private val _events = MutableSharedFlow<UiEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<UiEvent> = _events.asSharedFlow()

    val uiState: StateFlow<DoppelgangerUiState> = combine(
        isLoadingFlow,
        isBusyFlow,
        sandboxStateFlow,
        allAppsFlow,
        combine(queryFlow, filterFlow, sortFlow, ::Triple).combine(errorFlow) { choices, error -> choices to error }
    ) { isLoading, isBusy, sandbox, allApps, (choices, error) ->
        val (query, filter, sort) = choices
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
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = DoppelgangerUiState(),
    )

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
        if (newName.isBlank()) return@mutate
        metadataRepo.rename(app.packageName, newName.trim())
        refreshInternal()
        message("Renamed clone to ${newName.trim()}")
    }

    fun removeClone(app: InstalledAppInfo) = mutate {
        if (!ready()) return@mutate
        metadataRepo.loadAll() // Check readability before changing the OS state.
        if (sandboxManager.removeClone(app.packageName)) {
            metadataRepo.remove(app.packageName)
            refreshInternal()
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

    fun toggleQuietMode(enabled: Boolean) = mutate {
        if (sandboxStateFlow.value !is SandboxState.Provisioned) return@mutate
        if (!sandboxManager.requestQuietMode(enabled)) message("Grant MODIFY_QUIET_MODE via ADB or toggle Work Apps in Quick Settings.")
        refreshInternal()
    }

    fun destroySandbox() = mutate {
        if (!ready()) return@mutate
        metadataRepo.loadAll()
        if (sandboxManager.destroySandbox()) {
            metadataRepo.clearAll()
            message("Work Sandbox removed.")
            refreshInternal()
        } else message("Work Sandbox removal was not confirmed. Metadata was preserved.")
    }

    private suspend fun refreshInternal() {
        val generation = ++refreshGeneration
        if (allAppsFlow.value.isEmpty()) isLoadingFlow.value = true
        try {
            val sandbox = sandboxManager.detectState()
            if (generation == refreshGeneration) sandboxStateFlow.value = sandbox
            val apps = catalogDataSource.loadCatalog(sandbox)
            if (generation == refreshGeneration) {
                sandboxStateFlow.value = sandbox
                allAppsFlow.value = apps
                errorFlow.value = null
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
