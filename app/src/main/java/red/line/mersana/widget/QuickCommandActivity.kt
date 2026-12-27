package red.line.mersana.widget

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import red.line.mersana.MainActivity
import red.line.mersana.MersanaApplication
import red.line.mersana.speech.SpeechRecognitionState as S
import red.line.mersana.ui.MersanaViewModel
import red.line.mersana.ui.theme.MersanaTheme

/** Small dialog opened by the widget: hears one command, runs it and closes. */
class QuickCommandActivity : ComponentActivity() {
    private val viewModel: MersanaViewModel by viewModels {
        MersanaViewModel.Factory((application as MersanaApplication).container, applicationContext)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "ابتدا اجازه میکروفون را بدهید", Toast.LENGTH_LONG).show()
            startActivity(Intent(this, MainActivity::class.java))
            finish()
            return
        }
        if (savedInstanceState == null) viewModel.startSpeechTest(once = true)
        setContent {
            val settings by viewModel.settings.collectAsStateWithLifecycle()
            val state by viewModel.speechRecognitionState.collectAsStateWithLifecycle()
            val done by viewModel.parsedSpeechCommand.collectAsStateWithLifecycle()
            LaunchedEffect(done) {
                if (done != null) {
                    kotlinx.coroutines.delay(600)
                    finish()
                }
            }
            // Never leave the microphone open if nothing understandable is said.
            LaunchedEffect(Unit) {
                kotlinx.coroutines.delay(20_000)
                if (state is S.Listening) viewModel.stopSpeechTest()
            }
            MersanaTheme(themeMode = settings.themeMode) {
                Surface {
                    Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Text(if (state is S.Listening) "بگویید، گوش می‌دهم…" else "مرسانا", style = MaterialTheme.typography.titleLarge)
                        if (state is S.Listening || state is S.LoadingModel) LinearProgressIndicator(Modifier.fillMaxWidth())
                        val text = done?.resultMessage ?: when (val s = state) {
                            is S.Listening -> s.partialText
                            is S.Result -> s.speechResult.text.ifBlank { "چیزی شنیده نشد" }
                            is S.ModelMissing -> s.message
                            is S.Error -> s.message
                            else -> ""
                        }
                        Text(text, textAlign = TextAlign.Center)
                        TextButton({ finish() }) { Text("بستن") }
                    }
                }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) viewModel.onAppHidden()
    }
}
