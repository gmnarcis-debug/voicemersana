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
import kotlin.math.floor
import kotlin.math.sqrt

/**
 * Contract for raw mono PCM 16-bit microphone capture feeding offline STT engines.
 */
interface AudioRecorder {
    val isRecording: Boolean
    val sampleRateHz: Int
    val actualSampleRateHz: Int get() = sampleRateHz
    val audioSourceName: String get() = "UNKNOWN"
    val captureStateLabel: String get() = if (isRecording) "RECORDING" else "IDLE"
    val bufferSizeBytes: Int get() = 0
    val lastErrorMessage: String get() = ""

    fun hasMicrophonePermission(): Boolean
    fun startRecording(): MersanaResult<Unit>
    fun readChunk(buffer: ByteArray): Int
    fun stopAndRelease()
}

/**
 * Computes normalized RMS audio level (0f..1f) from 16-bit little-endian PCM bytes.
 */
fun computePcmRmsLevel(pcmBytes: ByteArray, length: Int): Float {
    val evenLength = length and 1.inv()
    if (evenLength < 2) return 0f
    var sumSquares = 0.0
    val sampleCount = evenLength / 2
    var i = 0
    while (i + 1 < evenLength) {
        val low = pcmBytes[i].toInt() and 0xFF
        val high = pcmBytes[i + 1].toInt() shl 8
        val sample = (low or high).toShort().toDouble() / 32768.0
        sumSquares += sample * sample
        i += 2
    }
    return sqrt(sumSquares / sampleCount).toFloat().coerceIn(0f, 1f)
}

/**
 * Pure Kotlin linear resampler converting mono 16-bit little-endian PCM from any hardware
 * sample rate (e.g. 44100 Hz or 48000 Hz) to Vosk's required 16000 Hz.
 */
object Pcm16MonoResampler {
    const val TARGET_SAMPLE_RATE_HZ = 16000

    fun resampleTo16kHz(
        pcmBytes: ByteArray,
        length: Int,
        inputSampleRateHz: Int,
        targetSampleRateHz: Int = TARGET_SAMPLE_RATE_HZ
    ): ByteArray {
        val evenLength = length.coerceAtMost(pcmBytes.size) and 1.inv()
        if (evenLength < 2 || inputSampleRateHz <= 0) return ByteArray(0)
        if (inputSampleRateHz == targetSampleRateHz) {
            return pcmBytes.copyOf(evenLength)
        }

        val inputSamples = evenLength / 2
        val outputSamples = ((inputSamples.toLong() * targetSampleRateHz) / inputSampleRateHz).toInt()
        if (outputSamples <= 0) return ByteArray(0)

        val ratio = inputSampleRateHz.toDouble() / targetSampleRateHz.toDouble()
        val output = ByteArray(outputSamples * 2)

        for (outIdx in 0 until outputSamples) {
            val srcPos = outIdx * ratio
            val idx0 = floor(srcPos).toInt().coerceIn(0, inputSamples - 1)
            val idx1 = (idx0 + 1).coerceAtMost(inputSamples - 1)
            val frac = srcPos - idx0

            val s0 = readPcm16Sample(pcmBytes, idx0 * 2).toDouble()
            val s1 = readPcm16Sample(pcmBytes, idx1 * 2).toDouble()
            val interpolated = (s0 + (s1 - s0) * frac)
                .toInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())

            val outOffset = outIdx * 2
            output[outOffset] = (interpolated and 0xFF).toByte()
            output[outOffset + 1] = ((interpolated shr 8) and 0xFF).toByte()
        }
        return output
    }

    private fun readPcm16Sample(bytes: ByteArray, offset: Int): Short {
        val low = bytes[offset].toInt() and 0xFF
        val high = bytes[offset + 1].toInt() shl 8
        return (low or high).toShort()
    }
}

/**
 * Hardened Android AudioRecord wrapper configured for Vosk (MONO, PCM 16-bit, preferring 16kHz).
 *
 * Fixes applied during Stage 4 STT debugging:
 * - Tries VOICE_RECOGNITION first, then falls back cleanly to MIC if unavailable or fails init.
 * - Negotiates [16000, 48000, 44100] Hz and reads the TRUE `record.sampleRate` reported by HAL
 *   so non-16kHz audio is NEVER falsely fed to Vosk without resampling.
 * - Enforces even 16-bit PCM buffer sizing and checks `STATE_INITIALIZED` & `RECORDSTATE_RECORDING`.
 * - Preserves real error codes (including `ERROR_DEAD_OBJECT`) and exception messages.
 */
class AndroidAudioRecorder(
    private val context: Context,
    override val sampleRateHz: Int = Pcm16MonoResampler.TARGET_SAMPLE_RATE_HZ
) : AudioRecorder {

    @Volatile
    private var audioRecord: AudioRecord? = null
    private val recordingFlag = AtomicBoolean(false)

    @Volatile
    override var actualSampleRateHz: Int = sampleRateHz
        private set

    @Volatile
    override var audioSourceName: String = "NONE"
        private set

    @Volatile
    override var captureStateLabel: String = "IDLE"
        private set

    @Volatile
    override var bufferSizeBytes: Int = 0
        private set

    @Volatile
    override var lastErrorMessage: String = ""
        private set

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
        lastErrorMessage = ""
        if (!hasMicrophonePermission()) {
            captureStateLabel = "PERMISSION_DENIED"
            lastErrorMessage = "RECORD_AUDIO permission denied."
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

        val candidateSources = listOf(
            MediaRecorder.AudioSource.VOICE_RECOGNITION to "VOICE_RECOGNITION",
            MediaRecorder.AudioSource.MIC to "MIC"
        )
        val candidateRates = listOf(sampleRateHz, 48000, 44100).distinct()
        val errors = mutableListOf<String>()

        for ((source, sourceLabel) in candidateSources) {
            for (rate in candidateRates) {
                var candidateRecord: AudioRecord? = null
                try {
                    val minBufferSize = AudioRecord.getMinBufferSize(
                        rate,
                        AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT
                    )
                    if (minBufferSize <= 0) {
                        errors.add("$sourceLabel@$rate: getMinBufferSize=$minBufferSize")
                        continue
                    }

                    val bufferSize = ((minBufferSize * 2).coerceAtLeast(DEFAULT_CHUNK_BYTES)) and 1.inv()
                    candidateRecord = AudioRecord(
                        source,
                        rate,
                        AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT,
                        bufferSize
                    )

                    if (candidateRecord.state != AudioRecord.STATE_INITIALIZED) {
                        errors.add("$sourceLabel@$rate: state=${candidateRecord.state} (expected STATE_INITIALIZED)")
                        runCatching { candidateRecord.release() }
                        continue
                    }

                    candidateRecord.startRecording()
                    if (candidateRecord.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                        errors.add("$sourceLabel@$rate: recordingState=${candidateRecord.recordingState} (busy)")
                        runCatching { candidateRecord.release() }
                        continue
                    }

                    audioRecord = candidateRecord
                    actualSampleRateHz = candidateRecord.sampleRate.takeIf { it > 0 } ?: rate
                    audioSourceName = sourceLabel
                    bufferSizeBytes = bufferSize
                    captureStateLabel = "RECORDING"
                    lastErrorMessage = ""
                    return MersanaResult.Success(Unit)
                } catch (se: SecurityException) {
                    runCatching { candidateRecord?.release() }
                    releaseInternal(setReleasedState = false)
                    captureStateLabel = "PERMISSION_DENIED"
                    lastErrorMessage = se.message ?: "SecurityException"
                    return MersanaResult.Error(
                        code = "PERMISSION_DENIED",
                        message = "دسترسی به میکروفون توسط سیستم رد شد.",
                        cause = se
                    )
                } catch (t: Throwable) {
                    errors.add("$sourceLabel@$rate: ${t.javaClass.simpleName}: ${t.message ?: "unknown"}")
                    runCatching { candidateRecord?.release() }
                }
            }
        }

        recordingFlag.set(false)
        captureStateLabel = "INIT_FAILED"
        lastErrorMessage = errors.joinToString(" | ").ifBlank { "No valid AudioRecord configuration found." }
        return MersanaResult.Error(
            code = "MIC_INIT_FAILED",
            message = "راه‌اندازی میکروفون ناموفق بود. جزئیات: $lastErrorMessage"
        )
    }

    override fun readChunk(buffer: ByteArray): Int {
        val record = audioRecord ?: run {
            lastErrorMessage = "AudioRecord is null"
            captureStateLabel = "ERROR"
            return AudioRecord.ERROR_INVALID_OPERATION
        }
        if (!recordingFlag.get()) return 0
        if (record.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
            lastErrorMessage = "AudioRecord recordingState=${record.recordingState}"
            captureStateLabel = "STOPPED"
            return AudioRecord.ERROR_INVALID_OPERATION
        }
        val evenCapacity = buffer.size and 1.inv()
        if (evenCapacity < 2) {
            lastErrorMessage = "Invalid PCM read buffer size: ${buffer.size}"
            return AudioRecord.ERROR_BAD_VALUE
        }

        return try {
            val result = record.read(buffer, 0, evenCapacity)
            if (result < 0) {
                lastErrorMessage = "AudioRecord.read returned $result"
                captureStateLabel = if (result == AudioRecord.ERROR_DEAD_OBJECT) "DEAD_OBJECT" else "ERROR"
            }
            result
        } catch (t: Throwable) {
            lastErrorMessage = "${t.javaClass.simpleName}: ${t.message ?: "read failed"}"
            captureStateLabel = "ERROR"
            AudioRecord.ERROR
        }
    }

    override fun stopAndRelease() {
        releaseInternal(setReleasedState = true)
    }

    private fun releaseInternal(setReleasedState: Boolean) {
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
        if (setReleasedState && captureStateLabel != "INIT_FAILED" && captureStateLabel != "ERROR" && captureStateLabel != "DEAD_OBJECT") {
            captureStateLabel = "RELEASED"
        }
    }

    companion object {
        const val DEFAULT_CHUNK_BYTES = 4096
    }
}
