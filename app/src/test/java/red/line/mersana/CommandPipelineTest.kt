package red.line.mersana

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import red.line.mersana.commands.ActionType
import red.line.mersana.commands.CommandDefinition
import red.line.mersana.commands.CommandLanguage
import red.line.mersana.commands.CommandModel
import red.line.mersana.commands.CommandRegistry
import red.line.mersana.commands.CommandValidator
import red.line.mersana.commands.ExecutionStatus
import red.line.mersana.commands.RuleBasedCommandParser
import red.line.mersana.commands.SafeStageOneCommandExecutor
import red.line.mersana.commands.ValidationResult
import red.line.mersana.core.AppConfig
import red.line.mersana.core.MersanaResult
import red.line.mersana.ui.theme.mersanaStringsFor

class CommandPipelineTest {

    private val registry = CommandRegistry()
    private val validator = CommandValidator(registry)
    private val parser = RuleBasedCommandParser(registry)
    private val executor = SafeStageOneCommandExecutor(validator)

    @Test
    fun `command model stores all required fields accurately`() {
        val model = CommandModel(
            commandId = "cmd-101",
            originalText = "چراغ قوه",
            normalizedText = "چراغ قوه",
            actionType = ActionType.TOGGLE_FLASHLIGHT,
            parameters = mapOf("state" to "on"),
            language = CommandLanguage.FA,
            requiresConfirmation = false,
            executionStatus = ExecutionStatus.DEFERRED,
            resultMessage = "deferred",
            createdAt = 123456789L
        )
        assertEquals("cmd-101", model.commandId)
        assertEquals("on", model.parameters["state"])
        assertEquals(CommandLanguage.FA, model.language)
        assertFalse(model.requiresConfirmation)
        assertEquals(123456789L, model.createdAt)
    }

    @Test
    fun `registry allows safe commands and rejects UNKNOWN`() {
        assertTrue(registry.isAllowed(ActionType.OPEN_APP))
        assertTrue(registry.isAllowed(ActionType.TOGGLE_FLASHLIGHT))
        assertTrue(registry.requiresConfirmation(ActionType.SEND_MESSAGE))
        assertTrue(registry.requiresConfirmation(ActionType.CALL_CONTACT))
        assertFalse(registry.isAllowed(ActionType.UNKNOWN))

        // Attempting to register UNKNOWN must be ignored.
        registry.register(
            CommandDefinition(
                actionType = ActionType.UNKNOWN,
                titleFa = "نامشخص",
                titleEn = "Unknown",
                requiresConfirmation = false
            )
        )
        assertFalse(registry.isAllowed(ActionType.UNKNOWN))
    }

    @Test
    fun `parser normalizes Arabic chars and ZWNJ into Persian cleanly`() {
        val normalized = parser.normalize("  كليد\u200Cي   جديد  ")
        assertEquals("کلید ی جدید", normalized)
    }

    @Test
    fun `validator rejects empty input and overly long commands`() {
        val empty = parser.parse("   ", CommandLanguage.FA)
        assertTrue(validator.validate(empty) is ValidationResult.Invalid)

        val tooLong = CommandModel(
            originalText = "a".repeat(AppConfig.MAX_COMMAND_LENGTH + 5),
            normalizedText = "a".repeat(AppConfig.MAX_COMMAND_LENGTH + 5),
            actionType = ActionType.OPEN_APP,
            language = CommandLanguage.EN,
            requiresConfirmation = false,
            executionStatus = ExecutionStatus.PENDING,
            resultMessage = ""
        )
        val result = validator.validate(tooLong)
        assertTrue(result is ValidationResult.Invalid)
        assertEquals("TEXT_TOO_LONG", (result as ValidationResult.Invalid).errorCode)
    }

    @Test
    fun `validator blocks shell injection tokens`() {
        val dangerousInputs = listOf(
            "open camera && rm -rf /",
            "چراغ قوه ; su -c reboot",
            "volume | sh -c id",
            "open app \$(whoami)"
        )
        dangerousInputs.forEach { raw ->
            val model = parser.parse(raw, CommandLanguage.EN).copy(actionType = ActionType.OPEN_APP)
            val result = validator.validate(model)
            assertTrue("Expected rejection for: $raw", result is ValidationResult.Invalid)
            assertEquals("UNSAFE_TOKEN", (result as ValidationResult.Invalid).errorCode)
        }
    }

    @Test
    fun `executor enforces confirmation on sensitive commands and returns Deferred otherwise`() = runTest {
        val callCommand = parser.parse("تماس با علی", CommandLanguage.FA)
        assertEquals(ActionType.CALL_CONTACT, callCommand.actionType)

        val unconfirmed = executor.execute(callCommand, userConfirmed = false)
        assertTrue(unconfirmed is MersanaResult.Success)
        assertEquals(
            ExecutionStatus.REQUIRES_CONFIRMATION,
            (unconfirmed as MersanaResult.Success).data.executionStatus
        )

        val confirmed = executor.execute(callCommand, userConfirmed = true)
        assertTrue(confirmed is MersanaResult.Deferred)

        val flashlight = parser.parse("چراغ قوه روشن", CommandLanguage.FA)
        val flashResult = executor.execute(flashlight, userConfirmed = false)
        assertTrue(flashResult is MersanaResult.Deferred)
    }

    @Test
    fun `language switch toggles RTL and LTR localized strings properly`() {
        val fa = mersanaStringsFor(CommandLanguage.FA)
        val en = mersanaStringsFor(CommandLanguage.EN)

        assertTrue(fa.isRtl)
        assertFalse(en.isRtl)
        assertEquals("مرسانا", fa.appName)
        assertEquals("Mersana", en.appName)
        assertNotNull(fa.developerValue)
        assertEquals(AppConfig.DEVELOPER_FA, fa.developerValue)
        assertEquals(AppConfig.DEVELOPER_FA, en.developerValue)
        assertFalse(fa.appSubtitle.contains("REDLINE VOICE", ignoreCase = true))
        assertFalse(en.appSubtitle.contains("REDLINE VOICE", ignoreCase = true))
    }
}
