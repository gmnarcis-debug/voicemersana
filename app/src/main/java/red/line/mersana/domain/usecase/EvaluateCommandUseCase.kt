package red.line.mersana.domain.usecase

import red.line.mersana.commands.CommandExecutor
import red.line.mersana.commands.CommandLanguage
import red.line.mersana.commands.CommandModel
import red.line.mersana.commands.CommandParser
import red.line.mersana.commands.ExecutionStatus
import red.line.mersana.core.MersanaResult
import red.line.mersana.domain.repository.CommandRepository

/**
 * Stage 1 use case for dry-run parsing, security validation, and local history logging.
 * Does NOT execute device actions.
 */
class EvaluateCommandUseCase(
    private val parser: CommandParser,
    private val executor: CommandExecutor,
    private val commandRepository: CommandRepository
) {
    suspend operator fun invoke(
        rawText: String,
        language: CommandLanguage,
        saveToHistory: Boolean = true
    ): MersanaResult<CommandModel> {
        val parsed = parser.parse(rawText, language)
        val executionResult = executor.execute(parsed, userConfirmed = false)

        val finalModel = when (executionResult) {
            is MersanaResult.Success -> executionResult.data
            is MersanaResult.Deferred -> parsed.copy(
                executionStatus = ExecutionStatus.DEFERRED,
                resultMessage = executionResult.reason
            )
            is MersanaResult.Error -> parsed.copy(
                executionStatus = ExecutionStatus.REJECTED,
                resultMessage = executionResult.message
            )
        }

        if (saveToHistory) {
            commandRepository.recordCommand(finalModel)
        }

        return when (executionResult) {
            is MersanaResult.Error -> MersanaResult.Error(executionResult.code, executionResult.message)
            is MersanaResult.Deferred -> MersanaResult.Deferred(executionResult.featureName, executionResult.reason)
            is MersanaResult.Success -> MersanaResult.Success(finalModel, executionResult.message)
        }
    }
}
