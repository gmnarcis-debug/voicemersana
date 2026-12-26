package red.line.mersana.speech

import android.media.AudioRecord
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.vosk.Model
import org.vosk.Recognizer
import red.line.mersana.commands.CommandLanguage
import red.line.mersana.core.MersanaResult
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Abstracted native Vosk engine adapter allowing clean unit testing of loading,
 * recognition, cancellation, and resource release without needing physical native binaries.
 */
interface VoskRecognizerBackend {
    fun loadModel(modelPath: String, sampleRateHz: Float)
    fun acceptAudio(buffer: ByteArray, length: Int): Boolean
    fun getPartialJson(): String
    fun getResultJson(): String
    fun getFinalResultJson(): String
    fun resetRecognizer()
    fun close()
}

/**
 * Production native Vosk Android backend backed by `org.vosk.Model` & `org.vosk.Recognizer`.
 * Runs 100% offline inside the device using JNA native libraries.
 */
class NativeVoskBackend : VoskRecognizerBackend {
    private var model: Model? = null
    private var recognizer: Recognizer? = null

    override fun loadModel(modelPath: String, sampleRateHz: Float) {
        close()
        val loadedModel = Model(modelPath)
        try {
            val createdRecognizer = Recognizer(loadedModel, sampleRateHz)
            model = loadedModel
            recognizer = createdRecognizer
        } catch (t: Throwable) {
            runCatching { loadedModel.close() }
            throw t
        }
    }

    override fun acceptAudio(buffer: ByteArray, length: Int): Boolean {
        val rec = recognizer ?: return false
        return rec.acceptWaveForm(buffer, length)
    }

    override fun getPartialJson(): String = recognizer?.partialResult ?: ""

    override fun getResultJson(): String = recognizer?.result ?: ""

    override fun getFinalResultJson(): String = recognizer?.finalResult ?: ""

    override fun resetRecognizer() {
        runCatching { recognizer?.reset() }
    }

    override fun close() {
        val rec = recognizer
        val mdl = model
        recognizer = null
        model = null
        runCatching { rec?.close() }
        runCatching { mdl?.close() }
    }
}

/**
 * Real offline Vosk Speech-to-Text engine for Mersana Stage 2.
 * - Lazy loads models off the main thread (`Dispatchers.IO`)
 * - Caches loaded model per language so repeated commands do not reload from disk
 * - Guarantees single active recording session with strict Mutex + AtomicBoolean locks
 * - Safely releases AudioRecord & Vosk native memory on stop/cancel/release
 * - Produces ZERO fake/placeholder transcripts
 */
class VoskSpeechRecognitionEngine(
    private val modelManager: SpeechModelManager,
    private val audioRecorder: AudioRecorder,
    private val backend: VoskRecognizerBackend = NativeVoskBackend(),
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : SpeechRecognitionEngine {

    override val engineId: String = "vosk_android_0_3_75"

    private val engineMutex = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val isSessionActive = AtomicBoolean(false)

    private var loadedLanguage: SpeechLanguage? = null
    private var captureJob: Job? = null
    private var sessionStartMillis: Long = 0L
    private val accumulatedSegments = StringBuilder()

    private val _activeLanguage = MutableStateFlow(SpeechLanguage.FA)
    override val activeLanguage: StateFlow<SpeechLanguage> = _activeLanguage.asStateFlow()

    private val _modelStatuses = MutableStateFlow(modelManager.getAllModelStatuses())
    override val modelStatuses: StateFlow<Map<SpeechLanguage, VoskModelInfo>> = _modelStatuses.asStateFlow()

    private val _state = MutableStateFlow<SttEngineState>(
        if (hasAnyValidModel()) SttEngineState.Idle else SttEngineState.NotInstalled
    )
    override val state: StateFlow<SttEngineState> = _state.asStateFlow()

    private val _recognitionState = MutableStateFlow<SpeechRecognitionState>(
        buildInitialRecognitionState(SpeechLanguage.FA)
    )
    override val recognitionState: StateFlow<SpeechRecognitionState> = _recognitionState.asStateFlow()

    override val isModelAvailable: Boolean
        get() = modelManager.getModelInfo(_activeLanguage.value).isValid

    private fun hasAnyValidModel(): Boolean =
        _modelStatuses.value.values.any { it.isValid }

    private fun buildInitialRecognitionState(language: SpeechLanguage): SpeechRecognitionState {
        val info = modelManager.getModelInfo(language)
        return when {
            !info.isInstalled -> SpeechRecognitionState.ModelMissing(
                language,
                if (language == SpeechLanguage.FA) "مدل فارسی هنوز وارد نشده است."
                else "English Vosk model is not imported yet."
            )
            !info.isValid -> SpeechRecognitionState.Error(
                "MODEL_INVALID",
                info.validationIssue ?: "مدل انتخاب‌شده ناقص یا خراب است."
            )
            else -> SpeechRecognitionState.Idle
        }
    }

    override fun refreshModels() {
        val statuses = modelManager.getAllModelStatuses()
        _modelStatuses.value = statuses
        val current = _activeLanguage.value
        val currentInfo = statuses[current]
        if (currentInfo == null || !currentInfo.isValid) {
            if (loadedLanguage == current) {
                backend.close()
                loadedLanguage = null
            }
            if (!isSessionActive.get()) {
                _state.value = if (hasAnyValidModel()) SttEngineState.Idle else SttEngineState.NotInstalled
                _recognitionState.value = buildInitialRecognitionState(current)
            }
        } else if (!isSessionActive.get()) {
            _state.value = SttEngineState.Idle
            if (_recognitionState.value is SpeechRecognitionState.ModelMissing) {
                _recognitionState.value = SpeechRecognitionState.Idle
            }
        }
    }

    override suspend fun setLanguage(language: SpeechLanguage): MersanaResult<Unit> =
        engineMutex.withLock {
            if (isSessionActive.get()) {
                stopInternal(resetState = false)
            }
            _activeLanguage.value = language
            val info = modelManager.getModelInfo(language)
            _modelStatuses.value = modelManager.getAllModelStatuses()

            if (!info.isInstalled) {
                _state.value = SttEngineState.NotInstalled
                val msg = if (language == SpeechLanguage.FA) {
                    "مدل آفلاین فارسی (${language.recommendedModelName}) نصب نیست."
                } else {
                    "Offline English model (${language.recommendedModelName}) is not installed."
                }
                _recognitionState.value = SpeechRecognitionState.ModelMissing(language, msg)
                return@withLock MersanaResult.Error("MODEL_NOT_INSTALLED", msg)
            }

            if (!info.isValid) {
                val msg = info.validationIssue ?: "ساختار مدل نامعتبر است."
                _state.value = SttEngineState.Error(msg)
                _recognitionState.value = SpeechRecognitionState.Error("MODEL_INVALID", msg)
                return@withLock MersanaResult.Error("MODEL_INVALID", msg)
            }

            _state.value = SttEngineState.Idle
            _recognitionState.value = SpeechRecognitionState.Idle
            MersanaResult.Success(Unit)
        }

    override suspend fun initialize(language: CommandLanguage): MersanaResult<Unit> {
        val speechLang = SpeechLanguage.fromCommandLanguage(language)
        val langResult = setLanguage(speechLang)
        if (langResult is MersanaResult.Error) return langResult

        return ensureModelLoaded(speechLang)
    }

    private suspend fun ensureModelLoaded(language: SpeechLanguage): MersanaResult<Unit> =
        withContext(ioDispatcher) {
            engineMutex.withLock {
                val info = modelManager.getModelInfo(language)
                if (!info.isInstalled) {
                    val msg = if (language == SpeechLanguage.FA) {
                        "مدل آفلاین فارسی هنوز وارد نشده است."
                    } else {
                        "Offline English model is not imported yet."
                    }
                    _recognitionState.value = SpeechRecognitionState.ModelMissing(language, msg)
                    _state.value = SttEngineState.NotInstalled
                    return@withLock MersanaResult.Error("MODEL_NOT_INSTALLED", msg)
                }
                if (!info.isValid || info.modelPath.isNullOrBlank()) {
                    val msg = info.validationIssue ?: "مدل انتخاب‌شده ناقص است."
                    _recognitionState.value = SpeechRecognitionState.Error("MODEL_INVALID", msg)
                    _state.value = SttEngineState.Error(msg)
                    return@withLock MersanaResult.Error("MODEL_INVALID", msg)
                }

                // Skip reload if the exact model is already cached in memory.
                if (loadedLanguage == language) {
                    return@withLock MersanaResult.Success(Unit)
                }

                _recognitionState.value = SpeechRecognitionState.LoadingModel(language)
                try {
                    backend.loadModel(info.modelPath, language.sampleRateHz.toFloat())
                    loadedLanguage = language
                    _state.value = SttEngineState.Idle
                    _recognitionState.value = SpeechRecognitionState.Idle
                    MersanaResult.Success(Unit)
                } catch (oom: OutOfMemoryError) {
                    loadedLanguage = null
                    backend.close()
                    val msg = "حافظه کافی برای بارگذاری مدل صوتی در دسترس نیست."
                    _state.value = SttEngineState.Error(msg)
                    _recognitionState.value = SpeechRecognitionState.Error("OUT_OF_MEMORY", msg)
                    MersanaResult.Error("OUT_OF_MEMORY", msg, oom)
                } catch (t: Throwable) {
                    loadedLanguage = null
                    backend.close()
                    val msg = "خطا در بارگذاری مدل Vosk: ${t.message ?: "فایل مدل ناسازگار یا خراب است"}"
                    _state.value = SttEngineState.Error(msg)
                    _recognitionState.value = SpeechRecognitionState.Error("MODEL_LOAD_FAILED", msg)
                    MersanaResult.Error("MODEL_LOAD_FAILED", msg, t)
                }
            }
        }

    override suspend fun startListening(): MersanaResult<Unit> {
        val language = _activeLanguage.value
        if (!audioRecorder.hasMicrophonePermission()) {
            val msg = if (language == SpeechLanguage.FA) {
                "مجوز میکروفون (RECORD_AUDIO) صادر نشده است."
            } else {
                "Microphone permission (RECORD_AUDIO) is denied."
            }
            _recognitionState.value = SpeechRecognitionState.PermissionDenied(msg)
            return MersanaResult.Error("PERMISSION_DENIED", msg)
        }

        if (isSessionActive.get()) {
            return MersanaResult.Error(
                "ALREADY_LISTENING",
                "موتور گفتار در حال ضبط است."
            )
        }

        val loadResult = ensureModelLoaded(language)
        if (loadResult is MersanaResult.Error) return loadResult

        if (!isSessionActive.compareAndSet(false, true)) {
            return MersanaResult.Error("ALREADY_LISTENING", "ضبط هم‌زمان مجاز نیست.")
        }

        accumulatedSegments.clear()
        backend.resetRecognizer()
        val recorderStart = audioRecorder.startRecording()
        if (recorderStart is MersanaResult.Error) {
            isSessionActive.set(false)
            _state.value = SttEngineState.Error(recorderStart.message)
            _recognitionState.value = if (recorderStart.code == "PERMISSION_DENIED") {
                SpeechRecognitionState.PermissionDenied(recorderStart.message)
            } else {
                SpeechRecognitionState.Error(recorderStart.code, recorderStart.message)
            }
            return recorderStart
        }

        sessionStartMillis = System.currentTimeMillis()
        _state.value = SttEngineState.Listening
        _recognitionState.value = SpeechRecognitionState.Listening(language = language)

        captureJob = scope.launch {
            val buffer = ByteArray(AndroidAudioRecorder.DEFAULT_CHUNK_BYTES)
            try {
                while (isActive && isSessionActive.get()) {
                    val bytesRead = audioRecorder.readChunk(buffer)
                    when {
                        bytesRead > 0 -> {
                            val rms = computePcmRmsLevel(buffer, bytesRead)
                            val isEndOfSegment = backend.acceptAudio(buffer, bytesRead)
                            if (isEndOfSegment) {
                                val segmentText = VoskJsonParser.extractFinalText(backend.getResultJson())
                                if (segmentText.isNotEmpty()) {
                                    if (accumulatedSegments.isNotEmpty()) {
                                        accumulatedSegments.append(' ')
                                    }
                                    accumulatedSegments.append(segmentText)
                                }
                            }
                            val partial = VoskJsonParser.extractPartialText(backend.getPartialJson())
                            val preview = buildString {
                                if (accumulatedSegments.isNotEmpty()) append(accumulatedSegments)
                                if (partial.isNotEmpty()) {
                                    if (isNotEmpty()) append(' ')
                                    append(partial)
                                }
                            }
                            _recognitionState.value = SpeechRecognitionState.Listening(
                                language = language,
                                partialText = preview,
                                rmsLevel = rms
                            )
                        }
                        bytesRead == AudioRecord.ERROR_INVALID_OPERATION ||
                            bytesRead == AudioRecord.ERROR_BAD_VALUE ||
                            bytesRead == AudioRecord.ERROR -> {
                            if (isSessionActive.get()) {
                                val msg = "خواندن صدا از میکروفون با خطا متوقف شد."
                                _state.value = SttEngineState.Error(msg)
                                _recognitionState.value = SpeechRecognitionState.Error("MIC_READ_ERROR", msg)
                                isSessionActive.set(false)
                            }
                            break
                        }
                    }
                }
            } catch (_: CancellationException) {
                // Normal stop/cancel path.
            } catch (t: Throwable) {
                val msg = "خطای پردازش صوت: ${t.message ?: "نامشخص"}"
                _state.value = SttEngineState.Error(msg)
                _recognitionState.value = SpeechRecognitionState.Error("PROCESSING_ERROR", msg)
                isSessionActive.set(false)
            } finally {
                audioRecorder.stopAndRelease()
            }
        }

        return MersanaResult.Success(Unit)
    }

    override suspend fun stopAndFinalize(): MersanaResult<SpeechResult> = withContext(ioDispatcher) {
        val language = _activeLanguage.value
        if (!isSessionActive.get() && captureJob == null) {
            return@withContext MersanaResult.Error("NOT_LISTENING", "ضبطی در حال اجرا نیست.")
        }

        _recognitionState.value = SpeechRecognitionState.Processing(language)
        isSessionActive.set(false)
        audioRecorder.stopAndRelease()
        val job = captureJob
        captureJob = null
        job?.cancel()
        runCatching { job?.join() }

        val finalJson = runCatching { backend.getFinalResultJson() }.getOrDefault("")
        val tailText = VoskJsonParser.extractFinalText(finalJson)
        if (tailText.isNotEmpty()) {
            if (accumulatedSegments.isNotEmpty()) {
                accumulatedSegments.append(' ')
            }
            accumulatedSegments.append(tailText)
        }

        val fullText = accumulatedSegments.toString().trim()
        val elapsedMs = (System.currentTimeMillis() - sessionStartMillis).coerceAtLeast(0L)
        val result = SpeechResult(
            text = fullText,
            language = language,
            processingTimeMs = elapsedMs,
            isFinal = true,
            rawJson = finalJson
        )

        _state.value = SttEngineState.Idle
        _recognitionState.value = SpeechRecognitionState.Result(result)
        MersanaResult.Success(result)
    }

    override fun stop() {
        stopInternal(resetState = true)
    }

    private fun stopInternal(resetState: Boolean) {
        isSessionActive.set(false)
        audioRecorder.stopAndRelease()
        captureJob?.cancel()
        captureJob = null
        accumulatedSegments.clear()
        if (resetState) {
            _state.value = if (hasAnyValidModel()) SttEngineState.Idle else SttEngineState.NotInstalled
            _recognitionState.value = buildInitialRecognitionState(_activeLanguage.value)
        }
    }

    override fun release() {
        stopInternal(resetState = false)
        loadedLanguage = null
        backend.close()
        _state.value = if (hasAnyValidModel()) SttEngineState.Idle else SttEngineState.NotInstalled
        _recognitionState.value = buildInitialRecognitionState(_activeLanguage.value)
    }
}
