package red.line.mersana.speech

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import red.line.mersana.core.AppConfig
import red.line.mersana.core.MersanaResult

/** Finds "مرسانا" in a transcript and returns the words spoken after it (null = not heard). */
object WakeWordMatcher {
    /** What the small Persian model actually writes for the name (it does not know the word). */
    private val heardAs = setOf("مرسلا", "مرسینه", "مرسیحالا", "مرغسال")

    fun commandAfterWakeWord(text: String): String? {
        val tokens = tokenize(text)
        var i = 0
        while (i < tokens.size && wakeLength(tokens, i) == 0) i++
        if (i == tokens.size) return null
        // Calling the name several times in a row is one call, not a command.
        while (i < tokens.size) {
            val len = wakeLength(tokens, i)
            if (len == 0) break
            i += len
        }
        return tokens.drop(i).joinToString(" ")
    }

    /** Rewrites every recognized form of the name as "مرسانا", leaving other words as they are. */
    fun withCorrectName(text: String): String {
        val original = text.split(Regex("\\s+")).filter { it.isNotBlank() }
        val tokens = original.map { tokenize(it).joinToString("") }
        val out = mutableListOf<String>()
        var i = 0
        while (i < original.size) {
            val len = wakeLength(tokens, i)
            out += if (len == 0) original[i] else AppConfig.WAKE_WORD_FA
            i += maxOf(len, 1)
        }
        return out.joinToString(" ")
    }

    private fun tokenize(text: String): List<String> =
        text.replace('\u200C', ' ').replace('ي', 'ی').replace('ك', 'ک')
            .lowercase().split(Regex("\\s+")).filter { it.isNotBlank() }

    /** Number of tokens (1 or 2) starting at [start] that form the name; 0 if none. */
    private fun wakeLength(tokens: List<String>, start: Int): Int {
        var bestDistance = Int.MAX_VALUE
        var bestLength = 0
        for (len in 1..2) {
            if (start + len > tokens.size) continue
            val word = tokens.subList(start, start + len).joinToString("")
            val persian = word.startsWith("م")
            if (!persian && !word.startsWith("m")) continue
            val d = if (word in heardAs) 0
            else distance(word, if (persian) AppConfig.WAKE_WORD_FA else "mersana")
            // Near matches are accepted as well.
            val ok = d <= 1 || (d == 2 && (word.startsWith("مرس") || word.startsWith("mer")))
            if (ok && d < bestDistance) {
                bestDistance = d
                bestLength = len
            }
        }
        return bestLength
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
        val path = modelManager.wakeModelPath(lang)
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
            val guard = path.contains("fa_full")
            if (guard) modelManager.loadingMark().createNewFile()
            try {
                backend.loadModel(path, Pcm16MonoResampler.TARGET_SAMPLE_RATE_HZ.toFloat())
            } finally {
                if (guard) modelManager.loadingMark().delete()
            }
            val buffer = ByteArray(AndroidAudioRecorder.DEFAULT_CHUNK_BYTES)
            var awaitUntil = 0L
            var pendingMessage = ""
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
                if (command?.trim() == "لغو") pendingMessage = ""
                if (command != null && pendingMessage.isEmpty() &&
                    listOf("پیام بده", "پیام بفرست").any { command.contains(it) } &&
                    !red.line.mersana.actions.MessageText.hasBody(command)
                ) {
                    // Recipient heard but no text yet: take the next sentence as the message.
                    pendingMessage = command
                    awaitUntil = System.currentTimeMillis() + COMMAND_WINDOW_MS
                    onProblem("متن پیام را بگویید.")
                    continue
                }
                if (command != null) {
                    val waitingMessage = pendingMessage.takeIf { System.currentTimeMillis() < awaitUntil }.orEmpty()
                    pendingMessage = ""
                    awaitUntil = 0L
                    // A command already understood runs at once; only the others are decoded a second time.
                    val clear = listOf("چراغ", "وای فای", "بلوتوث", "اینترنت", "صدا", "آهنگ", "زنگ", "تماس", "پیام")
                        .any { command.contains(it) }
                    val best = if (lang == SpeechLanguage.FA && !clear) {
                        val constrained = runCatching {
                            backend.decodeWithGrammar(
                                audio, Pcm16MonoResampler.TARGET_SAMPLE_RATE_HZ.toFloat(), CommandGrammar.json
                            )
                        }.getOrDefault("")
                        CommandGrammar.choose(constrained, command)
                    } else command
                    onCommand(if (waitingMessage.isEmpty()) best else "$waitingMessage $command", lang)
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
