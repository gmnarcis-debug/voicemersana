package red.line.mersana.speech

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import androidx.core.content.ContextCompat
import red.line.mersana.core.MersanaResult
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.sqrt

/**
 * Contract for raw 16kHz mono PCM microphone capture feeding offline STT engines.
 */
interface AudioRecorder {
    val isRecording: Boolean
    val sampleRateHz: Int

    fun hasMicrophonePermission(): Boolean
    fun startRecording(): MersanaResult<Unit>
    fun readChunk(buffer: ByteArray): Int
    fun stopAndRelease()
}

/**
 * Computes normalized RMS audio level (0f..1f) from 16-bit little-endian PCM bytes.
 */
fun computePcmRmsLevel(pcmBytes: ByteArray, length: Int): Float {
    if (length < 2) return 0f
    var sumSquares = 0.0
    val sampleCount = length / 2
    var i = 0
    while (i + 1 < length) {
        val low = pcmBytes[i].toInt() and 0xFF
        val high = pcmBytes[i + 1].toInt() shl 8
        val sample = (low or high).toShort().toDouble() / 32768.0
        sumSquares += sample * sample
        i += 2
    }
    return sqrt(sumSquares / sampleCount).toFloat().coerceIn(0f, 1f)
}

/**
 * Real Android AudioRecord wrapper configured for Vosk (16kHz, MONO, PCM 16-bit).
 * Enforces permission checks, single active recording lock, busy/init error detection,
 * and guaranteed release with zero memory leaks or audio file storage.
 */
class AndroidAudioRecorder(
    private val context: Context,
    override val sampleRateHz: Int = 16000
) : AudioRecorder {

    private var audioRecord: AudioRecord? = null
    private val recordingFlag = AtomicBoolean(false)

    override val isRecording: Boolean
        get() = recordingFlag.get()

    override fun hasMicrophonePermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    @SuppressLint("MissingPermission")
    override fun startRecording(): MersanaResult<Unit> {
        if (!hasMicrophonePermission()) {
            return MersanaResult.Error(
                code = "PERMISSION_DENIED",
                message = "مجوز دسترسی به میکروفون (RECORD_AUDIO) داده نشده است."
            )
        }
        if (!recordingFlag.compareAndSet(false, true)) {
            return MersanaResult.Error(
                code = "ALREADY_RECORDING",
                message = "ضبط صوتی دیگری در حال اجرا است."
            )
        }

        return try {
            val minBufferSize = AudioRecord.getMinBufferSize(
                sampleRateHz,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            )
            if (minBufferSize <= 0) {
                recordingFlag.set(false)
                return MersanaResult.Error(
                    code = "MIC_UNAVAILABLE",
                    message = "فرمت صوتی ۱۶ کیلوهرتز روی این دستگاه پشتیبانی نمی‌شود."
                )
            }

            val bufferSize = (minBufferSize * 2).coerceAtLeast(DEFAULT_CHUNK_BYTES)
            val record = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                sampleRateHz,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufferSize
            )

            if (record.state != AudioRecord.STATE_INITIALIZED) {
                runCatching { record.release() }
                recordingFlag.set(false)
                return MersanaResult.Error(
                    code = "MIC_INIT_FAILED",
                    message = "راه‌اندازی میکروفون ناموفق بود؛ ممکن است برنامه دیگری در حال استفاده باشد."
                )
            }

            record.startRecording()
            if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                runCatching { record.release() }
                recordingFlag.set(false)
                return MersanaResult.Error(
                    code = "MIC_BUSY",
                    message = "میکروفون در دسترس نیست یا توسط برنامه دیگری اشغال شده است."
                )
            }

            audioRecord = record
            MersanaResult.Success(Unit)
        } catch (se: SecurityException) {
            releaseInternal()
            MersanaResult.Error(
                code = "PERMISSION_DENIED",
                message = "دسترسی به میکروفون توسط سیستم رد شد.",
                cause = se
            )
        } catch (t: Throwable) {
            releaseInternal()
            MersanaResult.Error(
                code = "MIC_ERROR",
                message = "خطا در دسترسی به میکروفون: ${t.message ?: "نامشخص"}",
                cause = t
            )
        }
    }

    override fun readChunk(buffer: ByteArray): Int {
        val record = audioRecord ?: return AudioRecord.ERROR_INVALID_OPERATION
        if (!recordingFlag.get()) return 0
        return runCatching {
            record.read(buffer, 0, buffer.size)
        }.getOrDefault(AudioRecord.ERROR)
    }

    override fun stopAndRelease() {
        releaseInternal()
    }

    private fun releaseInternal() {
        recordingFlag.set(false)
        val record = audioRecord
        audioRecord = null
        if (record != null) {
            runCatching {
                if (record.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    record.stop()
                }
            }
            runCatching { record.release() }
        }
    }

    companion object {
        const val DEFAULT_CHUNK_BYTES = 4096
    }
}
