package red.line.mersana.domain.repository

import kotlinx.coroutines.flow.Flow
import red.line.mersana.commands.CommandLanguage
import red.line.mersana.commands.CommandModel
import red.line.mersana.domain.model.AppSettings
import red.line.mersana.domain.model.ThemeMode

interface CommandRepository {
    val commandHistory: Flow<List<CommandModel>>
    val latestCommand: Flow<CommandModel?>
    suspend fun recordCommand(command: CommandModel): Long
    suspend fun deleteCommand(id: Long)
    suspend fun clearAllHistory()
}

interface SettingsRepository {
    val settings: Flow<AppSettings>
    suspend fun updateLanguage(language: CommandLanguage)
    suspend fun updateThemeMode(themeMode: ThemeMode)
    suspend fun updateNotificationsEnabled(enabled: Boolean)
    suspend fun updateSaveCommandHistory(enabled: Boolean)
    suspend fun updateShowOfflineGuardBadge(enabled: Boolean)
    suspend fun updateRequireConfirmationForSensitive(enabled: Boolean)
    suspend fun updatePersistentServiceNotification(enabled: Boolean)
}
