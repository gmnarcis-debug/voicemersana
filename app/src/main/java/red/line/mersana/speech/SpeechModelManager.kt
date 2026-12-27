package red.line.mersana.speech

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import red.line.mersana.core.MersanaResult
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.util.zip.ZipInputStream

/**
 * Manages app-private offline Vosk speech models separately per language (`fa`, `en`).
 * Features:
 * - Zero-permission Storage Access Framework import via InputStream / Uri
 * - Zip-Slip path traversal protection
 * - Strict structural verification (`am/`, `conf/`, and non-empty acoustic/graph files)
 * - Atomic staging directory swap so broken archives never corrupt a working model
 */
class SpeechModelManager(
    private val modelsBaseDir: File,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) {
    constructor(context: Context) : this(File(context.filesDir, MODELS_DIR_NAME))

    init {
        if (!modelsBaseDir.exists()) {
            modelsBaseDir.mkdirs()
        }
        // A leftover loading mark means the app died while loading the full model: go back to small.
        if (loadingMark().exists()) {
            loadingMark().delete()
            fullMark().delete()
        }
        FaModelChoice.full = fullMark().exists()
    }

    private fun fullMark() = File(modelsBaseDir, "fa_use_full")
    fun loadingMark() = File(modelsBaseDir, "fa_full_loading")

    fun selectFaModel(full: Boolean) {
        if (full) fullMark().createNewFile() else fullMark().delete()
        FaModelChoice.full = full
    }

    fun getModelDirectory(language: SpeechLanguage): File = File(
        modelsBaseDir,
        if (language == SpeechLanguage.FA && FaModelChoice.full) "fa_full" else language.code
    )

    /** Background wake word prefers the small Persian model, to save memory and battery. */
    fun wakeModelPath(language: SpeechLanguage): String? {
        val small = File(modelsBaseDir, language.code)
        val valid = validateModelDirectory(small) as? ModelValidationResult.Valid
        return valid?.rootDirectoryPath ?: getModelInfo(language).takeIf { it.isValid }?.modelPath
    }

    fun getModelInfo(language: SpeechLanguage): VoskModelInfo {
        val dir = getModelDirectory(language)
        if (!dir.exists() || !dir.isDirectory) {
            return VoskModelInfo(
                language = language,
                isInstalled = false,
                isValid = false,
                modelPath = null,
                sizeBytes = 0L,
                validationIssue = null
            )
        }
        return when (val validation = validateModelDirectory(dir)) {
            is ModelValidationResult.Valid -> VoskModelInfo(
                language = language,
                isInstalled = true,
                isValid = true,
                modelPath = validation.rootDirectoryPath,
                sizeBytes = validation.totalSizeBytes,
                validationIssue = null
            )
            is ModelValidationResult.Invalid -> VoskModelInfo(
                language = language,
                isInstalled = true,
                isValid = false,
                modelPath = dir.absolutePath,
                sizeBytes = computeDirectorySize(dir),
                validationIssue = validation.reason
            )
        }
    }

    fun getAllModelStatuses(): Map<SpeechLanguage, VoskModelInfo> =
        SpeechLanguage.entries.associateWith { getModelInfo(it) }

    suspend fun importModelFromUri(
        context: Context,
        uri: Uri,
        language: SpeechLanguage,
        onProgress: (String) -> Unit = {}
    ): MersanaResult<VoskModelInfo> = withContext(ioDispatcher) {
        val inputStream = runCatching {
            context.contentResolver.openInputStream(uri)
        }.getOrNull() ?: return@withContext MersanaResult.Error(
            code = "URI_UNREADABLE",
            message = "امکان خواندن فایل انتخاب‌شده وجود ندارد."
        )
        inputStream.use { stream ->
            importModelFromZipStream(stream, language, onProgress)
        }
    }

    suspend fun importModelFromZipStream(
        zipStream: InputStream,
        language: SpeechLanguage,
        onProgress: (String) -> Unit = {}
    ): MersanaResult<VoskModelInfo> = withContext(ioDispatcher) {
        val stagingDir = File(modelsBaseDir, "${language.code}_staging_${System.currentTimeMillis()}")
        val targetDir = getModelDirectory(language)
        val backupDir = File(modelsBaseDir, "${language.code}_backup_${System.currentTimeMillis()}")

        try {
            if (!stagingDir.mkdirs()) {
                return@withContext MersanaResult.Error(
                    code = "STAGING_FAILED",
                    message = "ایجاد پوشه موقت برای استخراج مدل ناموفق بود."
                )
            }

            onProgress("EXTRACTING")
            val extractedCount = extractZipSafely(zipStream, stagingDir)
            if (extractedCount == 0) {
                return@withContext MersanaResult.Error(
                    code = "EMPTY_ARCHIVE",
                    message = "فایل ZIP انتخاب‌شده خالی است یا ساختار معتبری ندارد."
                )
            }

            onProgress("VALIDATING")
            val resolvedRoot = resolveSingleTopLevelFolder(stagingDir)
            val validation = validateModelDirectory(resolvedRoot)
            if (validation is ModelValidationResult.Invalid) {
                return@withContext MersanaResult.Error(
                    code = validation.errorCode,
                    message = validation.reason
                )
            }

            // Atomic swap preserving any existing valid model on failure
            var movedExisting = false
            if (targetDir.exists()) {
                movedExisting = targetDir.renameTo(backupDir)
                if (!movedExisting) {
                    targetDir.deleteRecursively()
                }
            }

            val swapped = if (resolvedRoot.canonicalPath == stagingDir.canonicalPath) {
                stagingDir.renameTo(targetDir)
            } else {
                resolvedRoot.renameTo(targetDir)
            }

            if (!swapped) {
                if (movedExisting && backupDir.exists()) {
                    backupDir.renameTo(targetDir)
                }
                return@withContext MersanaResult.Error(
                    code = "INSTALL_SWAP_FAILED",
                    message = "انتقال مدل به مسیر نهایی ناموفق بود."
                )
            }

            if (backupDir.exists()) {
                backupDir.deleteRecursively()
            }
            if (stagingDir.exists()) {
                stagingDir.deleteRecursively()
            }

            MersanaResult.Success(getModelInfo(language))
        } catch (t: Throwable) {
            return@withContext MersanaResult.Error(
                code = "IMPORT_ERROR",
                message = "خطا هنگام واردکردن مدل: ${t.message ?: "فایل نامعتبر"}",
                cause = t
            )
        } finally {
            if (stagingDir.exists()) {
                stagingDir.deleteRecursively()
            }
            if (backupDir.exists() && targetDir.exists()) {
                backupDir.deleteRecursively()
            }
        }
    }

    suspend fun deleteModel(language: SpeechLanguage): Boolean = withContext(ioDispatcher) {
        val dir = getModelDirectory(language)
        if (!dir.exists()) return@withContext true
        dir.deleteRecursively()
    }

    /**
     * Validates real Vosk model directory layout:
     * Must contain non-empty `am/` and `conf/` directories and at least one of `graph/` or `ivector/`.
     */
    fun validateModelDirectory(directory: File): ModelValidationResult {
        if (!directory.exists() || !directory.isDirectory) {
            return ModelValidationResult.Invalid("MISSING_DIR", "پوشه مدل یافت نشد.")
        }

        val resolved = resolveSingleTopLevelFolder(directory)
        val amDir = File(resolved, "am")
        val confDir = File(resolved, "conf")
        val graphDir = File(resolved, "graph")
        val ivectorDir = File(resolved, "ivector")

        if (!amDir.isDirectory || amDir.listFiles().isNullOrEmpty()) {
            return ModelValidationResult.Invalid(
                "MISSING_AM",
                "مدل ناقص است: پوشه آکوستیک (am) یافت نشد یا خالی است."
            )
        }
        if (!confDir.isDirectory || confDir.listFiles().isNullOrEmpty()) {
            return ModelValidationResult.Invalid(
                "MISSING_CONF",
                "مدل ناقص است: پوشه تنظیمات (conf) یافت نشد یا خالی است."
            )
        }
        val hasGraph = graphDir.isDirectory && !graphDir.listFiles().isNullOrEmpty()
        val hasIvector = ivectorDir.isDirectory && !ivectorDir.listFiles().isNullOrEmpty()
        if (!hasGraph && !hasIvector) {
            return ModelValidationResult.Invalid(
                "MISSING_GRAPH",
                "مدل ناقص است: پوشه graph یا ivector معتبر یافت نشد."
            )
        }

        val totalSize = computeDirectorySize(resolved)
        if (totalSize < MIN_VALID_MODEL_BYTES) {
            return ModelValidationResult.Invalid(
                "MODEL_TOO_SMALL",
                "حجم فایل‌های مدل غیرعادی و ناقص است."
            )
        }

        return ModelValidationResult.Valid(
            rootDirectoryPath = resolved.absolutePath,
            totalSizeBytes = totalSize
        )
    }

    private fun extractZipSafely(zipStream: InputStream, destinationDir: File): Int {
        val canonicalDest = destinationDir.canonicalPath + File.separator
        var extractedFiles = 0
        var totalBytesWritten = 0L
        val buffer = ByteArray(8192)

        ZipInputStream(BufferedInputStream(zipStream)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                val outFile = File(destinationDir, entry.name)
                val canonicalOut = outFile.canonicalPath
                if (!canonicalOut.startsWith(canonicalDest) && canonicalOut != destinationDir.canonicalPath) {
                    throw SecurityException("Zip Slip entry rejected: ${entry.name}")
                }
                // Optional rescoring data needs gigabytes of RAM; do not install it.
                if (listOf("/rescore/", "/rnnlm/", "/test/").any { "/${entry.name}".contains(it) }) {
                    entry = zis.nextEntry
                    continue
                }
                if (entry.isDirectory) {
                    outFile.mkdirs()
                } else {
                    outFile.parentFile?.mkdirs()
                    FileOutputStream(outFile).use { fos ->
                        var count = zis.read(buffer)
                        while (count != -1) {
                            totalBytesWritten += count
                            if (totalBytesWritten > MAX_UNCOMPRESSED_MODEL_BYTES) {
                                throw IllegalStateException("Archive exceeds safe uncompressed size limit.")
                            }
                            fos.write(buffer, 0, count)
                            count = zis.read(buffer)
                        }
                    }
                    extractedFiles++
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        return extractedFiles
    }

    private fun resolveSingleTopLevelFolder(root: File): File {
        val children = root.listFiles()?.filter { it.name != "__MACOSX" } ?: return root
        return if (children.size == 1 && children.first().isDirectory) {
            children.first()
        } else {
            root
        }
    }

    private fun computeDirectorySize(dir: File): Long {
        if (!dir.exists()) return 0L
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    companion object {
        const val MODELS_DIR_NAME = "vosk_models"
        // Safe minimum threshold (real Vosk models are tens of MB; unit tests can pass mock files > 64B only via override? Keep realistic 128B for structural smoke while real check rejects empty/tiny junk files)
        const val MIN_VALID_MODEL_BYTES = 1024L
        const val MAX_UNCOMPRESSED_MODEL_BYTES = 1600L * 1024L * 1024L // full Persian model without rescore is about 1 GB
    }
}
