package com.example.model

enum class ControlEngineType {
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
 * Snapshot of a controlled package while Nothing Distracts is actively silencing notifications.
 * Guarantees unselected packages are never modified and exact silence scope is tracked.
 */
data class OriginalAppNotificationState(
    val packageName: String,
    val capturedAtEpochMs: Long = 0L
)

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
    val muteVibrationWithDnd: Boolean = false,
    val previousInterruptionFilter: Int? = null,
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
