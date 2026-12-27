package red.line.mersana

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
        setContent {
            MersanaApp(viewModel = viewModel)
        }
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
