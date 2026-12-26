package red.line.mersana

import android.media.AudioRecord
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import red.line.mersana.commands.ActionType
import red.line.mersana.commands.CommandRegistry
import red.line.mersana.commands.ExecutionStatus
import red.line.mersana.commands.RuleBasedCommandParser
import red.line.mersana.core.MersanaResult
import red.line.mersana.speech.AudioRecorder
import red.line.mersana.speech.NativeVoskBackend
import red.line.mersana.speech.Pcm16MonoResampler
import red.line.mersana.speech.SpeechLanguage
import red.line.mersana.speech.SpeechModelManager
import red.line.mersana.speech.SpeechRecognitionState
import red.line.mersana.speech.VoskJsonParser
import red.line.mersana.speech.VoskRecognizerBackend
import red.line.mersana.speech.VoskSpeechRecognitionEngine
import red.line.mersana.speech.computePcmRmsLevel
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OfflineSttEngineTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private class FakeAudioRecorder(
        var micPermission: Boolean = true,
        var startError: MersanaResult.Error? = null,
        override val actualSampleRateHz: Int = 16000,
        override val audioSourceName: String = "VOICE_RECOGNITION",
        var chunkBehavior: (ByteArray) -> Int = { buf ->
            buf.fill(0)
            64
        }
    ) : AudioRecorder {
        override var isRecording: Boolean = false
        override val sampleRateHz: Int = 16000
        override val captureStateLabel: String
            get() = if (isRecording) "RECORDING" else if (startError != null) "INIT_FAILED" else "RELEASED"
        override val bufferSizeBytes: Int = 4096
        override var lastErrorMessage: String = ""
        var releaseCount: Int = 0

        override fun hasMicrophonePermission(): Boolean = micPermission

        override fun startRecording(): MersanaResult<Unit> {
            startError?.let {
                lastErrorMessage = it.message
                return it
            }
            isRecording = true
            return MersanaResult.Success(Unit)
        }

        override fun readChunk(buffer: ByteArray): Int {
            return if (isRecording) chunkBehavior(buffer) else 0
        }

        override fun stopAndRelease() {
            isRecording = false
            releaseCount++
        }
    }

    private class FakeVoskBackend(
        var nextPartialJson: String = "",
        var nextResultJson: String = "",
        var finalJson: String = "",
        var acceptReturnsTrueOnCall: Int = -1,
        var throwOnLoad: Throwable? = null,
        var throwOnFinalize: Throwable? = null
    ) : VoskRecognizerBackend {
        var loadCount: Int = 0
        var closeCount: Int = 0
        var resetCount: Int = 0
        var lastLoadedPath: String? = null
        var lastSampleRate: Float = 0f
        var acceptCallCount: Int = 0
        val acceptedLengths = mutableListOf<Int>()

        override fun loadModel(modelPath: String, sampleRateHz: Float) {
            throwOnLoad?.let { throw it }
            loadCount++
            lastLoadedPath = modelPath
            lastSampleRate = sampleRateHz
        }

        override fun acceptAudio(buffer: ByteArray, length: Int): Boolean {
            acceptCallCount++
            acceptedLengths.add(length)
            return acceptCallCount == acceptReturnsTrueOnCall
        }

        override fun getPartialJson(): String = nextPartialJson
        override fun getResultJson(): String = nextResultJson
        override fun getFinalResultJson(): String {
            throwOnFinalize?.let { throw it }
            return finalJson
        }

        override fun resetRecognizer() {
            resetCount++
        }

        override fun close() {
            closeCount++
        }
    }

    private fun buildZipBytes(entries: Map<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zos ->
            entries.forEach { (name, bytes) ->
                zos.putNextEntry(ZipEntry(name))
                zos.write(bytes)
                zos.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private fun validModelZip(topFolder: String): ByteArray {
        val payload = ByteArray(600) { 1 }
        return buildZipBytes(
            mapOf(
                "$topFolder/am/final.mdl" to payload,
                "$topFolder/conf/mfcc.conf" to payload,
                "$topFolder/graph/HCLr.fst" to payload
            )
        )
    }

    @Test
    fun `model manager imports valid English and Persian nested zip models and deletes cleanly`() = runTest {
        val baseDir = tempFolder.newFolder("vosk_models")
        val manager = SpeechModelManager(baseDir)

        assertFalse(manager.getModelInfo(SpeechLanguage.EN).isInstalled)
        assertFalse(manager.getModelInfo(SpeechLanguage.FA).isInstalled)

        val enResult = manager.importModelFromZipStream(
            ByteArrayInputStream(validModelZip("vosk-model-small-en-us-0.15")),
            SpeechLanguage.EN
        )
        assertTrue(enResult is MersanaResult.Success)
        assertTrue(manager.getModelInfo(SpeechLanguage.EN).isValid)

        val faResult = manager.importModelFromZipStream(
            ByteArrayInputStream(validModelZip("vosk-model-small-fa-0.5")),
            SpeechLanguage.FA
        )
        assertTrue(faResult is MersanaResult.Success)
        assertTrue(manager.getModelInfo(SpeechLanguage.FA).isValid)

        assertTrue(manager.deleteModel(SpeechLanguage.EN))
        assertFalse(manager.getModelInfo(SpeechLanguage.EN).isInstalled)
        assertTrue(manager.getModelInfo(SpeechLanguage.FA).isInstalled)
    }

    @Test
    fun `model manager rejects incomplete archive and zip slip attack`() = runTest {
        val baseDir = tempFolder.newFolder("vosk_invalid")
        val manager = SpeechModelManager(baseDir)

        val missingGraph = buildZipBytes(
            mapOf(
                "bad/am/final.mdl" to ByteArray(600) { 2 },
                "bad/conf/mfcc.conf" to ByteArray(600) { 2 }
            )
        )
        val incompleteRes = manager.importModelFromZipStream(
            ByteArrayInputStream(missingGraph),
            SpeechLanguage.FA
        )
        assertTrue(incompleteRes is MersanaResult.Error)
        assertEquals("MISSING_GRAPH", (incompleteRes as MersanaResult.Error).code)
        assertFalse(manager.getModelInfo(SpeechLanguage.FA).isInstalled)

        val zipSlip = buildZipBytes(
            mapOf("../evil.txt" to "attack".toByteArray())
        )
        val slipRes = manager.importModelFromZipStream(
            ByteArrayInputStream(zipSlip),
            SpeechLanguage.EN
        )
        assertTrue(slipRes is MersanaResult.Error)
    }

    @Test
    fun `engine handles missing model and denied microphone permission honestly`() = runTest {
        val manager = SpeechModelManager(tempFolder.newFolder("vosk_empty"))
        val recorder = FakeAudioRecorder(micPermission = true)
        val backend = FakeVoskBackend()
        val engine = VoskSpeechRecognitionEngine(manager, recorder, backend, StandardTestDispatcher(testScheduler))

        val missingRes = engine.startListening()
        assertTrue(missingRes is MersanaResult.Error)
        assertEquals("MODEL_NOT_INSTALLED", (missingRes as MersanaResult.Error).code)
        assertTrue(engine.recognitionState.value is SpeechRecognitionState.ModelMissing)
        assertEquals("MISSING", engine.diagnostics.value.modelLoadStatus)

        recorder.micPermission = false
        val deniedRes = engine.startListening()
        assertTrue(deniedRes is MersanaResult.Error)
        assertEquals("PERMISSION_DENIED", (deniedRes as MersanaResult.Error).code)
        assertTrue(engine.recognitionState.value is SpeechRecognitionState.PermissionDenied)
        assertFalse(engine.diagnostics.value.micPermissionGranted)
    }

    @Test
    fun `engine handles AudioRecord startup failure DEAD_OBJECT and corrupt model load failure`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val manager = SpeechModelManager(tempFolder.newFolder("vosk_errors"), dispatcher)
        manager.importModelFromZipStream(
            ByteArrayInputStream(validModelZip("vosk-model-small-en-us-0.15")),
            SpeechLanguage.EN
        )

        val busyRecorder = FakeAudioRecorder(
            micPermission = true,
            startError = MersanaResult.Error("MIC_INIT_FAILED", "Init failed")
        )
        val backend = FakeVoskBackend()
        val engine = VoskSpeechRecognitionEngine(manager, busyRecorder, backend, dispatcher)
        engine.setLanguage(SpeechLanguage.EN)

        val startRes = engine.startListening()
        assertTrue(startRes is MersanaResult.Error)
        assertEquals("MIC_INIT_FAILED", (startRes as MersanaResult.Error).code)
        assertTrue(engine.diagnostics.value.lastError.contains("MIC_INIT_FAILED"))

        // ERROR_DEAD_OBJECT during readChunk stops cleanly and surfaces error
        val deadRecorder = FakeAudioRecorder(
            chunkBehavior = { AudioRecord.ERROR_DEAD_OBJECT }
        )
        val deadEngine = VoskSpeechRecognitionEngine(manager, deadRecorder, FakeVoskBackend(), dispatcher)
        deadEngine.setLanguage(SpeechLanguage.EN)
        assertTrue(deadEngine.startListening() is MersanaResult.Success)
        advanceUntilIdle()
        assertTrue(deadEngine.recognitionState.value is SpeechRecognitionState.Error)
        assertEquals("MIC_READ_ERROR", (deadEngine.recognitionState.value as SpeechRecognitionState.Error).code)
        assertTrue(deadEngine.diagnostics.value.lastError.contains("MIC_READ_ERROR"))

        // Corrupt model load failure
        val failingBackend = FakeVoskBackend(throwOnLoad = IllegalStateException("corrupt native model"))
        val engine2 = VoskSpeechRecognitionEngine(manager, FakeAudioRecorder(), failingBackend, dispatcher)
        engine2.setLanguage(SpeechLanguage.EN)
        val loadErr = engine2.startListening()
        assertTrue(loadErr is MersanaResult.Error)
        assertEquals("MODEL_LOAD_FAILED", (loadErr as MersanaResult.Error).code)
        assertEquals("FAILED", engine2.diagnostics.value.modelLoadStatus)
    }

    @Test
    fun `engine streams PCM frames receives Partial Result and FinalResult resamples 48kHz and surfaces finalize errors`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val manager = SpeechModelManager(tempFolder.newFolder("vosk_stream"), dispatcher)
        manager.importModelFromZipStream(
            ByteArrayInputStream(validModelZip("vosk-model-small-fa-0.5")),
            SpeechLanguage.FA
        )

        var readCount = 0
        val recorder48k = FakeAudioRecorder(
            actualSampleRateHz = 48000,
            audioSourceName = "MIC",
            chunkBehavior = { buf ->
                readCount++
                when (readCount) {
                    1 -> {
                        // Return odd byte count (961) to verify even 16-bit alignment + 48k -> 16k resampling
                        for (i in 0 until 960 step 2) {
                            buf[i] = 0x10
                            buf[i + 1] = 0x04
                        }
                        961
                    }
                    else -> AudioRecord.ERROR_INVALID_OPERATION
                }
            }
        )
        val backend = FakeVoskBackend(
            nextPartialJson = """{"partial": "سلام"}""",
            nextResultJson = """{"text": "سلام مرسانا"}""",
            finalJson = """{"text": "چراغ قوه را روشن کن"}""",
            acceptReturnsTrueOnCall = 1
        )
        val engine = VoskSpeechRecognitionEngine(manager, recorder48k, backend, dispatcher)
        engine.setLanguage(SpeechLanguage.FA)

        assertTrue(engine.startListening() is MersanaResult.Success)
        advanceUntilIdle()

        // Verify hardware rate was resampled cleanly to 16kHz and passed to Vosk with even byte length
        assertEquals(16000f, backend.lastSampleRate, 0.01f)
        assertEquals(1, backend.acceptCallCount)
        assertEquals(320, backend.acceptedLengths.first()) // 960 bytes @ 48kHz -> 320 bytes @ 16kHz
        val diag = engine.diagnostics.value
        assertEquals(48000, diag.hardwareSampleRateHz)
        assertTrue(diag.isResamplingActive)
        assertEquals(960L, diag.bytesReceivedFromMic)
        assertEquals(320L, diag.bytesSentToVosk)
        assertEquals(160L, diag.framesSentToVosk)
        assertTrue(diag.lastPartialText.contains("سلام مرسانا"))

        // Finalize combines segment + tail FinalResult
        val finalized = engine.stopAndFinalize()
        assertTrue(finalized is MersanaResult.Success)
        assertEquals("سلام مرسانا چراغ قوه را روشن کن", (finalized as MersanaResult.Success).data.text)
        assertEquals("FINALIZED", engine.diagnostics.value.lastRecognizerStatus)

        // Restart listening cleanly and verify finalize exception is NOT swallowed
        readCount = 0
        backend.throwOnFinalize = IllegalStateException("native finalize crash")
        recorder48k.chunkBehavior = { AudioRecord.ERROR_INVALID_OPERATION }
        assertTrue(engine.startListening() is MersanaResult.Success)
        val errFinalize = engine.stopAndFinalize()
        assertTrue(errFinalize is MersanaResult.Error)
        assertEquals("FINALIZE_ERROR", (errFinalize as MersanaResult.Error).code)
        assertTrue(engine.diagnostics.value.lastError.contains("FINALIZE_ERROR"))
    }

    @Test
    fun `engine recognizes Persian and English utterances and connects to CommandParser without execution`() = runTest {
        val manager = SpeechModelManager(tempFolder.newFolder("vosk_flow"))
        manager.importModelFromZipStream(
            ByteArrayInputStream(validModelZip("vosk-model-small-fa-0.5")),
            SpeechLanguage.FA
        )
        manager.importModelFromZipStream(
            ByteArrayInputStream(validModelZip("vosk-model-small-en-us-0.15")),
            SpeechLanguage.EN
        )

        val recorder = FakeAudioRecorder(
            chunkBehavior = { buf ->
                buf.fill(0)
                AudioRecord.ERROR_INVALID_OPERATION
            }
        )
        val backend = FakeVoskBackend(finalJson = """{"text": "چراغ قوه را روشن کن"}""")
        val dispatcher = StandardTestDispatcher(testScheduler)
        val engine = VoskSpeechRecognitionEngine(manager, recorder, backend, dispatcher)
        val parser = RuleBasedCommandParser(CommandRegistry())

        // Persian session
        engine.setLanguage(SpeechLanguage.FA)
        assertTrue(engine.startListening() is MersanaResult.Success)
        val faFinal = engine.stopAndFinalize()
        assertTrue(faFinal is MersanaResult.Success)
        val faSpeech = (faFinal as MersanaResult.Success).data
        assertEquals("چراغ قوه را روشن کن", faSpeech.text)
        val faCmd = parser.parse(faSpeech.text, faSpeech.language.toCommandLanguage())
        assertEquals(ActionType.TOGGLE_FLASHLIGHT, faCmd.actionType)
        assertEquals(ExecutionStatus.DEFERRED, faCmd.executionStatus)

        // English language switch + cached finalize
        backend.finalJson = """{"text": "open settings please"}"""
        engine.setLanguage(SpeechLanguage.EN)
        assertTrue(engine.startListening() is MersanaResult.Success)
        val enFinal = engine.stopAndFinalize()
        assertTrue(enFinal is MersanaResult.Success)
        val enSpeech = (enFinal as MersanaResult.Success).data
        assertEquals("open settings please", enSpeech.text)
        val enCmd = parser.parse(enSpeech.text, enSpeech.language.toCommandLanguage())
        assertEquals(ActionType.OPEN_APP, enCmd.actionType)
        assertEquals(ExecutionStatus.DEFERRED, enCmd.executionStatus)

        // Verify resource cleanup on release
        engine.release()
        assertTrue(recorder.releaseCount > 0)
        assertTrue(backend.closeCount > 0)
        advanceUntilIdle()
    }

    @Test
    fun `NativeVoskBackend throws on null recognizer and Pcm16MonoResampler handles 44100Hz and 48000Hz`() {
        val uninitialized = NativeVoskBackend()
        val threwAccept = runCatching { uninitialized.acceptAudio(ByteArray(16), 16) }.isFailure
        assertTrue("Uninitialized recognizer must throw instead of silently dropping audio", threwAccept)
        assertTrue(runCatching { uninitialized.getPartialJson() }.isFailure)
        assertTrue(runCatching { uninitialized.getFinalResultJson() }.isFailure)

        val pcm48k = ByteArray(960) { if (it % 2 == 0) 0 else 10 }
        val resampled48k = Pcm16MonoResampler.resampleTo16kHz(pcm48k, pcm48k.size, 48000)
        assertEquals(320, resampled48k.size)

        val pcm44k = ByteArray(882) { if (it % 2 == 0) 0 else 10 }
        val resampled44k = Pcm16MonoResampler.resampleTo16kHz(pcm44k, pcm44k.size, 44100)
        assertEquals(320, resampled44k.size)

        val pcm16k = ByteArray(641) { 1 }
        val aligned16k = Pcm16MonoResampler.resampleTo16kHz(pcm16k, pcm16k.size, 16000)
        assertEquals(640, aligned16k.size)
    }

    @Test
    fun `VoskJsonParser and RMS helper parse real payloads safely`() {
        assertEquals("hello mersana", VoskJsonParser.extractFinalText("""{"text": " hello mersana "}"""))
        assertEquals("سلام مرسانا", VoskJsonParser.extractPartialText("""{"partial": "سلام مرسانا"}"""))
        assertEquals("", VoskJsonParser.extractFinalText("not-json"))

        val silent = ByteArray(100) { 0 }
        assertEquals(0f, computePcmRmsLevel(silent, silent.size), 0.0001f)
    }
}
