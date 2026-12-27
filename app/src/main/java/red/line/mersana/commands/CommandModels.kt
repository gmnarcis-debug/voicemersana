package red.line.mersana.commands

import java.util.UUID

/**
 * Supported interface and command languages.
 */
enum class CommandLanguage(val code: String, val isRtl: Boolean) {
    FA("fa", true),
    EN("en", false);

    companion object {
        fun fromCode(code: String): CommandLanguage =
            entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: FA
    }
}

/**
 * Explicit allowlist of planned safe action categories.
 * NO raw shell or unrestricted root command type is permitted.
 */
enum class ActionType(
    val id: String,
    val sensitiveByDefault: Boolean,
    val requiresRootOptionally: Boolean = false
) {
    OPEN_APP("open_app", sensitiveByDefault = false),
    CALL_CONTACT("call_contact", sensitiveByDefault = true),
    SEND_MESSAGE("send_message", sensitiveByDefault = true),
    MEDIA_CONTROL("media_control", sensitiveByDefault = false),
    TOGGLE_FLASHLIGHT("toggle_flashlight", sensitiveByDefault = false),
    ADJUST_BRIGHTNESS("adjust_brightness", sensitiveByDefault = false),
    FILE_SEARCH("file_search", sensitiveByDefault = false),
    CUSTOM_WORKFLOW("custom_workflow", sensitiveByDefault = true),
    SYSTEM_POWER_OPTION("system_power_option", sensitiveByDefault = true, requiresRootOptionally = true),
    SYSTEM_TOGGLE("system_toggle", sensitiveByDefault = false),
    EXTRA("extra", sensitiveByDefault = false),
    REPLY("reply", sensitiveByDefault = false),
    UNKNOWN("unknown", sensitiveByDefault = true)
}

enum class ExecutionStatus(val code: String) {
    PENDING("pending"),
    DEFERRED("deferred"),
    REQUIRES_CONFIRMATION("requires_confirmation"),
    REJECTED("rejected"),
    FAILED("failed"),
    SUCCESS("success");

    companion object {
        fun fromCode(code: String): ExecutionStatus =
            entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: PENDING
    }
}

/**
 * Extensible core command domain model matching the Stage 1 specification.
 */
data class CommandModel(
    val commandId: String = UUID.randomUUID().toString(),
    val originalText: String,
    val normalizedText: String,
    val actionType: ActionType,
    val parameters: Map<String, String> = emptyMap(),
    val language: CommandLanguage,
    val requiresConfirmation: Boolean,
    val executionStatus: ExecutionStatus,
    val resultMessage: String,
    val createdAt: Long = System.currentTimeMillis()
)

data class CommandDefinition(
    val actionType: ActionType,
    val titleFa: String,
    val titleEn: String,
    val requiresConfirmation: Boolean,
    val implementedInStageOne: Boolean = false,
    val requiresAccessibility: Boolean = false,
    val optionalRootEnhancement: Boolean = false
)
