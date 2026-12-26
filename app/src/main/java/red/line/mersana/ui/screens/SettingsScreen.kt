package red.line.mersana.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import red.line.mersana.commands.CommandLanguage
import red.line.mersana.core.AppConfig
import red.line.mersana.domain.model.AppSettings
import red.line.mersana.domain.model.ThemeMode
import red.line.mersana.ui.components.MersanaSectionCard
import red.line.mersana.ui.components.ThemeSwatchList
import red.line.mersana.ui.theme.MersanaStrings

@Composable
fun SettingsScreen(
    strings: MersanaStrings,
    settings: AppSettings,
    onSelectLanguage: (CommandLanguage) -> Unit,
    onSelectTheme: (ThemeMode) -> Unit,
    onToggleNotifications: (Boolean) -> Unit,
    onToggleSaveHistory: (Boolean) -> Unit,
    onToggleOfflineBadge: (Boolean) -> Unit,
    onToggleRequireConfirmation: (Boolean) -> Unit,
    onTogglePersistentNotification: (Boolean) -> Unit,
    onNavigateAbout: () -> Unit,
    modifier: Modifier = Modifier
) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text(
                text = strings.settingsTitle,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground
            )
        }

        // Language selector
        item {
            MersanaSectionCard {
                Text(
                    text = strings.languageSection,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (settings.language == CommandLanguage.FA) {
                        Button(
                            onClick = { onSelectLanguage(CommandLanguage.FA) },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("language_fa_button"),
                            shape = RoundedCornerShape(12.dp)
                        ) { Text(strings.persian) }
                        OutlinedButton(
                            onClick = { onSelectLanguage(CommandLanguage.EN) },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("language_en_button"),
                            shape = RoundedCornerShape(12.dp)
                        ) { Text(strings.english) }
                    } else {
                        OutlinedButton(
                            onClick = { onSelectLanguage(CommandLanguage.FA) },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("language_fa_button"),
                            shape = RoundedCornerShape(12.dp)
                        ) { Text(strings.persian) }
                        Button(
                            onClick = { onSelectLanguage(CommandLanguage.EN) },
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("language_en_button"),
                            shape = RoundedCornerShape(12.dp)
                        ) { Text(strings.english) }
                    }
                }
            }
        }

        // Appearance selector (5 live themes)
        item {
            MersanaSectionCard {
                Text(
                    text = strings.appearanceSection,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(10.dp))
                ThemeSwatchList(
                    selectedTheme = settings.themeMode,
                    isRtl = strings.isRtl,
                    onSelectTheme = onSelectTheme
                )
            }
        }

        // Privacy, Notification, Security & Service toggles
        item {
            MersanaSectionCard {
                Text(
                    text = strings.privacySecuritySection,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(8.dp))
                SettingsToggleRow(
                    label = strings.notificationsSetting,
                    checked = settings.notificationsEnabled,
                    onCheckedChange = onToggleNotifications,
                    testTag = "toggle_notifications"
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SettingsToggleRow(
                    label = strings.saveHistorySetting,
                    checked = settings.saveCommandHistory,
                    onCheckedChange = onToggleSaveHistory,
                    testTag = "toggle_save_history"
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SettingsToggleRow(
                    label = strings.showOfflineBadgeSetting,
                    checked = settings.showOfflineGuardBadge,
                    onCheckedChange = onToggleOfflineBadge,
                    testTag = "toggle_offline_badge"
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SettingsToggleRow(
                    label = strings.requireConfirmationSetting,
                    checked = settings.requireConfirmationForSensitive,
                    onCheckedChange = onToggleRequireConfirmation,
                    testTag = "toggle_require_confirmation"
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SettingsToggleRow(
                    label = strings.persistentNotificationSetting,
                    checked = settings.persistentServiceNotification,
                    onCheckedChange = onTogglePersistentNotification,
                    testTag = "toggle_persistent_notification"
                )
            }
        }

        // Version card + link to About
        item {
            MersanaSectionCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = strings.versionInfoLabel,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "${AppConfig.VERSION_NAME} (Build ${AppConfig.VERSION_CODE}) • ${AppConfig.APPLICATION_ID}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    OutlinedButton(
                        onClick = onNavigateAbout,
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("settings_about_button"),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(strings.navAbout)
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsToggleRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}
