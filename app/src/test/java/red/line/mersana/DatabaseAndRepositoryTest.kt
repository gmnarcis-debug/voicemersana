package red.line.mersana

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import red.line.mersana.commands.ActionType
import red.line.mersana.commands.CommandLanguage
import red.line.mersana.commands.CommandModel
import red.line.mersana.commands.ExecutionStatus
import red.line.mersana.data.local.SettingsDataStore
import red.line.mersana.data.repository.LocalCommandRepository
import red.line.mersana.data.repository.LocalSettingsRepository
import red.line.mersana.database.AppDatabase
import red.line.mersana.database.CustomCommandEntity
import red.line.mersana.database.UserSettingsEntity
import red.line.mersana.domain.model.ThemeMode

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DatabaseAndRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var database: AppDatabase
    private lateinit var commandRepository: LocalCommandRepository

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        commandRepository = LocalCommandRepository(database.commandDao())
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun `command repository inserts queries and clears history accurately`() = runTest {
        assertNull(commandRepository.latestCommand.first())

        val first = CommandModel(
            commandId = "c1",
            originalText = "چراغ قوه",
            normalizedText = "چراغ قوه",
            actionType = ActionType.TOGGLE_FLASHLIGHT,
            parameters = mapOf("mode" to "toggle"),
            language = CommandLanguage.FA,
            requiresConfirmation = false,
            executionStatus = ExecutionStatus.DEFERRED,
            resultMessage = "deferred",
            createdAt = 1000L
        )
        val second = CommandModel(
            commandId = "c2",
            originalText = "open settings",
            normalizedText = "open settings",
            actionType = ActionType.OPEN_APP,
            language = CommandLanguage.EN,
            requiresConfirmation = false,
            executionStatus = ExecutionStatus.DEFERRED,
            resultMessage = "deferred",
            createdAt = 2000L
        )

        commandRepository.recordCommand(first)
        commandRepository.recordCommand(second)

        val history = commandRepository.commandHistory.first()
        assertEquals(2, history.size)
        assertEquals("c2", history.first().commandId)
        assertEquals("toggle", history.last().parameters["mode"])

        commandRepository.clearAllHistory()
        assertEquals(0, database.commandDao().countHistory())
    }

    @Test
    fun `custom command and user settings DAOs persist records`() = runTest {
        database.userSettingsDao().upsertSetting(UserSettingsEntity("lang", "en"))
        assertEquals("en", database.userSettingsDao().getSetting("lang"))

        val customId = database.customCommandDao().insertCustomCommand(
            CustomCommandEntity(
                triggerPhrase = "حالت شب",
                targetActionType = ActionType.ADJUST_BRIGHTNESS.id,
                language = "fa",
                requiresConfirmation = true,
                isEnabled = false
            )
        )
        assertTrue(customId > 0)
        val customs = database.customCommandDao().observeCustomCommands().first()
        assertEquals(1, customs.size)
        assertEquals("حالت شب", customs.first().triggerPhrase)
    }

    @Test
    fun `datastore and settings repository persist language theme and toggles`() = runTest {
        val testDispatcher = UnconfinedTestDispatcher(testScheduler)
        val testScope = TestScope(testDispatcher)
        val dataStoreFile = tempFolder.newFile("test_settings.preferences_pb")
        val dataStore = PreferenceDataStoreFactory.create(
            scope = testScope,
            produceFile = { dataStoreFile }
        )
        val settingsDataStore = SettingsDataStore(dataStore)
        val settingsRepo = LocalSettingsRepository(settingsDataStore, database.userSettingsDao())

        val defaults = settingsRepo.settings.first()
        assertEquals(CommandLanguage.FA, defaults.language)
        assertEquals(ThemeMode.MINIMAL_LIGHT, defaults.themeMode)
        assertTrue(defaults.saveCommandHistory)

        settingsRepo.updateLanguage(CommandLanguage.EN)
        settingsRepo.updateThemeMode(ThemeMode.MIDNIGHT_CYAN)
        settingsRepo.updateSaveCommandHistory(false)

        val updated = settingsRepo.settings.first()
        assertEquals(CommandLanguage.EN, updated.language)
        assertEquals(ThemeMode.MIDNIGHT_CYAN, updated.themeMode)
        assertEquals(ThemeMode.OBSIDIAN_CRIMSON, ThemeMode.fromCode("dark"))
        assertEquals(ThemeMode.MINIMAL_LIGHT, ThemeMode.fromCode("light"))
        assertFalse(updated.saveCommandHistory)

        // Verify mirrored in Room user_settings table
        assertEquals("en", database.userSettingsDao().getSetting("language_code"))
        assertEquals("midnight_cyan", database.userSettingsDao().getSetting("theme_mode"))
    }
}
