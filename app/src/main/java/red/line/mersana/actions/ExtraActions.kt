package red.line.mersana.actions

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import android.telecom.TelecomManager
import android.view.accessibility.AccessibilityNodeInfo
import red.line.mersana.accessibility.MersanaAccessibilityService

/** Alarms, info, ringer modes, notifications, calls, navigation and photos. */
object ExtraActions {
    private val triggers = listOf(
        "آلارم", "هشدار", "زنگ بذار", "زنگ بگذار", "تایمر", "یادآور", "یادم بنداز", "یادم بیار",
        "ساعت چند", "تاریخ", "امروز چندم", "چند شنبه", "باتری", "شارژ چق", "شارژ چند",
        "سایلنت", "حالت سکوت", "حالت بی صدا", "مزاحم نشو", "ویبره", "حالت عادی",
        "اعلان", "پیام ها رو بخون", "پیام رو بخون", "پیامها رو بخون", "پیام هامو بخون",
        "جواب بده", "تماس رو رد", "رد تماس", "تماس رو قطع",
        "مسیریابی", "مسیر ", "منو ببر", "من رو ببر", "عکس بگیر", "سلفی"
    )

    fun matches(text: String) =
        triggers.any { text.contains(it) } && !text.contains("پیام بده") && !text.contains("پیام بفرست")

    private val numbers: Map<String, Int> = ("صفر یک دو سه چهار پنج شش هفت هشت نه ده یازده دوازده سیزده چهارده پانزده شانزده هفده هجده نوزده"
        .split(" ").withIndex().associate { it.value to it.index }) +
        mapOf("یه" to 1, "شیش" to 6, "پونزده" to 15, "بیست" to 20, "سی" to 30, "چهل" to 40, "پنجاه" to 50, "نیم" to 30, "ربع" to 15)

    /** Numbers in spoken order; "بیست و پنج" is one number. */
    private fun numbersIn(text: String): List<Int> {
        val out = mutableListOf<Int>()
        var join = false
        for (word in text.split(" ")) {
            val n = word.toIntOrNull() ?: numbers[word]
            if (n != null) {
                if (join && out.isNotEmpty() && out.last() >= 20 && out.last() % 10 == 0 && n < 10) out[out.lastIndex] = out.last() + n
                else out += n
                join = false
            } else join = word == "و"
        }
        return out
    }

    /** Returns (success, message to show and speak). */
    fun run(context: Context, raw: String, start: (Intent) -> Boolean): Pair<Boolean, String> {
        val text = raw.map { if (it in '۰'..'۹') '0' + (it - '۰') else it }.joinToString("")
        fun has(vararg k: String) = k.any { text.contains(it) }
        fun open(intent: Intent, message: String) =
            if (start(intent)) true to message else false to "برای اجرا از پس‌زمینه، دسترس‌پذیری مرسانا را روشن کنید."
        val nums = numbersIn(text)
        return when {
            has("جواب بده", "تماس رو رد", "رد تماس", "تماس رو قطع") -> call(context, has("جواب"))
            has("تایمر", "آلارم", "هشدار", "زنگ بذار", "زنگ بگذار", "یادآور", "یادم") -> {
                val relative = has("دیگه", "دیگر", "تایمر", "بعد از")
                if (nums.isEmpty()) return false to "زمان را هم بگویید؛ مثلاً ده دقیقه دیگه یا ساعت هفت."
                val label = if (has("یادآور", "یادم")) raw else "مرسانا"
                if (relative) {
                    val unit = if (has("ثانیه")) 1 else if (has("دقیقه")) 60 else 3600
                    val seconds = if (has("نیم ساعت")) 1800 else nums[0] * unit
                    open(Intent(AlarmClock.ACTION_SET_TIMER).putExtra(AlarmClock.EXTRA_LENGTH, seconds)
                        .putExtra(AlarmClock.EXTRA_MESSAGE, label).putExtra(AlarmClock.EXTRA_SKIP_UI, true), "تایمر تنظیم شد.")
                } else {
                    var hour = nums[0]
                    val minute = nums.getOrElse(1) { 0 }
                    if (has("عصر", "شب", "بعد از ظهر", "بعدازظهر") && hour < 12) hour += 12
                    if (hour > 23 || minute > 59) return false to "ساعت را متوجه نشدم."
                    open(Intent(AlarmClock.ACTION_SET_ALARM).putExtra(AlarmClock.EXTRA_HOUR, hour)
                        .putExtra(AlarmClock.EXTRA_MINUTES, minute).putExtra(AlarmClock.EXTRA_MESSAGE, label)
                        .putExtra(AlarmClock.EXTRA_SKIP_UI, true), "هشدار برای ساعت $hour و $minute دقیقه تنظیم شد.")
                }
            }
            has("ساعت چند") -> true to "ساعت " + android.text.format.DateFormat.format("H:mm", System.currentTimeMillis())
            has("تاریخ", "امروز چندم", "چند شنبه") -> true to "امروز " + android.icu.text.SimpleDateFormat(
                "EEEE d MMMM y", android.icu.util.ULocale("fa_IR@calendar=persian")).format(java.util.Date())
            has("باتری", "شارژ") -> true to "شارژ باتری ${context.getSystemService(BatteryManager::class.java)
                .getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)} درصد است."
            has("سایلنت", "سکوت", "بی صدا", "مزاحم", "ویبره", "حالت عادی") -> {
                val manager = context.getSystemService(NotificationManager::class.java)
                if (!manager.isNotificationPolicyAccessGranted) {
                    return open(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS), "دسترسی «مزاحم نشوید» را به مرسانا بدهید و دوباره بگویید.")
                }
                val off = has("خاموش", "غیرفعال", "حالت عادی")
                if (has("مزاحم")) {
                    manager.setInterruptionFilter(if (off) NotificationManager.INTERRUPTION_FILTER_ALL else NotificationManager.INTERRUPTION_FILTER_PRIORITY)
                    true to if (off) "مزاحم نشوید خاموش شد." else "مزاحم نشوید روشن شد."
                } else {
                    context.getSystemService(AudioManager::class.java).ringerMode = when {
                        off -> AudioManager.RINGER_MODE_NORMAL
                        has("ویبره") -> AudioManager.RINGER_MODE_VIBRATE
                        else -> AudioManager.RINGER_MODE_SILENT
                    }
                    true to "حالت صدا تغییر کرد."
                }
            }
            has("اعلان", "بخون") -> MersanaNotificationListener.instance?.let { true to it.summary(!has("اعلان")) }
                ?: open(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS), "دسترسی اعلان‌ها را برای مرسانا روشن کنید.")
            has("عکس بگیر", "سلفی") -> open(Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA), "دوربین باز شد؛ اگر عکس گرفته نشد دکمه شاتر را بزنید.")
                .also { if (it.first) Handler(Looper.getMainLooper()).postDelayed(::pressShutter, 2_000) }
            else -> {
                val noise = setOf("مسیریابی", "مسیر", "کن", "منو", "من", "رو", "ببر", "به", "تا", "سمت", "لطفا", "برو", "نشون", "بده")
                val place = raw.split(" ").filterNot { it in noise }.joinToString(" ")
                if (place.isBlank()) false to "نام مقصد را بگویید."
                else open(Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=${Uri.encode(place)}")), "مسیر $place در نقشه باز شد.")
            }
        }
    }

    @Suppress("DEPRECATION", "MissingPermission")
    private fun call(context: Context, answer: Boolean): Pair<Boolean, String> {
        if (context.checkSelfPermission(android.Manifest.permission.ANSWER_PHONE_CALLS) != 0) return false to "مجوز پاسخ به تماس داده نشده است."
        val telecom = context.getSystemService(TelecomManager::class.java)
        return when {
            answer && Build.VERSION.SDK_INT >= 26 -> { telecom.acceptRingingCall(); true to "تماس پاسخ داده شد." }
            !answer && Build.VERSION.SDK_INT >= 28 -> { val ok = telecom.endCall(); ok to if (ok) "تماس رد شد." else "تماسی برای رد کردن نبود." }
            else -> false to "نسخه اندروید گوشی این کار را پشتیبانی نمی‌کند."
        }
    }

    /** Best effort: camera apps label their shutter button differently. */
    private fun pressShutter() {
        val names = listOf("shutter", "capture", "take photo", "take picture", "عکس", "شاتر")
        fun find(node: AccessibilityNodeInfo?): Boolean {
            node ?: return false
            val label = "${node.contentDescription ?: ""} ${node.viewIdResourceName ?: ""}".lowercase()
            if (node.isClickable && names.any { it in label }) return node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            return (0 until node.childCount).any { find(node.getChild(it)) }
        }
        find(MersanaAccessibilityService.instance?.rootInActiveWindow)
    }
}
