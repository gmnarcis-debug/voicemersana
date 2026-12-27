package red.line.mersana

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import red.line.mersana.ui.MersanaApp
import red.line.mersana.ui.MersanaViewModel

class MainActivity : ComponentActivity() {

    private val viewModel: MersanaViewModel by viewModels {
        val app = application as MersanaApplication
        MersanaViewModel.Factory(app.container, applicationContext)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) requestCommandPermissions()
        setContent {
            MersanaApp(viewModel = viewModel)
        }
    }

    /** Contacts, direct calls and file search; each can be refused. */
    private fun requestCommandPermissions() {
        val storage = if (Build.VERSION.SDK_INT >= 33) listOf(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VIDEO,
            Manifest.permission.READ_MEDIA_AUDIO
        ) else listOf(Manifest.permission.READ_EXTERNAL_STORAGE)
        val notifications = if (Build.VERSION.SDK_INT >= 33) listOf(Manifest.permission.POST_NOTIFICATIONS) else emptyList()
        val missing = (listOf(Manifest.permission.READ_CONTACTS, Manifest.permission.CALL_PHONE) + storage + notifications)
            .filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) requestPermissions(missing.toTypedArray(), 7)
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) viewModel.onAppHidden()
    }

    override fun onResume() {
        super.onResume()
        viewModel.refreshPermissions()
    }
}
