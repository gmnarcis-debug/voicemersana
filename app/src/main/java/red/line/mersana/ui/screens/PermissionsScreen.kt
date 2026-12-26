package red.line.mersana.ui.screens

import android.Manifest
import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import red.line.mersana.permissions.PermissionSnapshot
import red.line.mersana.permissions.RootStatus
import red.line.mersana.ui.components.MersanaSectionCard
import red.line.mersana.ui.components.StatusPill
import red.line.mersana.ui.theme.LocalMersanaSemanticColors
import red.line.mersana.ui.theme.MersanaStrings

@Composable
fun PermissionsScreen(
    strings: MersanaStrings,
    permissions: PermissionSnapshot,
    onRefresh: () -> Unit,
    onStartService: () -> Unit,
    onStopService: () -> Unit,
    accessibilityIntentProvider: () -> Intent,
    notificationIntentProvider: () -> Intent,
    appDetailsIntentProvider: () -> Intent,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val semantic = LocalMersanaSemanticColors.current

    val micLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { onRefresh() }

    val notificationLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { onRefresh() }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = strings.navPermissions,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground
                )
                OutlinedButton(
                    onClick = onRefresh,
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("refresh_permissions_button"),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(strings.refreshStatus)
                }
            }
        }

        // Microphone
        item {
            PermissionRowCard(
                icon = Icons.Rounded.Mic,
                title = strings.microphoneTitle,
                description = strings.microphoneDesc,
                statusLabel = if (permissions.microphoneGranted) strings.active else strings.inactive,
                statusColor = if (permissions.microphoneGranted) semantic.activeFg else semantic.inactiveFg,
                statusBg = if (permissions.microphoneGranted) semantic.activeBg else semantic.inactiveBg,
                actionLabel = if (permissions.microphoneGranted) strings.openSettings else strings.requestPermission,
                actionTestTag = "permission_mic_button",
                onAction = {
                    if (permissions.microphoneGranted) {
                        runCatching { context.startActivity(appDetailsIntentProvider()) }
                    } else {
                        micLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    }
                }
            )
        }

        // Notifications
        item {
            PermissionRowCard(
                icon = Icons.Rounded.Notifications,
                title = strings.notificationsTitle,
                description = strings.notificationsDesc,
                statusLabel = if (permissions.notificationsGranted) strings.active else strings.inactive,
                statusColor = if (permissions.notificationsGranted) semantic.activeFg else semantic.deferredFg,
                statusBg = if (permissions.notificationsGranted) semantic.activeBg else semantic.deferredBg,
                actionLabel = if (permissions.notificationsGranted) strings.openSettings else strings.requestPermission,
                actionTestTag = "permission_notifications_button",
                onAction = {
                    if (!permissions.notificationsGranted && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } else {
                        runCatching { context.startActivity(notificationIntentProvider()) }
                    }
                }
            )
        }

        // Accessibility
        item {
            PermissionRowCard(
                icon = Icons.Rounded.AccessibilityNew,
                title = strings.accessibilityLabel,
                description = strings.accessibilityDesc,
                statusLabel = if (permissions.accessibilityEnabled) strings.connected else strings.disconnected,
                statusColor = if (permissions.accessibilityEnabled) semantic.activeFg else semantic.inactiveFg,
                statusBg = if (permissions.accessibilityEnabled) semantic.activeBg else semantic.inactiveBg,
                actionLabel = strings.openSettings,
                actionTestTag = "permission_accessibility_button",
                onAction = {
                    runCatching { context.startActivity(accessibilityIntentProvider()) }
                }
            )
        }

        // Background Foreground Service
        item {
            PermissionRowCard(
                icon = Icons.Rounded.GraphicEq,
                title = strings.backgroundServiceTitle,
                description = strings.backgroundServiceDesc,
                statusLabel = if (permissions.backgroundServiceActive) strings.active else strings.inactive,
                statusColor = if (permissions.backgroundServiceActive) semantic.activeFg else semantic.inactiveFg,
                statusBg = if (permissions.backgroundServiceActive) semantic.activeBg else semantic.inactiveBg,
                actionLabel = if (permissions.backgroundServiceActive) strings.stopService else strings.startService,
                actionTestTag = "permission_service_button",
                onAction = {
                    if (permissions.backgroundServiceActive) onStopService() else onStartService()
                }
            )
        }

        // Root (passive check only)
        item {
            val detected = permissions.rootStatus == RootStatus.ROOT_BINARY_DETECTED
            MersanaSectionCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AdminPanelSettings,
                            contentDescription = strings.rootLabel,
                            tint = if (detected) semantic.deferredFg else semantic.inactiveFg,
                            modifier = Modifier.size(22.dp)
                        )
                        Text(
                            text = strings.rootLabel,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    StatusPill(
                        label = if (detected) strings.rootDetectedOptional else strings.notRootedOptional,
                        textColor = if (detected) semantic.deferredFg else semantic.inactiveFg,
                        containerColor = if (detected) semantic.deferredBg else semantic.inactiveBg
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = strings.rootDesc,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (detected && !permissions.rootBinaryPath.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = permissions.rootBinaryPath,
                        style = MaterialTheme.typography.labelSmall,
                        color = semantic.deferredFg
                    )
                }
            }
        }
    }
}

@Composable
private fun PermissionRowCard(
    icon: ImageVector,
    title: String,
    description: String,
    statusLabel: String,
    statusColor: Color,
    statusBg: Color,
    actionLabel: String,
    actionTestTag: String,
    onAction: () -> Unit
) {
    MersanaSectionCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = statusColor,
                    modifier = Modifier.size(22.dp)
                )
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            StatusPill(
                label = statusLabel,
                textColor = statusColor,
                containerColor = statusBg
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = description,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(12.dp))
        Button(
            onClick = onAction,
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag(actionTestTag),
            shape = RoundedCornerShape(12.dp)
        ) {
            Text(actionLabel)
        }
    }
}
