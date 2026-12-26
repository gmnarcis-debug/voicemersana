package red.line.mersana.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.PauseCircleOutline
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import red.line.mersana.speech.ModelDownloadState
import red.line.mersana.speech.SpeechLanguage
import red.line.mersana.speech.VoskModelInfo
import red.line.mersana.ui.theme.LocalMersanaSemanticColors

/**
 * Independent, Light-Minimal-matched card for downloading, verifying, tracking OS DownloadManager
 * progress (queued/downloading/paused/verifying/installing/installed/cancelled/error), cancelling,
 * retrying, or deleting an official Vosk offline speech model.
 */
@Composable
fun SpeechModelDownloadCard(
    language: SpeechLanguage,
    modelInfo: VoskModelInfo,
    downloadState: ModelDownloadState,
    isRtl: Boolean,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onRequestDelete: () -> Unit,
    modifier: Modifier = Modifier
) {
    val semantic = LocalMersanaSemanticColors.current
    val isInstalled = modelInfo.isInstalled && modelInfo.isValid
    val effectiveState = if (isInstalled &&
        downloadState !is ModelDownloadState.Queued &&
        downloadState !is ModelDownloadState.Downloading &&
        downloadState !is ModelDownloadState.Paused &&
        downloadState !is ModelDownloadState.Verifying &&
        downloadState !is ModelDownloadState.Installing
    ) {
        ModelDownloadState.Installed(modelInfo)
    } else {
        downloadState
    }

    val (statusLabel, statusFg, statusBg) = when (effectiveState) {
        is ModelDownloadState.Installed -> Triple(
            if (isRtl) "نصب‌شده" else "Installed",
            semantic.activeFg,
            semantic.activeBg
        )
        is ModelDownloadState.CheckingStorage -> Triple(
            if (isRtl) "بررسی حافظه..." else "Checking storage...",
            semantic.deferredFg,
            semantic.deferredBg
        )
        is ModelDownloadState.Queued -> Triple(
            if (isRtl) "در صف دانلود" else "Queued",
            semantic.deferredFg,
            semantic.deferredBg
        )
        is ModelDownloadState.Downloading -> Triple(
            if (isRtl) "در حال دانلود (${effectiveState.progressPercent}%)"
            else "Downloading (${effectiveState.progressPercent}%)",
            semantic.activeFg,
            semantic.activeBg
        )
        is ModelDownloadState.Paused -> Triple(
            if (isRtl) "متوقف‌شده (${effectiveState.progressPercent}%)"
            else "Paused (${effectiveState.progressPercent}%)",
            semantic.deferredFg,
            semantic.deferredBg
        )
        is ModelDownloadState.Verifying -> Triple(
            if (isRtl) "بررسی SHA-256..." else "Verifying SHA-256...",
            semantic.deferredFg,
            semantic.deferredBg
        )
        is ModelDownloadState.Installing -> Triple(
            if (isRtl) "در حال نصب..." else "Installing...",
            semantic.deferredFg,
            semantic.deferredBg
        )
        is ModelDownloadState.Cancelled -> Triple(
            if (isRtl) "لغو شد" else "Cancelled",
            semantic.inactiveFg,
            semantic.inactiveBg
        )
        is ModelDownloadState.Error -> Triple(
            if (isRtl) "خطا" else "Error",
            semantic.dangerFg,
            semantic.dangerBg
        )
        is ModelDownloadState.NotDownloaded -> Triple(
            if (isRtl) "دانلود نشده" else "Not Downloaded",
            semantic.inactiveFg,
            semantic.inactiveBg
        )
    }

    MersanaSectionCard(
        modifier = modifier.testTag("model_card_${language.code}")
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (isRtl) language.modelTitleFa else language.modelTitleEn,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(8.dp))
            StatusPill(
                label = statusLabel,
                textColor = statusFg,
                containerColor = statusBg,
                modifier = Modifier.testTag("model_status_pill_${language.code}")
            )
        }

        Spacer(modifier = Modifier.height(8.dp))

        Text(
            text = language.recommendedModelName,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = if (isRtl) {
                "زبان: ${language.displayNameFa} • حجم تقریبی: ${language.approxZipSizeMb} مگابایت • منبع: ${language.sourceName}"
            } else {
                "Language: ${language.displayNameEn} • Approx size: ${language.approxZipSizeMb} MB • Source: ${language.sourceName}"
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        if (effectiveState is ModelDownloadState.Installed) {
            val installedMb = effectiveState.modelInfo.sizeBytes / (1024.0 * 1024.0)
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    tint = semantic.activeFg,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = if (isRtl) "آماده تشخیص کاملاً آفلاین (${String.format("%.1f", installedMb)} MB روی گوشی)"
                    else "Ready for offline recognition (${String.format("%.1f", installedMb)} MB stored)",
                    style = MaterialTheme.typography.bodyMedium,
                    color = semantic.activeFg
                )
            }
        }

        if (effectiveState is ModelDownloadState.Queued) {
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Schedule,
                    contentDescription = null,
                    tint = semantic.deferredFg,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = if (isRtl) "درخواست در سرویس دانلود اندروید ثبت شد و در صف است."
                    else "Queued in Android DownloadManager.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        if (effectiveState is ModelDownloadState.Downloading) {
            val receivedMb = effectiveState.bytesDownloaded / (1024.0 * 1024.0)
            val totalMb = effectiveState.totalBytes / (1024.0 * 1024.0)
            val speedLabel = formatDownloadSpeed(effectiveState.bytesPerSecond)
            Spacer(modifier = Modifier.height(10.dp))
            LinearProgressIndicator(
                progress = { (effectiveState.progressPercent / 100f).coerceIn(0f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(7.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .testTag("model_progress_${language.code}"),
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.primaryContainer
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${String.format("%.1f", receivedMb)} / ${String.format("%.1f", totalMb)} MB" +
                        if (speedLabel != null) " • $speedLabel" else "",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "${effectiveState.progressPercent}%",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }

        if (effectiveState is ModelDownloadState.Paused) {
            val receivedMb = effectiveState.bytesDownloaded / (1024.0 * 1024.0)
            val totalMb = effectiveState.totalBytes / (1024.0 * 1024.0)
            Spacer(modifier = Modifier.height(10.dp))
            LinearProgressIndicator(
                progress = { (effectiveState.progressPercent / 100f).coerceIn(0f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(7.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .testTag("model_progress_${language.code}"),
                color = semantic.deferredFg,
                trackColor = semantic.deferredBg
            )
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.PauseCircleOutline,
                    contentDescription = null,
                    tint = semantic.deferredFg,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = "${effectiveState.reasonMessage} (${String.format("%.1f", receivedMb)} / ${String.format("%.1f", totalMb)} MB)",
                    style = MaterialTheme.typography.labelSmall,
                    color = semantic.deferredFg
                )
            }
        }

        if (effectiveState is ModelDownloadState.Verifying ||
            effectiveState is ModelDownloadState.Installing ||
            effectiveState is ModelDownloadState.CheckingStorage
        ) {
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = statusLabel,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        if (effectiveState is ModelDownloadState.Error) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = effectiveState.message,
                style = MaterialTheme.typography.bodyMedium,
                color = semantic.dangerFg,
                modifier = Modifier.testTag("model_error_${language.code}")
            )
        }

        if (effectiveState is ModelDownloadState.Cancelled) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = effectiveState.message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Spacer(modifier = Modifier.height(12.dp))

        when (effectiveState) {
            is ModelDownloadState.Queued,
            is ModelDownloadState.Downloading,
            is ModelDownloadState.Paused,
            is ModelDownloadState.CheckingStorage -> {
                OutlinedButton(
                    onClick = onCancel,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("cancel_download_${language.code}"),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.2.dp, MaterialTheme.colorScheme.primary),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.primary
                    )
                ) {
                    Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (isRtl) "لغو دانلود" else "Cancel Download")
                }
            }
            is ModelDownloadState.Verifying,
            is ModelDownloadState.Installing -> {
                Button(
                    onClick = {},
                    enabled = false,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(statusLabel)
                }
            }
            is ModelDownloadState.Installed -> {
                OutlinedButton(
                    onClick = onRequestDelete,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("delete_model_${language.code}"),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                ) {
                    Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (isRtl) "حذف مدل ${language.displayNameFa}" else "Delete ${language.displayNameEn} Model",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            is ModelDownloadState.Error -> {
                Button(
                    onClick = onDownload,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("retry_download_${language.code}"),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    )
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (isRtl) "تلاش مجدد" else "Retry Download")
                }
            }
            else -> {
                val buttonLabel = if (isRtl) {
                    if (language == SpeechLanguage.FA) "دانلود مدل فارسی" else "دانلود مدل انگلیسی"
                } else {
                    if (language == SpeechLanguage.FA) "Download Persian Model" else "Download English Model"
                }
                Button(
                    onClick = onDownload,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("download_model_${language.code}"),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    )
                ) {
                    Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(buttonLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

private fun formatDownloadSpeed(bytesPerSecond: Long?): String? {
    if (bytesPerSecond == null || bytesPerSecond <= 0L) return null
    val kbPerSec = bytesPerSecond / 1024.0
    return if (kbPerSec >= 1024.0) {
        "${String.format("%.1f", kbPerSec / 1024.0)} MB/s"
    } else {
        "${String.format("%.0f", kbPerSec)} KB/s"
    }
}
