package red.line.mersana.ui.screens

import android.Manifest
import android.content.*
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.*
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import com.example.R
import red.line.mersana.speech.SpeechRecognitionState as S

@Composable
fun RecorderCard(state: S, rtl: Boolean, micGranted: Boolean, onStart: () -> Unit, onStop: () -> Unit,
                 onPermission: () -> Unit, onOpenSpeech: () -> Unit) {
    fun t(fa: String, en: String) = if (rtl) fa else en
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        onPermission(); if (it) onStart()
    }
    val listening = state is S.Listening
    val busy = state is S.LoadingModel || state is S.Processing
    val level = (state as? S.Listening)?.rmsLevel ?: 0f
    val scale by animateFloatAsState(if (listening) 1f + level.coerceIn(0f, 1f) * 0.25f else 1f, label = "mic")
    val color = if (listening) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
      Surface(Modifier.width(220.dp), shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)) {
        Column(Modifier.fillMaxWidth().padding(14.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledIconButton(
                onClick = {
                    if (listening) onStop() else if (micGranted) onStart() else ask.launch(Manifest.permission.RECORD_AUDIO)
                },
                enabled = !busy,
                modifier = Modifier.size(60.dp).scale(scale).testTag("home_record_button"),
                colors = IconButtonDefaults.filledIconButtonColors(containerColor = color)
            ) {
                Icon(if (listening) Icons.Rounded.Stop else Icons.Rounded.Mic,
                    t(if (listening) "توقف ضبط" else "شروع ضبط", if (listening) "Stop" else "Record"), Modifier.size(28.dp))
            }
            Text(
                when {
                    listening -> t("در حال گوش دادن… برای توقف بزنید", "Listening… tap to stop")
                    busy -> t("لطفاً کمی صبر کنید…", "Please wait…")
                    else -> t("برای شروع ضبط بزنید", "Tap to record")
                }, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center
            )
            val text = when (state) {
                is S.Listening -> state.partialText
                is S.Result -> state.speechResult.text
                is S.ModelMissing -> state.message
                is S.PermissionDenied -> state.message
                is S.Error -> state.message
                else -> ""
            }
            if (text.isNotBlank()) Text(text, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
            if (state is S.ModelMissing) OutlinedButton(onClick = onOpenSpeech) { Text(t("دانلود مدل گفتار", "Get speech model")) }
        }
      }
    }
}

@Composable
fun SplashScreen() {
    val anim = rememberInfiniteTransition(label = "splash")
    val p by anim.animateFloat(0f, 1f, infiniteRepeatable(tween(1500, easing = LinearEasing)), label = "p")
    Column(
        Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0xFF151728), Color(0xFF7F1D2D)))),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center
    ) {
        Box(Modifier.size(260.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                repeat(3) { i ->
                    val f = (p + i / 3f) % 1f
                    drawCircle(Color.White.copy(alpha = (1f - f) * 0.3f), size.minDimension * (0.24f + 0.26f * f))
                }
            }
            Image(painterResource(R.drawable.mersana_icon_fg_1798265975132), null,
                Modifier.size(120.dp).clip(CircleShape), contentScale = ContentScale.Crop)
        }
        Row(Modifier.height(48.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            repeat(9) { i ->
                val h = 10 + 32 * kotlin.math.abs(kotlin.math.sin((p * 2 + i / 6f) * Math.PI)).toFloat()
                Box(Modifier.width(5.dp).height(h.dp).clip(CircleShape).background(Color.White))
            }
        }
        Spacer(Modifier.height(20.dp))
        Text("مرسانا", color = Color.White, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold)
        Text("دستیار صوتی آفلاین شما", color = Color.White.copy(alpha = 0.8f), style = MaterialTheme.typography.bodyLarge)
    }
}
