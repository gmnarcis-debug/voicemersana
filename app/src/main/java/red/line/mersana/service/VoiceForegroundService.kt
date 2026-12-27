package red.line.mersana.service

import android.Manifest
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import red.line.mersana.MainActivity
import red.line.mersana.MersanaApplication
import red.line.mersana.core.AppConfig

data class VoiceServiceRuntimeState(
    val isRunning: Boolean = false,
    val startedAtMillis: Long = 0L,
    val lastStopReason: String? = null,
    val errorMessage: String? = null
)

/**
 * Foreground service: persistent notification, offline wake-word listening and emergency stop.
 */
class VoiceForegroundService : Service() {

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action ?: AppConfig.ACTION_START_SERVICE
        val voiceController = (application as? MersanaApplication)?.container?.voiceController

        when (action) {
            AppConfig.ACTION_STOP_SERVICE -> {
                stopServiceGracefully("USER_STOP", voiceControllerIsEmergency = false)
                voiceController?.onServiceStopped()
                return START_NOT_STICKY
            }
            AppConfig.ACTION_EMERGENCY_STOP -> {
                stopServiceGracefully("EMERGENCY_STOP", voiceControllerIsEmergency = true)
                voiceController?.emergencyStop()
                return START_NOT_STICKY
            }
            else -> {
                // Prevent launching multiple overlapping instances.
                if (_serviceState.value.isRunning) {
                    // Retry listening, e.g. after the mic permission or model was added.
                    startForegroundSafely()
                    startAssistant()
                    return START_NOT_STICKY
                }
                val started = startForegroundSafely()
                if (started) {
                    _serviceState.value = VoiceServiceRuntimeState(
                        isRunning = true,
                        startedAtMillis = System.currentTimeMillis(),
                        lastStopReason = null,
                        errorMessage = null
                    )
                    voiceController?.onServiceStarted()
                    startAssistant()
                } else {
                    stopSelf()
                }
                return START_NOT_STICKY
            }
        }
    }

    private val scope = MainScope()

    private fun startAssistant() {
        val container = (application as? MersanaApplication)?.container ?: return
        val engine = container.wakeWordEngine
        engine.onWake = {
            runCatching { ToneGenerator(AudioManager.STREAM_NOTIFICATION, 90).also { tone ->
                tone.startTone(ToneGenerator.TONE_PROP_BEEP, 200)
                Handler(Looper.getMainLooper()).postDelayed({ tone.release() }, 400)
            } }
            report("بله؟ فرمان را بگویید.")
        }
        engine.onProblem = { report(it) }
        engine.onCommand = { text, language ->
            // Main thread: startActivity, camera and UI feedback.
            withContext(Dispatchers.Main) {
                val parsed = container.commandParser.parse(text, language.toCommandLanguage())
                val prefs = runCatching { container.settingsRepository.settings.first() }.getOrNull()
                val result = container.deviceCommandRunner.run(parsed, prefs?.requireConfirmationForSensitive ?: true)
                // The ongoing notification is mandatory on Android; these switches control the extras.
                report(
                    result.resultMessage,
                    toast = prefs?.notificationsEnabled ?: true,
                    update = prefs?.persistentServiceNotification ?: true
                )
                container.ttsEngine.speak(result.resultMessage.replace("مرسانا", "دستیار"), result.language)
                runCatching {
                    if (container.settingsRepository.settings.first().saveCommandHistory) {
                        container.commandRepository.recordCommand(result)
                    }
                }
            }
        }
        scope.launch { engine.start() }
    }

    private fun report(message: String, toast: Boolean = true, update: Boolean = true) {
        Handler(Looper.getMainLooper()).post {
            if (!_serviceState.value.isRunning) return@post
            runCatching {
                if (update) getSystemService(NotificationManager::class.java)
                    .notify(AppConfig.SERVICE_NOTIFICATION_ID, buildServiceNotification(this, message))
                if (toast) Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun startForegroundSafely(): Boolean {
        return try {
            val notification = buildServiceNotification(this)
            val micGranted = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED
            // Background microphone access needs the "microphone" service type (Android 11+).
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && micGranted) {
                startForeground(AppConfig.SERVICE_NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(
                    AppConfig.SERVICE_NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
                )
            } else {
                startForeground(AppConfig.SERVICE_NOTIFICATION_ID, notification)
            }
            true
        } catch (t: Throwable) {
            _serviceState.value = VoiceServiceRuntimeState(
                isRunning = false,
                startedAtMillis = 0L,
                lastStopReason = "START_FAILED",
                errorMessage = t.message ?: "Foreground service start failed"
            )
            false
        }
    }

    private fun stopServiceGracefully(reason: String, voiceControllerIsEmergency: Boolean) {
        _serviceState.value = VoiceServiceRuntimeState(
            isRunning = false,
            startedAtMillis = 0L,
            lastStopReason = reason,
            errorMessage = if (voiceControllerIsEmergency) null else _serviceState.value.errorMessage
        )
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        stopSelf()
    }

    override fun onDestroy() {
        if (_serviceState.value.isRunning) {
            _serviceState.value = VoiceServiceRuntimeState(
                isRunning = false,
                startedAtMillis = 0L,
                lastStopReason = "DESTROYED"
            )
            (application as? MersanaApplication)?.container?.voiceController?.onServiceStopped()
        }
        (application as? MersanaApplication)?.container?.wakeWordEngine?.stop()
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private val _serviceState = MutableStateFlow(VoiceServiceRuntimeState())
        val serviceState: StateFlow<VoiceServiceRuntimeState> = _serviceState.asStateFlow()

        fun ensureNotificationChannel(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                    ?: return
                val channel = NotificationChannel(
                    AppConfig.NOTIFICATION_CHANNEL_ID,
                    context.getString(R.string.notification_channel_name),
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = context.getString(R.string.notification_channel_description)
                    setShowBadge(false)
                }
                manager.createNotificationChannel(channel)
            }
        }

        fun buildServiceNotification(context: Context, message: String? = null): Notification {
            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val openPendingIntent = PendingIntent.getActivity(
                context,
                10,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val stopIntent = Intent(context, VoiceForegroundService::class.java).apply {
                action = AppConfig.ACTION_EMERGENCY_STOP
            }
            val stopPendingIntent = PendingIntent.getService(
                context,
                20,
                stopIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            return NotificationCompat.Builder(context, AppConfig.NOTIFICATION_CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(context.getString(R.string.notification_service_title))
                .setContentText(message ?: context.getString(R.string.notification_service_text))
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setContentIntent(openPendingIntent)
                .addAction(
                    android.R.drawable.ic_menu_close_clear_cancel,
                    context.getString(R.string.notification_action_stop),
                    stopPendingIntent
                )
                .build()
        }

        fun startService(context: Context): Boolean {
            return runCatching {
                val intent = Intent(context, VoiceForegroundService::class.java).apply {
                    action = AppConfig.ACTION_START_SERVICE
                }
                ContextCompat.startForegroundService(context, intent)
                true
            }.getOrDefault(false)
        }

        fun stopService(context: Context, emergency: Boolean = false) {
            val intent = Intent(context, VoiceForegroundService::class.java).apply {
                action = if (emergency) AppConfig.ACTION_EMERGENCY_STOP else AppConfig.ACTION_STOP_SERVICE
            }
            if (_serviceState.value.isRunning) {
                context.startService(intent)
            } else if (emergency) {
                _serviceState.value = VoiceServiceRuntimeState(
                    isRunning = false,
                    startedAtMillis = 0L,
                    lastStopReason = "EMERGENCY_STOP"
                )
            }
        }

        internal fun resetStateForTest(state: VoiceServiceRuntimeState = VoiceServiceRuntimeState()) {
            _serviceState.value = state
        }
    }
}
