package red.line.mersana

import android.app.Application
import red.line.mersana.service.VoiceForegroundService

class MersanaApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        VoiceForegroundService.ensureNotificationChannel(this)
    }
}
