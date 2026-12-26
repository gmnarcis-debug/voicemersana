package red.line.mersana

import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import red.line.mersana.accessibility.MersanaAccessibilityService
import red.line.mersana.core.AppConfig
import red.line.mersana.core.AssistantState
import red.line.mersana.core.DefaultVoiceController
import red.line.mersana.permissions.PermissionManager
import red.line.mersana.permissions.RootManager
import red.line.mersana.permissions.RootStatus
import red.line.mersana.service.VoiceForegroundService
import red.line.mersana.service.VoiceServiceRuntimeState
import red.line.mersana.speech.PlannedOfflineSttContract
import red.line.mersana.speech.PlannedOfflineTtsContract
import red.line.mersana.speech.PlannedWakeWordContract

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ServiceAndPermissionsTest {

    @After
    fun tearDown() {
        VoiceForegroundService.resetStateForTest()
        MersanaAccessibilityService.updateConnectionForTest(false)
    }

    @Test
    fun `root manager reports binary detected safely without executing shell commands`() {
        val rooted = RootManager(
            fileExistsProvider = { path -> path == "/system/xbin/su" },
            buildTagsProvider = { "release-keys" }
        )
        val (rootedStatus, path) = rooted.detectRootStatus()
        assertEquals(RootStatus.ROOT_BINARY_DETECTED, rootedStatus)
        assertEquals("/system/xbin/su", path)

        val unrooted = RootManager(
            fileExistsProvider = { false },
            buildTagsProvider = { "release-keys" }
        )
        val (unrootedStatus, emptyPath) = unrooted.detectRootStatus()
        assertEquals(RootStatus.NOT_ROOTED, unrootedStatus)
        assertNull(emptyPath)
    }

    @Test
    fun `permission manager reports live accessibility and service states`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val manager = PermissionManager(context, RootManager(fileExistsProvider = { false }))

        val initial = manager.snapshot()
        assertFalse(initial.accessibilityEnabled)
        assertFalse(initial.backgroundServiceActive)
        assertEquals(RootStatus.NOT_ROOTED, initial.rootStatus)

        MersanaAccessibilityService.updateConnectionForTest(true)
        VoiceForegroundService.resetStateForTest(VoiceServiceRuntimeState(isRunning = true, startedAtMillis = 123L))

        val updated = manager.snapshot()
        assertTrue(updated.accessibilityEnabled)
        assertTrue(updated.backgroundServiceActive)
        assertNotNull(manager.createAccessibilitySettingsIntent())
    }

    @Test
    fun `voice controller transitions honestly and handles emergency stop`() {
        val controller = DefaultVoiceController(
            sttEngine = PlannedOfflineSttContract(),
            wakeWordEngine = PlannedWakeWordContract(),
            ttsEngine = PlannedOfflineTtsContract()
        )
        assertEquals(AssistantState.IDLE, controller.status.value.assistantState)
        assertFalse(controller.status.value.sttReady)
        assertFalse(controller.status.value.wakeWordReady)
        assertFalse(controller.status.value.offlineTtsReady)
        assertEquals(AppConfig.WAKE_WORD_FA, controller.status.value.activeWakeWord)

        controller.onServiceStarted()
        assertEquals(AssistantState.SERVICE_INFRASTRUCTURE_ACTIVE, controller.status.value.assistantState)

        controller.emergencyStop()
        assertEquals(AssistantState.EMERGENCY_STOPPED, controller.status.value.assistantState)

        controller.onServiceStopped()
        assertEquals(AssistantState.IDLE, controller.status.value.assistantState)
    }

    @Test
    fun `foreground service prevents duplicate starts and stops cleanly on emergency action`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val serviceController = Robolectric.buildService(VoiceForegroundService::class.java).create()
        val service = serviceController.get()

        val startIntent = Intent(context, VoiceForegroundService::class.java).apply {
            action = AppConfig.ACTION_START_SERVICE
        }
        service.onStartCommand(startIntent, 0, 1)
        val firstStartTimestamp = VoiceForegroundService.serviceState.value.startedAtMillis
        assertTrue(VoiceForegroundService.serviceState.value.isRunning)

        // Second start must be ignored (no duplicate instance override).
        service.onStartCommand(startIntent, 0, 2)
        assertEquals(firstStartTimestamp, VoiceForegroundService.serviceState.value.startedAtMillis)

        // Emergency stop must immediately clear running state and record reason.
        val stopIntent = Intent(context, VoiceForegroundService::class.java).apply {
            action = AppConfig.ACTION_EMERGENCY_STOP
        }
        service.onStartCommand(stopIntent, 0, 3)
        assertFalse(VoiceForegroundService.serviceState.value.isRunning)
        assertEquals("EMERGENCY_STOP", VoiceForegroundService.serviceState.value.lastStopReason)
    }
}
