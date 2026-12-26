package red.line.mersana.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface CommandDao {
    @Query("SELECT * FROM command_history ORDER BY created_at DESC")
    fun observeCommandHistory(): Flow<List<CommandHistoryEntity>>

    @Query("SELECT * FROM command_history ORDER BY created_at DESC LIMIT 1")
    fun observeLatestCommand(): Flow<CommandHistoryEntity?>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertCommand(entity: CommandHistoryEntity): Long

    @Query("DELETE FROM command_history WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM command_history")
    suspend fun clearAllHistory()

    @Query("SELECT COUNT(*) FROM command_history")
    suspend fun countHistory(): Int
}

@Dao
interface UserSettingsDao {
    @Query("SELECT * FROM user_settings ORDER BY setting_key ASC")
    fun observeAllSettings(): Flow<List<UserSettingsEntity>>

    @Query("SELECT setting_value FROM user_settings WHERE setting_key = :key LIMIT 1")
    suspend fun getSetting(key: String): String?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSetting(entity: UserSettingsEntity)

    @Query("DELETE FROM user_settings WHERE setting_key = :key")
    suspend fun deleteSetting(key: String)
}

@Dao
interface CustomCommandDao {
    @Query("SELECT * FROM custom_commands ORDER BY created_at DESC")
    fun observeCustomCommands(): Flow<List<CustomCommandEntity>>

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertCustomCommand(entity: CustomCommandEntity): Long

    @Update
    suspend fun updateCustomCommand(entity: CustomCommandEntity)

    @Query("DELETE FROM custom_commands WHERE id = :id")
    suspend fun deleteCustomCommand(id: Long)
}
