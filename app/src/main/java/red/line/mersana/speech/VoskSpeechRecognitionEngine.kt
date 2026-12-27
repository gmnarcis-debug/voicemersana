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
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.vosk.LibVosk
import org.vosk.LogLevel
import org.vosk.Model
import org.vosk.Recognizer
import red.line.mersana.commands.CommandLanguage
import red.line.mersana.core.MersanaResult
import java.io.File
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
 * Never swallows null-recognizer or missing-directory errors.
 */
class NativeVoskBackend : VoskRecognizerBackend {
    @Volatile
    private var model: Model? = null

    @Volatile
    private var recognizer: Recognizer? = null

    override fun loadModel(modelPath: String, sampleRateHz: Float) {
        val dir = File(modelPath)
        if (!dir.exists() || !dir.isDirectory) {
            throw IllegalArgumentException("Vosk model directory does not exist: $modelPath")
        }
        runCatching { LibVosk.setLogLevel(LogLevel.INFO) }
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
        val rec = recognizer ?: throw IllegalStateException("Vosk Recognizer is not initialized.")
        val evenLength = length.coerceAtMost(buffer.size) and 1.inv()
        if (evenLength < 2) return false
        return rec.acceptWaveForm(buffer, evenLength)
    }

    override fun getPartialJson(): String {
        val rec = recognizer ?: throw IllegalStateException("Vosk Recognizer is not initialized.")
        return rec.partialResult ?: ""
    }

    override fun getResultJson(): String {
        val rec = recognizer ?: throw IllegalStateException("Vosk Recognizer is not initialized.")
        return rec.result ?: ""
    }

    override fun getFinalResultJson(): String {
        val rec = recognizer ?: throw IllegalStateException("Vosk Recognizer is not initialized.")
        return rec.finalResult ?: ""
    }

    override fun resetRecognizer() {
        val rec = recognizer ?: throw IllegalStateException("Vosk Recognizer is not initialized.")
        rec.reset()
    }

    /** Decodes recorded audio again with the loaded model, limited to the given phrases. */
    fun decodeWithGrammar(audio: ByteArray, sampleRateHz: Float, grammarJson: String): String {
        val loaded = model ?: return ""
        val limited = Recognizer(loaded, sampleRateHz, grammarJson)
        return try {
            val parts = mutableListOf<String>()
            var offset = 0
            while (offset < audio.size) {
                val chunk = audio.copyOfRange(offset, minOf(offset + 4096, audio.size))
                if (limited.acceptWaveForm(chunk, chunk.size)) {
                    parts += VoskJsonParser.extractFinalText(limited.result)
                }
                offset += chunk.size
            }
            parts += VoskJsonParser.extractFinalText(limited.finalResult)
            parts.filter { it.isNotBlank() }.joinToString(" ")
        } finally {
            limited.close()
        }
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
 * Real offline Vosk Speech-to-Text engine for Mersana.
 * - Lazy loads models off the main thread (`Dispatchers.IO`)
 * - Caches loaded model per language so repeated commands do not reload from disk
 * - Resamples non-16kHz hardware audio cleanly to 16kHz mono PCM16 before feeding Vosk
 * - Enforces even-byte 16-bit frame alignment and surfaces every real AudioRecord/Vosk error
 * - Publishes strictly local [SpeechDiagnostics] for transparent troubleshooting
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
    private var loadedPath: String? = null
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

    private val _diagnostics = MutableStateFlow(
        SpeechDiagnostics(
            micPermissionGranted = audioRecorder.hasMicrophonePermission(),
            activeLanguageCode = SpeechLanguage.FA.code,
            voskSampleRateHz = Pcm16MonoResampler.TARGET_SAMPLE_RATE_HZ
        )
    )
    override val diagnostics: StateFlow<SpeechDiagnostics> = _diagnostics.asStateFlow()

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
        val permission = audioRecorder.hasMicrophonePermission()
        if (currentInfo == null || !currentInfo.isValid) {
            if (loadedLanguage == current) {
                backend.close()
                loadedLanguage = null
            }
            if (!isSessionActive.get()) {
                _state.value = if (hasAnyValidModel()) SttEngineState.Idle else SttEngineState.NotInstalled
                _recognitionState.value = buildInitialRecognitionState(current)
            }
            _diagnostics.update {
                it.copy(
                    micPermissionGranted = permission,
                    activeLanguageCode = current.code,
                    activeModelPath = currentInfo?.modelPath.orEmpty(),
                    modelLoadStatus = if (currentInfo?.isInstalled == true) "INVALID" else "MISSING"
                )
            }
        } else {
            if (!isSessionActive.get()) {
                _state.value = SttEngineState.Idle
                if (_recognitionState.value is SpeechRecognitionState.ModelMissing) {
                    _recognitionState.value = SpeechRecognitionState.Idle
                }
            }
            _diagnostics.update {
                it.copy(
                    micPermissionGranted = permission,
                    activeLanguageCode = current.code,
                    activeModelPath = currentInfo.modelPath.orEmpty(),
                    modelLoadStatus = if (loadedLanguage == current) "LOADED" else "READY_ON_DISK"
                )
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
                _diagnostics.update {
                    it.copy(
                        micPermissionGranted = audioRecorder.hasMicrophonePermission(),
                        activeLanguageCode = language.code,
                        activeModelPath = "",
                        modelLoadStatus = "MISSING",
                        lastError = "MODEL_NOT_INSTALLED: $msg"
                    )
                }
                return@withLock MersanaResult.Error("MODEL_NOT_INSTALLED", msg)
            }

            if (!info.isValid) {
                val msg = info.validationIssue ?: "ساختار مدل نامعتبر است."
                _state.value = SttEngineState.Error(msg)
                _recognitionState.value = SpeechRecognitionState.Error("MODEL_INVALID", msg)
                _diagnostics.update {
                    it.copy(
                        micPermissionGranted = audioRecorder.hasMicrophonePermission(),
                        activeLanguageCode = language.code,
                        activeModelPath = info.modelPath.orEmpty(),
                        modelLoadStatus = "INVALID",
                        lastError = "MODEL_INVALID: $msg"
                    )
                }
                return@withLock MersanaResult.Error("MODEL_INVALID", msg)
            }

            _state.value = SttEngineState.Idle
            _recognitionState.value = SpeechRecognitionState.Idle
            _diagnostics.update {
                it.copy(
                    micPermissionGranted = audioRecorder.hasMicrophonePermission(),
                    activeLanguageCode = language.code,
                    activeModelPath = info.modelPath.orEmpty(),
                    modelLoadStatus = if (loadedLanguage == language) "LOADED" else "READY_ON_DISK"
                )
            }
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
                    _diagnostics.update {
                        it.copy(
                            activeLanguageCode = language.code,
                            activeModelPath = "",
                            modelLoadStatus = "MISSING",
                            lastError = "MODEL_NOT_INSTALLED: $msg"
                        )
                    }
                    return@withLock MersanaResult.Error("MODEL_NOT_INSTALLED", msg)
                }
                if (!info.isValid || info.modelPath.isNullOrBlank()) {
                    val msg = info.validationIssue ?: "مدل انتخاب‌شده ناقص است."
                    _recognitionState.value = SpeechRecognitionState.Error("MODEL_INVALID", msg)
                    _state.value = SttEngineState.Error(msg)
                    _diagnostics.update {
                        it.copy(
                            activeLanguageCode = language.code,
                            activeModelPath = info.modelPath.orEmpty(),
                            modelLoadStatus = "INVALID",
                            lastError = "MODEL_INVALID: $msg"
                        )
                    }
                    return@withLock MersanaResult.Error("MODEL_INVALID", msg)
                }

                // Skip reload if the exact model is already cached in memory.
                if (loadedLanguage == language && loadedPath == info.modelPath) {
                    _diagnostics.update {
                        it.copy(
                            activeLanguageCode = language.code,
                            activeModelPath = info.modelPath,
                            modelLoadStatus = "LOADED"
                        )
                    }
                    return@withLock MersanaResult.Success(Unit)
                }

                _recognitionState.value = SpeechRecognitionState.LoadingModel(language)
                _diagnostics.update {
                    it.copy(
                        activeLanguageCode = language.code,
                        activeModelPath = info.modelPath,
                        modelLoadStatus = "LOADING",
                        lastRecognizerStatus = "LOADING_MODEL"
                    )
                }
                try {
                    val guard = language == SpeechLanguage.FA && FaModelChoice.full
                    if (guard) modelManager.loadingMark().createNewFile()
                    try {
                        backend.loadModel(info.modelPath, Pcm16MonoResampler.TARGET_SAMPLE_RATE_HZ.toFloat())
                    } finally {
                        if (guard) modelManager.loadingMark().delete()
                    }
                    loadedLanguage = language
                    loadedPath = info.modelPath
                    _state.value = SttEngineState.Idle
                    _recognitionState.value = SpeechRecognitionState.Idle
                    _diagnostics.update {
                        it.copy(
                            activeLanguageCode = language.code,
                            activeModelPath = info.modelPath,
                            modelLoadStatus = "LOADED",
                            voskSampleRateHz = Pcm16MonoResampler.TARGET_SAMPLE_RATE_HZ,
                            lastRecognizerStatus = "MODEL_READY",
                            lastError = ""
                        )
                    }
                    MersanaResult.Success(Unit)
                } catch (oom: OutOfMemoryError) {
                    loadedLanguage = null
                    backend.close()
                    val msg = "حافظه کافی برای بارگذاری مدل صوتی در دسترس نیست."
                    _state.value = SttEngineState.Error(msg)
                    _recognitionState.value = SpeechRecognitionState.Error("OUT_OF_MEMORY", msg)
                    _diagnostics.update {
                        it.copy(
                            modelLoadStatus = "FAILED",
                            lastRecognizerStatus = "ERROR",
                            lastError = "OUT_OF_MEMORY: $msg"
                        )
                    }
                    MersanaResult.Error("OUT_OF_MEMORY", msg, oom)
                } catch (t: Throwable) {
                    loadedLanguage = null
                    backend.close()
                    val msg = "خطا در بارگذاری مدل Vosk: ${t.message ?: "فایل مدل ناسازگار یا خراب است"}"
                    _state.value = SttEngineState.Error(msg)
                    _recognitionState.value = SpeechRecognitionState.Error("MODEL_LOAD_FAILED", msg)
                    _diagnostics.update {
                        it.copy(
                            modelLoadStatus = "FAILED",
                            lastRecognizerStatus = "ERROR",
                            lastError = "MODEL_LOAD_FAILED: ${t.javaClass.simpleName}: ${t.message ?: "unknown"}"
                        )
                    }
                    MersanaResult.Error("MODEL_LOAD_FAILED", msg, t)
                }
            }
        }

    override suspend fun startListening(): MersanaResult<Unit> {
        val language = _activeLanguage.value
        val hasPermission = audioRecorder.hasMicrophonePermission()
        _diagnostics.update { it.copy(micPermissionGranted = hasPermission, activeLanguageCode = language.code) }
        if (!hasPermission) {
            val msg = if (language == SpeechLanguage.FA) {
                "مجوز میکروفون (RECORD_AUDIO) صادر نشده است."
            } else {
                "Microphone permission (RECORD_AUDIO) is denied."
            }
            _recognitionState.value = SpeechRecognitionState.PermissionDenied(msg)
            _diagnostics.update {
                it.copy(
                    audioRecordState = "PERMISSION_DENIED",
                    lastRecognizerStatus = "BLOCKED",
                    lastError = "PERMISSION_DENIED: $msg"
                )
            }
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
        try {
            backend.resetRecognizer()
        } catch (t: Throwable) {
            isSessionActive.set(false)
            loadedLanguage = null
            val msg = "خطا در آماده‌سازی Recognizer: ${t.message ?: t.javaClass.simpleName}"
            _state.value = SttEngineState.Error(msg)
            _recognitionState.value = SpeechRecognitionState.Error("RECOGNIZER_RESET_FAILED", msg)
            _diagnostics.update {
                it.copy(
                    modelLoadStatus = "FAILED",
                    lastRecognizerStatus = "ERROR",
                    lastError = "RECOGNIZER_RESET_FAILED: ${t.message ?: t.javaClass.simpleName}"
                )
            }
            return MersanaResult.Error("RECOGNIZER_RESET_FAILED", msg, t)
        }

        val recorderStart = audioRecorder.startRecording()
        if (recorderStart is MersanaResult.Error) {
            isSessionActive.set(false)
            _state.value = SttEngineState.Error(recorderStart.message)
            _recognitionState.value = if (recorderStart.code == "PERMISSION_DENIED") {
                SpeechRecognitionState.PermissionDenied(recorderStart.message)
            } else {
                SpeechRecognitionState.Error(recorderStart.code, recorderStart.message)
            }
            _diagnostics.update {
                it.copy(
                    audioRecordState = audioRecorder.captureStateLabel,
                    audioSourceName = audioRecorder.audioSourceName,
                    bufferSizeBytes = audioRecorder.bufferSizeBytes,
                    lastRecognizerStatus = "MIC_START_FAILED",
                    lastError = "${recorderStart.code}: ${recorderStart.message}"
                )
            }
            return recorderStart
        }

        val actualRate = audioRecorder.actualSampleRateHz.takeIf { it > 0 } ?: Pcm16MonoResampler.TARGET_SAMPLE_RATE_HZ
        sessionStartMillis = System.currentTimeMillis()
        _state.value = SttEngineState.Listening
        _recognitionState.value = SpeechRecognitionState.Listening(language = language)
        _diagnostics.update {
            it.copy(
                micPermissionGranted = true,
                audioRecordState = audioRecorder.captureStateLabel,
                audioSourceName = audioRecorder.audioSourceName,
                bufferSizeBytes = audioRecorder.bufferSizeBytes,
                hardwareSampleRateHz = actualRate,
                voskSampleRateHz = Pcm16MonoResampler.TARGET_SAMPLE_RATE_HZ,
                bytesReceivedFromMic = 0L,
                framesSentToVosk = 0L,
                bytesSentToVosk = 0L,
                lastRecognizerStatus = "ACCEPTING",
                lastError = "",
                lastPartialText = "",
                lastFinalText = ""
            )
        }

        captureJob = scope.launch {
            val buffer = ByteArray(AndroidAudioRecorder.DEFAULT_CHUNK_BYTES)
            var totalMicBytes = 0L
            var totalVoskBytes = 0L
            var totalVoskFrames = 0L
            try {
                while (isActive && isSessionActive.get()) {
                    val bytesRead = audioRecorder.readChunk(buffer)
                    when {
                        bytesRead > 0 -> {
                            val evenMicBytes = bytesRead and 1.inv()
                            if (evenMicBytes < 2) continue

                            totalMicBytes += evenMicBytes
                            val pcmForVosk = if (actualRate == Pcm16MonoResampler.TARGET_SAMPLE_RATE_HZ) {
                                buffer
                            } else {
                                Pcm16MonoResampler.resampleTo16kHz(
                                    pcmBytes = buffer,
                                    length = evenMicBytes,
                                    inputSampleRateHz = actualRate,
                                    targetSampleRateHz = Pcm16MonoResampler.TARGET_SAMPLE_RATE_HZ
                                )
                            }
                            val voskLength = if (actualRate == Pcm16MonoResampler.TARGET_SAMPLE_RATE_HZ) {
                                evenMicBytes
                            } else {
                                pcmForVosk.size
                            }
                            if (voskLength < 2) continue

                            val rms = computePcmRmsLevel(pcmForVosk, voskLength)
                            val isEndOfSegment = backend.acceptAudio(pcmForVosk, voskLength)
                            totalVoskBytes += voskLength
                            totalVoskFrames += (voskLength / 2)

                            var recStatus = "ACCEPTING"
                            var latestSegmentText = ""
                            if (isEndOfSegment) {
                                latestSegmentText = VoskJsonParser.extractFinalText(backend.getResultJson())
                                recStatus = "SEGMENT_RESULT"
                                if (latestSegmentText.isNotEmpty()) {
                                    if (accumulatedSegments.isNotEmpty()) {
                                        accumulatedSegments.append(' ')
                                    }
                                    accumulatedSegments.append(latestSegmentText)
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
                                partialText = displayText(preview, language),
                                rmsLevel = rms
                            )
                            _diagnostics.update { prev ->
                                prev.copy(
                                    audioRecordState = audioRecorder.captureStateLabel,
                                    bytesReceivedFromMic = totalMicBytes,
                                    framesSentToVosk = totalVoskFrames,
                                    bytesSentToVosk = totalVoskBytes,
                                    lastRecognizerStatus = recStatus,
                                    lastPartialText = preview.ifBlank { prev.lastPartialText },
                                    lastFinalText = if (latestSegmentText.isNotEmpty()) latestSegmentText else prev.lastFinalText
                                )
                            }
                        }
                        bytesRead == AudioRecord.ERROR_INVALID_OPERATION ||
                            bytesRead == AudioRecord.ERROR_BAD_VALUE ||
                            bytesRead == AudioRecord.ERROR_DEAD_OBJECT ||
                            bytesRead == AudioRecord.ERROR -> {
                            if (isSessionActive.get()) {
                                val detail = audioRecorder.lastErrorMessage.ifBlank { "code=$bytesRead" }
                                val msg = "خواندن صدا از میکروفون با خطا متوقف شد ($detail)."
                                _state.value = SttEngineState.Error(msg)
                                _recognitionState.value = SpeechRecognitionState.Error("MIC_READ_ERROR", msg)
                                _diagnostics.update {
                                    it.copy(
                                        audioRecordState = audioRecorder.captureStateLabel,
                                        lastRecognizerStatus = "MIC_READ_ERROR",
                                        lastError = "MIC_READ_ERROR: $detail"
                                    )
                                }
                                isSessionActive.set(false)
                            }
                            break
                        }
                    }
                }
            } catch (_: CancellationException) {
                // Normal stop/cancel path.
            } catch (t: Throwable) {
                val detail = "${t.javaClass.simpleName}: ${t.message ?: "unknown"}"
                val msg = "خطای پردازش صوت: ${t.message ?: "نامشخص"}"
                _state.value = SttEngineState.Error(msg)
                _recognitionState.value = SpeechRecognitionState.Error("PROCESSING_ERROR", msg)
                _diagnostics.update {
                    it.copy(
                        lastRecognizerStatus = "ERROR",
                        lastError = "PROCESSING_ERROR: $detail"
                    )
                }
                isSessionActive.set(false)
            } finally {
                audioRecorder.stopAndRelease()
                _diagnostics.update {
                    if (it.audioRecordState == "RECORDING") {
                        it.copy(audioRecordState = audioRecorder.captureStateLabel)
                    } else {
                        it
                    }
                }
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

        val finalJson = try {
            backend.getFinalResultJson()
        } catch (t: Throwable) {
            val detail = "${t.javaClass.simpleName}: ${t.message ?: "unknown"}"
            val msg = "خطا در دریافت نتیجه نهایی Vosk: ${t.message ?: "نامشخص"}"
            _state.value = SttEngineState.Error(msg)
            _recognitionState.value = SpeechRecognitionState.Error("FINALIZE_ERROR", msg)
            _diagnostics.update {
                it.copy(
                    audioRecordState = audioRecorder.captureStateLabel,
                    lastRecognizerStatus = "ERROR",
                    lastError = "FINALIZE_ERROR: $detail"
                )
            }
            return@withContext MersanaResult.Error("FINALIZE_ERROR", msg, t)
        }

        val tailText = VoskJsonParser.extractFinalText(finalJson)
        if (tailText.isNotEmpty()) {
            if (accumulatedSegments.isNotEmpty()) {
                accumulatedSegments.append(' ')
            }
            accumulatedSegments.append(tailText)
        }

        val fullText = displayText(accumulatedSegments.toString().trim(), language)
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
        _diagnostics.update {
            it.copy(
                audioRecordState = audioRecorder.captureStateLabel,
                lastRecognizerStatus = "FINALIZED",
                lastFinalText = fullText
            )
        }
        MersanaResult.Success(result)
    }

    private fun displayText(text: String, language: SpeechLanguage): String =
        if (language == SpeechLanguage.FA) WakeWordMatcher.withCorrectName(text) else text

    override fun stop() {
        stopInternal(resetState = true)
    }

    private fun stopInternal(resetState: Boolean) {
        isSessionActive.set(false)
        audioRecorder.stopAndRelease()
        captureJob?.cancel()
        captureJob = null
        accumulatedSegments.clear()
        _diagnostics.update {
            it.copy(
                audioRecordState = audioRecorder.captureStateLabel,
                lastRecognizerStatus = if (resetState) "IDLE" else it.lastRecognizerStatus
            )
        }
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
        _diagnostics.update {
            it.copy(
                modelLoadStatus = "NOT_LOADED",
                lastRecognizerStatus = "RELEASED"
            )
        }
    }
}
