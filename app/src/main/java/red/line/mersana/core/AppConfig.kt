package red.line.mersana.core

/**
 * Central, immutable identity and configuration constants for Mersana.
 * Strictly offline: contains no network endpoints, API keys, or cloud flags.
 */
object AppConfig {
    const val APP_NAME_FA = "مرسانا"
    const val APP_NAME_EN = "Mersana"
    const val APP_FULL_NAME = "Mersana – Offline Voice Assistant"
    const val APPLICATION_ID = "red.line.mersana"
    const val DEVELOPER_FA = "تیم نرم‌افزاری ردلاین سافت البرز"
    const val DEVELOPER_EN = "RedLine Soft Alborz Software Team"
    const val WAKE_WORD_FA = "مرسانا"
    const val WAKE_WORD_EN = "Mersana"

    const val VERSION_NAME = "1.0.0"
    const val VERSION_CODE = 1
    const val ARCHITECTURE_STAGE = 1

    const val OFFLINE_ONLY = true
    const val GENERATIVE_AI_ENABLED = false
    const val MODEL_DOWNLOAD_ONLY_NETWORK = true
    const val NETWORK_ACCESS_ALLOWED = false
    const val MAX_COMMAND_LENGTH = 256

    const val NOTIFICATION_CHANNEL_ID = "mersana_voice_service_channel"
    const val SERVICE_NOTIFICATION_ID = 1001
    const val ACTION_START_SERVICE = "red.line.mersana.action.START_SERVICE"
    const val ACTION_STOP_SERVICE = "red.line.mersana.action.STOP_SERVICE"
    const val ACTION_EMERGENCY_STOP = "red.line.mersana.action.EMERGENCY_STOP"

    const val DATABASE_NAME = "mersana_local.db"
    const val DATASTORE_NAME = "mersana_settings"
}
