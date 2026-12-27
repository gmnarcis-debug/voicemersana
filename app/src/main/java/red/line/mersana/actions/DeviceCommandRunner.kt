package red.line.mersana.actions

import android.Manifest
import android.app.ActivityManager
import android.content.ContentUris
import android.content.pm.PackageManager
import android.bluetooth.BluetoothAdapter
import android.net.wifi.WifiManager
import android.os.Build
import android.provider.ContactsContract
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.provider.MediaStore
import android.provider.Settings
import android.view.KeyEvent
import red.line.mersana.accessibility.MersanaAccessibilityService
import red.line.mersana.commands.ActionType
import red.line.mersana.commands.CommandModel
import red.line.mersana.commands.CommandRegistry
import red.line.mersana.commands.RuleBasedCommandParser
import red.line.mersana.commands.CommandValidator
import red.line.mersana.commands.ExecutionStatus
import red.line.mersana.commands.ValidationResult
import red.line.mersana.speech.WakeWordMatcher

/**
 * Runs allow-listed voice commands. Calls and messages only open the dialer / SMS app,
 * so the user always confirms by pressing the button there.
 */
class DeviceCommandRunner(
    private val context: Context,
    private val validator: CommandValidator
) {
    fun run(command: CommandModel, requireConfirmation: Boolean = true): CommandModel {
        if (validator.validate(command) is ValidationResult.Invalid) {
            return command.done(false, "متوجه نشدم: «${command.originalText}»")
        }
        val text = command.normalizedText.lowercase()
        val words = text.split(" ")
        fun has(vararg keys: String) = keys.any { text.contains(it) }
        return runCatching {
            when (command.actionType) {
                ActionType.SYSTEM_TOGGLE -> systemToggle(command, !has("خاموش", "غیرفعال", "غیر فعال", "قطع", " off"), ::has)
                ActionType.EXTRA -> {
                    val (ok, message) = ExtraActions.run(context, text) { launch(command, it, "").executionStatus == ExecutionStatus.SUCCESS }
                    command.done(ok, message)
                }
                ActionType.REPLY -> command.done(true, Pending.answer(text))
                ActionType.CUSTOM_WORKFLOW -> {
                    val parser = RuleBasedCommandParser(CommandRegistry())
                    val steps = Routines.all.entries.first { text.contains(it.key) }.value.split("،", ",")
                    val results = steps.map { parser.parse(it.trim(), command.language) }
                        .filter { it.actionType != ActionType.CUSTOM_WORKFLOW }
                        .map { run(it, requireConfirmation).resultMessage }
                    command.done(true, results.joinToString("\n"))
                }
                ActionType.TOGGLE_FLASHLIGHT -> flashlight(command, !has("خاموش", " off"))
                ActionType.MEDIA_CONTROL -> media(command, words, ::has)
                ActionType.ADJUST_BRIGHTNESS -> brightness(command, words.none { it.startsWith("کم") } && !has("down", "lower"))
                ActionType.OPEN_APP -> openApp(command, words)
                ActionType.CALL_CONTACT -> call(command, text, requireConfirmation)
                ActionType.SEND_MESSAGE -> message(command, text)
                ActionType.FILE_SEARCH -> findFile(command, words)
                else -> command.done(false, "این فرمان هنوز پشتیبانی نمی‌شود.")
            }
        }.getOrElse { command.done(false, "اجرای فرمان ناموفق بود: ${it.message}") }
    }

    private fun CommandModel.done(ok: Boolean, message: String) = copy(
        executionStatus = if (ok) ExecutionStatus.SUCCESS else ExecutionStatus.FAILED,
        resultMessage = message
    )

    private fun digits(text: String) = text.mapNotNull { c ->
        when (c) {
            in '0'..'9' -> c
            in '۰'..'۹' -> '0' + (c - '۰')
            else -> null
        }
    }.joinToString("")

    private fun allowed(permission: String) =
        context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    private fun normal(s: String) =
        s.replace('\u200C', ' ').replace('ي', 'ی').replace('ك', 'ک').trim().lowercase()

    private var matches: List<Pair<String, String>> = emptyList()

    private fun ask(command: CommandModel, question: String, choices: List<Pair<String, () -> String>>): CommandModel {
        Pending.ask(question, choices)
        launch(command, Intent(context, PromptActivity::class.java), "")
        return command.done(true, question + " " + choices.joinToString("، ") { it.first })
    }

    /** Returns (display name, number), or null when no single contact matches. */
    private fun contact(name: String): Pair<String, String>? {
        if (name.isBlank() || !allowed(Manifest.permission.READ_CONTACTS)) return null
        val phone = ContactsContract.CommonDataKinds.Phone.CONTENT_URI
        val columns = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER
        )
        val all = mutableListOf<Pair<String, String>>()
        context.contentResolver.query(phone, columns, null, null, null)?.use {
            while (it.moveToNext()) all += (it.getString(0) ?: "") to (it.getString(1) ?: "")
        }
        val exact = all.filter { normal(it.first) == name }
        val close = exact.ifEmpty { all.filter { " ${normal(it.first)} ".contains(" $name ") } }
        matches = close.distinctBy { it.first }.take(5)
        return matches.singleOrNull()
    }

    private fun nameIn(part: String): String {
        val noise = setOf(
            "به", "با", "برای", "زنگ", "بزن", "تماس", "بگیر", "پیام", "پیامک", "اس", "ام", "رو", "را",
            "یه", "یک", "لطفا", "call", "send", "message", "sms", "to", "a"
        )
        // The name follows "به"/"با"; anything before it (such as a misheard wake word) is not part of it.
        val words = WakeWordMatcher.withCorrectName(part).split(" ")
        val start = words.indexOfLast { it == "به" || it == "با" } + 1
        return words.drop(start).filterNot { it in noise || it == "مرسانا" }.joinToString(" ").trim()
    }

    private fun call(command: CommandModel, text: String, requireConfirmation: Boolean): CommandModel {
        var number = digits(text)
        var label = number
        if (number.isEmpty()) {
            val name = nameIn(text)
            val found = contact(name)
            if (found == null && matches.size > 1) {
                return ask(command, "کدام $name؟", matches.map { (who, phone) ->
                    who to { call(command, "زنگ بزن $phone", requireConfirmation).resultMessage }
                })
            }
            if (found != null) {
                label = found.first
                number = found.second
            } else if (name.isNotEmpty()) {
                return launch(command, Intent(Intent.ACTION_DIAL), "مخاطب «$name» را دقیق پیدا نکردم.")
            }
        }
        if (requireConfirmation && number.isNotEmpty() && allowed(Manifest.permission.CALL_PHONE)) {
            return ask(command, "با $label تماس بگیرم؟", listOf("بله" to { call(command, "زنگ بزن $number", false).resultMessage }))
        }
        val direct = !requireConfirmation && number.isNotEmpty() && allowed(Manifest.permission.CALL_PHONE)
        val action = if (direct) Intent.ACTION_CALL else Intent.ACTION_DIAL
        return launch(
            command,
            Intent(action, Uri.fromParts("tel", number, null)),
            if (direct) "در حال تماس با $label" else "شماره‌گیر برای $label باز شد."
        )
    }

    /** Opens the contact's SMS page with the text filled in. The user presses send. */
    private fun message(command: CommandModel, text: String): CommandModel {
        val parts = MessageText.split(text)
        var body = parts.rest
        var name = parts.recipient?.let { nameIn(it) }.orEmpty()
        var number = digits(parts.recipient.orEmpty())
        if (parts.recipient == null) {
            // The longest leading words that match a contact are the name; the rest is the message.
            val words = parts.rest.split(" ")
            val length = (minOf(3, words.size) downTo 1)
                .firstOrNull { contact(words.take(it).joinToString(" ")) != null } ?: 1
            name = words.take(length).joinToString(" ")
            body = MessageText.clean(words.drop(length).joinToString(" "))
        }
        if (number.isEmpty()) number = contact(name)?.second.orEmpty()
        if (number.isEmpty() && contact(name) == null && matches.size > 1) {
            return ask(command, "کدام $name؟", matches.map { (who, phone) ->
                who to {
                    val app = parts.app
                    if (app != null) appMessage(command, app, who, phone, body).resultMessage
                    else launch(command, Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", phone, null)).putExtra("sms_body", body),
                        "پیامک آماده است.").resultMessage
                }
            })
        }
        parts.app?.let { return appMessage(command, it, name, number, body) }
        val intent = Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", number, null))
        if (body.isNotEmpty()) intent.putExtra("sms_body", body)
        return launch(
            command, intent,
            if (number.isEmpty()) "مخاطب «$name» را دقیق پیدا نکردم؛ گیرنده را انتخاب کنید."
            else "پیامک آماده است؛ دکمهٔ ارسال را بزنید."
        )
    }

    /**
     * WhatsApp and Telegram can open a contact's chat by phone number. The others have no such link,
     * so the text is handed to the app and the user picks the chat there.
     */
    private fun appMessage(command: CommandModel, app: String, name: String, number: String, body: String): CommandModel {
        val (packages, labels) = when (app) {
            "تلگرام" -> listOf("org.telegram.messenger", "org.telegram.messenger.web") to listOf("telegram", "تلگرام")
            "واتساپ", "واتس اپ" -> listOf("com.whatsapp", "com.whatsapp.w4b") to listOf("whatsapp", "واتساپ")
            "ایتا" -> listOf("ir.eitaa.messenger") to listOf("eitaa", "ایتا")
            "بله" -> listOf("ir.nasim") to listOf("bale", "بله")
            "روبیکا" -> listOf("app.rbmain.a", "ir.resaneh1.iptv") to listOf("rubika", "روبیکا")
            else -> listOf("com.instagram.android") to listOf("instagram", "اینستاگرام")
        }
        val pm = context.packageManager
        val installed = packages.firstOrNull { pm.getLaunchIntentForPackage(it) != null }
            ?: pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
                .firstOrNull { normal(it.loadLabel(pm).toString()) in labels }?.activityInfo?.packageName
            ?: return command.done(false, "برنامهٔ $app نصب نیست یا پیدا نشد.")
        val digits = digits(number)
        val international = when {
            digits.startsWith("00") -> digits.drop(2)
            digits.startsWith("0") -> "98" + digits.drop(1)
            digits.length == 10 && digits.startsWith("9") -> "98$digits"
            else -> digits
        }
        val link = when {
            international.isEmpty() -> null
            labels[0] == "whatsapp" -> "https://wa.me/$international?text=${Uri.encode(body)}"
            labels[0] == "telegram" -> "tg://resolve?phone=$international&text=${Uri.encode(body)}"
            else -> null
        }
        if (link != null) {
            return launch(command, Intent(Intent.ACTION_VIEW, Uri.parse(link)).setPackage(installed),
                "گفتگوی $name در $app باز شد؛ متن را بررسی و ارسال کنید.")
        }
        val intent = if (body.isEmpty()) pm.getLaunchIntentForPackage(installed)!!
        else Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, body).setPackage(installed)
        return launch(command, intent, "$app باز شد؛ «$name» را انتخاب و ارسال کنید.")
    }

    private fun findFile(command: CommandModel, words: List<String>): CommandModel {
        val noise = setOf("فایل", "پیدا", "کن", "باز", "جستجو", "بگرد", "رو", "را", "دنبال", "file", "find", "search", "open")
        val name = words.filterNot { it in noise }.joinToString(" ").trim()
        if (name.isEmpty()) return command.done(false, "اسم فایل را هم بگویید.")
        val files = MediaStore.Files.getContentUri("external")
        val columns = arrayOf(
            MediaStore.Files.FileColumns._ID,
            MediaStore.Files.FileColumns.DISPLAY_NAME,
            MediaStore.Files.FileColumns.MIME_TYPE
        )
        context.contentResolver.query(
            files, columns, "${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE ?", arrayOf("%$name%"),
            "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC"
        )?.use {
            if (it.moveToFirst()) {
                val view = Intent(Intent.ACTION_VIEW)
                    .setDataAndType(ContentUris.withAppendedId(files, it.getLong(0)), it.getString(2) ?: "*/*")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                return launch(command, view, "فایل ${it.getString(1)} باز شد.")
            }
        }
        return command.done(false, "فایلی با نام «$name» پیدا نشد.")
    }

    /** Older Android lets an app switch Wi-Fi and Bluetooth itself; otherwise the user taps the switch. */
    @Suppress("DEPRECATION", "MissingPermission")
    private fun systemToggle(command: CommandModel, on: Boolean, has: (Array<out String>) -> Boolean): CommandModel {
        fun any(vararg keys: String) = has(keys)
        val state = if (on) "روشن" else "خاموش"
        val wifi = any("وای فای", "وایفای", "wifi", "wi-fi")
        val bluetooth = any("بلوتوث", "bluetooth")
        if (wifi && Build.VERSION.SDK_INT < 29 &&
            context.applicationContext.getSystemService(WifiManager::class.java).setWifiEnabled(on)
        ) return command.done(true, "وای‌فای $state شد.")
        if (bluetooth && Build.VERSION.SDK_INT < 31) {
            val adapter = BluetoothAdapter.getDefaultAdapter()
            if (adapter != null && (if (on) adapter.enable() else adapter.disable())) {
                return command.done(true, "بلوتوث $state شد.")
            }
        }
        val screen = when {
            wifi -> if (Build.VERSION.SDK_INT >= 29) Settings.Panel.ACTION_WIFI else Settings.ACTION_WIFI_SETTINGS
            bluetooth -> Settings.ACTION_BLUETOOTH_SETTINGS
            any("مکان", "لوکیشن", "جی پی اس", "location") -> Settings.ACTION_LOCATION_SOURCE_SETTINGS
            any("پرواز") -> Settings.ACTION_AIRPLANE_MODE_SETTINGS
            any("هات اسپات", "نقطه اتصال") -> Settings.ACTION_WIRELESS_SETTINGS
            Build.VERSION.SDK_INT >= 29 -> Settings.Panel.ACTION_INTERNET_CONNECTIVITY
            else -> Settings.ACTION_DATA_ROAMING_SETTINGS
        }
        return launch(command, Intent(screen), "صفحه تنظیمات باز شد؛ کلید را خودتان $state کنید.")
    }

    private fun flashlight(command: CommandModel, on: Boolean): CommandModel {
        val camera = context.getSystemService(CameraManager::class.java)
        val id = camera.cameraIdList.firstOrNull {
            camera.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        } ?: return command.done(false, "این گوشی چراغ‌قوه ندارد.")
        camera.setTorchMode(id, on)
        return command.done(true, if (on) "چراغ‌قوه روشن شد." else "چراغ‌قوه خاموش شد.")
    }

    private fun media(command: CommandModel, words: List<String>, has: (Array<out String>) -> Boolean): CommandModel {
        fun any(vararg keys: String) = has(keys)
        val audio = context.getSystemService(AudioManager::class.java)
        fun volume(direction: Int, times: Int = 1) = repeat(times) {
            audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, AudioManager.FLAG_SHOW_UI)
        }
        fun key(code: Int) {
            audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
            audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
        }
        val track = any("آهنگ", "موسیقی", "موزیک", "music", "media")
        when {
            any("بعدی", "next") -> key(KeyEvent.KEYCODE_MEDIA_NEXT)
            any("قبلی", "previous") -> key(KeyEvent.KEYCODE_MEDIA_PREVIOUS)
            any("بی صدا", "mute") && !any("unmute") -> volume(AudioManager.ADJUST_MUTE)
            any("وصل", "unmute") -> volume(AudioManager.ADJUST_UNMUTE)
            words.any { it.startsWith("کم") } || any("down", "lower") -> volume(AudioManager.ADJUST_LOWER, 2)
            any("زیاد", "بلند", " up", "raise") -> volume(AudioManager.ADJUST_RAISE, 2)
            track && any("قطع", "توقف", "نگه", "pause", "stop") -> key(KeyEvent.KEYCODE_MEDIA_PAUSE)
            any("قطع") -> volume(AudioManager.ADJUST_MUTE)
            track || any("پخش", "play") -> key(KeyEvent.KEYCODE_MEDIA_PLAY)
            else -> return command.done(false, "بگویید صدا را کم کنم یا زیاد؟")
        }
        return command.done(true, "انجام شد.")
    }

    private fun brightness(command: CommandModel, up: Boolean): CommandModel {
        if (!Settings.System.canWrite(context)) {
            val intent = Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${context.packageName}"))
            return launch(command, intent, "اجازهٔ «تغییر تنظیمات سیستم» را بدهید و فرمان را تکرار کنید.")
        }
        val resolver = context.contentResolver
        val current = Settings.System.getInt(resolver, Settings.System.SCREEN_BRIGHTNESS, 128)
        Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
        Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS, (current + if (up) 60 else -60).coerceIn(10, 255))
        return command.done(true, if (up) "نور صفحه زیاد شد." else "نور صفحه کم شد.")
    }

    private fun openApp(command: CommandModel, words: List<String>): CommandModel {
        val noise = setOf("باز", "کن", "کنید", "بکن", "بازکن", "رو", "را", "برنامه", "اپ", "لطفا", "و", "open", "the", "app", "please")
        var name = words.filterNot { it in noise }.joinToString(" ").trim()
        if (name.isBlank()) return command.done(false, "کدام برنامه را باز کنم؟")
        if (name !in ALIASES && name.removeSuffix("و") in ALIASES) name = name.removeSuffix("و")
        val english = ALIASES[name]
        when (english) {
            "camera" -> return launch(command, Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA), "دوربین باز شد.")
            "settings" -> return launch(command, Intent(Settings.ACTION_SETTINGS), "تنظیمات باز شد.")
        }
        val pm = context.packageManager
        val apps = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { Triple(it.loadLabel(pm).toString(), it.activityInfo.packageName, it) }
        val wanted = listOfNotNull(name, english).map { it.replace(" ", "").lowercase() }
        fun clean(s: String) = s.replace("\u200C", "").replace(" ", "").replace('ي', 'ی').replace('ك', 'ک').lowercase()
        val match = apps.firstOrNull { clean(it.first) in wanted }
            ?: apps.firstOrNull { app -> wanted.any { it.length > 2 && (clean(app.first).contains(it) || app.second.contains(it)) } }
            ?: PersianAppNames.find(name, apps.map { it.first to it.second }) { category ->
                pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(category), 0).map { it.activityInfo.packageName }
            }?.let { apps[it] }
            ?: AppNameMatcher.find(name, apps.map { it.first to it.second })?.let { apps[it] }
            ?: return command.done(false, "برنامهٔ «$name» پیدا نشد.")
        val intent = pm.getLaunchIntentForPackage(match.second)
            ?: return command.done(false, "این برنامه قابل باز شدن نیست.")
        return launch(command, intent, "${match.first} باز شد.")
    }

    /** Android blocks background activity starts unless a system-bound service (accessibility) does it. */
    private fun launch(command: CommandModel, intent: Intent, message: String): CommandModel {
        val process = ActivityManager.RunningAppProcessInfo().also { ActivityManager.getMyMemoryState(it) }
        val starter: Context = MersanaAccessibilityService.instance
            ?: context.takeIf { process.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND }
            ?: return command.done(false, "برای باز کردن برنامه از پس‌زمینه، دسترس‌پذیری مرسانا را در تنظیمات گوشی روشن کنید.")
        starter.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return command.done(true, message)
    }

    private companion object {
        val ALIASES = mapOf(
            "تلگرام" to "telegram", "واتساپ" to "whatsapp", "واتس اپ" to "whatsapp",
            "اینستاگرام" to "instagram", "اینستا" to "instagram", "یوتیوب" to "youtube",
            "کروم" to "chrome", "دوربین" to "camera", "تنظیمات" to "settings",
            "گالری" to "gallery", "ساعت" to "clock", "ماشین حساب" to "calculator",
            "نقشه" to "maps", "ایتا" to "eitaa", "روبیکا" to "rubika", "بله" to "bale"
        )
    }
}
