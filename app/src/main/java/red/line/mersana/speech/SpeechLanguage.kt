package red.line.mersana.speech

import red.line.mersana.commands.CommandLanguage

/**
 * Supported offline STT language profiles mapped to official Vosk small models.
 * Models are NOT bundled in the APK; users can download them on-demand inside the app
 * from Hugging Face OR import a local ZIP archive via the system file picker.
 */
enum class SpeechLanguage(
    val code: String,
    val displayNameFa: String,
    val displayNameEn: String,
    val modelTitleFa: String,
    val modelTitleEn: String,
    private val baseRecommendedModelName: String,
    private val baseApproxZipSizeMb: Int,
    private val baseExactZipSizeBytes: Long,
    private val baseApproxRamMb: Int,
    private val baseDownloadUrl: String,
    private val baseExpectedSha256: String,
    val sourceName: String = "Hugging Face",
    val sampleRateHz: Int = 16000
) {
    FA(
        code = "fa",
        displayNameFa = "فارسی",
        displayNameEn = "Persian (Farsi)",
        modelTitleFa = "مدل تشخیص گفتار فارسی",
        modelTitleEn = "Persian Speech Recognition Model",
        baseRecommendedModelName = "vosk-model-small-fa-0.42",
        baseApproxZipSizeMb = 53,
        baseExactZipSizeBytes = 53_431_220L,
        baseApproxRamMb = 300,
        baseDownloadUrl = "https://huggingface.co/localstack/vosk-models/resolve/main/vosk-model-small-fa-0.42.zip",
        baseExpectedSha256 = "977cb5faa538f3a835ccfd35f5f6d8284b5c450b89c700b9bd4736b66536ad46",
        sourceName = "Hugging Face",
        sampleRateHz = 16000
    ),
    EN(
        code = "en",
        displayNameFa = "انگلیسی",
        displayNameEn = "English (US)",
        modelTitleFa = "مدل تشخیص گفتار انگلیسی",
        modelTitleEn = "English Speech Recognition Model",
        baseRecommendedModelName = "vosk-model-small-en-us-0.15",
        baseApproxZipSizeMb = 40,
        baseExactZipSizeBytes = 41_205_931L,
        baseApproxRamMb = 300,
        baseDownloadUrl = "https://huggingface.co/rhasspy/vosk-models/resolve/main/en/vosk-model-small-en-us-0.15.zip",
        baseExpectedSha256 = "30f26242c4eb449f948e42cb302dd7a686cb29a3423a8367f99ff41780942498",
        sourceName = "Hugging Face",
        sampleRateHz = 16000
    );

    private val full: Boolean get() = code == "fa" && FaModelChoice.full
    val recommendedModelName: String get() = if (full) FaModelChoice.NAME else baseRecommendedModelName
    val approxZipSizeMb: Int get() = if (full) 1630 else baseApproxZipSizeMb
    /** 0 / empty for the full model: the publisher gives no exact size or hash. */
    val exactZipSizeBytes: Long get() = if (full) 0L else baseExactZipSizeBytes
    val expectedSha256: String get() = if (full) "" else baseExpectedSha256
    val approxRamMb: Int get() = if (full) 1500 else baseApproxRamMb
    val downloadUrl: String get() = if (full) FaModelChoice.URL else baseDownloadUrl

    fun toCommandLanguage(): CommandLanguage = when (this) {
        FA -> CommandLanguage.FA
        EN -> CommandLanguage.EN
    }

    companion object {
        fun fromCommandLanguage(language: CommandLanguage): SpeechLanguage = when (language) {
            CommandLanguage.FA -> FA
            CommandLanguage.EN -> EN
        }

        fun fromCode(code: String): SpeechLanguage =
            entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: FA
    }
}

/** Which Persian model is selected. Persisted as marker files by [SpeechModelManager]. */
object FaModelChoice {
    const val NAME = "vosk-model-fa-0.42"
    const val URL = "https://alphacephei.com/vosk/models/vosk-model-fa-0.42.zip"
    @Volatile var full = false
}
