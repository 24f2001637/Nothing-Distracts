package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.model.ControlEngineType
import com.example.model.NotificationProfile
import com.example.model.OriginalAppNotificationState
import com.example.model.PersistedAppState
import com.example.model.ThemePreference
import com.example.security.AndroidKeystoreCipher
import com.example.security.PassThroughStorageCipher
import com.example.security.StorageCipher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

private val Context.nothingDistractsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "nothing_distracts_prefs"
)

class SettingsRepository(
    private val dataStore: DataStore<Preferences>,
    private val storageCipher: StorageCipher = PassThroughStorageCipher
) {

    val isLocalEncryptionActive: Boolean
        get() = storageCipher.isEncryptionActive

    val stateFlow: Flow<PersistedAppState> = dataStore.data.map { prefs ->
        val decryptedProfiles = prefs[KEY_PROFILES_JSON]?.let { storageCipher.decrypt(it) }
        val profiles = deserializeProfiles(decryptedProfiles)
        val activeProfileId = prefs[KEY_ACTIVE_PROFILE_ID]
            ?: PersistedAppState.BUILTIN_SOCIAL_PROFILE_ID
        val decryptedSnapshots = prefs[KEY_ORIGINAL_STATES_JSON]?.let { storageCipher.decrypt(it) }
        val originalStates = deserializeOriginalStates(decryptedSnapshots)
        val theme = prefs[KEY_THEME_PREF]
            ?.let { raw -> ThemePreference.entries.firstOrNull { it.name == raw } }
            ?: ThemePreference.DARK
        val engine = prefs[KEY_ACTIVE_ENGINE]?.let { raw ->
            if (raw == "FALLBACK_LISTENER") {
                ControlEngineType.NOTIFICATION_LISTENER
            } else {
                ControlEngineType.entries.firstOrNull { it.name == raw }
            }
        } ?: ControlEngineType.NONE
        val timerEnd = prefs[KEY_FOCUS_TIMER_END]?.takeIf { it > 0L }
        val timerMins = prefs[KEY_FOCUS_TIMER_MINUTES]?.takeIf { it > 0 }
        val prevFilter = prefs[KEY_PREVIOUS_INTERRUPTION_FILTER]?.takeIf { it > 0 }

        PersistedAppState(
            isSilenced = prefs[KEY_IS_SILENCED] ?: false,
            activeProfileId = activeProfileId,
            profiles = profiles,
            originalStates = originalStates,
            muteVibrationWithDnd = prefs[KEY_MUTE_VIBRATION_DND] ?: false,
            previousInterruptionFilter = prevFilter,
            themePreference = theme,
            focusTimerEndEpochMs = timerEnd,
            focusTimerDurationMinutes = timerMins,
            activeEngine = engine,
            onboardingCompleted = prefs[KEY_ONBOARDING_COMPLETED] ?: false,
            lastOperationSummary = prefs[KEY_LAST_OP_SUMMARY]
        )
    }

    suspend fun currentState(): PersistedAppState = stateFlow.first()

    /**
     * Initializes the built-in Social Media profile once with detected installed social apps,
     * without overwriting user customizations on subsequent launches.
     */
    suspend fun ensureDefaultProfileInitialized(detectedSocialPackages: Set<String>) {
        dataStore.edit { prefs ->
            val initialized = prefs[KEY_SOCIAL_INITIALIZED] ?: false
            val existingProfiles = deserializeProfiles(
                prefs[KEY_PROFILES_JSON]?.let { storageCipher.decrypt(it) }
            )
            if (!initialized || existingProfiles.isEmpty()) {
                val builtIn = NotificationProfile(
                    id = PersistedAppState.BUILTIN_SOCIAL_PROFILE_ID,
                    name = "Social Media",
                    packageNames = detectedSocialPackages,
                    isBuiltIn = true
                )
                val merged = if (existingProfiles.isEmpty()) {
                    listOf(builtIn)
                } else {
                    existingProfiles.map {
                        if (it.id == PersistedAppState.BUILTIN_SOCIAL_PROFILE_ID && it.packageNames.isEmpty()) {
                            it.copy(packageNames = detectedSocialPackages)
                        } else {
                            it
                        }
                    }
                }
                prefs[KEY_PROFILES_JSON] = storageCipher.encrypt(serializeProfiles(merged))
                if (prefs[KEY_ACTIVE_PROFILE_ID] == null) {
                    prefs[KEY_ACTIVE_PROFILE_ID] = PersistedAppState.BUILTIN_SOCIAL_PROFILE_ID
                }
                prefs[KEY_SOCIAL_INITIALIZED] = true
            }
        }
    }

    /**
     * Upgrades any pre-encryption plaintext JSON entries in DataStore to AES-256-GCM envelopes
     * when hardware-backed encryption is active.
     */
    suspend fun migrateLegacyPlaintextIfNeeded() {
        if (!storageCipher.isEncryptionActive) return
        dataStore.edit { prefs ->
            val rawProfiles = prefs[KEY_PROFILES_JSON]
            if (rawProfiles != null && !rawProfiles.startsWith(AndroidKeystoreCipher.ENVELOPE_PREFIX)) {
                prefs[KEY_PROFILES_JSON] = storageCipher.encrypt(rawProfiles)
            }
            val rawSnapshots = prefs[KEY_ORIGINAL_STATES_JSON]
            if (rawSnapshots != null && !rawSnapshots.startsWith(AndroidKeystoreCipher.ENVELOPE_PREFIX)) {
                prefs[KEY_ORIGINAL_STATES_JSON] = storageCipher.encrypt(rawSnapshots)
            }
        }
    }

    suspend fun updateActiveProfilePackages(packageNames: Set<String>) {
        dataStore.edit { prefs ->
            val profiles = deserializeProfiles(
                prefs[KEY_PROFILES_JSON]?.let { storageCipher.decrypt(it) }
            ).toMutableList()
            val activeId = prefs[KEY_ACTIVE_PROFILE_ID] ?: PersistedAppState.BUILTIN_SOCIAL_PROFILE_ID
            val index = profiles.indexOfFirst { it.id == activeId }
            if (index >= 0) {
                profiles[index] = profiles[index].copy(packageNames = packageNames)
            } else {
                profiles.add(
                    NotificationProfile(
                        id = activeId,
                        name = "Social Media",
                        packageNames = packageNames,
                        isBuiltIn = activeId == PersistedAppState.BUILTIN_SOCIAL_PROFILE_ID
                    )
                )
            }
            prefs[KEY_PROFILES_JSON] = storageCipher.encrypt(serializeProfiles(profiles))
        }
    }

    suspend fun createProfile(name: String, packageNames: Set<String>): NotificationProfile {
        val profile = NotificationProfile(
            id = "profile_${UUID.randomUUID().toString().take(8)}",
            name = name.trim(),
            packageNames = packageNames,
            isBuiltIn = false
        )
        dataStore.edit { prefs ->
            val profiles = deserializeProfiles(
                prefs[KEY_PROFILES_JSON]?.let { storageCipher.decrypt(it) }
            ).toMutableList()
            profiles.add(profile)
            prefs[KEY_PROFILES_JSON] = storageCipher.encrypt(serializeProfiles(profiles))
            prefs[KEY_ACTIVE_PROFILE_ID] = profile.id
        }
        return profile
    }

    suspend fun deleteProfile(profileId: String) {
        if (profileId == PersistedAppState.BUILTIN_SOCIAL_PROFILE_ID) return
        dataStore.edit { prefs ->
            val profiles = deserializeProfiles(
                prefs[KEY_PROFILES_JSON]?.let { storageCipher.decrypt(it) }
            ).filterNot { it.id == profileId }
            prefs[KEY_PROFILES_JSON] = storageCipher.encrypt(serializeProfiles(profiles))
            if (prefs[KEY_ACTIVE_PROFILE_ID] == profileId) {
                prefs[KEY_ACTIVE_PROFILE_ID] = profiles.firstOrNull()?.id
                    ?: PersistedAppState.BUILTIN_SOCIAL_PROFILE_ID
            }
        }
    }

    suspend fun setActiveProfile(profileId: String) {
        dataStore.edit { prefs ->
            prefs[KEY_ACTIVE_PROFILE_ID] = profileId
        }
    }

    suspend fun saveBlockingState(
        isSilenced: Boolean,
        activeEngine: ControlEngineType,
        originalStates: Map<String, OriginalAppNotificationState>,
        summary: String?
    ) {
        dataStore.edit { prefs ->
            prefs[KEY_IS_SILENCED] = isSilenced
            prefs[KEY_ACTIVE_ENGINE] = activeEngine.name
            prefs[KEY_ORIGINAL_STATES_JSON] = storageCipher.encrypt(serializeOriginalStates(originalStates))
            if (summary != null) {
                prefs[KEY_LAST_OP_SUMMARY] = summary
            } else {
                prefs.remove(KEY_LAST_OP_SUMMARY)
            }
            if (!isSilenced) {
                prefs.remove(KEY_FOCUS_TIMER_END)
                prefs.remove(KEY_FOCUS_TIMER_MINUTES)
            }
        }
    }

    suspend fun setFocusTimerEnd(epochMs: Long?, durationMinutes: Int? = null) {
        dataStore.edit { prefs ->
            if (epochMs != null && epochMs > 0L) {
                prefs[KEY_FOCUS_TIMER_END] = epochMs
                if (durationMinutes != null && durationMinutes > 0) {
                    prefs[KEY_FOCUS_TIMER_MINUTES] = durationMinutes
                }
            } else {
                prefs.remove(KEY_FOCUS_TIMER_END)
                prefs.remove(KEY_FOCUS_TIMER_MINUTES)
            }
        }
    }

    suspend fun setMuteVibrationWithDnd(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_MUTE_VIBRATION_DND] = enabled
        }
    }

    suspend fun setPreviousInterruptionFilter(filter: Int?) {
        dataStore.edit { prefs ->
            if (filter != null && filter > 0) {
                prefs[KEY_PREVIOUS_INTERRUPTION_FILTER] = filter
            } else {
                prefs.remove(KEY_PREVIOUS_INTERRUPTION_FILTER)
            }
        }
    }

    suspend fun setThemePreference(preference: ThemePreference) {
        dataStore.edit { prefs ->
            prefs[KEY_THEME_PREF] = preference.name
        }
    }

    suspend fun setOnboardingCompleted(completed: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_ONBOARDING_COMPLETED] = completed
        }
    }

    companion object {
        private val KEY_IS_SILENCED = booleanPreferencesKey("is_silenced")
        private val KEY_ACTIVE_PROFILE_ID = stringPreferencesKey("active_profile_id")
        private val KEY_PROFILES_JSON = stringPreferencesKey("profiles_json")
        private val KEY_ORIGINAL_STATES_JSON = stringPreferencesKey("original_states_json")
        private val KEY_MUTE_VIBRATION_DND = booleanPreferencesKey("mute_vibration_with_dnd")
        private val KEY_PREVIOUS_INTERRUPTION_FILTER = intPreferencesKey("previous_interruption_filter")
        private val KEY_THEME_PREF = stringPreferencesKey("theme_preference")
        private val KEY_FOCUS_TIMER_END = longPreferencesKey("focus_timer_end_epoch_ms")
        private val KEY_FOCUS_TIMER_MINUTES = intPreferencesKey("focus_timer_duration_minutes")
        private val KEY_ACTIVE_ENGINE = stringPreferencesKey("active_engine")
        private val KEY_ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        private val KEY_LAST_OP_SUMMARY = stringPreferencesKey("last_operation_summary")
        private val KEY_SOCIAL_INITIALIZED = booleanPreferencesKey("social_initialized")

        @Volatile
        private var instance: SettingsRepository? = null

        fun getInstance(context: Context): SettingsRepository {
            return instance ?: synchronized(this) {
                instance ?: SettingsRepository(
                    dataStore = context.applicationContext.nothingDistractsDataStore,
                    storageCipher = AndroidKeystoreCipher()
                ).also { instance = it }
            }
        }

        internal fun serializeProfiles(profiles: List<NotificationProfile>): String {
            val array = JSONArray()
            for (profile in profiles) {
                val obj = JSONObject()
                obj.put("id", profile.id)
                obj.put("name", profile.name)
                obj.put("isBuiltIn", profile.isBuiltIn)
                val pkgArr = JSONArray()
                profile.packageNames.sorted().forEach { pkgArr.put(it) }
                obj.put("packages", pkgArr)
                array.put(obj)
            }
            return array.toString()
        }

        internal fun deserializeProfiles(json: String?): List<NotificationProfile> {
            if (json.isNullOrBlank()) return emptyList()
            return try {
                val array = JSONArray(json)
                buildList {
                    for (i in 0 until array.length()) {
                        val obj = array.getJSONObject(i)
                        val pkgs = mutableSetOf<String>()
                        val pkgArr = obj.optJSONArray("packages")
                        if (pkgArr != null) {
                            for (j in 0 until pkgArr.length()) {
                                val pkg = pkgArr.optString(j)
                                if (pkg.isNotBlank()) pkgs.add(pkg)
                            }
                        }
                        val id = obj.optString("id")
                        val name = obj.optString("name")
                        if (id.isNotBlank() && name.isNotBlank()) {
                            add(
                                NotificationProfile(
                                    id = id,
                                    name = name,
                                    packageNames = pkgs,
                                    isBuiltIn = obj.optBoolean("isBuiltIn", false)
                                )
                            )
                        }
                    }
                }
            } catch (_: Exception) {
                emptyList()
            }
        }

        internal fun serializeOriginalStates(
            states: Map<String, OriginalAppNotificationState>
        ): String {
            val array = JSONArray()
            for (state in states.values) {
                val obj = JSONObject()
                obj.put("packageName", state.packageName)
                obj.put("capturedAt", state.capturedAtEpochMs)
                array.put(obj)
            }
            return array.toString()
        }

        internal fun deserializeOriginalStates(
            json: String?
        ): Map<String, OriginalAppNotificationState> {
            if (json.isNullOrBlank()) return emptyMap()
            return try {
                val array = JSONArray(json)
                val map = LinkedHashMap<String, OriginalAppNotificationState>()
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    val pkg = obj.optString("packageName")
                    if (pkg.isNotBlank()) {
                        map[pkg] = OriginalAppNotificationState(
                            packageName = pkg,
                            capturedAtEpochMs = obj.optLong("capturedAt", 0L)
                        )
                    }
                }
                map
            } catch (_: Exception) {
                emptyMap()
            }
        }
    }
}
