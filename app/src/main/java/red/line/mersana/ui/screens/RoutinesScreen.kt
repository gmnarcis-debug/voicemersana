package red.line.mersana.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import red.line.mersana.actions.Routines
import red.line.mersana.ui.components.MersanaSectionCard

@Composable
fun RoutinesScreen(rtl: Boolean) {
    val context = LocalContext.current
    fun t(fa: String, en: String) = if (rtl) fa else en
    var name by remember { mutableStateOf("") }
    var steps by remember { mutableStateOf("") }
    var list by remember { mutableStateOf(Routines.all) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text(t("نام فرمان", "Command name")) })
        OutlinedTextField(steps, { steps = it }, Modifier.fillMaxWidth(), label = { Text(t("کارها، با ، جدا کنید", "Steps (Persian), separated by commas")) })
        Button({
            Routines.save(context, name, steps); list = Routines.all; name = ""; steps = ""
        }, Modifier.fillMaxWidth(), enabled = name.isNotBlank() && steps.isNotBlank()) { Text(t("ذخیره", "Save")) }
        list.forEach { (key, value) ->
            MersanaSectionCard {
                Text(key, style = MaterialTheme.typography.titleMedium)
                Text(value)
                TextButton({ Routines.save(context, key, ""); list = Routines.all }) { Text(t("حذف", "Delete")) }
            }
        }
    }
}
