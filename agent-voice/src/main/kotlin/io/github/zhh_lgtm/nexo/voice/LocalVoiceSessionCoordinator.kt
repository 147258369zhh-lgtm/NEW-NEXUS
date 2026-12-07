package io.github.zhh_lgtm.nexo.voice

import io.github.zhh_lgtm.nexo.application.api.AudioOwner
import io.github.zhh_lgtm.nexo.application.api.VoiceSessionSnapshot
import io.github.zhh_lgtm.nexo.application.api.VoiceState
import io.github.zhh_lgtm.nexo.application.api.VoiceStateMachine
import io.github.zhh_lgtm.nexo.application.api.VoiceTransition
import io.github.zhh_lgtm.nexo.kernel.api.VoiceSessionAction
import io.github.zhh_lgtm.nexo.kernel.api.VoiceSessionSnapshot as KernelVoiceSessionSnapshot
import io.github.zhh_lgtm.nexo.kernel.api.VoiceSessionState as KernelVoiceSessionState
import io.github.zhh_lgtm.nexo.kernel.api.VoiceSessionStateMachine
import io.github.zhh_lgtm.nexo.kernel.api.VoiceSessionSurface
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** 一轮本地语音对话的阶段。半双工：同一时刻只有一个方向在占用音频。 */
enum class VoiceSessionPhase { IDLE, LISTENING, THINKING, SPEAKING, STOPPING }

/** 打断来源：用于日志与后续调参，不参与界面文案。 */
enum class VoiceInterruptSource { VOICE, USER, OWNER }

data class VoiceSessionState(
    val phase: VoiceSessionPhase = VoiceSessionPhase.IDLE,
    /** Stable product-level state consumed by UI and remote surfaces. */
    val canonical: VoiceSessionSnapshot = VoiceSessionSnapshot(),
    /** Canonical kernel-api session state published on every transition. */
    val kernelState: KernelVoiceSessionState = KernelVoiceSessionState.IDLE,
    val kernelSnapshot: KernelVoiceSessionSnapshot = KernelVoiceSessionSnapshot(),
    /** 朗读期间是否真的能在麦克风里听见用户。 */
    val bargeInArmed: Boolean = false,
    /** 例如 "AEC+NS+AGC"，或无法开启时的原因。 */
    val bargeInDetail: String = "",
    val interruption: VoiceInterruptSource? = null,
)

/**
 * 助手浮窗的语音会话协调器：把“正在听 / 正在想 / 正在说 / 正在停”收敛成唯一的状态，
 * 并让打断只有一条路径——先平滑停止朗读、关掉监测麦克风，再启动识别。
 *
 * 线程约定：所有公开方法都在主线程调用。停止过程有硬超时，任何一步卡住都会回到 [VoiceSessionPhase.IDLE]，
 * 不会停在 STOPPING。
 */
class LocalVoiceSessionCoordinator(
    private val scope: CoroutineScope,
    private val stopSpeaking: suspend (fadeMs: Int) -> Unit,
    private val startListening: () -> Unit,
    private val monitorFactory: () -> BargeInMonitor? = { null },
    private val onMonitorLevel: (Float) -> Unit = {},
    private val onMonitoringChanged: (Boolean) -> Unit = {},
    private val fadeMs: Int = BARGE_IN_FADE_MS,
    private val stopTimeoutMs: Long = STOP_TIMEOUT_MS,
    private val startListeningWithCapture: ((SpeechAudioCapture) -> Unit)? = null,
    private val monotonicMillis: () -> Long,
    private val info: (String) -> Unit = {},
    private val warn: (String) -> Unit = {},
    private val dispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
    private val surface: VoiceSessionSurface = VoiceSessionSurface.ASSISTANT_OVERLAY,
    private val onKernelStateChanged: ((KernelVoiceSessionSnapshot) -> Unit)? = null,
) {
    private val mutableState = MutableStateFlow(VoiceSessionState())
    val state: StateFlow<VoiceSessionState> = mutableState.asStateFlow()

    private var monitor: BargeInMonitor? = null
    private var interruptJob: Job? = null
    private var interruptToken = 0L
    private var interrupting = false
    private var bargeInEnabled = true
    private var monitoringReservations = 0

    /** 最近一次打断的时间戳，供日志与“刚打断过就别再自动追问”之类的判断使用。 */
    var lastInterruptAtMs: Long = 0L
        private set

    fun setBargeInEnabled(enabled: Boolean) {
        if (bargeInEnabled == enabled) return
        bargeInEnabled = enabled
        if (!enabled) releaseMonitor()
        else if (state.value.phase == VoiceSessionPhase.SPEAKING) armMonitor()
    }

    fun onListeningStarted() {
        releaseMonitor()
        val canonical = VoiceStateMachine.transition(
            VoiceStateMachine.transition(state.value.canonical, VoiceTransition.Reset),
            VoiceTransition.StartListening,
        )
        val kernel = reduceKernel(VoiceSessionAction.ListeningStarted(surface = surface))
        publish(phase = VoiceSessionPhase.LISTENING, canonical = canonical, kernelSnapshot = kernel)
    }

    fun onListeningEnded() {
        if (state.value.phase == VoiceSessionPhase.LISTENING) {
            val kernel = reduceKernel(VoiceSessionAction.Completed)
            publish(
                phase = VoiceSessionPhase.IDLE,
                canonical = VoiceStateMachine.transition(state.value.canonical, VoiceTransition.Completed),
                kernelSnapshot = kernel,
            )
        }
    }

    fun onTranscribing() {
        if (state.value.kernelState != KernelVoiceSessionState.LISTENING) return
        val canonical = if (state.value.canonical.state == VoiceState.LISTENING) {
            VoiceStateMachine.transition(state.value.canonical, VoiceTransition.SpeechCaptured)
        } else {
            state.value.canonical
        }
        val kernel = reduceKernel(VoiceSessionAction.TranscribingStarted, resetIfRejected = false)
        publish(phase = state.value.phase, canonical = canonical, kernelSnapshot = kernel)
    }

    fun onThinking() {
        releaseMonitor()
        var canonical = when (state.value.canonical.state) {
            VoiceState.LISTENING -> VoiceStateMachine.transition(state.value.canonical, VoiceTransition.SpeechCaptured)
            VoiceState.TRANSCRIBING, VoiceState.THINKING -> state.value.canonical
            else -> VoiceSessionSnapshot(state = VoiceState.TRANSCRIBING)
        }
        if (canonical.state == VoiceState.TRANSCRIBING) {
            canonical = VoiceStateMachine.transition(canonical, VoiceTransition.ResponseStarted)
        }
        val kernel = reduceKernel(VoiceSessionAction.ThinkingStarted(surface = surface))
        publish(phase = VoiceSessionPhase.THINKING, canonical = canonical, kernelSnapshot = kernel)
    }

    fun onSpeakingStarted() {
        if (state.value.phase == VoiceSessionPhase.SPEAKING) return
        val canonical = if (state.value.canonical.state == VoiceState.THINKING) {
            VoiceStateMachine.transition(state.value.canonical, VoiceTransition.StartSpeaking)
        } else {
            VoiceSessionSnapshot(state = VoiceState.SPEAKING, audioOwner = AudioOwner.ASSISTANT_PLAYBACK)
        }
        val kernel = reduceKernel(VoiceSessionAction.SpeakingStarted(surface = surface))
        publish(phase = VoiceSessionPhase.SPEAKING, canonical = canonical, kernelSnapshot = kernel)
        armMonitor()
    }

    fun onSpeakingEnded() {
        if (state.value.phase != VoiceSessionPhase.SPEAKING) return
        releaseMonitor()
        val kernel = reduceKernel(VoiceSessionAction.Completed)
        publish(
            phase = VoiceSessionPhase.IDLE,
            canonical = VoiceStateMachine.transition(state.value.canonical, VoiceTransition.Completed),
            kernelSnapshot = kernel,
        )
    }

    /**
     * 用户主动要说话（点麦克风、按住说话）。
     * 朗读中走与语音打断完全相同的收尾路径；空闲时直接开麦。
     */
    fun requestListening() {
        when (state.value.phase) {
            VoiceSessionPhase.SPEAKING -> interrupt(VoiceInterruptSource.USER, listenAfter = true)
            VoiceSessionPhase.LISTENING, VoiceSessionPhase.STOPPING -> Unit
            else -> startListening()
        }
    }

    /** 只要停下朗读，不进入识别。 */
    fun stopSpeakingNow() {
        if (state.value.phase == VoiceSessionPhase.SPEAKING) {
            interrupt(VoiceInterruptSource.USER, listenAfter = false)
        }
    }

    fun release() {
        interruptToken++
        interrupting = false
        interruptJob?.cancel()
        interruptJob = null
        releaseMonitor()
        val resetKernel = reduceKernel(VoiceSessionAction.Reset)
        mutableState.value = VoiceSessionState(
            kernelState = resetKernel.state,
            kernelSnapshot = resetKernel,
        )
        onKernelStateChanged?.invoke(resetKernel)
    }

    private fun interrupt(source: VoiceInterruptSource, listenAfter: Boolean) {
        if (state.value.phase != VoiceSessionPhase.SPEAKING) {
            if (listenAfter) startListening()
            return
        }
        // 同一次打断只跑一条收尾链，避免监测回调与界面点击叠加出两次识别。
        if (interrupting) return
        interrupting = true
        val token = ++interruptToken
        lastInterruptAtMs = monotonicMillis()
        val monitorToClose = monitor
        monitor = null
        info("Nexo speech interrupted: source=$source")
        val interruptedKernel = reduceKernel(VoiceSessionAction.Interrupt(source.name.lowercase()))
        onKernelStateChanged?.invoke(interruptedKernel)
        val stoppingKernel = reduceKernel(VoiceSessionAction.StoppingStarted, current = interruptedKernel)
        mutableState.value = state.value.copy(
            phase = VoiceSessionPhase.STOPPING,
            canonical = if (state.value.canonical.state in setOf(VoiceState.SPEAKING, VoiceState.THINKING)) {
                VoiceStateMachine.transition(state.value.canonical, VoiceTransition.UserInterrupted)
            } else {
                VoiceSessionSnapshot(state = VoiceState.INTERRUPTED, audioOwner = AudioOwner.USER)
            },
            kernelState = stoppingKernel.state,
            kernelSnapshot = stoppingKernel,
            bargeInArmed = false,
            interruption = source,
        )
        onKernelStateChanged?.invoke(stoppingKernel)
        interruptJob = scope.launch(dispatcher) {
            var capture: SpeechAudioCapture? = null
            if (source == VoiceInterruptSource.VOICE && listenAfter && startListeningWithCapture != null) {
                capture = monitorToClose?.takeSpeechCapture()?.let { source ->
                    ReservedSpeechCapture(source) { scope.launch(dispatcher) { releaseMonitoringReservation() } }
                }
            }
            var delivered = false
            try {
                // Transfer AEC capture when available; otherwise release it before opening ASR.
                if (capture == null) monitorToClose?.let { current ->
                    try {
                        current.stop()
                        withTimeoutOrNull(MONITOR_CLOSE_TIMEOUT_MS) {
                            current.awaitStopped(MONITOR_CLOSE_TIMEOUT_MS)
                        }
                    } finally {
                        releaseMonitoringReservation()
                    }
                }
                val faded = withTimeoutOrNull(stopTimeoutMs) {
                    try {
                        stopSpeaking(fadeMs)
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        warn("Nexo speech stop failed: type=${failure.javaClass.simpleName}")
                    }
                }
                if (token != interruptToken) return@launch
                interrupting = false
                if (faded == null) warn("Nexo speech stop timed out, forcing idle")
                val idleKernel = reduceKernel(VoiceSessionAction.Completed)
                mutableState.value = state.value.copy(
                    phase = VoiceSessionPhase.IDLE,
                    canonical = VoiceSessionSnapshot(),
                    kernelState = idleKernel.state,
                    kernelSnapshot = idleKernel,
                    bargeInArmed = false,
                    interruption = null,
                )
                onKernelStateChanged?.invoke(idleKernel)
                if (listenAfter) {
                    if (capture != null) { startListeningWithCapture!!.invoke(capture); delivered = true }
                    else startListening()
                }
            } finally {
                if (token == interruptToken && interrupting) {
                    interrupting = false
                    val resetKernel = reduceKernel(VoiceSessionAction.Reset)
                    mutableState.value = VoiceSessionState(
                        kernelState = resetKernel.state,
                        kernelSnapshot = resetKernel,
                    )
                    onKernelStateChanged?.invoke(resetKernel)
                }
                if (capture != null) {
                    if (!delivered) capture.cancel()
                }
            }
        }
    }

    private fun armMonitor() {
        if (!bargeInEnabled || monitor != null) return
        val created = monitorFactory() ?: return
        monitor = created
        try {
            // Android 15+ 要求麦克风前台类型先于 AudioRecord.startRecording() 生效。
            acquireMonitoringReservation()
            created.start(
                onArmed = armed@{ status ->
                    if (monitor !== created) return@armed
                    val updatedKernel = if (state.value.kernelState == KernelVoiceSessionState.SPEAKING) {
                        reduceKernel(VoiceSessionAction.BargeInChanged(status.canHearUser), resetIfRejected = false)
                    } else {
                        state.value.kernelSnapshot
                    }
                    mutableState.value = state.value.copy(
                        kernelState = updatedKernel.state,
                        kernelSnapshot = updatedKernel,
                        bargeInArmed = status.canHearUser,
                        bargeInDetail = status.reason ?: status.effects,
                    )
                    onKernelStateChanged?.invoke(updatedKernel)
                    if (status.canHearUser) {
                        info("Nexo speech barge-in armed: effects=${status.effects}")
                    } else {
                        // All unavailable/no-AEC paths return before starting the AudioRecord. Release the
                        // foreground reservation immediately so the service does not claim a live microphone.
                        if (monitor === created) {
                            monitor = null
                            created.stop()
                            releaseMonitoringReservation()
                        }
                        info("Nexo speech barge-in limited to tap: ${status.reason}")
                    }
                },
                onLevel = onMonitorLevel,
                onTriggered = triggered@{
                    if (monitor !== created) return@triggered
                    // Keep the monitor attached until interrupt() has stopped and awaited the capture
                    // thread. Otherwise the recognizer can acquire the microphone before it is released.
                    interrupt(VoiceInterruptSource.VOICE, listenAfter = true)
                },
            )
        } catch (error: Throwable) {
            if (monitor === created) monitor = null
            releaseMonitoringReservation()
            throw error
        }
    }

    private fun releaseMonitor() {
        val current = monitor ?: return
        monitor = null
        current.stop()
        scope.launch(dispatcher) {
            try {
                withTimeoutOrNull(MONITOR_CLOSE_TIMEOUT_MS) { current.awaitStopped(MONITOR_CLOSE_TIMEOUT_MS) }
            } finally {
                releaseMonitoringReservation()
            }
        }
    }

    /**
     * An old monitor may finish after a new speech turn has already armed. Track reservations as a
     * count so its late completion cannot demote the microphone foreground service for the new turn.
     */
    private fun acquireMonitoringReservation() {
        monitoringReservations++
        if (monitoringReservations == 1) onMonitoringChanged(true)
    }

    private fun releaseMonitoringReservation() {
        if (monitoringReservations <= 0) return
        monitoringReservations--
        if (monitoringReservations == 0) onMonitoringChanged(false)
    }

    private fun reduceKernel(
        action: VoiceSessionAction,
        current: KernelVoiceSessionSnapshot = state.value.kernelSnapshot,
        resetIfRejected: Boolean = true,
    ): KernelVoiceSessionSnapshot {
        val direct = VoiceSessionStateMachine.reduce(current, action)
        if (direct.accepted) return direct.snapshot
        if (!resetIfRejected) return current
        val reset = VoiceSessionStateMachine.reduce(current, VoiceSessionAction.Reset).snapshot
        return VoiceSessionStateMachine.reduce(reset, action).snapshot
    }

    private fun publish(
        phase: VoiceSessionPhase,
        canonical: VoiceSessionSnapshot = state.value.canonical,
        kernelSnapshot: KernelVoiceSessionSnapshot = state.value.kernelSnapshot,
    ) {
        mutableState.value = state.value.copy(
            phase = phase,
            canonical = canonical,
            kernelState = kernelSnapshot.state,
            kernelSnapshot = kernelSnapshot,
            interruption = null,
        )
        onKernelStateChanged?.invoke(kernelSnapshot)
    }

    private companion object {
        const val STOP_TIMEOUT_MS = 1_200L
        const val MONITOR_CLOSE_TIMEOUT_MS = 600L
    }
}

/** 朗读被打断时的收尾淡出时长：短到像“立刻停下”，长到不产生爆音。 */
const val BARGE_IN_FADE_MS = 140
