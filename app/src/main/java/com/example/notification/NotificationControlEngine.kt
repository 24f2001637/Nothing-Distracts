package com.example.notification

import com.example.data.SettingsRepository
import com.example.model.BatchOperationResult
import com.example.model.ControlEngineType
import com.example.model.OriginalAppNotificationState
import com.example.model.PackageOperationResult
import com.example.model.PersistedAppState
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Core orchestration engine for standard Android Notification Access silencing and optional
 * Do Not Disturb vibration & sound suppression.
 *
 * Strict safety & privacy invariants:
 * 1. Uses only official Android APIs (NotificationListenerService + optional NotificationManager DND) —
 *    zero shell commands, zero root/ADB elevation, zero system-setting tampering.
 * 2. Never simulates success when Notification Access is not granted.
 * 3. Never modifies notification channels, app permissions, or unselected applications.
 * 4. If Do Not Disturb vibration suppression is enabled, snapshots the exact prior interruption filter
 *    and restores it when silencing ends (and never overwrites a user's manually active DND).
 */
class NotificationControlEngine(
    private val repository: SettingsRepository,
    private val isListenerEnabled: () -> Boolean,
    private val dndController: DndVibrationController? = null,
    private val nowProvider: () -> Long = { System.currentTimeMillis() }
) {
    private val operationMutex = Mutex()

    fun resolveAvailableEngine(): ControlEngineType {
        return if (isListenerEnabled()) {
            ControlEngineType.FALLBACK_LISTENER
        } else {
            ControlEngineType.NONE
        }
    }

    suspend fun toggleBlocking(): BatchOperationResult {
        val state = repository.currentState()
        return if (state.isSilenced) {
            restoreAllNotifications()
        } else {
            silenceSelectedPackages()
        }
    }

    suspend fun silenceSelectedPackages(): BatchOperationResult = operationMutex.withLock {
        val state = repository.currentState()
        val targets = state.selectedPackages
        if (targets.isEmpty()) {
            return@withLock BatchOperationResult(
                targetSilenced = true,
                totalRequested = 0,
                succeededCount = 0,
                failures = emptyList(),
                engineUsed = ControlEngineType.NONE,
                summaryMessage = "No applications selected. Choose at least one app first."
            )
        }

        val engine = resolveAvailableEngine()
        if (engine == ControlEngineType.NONE) {
            val message = "Allow Notification Access to silence your chosen apps."
            repository.saveBlockingState(
                isSilenced = false,
                activeEngine = ControlEngineType.NONE,
                originalStates = state.originalStates,
                summary = message
            )
            return@withLock BatchOperationResult(
                targetSilenced = true,
                totalRequested = targets.size,
                succeededCount = 0,
                failures = targets.map {
                    PackageOperationResult(
                        packageName = it,
                        success = false,
                        engineUsed = ControlEngineType.NONE,
                        detail = "Notification access not granted"
                    )
                },
                engineUsed = ControlEngineType.NONE,
                summaryMessage = message
            )
        }

        val updatedSnapshots = LinkedHashMap<String, OriginalAppNotificationState>()
        val now = nowProvider()
        for (pkg in targets) {
            updatedSnapshots[pkg] = state.originalStates[pkg] ?: OriginalAppNotificationState(
                packageName = pkg,
                capturedAtEpochMs = now
            )
        }

        val dndMuted = engageDndIfEnabled(state)

        val count = updatedSnapshots.size
        val summary = if (dndMuted) {
            "Silenced $count ${if (count == 1) "app" else "apps"} (vibration muted)."
        } else {
            "Silenced $count ${if (count == 1) "app" else "apps"}."
        }
        repository.saveBlockingState(
            isSilenced = true,
            activeEngine = ControlEngineType.FALLBACK_LISTENER,
            originalStates = updatedSnapshots,
            summary = summary
        )

        BatchOperationResult(
            targetSilenced = true,
            totalRequested = targets.size,
            succeededCount = count,
            failures = emptyList(),
            engineUsed = ControlEngineType.FALLBACK_LISTENER,
            summaryMessage = summary
        )
    }

    suspend fun restoreAllNotifications(): BatchOperationResult = operationMutex.withLock {
        val state = repository.currentState()
        val count = state.originalStates.size

        restoreDndIfManaged(state)

        val summary = if (count > 0) {
            "Notifications restored for $count ${if (count == 1) "app" else "apps"}."
        } else {
            "Notifications restored."
        }

        repository.saveBlockingState(
            isSilenced = false,
            activeEngine = ControlEngineType.NONE,
            originalStates = emptyMap(),
            summary = summary
        )

        BatchOperationResult(
            targetSilenced = false,
            totalRequested = count,
            succeededCount = count,
            failures = emptyList(),
            engineUsed = state.activeEngine,
            summaryMessage = summary
        )
    }

    /**
     * Applies or restores Do Not Disturb vibration muting immediately when the user toggles
     * the "Stop vibration" preference while notifications are already silenced.
     */
    suspend fun syncDndPreferenceChange(enabled: Boolean) = operationMutex.withLock {
        val state = repository.currentState()
        if (!state.isSilenced) {
            if (!enabled && state.previousInterruptionFilter != null) {
                restoreDndIfManaged(state)
            }
            return@withLock
        }

        if (enabled) {
            engageDndIfEnabled(state.copy(muteVibrationWithDnd = true))
        } else {
            restoreDndIfManaged(state)
        }
    }

    /**
     * Synchronizes the active silenced package set immediately when the user edits app selections
     * or switches profiles while blocking is turned on.
     */
    suspend fun syncSelectionChangeWhileSilenced(newSelection: Set<String>): BatchOperationResult? =
        operationMutex.withLock {
            val state = repository.currentState()
            if (!state.isSilenced) return@withLock null

            val existing = state.originalStates
            val removedPackages = existing.keys.filter { it !in newSelection }
            val addedPackages = newSelection.filter { it !in existing.keys }

            if (removedPackages.isEmpty() && addedPackages.isEmpty()) return@withLock null

            val now = nowProvider()
            val updatedSnapshots = LinkedHashMap<String, OriginalAppNotificationState>()
            for (pkg in newSelection) {
                updatedSnapshots[pkg] = existing[pkg] ?: OriginalAppNotificationState(
                    packageName = pkg,
                    capturedAtEpochMs = now
                )
            }

            val stillSilenced = updatedSnapshots.isNotEmpty()
            if (!stillSilenced) {
                restoreDndIfManaged(state)
            }

            val summary = if (stillSilenced) {
                "Updated active silence set (${updatedSnapshots.size} controlled)."
            } else {
                "Notifications restored."
            }

            repository.saveBlockingState(
                isSilenced = stillSilenced,
                activeEngine = if (stillSilenced) ControlEngineType.FALLBACK_LISTENER else ControlEngineType.NONE,
                originalStates = updatedSnapshots,
                summary = summary
            )

            BatchOperationResult(
                targetSilenced = stillSilenced,
                totalRequested = removedPackages.size + addedPackages.size,
                succeededCount = removedPackages.size + addedPackages.size,
                failures = emptyList(),
                engineUsed = if (stillSilenced) ControlEngineType.FALLBACK_LISTENER else ControlEngineType.NONE,
                summaryMessage = summary
            )
        }

    private suspend fun engageDndIfEnabled(state: PersistedAppState): Boolean {
        val controller = dndController ?: return false
        if (!state.muteVibrationWithDnd || !controller.isPolicyAccessGranted()) return false
        // Already engaged by us in this session
        if (state.previousInterruptionFilter != null) return true

        val currentFilter = controller.getCurrentInterruptionFilter()
        // Only engage DND when the phone is currently allowing all interruptions so we never
        // overwrite or weaken a user's manually active Do Not Disturb mode.
        if (currentFilter != AndroidDndVibrationController.FILTER_ALL) return false

        val applied = controller.setInterruptionFilter(AndroidDndVibrationController.FILTER_PRIORITY)
        if (applied) {
            repository.setPreviousInterruptionFilter(currentFilter)
        }
        return applied
    }

    private suspend fun restoreDndIfManaged(state: PersistedAppState) {
        val prevFilter = state.previousInterruptionFilter ?: return
        val controller = dndController
        if (controller != null && controller.isPolicyAccessGranted()) {
            controller.setInterruptionFilter(prevFilter)
        }
        repository.setPreviousInterruptionFilter(null)
    }
}
