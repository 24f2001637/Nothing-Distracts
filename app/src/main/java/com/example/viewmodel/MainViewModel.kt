package com.example.viewmodel

import android.app.Application
import android.graphics.drawable.Drawable
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.NothingDistractsApp
import com.example.model.BatchOperationResult
import com.example.model.ControlEngineType
import com.example.model.InstalledAppInfo
import com.example.model.PersistedAppState
import com.example.model.ShizukuCapabilities
import com.example.model.ShizukuStatus
import com.example.model.ThemePreference
import com.example.notification.FallbackNotificationBlockerService
import com.example.widget.WidgetUpdater
import com.example.worker.FocusTimerScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class AppListFilter {
    ALL,
    SOCIAL,
    SELECTED
}

data class MainUiState(
    val persisted: PersistedAppState = PersistedAppState(),
    val installedApps: List<InstalledAppInfo> = emptyList(),
    val isLoadingApps: Boolean = true,
    val isApplyingToggle: Boolean = false,
    val searchQuery: String = "",
    val appFilter: AppListFilter = AppListFilter.ALL,
    val shizukuStatus: ShizukuStatus = ShizukuStatus.NotRunning,
    val fallbackListenerEnabled: Boolean = false,
    val verifiedCapabilities: ShizukuCapabilities? = null,
    val isProbingEngine: Boolean = false,
    val lastBatchResult: BatchOperationResult? = null,
    val focusRemainingSeconds: Long = 0L,
    val activeTimerDurationMinutes: Int? = null,
    val transientBanner: String? = null,
    val showPermissionPrompt: Boolean = false
) {
    val activeEnginePreview: ControlEngineType
        get() = when {
            persisted.isSilenced && persisted.activeEngine != ControlEngineType.NONE -> persisted.activeEngine
            shizukuStatus is ShizukuStatus.Ready && persisted.strictPermissionMode -> ControlEngineType.SHIZUKU_STRICT
            shizukuStatus is ShizukuStatus.Ready -> ControlEngineType.SHIZUKU_APPOPS
            fallbackListenerEnabled -> ControlEngineType.FALLBACK_LISTENER
            else -> ControlEngineType.NONE
        }

    val isAnyEngineReady: Boolean
        get() = shizukuStatus is ShizukuStatus.Ready || fallbackListenerEnabled

    val filteredApps: List<InstalledAppInfo>
        get() {
            val selected = persisted.selectedPackages
            val query = searchQuery.trim().lowercase()
            return installedApps.filter { app ->
                val matchesFilter = when (appFilter) {
                    AppListFilter.ALL -> true
                    AppListFilter.SOCIAL -> app.isSocialMedia
                    AppListFilter.SELECTED -> app.packageName in selected
                }
                val matchesQuery = query.isEmpty() ||
                    app.label.lowercase().contains(query) ||
                    app.packageName.lowercase().contains(query)
                matchesFilter && matchesQuery
            }
        }
}

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as NothingDistractsApp
    private val repository = app.settingsRepository
    private val shizukuController = app.shizukuController
    private val appsProvider = app.installedAppsProvider
    private val controlEngine = app.controlEngine

    private val installedAppsFlow = MutableStateFlow<List<InstalledAppInfo>>(emptyList())
    private val isLoadingAppsFlow = MutableStateFlow(true)
    private val isApplyingToggleFlow = MutableStateFlow(false)
    private val searchQueryFlow = MutableStateFlow("")
    private val appFilterFlow = MutableStateFlow(AppListFilter.ALL)
    private val fallbackEnabledFlow = MutableStateFlow(false)
    private val verifiedCapsFlow = MutableStateFlow<ShizukuCapabilities?>(null)
    private val isProbingFlow = MutableStateFlow(false)
    private val lastBatchFlow = MutableStateFlow<BatchOperationResult?>(null)
    private val focusRemainingSecFlow = MutableStateFlow(0L)
    private val activeTimerMinutesFlow = MutableStateFlow<Int?>(null)
    private val transientBannerFlow = MutableStateFlow<String?>(null)
    private val showPermissionPromptFlow = MutableStateFlow(false)

    // Remembers if the user tapped Silence / Focus Timer before granting permission,
    // so the moment they grant Notification Access and return, we finish it automatically!
    private var pendingSilenceAfterPermission: Boolean = false
    private var pendingTimerMinutesAfterPermission: Int? = null

    private val iconCache = HashMap<String, Drawable?>()

    val uiState: StateFlow<MainUiState> = combine(
        repository.stateFlow,
        combine(installedAppsFlow, isLoadingAppsFlow, isApplyingToggleFlow, showPermissionPromptFlow) { apps, loading, applying, prompt ->
            Quad(apps, loading, applying, prompt)
        },
        combine(searchQueryFlow, appFilterFlow, fallbackEnabledFlow, shizukuController.shizukuStatus) { q, f, fb, sh ->
            Quad(q, f, fb, sh)
        },
        combine(
            verifiedCapsFlow,
            isProbingFlow,
            lastBatchFlow,
            combine(focusRemainingSecFlow, activeTimerMinutesFlow) { rem, mins -> rem to mins },
            transientBannerFlow
        ) { caps, probing, batch, timerPair, banner ->
            Quint(caps, probing, batch, timerPair, banner)
        }
    ) { persisted, core, mid, tail ->
        MainUiState(
            persisted = persisted,
            installedApps = core.first,
            isLoadingApps = core.second,
            isApplyingToggle = core.third,
            showPermissionPrompt = core.fourth,
            searchQuery = mid.first,
            appFilter = mid.second,
            fallbackListenerEnabled = mid.third,
            shizukuStatus = mid.fourth,
            verifiedCapabilities = tail.first,
            isProbingEngine = tail.second,
            lastBatchResult = tail.third,
            focusRemainingSeconds = tail.fourth.first,
            activeTimerDurationMinutes = tail.fourth.second ?: persisted.focusTimerDurationMinutes,
            transientBanner = tail.fifth
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = MainUiState()
    )

    init {
        refreshPermissionsAndEngines()
        loadInstalledApps()
        startFocusCountdownTicker()
    }

    fun refreshPermissionsAndEngines() {
        shizukuController.refreshStatus()
        val listenerNowEnabled = FallbackNotificationBlockerService.isEnabled(app)
        fallbackEnabledFlow.value = listenerNowEnabled

        val isReady = shizukuController.shizukuStatus.value is ShizukuStatus.Ready || listenerNowEnabled
        if (isReady) {
            showPermissionPromptFlow.value = false
            if (shizukuController.shizukuStatus.value is ShizukuStatus.Ready && verifiedCapsFlow.value == null) {
                probeShizukuEngine()
            }

            // Seamlessly finish the user's intended action as soon as they return from granting access
            val pendingTimer = pendingTimerMinutesAfterPermission
            if (pendingTimer != null) {
                pendingTimerMinutesAfterPermission = null
                pendingSilenceAfterPermission = false
                startFocusTimer(pendingTimer)
            } else if (pendingSilenceAfterPermission) {
                pendingSilenceAfterPermission = false
                toggleMasterSilence()
            }
        }
    }

    fun loadInstalledApps() {
        viewModelScope.launch {
            isLoadingAppsFlow.value = true
            val apps = appsProvider.loadInstalledApps()
            installedAppsFlow.value = apps
            val detectedSocial = apps.filter { it.isSocialMedia }.map { it.packageName }.toSet()
            repository.ensureDefaultProfileInitialized(detectedSocial)
            isLoadingAppsFlow.value = false
            WidgetUpdater.updateAllWidgets(app)

            // Ask for the single required permission right on first start so the app is ready immediately
            val current = repository.currentState()
            if (!current.onboardingCompleted) {
                repository.setOnboardingCompleted(true)
                shizukuController.refreshStatus()
                val listenerEnabled = FallbackNotificationBlockerService.isEnabled(app)
                fallbackEnabledFlow.value = listenerEnabled
                val shizukuStatus = shizukuController.shizukuStatus.value
                if (shizukuStatus is ShizukuStatus.PermissionRequired) {
                    shizukuController.requestShizukuPermission()
                } else if (shizukuStatus !is ShizukuStatus.Ready && !listenerEnabled) {
                    showPermissionPromptFlow.value = true
                }
            }
        }
    }

    fun getAppIcon(packageName: String): Drawable? {
        return synchronized(iconCache) {
            iconCache.getOrPut(packageName) { appsProvider.loadAppIcon(packageName) }
        }
    }

    /**
     * Toggles notification silencing. If permissions are not yet granted, seamlessly opens
     * the one-tap permission prompt (or directly requests Shizuku permission if Shizuku is running)
     * and remembers the user's intent so silencing completes automatically upon return.
     */
    fun toggleMasterSilence(onNeedPickApps: (() -> Unit)? = null) {
        if (isApplyingToggleFlow.value) return
        viewModelScope.launch {
            val current = repository.currentState()
            if (!current.isSilenced) {
                if (current.selectedPackages.isEmpty()) {
                    transientBannerFlow.value = "Pick at least one app to silence."
                    onNeedPickApps?.invoke()
                    return@launch
                }

                // Refresh live permission state first
                shizukuController.refreshStatus()
                val listenerEnabled = FallbackNotificationBlockerService.isEnabled(app)
                fallbackEnabledFlow.value = listenerEnabled
                val shizukuStatus = shizukuController.shizukuStatus.value

                if (shizukuStatus !is ShizukuStatus.Ready && !listenerEnabled) {
                    pendingSilenceAfterPermission = true
                    if (shizukuStatus is ShizukuStatus.PermissionRequired) {
                        // Shizuku is already running — ask its one-tap permission directly!
                        shizukuController.requestShizukuPermission()
                    } else {
                        // Show clean 1-tap Notification Access sheet for everyday users
                        showPermissionPromptFlow.value = true
                    }
                    return@launch
                }
            }

            isApplyingToggleFlow.value = true
            transientBannerFlow.value = null
            val wasSilenced = current.isSilenced
            val result = withContext(Dispatchers.IO) {
                controlEngine.toggleBlocking()
            }
            if (wasSilenced && !repository.currentState().isSilenced) {
                FocusTimerScheduler.cancel(app)
                repository.setFocusTimerEnd(null)
                activeTimerMinutesFlow.value = null
            }
            lastBatchFlow.value = result
            transientBannerFlow.value = result.summaryMessage
            WidgetUpdater.updateAllWidgets(app)
            isApplyingToggleFlow.value = false
        }
    }

    /**
     * Silences notifications indefinitely (no auto-restore timer).
     * If a focus timer was running, clears the timer while keeping notifications silenced.
     */
    fun startAlwaysSilence(onNeedPickApps: (() -> Unit)? = null) {
        viewModelScope.launch {
            val current = repository.currentState()
            if (current.selectedPackages.isEmpty()) {
                transientBannerFlow.value = "Pick at least one app to silence."
                onNeedPickApps?.invoke()
                return@launch
            }

            FocusTimerScheduler.cancel(app)
            repository.setFocusTimerEnd(null)
            focusRemainingSecFlow.value = 0L
            activeTimerMinutesFlow.value = null

            if (current.isSilenced) {
                transientBannerFlow.value = "Silenced until you turn it off."
                WidgetUpdater.updateAllWidgets(app)
                return@launch
            }

            toggleMasterSilence(onNeedPickApps)
        }
    }

    fun startFocusTimer(minutes: Int, onNeedPickApps: (() -> Unit)? = null) {
        viewModelScope.launch {
            if (minutes <= 0) {
                cancelFocusTimer()
                return@launch
            }
            val current = repository.currentState()
            if (current.selectedPackages.isEmpty()) {
                transientBannerFlow.value = "Pick at least one app to silence."
                onNeedPickApps?.invoke()
                return@launch
            }

            if (!current.isSilenced) {
                shizukuController.refreshStatus()
                val listenerEnabled = FallbackNotificationBlockerService.isEnabled(app)
                fallbackEnabledFlow.value = listenerEnabled
                val shizukuStatus = shizukuController.shizukuStatus.value

                if (shizukuStatus !is ShizukuStatus.Ready && !listenerEnabled) {
                    pendingTimerMinutesAfterPermission = minutes
                    if (shizukuStatus is ShizukuStatus.PermissionRequired) {
                        shizukuController.requestShizukuPermission()
                    } else {
                        showPermissionPromptFlow.value = true
                    }
                    return@launch
                }

                isApplyingToggleFlow.value = true
                val result = withContext(Dispatchers.IO) {
                    controlEngine.silenceSelectedPackages()
                }
                lastBatchFlow.value = result
                isApplyingToggleFlow.value = false
                if (!repository.currentState().isSilenced) {
                    transientBannerFlow.value = result.summaryMessage
                    WidgetUpdater.updateAllWidgets(app)
                    return@launch
                }
            }
            val durationMs = minutes * 60_000L
            val endEpoch = System.currentTimeMillis() + durationMs
            repository.setFocusTimerEnd(endEpoch, minutes)
            activeTimerMinutesFlow.value = minutes
            FocusTimerScheduler.scheduleRestoreIn(app, durationMs)
            val label = formatDurationLabel(minutes)
            transientBannerFlow.value = "Silenced for $label."
            WidgetUpdater.updateAllWidgets(app)
        }
    }

    private fun formatDurationLabel(totalMinutes: Int): String {
        val h = totalMinutes / 60
        val m = totalMinutes % 60
        return when {
            h > 0 && m > 0 -> "${h}h ${m}m"
            h > 0 -> "${h}h"
            else -> "${m}m"
        }
    }

    fun openPermissionPrompt() {
        showPermissionPromptFlow.value = true
    }

    fun dismissPermissionPrompt() {
        showPermissionPromptFlow.value = false
        pendingSilenceAfterPermission = false
        pendingTimerMinutesAfterPermission = null
    }

    fun cancelFocusTimer() {
        viewModelScope.launch {
            FocusTimerScheduler.cancel(app)
            repository.setFocusTimerEnd(null)
            focusRemainingSecFlow.value = 0L
            activeTimerMinutesFlow.value = null
            transientBannerFlow.value = "Focus timer turned off."
            WidgetUpdater.updateAllWidgets(app)
        }
    }

    fun updateSearchQuery(query: String) {
        searchQueryFlow.value = query
    }

    fun updateAppFilter(filter: AppListFilter) {
        appFilterFlow.value = filter
    }

    fun toggleAppSelection(packageName: String) {
        viewModelScope.launch {
            val current = repository.currentState()
            val updated = current.selectedPackages.toMutableSet()
            if (!updated.add(packageName)) {
                updated.remove(packageName)
            }
            applyUpdatedSelection(updated)
        }
    }

    fun selectAllVisibleApps() {
        viewModelScope.launch {
            val current = repository.currentState()
            val visiblePkgs = uiState.value.filteredApps.map { it.packageName }
            val updated = current.selectedPackages + visiblePkgs
            applyUpdatedSelection(updated)
        }
    }

    fun selectDetectedSocialAppsOnly() {
        viewModelScope.launch {
            val socialPkgs = installedAppsFlow.value
                .filter { it.isSocialMedia }
                .map { it.packageName }
                .toSet()
            applyUpdatedSelection(socialPkgs)
        }
    }

    fun clearAllSelectedApps() {
        viewModelScope.launch {
            applyUpdatedSelection(emptySet())
        }
    }

    private suspend fun applyUpdatedSelection(newPackages: Set<String>) {
        repository.updateActiveProfilePackages(newPackages)
        if (repository.currentState().isSilenced) {
            isApplyingToggleFlow.value = true
            val syncResult = withContext(Dispatchers.IO) {
                controlEngine.syncSelectionChangeWhileSilenced(newPackages)
            }
            if (syncResult != null) {
                lastBatchFlow.value = syncResult
                transientBannerFlow.value = syncResult.summaryMessage
            }
            isApplyingToggleFlow.value = false
        }
        WidgetUpdater.updateAllWidgets(app)
    }

    fun createProfile(name: String, copyCurrentSelection: Boolean) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            val currentSelection = if (copyCurrentSelection) {
                repository.currentState().selectedPackages
            } else {
                emptySet()
            }
            repository.createProfile(trimmed, currentSelection)
            if (repository.currentState().isSilenced) {
                controlEngine.syncSelectionChangeWhileSilenced(currentSelection)
            }
            transientBannerFlow.value = "Created \"$trimmed\"."
            WidgetUpdater.updateAllWidgets(app)
        }
    }

    fun switchProfile(profileId: String) {
        viewModelScope.launch {
            val state = repository.currentState()
            val target = state.profiles.firstOrNull { it.id == profileId } ?: return@launch
            repository.setActiveProfile(profileId)
            if (state.isSilenced) {
                isApplyingToggleFlow.value = true
                val res = withContext(Dispatchers.IO) {
                    controlEngine.syncSelectionChangeWhileSilenced(target.packageNames)
                }
                if (res != null) {
                    lastBatchFlow.value = res
                    transientBannerFlow.value = res.summaryMessage
                }
                isApplyingToggleFlow.value = false
            } else {
                transientBannerFlow.value = "Active profile: ${target.name}"
            }
            WidgetUpdater.updateAllWidgets(app)
        }
    }

    fun deleteProfile(profileId: String) {
        viewModelScope.launch {
            repository.deleteProfile(profileId)
            val newState = repository.currentState()
            if (newState.isSilenced) {
                controlEngine.syncSelectionChangeWhileSilenced(newState.selectedPackages)
            }
            WidgetUpdater.updateAllWidgets(app)
        }
    }

    fun requestShizukuPermission() {
        shizukuController.requestShizukuPermission()
    }

    fun launchShizukuApp(): Boolean = shizukuController.launchShizukuManager()

    fun probeShizukuEngine() {
        if (isProbingFlow.value) return
        viewModelScope.launch {
            isProbingFlow.value = true
            shizukuController.refreshStatus()
            fallbackEnabledFlow.value = FallbackNotificationBlockerService.isEnabled(app)
            val caps = shizukuController.probeCapabilities()
            verifiedCapsFlow.value = caps
            if (caps != null) {
                transientBannerFlow.value = "Deep Silence connected and verified."
            }
            isProbingFlow.value = false
        }
    }

    fun setStrictPermissionMode(enabled: Boolean) {
        viewModelScope.launch {
            repository.setStrictPermissionMode(enabled)
        }
    }

    fun setThemePreference(preference: ThemePreference) {
        viewModelScope.launch {
            repository.setThemePreference(preference)
        }
    }

    fun completeOnboarding() {
        viewModelScope.launch {
            repository.setOnboardingCompleted(true)
        }
    }

    fun dismissBanner() {
        transientBannerFlow.value = null
    }

    private fun startFocusCountdownTicker() {
        viewModelScope.launch {
            while (isActive) {
                val state = repository.currentState()
                val endMs = state.focusTimerEndEpochMs
                if (state.isSilenced && endMs != null) {
                    val remaining = ((endMs - System.currentTimeMillis()) / 1000L).coerceAtLeast(0L)
                    focusRemainingSecFlow.value = remaining
                    if (remaining == 0L) {
                        val res = withContext(Dispatchers.IO) {
                            controlEngine.restoreAllNotifications()
                        }
                        repository.setFocusTimerEnd(null)
                        activeTimerMinutesFlow.value = null
                        FocusTimerScheduler.cancel(app)
                        lastBatchFlow.value = res
                        transientBannerFlow.value = "Focus timer ended. Notifications restored."
                        WidgetUpdater.updateAllWidgets(app)
                    }
                } else {
                    focusRemainingSecFlow.value = 0L
                }
                delay(1_000L)
            }
        }
    }

    private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)
    private data class Quint<A, B, C, D, E>(
        val first: A,
        val second: B,
        val third: C,
        val fourth: D,
        val fifth: E
    )
}
