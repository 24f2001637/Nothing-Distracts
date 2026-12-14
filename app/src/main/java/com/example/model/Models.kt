package com.example.model

enum class AppOpsMode(val cliValue: String) {
    ALLOW("allow"),
    IGNORE("ignore"),
    DENY("deny"),
    DEFAULT("default"),
    UNKNOWN("unknown");

    val isEffectivelyBlocked: Boolean
        get() = this == IGNORE || this == DENY

    companion object {
        fun fromCliOutput(raw: String?): AppOpsMode {
            val normalized = raw?.trim()?.lowercase() ?: return UNKNOWN
            return when {
                normalized.contains("ignore") -> IGNORE
                normalized.contains("deny") -> DENY
                normalized.contains("allow") -> ALLOW
                normalized.contains("default") -> DEFAULT
                normalized.contains("no operations") -> DEFAULT
                else -> UNKNOWN
            }
        }

        fun fromStorage(raw: String?): AppOpsMode =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: UNKNOWN
    }
}

enum class ControlEngineType {
    SHIZUKU_APPOPS,
    SHIZUKU_STRICT,
    FALLBACK_LISTENER,
    NONE
}

enum class ThemePreference {
    SYSTEM,
    DARK,
    LIGHT
}

data class InstalledAppInfo(
    val packageName: String,
    val label: String,
    val isSocialMedia: Boolean,
    val isSystemApp: Boolean
)

data class NotificationProfile(
    val id: String,
    val name: String,
    val packageNames: Set<String>,
    val isBuiltIn: Boolean = false
)

/**
 * Exact snapshot of a package's notification state BEFORE Nothing Distracts silenced it.
 * Used to accurately restore original preferences without altering unselected apps
 * or mistakenly re-enabling apps that were already muted by the user.
 */
data class OriginalAppNotificationState(
    val packageName: String,
    val originalAppOpsMode: AppOpsMode,
    val originalRuntimePermissionGranted: Boolean?,
    val strictPermissionRevoked: Boolean,
    val usedFallbackListener: Boolean,
    val capturedAtEpochMs: Long
)

data class ShizukuCapabilities(
    val sdkInt: Int,
    val uid: Int,
    val isRoot: Boolean,
    val appOpsSupported: Boolean,
    val runtimePermissionSupported: Boolean,
    val diagnosticSummary: String
)

sealed class ShizukuStatus {
    data object NotInstalled : ShizukuStatus()
    data object NotRunning : ShizukuStatus()
    data object PermissionRequired : ShizukuStatus()
    data class Ready(
        val shizukuVersion: Int,
        val capabilities: ShizukuCapabilities?
    ) : ShizukuStatus()
    data class Error(val message: String) : ShizukuStatus()
}

data class PackageOperationResult(
    val packageName: String,
    val success: Boolean,
    val engineUsed: ControlEngineType,
    val detail: String
)

data class BatchOperationResult(
    val targetSilenced: Boolean,
    val totalRequested: Int,
    val succeededCount: Int,
    val failures: List<PackageOperationResult>,
    val engineUsed: ControlEngineType,
    val summaryMessage: String
) {
    val isCompleteSuccess: Boolean get() = failures.isEmpty() && succeededCount > 0
    val isPartialSuccess: Boolean get() = succeededCount > 0 && failures.isNotEmpty()
    val isTotalFailure: Boolean get() = succeededCount == 0
}

data class PersistedAppState(
    val isSilenced: Boolean = false,
    val activeProfileId: String = BUILTIN_SOCIAL_PROFILE_ID,
    val profiles: List<NotificationProfile> = emptyList(),
    val originalStates: Map<String, OriginalAppNotificationState> = emptyMap(),
    val strictPermissionMode: Boolean = false,
    val themePreference: ThemePreference = ThemePreference.DARK,
    val focusTimerEndEpochMs: Long? = null,
    val focusTimerDurationMinutes: Int? = null,
    val activeEngine: ControlEngineType = ControlEngineType.NONE,
    val onboardingCompleted: Boolean = false,
    val lastOperationSummary: String? = null
) {
    val activeProfile: NotificationProfile?
        get() = profiles.firstOrNull { it.id == activeProfileId } ?: profiles.firstOrNull()

    val selectedPackages: Set<String>
        get() = activeProfile?.packageNames ?: emptySet()

    companion object {
        const val BUILTIN_SOCIAL_PROFILE_ID = "builtin_social"
    }
}
