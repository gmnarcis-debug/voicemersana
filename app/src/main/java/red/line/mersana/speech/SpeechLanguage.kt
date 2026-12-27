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
    val recommendedModelName: String,
    val approxZipSizeMb: Int,
    val exactZipSizeBytes: Long,
    val approxRamMb: Int,
    val downloadUrl: String,
    val expectedSha256: String,
    val sourceName: String = "Hugging Face",
    val sampleRateHz: Int = 16000
) {
    FA(
        code = "fa",
        displayNameFa = "فارسی",
        displayNameEn = "Persian (Farsi)",
        modelTitleFa = "مدل تشخیص گفتار فارسی",
        modelTitleEn = "Persian Speech Recognition Model",
        recommendedModelName = "vosk-model-small-fa-0.42",
        approxZipSizeMb = 53,
        exactZipSizeBytes = 53_431_220L,
        approxRamMb = 300,
        downloadUrl = "https://huggingface.co/localstack/vosk-models/resolve/main/vosk-model-small-fa-0.42.zip",
        expectedSha256 = "977cb5faa538f3a835ccfd35f5f6d8284b5c450b89c700b9bd4736b66536ad46",
        sourceName = "Hugging Face",
        sampleRateHz = 16000
    ),
    EN(
        code = "en",
        displayNameFa = "انگلیسی",
        displayNameEn = "English (US)",
        modelTitleFa = "مدل تشخیص گفتار انگلیسی",
        modelTitleEn = "English Speech Recognition Model",
        recommendedModelName = "vosk-model-small-en-us-0.15",
        approxZipSizeMb = 40,
        exactZipSizeBytes = 41_205_931L,
        approxRamMb = 300,
        downloadUrl = "https://huggingface.co/rhasspy/vosk-models/resolve/main/en/vosk-model-small-en-us-0.15.zip",
        expectedSha256 = "30f26242c4eb449f948e42cb302dd7a686cb29a3423a8367f99ff41780942498",
        sourceName = "Hugging Face",
        sampleRateHz = 16000
    );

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
