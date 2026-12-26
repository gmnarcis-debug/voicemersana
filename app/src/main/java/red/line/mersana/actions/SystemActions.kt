package red.line.mersana.actions

import red.line.mersana.core.MersanaResult

/** Future contract for allowed system controls (flashlight, safe brightness bounds). */
interface SystemActions {
    suspend fun setFlashlight(enabled: Boolean): MersanaResult<Unit>
    suspend fun setBrightness(percent: Int): MersanaResult<Unit>
}
