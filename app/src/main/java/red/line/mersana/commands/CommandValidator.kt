package red.line.mersana.commands

import red.line.mersana.core.AppConfig

sealed class ValidationResult {
    data class Valid(val definition: CommandDefinition) : ValidationResult()
    data class RequiresConfirmation(val definition: CommandDefinition, val reason: String) : ValidationResult()
    data class Invalid(val errorCode: String, val reason: String) : ValidationResult()
}

/**
 * Security validator ensuring every command passes input sanitization, length caps,
 * shell-token rejection, and CommandRegistry allowlist verification.
 */
class CommandValidator(private val registry: CommandRegistry) {

    private val forbiddenPatterns = listOf(
        ";", "&&", "||", "|", "`", "$(", "\n", "\r",
        "rm -rf", "su -c", "sh -c", "chmod ", "dd if="
    )

    fun validate(command: CommandModel): ValidationResult {
        val text = command.normalizedText.trim()
        if (text.isEmpty()) {
            return ValidationResult.Invalid("EMPTY_INPUT", "متن فرمان خالی است.")
        }
        if (command.originalText.length > AppConfig.MAX_COMMAND_LENGTH) {
            return ValidationResult.Invalid("TEXT_TOO_LONG", "طول فرمان بیش از حد مجاز است.")
        }
        val lowered = text.lowercase()
        val matchedForbidden = forbiddenPatterns.firstOrNull { lowered.contains(it) }
        if (matchedForbidden != null) {
            return ValidationResult.Invalid(
                "UNSAFE_TOKEN",
                "الگوی غیرمجاز امنیتی شناسایی شد و فرمان رد شد."
            )
        }
        if (!registry.isAllowed(command.actionType)) {
            return ValidationResult.Invalid(
                "UNREGISTERED_ACTION",
                "این فرمان در فهرست مجاز مرسانا ثبت نشده است."
            )
        }
        val definition = registry.getDefinition(command.actionType)
            ?: return ValidationResult.Invalid("UNREGISTERED_ACTION", "تعریف فرمان یافت نشد.")

        return if (command.requiresConfirmation || definition.requiresConfirmation) {
            ValidationResult.RequiresConfirmation(
                definition = definition,
                reason = "این عملیات حساس است و به تأیید صریح کاربر نیاز دارد."
            )
        } else {
            ValidationResult.Valid(definition)
        }
    }
}
