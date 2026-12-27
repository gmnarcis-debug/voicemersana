package red.line.mersana

import android.app.DownloadManager
import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import red.line.mersana.commands.CommandLanguage
import red.line.mersana.core.MersanaResult
import red.line.mersana.speech.AudioRecorder
import red.line.mersana.speech.DataStoreDownloadRecordStore
import red.line.mersana.speech.DownloadRecordStore
import red.line.mersana.speech.ModelDownloadManager
import red.line.mersana.speech.ModelDownloadState
import red.line.mersana.speech.PersistedDownloadRecord
import red.line.mersana.speech.PersistedDownloadStatus
import red.line.mersana.speech.SpeechLanguage
import red.line.mersana.speech.SpeechModelManager
import red.line.mersana.speech.SystemDownloadGateway
import red.line.mersana.speech.SystemDownloadRequest
import red.line.mersana.speech.SystemDownloadSnapshot
import red.line.mersana.speech.SystemDownloadStatus
import red.line.mersana.speech.VoskRecognizerBackend
import red.line.mersana.speech.VoskSpeechRecognitionEngine
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ModelDownloadManagerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private class FakeDownloadGateway(
        private val externalDir: File,
        var externalAvailable: Boolean = true,
        var freeBytes: Long = Long.MAX_VALUE
    ) : SystemDownloadGateway {
        private var nextId = 100L
        var enqueueCount = 0
        var removeCalls = mutableListOf<Long>()
        val enqueuedRequests = mutableListOf<SystemDownloadRequest>()
        val snapshots = mutableMapOf<Long, SystemDownloadSnapshot>()
        val files = mutableMapOf<Long, ByteArray>()

        override fun isExternalAppDownloadsAvailable(): Boolean = externalAvailable

        override fun getExternalDownloadFile(subPath: String): File? {
            if (!externalAvailable) return null
            return File(externalDir, subPath)
        }

        override fun getAvailableBytes(): Long = freeBytes

        override fun enqueue(request: SystemDownloadRequest): Long {
            enqueueCount++
            enqueuedRequests.add(request)
            val id = nextId++
            snapshots[id] = SystemDownloadSnapshot(
                downloadId = id,
                status = SystemDownloadStatus.PENDING,
                bytesDownloaded = 0L,
                totalBytes = -1L
            )
            return id
        }

        override fun query(downloadId: Long): SystemDownloadSnapshot? = snapshots[downloadId]

        override fun remove(downloadId: Long): Int {
            removeCalls.add(downloadId)
            files.remove(downloadId)
            return if (snapshots.remove(downloadId) != null) 1 else 0
        }

        override fun openDownloadedInputStream(
            snapshot: SystemDownloadSnapshot,
            expectedFile: File?
        ): InputStream? {
            if (expectedFile != null && expectedFile.exists()) {
                return FileInputStream(expectedFile)
            }
            val bytes = files[snapshot.downloadId] ?: return null
            return ByteArrayInputStream(bytes)
        }
    }

    private class InMemoryDownloadRecordStore : DownloadRecordStore {
        val records = mutableMapOf<SpeechLanguage, PersistedDownloadRecord>()

        override suspend fun getRecord(language: SpeechLanguage): PersistedDownloadRecord? =
            records[language]

        override suspend fun saveRecord(record: PersistedDownloadRecord) {
            records[record.language] = record
        }

        override suspend fun clearRecord(language: SpeechLanguage) {
            records.remove(language)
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

    private fun validModelZip(topFolder: String, fillByte: Byte = 3): ByteArray {
        val payload = ByteArray(700) { fillByte }
        return buildZipBytes(
            mapOf(
                "$topFolder/am/final.mdl" to payload,
                "$topFolder/conf/mfcc.conf" to payload,
                "$topFolder/graph/HCLr.fst" to payload
            )
        )
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    @Test
    fun `verified Hugging Face URLs and official LFS SHA-256 constants remain intact`() {
        assertEquals(
            "https://huggingface.co/localstack/vosk-models/resolve/main/vosk-model-small-fa-0.42.zip",
            SpeechLanguage.FA.downloadUrl
        )
        assertEquals(
            "https://huggingface.co/rhasspy/vosk-models/resolve/main/en/vosk-model-small-en-us-0.15.zip",
            SpeechLanguage.EN.downloadUrl
        )
        assertEquals(53_431_220L, SpeechLanguage.FA.exactZipSizeBytes)
        assertEquals(41_205_931L, SpeechLanguage.EN.exactZipSizeBytes)
        assertEquals(
            "977cb5faa538f3a835ccfd35f5f6d8284b5c450b89c700b9bd4736b66536ad46",
            SpeechLanguage.FA.expectedSha256
        )
        assertEquals(
            "30f26242c4eb449f948e42cb302dd7a686cb29a3423a8367f99ff41780942498",
            SpeechLanguage.EN.expectedSha256
        )
    }

    @Test
    fun `no auto download or network call happens on startup or recovery`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val gateway = FakeDownloadGateway(tempFolder.newFolder("ext_startup"))
        val store = InMemoryDownloadRecordStore()
        val manager = ModelDownloadManager(
            modelManager = SpeechModelManager(tempFolder.newFolder("models_startup"), dispatcher),
            internalDownloadsDir = tempFolder.newFolder("internal_startup"),
            downloadGateway = gateway,
            recordStore = store,
            ioDispatcher = dispatcher
        )

        manager.recoverPersistedDownloads()

        assertEquals(0, gateway.enqueueCount)
        assertEquals(ModelDownloadState.NotDownloaded, manager.downloadStates.value[SpeechLanguage.FA])
        assertEquals(ModelDownloadState.NotDownloaded, manager.downloadStates.value[SpeechLanguage.EN])
    }

    @Test
    fun `persists download ID recovers after restart and prevents duplicate FA and EN downloads`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val modelsDir = tempFolder.newFolder("models_dup")
        val internalDir = tempFolder.newFolder("internal_dup")
        val externalDir = tempFolder.newFolder("ext_dup")
        val gateway = FakeDownloadGateway(externalDir)
        val store = InMemoryDownloadRecordStore()
        var nowMs = 1_000L

        val manager1 = ModelDownloadManager(
            modelManager = SpeechModelManager(modelsDir, dispatcher),
            internalDownloadsDir = internalDir,
            downloadGateway = gateway,
            recordStore = store,
            ioDispatcher = dispatcher,
            clockMs = { nowMs }
        )

        // Start Persian and English explicitly
        assertTrue(manager1.startDownload(SpeechLanguage.FA))
        assertTrue(manager1.startDownload(SpeechLanguage.EN))
        assertEquals(2, gateway.enqueueCount)

        val faRecord = store.getRecord(SpeechLanguage.FA)
        val enRecord = store.getRecord(SpeechLanguage.EN)
        assertNotNull(faRecord)
        assertNotNull(enRecord)
        assertTrue(faRecord!!.downloadId > 0L)
        assertTrue(enRecord!!.downloadId > 0L)
        assertEquals(SpeechLanguage.FA.recommendedModelName, faRecord.modelId)
        assertEquals(SpeechLanguage.EN.recommendedModelName, enRecord.modelId)
        assertEquals(1_000L, faRecord.startedAtMs)

        // Duplicate clicks while active must NOT enqueue extra OS downloads
        assertFalse(manager1.startDownload(SpeechLanguage.FA))
        assertFalse(manager1.startDownload(SpeechLanguage.EN))
        assertEquals(2, gateway.enqueueCount)

        // Simulate OS progress & full app restart (fresh ModelDownloadManager reading same store + gateway)
        gateway.snapshots[faRecord.downloadId] = SystemDownloadSnapshot(
            downloadId = faRecord.downloadId,
            status = SystemDownloadStatus.RUNNING,
            bytesDownloaded = 10_000_000L,
            totalBytes = 53_431_220L
        )
        gateway.snapshots[enRecord.downloadId] = SystemDownloadSnapshot(
            downloadId = enRecord.downloadId,
            status = SystemDownloadStatus.PAUSED,
            bytesDownloaded = 5_000_000L,
            totalBytes = 41_205_931L,
            reasonCode = DownloadManager.PAUSED_WAITING_FOR_NETWORK
        )

        val restarted = ModelDownloadManager(
            modelManager = SpeechModelManager(modelsDir, dispatcher),
            internalDownloadsDir = internalDir,
            downloadGateway = gateway,
            recordStore = store,
            ioDispatcher = dispatcher,
            clockMs = { nowMs }
        )
        restarted.recoverPersistedDownloads()

        val faState1 = restarted.downloadStates.value[SpeechLanguage.FA] as ModelDownloadState.Downloading
        assertEquals(faRecord.downloadId, faState1.downloadId)
        assertEquals(10_000_000L, faState1.bytesDownloaded)
        assertNull(faState1.bytesPerSecond) // No fabricated speed on first sample

        // Second sample 1s later calculates real bytes/sec
        nowMs += 1_000L
        gateway.snapshots[faRecord.downloadId] = SystemDownloadSnapshot(
            downloadId = faRecord.downloadId,
            status = SystemDownloadStatus.RUNNING,
            bytesDownloaded = 12_000_000L,
            totalBytes = 53_431_220L
        )
        restarted.refreshDownloadStates()
        val faState2 = restarted.downloadStates.value[SpeechLanguage.FA] as ModelDownloadState.Downloading
        assertEquals(2_000_000L, faState2.bytesPerSecond)

        val enState = restarted.downloadStates.value[SpeechLanguage.EN] as ModelDownloadState.Paused
        assertEquals(DownloadManager.PAUSED_WAITING_FOR_NETWORK, enState.reasonCode)

        // Independent cancel of English does NOT cancel Persian
        restarted.cancelDownload(SpeechLanguage.EN)
        assertTrue(gateway.removeCalls.contains(enRecord.downloadId))
        assertFalse(gateway.removeCalls.contains(faRecord.downloadId))
        assertTrue(restarted.downloadStates.value[SpeechLanguage.EN] is ModelDownloadState.Cancelled)
        assertTrue(restarted.downloadStates.value[SpeechLanguage.FA] is ModelDownloadState.Downloading)
    }

    @Test
    fun `continues verification and install on reopen after OS download completes and allows offline STT`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val modelsDir = tempFolder.newFolder("models_complete")
        val internalDir = tempFolder.newFolder("internal_complete")
        val externalDir = tempFolder.newFolder("ext_complete")
        val gateway = FakeDownloadGateway(externalDir)
        val store = InMemoryDownloadRecordStore()
        val faZip = validModelZip("vosk-model-small-fa-0.42")
        val faHash = sha256Hex(faZip)

        val modelManager = SpeechModelManager(modelsDir, dispatcher)
        val manager = ModelDownloadManager(
            modelManager = modelManager,
            internalDownloadsDir = internalDir,
            downloadGateway = gateway,
            recordStore = store,
            ioDispatcher = dispatcher,
            expectedHashOverride = { faHash },
            expectedSizeBytesOverride = { faZip.size.toLong() }
        )

        assertTrue(manager.startDownload(SpeechLanguage.FA))
        val id = store.getRecord(SpeechLanguage.FA)!!.downloadId

        // Simulate OS completing download while app was closed
        gateway.files[id] = faZip
        gateway.snapshots[id] = SystemDownloadSnapshot(
            downloadId = id,
            status = SystemDownloadStatus.SUCCESSFUL,
            bytesDownloaded = faZip.size.toLong(),
            totalBytes = faZip.size.toLong()
        )

        val reopened = ModelDownloadManager(
            modelManager = modelManager,
            internalDownloadsDir = internalDir,
            downloadGateway = gateway,
            recordStore = store,
            ioDispatcher = dispatcher,
            expectedHashOverride = { faHash },
            expectedSizeBytesOverride = { faZip.size.toLong() }
        )
        reopened.recoverPersistedDownloads()

        assertTrue(reopened.downloadStates.value[SpeechLanguage.FA] is ModelDownloadState.Installed)
        assertTrue(modelManager.getModelInfo(SpeechLanguage.FA).isValid)
        assertFalse(File(internalDir, "fa_model.zip.part").exists())
        assertTrue(gateway.removeCalls.contains(id))
        assertEquals(PersistedDownloadStatus.INSTALLED, store.getRecord(SpeechLanguage.FA)?.status)
        assertTrue(store.getRecord(SpeechLanguage.FA)?.isInstalled == true)

        // Duplicate download of already-installed model is blocked
        assertFalse(reopened.startDownload(SpeechLanguage.FA))
        assertEquals(1, gateway.enqueueCount)

        // Offline STT initializes and recognizes with zero further DownloadManager calls
        val recorder = object : AudioRecorder {
            override val isRecording = false
            override val sampleRateHz = 16000
            override fun hasMicrophonePermission() = true
            override fun startRecording() = MersanaResult.Success(Unit)
            override fun readChunk(buffer: ByteArray) = 0
            override fun stopAndRelease() = Unit
        }
        val backend = object : VoskRecognizerBackend {
            override fun loadModel(modelPath: String, sampleRateHz: Float) = Unit
            override fun acceptAudio(buffer: ByteArray, length: Int) = false
            override fun getPartialJson() = ""
            override fun getResultJson() = ""
            override fun getFinalResultJson() = """{"text": "سلام مرسانا"}"""
            override fun resetRecognizer() = Unit
            override fun close() = Unit
        }
        val stt = VoskSpeechRecognitionEngine(modelManager, recorder, backend, StandardTestDispatcher(testScheduler))
        assertTrue(stt.initialize(CommandLanguage.FA) is MersanaResult.Success)
        assertEquals(1, gateway.enqueueCount)
    }

    @Test
    fun `handles failed download missing record incomplete file and SHA-256 mismatch without deleting valid model`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val modelsDir = tempFolder.newFolder("models_errors")
        val internalDir = tempFolder.newFolder("internal_errors")
        val externalDir = tempFolder.newFolder("ext_errors")
        val gateway = FakeDownloadGateway(externalDir)
        val store = InMemoryDownloadRecordStore()
        val enZip = validModelZip("vosk-model-small-en-us-0.15")
        val enHash = sha256Hex(enZip)
        val modelManager = SpeechModelManager(modelsDir, dispatcher)

        val manager = ModelDownloadManager(
            modelManager = modelManager,
            internalDownloadsDir = internalDir,
            downloadGateway = gateway,
            recordStore = store,
            ioDispatcher = dispatcher,
            expectedHashOverride = { enHash },
            expectedSizeBytesOverride = { enZip.size.toLong() }
        )

        // 1. Failed OS download
        assertTrue(manager.startDownload(SpeechLanguage.EN))
        var id = store.getRecord(SpeechLanguage.EN)!!.downloadId
        gateway.snapshots[id] = SystemDownloadSnapshot(
            downloadId = id,
            status = SystemDownloadStatus.FAILED,
            bytesDownloaded = 0L,
            totalBytes = -1L,
            reasonCode = DownloadManager.ERROR_HTTP_DATA_ERROR
        )
        manager.refreshDownloadStates()
        assertEquals("HTTP_DATA_ERROR", (manager.downloadStates.value[SpeechLanguage.EN] as ModelDownloadState.Error).code)

        // 2. Missing DownloadManager record
        assertTrue(manager.startDownload(SpeechLanguage.EN))
        id = store.getRecord(SpeechLanguage.EN)!!.downloadId
        gateway.snapshots.remove(id)
        manager.refreshDownloadStates()
        assertEquals("DOWNLOAD_RECORD_MISSING", (manager.downloadStates.value[SpeechLanguage.EN] as ModelDownloadState.Error).code)
        assertEquals(PersistedDownloadStatus.MISSING, store.getRecord(SpeechLanguage.EN)?.status)

        // 3. Incomplete file
        assertTrue(manager.startDownload(SpeechLanguage.EN))
        id = store.getRecord(SpeechLanguage.EN)!!.downloadId
        gateway.files[id] = enZip.copyOf(enZip.size - 10)
        gateway.snapshots[id] = SystemDownloadSnapshot(
            downloadId = id,
            status = SystemDownloadStatus.SUCCESSFUL,
            bytesDownloaded = enZip.size.toLong() - 10,
            totalBytes = enZip.size.toLong()
        )
        manager.refreshDownloadStates()
        assertEquals("INCOMPLETE_DOWNLOAD", (manager.downloadStates.value[SpeechLanguage.EN] as ModelDownloadState.Error).code)
        assertFalse(modelManager.getModelInfo(SpeechLanguage.EN).isInstalled)

        // 4. SHA-256 mismatch
        assertTrue(manager.startDownload(SpeechLanguage.EN))
        id = store.getRecord(SpeechLanguage.EN)!!.downloadId
        gateway.files[id] = validModelZip("vosk-model-small-en-us-0.15", fillByte = 9) // different hash
        gateway.snapshots[id] = SystemDownloadSnapshot(
            downloadId = id,
            status = SystemDownloadStatus.SUCCESSFUL,
            bytesDownloaded = enZip.size.toLong(),
            totalBytes = enZip.size.toLong()
        )
        manager.refreshDownloadStates()
        assertEquals("SHA256_MISMATCH", (manager.downloadStates.value[SpeechLanguage.EN] as ModelDownloadState.Error).code)
        assertFalse(File(internalDir, "en_model.zip.part").exists())

        // 5. Previously valid installed Persian model remains intact despite failed English verification
        assertTrue(modelManager.importModelFromZipStream(ByteArrayInputStream(validModelZip("vosk-model-small-fa-0.42")), SpeechLanguage.FA) is MersanaResult.Success)
        manager.syncWithInstalledModels()
        assertTrue(manager.downloadStates.value[SpeechLanguage.FA] is ModelDownloadState.Installed)
        assertTrue(modelManager.getModelInfo(SpeechLanguage.FA).isValid)
    }

    @Test
    fun `recovers interrupted extraction from internal part file without re-downloading`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val modelsDir = tempFolder.newFolder("models_recover_part")
        val internalDir = tempFolder.newFolder("internal_recover_part")
        val externalDir = tempFolder.newFolder("ext_recover_part")
        val gateway = FakeDownloadGateway(externalDir)
        val store = InMemoryDownloadRecordStore()
        val faZip = validModelZip("vosk-model-small-fa-0.42")
        val faHash = sha256Hex(faZip)

        // Write complete internal temp archive as if process died right before extraction
        File(internalDir, "fa_model.zip.part").writeBytes(faZip)
        store.saveRecord(
            PersistedDownloadRecord(
                language = SpeechLanguage.FA,
                modelId = SpeechLanguage.FA.recommendedModelName,
                downloadId = 777L,
                status = PersistedDownloadStatus.INSTALLING,
                startedAtMs = 5_000L,
                isInstalled = false,
                relativeFileName = "vosk-model-small-fa-0.42.zip"
            )
        )

        val modelManager = SpeechModelManager(modelsDir, dispatcher)
        val manager = ModelDownloadManager(
            modelManager = modelManager,
            internalDownloadsDir = internalDir,
            downloadGateway = gateway,
            recordStore = store,
            ioDispatcher = dispatcher,
            expectedHashOverride = { faHash },
            expectedSizeBytesOverride = { faZip.size.toLong() }
        )

        manager.recoverPersistedDownloads()

        assertEquals(0, gateway.enqueueCount) // Never re-downloaded
        assertTrue(manager.downloadStates.value[SpeechLanguage.FA] is ModelDownloadState.Installed)
        assertTrue(modelManager.getModelInfo(SpeechLanguage.FA).isValid)
        assertFalse(File(internalDir, "fa_model.zip.part").exists())
        assertTrue(gateway.removeCalls.contains(777L))
    }

    @Test
    fun `rejects unavailable external storage non-HTTPS URL and preserves DataStore roundtrip`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val externalDir = tempFolder.newFolder("ext_guard")
        val gateway = FakeDownloadGateway(externalDir, externalAvailable = false)
        val store = InMemoryDownloadRecordStore()

        val manager = ModelDownloadManager(
            modelManager = SpeechModelManager(tempFolder.newFolder("models_guard"), dispatcher),
            internalDownloadsDir = tempFolder.newFolder("internal_guard"),
            downloadGateway = gateway,
            recordStore = store,
            ioDispatcher = dispatcher
        )

        assertFalse(manager.startDownload(SpeechLanguage.FA))
        assertEquals("EXTERNAL_STORAGE_UNAVAILABLE", (manager.downloadStates.value[SpeechLanguage.FA] as ModelDownloadState.Error).code)
        assertEquals(0, gateway.enqueueCount)

        // Reject insecure HTTP URL
        val httpManager = ModelDownloadManager(
            modelManager = SpeechModelManager(tempFolder.newFolder("models_http"), dispatcher),
            internalDownloadsDir = tempFolder.newFolder("internal_http"),
            downloadGateway = FakeDownloadGateway(externalDir, externalAvailable = true),
            recordStore = InMemoryDownloadRecordStore(),
            ioDispatcher = dispatcher,
            urlOverrideForTest = { "http://example.com/model.zip" }
        )
        assertFalse(httpManager.startDownload(SpeechLanguage.EN))
        assertEquals("INVALID_SOURCE", (httpManager.downloadStates.value[SpeechLanguage.EN] as ModelDownloadState.Error).code)

        // Real DataStoreDownloadRecordStore persistence round-trip
        val context: Context = ApplicationProvider.getApplicationContext()
        val dataStoreFile = tempFolder.newFile("dl_test.preferences_pb")
        val dataStore = PreferenceDataStoreFactory.create(
            scope = backgroundScope,
            produceFile = { dataStoreFile }
        )
        val dsStore = DataStoreDownloadRecordStore(dataStore)
        val sample = PersistedDownloadRecord(
            language = SpeechLanguage.FA,
            modelId = SpeechLanguage.FA.recommendedModelName,
            downloadId = 4242L,
            status = PersistedDownloadStatus.RUNNING,
            startedAtMs = 99_999L,
            isInstalled = false,
            relativeFileName = "vosk-model-small-fa-0.42.zip"
        )
        dsStore.saveRecord(sample)
        val loaded = dsStore.getRecord(SpeechLanguage.FA)
        assertEquals(sample, loaded)
        dsStore.clearRecord(SpeechLanguage.FA)
        assertNull(dsStore.getRecord(SpeechLanguage.FA))
        assertNotNull(context)
    }

    @Test
    fun `orphaned part file is cleaned without affecting existing valid model or triggering network`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val modelsDir = tempFolder.newFolder("models_orphan")
        val internalDir = tempFolder.newFolder("internal_orphan")
        val gateway = FakeDownloadGateway(tempFolder.newFolder("ext_orphan"))
        val store = InMemoryDownloadRecordStore()
        val modelManager = SpeechModelManager(modelsDir, dispatcher)

        // Existing valid Persian model + leftover junk .part
        assertTrue(modelManager.importModelFromZipStream(ByteArrayInputStream(validModelZip("vosk-model-small-fa-0.42")), SpeechLanguage.FA) is MersanaResult.Success)
        val orphan = File(internalDir, "fa_model.zip.part").apply { writeBytes(ByteArray(256)) }

        val manager = ModelDownloadManager(
            modelManager = modelManager,
            internalDownloadsDir = internalDir,
            downloadGateway = gateway,
            recordStore = store,
            ioDispatcher = dispatcher
        )
        manager.recoverPersistedDownloads()

        assertFalse(orphan.exists())
        assertTrue(modelManager.getModelInfo(SpeechLanguage.FA).isValid)
        assertTrue(manager.downloadStates.value[SpeechLanguage.FA] is ModelDownloadState.Installed)
        assertEquals(0, gateway.enqueueCount)
    }
}
