package com.example.viewmodel

import android.app.Application
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.NothingDistractsApp
import com.example.model.BatchOperationResult
import com.example.model.ControlEngineType
import com.example.model.InstalledAppInfo
import com.example.model.PersistedAppState
import com.example.model.ThemePreference
import com.example.notification.NotificationBlockerService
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
    val listenerEnabled: Boolean = false,
    val dndAccessGranted: Boolean = false,
    val lastBatchResult: BatchOperationResult? = null,
    val focusRemainingSeconds: Long = 0L,
    val activeTimerDurationMinutes: Int? = null,
    val transientBanner: String? = null,
    val showPermissionPrompt: Boolean = false
) {
    val activeEnginePreview: ControlEngineType
        get() = when {
            persisted.isSilenced && persisted.activeEngine != ControlEngineType.NONE -> persisted.activeEngine
            listenerEnabled -> ControlEngineType.NOTIFICATION_LISTENER
            else -> ControlEngineType.NONE
        }

    val isAnyEngineReady: Boolean
        get() = listenerEnabled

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
    private val appsProvider = app.installedAppsProvider
    private val dndController = app.dndVibrationController
    private val controlEngine = app.controlEngine

    private val installedAppsFlow = MutableStateFlow<List<InstalledAppInfo>>(emptyList())
    private val isLoadingAppsFlow = MutableStateFlow(true)
    private val isApplyingToggleFlow = MutableStateFlow(false)
    private val searchQueryFlow = MutableStateFlow("")
    private val appFilterFlow = MutableStateFlow(AppListFilter.ALL)
    private val listenerEnabledFlow = MutableStateFlow(false)
    private val dndAccessGrantedFlow = MutableStateFlow(false)
    private val lastBatchFlow = MutableStateFlow<BatchOperationResult?>(null)
    private val focusRemainingSecFlow = MutableStateFlow(0L)
    private val activeTimerMinutesFlow = MutableStateFlow<Int?>(null)
    private val transientBannerFlow = MutableStateFlow<String?>(null)
    private val showPermissionPromptFlow = MutableStateFlow(false)

    // Remembers if the user tapped Silence / Focus Timer / Stop Vibration before granting permission,
    // so the moment they grant access and return, we finish it automatically.
    private var pendingSilenceAfterPermission: Boolean = false
    private var pendingTimerMinutesAfterPermission: Int? = null
    private var pendingEnableDndMuteAfterPermission: Boolean = false

    private val iconCache = LruCache<String, ImageBitmap>(120)

    @Volatile
    private var latestPersisted: PersistedAppState = PersistedAppState()

    val uiState: StateFlow<MainUiState> = combine(
        repository.stateFlow,
        combine(installedAppsFlow, isLoadingAppsFlow, isApplyingToggleFlow, showPermissionPromptFlow) { apps, loading, applying, prompt ->
            Quad(apps, loading, applying, prompt)
        },
        combine(searchQueryFlow, appFilterFlow, listenerEnabledFlow, dndAccessGrantedFlow) { q, f, enabled, dnd ->
            Quad(q, f, enabled, dnd)
        },
        combine(
            lastBatchFlow,
            combine(focusRemainingSecFlow, activeTimerMinutesFlow) { rem, mins -> rem to mins },
            transientBannerFlow
        ) { batch, timerPair, banner ->
            Triple(batch, timerPair, banner)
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
            listenerEnabled = mid.third,
            dndAccessGranted = mid.fourth,
            lastBatchResult = tail.first,
            focusRemainingSeconds = tail.second.first,
            activeTimerDurationMinutes = tail.second.second ?: persisted.focusTimerDurationMinutes,
            transientBanner = tail.third
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = MainUiState()
    )

    init {
        viewModelScope.launch {
            repository.stateFlow.collect { state ->
                latestPersisted = state
            }
        }
        refreshPermissionsAndEngines()
        loadInstalledApps()
        startFocusCountdownTicker()
    }

    fun refreshPermissionsAndEngines() {
        val listenerNowEnabled = NotificationBlockerService.isEnabled(app)
        listenerEnabledFlow.value = listenerNowEnabled
        val dndNowGranted = dndController.isPolicyAccessGranted()
        dndAccessGrantedFlow.value = dndNowGranted

        if (dndNowGranted && pendingEnableDndMuteAfterPermission) {
            pendingEnableDndMuteAfterPermission = false
            setMuteVibrationWithDnd(true)
        }

        if (listenerNowEnabled) {
            showPermissionPromptFlow.value = false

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
        } else if (latestPersisted.isSilenced) {
            // If Notification Access was revoked in Android Settings while silenced,
            // pause silencing honestly and restore any managed Do Not Disturb state.
            viewModelScope.launch {
                val current = repository.currentState()
                if (current.isSilenced) {
                    withContext(Dispatchers.IO) {
                        controlEngine.restoreAllNotifications()
                    }
                    FocusTimerScheduler.cancel(app)
                    repository.setFocusTimerEnd(null)
                    activeTimerMinutesFlow.value = null
                    focusRemainingSecFlow.value = 0L
                    transientBannerFlow.value = "Notification access turned off. Silencing paused."
                    WidgetUpdater.updateAllWidgets(app)
                }
            }
        }
    }

    fun loadInstalledApps() {
        viewModelScope.launch {
            isLoadingAppsFlow.value = true
            repository.migrateLegacyPlaintextIfNeeded()
            val apps = appsProvider.loadInstalledApps()
            installedAppsFlow.value = apps
            val detectedSocial = apps.filter { it.isSocialMedia }.map { it.packageName }.toSet()
            repository.ensureDefaultProfileInitialized(detectedSocial)
            isLoadingAppsFlow.value = false
            WidgetUpdater.updateAllWidgets(app)

            // Ask for Notification Access right on first start so the app works immediately
            val current = repository.currentState()
            if (!current.onboardingCompleted) {
                repository.setOnboardingCompleted(true)
                val listenerEnabled = NotificationBlockerService.isEnabled(app)
                listenerEnabledFlow.value = listenerEnabled
                if (!listenerEnabled) {
                    showPermissionPromptFlow.value = true
                }
            }
        }
    }

    fun getCachedAppIcon(packageName: String): ImageBitmap? {
        return synchronized(iconCache) { iconCache.get(packageName) }
    }

    suspend fun loadAppIcon(packageName: String): ImageBitmap? {
        synchronized(iconCache) {
            iconCache.get(packageName)?.let { return it }
        }
        val bitmap = appsProvider.loadAppIconBitmap(packageName)?.asImageBitmap()
        if (bitmap != null) {
            synchronized(iconCache) {
                iconCache.put(packageName, bitmap)
            }
        }
        return bitmap
    }

    /**
     * Toggles notification silencing. If Notification Access is not yet granted, opens
     * the one-tap permission prompt and remembers the user's intent so silencing completes
     * automatically upon return.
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

                val listenerEnabled = NotificationBlockerService.isEnabled(app)
                listenerEnabledFlow.value = listenerEnabled
                if (!listenerEnabled) {
                    pendingSilenceAfterPermission = true
                    showPermissionPromptFlow.value = true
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
                val listenerEnabled = NotificationBlockerService.isEnabled(app)
                listenerEnabledFlow.value = listenerEnabled
                if (!listenerEnabled) {
                    pendingTimerMinutesAfterPermission = minutes
                    showPermissionPromptFlow.value = true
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
        val trimmed = name.trim().take(28)
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            val currentSelection = if (copyCurrentSelection) {
                repository.currentState().selectedPackages
            } else {
                emptySet()
            }
            repository.createProfile(trimmed, currentSelection)
            if (repository.currentState().isSilenced) {
                withContext(Dispatchers.IO) {
                    controlEngine.syncSelectionChangeWhileSilenced(currentSelection)
                }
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
            val deletedName = repository.currentState().profiles
                .firstOrNull { it.id == profileId }?.name
            repository.deleteProfile(profileId)
            val newState = repository.currentState()
            if (newState.isSilenced) {
                withContext(Dispatchers.IO) {
                    controlEngine.syncSelectionChangeWhileSilenced(newState.selectedPackages)
                }
            }
            if (deletedName != null) {
                transientBannerFlow.value = "Deleted \"$deletedName\"."
            }
            WidgetUpdater.updateAllWidgets(app)
        }
    }

    /**
     * Toggles Do Not Disturb vibration suppression. Returns true if the caller should open
     * Android's Do Not Disturb access settings screen so the user can grant policy access.
     */
    fun setMuteVibrationWithDnd(enabled: Boolean): Boolean {
        val hasDndAccess = dndController.isPolicyAccessGranted()
        dndAccessGrantedFlow.value = hasDndAccess

        if (enabled && !hasDndAccess) {
            pendingEnableDndMuteAfterPermission = true
            return true
        }

        pendingEnableDndMuteAfterPermission = false
        viewModelScope.launch {
            repository.setMuteVibrationWithDnd(enabled)
            withContext(Dispatchers.IO) {
                controlEngine.syncDndPreferenceChange(enabled)
            }
        }
        return false
    }

    fun setThemePreference(preference: ThemePreference) {
        viewModelScope.launch {
            repository.setThemePreference(preference)
        }
    }

    fun dismissBanner() {
        transientBannerFlow.value = null
    }

    private fun startFocusCountdownTicker() {
        viewModelScope.launch {
            while (isActive) {
                val state = latestPersisted
                val endMs = state.focusTimerEndEpochMs
                if (state.isSilenced && endMs != null) {
                    val diffMs = endMs - System.currentTimeMillis()
                    if (diffMs <= 0L) {
                        focusRemainingSecFlow.value = 0L
                        val res = withContext(Dispatchers.IO) {
                            controlEngine.restoreAllNotifications()
                        }
                        repository.setFocusTimerEnd(null)
                        activeTimerMinutesFlow.value = null
                        FocusTimerScheduler.cancel(app)
                        lastBatchFlow.value = res
                        transientBannerFlow.value = "Focus timer ended. Notifications restored."
                        WidgetUpdater.updateAllWidgets(app)
                    } else {
                        focusRemainingSecFlow.value = (diffMs + 999L) / 1000L
                    }
                } else {
                    focusRemainingSecFlow.value = 0L
                }
                delay(1_000L)
            }
        }
    }

    private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)
}
