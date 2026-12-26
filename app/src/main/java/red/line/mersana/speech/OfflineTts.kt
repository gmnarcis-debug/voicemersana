package red.line.mersana.speech

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import red.line.mersana.commands.CommandLanguage
import red.line.mersana.core.MersanaResult

enum class TtsAvailability {
    NOT_INITIALIZED,
    OFFLINE_VOICE_VERIFIED,
    ONLINE_ONLY_UNSUPPORTED,
    ENGINE_UNAVAILABLE
}

/**
 * Contract for future strictly offline Text-to-Speech engines.
 * NOTE: Android's default TextToSpeech engine is NOT guaranteed to be offline;
 * future stages must explicitly verify local offline voice data before speaking.
 */
interface TextToSpeechEngine {
    val isOfflineVerified: Boolean
    val availability: StateFlow<TtsAvailability>

    suspend fun verifyOfflineVoice(language: CommandLanguage): MersanaResult<TtsAvailability>
    suspend fun speak(text: String, language: CommandLanguage): MersanaResult<Unit>
    fun stop()
}

class PlannedOfflineTtsContract : TextToSpeechEngine {
    override val isOfflineVerified: Boolean = false

    private val _availability = MutableStateFlow(TtsAvailability.NOT_INITIALIZED)
    override val availability: StateFlow<TtsAvailability> = _availability.asStateFlow()

    override suspend fun verifyOfflineVoice(language: CommandLanguage): MersanaResult<TtsAvailability> {
        return MersanaResult.Deferred(
            featureName = "Offline TTS (${language.code})",
            reason = "بررسی داده صوتی آفلاین در مراحل بعدی پیاده‌سازی می‌شود."
        )
    }

    override suspend fun speak(text: String, language: CommandLanguage): MersanaResult<Unit> {
        return MersanaResult.Deferred(
            featureName = "Offline TTS",
            reason = "پاسخ صوتی آفلاین در مرحله اول غیرفعال است."
        )
    }

    override fun stop() {
        _availability.value = TtsAvailability.NOT_INITIALIZED
    }
}
