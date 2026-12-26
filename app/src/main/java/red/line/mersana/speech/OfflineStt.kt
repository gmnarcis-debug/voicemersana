package red.line.mersana.speech

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import red.line.mersana.commands.CommandLanguage
import red.line.mersana.core.MersanaResult

/**
 * Legacy Stage 1 compatibility enum kept intact for VoiceController consumers.
 */
sealed class SttEngineState {
    data object NotInstalled : SttEngineState()
    data object Idle : SttEngineState()
    data object Listening : SttEngineState()
    data class Error(val message: String) : SttEngineState()
}

/**
 * Unified, swappable contract for offline Speech-to-Text engines (currently Vosk Android).
 * Allows replacing the underlying engine in future stages without touching UI or CommandParser.
 */
interface SpeechRecognitionEngine {
    val engineId: String
    val isModelAvailable: Boolean
    val state: StateFlow<SttEngineState>

    val recognitionState: StateFlow<SpeechRecognitionState>
    val activeLanguage: StateFlow<SpeechLanguage>
    val modelStatuses: StateFlow<Map<SpeechLanguage, VoskModelInfo>>
    val diagnostics: StateFlow<SpeechDiagnostics>

    suspend fun initialize(language: CommandLanguage): MersanaResult<Unit>
    suspend fun setLanguage(language: SpeechLanguage): MersanaResult<Unit>
    suspend fun startListening(): MersanaResult<Unit>
    suspend fun stopAndFinalize(): MersanaResult<SpeechResult>
    fun stop()
    fun release()
    fun refreshModels()
}

/**
 * Safe parser for Vosk JSON recognition strings (`{"text": "..."}` / `{"partial": "..."}`).
 */
object VoskJsonParser {
    fun extractFinalText(json: String?): String {
        if (json.isNullOrBlank()) return ""
        return runCatching {
            JSONObject(json).optString("text", "").trim()
        }.getOrDefault("")
    }

    fun extractPartialText(json: String?): String {
        if (json.isNullOrBlank()) return ""
        return runCatching {
            JSONObject(json).optString("partial", "").trim()
        }.getOrDefault("")
    }
}

/**
 * Stage 1 placeholder contract retained solely for unit tests isolating VoiceController.
 */
class PlannedOfflineSttContract : SpeechRecognitionEngine {
    override val engineId: String = "vosk_offline_planned"
    override val isModelAvailable: Boolean = false

    private val _state = MutableStateFlow<SttEngineState>(SttEngineState.NotInstalled)
    override val state: StateFlow<SttEngineState> = _state.asStateFlow()

    private val _recognitionState = MutableStateFlow<SpeechRecognitionState>(
        SpeechRecognitionState.ModelMissing(SpeechLanguage.FA, "موتور تشخیص گفتار هنوز نصب نشده است.")
    )
    override val recognitionState: StateFlow<SpeechRecognitionState> = _recognitionState.asStateFlow()

    private val _activeLanguage = MutableStateFlow(SpeechLanguage.FA)
    override val activeLanguage: StateFlow<SpeechLanguage> = _activeLanguage.asStateFlow()

    private val _modelStatuses = MutableStateFlow(
        SpeechLanguage.entries.associateWith {
            VoskModelInfo(it, isInstalled = false, isValid = false)
        }
    )
    override val modelStatuses: StateFlow<Map<SpeechLanguage, VoskModelInfo>> = _modelStatuses.asStateFlow()

    private val _diagnostics = MutableStateFlow(SpeechDiagnostics())
    override val diagnostics: StateFlow<SpeechDiagnostics> = _diagnostics.asStateFlow()

    override suspend fun initialize(language: CommandLanguage): MersanaResult<Unit> =
        MersanaResult.Deferred("Offline STT (${language.code})", "در مراحل بعدی فعال می‌شود.")

    override suspend fun setLanguage(language: SpeechLanguage): MersanaResult<Unit> {
        _activeLanguage.value = language
        return MersanaResult.Deferred("Offline STT (${language.code})", "در مراحل بعدی فعال می‌شود.")
    }

    override suspend fun startListening(): MersanaResult<Unit> =
        MersanaResult.Deferred("Offline STT", "شنود صوتی در این نمونه غیرفعال است.")

    override suspend fun stopAndFinalize(): MersanaResult<SpeechResult> =
        MersanaResult.Deferred("Offline STT", "شنود صوتی در این نمونه غیرفعال است.")

    override fun stop() {
        _state.value = SttEngineState.NotInstalled
    }

    override fun release() {
        stop()
    }

    override fun refreshModels() = Unit
}
