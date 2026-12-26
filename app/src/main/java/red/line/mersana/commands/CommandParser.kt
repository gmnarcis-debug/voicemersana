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
            if (language == CommandLanguage.FA) "در مراحل بعدی فعال می‌شود (فاز زیرساخت)."
            else "Will be enabled in a future stage (foundation phase)."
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
        return when {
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
