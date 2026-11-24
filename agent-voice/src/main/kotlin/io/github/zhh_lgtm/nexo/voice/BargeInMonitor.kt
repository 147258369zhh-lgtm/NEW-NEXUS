package io.github.zhh_lgtm.nexo.voice

/** 打断监测是否真正具备“听见用户”的能力，以及为此挂上的系统音频效果。 */
data class BargeInMonitorStatus(
    val canHearUser: Boolean,
    val effects: String = "",
    val reason: String? = null,
)

/**
 * 播放期间的开麦监测。
 *
 * 半双工的打断检测依赖系统回声消除：喇叭正在放 Nexo 自己的声音，只有 AEC 把这条回路压下去，
 * 麦克风里剩下的人声才有意义。拿不到 AEC 时不做“听见就停”的自动判断，只保留用户明确点击
 * 麦克风的打断入口，避免 TTS 声音把自己打断。
 */
interface BargeInMonitor {
    /** 异步启动；结果经 [onArmed] 回到调用方。重复调用前请先 [stop]。 */
    fun start(onArmed: (BargeInMonitorStatus) -> Unit, onLevel: (Float) -> Unit, onTriggered: () -> Unit)

    /** 请求停止，不阻塞调用线程。 */
    fun stop()

    /** 等待采集线程真正退出，最多 [timeoutMs]。 */
    suspend fun awaitStopped(timeoutMs: Long = 600)

    /** Non-null transfers the existing microphone; the new owner must finish/cancel it. */
    fun takeSpeechCapture(): SpeechAudioCapture? = null
}

/**
 * 人声检测：只看“明显高于当前回声底噪并持续一小段时间”的信号。
 *
 * 底噪跟踪刻意做成“慢涨慢落”：喇叭里漏进来的回声把基线抬上去后不会因为一个音节的间隙就塌掉，
 * 因此连续的朗读不会触发；而用户开口时电平会稳定越过基线并持续到 [holdMs]。
 * 候选期间暂停更新底噪——否则持续说话会把判定门槛一起抬高，越说越判不出来。
 */
class VoiceBargeInDetector(
    private val absoluteThreshold: Float = ABSOLUTE_THRESHOLD,
    private val floorRatio: Float = FLOOR_RATIO,
    private val holdMs: Long = HOLD_MS,
    private val warmupMs: Long = WARMUP_MS,
) {
    private var startedAtMs = -1L
    private var floor = 0f
    private var candidateSinceMs = -1L
    private var candidateGate = 0f
    private var fired = false

    fun reset(startedAtMs: Long) {
        this.startedAtMs = startedAtMs
        floor = 0f
        candidateSinceMs = -1L
        candidateGate = 0f
        fired = false
    }

    /** @return 首次判定为打断时返回 true；同一段监测只会返回一次。 */
    fun observe(rms: Float, nowMs: Long): Boolean {
        if (startedAtMs < 0 || fired) return false
        if (nowMs - startedAtMs < warmupMs) {
            updateFloor(rms)
            return false
        }
        if (candidateSinceMs < 0) {
            val gate = maxOf(absoluteThreshold, floor * floorRatio)
            if (rms >= gate) {
                candidateSinceMs = nowMs
                candidateGate = gate
            } else {
                updateFloor(rms)
            }
            return false
        }
        // 掉回底噪附近说明只是音节起伏，重新计时。
        if (rms < candidateGate * RELEASE_RATIO) {
            candidateSinceMs = -1L
            updateFloor(rms)
            return false
        }
        if (nowMs - candidateSinceMs < holdMs) return false
        fired = true
        return true
    }

    private fun updateFloor(rms: Float) {
        floor = if (rms > floor) {
            floor + (rms - floor) * FLOOR_RISE
        } else {
            floor + (rms - floor) * FLOOR_FALL
        }
    }

    private companion object {
        /** 归一化到 0..1 的 RMS；比这更低的气流声不值得打断朗读。 */
        const val ABSOLUTE_THRESHOLD = 0.010f
        /** 需要明显高于回声底噪，避免与朗读本身混淆。 */
        const val FLOOR_RATIO = 1.8f
        const val HOLD_MS = 180L
        const val WARMUP_MS = 320L
        const val FLOOR_RISE = 0.08f
        const val FLOOR_FALL = 0.004f
/** 候选期间允许的回落幅度；低于此值视为重新开始判断。 */
        const val RELEASE_RATIO = 0.7f
    }
}
