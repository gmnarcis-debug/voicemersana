package red.line.mersana.permissions

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import red.line.mersana.accessibility.MersanaAccessibilityService
import red.line.mersana.service.VoiceForegroundService

/**
 * Checks real Android permission and service states and produces safe Settings navigation Intents.
 */
class PermissionManager(
    private val context: Context,
    private val rootManager: RootManager = RootManager()
) {

    fun isMicrophoneGranted(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun isNotificationsGranted(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED &&
                NotificationManagerCompat.from(context).areNotificationsEnabled()
        } else {
            NotificationManagerCompat.from(context).areNotificationsEnabled()
        }
    }

    fun isAccessibilityServiceEnabled(): Boolean {
        if (MersanaAccessibilityService.isConnected.value) return true
        val expectedComponent = "${context.packageName}/${MersanaAccessibilityService::class.java.name}"
        val enabledServices = runCatching {
            Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            )
        }.getOrNull() ?: return false

        return enabledServices.split(':')
            .any { it.equals(expectedComponent, ignoreCase = true) }
    }

    fun snapshot(): PermissionSnapshot {
        val (rootStatus, rootPath) = rootManager.detectRootStatus()
        return PermissionSnapshot(
            microphoneGranted = isMicrophoneGranted(),
            notificationsGranted = isNotificationsGranted(),
            accessibilityEnabled = isAccessibilityServiceEnabled(),
            backgroundServiceActive = VoiceForegroundService.serviceState.value.isRunning,
            rootStatus = rootStatus,
            rootBinaryPath = rootPath
        )
    }

    fun createAccessibilitySettingsIntent(): Intent =
        Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    fun createAppDetailsSettingsIntent(): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", context.packageName, null)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }

    fun createNotificationSettingsIntent(): Intent =
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
}
