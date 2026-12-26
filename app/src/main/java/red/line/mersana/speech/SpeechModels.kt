package red.line.mersana.speech

/**
 * Structured output of an offline speech recognition utterance.
 */
data class SpeechResult(
    val text: String,
    val language: SpeechLanguage,
    val processingTimeMs: Long,
    val isFinal: Boolean = true,
    val rawJson: String = "",
    val timestampMillis: Long = System.currentTimeMillis()
)

/**
 * Clear lifecycle states for offline speech recognition UI and controller.
 */
sealed class SpeechRecognitionState {
    data object Idle : SpeechRecognitionState()
    data class LoadingModel(val language: SpeechLanguage) : SpeechRecognitionState()
    data class Listening(
        val language: SpeechLanguage,
        val partialText: String = "",
        val rmsLevel: Float = 0f
    ) : SpeechRecognitionState()
    data class Processing(val language: SpeechLanguage) : SpeechRecognitionState()
    data class Result(val speechResult: SpeechResult) : SpeechRecognitionState()
    data class ModelMissing(val language: SpeechLanguage, val message: String) : SpeechRecognitionState()
    data class PermissionDenied(val message: String) : SpeechRecognitionState()
    data class Error(val code: String, val message: String) : SpeechRecognitionState()
}

/**
 * Local-only runtime diagnostics for verifying the microphone -> AudioRecord -> Vosk chain.
 * Never transmitted over any network.
 */
data class SpeechDiagnostics(
    val micPermissionGranted: Boolean = false,
    val audioRecordState: String = "IDLE",
    val audioSourceName: String = "NONE",
    val bufferSizeBytes: Int = 0,
    val modelLoadStatus: String = "NOT_LOADED",
    val activeModelPath: String = "",
    val activeLanguageCode: String = SpeechLanguage.FA.code,
    val hardwareSampleRateHz: Int = 0,
    val voskSampleRateHz: Int = 16000,
    val bytesReceivedFromMic: Long = 0L,
    val framesSentToVosk: Long = 0L,
    val bytesSentToVosk: Long = 0L,
    val lastRecognizerStatus: String = "IDLE",
    val lastError: String = "",
    val lastPartialText: String = "",
    val lastFinalText: String = ""
) {
    val isResamplingActive: Boolean
        get() = hardwareSampleRateHz > 0 && hardwareSampleRateHz != voskSampleRateHz
}

/**
 * Status of an imported offline Vosk model directory on app-private storage.
 */
data class VoskModelInfo(
    val language: SpeechLanguage,
    val isInstalled: Boolean,
    val isValid: Boolean,
    val modelPath: String? = null,
    val sizeBytes: Long = 0L,
    val validationIssue: String? = null
)

sealed class ModelValidationResult {
    data class Valid(val rootDirectoryPath: String, val totalSizeBytes: Long) : ModelValidationResult()
    data class Invalid(val errorCode: String, val reason: String) : ModelValidationResult()
}
