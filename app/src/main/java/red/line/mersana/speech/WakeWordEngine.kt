package red.line.mersana.speech

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import red.line.mersana.core.AppConfig
import red.line.mersana.core.MersanaResult

sealed class WakeWordState {
    data object DeferredStageOne : WakeWordState()
    data object Armed : WakeWordState()
    data object Detected : WakeWordState()
    data object Stopped : WakeWordState()
}

/**
 * Contract for future offline Wake Word detection targeting "مرسانا".
 */
interface WakeWordEngine {
    val wakeWord: String
    val isReady: Boolean
    val state: StateFlow<WakeWordState>

    suspend fun start(): MersanaResult<Unit>
    fun stop()
}

class PlannedWakeWordContract : WakeWordEngine {
    override val wakeWord: String = AppConfig.WAKE_WORD_FA
    override val isReady: Boolean = false

    private val _state = MutableStateFlow<WakeWordState>(WakeWordState.DeferredStageOne)
    override val state: StateFlow<WakeWordState> = _state.asStateFlow()

    override suspend fun start(): MersanaResult<Unit> {
        return MersanaResult.Deferred(
            featureName = "Wake Word ($wakeWord)",
            reason = "تشخیص کلمه بیدارباش «$wakeWord» در مراحل بعدی فعال می‌شود."
        )
    }

    override fun stop() {
        _state.value = WakeWordState.Stopped
    }
}
