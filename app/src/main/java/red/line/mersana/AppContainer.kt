package red.line.mersana

import android.content.Context
import red.line.mersana.commands.CommandExecutor
import red.line.mersana.commands.CommandParser
import red.line.mersana.commands.CommandRegistry
import red.line.mersana.commands.CommandValidator
import red.line.mersana.commands.RuleBasedCommandParser
import red.line.mersana.commands.SafeStageOneCommandExecutor
import red.line.mersana.core.DefaultVoiceController
import red.line.mersana.core.MersanaAudioManager
import red.line.mersana.core.VoiceController
import red.line.mersana.data.local.SettingsDataStore
import red.line.mersana.data.local.mersanaDataStore
import red.line.mersana.data.repository.LocalCommandRepository
import red.line.mersana.data.repository.LocalSettingsRepository
import red.line.mersana.database.AppDatabase
import red.line.mersana.domain.repository.CommandRepository
import red.line.mersana.domain.repository.SettingsRepository
import red.line.mersana.domain.usecase.EvaluateCommandUseCase
import red.line.mersana.permissions.PermissionManager
import red.line.mersana.permissions.RootManager
import java.io.File
import red.line.mersana.speech.AndroidAudioRecorder
import red.line.mersana.speech.AndroidDownloadManagerGateway
import red.line.mersana.speech.AudioRecorder
import red.line.mersana.speech.DataStoreDownloadRecordStore
import red.line.mersana.speech.DownloadRecordStore
import red.line.mersana.speech.ModelDownloadManager
import red.line.mersana.speech.PlannedOfflineTtsContract
import red.line.mersana.speech.VoskWakeWordEngine
import red.line.mersana.actions.DeviceCommandRunner
import red.line.mersana.speech.SystemDownloadGateway
import red.line.mersana.speech.SpeechModelManager
import red.line.mersana.speech.SpeechRecognitionEngine
import red.line.mersana.speech.TextToSpeechEngine
import red.line.mersana.speech.VoskSpeechRecognitionEngine

/**
 * Clean manual dependency injection container for Mersana Stage 1.
 * Avoids annotation-processor churn while preserving strict interface-based modularity.
 */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val database: AppDatabase by lazy { AppDatabase.getInstance(appContext) }
    val settingsDataStore: SettingsDataStore by lazy { SettingsDataStore(appContext.mersanaDataStore) }

    val commandRegistry: CommandRegistry by lazy { CommandRegistry() }
    val commandValidator: CommandValidator by lazy { CommandValidator(commandRegistry) }
    val commandParser: CommandParser by lazy { RuleBasedCommandParser(commandRegistry) }
    val commandExecutor: CommandExecutor by lazy { SafeStageOneCommandExecutor(commandValidator) }

    val commandRepository: CommandRepository by lazy { LocalCommandRepository(database.commandDao()) }
    val settingsRepository: SettingsRepository by lazy {
        LocalSettingsRepository(settingsDataStore, database.userSettingsDao())
    }

    val evaluateCommandUseCase: EvaluateCommandUseCase by lazy {
        EvaluateCommandUseCase(commandParser, commandExecutor, commandRepository)
    }

    val speechModelManager: SpeechModelManager by lazy { SpeechModelManager(appContext) }
    val downloadRecordStore: DownloadRecordStore by lazy {
        DataStoreDownloadRecordStore(appContext.mersanaDataStore)
    }
    val systemDownloadGateway: SystemDownloadGateway by lazy {
        AndroidDownloadManagerGateway(appContext)
    }
    val modelDownloadManager: ModelDownloadManager by lazy {
        ModelDownloadManager(
            modelManager = speechModelManager,
            internalDownloadsDir = File(appContext.filesDir, ModelDownloadManager.INTERNAL_DOWNLOADS_DIR_NAME),
            downloadGateway = systemDownloadGateway,
            recordStore = downloadRecordStore
        )
    }
    val audioRecorder: AudioRecorder by lazy { AndroidAudioRecorder(appContext) }
    val sttEngine: SpeechRecognitionEngine by lazy {
        VoskSpeechRecognitionEngine(speechModelManager, audioRecorder)
    }
    val wakeWordEngine: VoskWakeWordEngine by lazy {
        VoskWakeWordEngine(speechModelManager, { AndroidAudioRecorder(appContext) }, { sttEngine.activeLanguage.value })
    }
    val deviceCommandRunner: DeviceCommandRunner by lazy { DeviceCommandRunner(appContext, commandValidator) }
    val ttsEngine: TextToSpeechEngine by lazy { PlannedOfflineTtsContract() }

    val voiceController: VoiceController by lazy {
        DefaultVoiceController(sttEngine, wakeWordEngine, ttsEngine)
    }

    val audioManager: MersanaAudioManager by lazy { MersanaAudioManager(appContext) }
    val rootManager: RootManager by lazy { RootManager() }
    val permissionManager: PermissionManager by lazy { PermissionManager(appContext, rootManager) }
}
