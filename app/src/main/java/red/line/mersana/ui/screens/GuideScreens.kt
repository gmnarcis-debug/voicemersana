package red.line.mersana.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import red.line.mersana.accessibility.MersanaAccessibilityService
import red.line.mersana.ui.components.MersanaSectionCard

private val english = mapOf(
    "میکروفون" to ("Microphone" to "To hear your voice commands."),
    "اعلان‌ها" to ("Notifications" to "To show assistant status and results."),
    "مخاطبین" to ("Contacts" to "To find the person you name."),
    "تماس تلفنی" to ("Phone calls" to "To place calls by voice."),
    "فایل‌ها و رسانه" to ("Files and media" to "To find and open files."),
    "تغییر تنظیمات سیستم" to ("Modify settings" to "To change screen brightness."),
    "پاسخ به تماس" to ("Answer calls" to "To answer or reject calls."),
    "مزاحم نشوید" to ("Do Not Disturb" to "For silent mode."),
    "خواندن اعلان‌ها" to ("Notification access" to "To read messages aloud when you ask."),
    "دسترس‌پذیری مرسانا" to ("Accessibility" to "To open apps from the background and press the camera shutter.")
)

private class Step(val title: String, val why: String, val how: String,
                   val permissions: List<String> = emptyList(), val settings: String? = null)

private fun steps(): List<Step> {
    val new = Build.VERSION.SDK_INT >= 33
    return listOfNotNull(
        Step("میکروفون", "برای شنیدن فرمان‌های صوتی شما لازم است.",
            "۱. «اجازه می‌دهم» را بزنید.\n۲. در پیام گوشی گزینه اجازه دادن را انتخاب کنید.", listOf(Manifest.permission.RECORD_AUDIO)),
        if (new) Step("اعلان‌ها", "برای نمایش روشن بودن دستیار و نتیجه فرمان‌ها.",
            "۱. «اجازه می‌دهم» را بزنید.\n۲. اعلان را مجاز کنید.", listOf(Manifest.permission.POST_NOTIFICATIONS)) else null,
        Step("مخاطبین", "تا وقتی می‌گویید «به رضا زنگ بزن» شماره رضا پیدا شود.",
            "۱. «اجازه می‌دهم» را بزنید.\n۲. دسترسی مخاطبین را مجاز کنید.", listOf(Manifest.permission.READ_CONTACTS)),
        Step("تماس تلفنی", "برای برقراری تماس با فرمان صوتی.",
            "۱. «اجازه می‌دهم» را بزنید.\n۲. مدیریت تماس را مجاز کنید.", listOf(Manifest.permission.CALL_PHONE)),
        Step("فایل‌ها و رسانه", "برای پیدا کردن و باز کردن فایل‌هایی که نام می‌برید.",
            "۱. «اجازه می‌دهم» را بزنید.\n۲. دسترسی را مجاز کنید.",
            if (new) listOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO, Manifest.permission.READ_MEDIA_AUDIO)
            else listOf(Manifest.permission.READ_EXTERNAL_STORAGE)),
        Step("تغییر تنظیمات سیستم", "برای کم و زیاد کردن نور صفحه.",
            "۱. «باز کردن تنظیمات» را بزنید.\n۲. اجازه تغییر تنظیمات را روشن کنید.\n۳. دکمه بازگشت را بزنید.",
            settings = Settings.ACTION_MANAGE_WRITE_SETTINGS),
        Step("پاسخ به تماس", "برای جواب دادن یا رد تماس با صدا.", "۱. «اجازه می‌دهم» را بزنید.\n۲. مدیریت تماس را مجاز کنید.",
            listOf(Manifest.permission.ANSWER_PHONE_CALLS)),
        Step("مزاحم نشوید", "برای سایلنت و مزاحم نشوید.", "۱. «باز کردن تنظیمات» را بزنید.\n۲. مرسانا را روشن کنید و برگردید.",
            settings = Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS),
        Step("خواندن اعلان‌ها", "تا فقط وقتی شما می‌خواهید، پیام‌ها و اعلان‌ها را بلند بخواند.", "۱. «باز کردن تنظیمات» را بزنید.\n۲. مرسانا را روشن کنید و برگردید.",
            settings = Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS),
        Step("دسترس‌پذیری مرسانا", "تا وقتی برنامه بسته است بتواند برنامه‌ها و شماره‌گیر را باز کند.",
            "۱. «باز کردن تنظیمات» را بزنید.\n۲. برنامه‌های نصب‌شده (یا سرویس‌ها) و سپس مرسانا را انتخاب کنید.\n۳. آن را روشن و تأیید کنید.\n۴. به برنامه برگردید.",
            settings = Settings.ACTION_ACCESSIBILITY_SETTINGS)
    )
}

@Composable
fun PermissionWizard(rtl: Boolean, onDone: () -> Unit) {
    fun t(fa: String, en: String) = if (rtl) fa else en
    val context = LocalContext.current
    val all = remember { steps() }
    var index by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(0) }
    var refresh by remember { mutableStateOf(0) }
    var denied by remember(index) { mutableStateOf(false) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_RESUME) refresh++ }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        denied = result.values.any { !it }
        refresh++
    }
    val step = all[index]
    val granted = refresh.let {
        when (step.settings) {
            Settings.ACTION_MANAGE_WRITE_SETTINGS -> Settings.System.canWrite(context)
            Settings.ACTION_ACCESSIBILITY_SETTINGS -> MersanaAccessibilityService.instance != null
            Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS -> context.getSystemService(android.app.NotificationManager::class.java).isNotificationPolicyAccessGranted
            Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS -> red.line.mersana.actions.MersanaNotificationListener.instance != null
            else -> step.permissions.all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
        }
    }
    val appUri = Uri.parse("package:${context.packageName}")
    fun next() { if (index < all.lastIndex) index++ else onDone() }
    BackHandler { if (index > 0) index-- else onDone() }

    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding()
            .verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(t("مرحله ${index + 1} از ${all.size}", "Step ${index + 1} of ${all.size}"), color = MaterialTheme.colorScheme.onBackground)
        LinearProgressIndicator(progress = { (index + 1f) / all.size }, modifier = Modifier.fillMaxWidth())
        Text(if (rtl) step.title else english[step.title]?.first ?: step.title, style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onBackground)
        MersanaSectionCard {
            Text(t("چرا لازم است؟", "Why is it needed?"), style = MaterialTheme.typography.titleMedium)
            Text(if (rtl) step.why else english[step.title]?.second.orEmpty(), style = MaterialTheme.typography.bodyLarge)
        }
        MersanaSectionCard {
            Text(t("قدم به قدم", "Step by step"), style = MaterialTheme.typography.titleMedium)
            Text(if (rtl) step.how else if (step.settings == null) "Tap Allow, then accept the system dialog." else "Open settings, turn Mersana on, then come back.", style = MaterialTheme.typography.bodyLarge)
        }
        if (granted) {
            Button(::next, Modifier.fillMaxWidth()) { Text(t("فعال شد ✓ ادامه", "Enabled ✓ Continue")) }
        } else {
            Button({
                if (step.settings == null) ask.launch(step.permissions.toTypedArray())
                else context.startActivity(
                    if (step.settings == Settings.ACTION_MANAGE_WRITE_SETTINGS) Intent(step.settings, appUri) else Intent(step.settings)
                )
            }, Modifier.fillMaxWidth()) { Text(if (step.settings == null) t("اجازه می‌دهم", "Allow") else t("باز کردن تنظیمات", "Open settings")) }
            if (denied) {
                Text(t("اگر پنجره اجازه باز نمی‌شود، از تنظیمات برنامه بخش مجوزها آن را روشن کنید.", "If no dialog appears, enable it in app settings."), color = MaterialTheme.colorScheme.error)
                OutlinedButton({ context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, appUri)) },
                    Modifier.fillMaxWidth()) { Text(t("تنظیمات برنامه", "App settings")) }
            }
            TextButton(::next, Modifier.fillMaxWidth()) { Text(t("فعلاً رد می‌کنم", "Skip for now")) }
        }
    }
}

@Composable
fun GuideScreen(rtl: Boolean, onPermissions: () -> Unit) {
    val context = LocalContext.current
    var voice by remember { mutableStateOf<android.speech.tts.TextToSpeech?>(null) }
    DisposableEffect(Unit) { onDispose { voice?.shutdown() } }
    fun testVoice() {
        voice?.shutdown()
        voice = android.speech.tts.TextToSpeech(context) { status ->
            val engine = voice
            if (status == 0 && engine != null && engine.setLanguage(java.util.Locale("fa", "IR")) >= 0) {
                engine.speak("صدای فارسی آماده است", 0, null, "test")
            } else {
                android.widget.Toast.makeText(context, if (rtl) "صدای فارسی نصب نیست؛ یک موتور گفتار فارسی نصب و انتخاب کنید." else "No Persian voice. Install and select a Persian TTS engine.", 1).show()
                runCatching { context.startActivity(Intent("com.android.settings.TTS_SETTINGS")) }
            }
        }
    }
    val topics = if (!rtl) listOf(
        "Quick start" to "Download the Persian model once, tap the microphone on Home and speak your command. Tap stop to finish.",
        "Assistant" to "Turn on the assistant, then say Mersana followed by a Persian command.",
        "Commands" to "Voice commands are spoken in Persian: flashlight, calls, messages, apps, alarms, silent mode, navigation, photo.",
        "Lists and confirmation" to "Tap a name, or say اولی / دومی. Say بله to confirm and لغو to cancel.",
        "Personal commands" to "Create them from Home. Say the name to run all steps."
    ) else listOf(
        "شروع سریع" to "۱. در صفحه گفتار، مدل فارسی را دانلود کنید (فقط یک بار).\n۲. در خانه دکمه میکروفون را بزنید.\n۳. فرمان را بگویید و مکث کنید. ضبط برای فرمان بعدی ادامه دارد.\n۴. برای پایان، دکمه توقف را بزنید.",
        "دستیار پس‌زمینه" to "کلید بالای صفحه اصلی (سمت راست) را روشن کنید، سپس بگویید «مرسانا» و بعد فرمان را. برای خاموش کردن دستیار، همان کلید را خاموش کنید.",
        "چراغ قوه و صدا" to "«چراغ قوه رو روشن کن»\n«چراغ قوه رو خاموش کن»\n«صدا رو زیاد کن»\n«آهنگ بعدی»",
        "تماس و پیام" to "«به رضا زنگ بزن»\n«به رضا پیام بده سلام»\nنام را مانند مخاطبین بگویید. ارسال پیام را خودتان تأیید می‌کنید.",
        "برنامه‌ها و نور" to "«تلگرام رو باز کن»\n«نور صفحه رو کم کن»",
        "اینترنت و اتصال‌ها" to "«وای فای روشن کن»، «بلوتوث روشن کن»، «اینترنت روشن کن»، «مکان یاب روشن کن»\nبعضی گوشی‌ها اجازه روشن کردن خودکار نمی‌دهند؛ صفحه تنظیمات باز می‌شود و کلید را خودتان می‌زنید.",
        "تاریخچه و تنظیمات" to "تاریخچه فرمان‌ها از «دسترسی سریع» در خانه باز می‌شود. ظاهر، زبان و تأیید عملیات حساس در تنظیمات است.",
        "پیام‌رسان‌ها" to "«تو تلگرام به رضا پیام بده سلام»\nدر واتساپ و تلگرام گفتگوی مخاطب باز می‌شود. در ایتا، بله، روبیکا و اینستاگرام مخاطب را خودتان انتخاب می‌کنید.",
        "امکانات روزمره" to "«ساعت هفت صبح آلارم بذار»، «ده دقیقه دیگه یادم بنداز»، «ساعت چنده»، «امروز تاریخ چیه»، «باتری چقدره»، «سایلنت کن»، «مزاحم نشوید روشن کن»، «پیام ها رو بخون»، «جواب بده»، «رد تماس»، «مسیریابی به میدان آزادی»، «عکس بگیر»",
        "ویجت" to "روی جای خالی صفحه گوشی انگشت نگه دارید، «ویجت‌ها» و سپس مرسانا را انتخاب کنید. با لمس ویجت، فرمان را بگویید.",
        "تأیید و لغو" to "اگر چند مخاطب هم‌نام باشند، لمس کنید یا بگویید «اولی»، «دومی». برای تأیید «بله» و برای انصراف «لغو».",
        "فرمان شخصی" to "از صفحه خانه فرمان بسازید، مثل «حالت خواب».",
        "مشکل دارید؟" to "در محیط آرام و شمرده صحبت کنید و مطمئن شوید مجوزها فعال‌اند."
    )
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { OutlinedButton(::testVoice, Modifier.fillMaxWidth()) { Text(if (rtl) "آزمایش صدای فارسی" else "Test Persian voice") } }
        item { Text(if (rtl) "راهنمای استفاده" else "User guide", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onBackground) }
        item { Button(onPermissions, Modifier.fillMaxWidth()) { Text(if (rtl) "فعال‌سازی قدم به قدم مجوزها" else "Set up permissions") } }
        items(topics.size) { i ->
            MersanaSectionCard {
                Text(topics[i].first, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(8.dp))
                Text(topics[i].second, style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}
