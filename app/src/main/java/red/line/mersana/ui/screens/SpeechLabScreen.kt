package red.line.mersana.ui.screens

import android.Manifest
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.rounded.Clear
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import red.line.mersana.commands.ActionType
import red.line.mersana.commands.CommandModel
import red.line.mersana.permissions.PermissionSnapshot
import red.line.mersana.speech.ModelDownloadState
import red.line.mersana.speech.SpeechDiagnostics
import red.line.mersana.speech.SpeechLanguage
import red.line.mersana.speech.SpeechRecognitionState
import red.line.mersana.speech.SpeechResult
import red.line.mersana.speech.VoskModelInfo
import red.line.mersana.ui.DryRunFeedback
import red.line.mersana.ui.components.MersanaSectionCard
import red.line.mersana.ui.components.SpeechDiagnosticsCard
import red.line.mersana.ui.components.SpeechModelDownloadCard
import red.line.mersana.ui.components.StatusPill
import red.line.mersana.ui.theme.LocalMersanaSemanticColors
import red.line.mersana.ui.theme.MersanaStrings

@Composable
fun SpeechLabScreen(
    strings: MersanaStrings,
    permissions: PermissionSnapshot,
    activeLanguage: SpeechLanguage,
    modelStatuses: Map<SpeechLanguage, VoskModelInfo>,
    downloadStates: Map<SpeechLanguage, ModelDownloadState>,
    diagnostics: SpeechDiagnostics,
    recognitionState: SpeechRecognitionState,
    lastSpeechResult: SpeechResult?,
    parsedCommand: CommandModel?,
    modelMessage: DryRunFeedback?,
    isImportingModel: Boolean,
    onSelectLanguage: (SpeechLanguage) -> Unit,
    onSelectFaModel: (Boolean) -> Unit = {},
    onStartRecording: () -> Unit,
    onStopRecording: () -> Unit,
    onClearResult: () -> Unit,
    onDownloadModel: (SpeechLanguage) -> Unit,
    onCancelDownload: (SpeechLanguage) -> Unit,
    onRefreshDownloads: () -> Unit,
    onImportModel: (Uri, SpeechLanguage) -> Unit,
    onDeleteModel: (SpeechLanguage) -> Unit,
    onDismissModelMessage: () -> Unit,
    onRefreshPermissions: () -> Unit,
    modifier: Modifier = Modifier
) {
    val semantic = LocalMersanaSemanticColors.current
    val isRtl = strings.isRtl
    var modelToDelete by remember { mutableStateOf<SpeechLanguage?>(null) }

    val hasActiveDownload = downloadStates.values.any { state ->
        state is ModelDownloadState.Queued ||
            state is ModelDownloadState.Downloading ||
            state is ModelDownloadState.Paused ||
            state is ModelDownloadState.Verifying ||
            state is ModelDownloadState.Installing
    }

    LifecycleResumeEffect(Unit) {
        onRefreshDownloads()
        onPauseOrDispose { }
    }

    LaunchedEffect(hasActiveDownload) {
        if (hasActiveDownload) {
            while (true) {
                delay(1000L)
                onRefreshDownloads()
            }
        }
    }

    val modelPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            onImportModel(uri, activeLanguage)
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        onRefreshPermissions()
        if (granted) onStartRecording()
    }

    val activeModelInfo = modelStatuses[activeLanguage]
        ?: VoskModelInfo(activeLanguage, isInstalled = false, isValid = false)
    val isListening = recognitionState is SpeechRecognitionState.Listening
    val isLoadingModel = recognitionState is SpeechRecognitionState.LoadingModel
    val isProcessing = recognitionState is SpeechRecognitionState.Processing

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .testTag("speech_lab_screen"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Header
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = if (isRtl) "آزمایش گفتار آفلاین" else "Offline Speech Lab",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "Vosk Android • 16kHz PCM",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                StatusPill(
                    label = strings.offlineBadge,
                    textColor = semantic.activeFg,
                    containerColor = semantic.activeBg
                )
            }
        }

        // Exact privacy statement required by Stage 3 Amendment
        item {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("speech_privacy_notice"),
                shape = RoundedCornerShape(16.dp),
                color = semantic.activeBg,
                border = BorderStroke(1.dp, semantic.activeFg.copy(alpha = 0.25f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = null,
                        tint = semantic.activeFg,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = if (isRtl) {
                            "دانلود مدل فقط با درخواست شما انجام می‌شود. پس از نصب، تشخیص گفتار کاملاً آفلاین است و صدای شما به هیچ سروری ارسال نمی‌شود."
                        } else {
                            "Model download happens only when you request it. Once installed, speech recognition is 100% offline and your voice is never sent to any server."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }

        item {
            val busy = downloadStates[SpeechLanguage.FA].let {
                it is ModelDownloadState.Queued || it is ModelDownloadState.Downloading ||
                    it is ModelDownloadState.Paused || it is ModelDownloadState.Verifying ||
                    it is ModelDownloadState.Installing || it is ModelDownloadState.CheckingStorage
            }
            var full by remember { mutableStateOf(red.line.mersana.speech.FaModelChoice.full) }
            MersanaSectionCard {
                Text(if (isRtl) "انتخاب مدل فارسی" else "Persian model", style = MaterialTheme.typography.titleMedium)
                listOf(false, true).forEach { option ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.material3.RadioButton(
                            selected = full == option,
                            enabled = !busy && !isListening && !isLoadingModel && !isProcessing,
                            onClick = { full = option; onSelectFaModel(option) }
                        )
                        Text(
                            if (option) (if (isRtl) "کامل، دقیق‌تر (دانلود حدود ۱٫۶ گیگ)" else "Full, more accurate (1.6 GB)")
                            else (if (isRtl) "سبک (حدود ۶۰ مگ)" else "Small (about 60 MB)")
                        )
                    }
                }
                Text(
                    if (isRtl) "مدل کامل حدود ۵ گیگ فضای آزاد و ترجیحاً ۸ گیگ رم لازم دارد و ممکن است روی بعضی گوشی‌ها اجرا نشود."
                    else "The full model needs about 5 GB free space, preferably 8 GB RAM, and may not run on some phones.",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }

        // Two independent cards: Persian Model & English Model
        item {
            SpeechModelDownloadCard(
                language = SpeechLanguage.FA,
                modelInfo = modelStatuses[SpeechLanguage.FA]
                    ?: VoskModelInfo(SpeechLanguage.FA, isInstalled = false, isValid = false),
                downloadState = downloadStates[SpeechLanguage.FA] ?: ModelDownloadState.NotDownloaded,
                isRtl = isRtl,
                onDownload = { onDownloadModel(SpeechLanguage.FA) },
                onCancel = { onCancelDownload(SpeechLanguage.FA) },
                onRequestDelete = { modelToDelete = SpeechLanguage.FA }
            )
        }

        item {
            SpeechModelDownloadCard(
                language = SpeechLanguage.EN,
                modelInfo = modelStatuses[SpeechLanguage.EN]
                    ?: VoskModelInfo(SpeechLanguage.EN, isInstalled = false, isValid = false),
                downloadState = downloadStates[SpeechLanguage.EN] ?: ModelDownloadState.NotDownloaded,
                isRtl = isRtl,
                onDownload = { onDownloadModel(SpeechLanguage.EN) },
                onCancel = { onCancelDownload(SpeechLanguage.EN) },
                onRequestDelete = { modelToDelete = SpeechLanguage.EN }
            )
        }

        // Recognition Language selector
        item {
            MersanaSectionCard {
                Text(
                    text = if (isRtl) "زبان فعال برای آزمایش گفتار" else "Active Recognition Language",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    SpeechLanguage.entries.forEach { lang ->
                        val selected = lang == activeLanguage
                        if (selected) {
                            Button(
                                onClick = { onSelectLanguage(lang) },
                                enabled = !isListening && !isLoadingModel,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("speech_lang_${lang.code}"),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text(if (isRtl) lang.displayNameFa else lang.displayNameEn)
                            }
                        } else {
                            OutlinedButton(
                                onClick = { onSelectLanguage(lang) },
                                enabled = !isListening && !isLoadingModel,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("speech_lang_${lang.code}"),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text(if (isRtl) lang.displayNameFa else lang.displayNameEn)
                            }
                        }
                    }
                }
            }
        }

        // Feedback banner for manual import / deletion / errors
        item {
            AnimatedVisibility(visible = modelMessage != null) {
                modelMessage?.let { msg ->
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("speech_model_feedback"),
                        shape = RoundedCornerShape(16.dp),
                        color = if (msg.isError) semantic.dangerBg else semantic.deferredBg,
                        border = BorderStroke(
                            1.dp,
                            if (msg.isError) semantic.dangerFg.copy(alpha = 0.45f)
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
                                    text = msg.title,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = if (msg.isError) semantic.dangerFg else semantic.deferredFg
                                )
                                Text(
                                    text = msg.message,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            TextButton(onClick = onDismissModelMessage) {
                                Text("OK")
                            }
                        }
                    }
                }
            }
        }

        // Recording & status panel
        item {
            val (statusLabel, statusFg, statusBg) = when (recognitionState) {
                is SpeechRecognitionState.Listening -> Triple(
                    if (isRtl) "در حال گوش‌دادن..." else "Listening...",
                    semantic.activeFg,
                    semantic.activeBg
                )
                is SpeechRecognitionState.LoadingModel -> Triple(
                    if (isRtl) "در حال بارگذاری مدل..." else "Loading model...",
                    semantic.deferredFg,
                    semantic.deferredBg
                )
                is SpeechRecognitionState.Processing -> Triple(
                    if (isRtl) "در حال پردازش..." else "Processing...",
                    semantic.deferredFg,
                    semantic.deferredBg
                )
                is SpeechRecognitionState.Result -> Triple(
                    if (isRtl) "تکمیل شد" else "Done",
                    semantic.activeFg,
                    semantic.activeBg
                )
                is SpeechRecognitionState.ModelMissing -> Triple(
                    if (isRtl) "مدل نصب نیست" else "Model missing",
                    semantic.deferredFg,
                    semantic.deferredBg
                )
                is SpeechRecognitionState.PermissionDenied -> Triple(
                    if (isRtl) "مجوز میکروفون رد شد" else "Mic permission denied",
                    semantic.dangerFg,
                    semantic.dangerBg
                )
                is SpeechRecognitionState.Error -> Triple(
                    if (isRtl) "خطا در تشخیص" else "Error",
                    semantic.dangerFg,
                    semantic.dangerBg
                )
                is SpeechRecognitionState.Idle -> Triple(
                    if (isRtl) "آماده ضبط" else "Ready to record",
                    semantic.inactiveFg,
                    semantic.inactiveBg
                )
            }

            MersanaSectionCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    StatusPill(
                        label = statusLabel,
                        textColor = statusFg,
                        containerColor = statusBg,
                        modifier = Modifier.testTag("speech_status_pill")
                    )
                    StatusPill(
                        label = if (permissions.microphoneGranted) {
                            if (isRtl) "میکروفون مجاز" else "Mic Granted"
                        } else {
                            if (isRtl) "نیاز به مجوز" else "Mic Denied"
                        },
                        textColor = if (permissions.microphoneGranted) semantic.activeFg else semantic.dangerFg,
                        containerColor = if (permissions.microphoneGranted) semantic.activeBg else semantic.dangerBg
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))

                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(68.dp)
                            .clip(CircleShape)
                            .background(if (isListening) semantic.activeBg else MaterialTheme.colorScheme.surfaceVariant),
                        contentAlignment = Alignment.Center
                    ) {
                        when {
                            isLoadingModel || isProcessing -> CircularProgressIndicator(
                                modifier = Modifier.size(28.dp),
                                strokeWidth = 3.dp,
                                color = MaterialTheme.colorScheme.primary
                            )
                            isListening -> Icon(
                                imageVector = Icons.Rounded.GraphicEq,
                                contentDescription = statusLabel,
                                tint = semantic.activeFg,
                                modifier = Modifier.size(32.dp)
                            )
                            permissions.microphoneGranted -> Icon(
                                imageVector = Icons.Rounded.Mic,
                                contentDescription = statusLabel,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(30.dp)
                            )
                            else -> Icon(
                                imageVector = Icons.Rounded.MicOff,
                                contentDescription = statusLabel,
                                tint = semantic.dangerFg,
                                modifier = Modifier.size(30.dp)
                            )
                        }
                    }

                    if (isListening) {
                        val rms = (recognitionState as SpeechRecognitionState.Listening).rmsLevel
                        LinearProgressIndicator(
                            progress = { (rms * 4f).coerceIn(0.05f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(999.dp)),
                            color = semantic.activeFg,
                            trackColor = semantic.activeBg
                        )
                    }
                }

                // Direct prompt to download active language model if missing
                if (!activeModelInfo.isInstalled || !activeModelInfo.isValid) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = if (isRtl) {
                            "مدل ${activeLanguage.displayNameFa} هنوز نصب نیست. ابتدا از دکمه دانلود بالا آن را دریافت کنید."
                        } else {
                            "${activeLanguage.displayNameEn} model is not installed yet. Download it using the card above."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = semantic.deferredFg
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = {
                            if (!permissions.microphoneGranted) {
                                micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                            } else {
                                onStartRecording()
                            }
                        },
                        enabled = !isListening && !isLoadingModel && !isProcessing,
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .testTag("speech_start_button"),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        )
                    ) {
                        Icon(Icons.Rounded.Mic, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (isRtl) "شروع ضبط" else "Start",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    OutlinedButton(
                        onClick = onStopRecording,
                        enabled = isListening,
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp)
                            .testTag("speech_stop_button"),
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.2.dp, MaterialTheme.colorScheme.primary),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.primary
                        )
                    ) {
                        Icon(Icons.Rounded.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (isRtl) "توقف ضبط" else "Stop",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (lastSpeechResult != null || recognitionState is SpeechRecognitionState.Error) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        TextButton(
                            onClick = onClearResult,
                            modifier = Modifier
                                .weight(1f)
                                .testTag("speech_clear_button")
                        ) {
                            Icon(Icons.Rounded.Clear, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(if (isRtl) "پاک‌کردن متن" else "Clear")
                        }
                        TextButton(
                            onClick = {
                                onClearResult()
                                if (!permissions.microphoneGranted) {
                                    micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                                } else {
                                    onStartRecording()
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .testTag("speech_retry_button")
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(if (isRtl) "آزمایش مجدد" else "Retry")
                        }
                    }
                }
            }
        }

        // Transcript card
        item {
            MersanaSectionCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (isRtl) "متن تشخیص‌داده‌شده" else "Recognized Transcript",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (lastSpeechResult != null) {
                        Text(
                            text = "${lastSpeechResult.processingTimeMs} ms",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))

                val livePartial = (recognitionState as? SpeechRecognitionState.Listening)?.partialText
                val errorText = when (recognitionState) {
                    is SpeechRecognitionState.Error -> recognitionState.message
                    is SpeechRecognitionState.ModelMissing -> recognitionState.message
                    is SpeechRecognitionState.PermissionDenied -> recognitionState.message
                    else -> null
                }

                when {
                    !livePartial.isNullOrBlank() -> Text(
                        text = livePartial,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    lastSpeechResult != null && lastSpeechResult.text.isNotBlank() -> Text(
                        text = lastSpeechResult.text,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.testTag("speech_result_text")
                    )
                    lastSpeechResult != null && lastSpeechResult.text.isBlank() -> Text(
                        text = if (isRtl) "گفتار واضحی تشخیص داده نشد. دوباره تلاش کنید."
                        else "No clear speech was detected. Please try again.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = semantic.deferredFg
                    )
                    errorText != null -> Text(
                        text = errorText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = semantic.dangerFg
                    )
                    else -> Text(
                        text = if (isRtl) "پس از نصب مدل، دکمه شروع ضبط را بزنید."
                        else "After installing a model, tap Start to record.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // CommandParser output card (dry-run only)
        item {
            AnimatedVisibility(visible = parsedCommand != null) {
                parsedCommand?.let { cmd ->
                    val isUnknown = cmd.actionType == ActionType.UNKNOWN
                    MersanaSectionCard(modifier = Modifier.testTag("speech_parser_card")) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Terminal,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = if (isRtl) "نتیجهٔ اجرای فرمان" else "Command Result",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = if (isRtl) "متن نرمال‌شده: ${cmd.normalizedText}"
                            else "Normalized: ${cmd.normalizedText}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        StatusPill(
                            label = if (isUnknown) {
                                if (isRtl) "فرمان ناشناخته" else "UNKNOWN"
                            } else {
                                "${cmd.actionType.id} • ${cmd.resultMessage}"
                            },
                            textColor = if (isUnknown) semantic.dangerFg else semantic.deferredFg,
                            containerColor = if (isUnknown) semantic.dangerBg else semantic.deferredBg
                        )
                    }
                }
            }
        }

        // Local-only STT & AudioRecord diagnostics card
        item {
            SpeechDiagnosticsCard(
                diagnostics = diagnostics,
                micPermissionGranted = permissions.microphoneGranted,
                isRtl = isRtl
            )
        }

        // Alternative manual ZIP import card (preserved from Stage 2)
        item {
            MersanaSectionCard {
                Text(
                    text = if (isRtl) "روش جایگزین: واردکردن دستی ZIP" else "Alternative: Manual ZIP Import",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = if (isRtl) {
                        "اگر فایل ZIP رسمی مدل ${activeLanguage.displayNameFa} را از قبل روی گوشی دارید، می‌توانید بدون اینترنت آن را وارد کنید."
                    } else {
                        "If you already have the official ${activeLanguage.displayNameEn} ZIP archive on device, import it offline below."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedButton(
                    onClick = {
                        modelPickerLauncher.launch(
                            arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream", "*/*")
                        )
                    },
                    enabled = !isImportingModel && !isListening,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("import_model_button"),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    if (isImportingModel) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.primary
                        )
                    } else {
                        Icon(Icons.Rounded.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (isRtl) "واردکردن ZIP مدل (${activeLanguage.displayNameFa})"
                        else "Import ZIP (${activeLanguage.displayNameEn})",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }

    modelToDelete?.let { lang ->
        AlertDialog(
            onDismissRequest = { modelToDelete = null },
            containerColor = MaterialTheme.colorScheme.surface,
            title = {
                Text(if (isRtl) "حذف مدل صوتی" else "Delete Speech Model")
            },
            text = {
                Text(
                    if (isRtl) "آیا مدل آفلاین ${lang.displayNameFa} از حافظه اختصاصی برنامه حذف شود؟"
                    else "Remove the offline ${lang.displayNameEn} model from app storage?"
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteModel(lang)
                        modelToDelete = null
                    },
                    modifier = Modifier.testTag("confirm_delete_model_button")
                ) {
                    Text(if (isRtl) "حذف مدل" else "Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { modelToDelete = null }) {
                    Text(strings.cancel)
                }
            }
        )
    }
}
