package red.line.mersana.ui

import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import red.line.mersana.AppContainer
import red.line.mersana.commands.CommandLanguage
import red.line.mersana.commands.CommandModel
import red.line.mersana.commands.ExecutionStatus
import red.line.mersana.speech.WakeWordMatcher
import red.line.mersana.core.MersanaResult
import red.line.mersana.core.VoiceEngineStatus
import red.line.mersana.domain.model.AppSettings
import red.line.mersana.domain.model.ThemeMode
import red.line.mersana.permissions.PermissionSnapshot
import red.line.mersana.service.VoiceForegroundService
import red.line.mersana.service.VoiceServiceRuntimeState
import red.line.mersana.speech.ModelDownloadState
import red.line.mersana.speech.SpeechDiagnostics
import red.line.mersana.speech.SpeechLanguage
import red.line.mersana.speech.SpeechRecognitionState
import red.line.mersana.speech.SpeechResult
import red.line.mersana.speech.SttEngineState
import red.line.mersana.speech.VoskModelInfo

data class DryRunFeedback(
    val title: String,
    val message: String,
    val isError: Boolean = false
)

class MersanaViewModel(
    private val container: AppContainer,
    private val appContext: Context
) : ViewModel() {

    val settings: StateFlow<AppSettings> = container.settingsRepository.settings
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = AppSettings()
        )

    val commandHistory: StateFlow<List<CommandModel>> = container.commandRepository.commandHistory
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    val latestCommand: StateFlow<CommandModel?> = container.commandRepository.latestCommand
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = null
        )

    val voiceStatus: StateFlow<VoiceEngineStatus> = container.voiceController.status
    val serviceState: StateFlow<VoiceServiceRuntimeState> = VoiceForegroundService.serviceState

    val speechRecognitionState: StateFlow<SpeechRecognitionState> = container.sttEngine.recognitionState
    val speechLanguage: StateFlow<SpeechLanguage> = container.sttEngine.activeLanguage
    val modelStatuses: StateFlow<Map<SpeechLanguage, VoskModelInfo>> = container.sttEngine.modelStatuses
    val speechDiagnostics: StateFlow<SpeechDiagnostics> = container.sttEngine.diagnostics
    val downloadStates: StateFlow<Map<SpeechLanguage, ModelDownloadState>> = container.modelDownloadManager.downloadStates

    private val _lastSpeechResult = MutableStateFlow<SpeechResult?>(null)
    val lastSpeechResult: StateFlow<SpeechResult?> = _lastSpeechResult.asStateFlow()

    private val _parsedSpeechCommand = MutableStateFlow<CommandModel?>(null)
    val parsedSpeechCommand: StateFlow<CommandModel?> = _parsedSpeechCommand.asStateFlow()

    private val _modelImportMessage = MutableStateFlow<DryRunFeedback?>(null)
    val modelImportMessage: StateFlow<DryRunFeedback?> = _modelImportMessage.asStateFlow()

    private val _isImportingModel = MutableStateFlow(false)
    val isImportingModel: StateFlow<Boolean> = _isImportingModel.asStateFlow()

    private val _permissions = MutableStateFlow(container.permissionManager.snapshot())
    val permissions: StateFlow<PermissionSnapshot> = _permissions.asStateFlow()

    private val _feedback = MutableStateFlow<DryRunFeedback?>(null)
    val feedback: StateFlow<DryRunFeedback?> = _feedback.asStateFlow()

    init {
        viewModelScope.launch {
            container.modelDownloadManager.recoverPersistedDownloads {
                container.sttEngine.refreshModels()
                container.voiceController.refreshEngineReadiness()
            }
        }
    }

    fun refreshPermissions() {
        _permissions.value = container.permissionManager.snapshot()
        container.sttEngine.refreshModels()
        container.voiceController.refreshEngineReadiness()
    }

    fun refreshDownloads() {
        viewModelScope.launch {
            container.modelDownloadManager.refreshDownloadStates {
                container.sttEngine.refreshModels()
                container.voiceController.refreshEngineReadiness()
            }
        }
    }

    fun startService() {
        val launched = VoiceForegroundService.startService(appContext)
        if (!launched) {
            _feedback.value = DryRunFeedback(
                title = "Service",
                message = "خطا در راه‌اندازی سرویس پس‌زمینه.",
                isError = true
            )
        }
        refreshPermissions()
    }

    fun stopService(emergency: Boolean = false) {
        VoiceForegroundService.stopService(appContext, emergency = emergency)
        if (emergency) {
            container.voiceController.emergencyStop()
        } else {
            container.voiceController.onServiceStopped()
        }
        refreshPermissions()
    }

    fun validateSampleCommand(rawText: String) {
        val currentSettings = settings.value
        viewModelScope.launch {
            val result = container.evaluateCommandUseCase(
                rawText = rawText,
                language = currentSettings.language,
                saveToHistory = currentSettings.saveCommandHistory
            )
            _feedback.value = when (result) {
                is MersanaResult.Error -> DryRunFeedback(
                    title = result.code,
                    message = result.message,
                    isError = true
                )
                is MersanaResult.Deferred -> DryRunFeedback(
                    title = result.featureName,
                    message = result.reason,
                    isError = false
                )
                is MersanaResult.Success -> DryRunFeedback(
                    title = result.data.executionStatus.code.uppercase(),
                    message = result.data.resultMessage,
                    isError = false
                )
            }
        }
    }

    fun dismissFeedback() {
        _feedback.value = null
    }

    fun clearHistory() {
        viewModelScope.launch {
            container.commandRepository.clearAllHistory()
        }
    }

    fun setLanguage(language: CommandLanguage) {
        viewModelScope.launch { container.settingsRepository.updateLanguage(language) }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { container.settingsRepository.updateThemeMode(mode) }
    }

    fun setNotificationsEnabled(enabled: Boolean) {
        viewModelScope.launch { container.settingsRepository.updateNotificationsEnabled(enabled) }
    }

    fun setSaveHistory(enabled: Boolean) {
        viewModelScope.launch { container.settingsRepository.updateSaveCommandHistory(enabled) }
    }

    fun setShowOfflineBadge(enabled: Boolean) {
        viewModelScope.launch { container.settingsRepository.updateShowOfflineGuardBadge(enabled) }
    }

    fun setRequireConfirmation(enabled: Boolean) {
        viewModelScope.launch {
            container.settingsRepository.updateRequireConfirmationForSensitive(enabled)
        }
    }

    fun setPersistentNotification(enabled: Boolean) {
        viewModelScope.launch {
            container.settingsRepository.updatePersistentServiceNotification(enabled)
        }
    }

    fun selectSpeechLanguage(language: SpeechLanguage) {
        viewModelScope.launch {
            container.sttEngine.setLanguage(language)
            restartAssistant()
        }
    }

    fun selectFaModel(full: Boolean) {
        viewModelScope.launch {
            container.wakeWordEngine.pause()
            container.sttEngine.release()
            container.speechModelManager.selectFaModel(full)
            container.modelDownloadManager.syncWithInstalledModels()
            container.modelDownloadManager.refreshDownloadStates()
            container.sttEngine.refreshModels()
            container.voiceController.refreshEngineReadiness()
            restartAssistant()
        }
    }

    /** Reloads the background assistant after its language or model changed. */
    private suspend fun restartAssistant() {
        if (container.sttEngine.state.value == SttEngineState.Listening) return
        container.wakeWordEngine.pause()
        container.wakeWordEngine.resume(VoiceForegroundService.serviceState.value.isRunning)
    }

    /** True while recording should restart by itself after each command. */
    private var keepListening = false

    fun startSpeechTest() = startSpeechTest(once = false)

    fun startSpeechTest(once: Boolean) {
        keepListening = !once
        _modelImportMessage.value = null
        viewModelScope.launch {
            // Only one recorder can use the mic: pause the assistant until the test ends.
            container.wakeWordEngine.pause()
            // Turn the assistant on as well, so it keeps listening after the app is closed.
            if (container.permissionManager.isMicrophoneGranted() &&
                !VoiceForegroundService.serviceState.value.isRunning
            ) {
                startService()
            }
            // Run the command as soon as the speaker pauses, without waiting for the stop button.
            val autoStop = launch {
                container.sttEngine.recognitionState
                    .map { (it as? red.line.mersana.speech.SpeechRecognitionState.Listening)?.partialText.orEmpty() }
                    .distinctUntilChanged()
                    .collectLatest { heard ->
                        val said = WakeWordMatcher.commandAfterWakeWord(heard) ?: heard
                        val language = container.sttEngine.activeLanguage.value.toCommandLanguage()
                        val action = container.commandParser.parse(said, language).actionType
                        if (action != red.line.mersana.commands.ActionType.UNKNOWN) {
                            // Messages and calls need a little longer: more words may follow.
                            val needsMore = action == red.line.mersana.commands.ActionType.SEND_MESSAGE ||
                                action == red.line.mersana.commands.ActionType.CALL_CONTACT
                            // Give the speaker time to say the message text after the name.
                            val wait = if (action == red.line.mersana.commands.ActionType.SEND_MESSAGE) {
                                if (red.line.mersana.actions.MessageText.hasBody(said)) 2_000L else 5_000L
                            } else if (action == red.line.mersana.commands.ActionType.EXTRA) 1_800L else if (needsMore) 1_200L else 500L
                            kotlinx.coroutines.delay(wait)
                            finishSpeech()
                        }
                    }
            }
            try {
                container.sttEngine.startListening()
                container.sttEngine.state.first { it != SttEngineState.Listening }
            } finally {
                autoStop.cancel()
                // Also runs if the screen is closed mid-recording.
                withContext(NonCancellable) {
                    container.wakeWordEngine.resume(VoiceForegroundService.serviceState.value.isRunning)
                }
            }
        }
    }

    /** Leaving the app ends a manual recording and hands the mic back to the assistant. */
    fun onAppHidden() {
        keepListening = false
        if (container.sttEngine.state.value == SttEngineState.Listening) {
            container.sttEngine.stop()
        }
    }

    fun stopSpeechTest() {
        keepListening = false
        finishSpeech()
    }

    private fun finishSpeech() {
        viewModelScope.launch {
            when (val result = container.sttEngine.stopAndFinalize()) {
                is MersanaResult.Success -> {
                    val speech = result.data
                    _lastSpeechResult.value = speech
                    if (speech.text.isNotBlank()) {
                        // Saying the name first is optional here.
                        val spoken = WakeWordMatcher.commandAfterWakeWord(speech.text)
                            ?.takeIf { it.isNotBlank() } ?: speech.text
                        val parsed = container.commandParser.parse(spoken, speech.language.toCommandLanguage())
                        val done = container.deviceCommandRunner.run(
                            parsed, settings.value.requireConfirmationForSensitive
                        )
                        _parsedSpeechCommand.value = done
                        if (done.actionType == red.line.mersana.commands.ActionType.EXTRA) {
                            // Stop listening so the spoken answer is not heard as a new command.
                            keepListening = false
                            container.ttsEngine.speak(done.resultMessage, done.language)
                        }
                        _modelImportMessage.value = DryRunFeedback(
                            title = "مرسانا",
                            message = done.resultMessage,
                            isError = done.executionStatus != ExecutionStatus.SUCCESS
                        )
                        Toast.makeText(appContext, done.resultMessage, Toast.LENGTH_SHORT).show()
                        if (settings.value.saveCommandHistory) {
                            container.commandRepository.recordCommand(done)
                        }
                    } else {
                        _parsedSpeechCommand.value = null
                    }
                    // Listen again for the next command unless the user stopped or left the app.
                    if (keepListening) {
                        kotlinx.coroutines.delay(1_200)
                        if (keepListening) startSpeechTest()
                    }
                }
                is MersanaResult.Error -> {
                    _modelImportMessage.value = DryRunFeedback(result.code, result.message, isError = true)
                }
                is MersanaResult.Deferred -> Unit
            }
        }
    }

    fun clearSpeechResult() {
        keepListening = false
        _lastSpeechResult.value = null
        _parsedSpeechCommand.value = null
        _modelImportMessage.value = null
        container.sttEngine.stop()
    }

    fun downloadModel(language: SpeechLanguage) {
        viewModelScope.launch {
            container.modelDownloadManager.startDownload(language) { _ ->
                container.sttEngine.refreshModels()
                container.voiceController.refreshEngineReadiness()
                viewModelScope.launch { restartAssistant() }
            }
        }
    }

    fun cancelModelDownload(language: SpeechLanguage) {
        viewModelScope.launch {
            container.modelDownloadManager.cancelDownload(language)
        }
    }

    fun importSpeechModel(uri: Uri, language: SpeechLanguage) {
        if (_isImportingModel.value) return
        viewModelScope.launch {
            _isImportingModel.value = true
            _modelImportMessage.value = DryRunFeedback(
                title = language.displayNameFa,
                message = "در حال استخراج و اعتبارسنجی فایل مدل...",
                isError = false
            )
            when (val result = container.speechModelManager.importModelFromUri(appContext, uri, language)) {
                is MersanaResult.Success -> {
                    container.modelDownloadManager.syncWithInstalledModels()
                    container.sttEngine.refreshModels()
                    container.sttEngine.setLanguage(language)
                    container.voiceController.refreshEngineReadiness()
                    restartAssistant()
                    val sizeMb = result.data.sizeBytes / (1024.0 * 1024.0)
                    _modelImportMessage.value = DryRunFeedback(
                        title = "OK",
                        message = "مدل ${language.displayNameFa} با موفقیت وارد شد (${String.format("%.1f", sizeMb)} MB).",
                        isError = false
                    )
                }
                is MersanaResult.Error -> {
                    _modelImportMessage.value = DryRunFeedback(
                        title = result.code,
                        message = result.message,
                        isError = true
                    )
                }
                is MersanaResult.Deferred -> Unit
            }
            _isImportingModel.value = false
        }
    }

    fun deleteSpeechModel(language: SpeechLanguage) {
        viewModelScope.launch {
            container.modelDownloadManager.cancelDownload(language)
            container.sttEngine.release()
            container.wakeWordEngine.pause()
            container.speechModelManager.deleteModel(language)
            restartAssistant()
            container.modelDownloadManager.syncWithInstalledModels()
            container.sttEngine.refreshModels()
            container.voiceController.refreshEngineReadiness()
            _modelImportMessage.value = DryRunFeedback(
                title = language.displayNameFa,
                message = "مدل ${language.displayNameFa} حذف شد.",
                isError = false
            )
        }
    }

    fun dismissModelMessage() {
        _modelImportMessage.value = null
    }

    override fun onCleared() {
        container.sttEngine.release()
        super.onCleared()
    }

    fun createAccessibilityIntent() = container.permissionManager.createAccessibilitySettingsIntent()
    fun createNotificationIntent() = container.permissionManager.createNotificationSettingsIntent()
    fun createAppDetailsIntent() = container.permissionManager.createAppDetailsSettingsIntent()

    class Factory(
        private val container: AppContainer,
        private val appContext: Context
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return MersanaViewModel(container, appContext) as T
        }
    }
}
