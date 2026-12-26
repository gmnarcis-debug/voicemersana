package red.line.mersana

import android.media.AudioRecord
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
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
        var chunkBehavior: (ByteArray) -> Int = { buf ->
            buf.fill(0)
            64
        }
    ) : AudioRecorder {
        override var isRecording: Boolean = false
        override val sampleRateHz: Int = 16000
        var releaseCount: Int = 0

        override fun hasMicrophonePermission(): Boolean = micPermission

        override fun startRecording(): MersanaResult<Unit> {
            startError?.let { return it }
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
        var throwOnLoad: Throwable? = null
    ) : VoskRecognizerBackend {
        var loadCount: Int = 0
        var closeCount: Int = 0
        var resetCount: Int = 0
        var lastLoadedPath: String? = null
        var acceptCallCount: Int = 0

        override fun loadModel(modelPath: String, sampleRateHz: Float) {
            throwOnLoad?.let { throw it }
            loadCount++
            lastLoadedPath = modelPath
        }

        override fun acceptAudio(buffer: ByteArray, length: Int): Boolean {
            acceptCallCount++
            return false
        }

        override fun getPartialJson(): String = nextPartialJson
        override fun getResultJson(): String = nextResultJson
        override fun getFinalResultJson(): String = finalJson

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

        recorder.micPermission = false
        val deniedRes = engine.startListening()
        assertTrue(deniedRes is MersanaResult.Error)
        assertEquals("PERMISSION_DENIED", (deniedRes as MersanaResult.Error).code)
        assertTrue(engine.recognitionState.value is SpeechRecognitionState.PermissionDenied)
    }

    @Test
    fun `engine handles microphone busy error and corrupt model load failure`() = runTest {
        val manager = SpeechModelManager(tempFolder.newFolder("vosk_errors"))
        manager.importModelFromZipStream(
            ByteArrayInputStream(validModelZip("vosk-model-small-en-us-0.15")),
            SpeechLanguage.EN
        )
        val busyRecorder = FakeAudioRecorder(
            micPermission = true,
            startError = MersanaResult.Error("MIC_BUSY", "Mic busy")
        )
        val backend = FakeVoskBackend()
        val dispatcher = StandardTestDispatcher(testScheduler)
        val engine = VoskSpeechRecognitionEngine(manager, busyRecorder, backend, dispatcher)
        engine.setLanguage(SpeechLanguage.EN)

        val startRes = engine.startListening()
        assertTrue(startRes is MersanaResult.Error)
        assertEquals("MIC_BUSY", (startRes as MersanaResult.Error).code)

        // Corrupt model load failure
        val failingBackend = FakeVoskBackend(throwOnLoad = IllegalStateException("corrupt native model"))
        val engine2 = VoskSpeechRecognitionEngine(manager, FakeAudioRecorder(), failingBackend, dispatcher)
        engine2.setLanguage(SpeechLanguage.EN)
        val loadErr = engine2.startListening()
        assertTrue(loadErr is MersanaResult.Error)
        assertEquals("MODEL_LOAD_FAILED", (loadErr as MersanaResult.Error).code)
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
                AudioRecord.ERROR_INVALID_OPERATION // stop background loop cleanly after first read
            }
        )
        val backend = FakeVoskBackend(finalJson = """{"text": "چراغ قوه را روشن کن"}""")
        val dispatcher = StandardTestDispatcher(testScheduler)
        val engine = VoskSpeechRecognitionEngine(manager, recorder, backend, dispatcher)
        val parser = RuleBasedCommandParser(CommandRegistry())

        // Persian session
        engine.setLanguage(SpeechLanguage.FA)
        val faStart = engine.startListening()
        assertTrue(faStart is MersanaResult.Success)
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
        val enStart = engine.startListening()
        assertTrue(enStart is MersanaResult.Success)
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
    fun `VoskJsonParser and RMS helper parse real payloads safely`() {
        assertEquals("hello mersana", VoskJsonParser.extractFinalText("""{"text": " hello mersana "}"""))
        assertEquals("سلام مرسانا", VoskJsonParser.extractPartialText("""{"partial": "سلام مرسانا"}"""))
        assertEquals("", VoskJsonParser.extractFinalText("not-json"))

        val silent = ByteArray(100) { 0 }
        assertEquals(0f, computePcmRmsLevel(silent, silent.size), 0.0001f)
    }
}
