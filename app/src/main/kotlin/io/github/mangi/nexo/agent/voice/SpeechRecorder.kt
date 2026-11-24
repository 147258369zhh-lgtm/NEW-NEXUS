package io.github.mangi.nexo.agent.voice

import io.github.zhh_lgtm.nexo.voice.SpeechAudioCapture
import io.github.zhh_lgtm.nexo.voice.SpeechCaptureFormat
import io.github.zhh_lgtm.nexo.voice.speechFrameChannel
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal class SpeechRecorder(private val backgroundWake: Boolean = false) : SpeechAudioCapture {
    override val frames = speechFrameChannel()
    private val finishing = AtomicBoolean(false)
    @Volatile private var recorder: AudioRecord? = null

    override suspend fun record(onReady: () -> Unit, onLevel: (Float) -> Unit) =
        record(onReady, onLevel) {}

    override suspend fun record(
        onReady: () -> Unit,
        onLevel: (Float) -> Unit,
        onWaveform: (FloatArray) -> Unit,
    ) = withContext(Dispatchers.IO) {
        try {
            if (finishing.get()) return@withContext
            if (!backgroundWake) BackgroundWakeWordRuntime.yieldMicrophone()
            SpeechBargeInMonitor.awaitCaptureReleased()
            if (finishing.get()) return@withContext
            val minimum = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            if (minimum <= 0) throw SpeechFailure(SpeechErrorCode.AUDIO, "设备不支持语音录音格式")
            val audio = try {
                AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minimum, FRAME_BYTES * 2))
            } catch (_: IllegalArgumentException) {
                throw SpeechFailure(SpeechErrorCode.AUDIO, "无法初始化麦克风")
            }
            recorder = audio
            if (audio.state != AudioRecord.STATE_INITIALIZED) throw SpeechFailure(SpeechErrorCode.AUDIO, "无法初始化麦克风")
            if (finishing.get()) return@withContext
            try {
                audio.startRecording()
            } catch (_: IllegalStateException) {
                if (finishing.get()) return@withContext
                throw SpeechFailure(SpeechErrorCode.AUDIO, "麦克风不可用，可能正被其他应用占用")
            }
            if (audio.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                throw SpeechFailure(SpeechErrorCode.AUDIO, "麦克风不可用，可能正被其他应用占用")
            }
            onReady()
            var total = 0
            while (!finishing.get() && total < MAX_BYTES) {
                val frame = ByteArray(minOf(FRAME_BYTES, MAX_BYTES - total))
                val count = audio.read(frame, 0, frame.size)
                if (count <= 0 && finishing.get()) break
                if (count <= 0 || count % 2 != 0) throw SpeechFailure(SpeechErrorCode.AUDIO, "麦克风读取失败")
                val bytes = if (count == frame.size) frame else frame.copyOf(count)
                val sent = frames.trySend(bytes)
                if (sent.isFailure) {
                    if (finishing.get() && sent.isClosed) break
                    throw SpeechFailure(SpeechErrorCode.BACKPRESSURE, "网络上传不及时，请重试")
                }
                total += count
                var energy = 0.0
                for (index in bytes.indices step 2) {
                    val sample = ((bytes[index].toInt() and 255) or (bytes[index + 1].toInt() shl 8)).toShort().toDouble()
                    energy += sample * sample
                }
                onLevel((sqrt(energy / (count / 2)) / 4000).toFloat().coerceIn(0f, 1f))
                onWaveform(timeDomainWaveform(bytes, count))
            }
        } catch (denied: SecurityException) {
            throw denied.speechFailure()
        } finally {
            finishing.set(true)
            val audio = recorder
            recorder = null
            try {
                audio?.release()
            } finally {
                frames.close()
            }
        }
    }

    override fun finish() {
        finishing.set(true)
        // stop 解除阻塞 read；由录音协程在 finally 中唯一释放实例。
        try {
            recorder?.stop()
        } catch (_: IllegalStateException) {
            // Not initialized or already stopped.
        } catch (_: SecurityException) {
            // Permission was revoked; the recording coroutine still owns release.
        }
    }

    override fun cancel() { finish(); frames.cancel() }

    companion object {
        const val RATE = SpeechCaptureFormat.RATE
        const val FRAME_BYTES = 6_400
        const val MAX_BYTES = SpeechCaptureFormat.MAX_BYTES
    }
}

/** A fixed-size, time-domain snapshot for the voice orb; no audio history leaves this callback. */
private fun timeDomainWaveform(bytes: ByteArray, count: Int, targetSamples: Int = 128): FloatArray {
    val samples = count / 2
    if (samples <= 0) return FloatArray(targetSamples)
    return FloatArray(targetSamples) { slot ->
        val start = slot * samples / targetSamples
        val end = ((slot + 1) * samples / targetSamples).coerceAtLeast(start + 1)
        var peak = 0
        for (sampleIndex in start until minOf(end, samples)) {
            val byteIndex = sampleIndex * 2
            val sample = ((bytes[byteIndex].toInt() and 255) or (bytes[byteIndex + 1].toInt() shl 8)).toShort().toInt()
            if (kotlin.math.abs(sample) > kotlin.math.abs(peak)) peak = sample
        }
        (peak / 32768f).coerceIn(-1f, 1f)
    }
}

internal fun pcmToWav(pcm: ByteArray, sampleRate: Int = SpeechRecorder.RATE): ByteArray {
    require(sampleRate > 0) { "Sample rate must be positive" }
    return ByteBuffer.allocate(44 + pcm.size)
        .order(ByteOrder.LITTLE_ENDIAN).apply {
        put("RIFF".toByteArray()); putInt(36 + pcm.size); put("WAVEfmt ".toByteArray())
        putInt(16); putShort(1); putShort(1); putInt(sampleRate)
        putInt(sampleRate * 2); putShort(2); putShort(16)
        put("data".toByteArray()); putInt(pcm.size); put(pcm)
        }.array()
}

internal suspend fun collectSpeechAudio(frames: kotlinx.coroutines.channels.ReceiveChannel<ByteArray>): ByteArray {
    val pcm = collectSpeechPcm(frames)
    return pcmToWav(pcm)
}

/** 本地语音适配器直接消费 16 kHz、16-bit、单声道 PCM。 */
internal suspend fun collectSpeechPcm(
    frames: kotlinx.coroutines.channels.ReceiveChannel<ByteArray>,
): ByteArray {
    val out = ByteArrayOutputStream()
    for (frame in frames) {
        if (out.size() + frame.size > SpeechRecorder.MAX_BYTES) {
            throw SpeechFailure(SpeechErrorCode.AUDIO, "录音超过长度限制")
        }
        out.write(frame)
    }
    if (out.size() == 0) throw SpeechFailure(SpeechErrorCode.NO_SPEECH, "没有录到语音，请重试")
    return out.toByteArray()
}
