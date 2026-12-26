package red.line.mersana.database

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "command_history",
    indices = [Index(value = ["created_at"]), Index(value = ["command_id"], unique = true)]
)
data class CommandHistoryEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    @ColumnInfo(name = "command_id")
    val commandId: String,
    @ColumnInfo(name = "original_text")
    val originalText: String,
    @ColumnInfo(name = "normalized_text")
    val normalizedText: String,
    @ColumnInfo(name = "action_type")
    val actionType: String,
    @ColumnInfo(name = "parameters_serialized")
    val parametersSerialized: String = "",
    @ColumnInfo(name = "language")
    val language: String,
    @ColumnInfo(name = "requires_confirmation")
    val requiresConfirmation: Boolean,
    @ColumnInfo(name = "execution_status")
    val executionStatus: String,
    @ColumnInfo(name = "result_message")
    val resultMessage: String,
    @ColumnInfo(name = "created_at")
    val createdAt: Long
)

@Entity(tableName = "user_settings")
data class UserSettingsEntity(
    @PrimaryKey
    @ColumnInfo(name = "setting_key")
    val settingKey: String,
    @ColumnInfo(name = "setting_value")
    val settingValue: String,
    @ColumnInfo(name = "updated_at")
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "custom_commands",
    indices = [Index(value = ["trigger_phrase"], unique = true)]
)
data class CustomCommandEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    @ColumnInfo(name = "trigger_phrase")
    val triggerPhrase: String,
    @ColumnInfo(name = "target_action_type")
    val targetActionType: String,
    @ColumnInfo(name = "language")
    val language: String = "fa",
    @ColumnInfo(name = "requires_confirmation")
    val requiresConfirmation: Boolean = true,
    @ColumnInfo(name = "is_enabled")
    val isEnabled: Boolean = false,
    @ColumnInfo(name = "created_at")
    val createdAt: Long = System.currentTimeMillis()
)
