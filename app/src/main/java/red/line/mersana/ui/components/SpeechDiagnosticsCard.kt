package red.line.mersana.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import red.line.mersana.speech.SpeechDiagnostics
import red.line.mersana.ui.theme.LocalMersanaSemanticColors

/**
 * Local-only STT & AudioRecord diagnostic card for troubleshooting microphone capture
 * and Vosk recognition in real time. No audio or text ever leaves the device.
 */
@Composable
fun SpeechDiagnosticsCard(
    diagnostics: SpeechDiagnostics,
    micPermissionGranted: Boolean,
    isRtl: Boolean,
    modifier: Modifier = Modifier
) {
    val semantic = LocalMersanaSemanticColors.current
    val rateDisplay = when {
        diagnostics.hardwareSampleRateHz <= 0 -> "${diagnostics.voskSampleRateHz} Hz (target)"
        diagnostics.isResamplingActive -> "${diagnostics.hardwareSampleRateHz} Hz → ${diagnostics.voskSampleRateHz} Hz"
        else -> "${diagnostics.hardwareSampleRateHz} Hz"
    }

    MersanaSectionCard(modifier = modifier.testTag("speech_diagnostics_card")) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.BugReport,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (isRtl) "عیب‌یابی محلی صوت و Vosk" else "Local Audio & Vosk Diagnostics",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = if (isRtl) "فقط محلی روی گوشی • بدون ارسال آنلاین" else "On-device only • Nothing sent online",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f))
        Spacer(modifier = Modifier.height(8.dp))

        DiagnosticRow(
            label = if (isRtl) "مجوز میکروفون" else "Mic Permission",
            value = if (micPermissionGranted) "GRANTED" else "DENIED",
            valueColor = if (micPermissionGranted) semantic.activeFg else semantic.dangerFg
        )
        DiagnosticRow(
            label = if (isRtl) "وضعیت AudioRecord" else "AudioRecord State",
            value = "${diagnostics.audioRecordState} (${diagnostics.audioSourceName})",
            valueColor = if (diagnostics.audioRecordState == "RECORDING") semantic.activeFg else MaterialTheme.colorScheme.onSurface
        )
        DiagnosticRow(
            label = if (isRtl) "بارگذاری مدل" else "Model Load",
            value = diagnostics.modelLoadStatus,
            valueColor = when (diagnostics.modelLoadStatus) {
                "LOADED" -> semantic.activeFg
                "FAILED", "INVALID", "MISSING" -> semantic.dangerFg
                else -> MaterialTheme.colorScheme.onSurface
            }
        )
        DiagnosticRow(
            label = if (isRtl) "زبان مدل فعال" else "Active Language",
            value = diagnostics.activeLanguageCode.uppercase()
        )
        DiagnosticRow(
            label = if (isRtl) "نرخ نمونه‌برداری" else "Sample Rate",
            value = rateDisplay
        )
        DiagnosticRow(
            label = if (isRtl) "بایت‌های میکروفون" else "Mic Bytes Read",
            value = diagnostics.bytesReceivedFromMic.toString()
        )
        DiagnosticRow(
            label = if (isRtl) "فریم‌های ارسالی Vosk" else "Frames → Vosk",
            value = "${diagnostics.framesSentToVosk} (${diagnostics.bytesSentToVosk} B)"
        )
        DiagnosticRow(
            label = if (isRtl) "آخرین وضعیت Recognizer" else "Recognizer Status",
            value = diagnostics.lastRecognizerStatus
        )
        DiagnosticRow(
            label = if (isRtl) "آخرین Partial" else "Last Partial",
            value = diagnostics.lastPartialText.ifBlank { "—" }
        )
        DiagnosticRow(
            label = if (isRtl) "آخرین Final" else "Last Final",
            value = diagnostics.lastFinalText.ifBlank { "—" }
        )
        DiagnosticRow(
            label = if (isRtl) "آخرین خطای واقعی" else "Last Real Error",
            value = diagnostics.lastError.ifBlank { if (isRtl) "بدون خطا" else "None" },
            valueColor = if (diagnostics.lastError.isNotBlank()) semantic.dangerFg else semantic.activeFg
        )
    }
}

@Composable
private fun DiagnosticRow(
    label: String,
    value: String,
    valueColor: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurface
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(26.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(0.48f)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Medium,
            color = valueColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(0.52f)
        )
    }
}
