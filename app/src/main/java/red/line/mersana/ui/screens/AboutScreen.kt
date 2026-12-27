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
import red.line.mersana.ui.components.MersanaSectionCard
import red.line.mersana.core.AppConfig
import red.line.mersana.ui.theme.MersanaStrings

private fun Context.open(url: String, fallback: String? = null) {
    try {
        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (e: ActivityNotFoundException) {
        if (fallback != null) open(fallback)
        else android.widget.Toast.makeText(this, "برنامه‌ای برای باز کردن پیدا نشد", android.widget.Toast.LENGTH_SHORT).show()
    }
}

@Composable
fun AboutScreen(strings: MersanaStrings, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    fun t(fa: String, en: String) = if (strings.isRtl) fa else en
    val body = MaterialTheme.typography.bodyLarge.copy(lineHeight = 30.sp)

    @Composable
    fun Action(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, tag: String, onClick: () -> Unit) {
        FilledTonalButton(onClick, Modifier.fillMaxWidth().height(54.dp).testTag(tag), shape = RoundedCornerShape(16.dp)) {
            Icon(icon, null); Spacer(Modifier.width(10.dp)); Text(label)
        }
    }

    LazyColumn(modifier.fillMaxSize().testTag("about_screen"), contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Image(painterResource(R.drawable.mersana_icon_fg_1798265975132), null,
                    Modifier.size(96.dp).clip(RoundedCornerShape(28.dp)), contentScale = ContentScale.Crop)
                Spacer(Modifier.height(10.dp))
                Text(strings.appName, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                Text(t("نسخه ", "Version ") + AppConfig.VERSION_NAME, style = MaterialTheme.typography.labelMedium)
            }
        }
        item {
            MersanaSectionCard {
                Text(t("مرسانا دستیار صوتی فارسی برای گوشی‌های اندروید است که انجام کارهای روزمره را ساده و سریع می‌کند. با فرمان صوتی می‌توانید برنامه‌ها را باز کنید، تماس بگیرید، پیام آماده کنید، آلارم و یادآور بگذارید و صدا و چراغ‌قوه را مدیریت کنید.\n\nتشخیص گفتار به‌طور کامل روی گوشی شما انجام می‌شود. پس از دریافت مدل گفتار، برای تشخیص صدا به اینترنت نیازی نیست و صدای شما به هیچ سروری ارسال نمی‌شود.",
                    "Mersana is a Persian voice assistant for Android that makes everyday tasks quick and simple. Use your voice to open apps, make calls, prepare messages, set alarms and reminders, and control volume and the flashlight.\n\nSpeech recognition runs entirely on your phone. Once a speech model is downloaded, recognizing your voice needs no internet, and your audio is never sent to any server."), style = body)
            }
        }
        item {
            MersanaSectionCard {
                Text(t("توسعه‌دهنده", "Developer"), style = MaterialTheme.typography.labelMedium)
                Text(t("تیم نرم‌افزاری ردلاین سافت البرز", AppConfig.DEVELOPER_EN), style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.testTag("developer_credit_text"))
                Spacer(Modifier.height(10.dp))
                Text(t("مدیریت", "Management"), style = MaterialTheme.typography.labelMedium)
                Text(t("مهندس مهدی رضایی", "Eng. Mehdi Rezaei"), style = MaterialTheme.typography.titleMedium)
            }
        }
        item {
            Action(Icons.Rounded.Email, t("ارتباط با پشتیبانی", "Contact support"), "support_button") {
                context.open("mailto:gmnarcis@gmail.com?subject=Mersana")
            }
            Spacer(Modifier.height(8.dp))
            Action(Icons.Rounded.Star, t("ثبت نظر در مایکت", "Rate on Myket"), "myket_review_button") {
                context.open("myket://comment?id=${AppConfig.APPLICATION_ID}", "https://myket.ir/app/${AppConfig.APPLICATION_ID}")
            }
            Spacer(Modifier.height(8.dp))
            Action(Icons.Rounded.Apps, t("دیگر برنامه‌های ما", "More of our apps"), "more_apps_button") {
                context.open("https://myket.ir/developer/dev-36089")
            }
        }
    }
}
