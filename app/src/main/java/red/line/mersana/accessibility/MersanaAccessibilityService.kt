package red.line.mersana.accessibility

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Stage 1 Mersana AccessibilityService skeleton.
 * Only reports connection lifecycle state. Does NOT inspect window content or automate other apps.
 */
class MersanaAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        _isConnected.value = true
        _lastStatusTimestamp.value = System.currentTimeMillis()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Intentionally no-op in Stage 1: zero UI inspection or control of external apps.
    }

    override fun onInterrupt() {
        _lastStatusTimestamp.value = System.currentTimeMillis()
    }

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        _isConnected.value = false
        _lastStatusTimestamp.value = System.currentTimeMillis()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        instance = null
        _isConnected.value = false
        _lastStatusTimestamp.value = System.currentTimeMillis()
        super.onDestroy()
    }

    companion object {
        /** Used only to launch apps the user asked for by voice. */
        @Volatile
        var instance: MersanaAccessibilityService? = null
            private set

        private val _isConnected = MutableStateFlow(false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

        private val _lastStatusTimestamp = MutableStateFlow(0L)
        val lastStatusTimestamp: StateFlow<Long> = _lastStatusTimestamp.asStateFlow()

        internal fun updateConnectionForTest(connected: Boolean) {
            _isConnected.value = connected
        }
    }
}
