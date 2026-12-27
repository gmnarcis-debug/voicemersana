package red.line.mersana.commands

import red.line.mersana.core.MersanaResult

/**
 * Contract for validating and executing allowlisted commands safely.
 */
interface CommandExecutor {
    suspend fun execute(command: CommandModel, userConfirmed: Boolean = false): MersanaResult<CommandModel>
}

/**
 * Stage 1 safe executor: enforces full validation and confirmation policy,
 * rejects unknown/unsafe input, and honestly reports Deferred for planned actions.
 * Never executes device commands, shell commands, or fake successes.
 */
class SafeStageOneCommandExecutor(
    private val validator: CommandValidator
) : CommandExecutor {

    override suspend fun execute(
        command: CommandModel,
        userConfirmed: Boolean
    ): MersanaResult<CommandModel> {
        return when (val validation = validator.validate(command)) {
            is ValidationResult.Invalid -> {
                MersanaResult.Error(
                    code = validation.errorCode,
                    message = validation.reason
                )
            }
            is ValidationResult.RequiresConfirmation -> {
                if (!userConfirmed) {
                    val awaiting = command.copy(
                        requiresConfirmation = true,
                        executionStatus = ExecutionStatus.REQUIRES_CONFIRMATION,
                        resultMessage = validation.reason
                    )
                    MersanaResult.Success(awaiting, validation.reason)
                } else {
                    MersanaResult.Deferred(
                        featureName = validation.definition.titleFa,
                        reason = "این آزمایش فقط بررسی می‌کند؛ برای اجرا «مرسانا» را صدا بزنید."
                    )
                }
            }
            is ValidationResult.Valid -> {
                MersanaResult.Deferred(
                    featureName = validation.definition.titleFa,
                    reason = "این آزمایش فقط بررسی می‌کند؛ برای اجرا «مرسانا» را صدا بزنید."
                )
            }
        }
    }
}
