package red.line.mersana

import android.app.Application
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import red.line.mersana.commands.CommandLanguage
import red.line.mersana.speech.SpeechLanguage
import red.line.mersana.service.VoiceForegroundService

class MersanaApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        red.line.mersana.actions.Routines.load(this)
        VoiceForegroundService.ensureNotificationChannel(this)
        // Load the speech model ahead of time so the first command does not wait for it.
        if (container.speechModelManager.getModelInfo(SpeechLanguage.FA).isValid) {
            MainScope().launch(Dispatchers.Main.immediate) { container.sttEngine.initialize(CommandLanguage.FA) }
        }
    }
}
