package red.line.mersana.commands

/**
 * Strict allowlist registry for all commands Mersana is allowed to recognize or execute.
 * Only commands registered here may pass validation; arbitrary shell execution is impossible.
 */
class CommandRegistry {
    private val definitions = linkedMapOf<ActionType, CommandDefinition>()

    init {
        registerDefaultDefinitions()
    }

    private fun registerDefaultDefinitions() {
        register(CommandDefinition(ActionType.REPLY, titleFa = "پاسخ و لغو", titleEn = "Reply", requiresConfirmation = false))
        register(CommandDefinition(ActionType.EXTRA, titleFa = "امکانات روزمره", titleEn = "Daily Tools", requiresConfirmation = false))
        register(CommandDefinition(ActionType.SYSTEM_TOGGLE, titleFa = "اینترنت، وای‌فای، بلوتوث و مکان",
            titleEn = "Connectivity Settings", requiresConfirmation = false))
        register(
            CommandDefinition(
                actionType = ActionType.OPEN_APP,
                titleFa = "بازکردن برنامه",
                titleEn = "Open Application",
                requiresConfirmation = false
            )
        )
        register(
            CommandDefinition(
                actionType = ActionType.CALL_CONTACT,
                titleFa = "برقراری تماس با مخاطب",
                titleEn = "Call Contact",
                requiresConfirmation = true
            )
        )
        register(
            CommandDefinition(
                actionType = ActionType.SEND_MESSAGE,
                titleFa = "ارسال پیام",
                titleEn = "Send Message",
                requiresConfirmation = true
            )
        )
        register(
            CommandDefinition(
                actionType = ActionType.MEDIA_CONTROL,
                titleFa = "مدیریت صدا و رسانه",
                titleEn = "Volume & Media Control",
                requiresConfirmation = false
            )
        )
        register(
            CommandDefinition(
                actionType = ActionType.TOGGLE_FLASHLIGHT,
                titleFa = "کنترل چراغ‌قوه",
                titleEn = "Flashlight Control",
                requiresConfirmation = false
            )
        )
        register(
            CommandDefinition(
                actionType = ActionType.ADJUST_BRIGHTNESS,
                titleFa = "تنظیم روشنایی صفحه",
                titleEn = "Adjust Screen Brightness",
                requiresConfirmation = false
            )
        )
        register(
            CommandDefinition(
                actionType = ActionType.FILE_SEARCH,
                titleFa = "جست‌وجوی فایل و اطلاعات گوشی",
                titleEn = "On-Device File Search",
                requiresConfirmation = false
            )
        )
        register(
            CommandDefinition(
                actionType = ActionType.CUSTOM_WORKFLOW,
                titleFa = "اجرای فرمان شخصی و چندمرحله‌ای",
                titleEn = "Custom Multi-Step Workflow",
                requiresConfirmation = true,
                requiresAccessibility = true
            )
        )
        register(
            CommandDefinition(
                actionType = ActionType.SYSTEM_POWER_OPTION,
                titleFa = "گزینه‌های پیشرفته سیستم (اختیاری با Root)",
                titleEn = "Advanced System Options (Optional Root)",
                requiresConfirmation = true,
                optionalRootEnhancement = true
            )
        )
    }

    fun register(definition: CommandDefinition) {
        if (definition.actionType == ActionType.UNKNOWN) return
        definitions[definition.actionType] = definition
    }

    fun getDefinition(actionType: ActionType): CommandDefinition? = definitions[actionType]

    fun isAllowed(actionType: ActionType): Boolean =
        actionType != ActionType.UNKNOWN && definitions.containsKey(actionType)

    fun requiresConfirmation(actionType: ActionType): Boolean =
        definitions[actionType]?.requiresConfirmation ?: true

    fun getAllDefinitions(): List<CommandDefinition> = definitions.values.toList()
}
