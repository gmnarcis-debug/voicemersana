package red.line.mersana.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import red.line.mersana.speech.SpeechRecognitionEngine
import red.line.mersana.speech.TextToSpeechEngine
import red.line.mersana.speech.WakeWordEngine

/**
 * Honest operational state of the Mersana voice controller in Stage 1.
 */
enum class AssistantState {
    IDLE,
    SERVICE_INFRASTRUCTURE_ACTIVE,
    EMERGENCY_STOPPED,
    ENGINE_DEFERRED
}

data class VoiceEngineStatus(
    val assistantState: AssistantState = AssistantState.IDLE,
    val sttReady: Boolean = false,
    val wakeWordReady: Boolean = false,
    val offlineTtsReady: Boolean = false,
    val activeWakeWord: String = AppConfig.WAKE_WORD_FA,
    val statusNote: String = ""
)

/**
 * High-level orchestration contract between foreground service, speech engines,
 * command pipeline, and UI state.
 */
interface VoiceController {
    val status: StateFlow<VoiceEngineStatus>

    fun onServiceStarted()
    fun onServiceStopped()
    fun emergencyStop()
    fun refreshEngineReadiness()
}

class DefaultVoiceController(
    private val sttEngine: SpeechRecognitionEngine,
    private val wakeWordEngine: WakeWordEngine,
    private val ttsEngine: TextToSpeechEngine
) : VoiceController {

    private val _status = MutableStateFlow(
        VoiceEngineStatus(
            assistantState = AssistantState.IDLE,
            sttReady = sttEngine.isModelAvailable,
            wakeWordReady = wakeWordEngine.isReady,
            offlineTtsReady = ttsEngine.isOfflineVerified,
            activeWakeWord = wakeWordEngine.wakeWord
        )
    )
    override val status: StateFlow<VoiceEngineStatus> = _status.asStateFlow()

    override fun onServiceStarted() {
        _status.value = _status.value.copy(
            assistantState = AssistantState.SERVICE_INFRASTRUCTURE_ACTIVE,
            sttReady = sttEngine.isModelAvailable,
            wakeWordReady = wakeWordEngine.isReady,
            offlineTtsReady = ttsEngine.isOfflineVerified,
            statusNote = "STAGE_1_SERVICE_ONLY"
        )
    }

    override fun onServiceStopped() {
        sttEngine.stop()
        wakeWordEngine.stop()
        ttsEngine.stop()
        _status.value = _status.value.copy(
            assistantState = AssistantState.IDLE,
            statusNote = "STOPPED"
        )
    }

    override fun emergencyStop() {
        sttEngine.stop()
        wakeWordEngine.stop()
        ttsEngine.stop()
        _status.value = _status.value.copy(
            assistantState = AssistantState.EMERGENCY_STOPPED,
            statusNote = "EMERGENCY_STOPPED"
        )
    }

    override fun refreshEngineReadiness() {
        _status.value = _status.value.copy(
            sttReady = sttEngine.isModelAvailable,
            wakeWordReady = wakeWordEngine.isReady,
            offlineTtsReady = ttsEngine.isOfflineVerified
        )
    }
}
