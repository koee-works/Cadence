package com.example.data.preferences

import com.example.ui.theme.AnimationStyle
import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.sync.KeystoreSecretBox
import com.example.data.sync.PortableSettingsPayload
import com.example.data.sync.SyncProvider
import com.example.ui.theme.ThemePreference
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.util.UUID

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "cadence_settings")

data class UserSettings(
    val themePreference: ThemePreference = ThemePreference.SYSTEM,
    val useDynamicColor: Boolean = false,
    val notificationsEnabled: Boolean = true,
    val defaultLeadMinutes: Int = 0,
    val defaultSnoozeMinutes: Int = 15,
    val quietHoursEnabled: Boolean = false,
    val quietStartMinutes: Int = 22 * 60,
    val quietEndMinutes: Int = 7 * 60,
    val use24HourFormat: Boolean = false,
    /** This device's motion setting (not synced: Auto follows each device's own system setting). */
    val animationStyle: AnimationStyle = AnimationStyle.AUTO,
    /** Schedule suggestions hidden with "Not now": key → when that ends. This device only. */
    val dismissedSuggestions: Map<String, Long> = emptyMap(),
    /** When this device last changed each routine's schedule (by sync UUID), for the suggestion cooldown. */
    val scheduleEditedAt: Map<String, Long> = emptyMap(),
    val showSecondsInTimers: Boolean = true,
    val hasCompletedOnboarding: Boolean = false,
    val selectedFocusPacks: Set<String> = emptySet(),
    val activeProfileId: Long = 0L,
    val syncProvider: SyncProvider = SyncProvider.LOCAL,
    val autoSyncEnabled: Boolean = true,
    val lastSyncAtMillis: Long? = null,
    val lastSyncStatus: String = "",
    val lastSyncError: String? = null,
    val lastBackupAtMillis: Long? = null,
    val davServerUrl: String = "",
    val davUsername: String = "",
    val davHasPassword: Boolean = false,
    val davRemotePath: String = "/cadence/cadence-sync.json",
    val calDavCollectionUrl: String = "",
    val davAllowInsecureHttp: Boolean = false,
    val davLastEtag: String? = null,
    val deviceId: String = "",
    /** Folder picked for folder sync (a Storage Access Framework tree URI), or blank. */
    val syncFolderUri: String = "",
    val syncFolderName: String = "",
)

class SettingsDataStore(private val context: Context) {

    private object Keys {
        val THEME_PREFERENCE = stringPreferencesKey("theme_preference")
        val USE_DYNAMIC_COLOR = booleanPreferencesKey("use_dynamic_color")
        val NOTIFICATIONS_ENABLED = booleanPreferencesKey("notifications_enabled")
        val DEFAULT_LEAD_MINUTES = intPreferencesKey("default_lead_minutes")
        val DEFAULT_SNOOZE_MINUTES = intPreferencesKey("default_snooze_minutes")
        val QUIET_HOURS_ENABLED = booleanPreferencesKey("quiet_hours_enabled")
        val QUIET_START_MINUTES = intPreferencesKey("quiet_start_minutes")
        val QUIET_END_MINUTES = intPreferencesKey("quiet_end_minutes")
        val USE_24_HOUR_FORMAT = booleanPreferencesKey("use_24_hour_format")
        val ANIMATION_STYLE = stringPreferencesKey("animation_style")
        val DISMISSED_SUGGESTIONS = stringSetPreferencesKey("dismissed_suggestions")
        val SCHEDULE_EDITED_AT = stringSetPreferencesKey("schedule_edited_at")
        val SHOW_SECONDS_IN_TIMERS = booleanPreferencesKey("show_seconds_in_timers")
        val HAS_COMPLETED_ONBOARDING = booleanPreferencesKey("has_completed_onboarding")
        val SELECTED_FOCUS_PACKS = stringSetPreferencesKey("selected_focus_packs")
        val ACTIVE_PROFILE_ID = longPreferencesKey("active_profile_id")
        val SYNC_PROVIDER = stringPreferencesKey("sync_provider")
        val AUTO_SYNC_ENABLED = booleanPreferencesKey("auto_sync_enabled")
        val LAST_SYNC_AT_MILLIS = longPreferencesKey("last_sync_at_millis")
        val LAST_SYNC_STATUS = stringPreferencesKey("last_sync_status")
        val LAST_SYNC_ERROR = stringPreferencesKey("last_sync_error")
        val LAST_BACKUP_AT_MILLIS = longPreferencesKey("last_backup_at_millis")
        val DAV_SERVER_URL = stringPreferencesKey("dav_server_url")
        val DAV_USERNAME = stringPreferencesKey("dav_username")
        val DAV_ENCRYPTED_PASSWORD = stringPreferencesKey("dav_encrypted_password")
        val DAV_REMOTE_PATH = stringPreferencesKey("dav_remote_path")
        val CALDAV_COLLECTION_URL = stringPreferencesKey("caldav_collection_url")
        val DAV_ALLOW_INSECURE_HTTP = booleanPreferencesKey("dav_allow_insecure_http")
        val DAV_LAST_ETAG = stringPreferencesKey("dav_last_etag")
        val DEVICE_ID = stringPreferencesKey("device_id")
        val SYNC_FOLDER_URI = stringPreferencesKey("sync_folder_uri")
        val SYNC_FOLDER_NAME = stringPreferencesKey("sync_folder_name")
        val FOLDER_SYNC_STATE = stringPreferencesKey("folder_sync_state")
    }

    val settingsFlow: Flow<UserSettings> = context.dataStore.data.map { prefs ->
        val themeName = prefs[Keys.THEME_PREFERENCE] ?: ThemePreference.SYSTEM.name
        val providerName = prefs[Keys.SYNC_PROVIDER] ?: SyncProvider.LOCAL.name
        UserSettings(
            themePreference = ThemePreference.entries.firstOrNull { it.name == themeName }
                ?: ThemePreference.SYSTEM,
            useDynamicColor = prefs[Keys.USE_DYNAMIC_COLOR] ?: false,
            notificationsEnabled = prefs[Keys.NOTIFICATIONS_ENABLED] ?: true,
            defaultLeadMinutes = prefs[Keys.DEFAULT_LEAD_MINUTES] ?: 0,
            defaultSnoozeMinutes = prefs[Keys.DEFAULT_SNOOZE_MINUTES] ?: 15,
            quietHoursEnabled = prefs[Keys.QUIET_HOURS_ENABLED] ?: false,
            quietStartMinutes = prefs[Keys.QUIET_START_MINUTES] ?: (22 * 60),
            quietEndMinutes = prefs[Keys.QUIET_END_MINUTES] ?: (7 * 60),
            use24HourFormat = prefs[Keys.USE_24_HOUR_FORMAT] ?: false,
            animationStyle = prefs[Keys.ANIMATION_STYLE]
                ?.let { name -> AnimationStyle.entries.firstOrNull { it.name == name } }
                ?: AnimationStyle.AUTO,
            dismissedSuggestions = decodeTimes(prefs[Keys.DISMISSED_SUGGESTIONS]),
            scheduleEditedAt = decodeTimes(prefs[Keys.SCHEDULE_EDITED_AT]),
            showSecondsInTimers = prefs[Keys.SHOW_SECONDS_IN_TIMERS] ?: true,
            hasCompletedOnboarding = prefs[Keys.HAS_COMPLETED_ONBOARDING] ?: false,
            selectedFocusPacks = prefs[Keys.SELECTED_FOCUS_PACKS] ?: emptySet(),
            activeProfileId = prefs[Keys.ACTIVE_PROFILE_ID] ?: 0L,
            syncProvider = SyncProvider.entries.firstOrNull { it.name == providerName }
                ?: SyncProvider.LOCAL,
            autoSyncEnabled = prefs[Keys.AUTO_SYNC_ENABLED] ?: true,
            lastSyncAtMillis = prefs[Keys.LAST_SYNC_AT_MILLIS],
            lastSyncStatus = prefs[Keys.LAST_SYNC_STATUS] ?: "",
            lastSyncError = prefs[Keys.LAST_SYNC_ERROR],
            lastBackupAtMillis = prefs[Keys.LAST_BACKUP_AT_MILLIS],
            davServerUrl = prefs[Keys.DAV_SERVER_URL] ?: "",
            davUsername = prefs[Keys.DAV_USERNAME] ?: "",
            davHasPassword = !prefs[Keys.DAV_ENCRYPTED_PASSWORD].isNullOrBlank(),
            davRemotePath = prefs[Keys.DAV_REMOTE_PATH] ?: "/cadence/cadence-sync.json",
            calDavCollectionUrl = prefs[Keys.CALDAV_COLLECTION_URL] ?: "",
            davAllowInsecureHttp = prefs[Keys.DAV_ALLOW_INSECURE_HTTP] ?: false,
            davLastEtag = prefs[Keys.DAV_LAST_ETAG],
            deviceId = prefs[Keys.DEVICE_ID] ?: "",
            syncFolderUri = prefs[Keys.SYNC_FOLDER_URI] ?: "",
            syncFolderName = prefs[Keys.SYNC_FOLDER_NAME] ?: "",
        )
    }

    suspend fun getOrCreateDeviceId(): String {
        val current = context.dataStore.data.first()[Keys.DEVICE_ID]
        if (!current.isNullOrBlank()) return current
        val created = UUID.randomUUID().toString()
        context.dataStore.edit { it[Keys.DEVICE_ID] = created }
        return created
    }

    /** Saves the folder picked for folder sync and resets the engine state for it. */
    suspend fun setSyncFolder(uri: String, displayName: String) {
        context.dataStore.edit { prefs ->
            prefs[Keys.SYNC_FOLDER_URI] = uri
            prefs[Keys.SYNC_FOLDER_NAME] = displayName
            prefs.remove(Keys.FOLDER_SYNC_STATE)
            prefs.remove(Keys.LAST_SYNC_ERROR)
        }
    }

    suspend fun getFolderSyncStateJson(): String? = context.dataStore.data.first()[Keys.FOLDER_SYNC_STATE]

    /**
     * Saves the engine state after a folder sync. When the engine moved to a new device ID
     * (another install was using ours), the app's device ID follows it.
     */
    suspend fun saveFolderSyncState(stateJson: String, deviceId: String) {
        context.dataStore.edit { prefs ->
            prefs[Keys.FOLDER_SYNC_STATE] = stateJson
            prefs[Keys.DEVICE_ID] = deviceId
        }
    }

    suspend fun getDecryptedDavPassword(): String {
        val encrypted = context.dataStore.data.first()[Keys.DAV_ENCRYPTED_PASSWORD] ?: return ""
        return KeystoreSecretBox.decrypt(encrypted)
    }

    suspend fun setThemePreference(preference: ThemePreference) {
        context.dataStore.edit { it[Keys.THEME_PREFERENCE] = preference.name }
    }

    suspend fun setUseDynamicColor(enabled: Boolean) {
        context.dataStore.edit { it[Keys.USE_DYNAMIC_COLOR] = enabled }
    }

    suspend fun setNotificationsEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.NOTIFICATIONS_ENABLED] = enabled }
    }

    suspend fun setDefaultLeadMinutes(minutes: Int) {
        context.dataStore.edit { it[Keys.DEFAULT_LEAD_MINUTES] = minutes.coerceIn(0, 60) }
    }

    suspend fun setDefaultSnoozeMinutes(minutes: Int) {
        context.dataStore.edit { it[Keys.DEFAULT_SNOOZE_MINUTES] = minutes.coerceIn(1, 120) }
    }

    suspend fun setQuietHoursEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.QUIET_HOURS_ENABLED] = enabled }
    }

    suspend fun setQuietStartMinutes(minutes: Int) {
        context.dataStore.edit { it[Keys.QUIET_START_MINUTES] = minutes.coerceIn(0, 1439) }
    }

    suspend fun setQuietEndMinutes(minutes: Int) {
        context.dataStore.edit { it[Keys.QUIET_END_MINUTES] = minutes.coerceIn(0, 1439) }
    }

    suspend fun setUse24HourFormat(enabled: Boolean) {
        context.dataStore.edit { it[Keys.USE_24_HOUR_FORMAT] = enabled }
    }

    private fun decodeTimes(entries: Set<String>?): Map<String, Long> =
        entries.orEmpty().mapNotNull { entry ->
            val at = entry.substringAfterLast('|').toLongOrNull() ?: return@mapNotNull null
            entry.substringBeforeLast('|') to at
        }.toMap()

    /** Notes that this device changed a routine's schedule. Drops entries past the cooldown. */
    suspend fun noteScheduleEdited(routineSyncUuid: String, nowMillis: Long = System.currentTimeMillis()) {
        val cutoff = nowMillis - 14L * 86_400_000L
        context.dataStore.edit { prefs ->
            val kept = prefs[Keys.SCHEDULE_EDITED_AT].orEmpty().filter { entry ->
                val at = entry.substringAfterLast('|').toLongOrNull() ?: 0L
                at > cutoff && entry.substringBeforeLast('|') != routineSyncUuid
            }
            prefs[Keys.SCHEDULE_EDITED_AT] = kept.toSet() + "$routineSyncUuid|$nowMillis"
        }
    }

    /** "Show Again": bring back suggestions hidden with "Hide for 30 Days". */
    suspend fun showSuggestionsAgain(keys: Collection<String>) {
        context.dataStore.edit { prefs ->
            prefs[Keys.DISMISSED_SUGGESTIONS] = prefs[Keys.DISMISSED_SUGGESTIONS].orEmpty()
                .filterNot { it.substringBeforeLast('|') in keys }
                .toSet()
        }
    }

    /** "Not now" on a schedule suggestion, until [untilMillis]. Drops expired entries. */
    suspend fun dismissSuggestion(key: String, untilMillis: Long, nowMillis: Long = System.currentTimeMillis()) {
        context.dataStore.edit { prefs ->
            val kept = prefs[Keys.DISMISSED_SUGGESTIONS].orEmpty().filter { entry ->
                val until = entry.substringAfterLast('|').toLongOrNull() ?: 0L
                until > nowMillis && entry.substringBeforeLast('|') != key
            }
            prefs[Keys.DISMISSED_SUGGESTIONS] = kept.toSet() + "$key|$untilMillis"
        }
    }

    suspend fun setAnimationStyle(style: AnimationStyle) {
        context.dataStore.edit { it[Keys.ANIMATION_STYLE] = style.name }
    }

    suspend fun setShowSecondsInTimers(enabled: Boolean) {
        context.dataStore.edit { it[Keys.SHOW_SECONDS_IN_TIMERS] = enabled }
    }

    suspend fun setActiveProfileId(profileId: Long) {
        context.dataStore.edit { it[Keys.ACTIVE_PROFILE_ID] = profileId }
    }

    suspend fun setOnboardingCompleted(completed: Boolean, packs: Set<String> = emptySet()) {
        context.dataStore.edit { prefs ->
            prefs[Keys.HAS_COMPLETED_ONBOARDING] = completed
            if (packs.isNotEmpty()) {
                val existing = prefs[Keys.SELECTED_FOCUS_PACKS] ?: emptySet()
                prefs[Keys.SELECTED_FOCUS_PACKS] = existing + packs
            }
        }
    }

    suspend fun setSyncProvider(provider: SyncProvider) {
        context.dataStore.edit { prefs ->
            prefs[Keys.SYNC_PROVIDER] = provider.name
            prefs.remove(Keys.LAST_SYNC_ERROR)
        }
    }

    suspend fun setAutoSyncEnabled(enabled: Boolean) {
        context.dataStore.edit { it[Keys.AUTO_SYNC_ENABLED] = enabled }
    }

    suspend fun saveDavConfig(
        serverUrl: String,
        username: String,
        password: String?,
        remotePath: String,
        calDavCollectionUrl: String,
        allowInsecureHttp: Boolean,
    ) {
        context.dataStore.edit { prefs ->
            prefs[Keys.DAV_SERVER_URL] = serverUrl.trim().trimEnd('/')
            prefs[Keys.DAV_USERNAME] = username.trim()
            if (password != null && password.isNotEmpty()) {
                prefs[Keys.DAV_ENCRYPTED_PASSWORD] = KeystoreSecretBox.encrypt(password)
            }
            val normalizedPath = remotePath.trim().ifBlank { "/cadence/cadence-sync.json" }
            prefs[Keys.DAV_REMOTE_PATH] = if (normalizedPath.startsWith("/")) normalizedPath else "/$normalizedPath"
            prefs[Keys.CALDAV_COLLECTION_URL] = calDavCollectionUrl.trim().trimEnd('/')
            prefs[Keys.DAV_ALLOW_INSECURE_HTTP] = allowInsecureHttp
            prefs.remove(Keys.DAV_LAST_ETAG)
        }
    }

    suspend fun clearDavConfig() {
        context.dataStore.edit { prefs ->
            prefs.remove(Keys.DAV_SERVER_URL)
            prefs.remove(Keys.DAV_USERNAME)
            prefs.remove(Keys.DAV_ENCRYPTED_PASSWORD)
            prefs.remove(Keys.DAV_REMOTE_PATH)
            prefs.remove(Keys.CALDAV_COLLECTION_URL)
            prefs.remove(Keys.DAV_LAST_ETAG)
            prefs[Keys.DAV_ALLOW_INSECURE_HTTP] = false
        }
    }

    suspend fun setDavLastEtag(etag: String?) {
        context.dataStore.edit { prefs ->
            if (etag.isNullOrBlank()) prefs.remove(Keys.DAV_LAST_ETAG)
            else prefs[Keys.DAV_LAST_ETAG] = etag
        }
    }

    suspend fun recordSyncResult(
        success: Boolean,
        statusMessage: String,
        errorMessage: String? = null,
        timestampMillis: Long = System.currentTimeMillis(),
    ) {
        context.dataStore.edit { prefs ->
            if (success) {
                prefs[Keys.LAST_SYNC_AT_MILLIS] = timestampMillis
                prefs[Keys.LAST_SYNC_STATUS] = statusMessage
                prefs.remove(Keys.LAST_SYNC_ERROR)
            } else {
                prefs[Keys.LAST_SYNC_ERROR] = errorMessage ?: statusMessage
                prefs[Keys.LAST_SYNC_STATUS] = "Sync failed"
            }
        }
    }

    suspend fun recordBackupExported(timestampMillis: Long = System.currentTimeMillis()) {
        context.dataStore.edit { it[Keys.LAST_BACKUP_AT_MILLIS] = timestampMillis }
    }

    suspend fun applyPortableSettings(payload: PortableSettingsPayload) {
        context.dataStore.edit { prefs ->
            val theme = ThemePreference.entries.firstOrNull { it.name == payload.themePreference }
            if (theme != null) prefs[Keys.THEME_PREFERENCE] = theme.name
            prefs[Keys.USE_DYNAMIC_COLOR] = payload.useDynamicColor
            prefs[Keys.NOTIFICATIONS_ENABLED] = payload.notificationsEnabled
            prefs[Keys.DEFAULT_LEAD_MINUTES] = payload.defaultLeadMinutes.coerceIn(0, 60)
            prefs[Keys.DEFAULT_SNOOZE_MINUTES] = payload.defaultSnoozeMinutes.coerceIn(1, 120)
            prefs[Keys.QUIET_HOURS_ENABLED] = payload.quietHoursEnabled
            prefs[Keys.QUIET_START_MINUTES] = payload.quietStartMinutes.coerceIn(0, 1439)
            prefs[Keys.QUIET_END_MINUTES] = payload.quietEndMinutes.coerceIn(0, 1439)
            prefs[Keys.USE_24_HOUR_FORMAT] = payload.use24HourFormat
            prefs[Keys.SHOW_SECONDS_IN_TIMERS] = payload.showSecondsInTimers
        }
    }
}
