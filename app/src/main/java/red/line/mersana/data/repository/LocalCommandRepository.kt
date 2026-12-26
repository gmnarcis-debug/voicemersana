package red.line.mersana.data.repository

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import red.line.mersana.commands.ActionType
import red.line.mersana.commands.CommandLanguage
import red.line.mersana.commands.CommandModel
import red.line.mersana.commands.ExecutionStatus
import red.line.mersana.database.CommandDao
import red.line.mersana.database.CommandHistoryEntity
import red.line.mersana.domain.repository.CommandRepository

class LocalCommandRepository(
    private val commandDao: CommandDao
) : CommandRepository {

    override val commandHistory: Flow<List<CommandModel>> =
        commandDao.observeCommandHistory().map { list -> list.map { it.toDomain() } }

    override val latestCommand: Flow<CommandModel?> =
        commandDao.observeLatestCommand().map { it?.toDomain() }

    override suspend fun recordCommand(command: CommandModel): Long {
        return commandDao.insertCommand(command.toEntity())
    }

    override suspend fun deleteCommand(id: Long) {
        commandDao.deleteById(id)
    }

    override suspend fun clearAllHistory() {
        commandDao.clearAllHistory()
    }

    private fun CommandHistoryEntity.toDomain(): CommandModel {
        val action = ActionType.entries.firstOrNull { it.id == actionType } ?: ActionType.UNKNOWN
        val parsedParams = if (parametersSerialized.isBlank()) {
            emptyMap()
        } else {
            parametersSerialized.split("||")
                .mapNotNull { pair ->
                    val idx = pair.indexOf('=')
                    if (idx > 0) pair.substring(0, idx) to pair.substring(idx + 1) else null
                }
                .toMap()
        }
        return CommandModel(
            commandId = commandId,
            originalText = originalText,
            normalizedText = normalizedText,
            actionType = action,
            parameters = parsedParams,
            language = CommandLanguage.fromCode(language),
            requiresConfirmation = requiresConfirmation,
            executionStatus = ExecutionStatus.fromCode(executionStatus),
            resultMessage = resultMessage,
            createdAt = createdAt
        )
    }

    private fun CommandModel.toEntity(): CommandHistoryEntity {
        val serialized = parameters.entries.joinToString("||") { (k, v) -> "$k=$v" }
        return CommandHistoryEntity(
            commandId = commandId,
            originalText = originalText,
            normalizedText = normalizedText,
            actionType = actionType.id,
            parametersSerialized = serialized,
            language = language.code,
            requiresConfirmation = requiresConfirmation,
            executionStatus = executionStatus.code,
            resultMessage = resultMessage,
            createdAt = createdAt
        )
    }
}
