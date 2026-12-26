package red.line.mersana.actions

import red.line.mersana.core.MersanaResult

/** Future contract for volume and media playback controls. */
interface MediaActions {
    suspend fun adjustVolume(deltaPercent: Int): MersanaResult<Unit>
    suspend fun togglePlayPause(): MersanaResult<Unit>
}
