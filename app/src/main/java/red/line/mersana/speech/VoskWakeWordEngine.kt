package red.line.mersana.speech

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import red.line.mersana.core.AppConfig
import red.line.mersana.core.MersanaResult

/** Finds "مرسانا" in a transcript and returns the words spoken after it (null = not heard). */
object WakeWordMatcher {
    fun commandAfterWakeWord(text: String): String? {
        val tokens = text.replace('\u200C', ' ').replace('ي', 'ی').replace('ك', 'ک')
            .lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }
        var best: Pair<Int, Int>? = null // distance to end index
        for (i in tokens.indices) {
            for (len in 1..2) {
                if (i + len > tokens.size) continue
                val word = tokens.subList(i, i + len).joinToString("")
                val persian = word.startsWith("م")
                if (!persian && !word.startsWith("m")) continue
                val d = distance(word, if (persian) AppConfig.WAKE_WORD_FA else "mersana")
                // The small model may not know the name, so near matches are accepted.
                val ok = d <= 1 || (d == 2 && (word.startsWith("مرس") || word.startsWith("mer")))
                if (ok && (best == null || d < best.first)) best = d to (i + len)
            }
            if (best != null) break
        }
        return best?.let { tokens.drop(it.second).joinToString(" ") }
    }

    private fun distance(a: String, b: String): Int {
        var prev = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val cur = IntArray(b.length + 1)
            cur[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                cur[j] = minOf(cur[j - 1] + 1, prev[j] + 1, prev[j - 1] + cost)
            }
            prev = cur
        }
        return prev[b.length]
    }
}

/** Continuous offline listening: wake word, then one command. */
class VoskWakeWordEngine(
    private val modelManager: SpeechModelManager,
    private val recorderFactory: () -> AudioRecorder,
    private val language: () -> SpeechLanguage
) : WakeWordEngine {
    override val wakeWord: String = AppConfig.WAKE_WORD_FA
    override val isReady: Boolean get() = modelManager.getModelInfo(language()).isValid

    private val _state = MutableStateFlow<WakeWordState>(WakeWordState.Stopped)
    override val state: StateFlow<WakeWordState> = _state.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    @Volatile
    private var paused = false

    /** Releases the microphone (returns only once it is free) for the manual speech test. */
    suspend fun pause() {
        paused = true
        job?.cancelAndJoin()
    }

    suspend fun resume(restart: Boolean) {
        paused = false
        if (restart) start()
    }

    var onWake: () -> Unit = {}
    var onCommand: suspend (String, SpeechLanguage) -> Unit = { _, _ -> }
    var onProblem: (String) -> Unit = {}

    val isListening: Boolean get() = job?.isActive == true

    override suspend fun start(): MersanaResult<Unit> {
        if (paused || isListening) return MersanaResult.Success(Unit)
        val recorder = recorderFactory()
        if (!recorder.hasMicrophonePermission()) {
            return fail("PERMISSION_DENIED", "مجوز میکروفون داده نشده است. بعد از دادن مجوز، دوباره «شروع سرویس» را بزنید.")
        }
        val lang = language()
        val path = modelManager.getModelInfo(lang).takeIf { it.isValid }?.modelPath
            ?: return fail("MODEL_NOT_INSTALLED", "مدل گفتار ${lang.displayNameFa} نصب نیست. ابتدا آن را دانلود کنید.")
        val previous = job
        job = scope.launch {
            previous?.join()
            listen(recorder, path, lang)
        }
        return MersanaResult.Success(Unit)
    }

    private fun fail(code: String, message: String): MersanaResult<Unit> {
        onProblem(message)
        return MersanaResult.Error(code, message)
    }

    private suspend fun listen(recorder: AudioRecorder, path: String, lang: SpeechLanguage) {
        val backend = NativeVoskBackend()
        try {
            backend.loadModel(path, Pcm16MonoResampler.TARGET_SAMPLE_RATE_HZ.toFloat())
            val buffer = ByteArray(AndroidAudioRecorder.DEFAULT_CHUNK_BYTES)
            var awaitUntil = 0L
            val segment = java.io.ByteArrayOutputStream()
            var micProblemReported = false
            while (currentCoroutineContext().isActive) {
                // The mic can be taken away (phone call, another recorder): keep retrying.
                if (!recorder.isRecording) {
                    val started = recorder.startRecording()
                    if (started is MersanaResult.Error) {
                        if (!micProblemReported) onProblem(started.message)
                        micProblemReported = true
                        _state.value = WakeWordState.Stopped
                        delay(3_000)
                        continue
                    }
                    micProblemReported = false
                    segment.reset()
                    backend.resetRecognizer()
                    _state.value = WakeWordState.Armed
                }
                val read = recorder.readChunk(buffer)
                if (read < 0) {
                    recorder.stopAndRelease()
                    delay(1_000)
                    continue
                }
                if (read < 2) {
                    delay(20)
                    continue
                }
                val rate = recorder.actualSampleRateHz
                val pcm = if (rate == Pcm16MonoResampler.TARGET_SAMPLE_RATE_HZ) buffer
                else Pcm16MonoResampler.resampleTo16kHz(buffer, read, rate)
                val length = if (pcm === buffer) read else pcm.size
                if (segment.size() > MAX_SEGMENT_BYTES) segment.reset()
                segment.write(pcm, 0, length)
                if (!backend.acceptAudio(pcm, length)) continue
                val audio = segment.toByteArray()
                segment.reset()

                val text = VoskJsonParser.extractFinalText(backend.getResultJson())
                if (text.isBlank()) continue
                val afterWake = WakeWordMatcher.commandAfterWakeWord(text)
                val command = when {
                    !afterWake.isNullOrBlank() -> afterWake
                    afterWake != null -> {
                        _state.value = WakeWordState.Detected
                        awaitUntil = System.currentTimeMillis() + COMMAND_WINDOW_MS
                        onWake()
                        null
                    }
                    System.currentTimeMillis() < awaitUntil -> text
                    else -> null
                }
                if (command != null) {
                    awaitUntil = 0L
                    val best = if (lang == SpeechLanguage.FA) {
                        val constrained = runCatching {
                            backend.decodeWithGrammar(
                                audio, Pcm16MonoResampler.TARGET_SAMPLE_RATE_HZ.toFloat(), CommandGrammar.json
                            )
                        }.getOrDefault("")
                        CommandGrammar.choose(constrained, command)
                    } else command
                    onCommand(best, lang)
                    _state.value = WakeWordState.Armed
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (t: Throwable) {
            onProblem("خطای دستیار صوتی: ${t.message ?: t.javaClass.simpleName}")
        } finally {
            recorder.stopAndRelease()
            backend.close()
            _state.value = WakeWordState.Stopped
        }
    }

    override fun stop() {
        job?.cancel()
    }

    private companion object {
        const val COMMAND_WINDOW_MS = 10_000L
        const val MAX_SEGMENT_BYTES = 16_000 * 2 * 15
    }
}
