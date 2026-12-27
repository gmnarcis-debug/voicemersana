package red.line.mersana.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.AdminPanelSettings
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import red.line.mersana.commands.CommandModel
import red.line.mersana.commands.ExecutionStatus
import red.line.mersana.core.AssistantState
import red.line.mersana.core.VoiceEngineStatus
import red.line.mersana.domain.model.AppSettings
import red.line.mersana.domain.model.ThemeMode
import red.line.mersana.permissions.PermissionSnapshot
import red.line.mersana.permissions.RootStatus
import red.line.mersana.service.VoiceServiceRuntimeState
import red.line.mersana.ui.DryRunFeedback
import red.line.mersana.ui.components.MersanaSectionCard
import red.line.mersana.ui.components.MersanaStatusTile
import red.line.mersana.ui.components.StatusPill
import red.line.mersana.ui.components.ThemePickerSheet
import red.line.mersana.ui.theme.LocalMersanaSemanticColors
import red.line.mersana.ui.theme.MersanaStrings

@Composable
fun HomeScreen(
    strings: MersanaStrings,
    settings: AppSettings,
    permissions: PermissionSnapshot,
    voiceStatus: VoiceEngineStatus,
    serviceState: VoiceServiceRuntimeState,
    latestCommand: CommandModel?,
    feedback: DryRunFeedback?,
    onStartService: () -> Unit,
    onEmergencyStop: () -> Unit,
    onValidateCommand: (String) -> Unit,
    onDismissFeedback: () -> Unit,
    onNavigatePermissions: () -> Unit,
    onNavigateHistory: () -> Unit,
    onNavigateSettings: () -> Unit,
    onNavigateAbout: () -> Unit,
    onSelectTheme: (ThemeMode) -> Unit,
    recognitionState: red.line.mersana.speech.SpeechRecognitionState,
    onStartRecording: () -> Unit,
    onStopRecording: () -> Unit,
    onRefreshPermissions: () -> Unit,
    onOpenSpeech: () -> Unit,
    onOpenGuide: () -> Unit,
    onOpenRoutines: () -> Unit,
    modifier: Modifier = Modifier
) {
    val semantic = LocalMersanaSemanticColors.current
    var showValidatorDialog by remember { mutableStateOf(false) }
    var showThemeSheet by remember { mutableStateOf(false) }
    var commandInput by remember { mutableStateOf("") }

    val pulseTransition = rememberInfiniteTransition(label = "core_pulse")
    val pulseAlpha by pulseTransition.animateFloat(
        initialValue = 0.78f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1600, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_alpha"
    )

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Clean, uncluttered header
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.mersana_icon_fg_1798265975132),
                        contentDescription = strings.appName,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(14.dp))
                    )
                    Column {
                        Text(
                            text = strings.appName,
                            style = MaterialTheme.typography.headlineSmall,
                            color = MaterialTheme.colorScheme.onBackground,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (settings.showOfflineGuardBadge) {
                        StatusPill(
                            label = strings.offlineBadge,
                            textColor = semantic.activeFg,
                            containerColor = semantic.activeBg,
                            modifier = Modifier.testTag("offline_status_badge")
                        )
                    }
                    IconButton(
                        onClick = { showThemeSheet = true },
                        modifier = Modifier.testTag("open_theme_picker_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Palette,
                            contentDescription = if (strings.isRtl) "انتخاب تم" else "Choose theme",
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }

        item {
            RecorderCard(recognitionState, strings.isRtl, permissions.microphoneGranted,
                onStartRecording, onStopRecording, onRefreshPermissions, onOpenSpeech)
        }

        item {
            androidx.compose.material3.FilledTonalButton(onOpenGuide, Modifier.fillMaxWidth().height(52.dp).testTag("guide_button")) {
                Text(if (strings.isRtl) "راهنمای استفاده از برنامه" else "How to use")
            }
        }

        item {
            OutlinedButton(onOpenRoutines, Modifier.fillMaxWidth().height(52.dp)) {
                Text(if (strings.isRtl) "فرمان‌های شخصی" else "Personal commands")
            }
        }

        // Hero Assistant Core Card (crisp white surface with subtle elevation in Minimal Light)
        item {
            val isRunning = serviceState.isRunning
            val isEmergencyStopped = voiceStatus.assistantState == AssistantState.EMERGENCY_STOPPED
            val heroStatusLabel = when {
                isRunning -> strings.statusServiceActive
                isEmergencyStopped -> strings.statusEmergencyStopped
                else -> strings.statusIdle
            }
            val heroAccent = when {
                isRunning -> semantic.activeFg
                isEmergencyStopped -> semantic.dangerFg
                else -> semantic.deferredFg
            }
            val heroBg = when {
                isRunning -> semantic.activeBg
                isEmergencyStopped -> semantic.dangerBg
                else -> semantic.deferredBg
            }

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = if (semantic.isLight) 3.dp else 0.dp,
                border = BorderStroke(
                    1.dp,
                    if (isRunning) semantic.activeFg.copy(alpha = 0.45f)
                    else MaterialTheme.colorScheme.outline
                )
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier.size(124.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.mersana_hero_core_1798265973068),
                            contentDescription = strings.assistantStatusTitle,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(124.dp)
                                .clip(CircleShape)
                                .alpha(if (isRunning) pulseAlpha else 0.92f)
                        )
                        Surface(
                            shape = CircleShape,
                            color = Color.Black.copy(alpha = 0.52f),
                            modifier = Modifier.size(46.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = if (isRunning) Icons.Rounded.GraphicEq else Icons.Rounded.MicOff,
                                    contentDescription = heroStatusLabel,
                                    tint = if (isRunning) Color(0xFF4ADE80) else Color.White,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        }
                    }

                    StatusPill(
                        label = heroStatusLabel,
                        textColor = heroAccent,
                        containerColor = heroBg,
                        modifier = Modifier.testTag("hero_assistant_status")
                    )

                    Text(
                        text = strings.wakeWordLabel,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.SemiBold
                    )

                    // Primary action buttons
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = onStartService,
                            modifier = Modifier
                                .weight(1f)
                                .height(50.dp)
                                .testTag("activate_assistant_button"),
                            shape = RoundedCornerShape(14.dp),
                            enabled = !isRunning,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            )
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = strings.activateAssistant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        OutlinedButton(
                            onClick = onEmergencyStop,
                            modifier = Modifier
                                .weight(1f)
                                .height(50.dp)
                                .testTag("emergency_stop_button"),
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.2.dp, MaterialTheme.colorScheme.primary),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = MaterialTheme.colorScheme.primary
                            )
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Stop,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = strings.emergencyStop,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        // Inline dry-run validation feedback banner
        item {
            AnimatedVisibility(visible = feedback != null) {
                feedback?.let { fb ->
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("validation_feedback_banner"),
                        shape = RoundedCornerShape(16.dp),
                        color = if (fb.isError) semantic.dangerBg else semantic.deferredBg,
                        border = BorderStroke(
                            1.dp,
                            if (fb.isError) semantic.dangerFg.copy(alpha = 0.45f)
                            else semantic.deferredFg.copy(alpha = 0.45f)
                        )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = fb.title,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (fb.isError) semantic.dangerFg else semantic.deferredFg
                                )
                                Text(
                                    text = fb.message,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            TextButton(onClick = onDismissFeedback) {
                                Text("OK")
                            }
                        }
                    }
                }
            }
        }

        // 2x2 Status Grid
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    MersanaStatusTile(
                        title = strings.voiceServiceLabel,
                        statusText = if (serviceState.isRunning) strings.active else strings.inactive,
                        icon = Icons.Rounded.GraphicEq,
                        accentColor = if (serviceState.isRunning) semantic.activeFg else semantic.inactiveFg,
                        accentBg = if (serviceState.isRunning) semantic.activeBg else semantic.inactiveBg,
                        onClick = onNavigatePermissions,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("tile_voice_service")
                    )
                    MersanaStatusTile(
                        title = strings.essentialPermsLabel,
                        statusText = if (permissions.essentialPermissionsReady) strings.ready else strings.incomplete,
                        icon = Icons.Rounded.Shield,
                        accentColor = if (permissions.essentialPermissionsReady) semantic.activeFg else semantic.deferredFg,
                        accentBg = if (permissions.essentialPermissionsReady) semantic.activeBg else semantic.deferredBg,
                        onClick = onNavigatePermissions,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("tile_permissions")
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    MersanaStatusTile(
                        title = strings.accessibilityLabel,
                        statusText = if (permissions.accessibilityEnabled) strings.connected else strings.disconnected,
                        icon = Icons.Rounded.AccessibilityNew,
                        accentColor = if (permissions.accessibilityEnabled) semantic.activeFg else semantic.inactiveFg,
                        accentBg = if (permissions.accessibilityEnabled) semantic.activeBg else semantic.inactiveBg,
                        onClick = onNavigatePermissions,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("tile_accessibility")
                    )
                    val rootDetected = permissions.rootStatus == RootStatus.ROOT_BINARY_DETECTED
                    MersanaStatusTile(
                        title = strings.rootLabel,
                        statusText = if (rootDetected) strings.rootDetectedOptional else strings.notRootedOptional,
                        icon = Icons.Rounded.AdminPanelSettings,
                        accentColor = if (rootDetected) semantic.deferredFg else semantic.inactiveFg,
                        accentBg = if (rootDetected) semantic.deferredBg else semantic.inactiveBg,
                        onClick = onNavigatePermissions,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("tile_root")
                    )
                }
            }
        }

        // Last command + dry-run validator launcher
        item {
            MersanaSectionCard(modifier = Modifier.testTag("last_command_card")) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = strings.lastCommandTitle,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Icon(
                        imageVector = Icons.Rounded.Security,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(modifier = Modifier.height(10.dp))
                if (latestCommand == null) {
                    Text(
                        text = strings.noCommandsYet,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    val statusColor = when (latestCommand.executionStatus) {
                        ExecutionStatus.REJECTED, ExecutionStatus.FAILED -> semantic.dangerFg
                        ExecutionStatus.DEFERRED, ExecutionStatus.REQUIRES_CONFIRMATION -> semantic.deferredFg
                        ExecutionStatus.SUCCESS -> semantic.activeFg
                        ExecutionStatus.PENDING -> semantic.inactiveFg
                    }
                    Text(
                        text = latestCommand.originalText,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "${strings.lastResultTitle}: ${latestCommand.resultMessage}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = statusColor
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedButton(
                    onClick = { showValidatorDialog = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("open_validator_dialog_button"),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Terminal,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = strings.testValidationButton,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // Quick Access row
        item {
            MersanaSectionCard {
                Text(
                    text = strings.quickAccessTitle,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedButton(
                        onClick = onNavigateHistory,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("quick_history_button"),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp)
                    ) {
                        Icon(Icons.Rounded.History, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(strings.navHistory, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton(
                        onClick = onNavigateSettings,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("quick_settings_button"),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp)
                    ) {
                        Icon(Icons.Rounded.Settings, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(strings.navSettings, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton(
                        onClick = onNavigateAbout,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("quick_about_button"),
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp)
                    ) {
                        Icon(Icons.Rounded.Info, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(strings.navAbout, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }

    if (showValidatorDialog) {
        AlertDialog(
            onDismissRequest = { showValidatorDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text(strings.testValidationDialogTitle) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = strings.testValidationNotice,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = commandInput,
                        onValueChange = { commandInput = it },
                        placeholder = { Text(strings.testValidationHint) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("validator_input_field")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onValidateCommand(commandInput)
                        commandInput = ""
                        showValidatorDialog = false
                    },
                    modifier = Modifier.testTag("validator_submit_button")
                ) {
                    Text(strings.submitValidation)
                }
            },
            dismissButton = {
                TextButton(onClick = { showValidatorDialog = false }) {
                    Text(strings.cancel)
                }
            }
        )
    }

    if (showThemeSheet) {
        ThemePickerSheet(
            selectedTheme = settings.themeMode,
            isRtl = strings.isRtl,
            onSelectTheme = { mode -> onSelectTheme(mode) },
            onDismiss = { showThemeSheet = false }
        )
    }
}
