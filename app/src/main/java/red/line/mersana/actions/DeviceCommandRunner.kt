package red.line.mersana.actions

import android.Manifest
import android.app.ActivityManager
import android.content.ContentUris
import android.content.pm.PackageManager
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
        return close.distinctBy { it.first }.singleOrNull()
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
            if (found != null) {
                label = found.first
                number = found.second
            } else if (name.isNotEmpty()) {
                return launch(command, Intent(Intent.ACTION_DIAL), "مخاطب «$name» را دقیق پیدا نکردم.")
            }
        }
        val direct = !requireConfirmation && number.isNotEmpty() && allowed(Manifest.permission.CALL_PHONE)
        val action = if (direct) Intent.ACTION_CALL else Intent.ACTION_DIAL
        return launch(
            command,
            Intent(action, Uri.fromParts("tel", number, null)),
            if (direct) "در حال تماس با $label" else "شماره‌گیر برای $label باز شد."
        )
    }

    /** "به علی پیام بده سلام": name before the verb, text after it. The user presses send. */
    private fun message(command: CommandModel, text: String): CommandModel {
        val verb = Regex("(^| )(بده|بفرست|بنویس)( |$)").find(text)
        val head = if (verb != null) text.substring(0, verb.range.first) else text
        val body = if (verb != null) text.substring(verb.range.last + 1).trim() else ""
        val number = digits(head).ifEmpty { contact(nameIn(head))?.second.orEmpty() }
        val intent = Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", number, null))
        if (body.isNotEmpty()) intent.putExtra("sms_body", body)
        return launch(command, intent, "پیامک آماده است؛ دکمهٔ ارسال را بزنید.")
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
