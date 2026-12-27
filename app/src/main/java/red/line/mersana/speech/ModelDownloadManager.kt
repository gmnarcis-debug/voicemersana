package red.line.mersana.speech

import android.app.DownloadManager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import red.line.mersana.core.MersanaResult
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/**
 * Persistent, OS-managed Vosk model downloader powered by Android [DownloadManager].
 *
 * Architecture guarantees:
 * - Zero direct `HttpURLConnection`, zero `WorkManager`, zero browser/WebView.
 * - Downloads continue inside the OS service even when leaving Speech Lab, closing the app,
 *   or when Android terminates the app process.
 * - Persists Download IDs and lifecycle status per language in DataStore via [DownloadRecordStore].
 * - On startup or returning to Speech Lab, queries the real OS [DownloadManager] state,
 *   resumes pending verification/installation if completed, and safely cleans up orphaned temp files.
 * - Never auto-starts downloads and never touches the network outside explicit user taps.
 */
class ModelDownloadManager(
    private val modelManager: SpeechModelManager,
    private val internalDownloadsDir: File,
    private val downloadGateway: SystemDownloadGateway,
    private val recordStore: DownloadRecordStore,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val expectedHashOverride: ((SpeechLanguage) -> String)? = null,
    private val expectedSizeBytesOverride: ((SpeechLanguage) -> Long)? = null,
    private val urlOverrideForTest: ((SpeechLanguage) -> String)? = null
) {
    private data class SpeedSample(
        val bytes: Long,
        val timestampMs: Long
    )

    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val languageMutexes = SpeechLanguage.entries.associateWith { Mutex() }
    private val activeInstallJobs = ConcurrentHashMap<SpeechLanguage, Job>()
    private val speedSamples = ConcurrentHashMap<SpeechLanguage, SpeedSample>()

    private val _downloadStates = MutableStateFlow(initialStatesFromDisk())
    val downloadStates: StateFlow<Map<SpeechLanguage, ModelDownloadState>> = _downloadStates.asStateFlow()

    init {
        if (!internalDownloadsDir.exists()) {
            internalDownloadsDir.mkdirs()
        }
    }

    private fun initialStatesFromDisk(): Map<SpeechLanguage, ModelDownloadState> {
        return SpeechLanguage.entries.associateWith { lang ->
            val info = modelManager.getModelInfo(lang)
            if (info.isInstalled && info.isValid) {
                ModelDownloadState.Installed(info)
            } else {
                ModelDownloadState.NotDownloaded
            }
        }
    }

    fun hasActiveDownloads(): Boolean {
        return _downloadStates.value.values.any { state ->
            state is ModelDownloadState.Queued ||
                state is ModelDownloadState.Downloading ||
                state is ModelDownloadState.Paused ||
                state is ModelDownloadState.Verifying ||
                state is ModelDownloadState.Installing
        }
    }

    /**
     * Recovers persisted DownloadManager IDs and any interrupted internal extraction/verification.
     * NEVER initiates a new download or network request.
     */
    suspend fun recoverPersistedDownloads(
        onInstallSucceeded: (VoskModelInfo) -> Unit = {}
    ) = withContext(ioDispatcher) {
        SpeechLanguage.entries.forEach { language ->
            reconcileLanguage(language, onInstallSucceeded)
        }
    }

    /**
     * Queries the real OS DownloadManager state for both languages (lightweight foreground polling).
     */
    suspend fun refreshDownloadStates(
        onInstallSucceeded: (VoskModelInfo) -> Unit = {}
    ) = withContext(ioDispatcher) {
        SpeechLanguage.entries.forEach { language ->
            reconcileLanguage(language, onInstallSucceeded)
        }
    }

    /**
     * Starts an OS-managed DownloadManager download ONLY on explicit user request.
     * Returns `true` if a new download was enqueued, `false` if blocked (already installed,
     * duplicate active download, unavailable storage, or validation error).
     */
    suspend fun startDownload(
        language: SpeechLanguage,
        onInstallSucceeded: (VoskModelInfo) -> Unit = {}
    ): Boolean = withContext(ioDispatcher) {
        val mutex = languageMutexes.getValue(language)
        mutex.withLock {
            // 1. Prevent duplicate download of an already valid installed model
            val installedInfo = modelManager.getModelInfo(language)
            if (installedInfo.isInstalled && installedInfo.isValid) {
                updateState(language, ModelDownloadState.Installed(installedInfo))
                return@withLock false
            }

            // 2. Prevent duplicate local verification/install jobs
            if (activeInstallJobs[language]?.isActive == true) {
                return@withLock false
            }

            // 3. Check persisted Download ID for already active/completed OS download
            val existingRecord = recordStore.getRecord(language)
            if (existingRecord != null &&
                existingRecord.modelId == language.recommendedModelName &&
                existingRecord.downloadId > 0L
            ) {
                val snapshot = downloadGateway.query(existingRecord.downloadId)
                if (snapshot != null && snapshot.status != SystemDownloadStatus.FAILED) {
                    applySnapshotLocked(language, existingRecord, snapshot, onInstallSucceeded)
                    return@withLock false
                }
            }

            // 4. Strictly validate official allowlisted HTTPS URL and model ID
            val targetUrl = urlOverrideForTest?.invoke(language) ?: language.downloadUrl
            val validationError = validateDownloadSource(language, targetUrl)
            if (validationError != null) {
                updateState(
                    language,
                    ModelDownloadState.Error("INVALID_SOURCE", validationError, canRetry = false)
                )
                return@withLock false
            }

            // 5. Require app-private external downloads directory (never fall back to public Downloads)
            if (!downloadGateway.isExternalAppDownloadsAvailable()) {
                updateState(
                    language,
                    ModelDownloadState.Error(
                        code = "EXTERNAL_STORAGE_UNAVAILABLE",
                        message = "حافظه اختصاصی دانلود برنامه در دسترس نیست. دانلود در مسیر عمومی انجام نمی‌شود.",
                        canRetry = true
                    )
                )
                return@withLock false
            }

            // 6. Check free disk space (3x compressed archive size)
            updateState(language, ModelDownloadState.CheckingStorage)
            val expectedBytes = expectedSizeBytesOverride?.invoke(language) ?: language.exactZipSizeBytes
            val requiredBytes = (if (expectedBytes > 0L) expectedBytes
                else language.approxZipSizeMb * 1024L * 1024L) * STORAGE_MULTIPLIER
            val availableBytes = downloadGateway.getAvailableBytes()
            if (availableBytes < requiredBytes) {
                val neededMb = (requiredBytes / (1024L * 1024L)).coerceAtLeast(1L)
                updateState(
                    language,
                    ModelDownloadState.Error(
                        code = "INSUFFICIENT_STORAGE",
                        message = "فضای ذخیره‌سازی کافی نیست. حداقل $neededMb مگابایت فضای آزاد لازم است.",
                        canRetry = true
                    )
                )
                return@withLock false
            }

            // 7. Clean any stale internal temp archive before enqueueing
            cleanupInternalTempFile(language)
            speedSamples.remove(language)

            val subPath = destinationSubPath(language)
            val request = SystemDownloadRequest(
                url = targetUrl,
                title = if (language == SpeechLanguage.FA) "مرسانا - مدل صوتی فارسی" else "Mersana - English Speech Model",
                description = language.recommendedModelName,
                destinationSubPath = subPath,
                mimeType = "application/zip"
            )

            val newDownloadId = runCatching { downloadGateway.enqueue(request) }.getOrElse { err ->
                updateState(
                    language,
                    ModelDownloadState.Error(
                        code = "ENQUEUE_FAILED",
                        message = "ثبت دانلود در سرویس اندروید ناموفق بود: ${err.message ?: "خطای نامشخص"}",
                        canRetry = true
                    )
                )
                return@withLock false
            }

            val record = PersistedDownloadRecord(
                language = language,
                modelId = language.recommendedModelName,
                downloadId = newDownloadId,
                status = PersistedDownloadStatus.PENDING,
                startedAtMs = clockMs(),
                isInstalled = false,
                relativeFileName = "${language.recommendedModelName}.zip"
            )
            recordStore.saveRecord(record)
            updateState(language, ModelDownloadState.Queued(newDownloadId))
            true
        }
    }

    /**
     * Cancels ONLY the specified language's OS download and local temp artifacts.
     * Does not affect the other language or any previously valid installed model.
     */
    suspend fun cancelDownload(language: SpeechLanguage) = withContext(ioDispatcher) {
        val installJob = activeInstallJobs.remove(language)
        installJob?.cancel()

        val mutex = languageMutexes.getValue(language)
        mutex.withLock {
            val record = recordStore.getRecord(language)
            if (record != null && record.downloadId > 0L) {
                downloadGateway.remove(record.downloadId)
            }
            cleanupInternalTempFile(language)
            speedSamples.remove(language)

            val info = modelManager.getModelInfo(language)
            val validInstalled = info.isInstalled && info.isValid
            recordStore.saveRecord(
                PersistedDownloadRecord(
                    language = language,
                    modelId = language.recommendedModelName,
                    downloadId = -1L,
                    status = if (validInstalled) PersistedDownloadStatus.INSTALLED else PersistedDownloadStatus.CANCELLED,
                    startedAtMs = record?.startedAtMs ?: 0L,
                    isInstalled = validInstalled,
                    relativeFileName = "${language.recommendedModelName}.zip"
                )
            )
            if (validInstalled) {
                updateState(language, ModelDownloadState.Installed(info))
            } else {
                updateState(
                    language,
                    ModelDownloadState.Cancelled(
                        if (language == SpeechLanguage.FA) "دانلود مدل فارسی لغو شد."
                        else "English model download cancelled."
                    )
                )
            }
        }
    }

    /**
     * Syncs DownloadManager state after manual ZIP import or model deletion.
     */
    suspend fun syncWithInstalledModels() = withContext(ioDispatcher) {
        SpeechLanguage.entries.forEach { language ->
            val mutex = languageMutexes.getValue(language)
            mutex.withLock {
                if (activeInstallJobs[language]?.isActive == true) return@withLock
                val info = modelManager.getModelInfo(language)
                val record = recordStore.getRecord(language)
                if (info.isInstalled && info.isValid) {
                    if (record != null && record.downloadId > 0L) {
                        downloadGateway.remove(record.downloadId)
                    }
                    cleanupInternalTempFile(language)
                    speedSamples.remove(language)
                    recordStore.saveRecord(
                        PersistedDownloadRecord(
                            language = language,
                            modelId = language.recommendedModelName,
                            downloadId = -1L,
                            status = PersistedDownloadStatus.INSTALLED,
                            startedAtMs = record?.startedAtMs ?: 0L,
                            isInstalled = true,
                            relativeFileName = "${language.recommendedModelName}.zip"
                        )
                    )
                    updateState(language, ModelDownloadState.Installed(info))
                } else if (_downloadStates.value[language] is ModelDownloadState.Installed) {
                    recordStore.clearRecord(language)
                    speedSamples.remove(language)
                    updateState(language, ModelDownloadState.NotDownloaded)
                }
            }
        }
    }

    private suspend fun reconcileLanguage(
        language: SpeechLanguage,
        onInstallSucceeded: (VoskModelInfo) -> Unit
    ) {
        val mutex = languageMutexes.getValue(language)
        mutex.withLock {
            if (activeInstallJobs[language]?.isActive == true) {
                return@withLock
            }

            val record = recordStore.getRecord(language)
            val partFile = internalTempZipFile(language)
            val installedInfo = modelManager.getModelInfo(language)
            val hasValidInstalled = installedInfo.isInstalled && installedInfo.isValid

            // Recover interrupted verification/extraction from internal .part file first
            if (partFile.exists() &&
                record != null &&
                (record.status == PersistedDownloadStatus.VERIFYING ||
                    record.status == PersistedDownloadStatus.INSTALLING) &&
                record.modelId == language.recommendedModelName
            ) {
                val recovered = verifyAndInstallFromPartFileLocked(
                    language = language,
                    record = record,
                    partFile = partFile,
                    onInstallSucceeded = onInstallSucceeded
                )
                if (recovered) {
                    return@withLock
                }
                // If internal .part was invalid/incomplete, delete it and fall through to check external DownloadManager file.
                cleanupInternalTempFile(language)
            } else if (partFile.exists()) {
                // Orphan temp file from an unexpected crash without active install metadata: delete safely.
                cleanupInternalTempFile(language)
            }

            if (hasValidInstalled) {
                if (record != null && record.downloadId > 0L) {
                    downloadGateway.remove(record.downloadId)
                }
                if (record == null || !record.isInstalled || record.downloadId > 0L) {
                    recordStore.saveRecord(
                        PersistedDownloadRecord(
                            language = language,
                            modelId = language.recommendedModelName,
                            downloadId = -1L,
                            status = PersistedDownloadStatus.INSTALLED,
                            startedAtMs = record?.startedAtMs ?: 0L,
                            isInstalled = true,
                            relativeFileName = "${language.recommendedModelName}.zip"
                        )
                    )
                }
                speedSamples.remove(language)
                updateState(language, ModelDownloadState.Installed(installedInfo))
                return@withLock
            }

            if (record == null) {
                updateState(language, ModelDownloadState.NotDownloaded)
                return@withLock
            }

            // Guard against stale or mismatched model records
            if (record.modelId != language.recommendedModelName) {
                if (record.downloadId > 0L) {
                    downloadGateway.remove(record.downloadId)
                }
                recordStore.clearRecord(language)
                updateState(language, ModelDownloadState.NotDownloaded)
                return@withLock
            }

            if (record.downloadId > 0L) {
                val snapshot = downloadGateway.query(record.downloadId)
                if (snapshot == null) {
                    speedSamples.remove(language)
                    val wasInProgress = record.status == PersistedDownloadStatus.PENDING ||
                        record.status == PersistedDownloadStatus.RUNNING ||
                        record.status == PersistedDownloadStatus.PAUSED ||
                        record.status == PersistedDownloadStatus.SUCCESSFUL ||
                        record.status == PersistedDownloadStatus.VERIFYING ||
                        record.status == PersistedDownloadStatus.INSTALLING
                    val errorMessage = if (language == SpeechLanguage.FA) {
                        "رکورد دانلود در سرویس اندروید دیگر وجود ندارد. می‌توانید دوباره دانلود کنید."
                    } else {
                        "Download record no longer exists in Android DownloadManager. You can retry."
                    }
                    recordStore.saveRecord(
                        record.copy(
                            downloadId = -1L,
                            status = PersistedDownloadStatus.MISSING,
                            isInstalled = false,
                            lastErrorCode = "DOWNLOAD_RECORD_MISSING",
                            lastErrorMessage = errorMessage
                        )
                    )
                    if (wasInProgress) {
                        updateState(
                            language,
                            ModelDownloadState.Error("DOWNLOAD_RECORD_MISSING", errorMessage, canRetry = true)
                        )
                    } else {
                        updateState(language, ModelDownloadState.NotDownloaded)
                    }
                } else {
                    applySnapshotLocked(language, record, snapshot, onInstallSucceeded)
                }
                return@withLock
            }

            // No active downloadId: surface last persisted terminal status truthfully
            when (record.status) {
                PersistedDownloadStatus.FAILED,
                PersistedDownloadStatus.MISSING -> updateState(
                    language,
                    ModelDownloadState.Error(
                        code = record.lastErrorCode ?: "DOWNLOAD_FAILED",
                        message = record.lastErrorMessage ?: "دانلود قبلی ناموفق بود. دوباره تلاش کنید.",
                        canRetry = true
                    )
                )
                PersistedDownloadStatus.CANCELLED -> updateState(
                    language,
                    ModelDownloadState.Cancelled(
                        if (language == SpeechLanguage.FA) "دانلود مدل فارسی لغو شد."
                        else "English model download cancelled."
                    )
                )
                PersistedDownloadStatus.INSTALLED -> {
                    // Record said installed, but disk validation failed (deleted/corrupted)
                    recordStore.clearRecord(language)
                    updateState(language, ModelDownloadState.NotDownloaded)
                }
                else -> updateState(language, ModelDownloadState.NotDownloaded)
            }
        }
    }

    private suspend fun applySnapshotLocked(
        language: SpeechLanguage,
        record: PersistedDownloadRecord,
        snapshot: SystemDownloadSnapshot,
        onInstallSucceeded: (VoskModelInfo) -> Unit
    ) {
        val fallbackTotal = expectedSizeBytesOverride?.invoke(language) ?: language.exactZipSizeBytes
        val totalBytes = if (snapshot.totalBytes > 0L) snapshot.totalBytes else fallbackTotal
        val downloadedBytes = snapshot.bytesDownloaded.coerceAtLeast(0L)
        val percent = if (totalBytes > 0L) {
            ((downloadedBytes * 100L) / totalBytes).toInt().coerceIn(0, 100)
        } else {
            0
        }

        when (snapshot.status) {
            SystemDownloadStatus.PENDING -> {
                speedSamples.remove(language)
                if (record.status != PersistedDownloadStatus.PENDING) {
                    recordStore.saveRecord(record.copy(status = PersistedDownloadStatus.PENDING))
                }
                updateState(language, ModelDownloadState.Queued(snapshot.downloadId))
            }
            SystemDownloadStatus.RUNNING -> {
                val speed = computeRealBytesPerSecond(language, downloadedBytes)
                if (record.status != PersistedDownloadStatus.RUNNING) {
                    recordStore.saveRecord(record.copy(status = PersistedDownloadStatus.RUNNING))
                }
                updateState(
                    language,
                    ModelDownloadState.Downloading(
                        bytesDownloaded = downloadedBytes,
                        totalBytes = totalBytes,
                        progressPercent = percent,
                        bytesPerSecond = speed,
                        downloadId = snapshot.downloadId
                    )
                )
            }
            SystemDownloadStatus.PAUSED -> {
                speedSamples.remove(language)
                if (record.status != PersistedDownloadStatus.PAUSED) {
                    recordStore.saveRecord(record.copy(status = PersistedDownloadStatus.PAUSED))
                }
                updateState(
                    language,
                    ModelDownloadState.Paused(
                        bytesDownloaded = downloadedBytes,
                        totalBytes = totalBytes,
                        progressPercent = percent,
                        reasonCode = snapshot.reasonCode,
                        reasonMessage = mapPausedReason(snapshot.reasonCode),
                        downloadId = snapshot.downloadId
                    )
                )
            }
            SystemDownloadStatus.SUCCESSFUL -> {
                speedSamples.remove(language)
                if (record.status != PersistedDownloadStatus.SUCCESSFUL) {
                    recordStore.saveRecord(record.copy(status = PersistedDownloadStatus.SUCCESSFUL))
                }
                installCompletedSnapshotLocked(language, record, snapshot, onInstallSucceeded)
            }
            SystemDownloadStatus.FAILED -> {
                speedSamples.remove(language)
                val (code, message) = mapFailureReason(snapshot.reasonCode)
                downloadGateway.remove(snapshot.downloadId)
                cleanupInternalTempFile(language)
                recordStore.saveRecord(
                    record.copy(
                        downloadId = -1L,
                        status = PersistedDownloadStatus.FAILED,
                        isInstalled = false,
                        lastErrorCode = code,
                        lastErrorMessage = message
                    )
                )
                updateState(language, ModelDownloadState.Error(code, message, canRetry = true))
            }
        }
    }

    private suspend fun installCompletedSnapshotLocked(
        language: SpeechLanguage,
        record: PersistedDownloadRecord,
        snapshot: SystemDownloadSnapshot,
        onInstallSucceeded: (VoskModelInfo) -> Unit
    ) {
        val partFile = internalTempZipFile(language)
        val expectedBytes = expectedSizeBytesOverride?.invoke(language) ?: language.exactZipSizeBytes
        val subPath = destinationSubPath(language)
        val expectedFile = downloadGateway.getExternalDownloadFile(subPath)

        if (!internalDownloadsDir.exists()) {
            internalDownloadsDir.mkdirs()
        }

        // Launch inside tracked job? Execute directly inside mutex when recovering so callers see deterministic state.
        // In production, refresh/recovery always runs on ioDispatcher.
        try {
            updateState(language, ModelDownloadState.Verifying)
            recordStore.saveRecord(record.copy(status = PersistedDownloadStatus.VERIFYING))

            val stream = downloadGateway.openDownloadedInputStream(snapshot, expectedFile)
            if (stream == null) {
                failInstallLocked(
                    language = language,
                    record = record,
                    downloadIdToRemove = snapshot.downloadId,
                    code = "DOWNLOAD_FILE_MISSING",
                    message = "فایل دانلودشده در مسیر اختصاصی برنامه یافت نشد. دوباره تلاش کنید."
                )
                return
            }

            // Copy from app-private external downloads dir to internal temp .part while hashing SHA-256
            val digest = MessageDigest.getInstance("SHA-256")
            var copiedBytes = 0L
            stream.use { input ->
                FileOutputStream(partFile).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        digest.update(buffer, 0, read)
                        copiedBytes += read
                    }
                    output.flush()
                }
            }

            if (copiedBytes == 0L || (expectedBytes > 0L && copiedBytes != expectedBytes)) {
                failInstallLocked(
                    language = language,
                    record = record,
                    downloadIdToRemove = snapshot.downloadId,
                    code = "INCOMPLETE_DOWNLOAD",
                    message = "حجم فایل دریافت‌شده کامل نیست و نصب لغو شد."
                )
                return
            }

            val actualHash = digest.digest().joinToString("") { "%02x".format(it) }
            val expectedHash = expectedHashOverride?.invoke(language) ?: language.expectedSha256
            if (expectedHash.isNotEmpty() && !actualHash.equals(expectedHash, ignoreCase = true)) {
                failInstallLocked(
                    language = language,
                    record = record,
                    downloadIdToRemove = snapshot.downloadId,
                    code = "SHA256_MISMATCH",
                    message = "بررسی امنیتی SHA-256 ناموفق بود. فایل تغییر کرده یا خراب است."
                )
                return
            }

            // Extract with Zip-Slip protection, verify Vosk layout, and swap atomically
            updateState(language, ModelDownloadState.Installing)
            recordStore.saveRecord(record.copy(status = PersistedDownloadStatus.INSTALLING))
            val installResult = FileInputStream(partFile).use { fis ->
                modelManager.importModelFromZipStream(fis, language)
            }
            when (installResult) {
                is MersanaResult.Success -> {
                    cleanupInternalTempFile(language)
                    downloadGateway.remove(snapshot.downloadId)
                    recordStore.saveRecord(
                        PersistedDownloadRecord(
                            language = language,
                            modelId = language.recommendedModelName,
                            downloadId = -1L,
                            status = PersistedDownloadStatus.INSTALLED,
                            startedAtMs = record.startedAtMs,
                            isInstalled = true,
                            relativeFileName = "${language.recommendedModelName}.zip"
                        )
                    )
                    updateState(language, ModelDownloadState.Installed(installResult.data))
                    onInstallSucceeded(installResult.data)
                }
                is MersanaResult.Error -> {
                    failInstallLocked(
                        language = language,
                        record = record,
                        downloadIdToRemove = snapshot.downloadId,
                        code = installResult.code,
                        message = installResult.message
                    )
                }
                is MersanaResult.Deferred -> Unit
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (io: IOException) {
            failInstallLocked(
                language = language,
                record = record,
                downloadIdToRemove = snapshot.downloadId,
                code = "FILE_COPY_ERROR",
                message = "خطا در انتقال یا خواندن فایل دانلودشده: ${io.message ?: "خطای دیسک"}"
            )
        } catch (t: Throwable) {
            failInstallLocked(
                language = language,
                record = record,
                downloadIdToRemove = snapshot.downloadId,
                code = "INSTALL_ERROR",
                message = "خطا در اعتبارسنجی یا نصب مدل: ${t.message ?: "نامشخص"}"
            )
        }
    }

    /**
     * Continues verification + installation if the app closed mid-verification/extraction
     * while a complete internal `.part` ZIP file was already copied to private storage.
     */
    private suspend fun verifyAndInstallFromPartFileLocked(
        language: SpeechLanguage,
        record: PersistedDownloadRecord,
        partFile: File,
        onInstallSucceeded: (VoskModelInfo) -> Unit
    ): Boolean {
        val expectedBytes = expectedSizeBytesOverride?.invoke(language) ?: language.exactZipSizeBytes
        if (!partFile.exists() || partFile.length() <= 0L || (expectedBytes > 0L && partFile.length() != expectedBytes)) {
            return false
        }

        updateState(language, ModelDownloadState.Verifying)
        val actualHash = runCatching { computeFileSha256(partFile) }.getOrNull() ?: return false
        val expectedHash = expectedHashOverride?.invoke(language) ?: language.expectedSha256
        if (expectedHash.isNotEmpty() && !actualHash.equals(expectedHash, ignoreCase = true)) {
            return false
        }

        updateState(language, ModelDownloadState.Installing)
        val installResult = FileInputStream(partFile).use { fis ->
            modelManager.importModelFromZipStream(fis, language)
        }
        return when (installResult) {
            is MersanaResult.Success -> {
                cleanupInternalTempFile(language)
                if (record.downloadId > 0L) {
                    downloadGateway.remove(record.downloadId)
                }
                recordStore.saveRecord(
                    PersistedDownloadRecord(
                        language = language,
                        modelId = language.recommendedModelName,
                        downloadId = -1L,
                        status = PersistedDownloadStatus.INSTALLED,
                        startedAtMs = record.startedAtMs,
                        isInstalled = true,
                        relativeFileName = "${language.recommendedModelName}.zip"
                    )
                )
                updateState(language, ModelDownloadState.Installed(installResult.data))
                onInstallSucceeded(installResult.data)
                true
            }
            else -> false
        }
    }

    private suspend fun failInstallLocked(
        language: SpeechLanguage,
        record: PersistedDownloadRecord,
        downloadIdToRemove: Long,
        code: String,
        message: String
    ) {
        cleanupInternalTempFile(language)
        if (downloadIdToRemove > 0L) {
            downloadGateway.remove(downloadIdToRemove)
        }
        val existingInfo = modelManager.getModelInfo(language)
        val hasValidInstalled = existingInfo.isInstalled && existingInfo.isValid
        recordStore.saveRecord(
            record.copy(
                downloadId = -1L,
                status = if (hasValidInstalled) PersistedDownloadStatus.INSTALLED else PersistedDownloadStatus.FAILED,
                isInstalled = hasValidInstalled,
                lastErrorCode = code,
                lastErrorMessage = message
            )
        )
        updateState(language, ModelDownloadState.Error(code, message, canRetry = true))
    }

    private fun validateDownloadSource(language: SpeechLanguage, url: String): String? {
        if (!url.startsWith("https://", ignoreCase = true)) {
            return "فقط دانلود از آدرس‌های امن HTTPS مجاز است."
        }
        val allowedUrl = if (language == SpeechLanguage.FA && FaModelChoice.full) FaModelChoice.URL else ALLOWED_URLS[language]
        if (urlOverrideForTest == null && url != allowedUrl) {
            return "آدرس منبع دانلود با لینک رسمی مدل ${language.recommendedModelName} مطابقت ندارد."
        }
        val allowedModel = if (language == SpeechLanguage.FA && FaModelChoice.full) FaModelChoice.NAME else ALLOWED_MODEL_IDS[language]
        if (language.recommendedModelName != allowedModel) {
            return "شناسه مدل نامعتبر است."
        }
        return null
    }

    private fun computeRealBytesPerSecond(language: SpeechLanguage, downloadedBytes: Long): Long? {
        val now = clockMs()
        val prev = speedSamples[language]
        speedSamples[language] = SpeedSample(downloadedBytes, now)
        if (prev == null) return null
        val deltaTimeMs = now - prev.timestampMs
        val deltaBytes = downloadedBytes - prev.bytes
        if (deltaTimeMs < MIN_SPEED_WINDOW_MS || deltaBytes <= 0L) return null
        return (deltaBytes * 1000L) / deltaTimeMs
    }

    private fun computeFileSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { fis ->
            val buffer = ByteArray(16 * 1024)
            while (true) {
                val read = fis.read(buffer)
                if (read == -1) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun mapPausedReason(reasonCode: Int): String = when (reasonCode) {
        DownloadManager.PAUSED_WAITING_FOR_NETWORK -> "متوقف‌شده: در انتظار اتصال اینترنت."
        DownloadManager.PAUSED_QUEUED_FOR_WIFI -> "متوقف‌شده: در انتظار اتصال Wi-Fi."
        DownloadManager.PAUSED_WAITING_TO_RETRY -> "متوقف‌شده: در انتظار تلاش مجدد سیستم‌عامل."
        else -> "دانلود موقتاً توسط سیستم‌عامل متوقف شده است."
    }

    private fun mapFailureReason(reasonCode: Int): Pair<String, String> = when (reasonCode) {
        DownloadManager.ERROR_INSUFFICIENT_SPACE ->
            "INSUFFICIENT_STORAGE" to "فضای ذخیره‌سازی برای تکمیل دانلود کافی نیست."
        DownloadManager.ERROR_HTTP_DATA_ERROR ->
            "HTTP_DATA_ERROR" to "خطا در دریافت داده از سرور. دوباره تلاش کنید."
        DownloadManager.ERROR_CANNOT_RESUME ->
            "CANNOT_RESUME" to "ادامه دانلود ممکن نیست. لطفاً دانلود را دوباره شروع کنید."
        DownloadManager.ERROR_TOO_MANY_REDIRECTS ->
            "TOO_MANY_REDIRECTS" to "تعداد تغییر مسیرهای سرور بیش از حد مجاز بود."
        DownloadManager.ERROR_UNHANDLED_HTTP_CODE ->
            "HTTP_ERROR" to "پاسخ نامعتبر از سرور دریافت شد."
        DownloadManager.ERROR_FILE_ERROR ->
            "FILE_ERROR" to "خطا در نوشتن فایل در حافظه اختصاصی برنامه."
        DownloadManager.ERROR_DEVICE_NOT_FOUND ->
            "EXTERNAL_STORAGE_UNAVAILABLE" to "حافظه اختصاصی دانلود در دسترس نیست."
        else -> "DOWNLOAD_FAILED" to "دانلود مدل ناموفق بود (کد $reasonCode). دوباره تلاش کنید."
    }

    fun destinationSubPath(language: SpeechLanguage): String =
        "$EXTERNAL_SUBDIR_NAME/${language.recommendedModelName}.zip"

    private fun internalTempZipFile(language: SpeechLanguage): File =
        File(internalDownloadsDir, "${language.code}_model.zip.part")

    private fun cleanupInternalTempFile(language: SpeechLanguage) {
        val file = internalTempZipFile(language)
        if (file.exists()) {
            file.delete()
        }
    }

    private fun updateState(language: SpeechLanguage, state: ModelDownloadState) {
        _downloadStates.update { current ->
            current + (language to state)
        }
    }

    /**
     * Retained so external callers inspecting progress on demand can check whether an install job runs.
     */
    fun triggerRecoveryInBackground(onInstallSucceeded: (VoskModelInfo) -> Unit = {}) {
        scope.launch {
            recoverPersistedDownloads(onInstallSucceeded)
        }
    }

    companion object {
        const val INTERNAL_DOWNLOADS_DIR_NAME = "vosk_downloads"
        const val EXTERNAL_SUBDIR_NAME = "mersana_vosk"
        const val STORAGE_MULTIPLIER = 3L
        private const val MIN_SPEED_WINDOW_MS = 250L

        private val ALLOWED_URLS = mapOf(
            SpeechLanguage.FA to "https://huggingface.co/localstack/vosk-models/resolve/main/vosk-model-small-fa-0.42.zip",
            SpeechLanguage.EN to "https://huggingface.co/rhasspy/vosk-models/resolve/main/en/vosk-model-small-en-us-0.15.zip"
        )

        private val ALLOWED_MODEL_IDS = mapOf(
            SpeechLanguage.FA to "vosk-model-small-fa-0.42",
            SpeechLanguage.EN to "vosk-model-small-en-us-0.15"
        )
    }
}
