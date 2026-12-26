package red.line.mersana.speech

import java.io.File
import java.io.InputStream

/**
 * Per-language download & installation lifecycle state shown independently in Speech Lab.
 * Ground truth is queried from Android DownloadManager and persisted in DataStore.
 */
sealed class ModelDownloadState {
    data object NotDownloaded : ModelDownloadState()

    data object CheckingStorage : ModelDownloadState()

    data class Queued(val downloadId: Long = -1L) : ModelDownloadState()

    data class Downloading(
        val bytesDownloaded: Long,
        val totalBytes: Long,
        val progressPercent: Int,
        val bytesPerSecond: Long? = null,
        val downloadId: Long = -1L
    ) : ModelDownloadState()

    data class Paused(
        val bytesDownloaded: Long,
        val totalBytes: Long,
        val progressPercent: Int,
        val reasonCode: Int,
        val reasonMessage: String,
        val downloadId: Long = -1L
    ) : ModelDownloadState()

    data object Verifying : ModelDownloadState()

    data object Installing : ModelDownloadState()

    data class Installed(val modelInfo: VoskModelInfo) : ModelDownloadState()

    data class Cancelled(val message: String) : ModelDownloadState()

    data class Error(
        val code: String,
        val message: String,
        val canRetry: Boolean = true
    ) : ModelDownloadState()
}

/**
 * Persisted download lifecycle state kept across process restarts in DataStore.
 */
enum class PersistedDownloadStatus {
    NONE,
    PENDING,
    RUNNING,
    PAUSED,
    SUCCESSFUL,
    VERIFYING,
    INSTALLING,
    INSTALLED,
    FAILED,
    CANCELLED,
    MISSING;

    companion object {
        fun fromName(raw: String?): PersistedDownloadStatus =
            entries.firstOrNull { it.name.equals(raw, ignoreCase = true) } ?: NONE
    }
}

/**
 * Persisted metadata for an in-flight, paused, completed, or failed model download.
 */
data class PersistedDownloadRecord(
    val language: SpeechLanguage,
    val modelId: String,
    val downloadId: Long,
    val status: PersistedDownloadStatus,
    val startedAtMs: Long,
    val isInstalled: Boolean,
    val relativeFileName: String,
    val lastErrorCode: String? = null,
    val lastErrorMessage: String? = null
)

/**
 * System DownloadManager status mapped cleanly out of Android cursor constants.
 */
enum class SystemDownloadStatus {
    PENDING,
    RUNNING,
    PAUSED,
    SUCCESSFUL,
    FAILED
}

data class SystemDownloadSnapshot(
    val downloadId: Long,
    val status: SystemDownloadStatus,
    val bytesDownloaded: Long,
    val totalBytes: Long,
    val reasonCode: Int = 0,
    val localUri: String? = null,
    val title: String? = null
)

data class SystemDownloadRequest(
    val url: String,
    val title: String,
    val description: String,
    val destinationSubPath: String,
    val mimeType: String = "application/zip"
)

/**
 * Testable wrapper over Android's DownloadManager and app-private external downloads directory.
 * Production uses [AndroidDownloadManagerGateway]; unit tests use a deterministic fake.
 */
interface SystemDownloadGateway {
    fun isExternalAppDownloadsAvailable(): Boolean
    fun getExternalDownloadFile(subPath: String): File?
    fun getAvailableBytes(): Long
    fun enqueue(request: SystemDownloadRequest): Long
    fun query(downloadId: Long): SystemDownloadSnapshot?
    fun remove(downloadId: Long): Int
    fun openDownloadedInputStream(snapshot: SystemDownloadSnapshot, expectedFile: File?): InputStream?
}

/**
 * Persistent storage contract for tracking DownloadManager IDs and states across restarts.
 */
interface DownloadRecordStore {
    suspend fun getRecord(language: SpeechLanguage): PersistedDownloadRecord?
    suspend fun saveRecord(record: PersistedDownloadRecord)
    suspend fun clearRecord(language: SpeechLanguage)
}
