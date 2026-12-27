package red.line.mersana.speech

import android.content.Context
import android.speech.tts.TextToSpeech
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import red.line.mersana.commands.CommandLanguage
import red.line.mersana.core.MersanaResult
import java.util.Locale

/** Speaks only with a voice that works without network; otherwise stays silent. */
class AndroidOfflineTts(private val context: Context) : TextToSpeechEngine {
    private val _availability = MutableStateFlow(TtsAvailability.NOT_INITIALIZED)
    override val availability: StateFlow<TtsAvailability> = _availability.asStateFlow()
    override val isOfflineVerified: Boolean
        get() = _availability.value == TtsAvailability.OFFLINE_VOICE_VERIFIED

    private var tts: TextToSpeech? = null
    private var ready = false
    private var pending: Pair<String, CommandLanguage>? = null

    private fun ensure() {
        if (tts != null) return
        tts = TextToSpeech(context) { status ->
            ready = status == TextToSpeech.SUCCESS
            if (!ready) _availability.value = TtsAvailability.ENGINE_UNAVAILABLE
            pending?.let { if (ready) say(it.first, it.second) }
            pending = null
        }
    }

    private fun say(text: String, language: CommandLanguage): Boolean {
        val engine = tts ?: return false
        val code = language.code
        val voice = runCatching { engine.voices }.getOrNull()?.firstOrNull {
            it.locale.language == Locale(code).language && !it.isNetworkConnectionRequired &&
                TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features
        }
        if (voice == null) {
            _availability.value = TtsAvailability.ONLINE_ONLY_UNSUPPORTED
            return false
        }
        engine.voice = voice
        _availability.value = TtsAvailability.OFFLINE_VOICE_VERIFIED
        return engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "mersana") == TextToSpeech.SUCCESS
    }

    override suspend fun verifyOfflineVoice(language: CommandLanguage): MersanaResult<TtsAvailability> {
        ensure()
        return MersanaResult.Success(_availability.value)
    }

    override suspend fun speak(text: String, language: CommandLanguage): MersanaResult<Unit> {
        ensure()
        if (!ready) {
            pending = text to language
            return MersanaResult.Success(Unit)
        }
        return if (say(text, language)) MersanaResult.Success(Unit)
        else MersanaResult.Error("NO_OFFLINE_VOICE", "صدای آفلاین برای این زبان نصب نیست.")
    }

    override fun stop() {
        tts?.stop()
    }
}
