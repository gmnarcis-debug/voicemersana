package red.line.mersana.data.repository

import kotlinx.coroutines.flow.Flow
import red.line.mersana.commands.CommandLanguage
import red.line.mersana.data.local.SettingsDataStore
import red.line.mersana.database.UserSettingsDao
import red.line.mersana.database.UserSettingsEntity
import red.line.mersana.domain.model.AppSettings
import red.line.mersana.domain.model.ThemeMode
import red.line.mersana.domain.repository.SettingsRepository

class LocalSettingsRepository(
    private val settingsDataStore: SettingsDataStore,
    private val userSettingsDao: UserSettingsDao
) : SettingsRepository {

    override val settings: Flow<AppSettings> = settingsDataStore.settingsFlow

    override suspend fun updateLanguage(language: CommandLanguage) {
        settingsDataStore.setLanguage(language)
        userSettingsDao.upsertSetting(UserSettingsEntity("language_code", language.code))
    }

    override suspend fun updateThemeMode(themeMode: ThemeMode) {
        settingsDataStore.setThemeMode(themeMode)
        userSettingsDao.upsertSetting(UserSettingsEntity("theme_mode", themeMode.code))
    }

    override suspend fun updateNotificationsEnabled(enabled: Boolean) {
        settingsDataStore.setNotificationsEnabled(enabled)
        userSettingsDao.upsertSetting(UserSettingsEntity("notifications_enabled", enabled.toString()))
    }

    override suspend fun updateSaveCommandHistory(enabled: Boolean) {
        settingsDataStore.setSaveCommandHistory(enabled)
        userSettingsDao.upsertSetting(UserSettingsEntity("privacy_save_history", enabled.toString()))
    }

    override suspend fun updateShowOfflineGuardBadge(enabled: Boolean) {
        settingsDataStore.setShowOfflineGuardBadge(enabled)
        userSettingsDao.upsertSetting(UserSettingsEntity("privacy_strict_offline_banner", enabled.toString()))
    }

    override suspend fun updateRequireConfirmationForSensitive(enabled: Boolean) {
        settingsDataStore.setRequireConfirmationForSensitive(enabled)
        userSettingsDao.upsertSetting(UserSettingsEntity("require_confirmation_sensitive", enabled.toString()))
    }

    override suspend fun updatePersistentServiceNotification(enabled: Boolean) {
        settingsDataStore.setPersistentServiceNotification(enabled)
        userSettingsDao.upsertSetting(UserSettingsEntity("service_auto_notification", enabled.toString()))
    }
}
