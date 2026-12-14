package com.example.notification

import com.example.data.SettingsRepository
import com.example.model.AppOpsMode
import com.example.model.BatchOperationResult
import com.example.model.ControlEngineType
import com.example.model.OriginalAppNotificationState
import com.example.model.PackageOperationResult
import com.example.model.ShizukuStatus
import com.example.shizuku.PrivilegedNotificationController
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Core orchestration engine for genuine notification blocking and exact state restoration.
 *
 * Strict invariants:
 * 1. Never simulates success when Shizuku and Fallback NotificationListener are both unavailable.
 * 2. Never modifies notification settings of packages outside the user's selected set.
 * 3. Captures each controlled package's exact pre-block state before mutating it, so restoring
 *    never re-enables notifications for an app the user had previously muted in Android Settings.
 * 4. Retains any package that failed restoration in `originalStates` so recovery can be retried.
 */
class NotificationControlEngine(
    private val repository: SettingsRepository,
    private val shizukuController: PrivilegedNotificationController,
    private val isFallbackListenerEnabled: () -> Boolean,
    private val nowProvider: () -> Long = { System.currentTimeMillis() }
) {
    private val operationMutex = Mutex()

    fun resolveBestAvailableEngine(strictPermissionMode: Boolean): ControlEngineType {
        shizukuController.refreshStatus()
        if (shizukuController.shizukuStatus.value is ShizukuStatus.Ready) {
            return if (strictPermissionMode) {
                ControlEngineType.SHIZUKU_STRICT
            } else {
                ControlEngineType.SHIZUKU_APPOPS
            }
        }
        if (isFallbackListenerEnabled()) {
            return ControlEngineType.FALLBACK_LISTENER
        }
        return ControlEngineType.NONE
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

        val engine = resolveBestAvailableEngine(state.strictPermissionMode)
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
                    PackageOperationResult(it, false, ControlEngineType.NONE, "Notification access not granted")
                },
                engineUsed = ControlEngineType.NONE,
                summaryMessage = message
            )
        }

        val updatedSnapshots = LinkedHashMap(state.originalStates)
        val failures = mutableListOf<PackageOperationResult>()
        var succeeded = 0
        val now = nowProvider()

        if (engine == ControlEngineType.FALLBACK_LISTENER) {
            for (pkg in targets) {
                if (!updatedSnapshots.containsKey(pkg)) {
                    updatedSnapshots[pkg] = OriginalAppNotificationState(
                        packageName = pkg,
                        originalAppOpsMode = AppOpsMode.UNKNOWN,
                        originalRuntimePermissionGranted = null,
                        strictPermissionRevoked = false,
                        usedFallbackListener = true,
                        capturedAtEpochMs = now
                    )
                }
                succeeded++
            }
            val summary = "Silenced $succeeded apps."
            repository.saveBlockingState(
                isSilenced = true,
                activeEngine = ControlEngineType.FALLBACK_LISTENER,
                originalStates = updatedSnapshots,
                summary = summary
            )
            return@withLock BatchOperationResult(
                targetSilenced = true,
                totalRequested = targets.size,
                succeededCount = succeeded,
                failures = emptyList(),
                engineUsed = ControlEngineType.FALLBACK_LISTENER,
                summaryMessage = summary
            )
        }

        // Privileged Shizuku path (AppOps + optional Strict API 33+ runtime permission)
        val useStrict = engine == ControlEngineType.SHIZUKU_STRICT
        for (pkg in targets) {
            val result = silenceSinglePackageViaShizuku(
                packageName = pkg,
                useStrict = useStrict,
                existingSnapshot = updatedSnapshots[pkg],
                now = now
            )
            if (result.first.success && result.second != null) {
                updatedSnapshots[pkg] = result.second!!
                succeeded++
            } else {
                failures.add(result.first)
            }
        }

        val genuinelySilenced = succeeded > 0
        val summary = when {
            failures.isEmpty() -> "Silenced $succeeded apps."
            genuinelySilenced -> "Silenced $succeeded of ${targets.size} apps (${failures.size} could not be changed)."
            else -> "Could not silence notifications. Check permission in Settings and try again."
        }

        repository.saveBlockingState(
            isSilenced = genuinelySilenced,
            activeEngine = if (genuinelySilenced) engine else ControlEngineType.NONE,
            originalStates = updatedSnapshots,
            summary = summary
        )

        BatchOperationResult(
            targetSilenced = true,
            totalRequested = targets.size,
            succeededCount = succeeded,
            failures = failures,
            engineUsed = engine,
            summaryMessage = summary
        )
    }

    suspend fun restoreAllNotifications(): BatchOperationResult = operationMutex.withLock {
        val state = repository.currentState()
        val snapshots = state.originalStates
        if (snapshots.isEmpty()) {
            val summary = "Notifications restored."
            repository.saveBlockingState(
                isSilenced = false,
                activeEngine = ControlEngineType.NONE,
                originalStates = emptyMap(),
                summary = summary
            )
            return@withLock BatchOperationResult(
                targetSilenced = false,
                totalRequested = 0,
                succeededCount = 0,
                failures = emptyList(),
                engineUsed = state.activeEngine,
                summaryMessage = summary
            )
        }

        val remainingSnapshots = LinkedHashMap<String, OriginalAppNotificationState>()
        val failures = mutableListOf<PackageOperationResult>()
        var succeeded = 0
        val requiresShizuku = snapshots.values.any { !it.usedFallbackListener }

        if (requiresShizuku) {
            shizukuController.refreshStatus()
            if (shizukuController.shizukuStatus.value !is ShizukuStatus.Ready) {
                val msg = "Cannot restore Shizuku-managed apps: Shizuku is disconnected. Reconnect Shizuku and tap Restore."
                // Preserve snapshots and keep isSilenced true so user sees honest state and can retry!
                repository.saveBlockingState(
                    isSilenced = true,
                    activeEngine = state.activeEngine,
                    originalStates = snapshots,
                    summary = msg
                )
                return@withLock BatchOperationResult(
                    targetSilenced = false,
                    totalRequested = snapshots.size,
                    succeededCount = 0,
                    failures = snapshots.keys.map {
                        PackageOperationResult(it, false, ControlEngineType.NONE, "Shizuku disconnected")
                    },
                    engineUsed = ControlEngineType.NONE,
                    summaryMessage = msg
                )
            }
        }

        for ((pkg, snapshot) in snapshots) {
            if (snapshot.usedFallbackListener) {
                succeeded++
                continue
            }

            val restoreResult = restoreSinglePackageViaShizuku(snapshot)
            if (restoreResult.success) {
                succeeded++
            } else {
                remainingSnapshots[pkg] = snapshot
                failures.add(restoreResult)
            }
        }

        val stillSilenced = remainingSnapshots.isNotEmpty()
        val summary = when {
            failures.isEmpty() -> "Restored original notification settings for $succeeded apps."
            succeeded > 0 -> "Restored $succeeded/${snapshots.size} apps (${failures.size} still pending restore)."
            else -> "Failed to restore notifications. Check Shizuku connection and retry."
        }

        repository.saveBlockingState(
            isSilenced = stillSilenced,
            activeEngine = if (stillSilenced) state.activeEngine else ControlEngineType.NONE,
            originalStates = remainingSnapshots,
            summary = summary
        )

        BatchOperationResult(
            targetSilenced = false,
            totalRequested = snapshots.size,
            succeededCount = succeeded,
            failures = failures,
            engineUsed = state.activeEngine,
            summaryMessage = summary
        )
    }

    /**
     * Keeps live OS notification state strictly synchronized if the user edits selected apps
     * or switches profiles while blocking is currently active.
     * - Deselected apps are immediately restored to their original settings.
     * - Newly selected apps are immediately snapshotted and silenced.
     */
    suspend fun syncSelectionChangeWhileSilenced(newSelection: Set<String>): BatchOperationResult? =
        operationMutex.withLock {
            val state = repository.currentState()
            if (!state.isSilenced) return@withLock null

            val updatedSnapshots = LinkedHashMap(state.originalStates)
            val removedPackages = updatedSnapshots.keys.filter { it !in newSelection }
            val addedPackages = newSelection.filter { it !in updatedSnapshots.keys }

            if (removedPackages.isEmpty() && addedPackages.isEmpty()) return@withLock null

            val failures = mutableListOf<PackageOperationResult>()
            var succeeded = 0
            val now = nowProvider()

            // 1. Restore any package removed from selection so unselected apps are NEVER left modified
            for (pkg in removedPackages) {
                val snapshot = updatedSnapshots[pkg] ?: continue
                if (snapshot.usedFallbackListener) {
                    updatedSnapshots.remove(pkg)
                    succeeded++
                } else {
                    val res = restoreSinglePackageViaShizuku(snapshot)
                    if (res.success) {
                        updatedSnapshots.remove(pkg)
                        succeeded++
                    } else {
                        failures.add(res)
                    }
                }
            }

            // 2. Silence any package newly added to selection
            val activeEngine = state.activeEngine
            val useStrict = activeEngine == ControlEngineType.SHIZUKU_STRICT
            for (pkg in addedPackages) {
                if (activeEngine == ControlEngineType.FALLBACK_LISTENER) {
                    updatedSnapshots[pkg] = OriginalAppNotificationState(
                        packageName = pkg,
                        originalAppOpsMode = AppOpsMode.UNKNOWN,
                        originalRuntimePermissionGranted = null,
                        strictPermissionRevoked = false,
                        usedFallbackListener = true,
                        capturedAtEpochMs = now
                    )
                    succeeded++
                } else {
                    val res = silenceSinglePackageViaShizuku(pkg, useStrict, null, now)
                    if (res.first.success && res.second != null) {
                        updatedSnapshots[pkg] = res.second!!
                        succeeded++
                    } else {
                        failures.add(res.first)
                    }
                }
            }

            val stillSilenced = updatedSnapshots.isNotEmpty()
            val summary = if (failures.isEmpty()) {
                "Updated active silence set (${updatedSnapshots.size} controlled)."
            } else {
                "Updated with ${failures.size} error(s)."
            }

            repository.saveBlockingState(
                isSilenced = stillSilenced,
                activeEngine = if (stillSilenced) activeEngine else ControlEngineType.NONE,
                originalStates = updatedSnapshots,
                summary = summary
            )

            BatchOperationResult(
                targetSilenced = stillSilenced,
                totalRequested = removedPackages.size + addedPackages.size,
                succeededCount = succeeded,
                failures = failures,
                engineUsed = activeEngine,
                summaryMessage = summary
            )
        }

    private suspend fun silenceSinglePackageViaShizuku(
        packageName: String,
        useStrict: Boolean,
        existingSnapshot: OriginalAppNotificationState?,
        now: Long
    ): Pair<PackageOperationResult, OriginalAppNotificationState?> {
        val originalAppOps = existingSnapshot?.originalAppOpsMode
            ?: shizukuController.getAppOpsMode(packageName)

        if (originalAppOps == AppOpsMode.UNKNOWN) {
            return PackageOperationResult(
                packageName = packageName,
                success = false,
                engineUsed = ControlEngineType.SHIZUKU_APPOPS,
                detail = "Could not verify current AppOps state"
            ) to null
        }

        val originalRuntimePerm = existingSnapshot?.originalRuntimePermissionGranted
            ?: if (useStrict) shizukuController.getRuntimeNotificationPermission(packageName) else null

        // If user already had this app muted in Android Settings, do not mutate it unnecessarily,
        // and accurately preserve its original IGNORE/DENY state so restore won't enable it!
        val appOpsApplied = if (originalAppOps.isEffectivelyBlocked) {
            true
        } else {
            shizukuController.setAppOpsMode(packageName, AppOpsMode.IGNORE)
        }

        if (!appOpsApplied) {
            return PackageOperationResult(
                packageName = packageName,
                success = false,
                engineUsed = ControlEngineType.SHIZUKU_APPOPS,
                detail = "AppOps POST_NOTIFICATION ignore rejected by OS"
            ) to null
        }

        var strictRevoked = existingSnapshot?.strictPermissionRevoked ?: false
        if (useStrict && originalRuntimePerm == true && !strictRevoked) {
            // Best-effort strict runtime permission revoke; AppOps already suppresses notifications cleanly
            strictRevoked = shizukuController.setRuntimeNotificationPermission(packageName, grant = false)
        }

        val snapshot = OriginalAppNotificationState(
            packageName = packageName,
            originalAppOpsMode = originalAppOps,
            originalRuntimePermissionGranted = originalRuntimePerm,
            strictPermissionRevoked = strictRevoked,
            usedFallbackListener = false,
            capturedAtEpochMs = existingSnapshot?.capturedAtEpochMs ?: now
        )

        val engineUsed = if (strictRevoked) {
            ControlEngineType.SHIZUKU_STRICT
        } else {
            ControlEngineType.SHIZUKU_APPOPS
        }

        return PackageOperationResult(
            packageName = packageName,
            success = true,
            engineUsed = engineUsed,
            detail = "Silenced (original: ${originalAppOps.cliValue})"
        ) to snapshot
    }

    private suspend fun restoreSinglePackageViaShizuku(
        snapshot: OriginalAppNotificationState
    ): PackageOperationResult {
        val pkg = snapshot.packageName

        // Restore exact prior AppOps mode (never enable an app that was originally IGNORE/DENY!)
        val targetMode = when (snapshot.originalAppOpsMode) {
            AppOpsMode.ALLOW -> AppOpsMode.ALLOW
            AppOpsMode.DEFAULT -> AppOpsMode.DEFAULT
            AppOpsMode.IGNORE -> AppOpsMode.IGNORE
            AppOpsMode.DENY -> AppOpsMode.DENY
            AppOpsMode.UNKNOWN -> AppOpsMode.DEFAULT
        }

        val appOpsRestored = shizukuController.setAppOpsMode(pkg, targetMode)
        if (!appOpsRestored) {
            return PackageOperationResult(
                packageName = pkg,
                success = false,
                engineUsed = ControlEngineType.SHIZUKU_APPOPS,
                detail = "Failed to restore AppOps to ${targetMode.cliValue}"
            )
        }

        if (snapshot.strictPermissionRevoked && snapshot.originalRuntimePermissionGranted == true) {
            val permRestored = shizukuController.setRuntimeNotificationPermission(pkg, grant = true)
            if (!permRestored) {
                return PackageOperationResult(
                    packageName = pkg,
                    success = false,
                    engineUsed = ControlEngineType.SHIZUKU_STRICT,
                    detail = "AppOps restored, but failed to re-grant POST_NOTIFICATIONS"
                )
            }
        }

        return PackageOperationResult(
            packageName = pkg,
            success = true,
            engineUsed = if (snapshot.strictPermissionRevoked) {
                ControlEngineType.SHIZUKU_STRICT
            } else {
                ControlEngineType.SHIZUKU_APPOPS
            },
            detail = "Restored to ${targetMode.cliValue}"
        )
    }
}
