package red.line.mersana.commands

/**
 * Contract for deterministic, rule-based offline text normalization and command parsing.
 * No generative AI or network services are allowed.
 */
interface CommandParser {
    fun normalize(rawText: String): String
    fun parse(rawText: String, language: CommandLanguage): CommandModel
}

/**
 * Stage 1 parser: performs real Persian/English normalization and prepares a structured
 * CommandModel without executing device actions.
 */
class RuleBasedCommandParser(
    private val registry: CommandRegistry
) : CommandParser {

    override fun normalize(rawText: String): String {
        return rawText
            .trim()
            .replace('\u064A', '\u06CC') // Arabic Yeh -> Persian Yeh
            .replace('\u0643', '\u06A9') // Arabic Kaf -> Persian Kaf
            .replace('\u200C', ' ')      // Normalize ZWNJ for safe matching
            .replace(Regex("\\s+"), " ")
    }

    override fun parse(rawText: String, language: CommandLanguage): CommandModel {
        val normalized = normalize(rawText)
        val candidateAction = classifyCandidate(normalized)
        val requiresConfirm = if (registry.isAllowed(candidateAction)) {
            registry.requiresConfirmation(candidateAction)
        } else {
            true
        }
        val status = if (candidateAction == ActionType.UNKNOWN) {
            ExecutionStatus.REJECTED
        } else {
            ExecutionStatus.DEFERRED
        }
        val message = if (candidateAction == ActionType.UNKNOWN) {
            if (language == CommandLanguage.FA) "فرمان ناشناخته است و اجرا نمی‌شود."
            else "Unknown command; execution blocked."
        } else {
            if (language == CommandLanguage.FA) "فرمان تشخیص داده شد. برای اجرا، «مرسانا» را صدا بزنید."
            else "Command recognized. Say \"Mersana\" to run it."
        }

        return CommandModel(
            originalText = rawText,
            normalizedText = normalized,
            actionType = candidateAction,
            parameters = emptyMap(),
            language = language,
            requiresConfirmation = requiresConfirm,
            executionStatus = status,
            resultMessage = message
        )
    }

    private fun classifyCandidate(normalized: String): ActionType {
        val lower = normalized.lowercase()
        // "open the messages app" must open it, not start a message.
        val wantsOpen = listOf("باز کن", "بازکن", "باز بکن", "open ").any { lower.contains(it) }
        val system = listOf("وای فای", "وایفای", "بلوتوث", "اینترنت", "دیتا", "مکان", "لوکیشن", "جی پی اس",
            "حالت پرواز", "هات اسپات", "نقطه اتصال", "wifi", "wi-fi", "bluetooth", "internet", "location")
        val switching = listOf("روشن", "خاموش", "فعال", "وصل", "قطع", "تنظیمات", "turn on", "turn off")
        return when {
            red.line.mersana.actions.Pending.isReply(lower) && !lower.contains("پیام بده") -> ActionType.REPLY
            red.line.mersana.actions.Routines.all.keys.any { lower.contains(it) } && !lower.contains("پیام") -> ActionType.CUSTOM_WORKFLOW
            red.line.mersana.actions.ExtraActions.matches(lower) -> ActionType.EXTRA
            listOf("پیام بده", "پیام بفرست", "اس ام اس").any { lower.contains(it) } -> ActionType.SEND_MESSAGE
            listOf("زنگ بزن", "تماس بگیر").any { lower.contains(it) } -> ActionType.CALL_CONTACT
            system.any { lower.contains(it) } && switching.any { lower.contains(it) } -> ActionType.SYSTEM_TOGGLE
            wantsOpen && listOf("مدیریت فایل", "مدیر فایل", "فایل منیجر", "file manager").any { lower.contains(it) } -> ActionType.OPEN_APP
            wantsOpen && listOf("چراغ", "فلش", "flashlight", "فایل", "file").none { lower.contains(it) } -> ActionType.OPEN_APP
            lower.contains("چراغ") || lower.contains("فلش") || lower.contains("flashlight") -> ActionType.TOGGLE_FLASHLIGHT
            lower.contains("روشنایی") || lower.contains("نور ") || lower.contains("brightness") -> ActionType.ADJUST_BRIGHTNESS
            lower.contains("صدا") || lower.contains("آهنگ") || lower.contains("موزیک") || lower.contains("موسیقی") || lower.contains("music") || lower.contains("volume") || lower.contains("media") -> ActionType.MEDIA_CONTROL
            lower.contains("تماس") || lower.contains("زنگ بزن") || lower.contains("call") -> ActionType.CALL_CONTACT
            lower.contains("پیام") || lower.contains("اس ام اس") || lower.contains("message") || lower.contains("sms") -> ActionType.SEND_MESSAGE
            lower.contains("فایل") || lower.contains("file") -> ActionType.FILE_SEARCH
            lower.contains("باز کن") || lower.contains("بازکن") || lower.contains("باز بکن") || lower.contains("open ") -> ActionType.OPEN_APP
            else -> ActionType.UNKNOWN
        }
    }
}
