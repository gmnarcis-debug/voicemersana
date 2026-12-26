package red.line.mersana.speech

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.os.StatFs
import java.io.File
import java.io.FileInputStream
import java.io.InputStream

/**
 * Production [SystemDownloadGateway] backed by Android's system [DownloadManager].
 *
 * Security & privacy properties:
 * - Saves files strictly inside `getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)` (never public Downloads).
 * - Requires zero broad storage permissions across Android 8–16+.
 * - Follows Hugging Face HTTPS redirects natively via the OS download service.
 * - Survives Activity closure, navigation, and app process death.
 */
class AndroidDownloadManagerGateway(
    context: Context
) : SystemDownloadGateway {

    private val appContext = context.applicationContext
    private val downloadManager: DownloadManager =
        appContext.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager

    override fun isExternalAppDownloadsAvailable(): Boolean {
        val state = runCatching { Environment.getExternalStorageState() }.getOrNull()
        val dir = runCatching { appContext.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) }.getOrNull()
        return state == Environment.MEDIA_MOUNTED && dir != null
    }

    override fun getExternalDownloadFile(subPath: String): File? {
        val baseDir = appContext.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: return null
        val target = File(baseDir, subPath)
        val canonicalBase = baseDir.canonicalPath + File.separator
        val canonicalTarget = target.canonicalPath
        if (!canonicalTarget.startsWith(canonicalBase)) {
            return null
        }
        return target
    }

    override fun getAvailableBytes(): Long {
        val externalDir = appContext.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: return 0L
        return runCatching {
            StatFs(externalDir.absolutePath).availableBytes
        }.getOrDefault(0L)
    }

    override fun enqueue(request: SystemDownloadRequest): Long {
        val uri = Uri.parse(request.url)
        require(uri.scheme.equals("https", ignoreCase = true)) {
            "Only HTTPS URLs are permitted for Vosk model downloads."
        }

        val destination = getExternalDownloadFile(request.destinationSubPath)
            ?: throw IllegalStateException("App-private external downloads directory is unavailable.")

        destination.parentFile?.mkdirs()
        if (destination.exists()) {
            destination.delete()
        }

        val dmRequest = DownloadManager.Request(uri).apply {
            setTitle(request.title)
            setDescription(request.description)
            setMimeType(request.mimeType)
            setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
            setAllowedOverMetered(true)
            setAllowedOverRoaming(true)
            setDestinationInExternalFilesDir(
                appContext,
                Environment.DIRECTORY_DOWNLOADS,
                request.destinationSubPath
            )
        }
        return downloadManager.enqueue(dmRequest)
    }

    override fun query(downloadId: Long): SystemDownloadSnapshot? {
        if (downloadId <= 0L) return null
        val dmQuery = DownloadManager.Query().setFilterById(downloadId)
        val cursor = runCatching { downloadManager.query(dmQuery) }.getOrNull() ?: return null
        cursor.use { c ->
            if (!c.moveToFirst()) return null
            val statusIdx = c.getColumnIndex(DownloadManager.COLUMN_STATUS)
            val downloadedIdx = c.getColumnIndex(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
            val totalIdx = c.getColumnIndex(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
            val reasonIdx = c.getColumnIndex(DownloadManager.COLUMN_REASON)
            val localUriIdx = c.getColumnIndex(DownloadManager.COLUMN_LOCAL_URI)
            val titleIdx = c.getColumnIndex(DownloadManager.COLUMN_TITLE)

            val rawStatus = if (statusIdx >= 0) c.getInt(statusIdx) else DownloadManager.STATUS_FAILED
            val mappedStatus = when (rawStatus) {
                DownloadManager.STATUS_PENDING -> SystemDownloadStatus.PENDING
                DownloadManager.STATUS_RUNNING -> SystemDownloadStatus.RUNNING
                DownloadManager.STATUS_PAUSED -> SystemDownloadStatus.PAUSED
                DownloadManager.STATUS_SUCCESSFUL -> SystemDownloadStatus.SUCCESSFUL
                else -> SystemDownloadStatus.FAILED
            }

            return SystemDownloadSnapshot(
                downloadId = downloadId,
                status = mappedStatus,
                bytesDownloaded = if (downloadedIdx >= 0) c.getLong(downloadedIdx).coerceAtLeast(0L) else 0L,
                totalBytes = if (totalIdx >= 0) c.getLong(totalIdx) else -1L,
                reasonCode = if (reasonIdx >= 0) c.getInt(reasonIdx) else 0,
                localUri = if (localUriIdx >= 0) c.getString(localUriIdx) else null,
                title = if (titleIdx >= 0) c.getString(titleIdx) else null
            )
        }
    }

    override fun remove(downloadId: Long): Int {
        if (downloadId <= 0L) return 0
        return runCatching { downloadManager.remove(downloadId) }.getOrDefault(0)
    }

    override fun openDownloadedInputStream(
        snapshot: SystemDownloadSnapshot,
        expectedFile: File?
    ): InputStream? {
        if (expectedFile != null && expectedFile.exists() && expectedFile.isFile && expectedFile.canRead()) {
            return FileInputStream(expectedFile)
        }
        runCatching {
            val pfd: ParcelFileDescriptor? = downloadManager.openDownloadedFile(snapshot.downloadId)
            if (pfd != null) {
                return ParcelFileDescriptor.AutoCloseInputStream(pfd)
            }
        }
        val uriString = snapshot.localUri
        if (!uriString.isNullOrBlank()) {
            return runCatching {
                appContext.contentResolver.openInputStream(Uri.parse(uriString))
            }.getOrNull()
        }
        return null
    }
}
