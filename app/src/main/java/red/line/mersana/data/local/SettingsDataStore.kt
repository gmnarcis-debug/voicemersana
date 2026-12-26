package red.line.mersana.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import red.line.mersana.commands.CommandLanguage
import red.line.mersana.core.AppConfig
import red.line.mersana.domain.model.AppSettings
import red.line.mersana.domain.model.ThemeMode
import java.io.IOException

val Context.mersanaDataStore: DataStore<Preferences> by preferencesDataStore(
    name = AppConfig.DATASTORE_NAME
)

/**
 * Local DataStore preferences source for Mersana user settings.
 * Stores NO raw audio, credentials, or telemetry.
 */
class SettingsDataStore(private val dataStore: DataStore<Preferences>) {

    private object Keys {
        val LANGUAGE = stringPreferencesKey("language_code")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val NOTIFICATIONS_ENABLED = booleanPreferencesKey("notifications_enabled")
        val PRIVACY_SAVE_HISTORY = booleanPreferencesKey("privacy_save_history")
        val PRIVACY_STRICT_OFFLINE_BANNER = booleanPreferencesKey("privacy_strict_offline_banner")
        val REQUIRE_CONFIRMATION_SENSITIVE = booleanPreferencesKey("require_confirmation_sensitive")
        val SERVICE_AUTO_NOTIFICATION = booleanPreferencesKey("service_auto_notification")
    }

    val settingsFlow: Flow<AppSettings> = dataStore.data
        .catch { exception ->
            if (exception is IOException) {
                emit(emptyPreferences())
            } else {
                throw exception
            }
        }
        .map { prefs ->
            AppSettings(
                language = CommandLanguage.fromCode(prefs[Keys.LANGUAGE] ?: CommandLanguage.FA.code),
                themeMode = ThemeMode.fromCode(prefs[Keys.THEME_MODE] ?: ThemeMode.MINIMAL_LIGHT.code),
                notificationsEnabled = prefs[Keys.NOTIFICATIONS_ENABLED] ?: true,
                saveCommandHistory = prefs[Keys.PRIVACY_SAVE_HISTORY] ?: true,
                showOfflineGuardBadge = prefs[Keys.PRIVACY_STRICT_OFFLINE_BANNER] ?: true,
                requireConfirmationForSensitive = prefs[Keys.REQUIRE_CONFIRMATION_SENSITIVE] ?: true,
                persistentServiceNotification = prefs[Keys.SERVICE_AUTO_NOTIFICATION] ?: true
            )
        }

    suspend fun setLanguage(language: CommandLanguage) {
        dataStore.edit { it[Keys.LANGUAGE] = language.code }
    }

    suspend fun setThemeMode(themeMode: ThemeMode) {
        dataStore.edit { it[Keys.THEME_MODE] = themeMode.code }
    }

    suspend fun setNotificationsEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.NOTIFICATIONS_ENABLED] = enabled }
    }

    suspend fun setSaveCommandHistory(enabled: Boolean) {
        dataStore.edit { it[Keys.PRIVACY_SAVE_HISTORY] = enabled }
    }

    suspend fun setShowOfflineGuardBadge(enabled: Boolean) {
        dataStore.edit { it[Keys.PRIVACY_STRICT_OFFLINE_BANNER] = enabled }
    }

    suspend fun setRequireConfirmationForSensitive(enabled: Boolean) {
        dataStore.edit { it[Keys.REQUIRE_CONFIRMATION_SENSITIVE] = enabled }
    }

    suspend fun setPersistentServiceNotification(enabled: Boolean) {
        dataStore.edit { it[Keys.SERVICE_AUTO_NOTIFICATION] = enabled }
    }
}
