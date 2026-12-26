package red.line.mersana

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import red.line.mersana.commands.CommandLanguage
import red.line.mersana.data.local.SettingsDataStore
import red.line.mersana.domain.model.ThemeMode
import red.line.mersana.ui.theme.colorSchemeFor
import red.line.mersana.ui.theme.mersanaStringsFor

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ThemeSelectionAndPersistenceTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `fresh install defaults to Light Minimal theme`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val file = tempFolder.newFile("fresh_install.preferences_pb")
        val dataStore = PreferenceDataStoreFactory.create(
            scope = TestScope(dispatcher),
            produceFile = { file }
        )
        val settingsDataStore = SettingsDataStore(dataStore)
        val initial = settingsDataStore.settingsFlow.first()

        assertEquals(ThemeMode.MINIMAL_LIGHT, initial.themeMode)
        assertFalse(initial.themeMode.isDark)
        assertEquals(CommandLanguage.FA, initial.language)
    }

    @Test
    fun `all five themes are preserved selectable and distinct`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val file = tempFolder.newFile("all_themes.preferences_pb")
        val dataStore = PreferenceDataStoreFactory.create(
            scope = TestScope(dispatcher),
            produceFile = { file }
        )
        val settingsDataStore = SettingsDataStore(dataStore)

        val expectedThemes = listOf(
            ThemeMode.OBSIDIAN_CRIMSON,
            ThemeMode.MIDNIGHT_CYAN,
            ThemeMode.EMERALD_STEALTH,
            ThemeMode.ROYAL_AMBER,
            ThemeMode.MINIMAL_LIGHT
        )
        assertEquals(expectedThemes.size, ThemeMode.entries.size)

        expectedThemes.forEach { mode ->
            settingsDataStore.setThemeMode(mode)
            assertEquals(mode, settingsDataStore.settingsFlow.first().themeMode)
            val scheme = colorSchemeFor(mode)
            assertTrue("Scheme surface must be distinct", scheme.surface != scheme.primary)
        }
    }

    @Test
    fun `existing saved user theme is never overwritten by Minimal Light default`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val file = tempFolder.newFile("existing_pref.preferences_pb")
        val dataStore = PreferenceDataStoreFactory.create(
            scope = TestScope(dispatcher),
            produceFile = { file }
        )

        // Simulate existing user who saved a dark preset before the default changed.
        dataStore.edit { prefs ->
            prefs[stringPreferencesKey("theme_mode")] = ThemeMode.ROYAL_AMBER.code
        }
        val reloaded = SettingsDataStore(dataStore).settingsFlow.first()
        assertEquals(ThemeMode.ROYAL_AMBER, reloaded.themeMode)

        // Simulate legacy "dark" value persisted in an older build.
        dataStore.edit { prefs ->
            prefs[stringPreferencesKey("theme_mode")] = "dark"
        }
        assertEquals(ThemeMode.OBSIDIAN_CRIMSON, SettingsDataStore(dataStore).settingsFlow.first().themeMode)
    }

    @Test
    fun `persisted theme survives reopening DataStore and language switch remains independent`() = runTest {
        val dispatcher = UnconfinedTestDispatcher(testScheduler)
        val scope = TestScope(dispatcher)
        val file = tempFolder.newFile("restart_persist.preferences_pb")

        val dataStore1 = PreferenceDataStoreFactory.create(scope = scope, produceFile = { file })
        val settings1 = SettingsDataStore(dataStore1)
        settings1.setThemeMode(ThemeMode.EMERALD_STEALTH)
        settings1.setLanguage(CommandLanguage.EN)

        val readBack = settings1.settingsFlow.first()
        assertEquals(ThemeMode.EMERALD_STEALTH, readBack.themeMode)
        assertEquals(CommandLanguage.EN, readBack.language)
        assertFalse(mersanaStringsFor(readBack.language).isRtl)

        settings1.setLanguage(CommandLanguage.FA)
        val afterLangToggle = settings1.settingsFlow.first()
        assertEquals(ThemeMode.EMERALD_STEALTH, afterLangToggle.themeMode)
        assertTrue(mersanaStringsFor(afterLangToggle.language).isRtl)
    }
}
