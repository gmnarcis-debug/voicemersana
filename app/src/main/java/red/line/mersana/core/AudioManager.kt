package red.line.mersana.core

import android.content.Context
import android.media.AudioManager as AndroidAudioManager

/**
 * Read-only audio environment snapshot.
 * Does NOT open the microphone or record raw audio in Stage 1.
 */
data class AudioEnvironmentState(
    val isMicrophoneMuted: Boolean,
    val mediaVolume: Int,
    val mediaMaxVolume: Int,
    val audioMode: Int
)

class MersanaAudioManager(private val context: Context) {
    private val systemAudioManager: AndroidAudioManager?
        get() = context.getSystemService(Context.AUDIO_SERVICE) as? AndroidAudioManager

    fun readEnvironmentState(): AudioEnvironmentState {
        val manager = systemAudioManager ?: return AudioEnvironmentState(
            isMicrophoneMuted = false,
            mediaVolume = 0,
            mediaMaxVolume = 0,
            audioMode = AndroidAudioManager.MODE_NORMAL
        )
        return AudioEnvironmentState(
            isMicrophoneMuted = manager.isMicrophoneMute,
            mediaVolume = manager.getStreamVolume(AndroidAudioManager.STREAM_MUSIC),
            mediaMaxVolume = manager.getStreamMaxVolume(AndroidAudioManager.STREAM_MUSIC),
            audioMode = manager.mode
        )
    }
}
