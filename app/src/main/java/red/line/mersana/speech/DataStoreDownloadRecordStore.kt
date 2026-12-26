package red.line.mersana.speech

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import java.io.IOException

/**
 * Stores per-language Android DownloadManager IDs and lifecycle metadata in existing DataStore.
 * Preserves download recovery across Activity destruction and full process restarts without
 * altering the Room database schema or adding any cloud/network telemetry.
 */
class DataStoreDownloadRecordStore(
    private val dataStore: DataStore<Preferences>
) : DownloadRecordStore {

    private fun keysFor(language: SpeechLanguage) = LanguageKeys(language.code)

    private class LanguageKeys(code: String) {
        val modelId = stringPreferencesKey("dl_${code}_model_id")
        val downloadId = longPreferencesKey("dl_${code}_download_id")
        val status = stringPreferencesKey("dl_${code}_status")
        val startedAtMs = longPreferencesKey("dl_${code}_started_at_ms")
        val isInstalled = booleanPreferencesKey("dl_${code}_is_installed")
        val fileName = stringPreferencesKey("dl_${code}_file_name")
        val errorCode = stringPreferencesKey("dl_${code}_error_code")
        val errorMessage = stringPreferencesKey("dl_${code}_error_message")
    }

    override suspend fun getRecord(language: SpeechLanguage): PersistedDownloadRecord? {
        val prefs = dataStore.data
            .catch { exception ->
                if (exception is IOException) {
                    emit(emptyPreferences())
                } else {
                    throw exception
                }
            }
            .first()
        val k = keysFor(language)
        val modelId = prefs[k.modelId] ?: return null
        return PersistedDownloadRecord(
            language = language,
            modelId = modelId,
            downloadId = prefs[k.downloadId] ?: -1L,
            status = PersistedDownloadStatus.fromName(prefs[k.status]),
            startedAtMs = prefs[k.startedAtMs] ?: 0L,
            isInstalled = prefs[k.isInstalled] ?: false,
            relativeFileName = prefs[k.fileName] ?: "${language.recommendedModelName}.zip",
            lastErrorCode = prefs[k.errorCode],
            lastErrorMessage = prefs[k.errorMessage]
        )
    }

    override suspend fun saveRecord(record: PersistedDownloadRecord) {
        val k = keysFor(record.language)
        dataStore.edit { prefs ->
            prefs[k.modelId] = record.modelId
            prefs[k.downloadId] = record.downloadId
            prefs[k.status] = record.status.name
            prefs[k.startedAtMs] = record.startedAtMs
            prefs[k.isInstalled] = record.isInstalled
            prefs[k.fileName] = record.relativeFileName
            if (record.lastErrorCode != null) {
                prefs[k.errorCode] = record.lastErrorCode
            } else {
                prefs.remove(k.errorCode)
            }
            if (record.lastErrorMessage != null) {
                prefs[k.errorMessage] = record.lastErrorMessage
            } else {
                prefs.remove(k.errorMessage)
            }
        }
    }

    override suspend fun clearRecord(language: SpeechLanguage) {
        val k = keysFor(language)
        dataStore.edit { prefs ->
            prefs.remove(k.modelId)
            prefs.remove(k.downloadId)
            prefs.remove(k.status)
            prefs.remove(k.startedAtMs)
            prefs.remove(k.isInstalled)
            prefs.remove(k.fileName)
            prefs.remove(k.errorCode)
            prefs.remove(k.errorMessage)
        }
    }
}
