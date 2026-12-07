package io.github.zhh_lgtm.nexo.application.api

import io.github.zhh_lgtm.nexo.kernel.api.VoiceAudioOwner
import io.github.zhh_lgtm.nexo.kernel.api.VoiceSessionSnapshot as KernelVoiceSessionSnapshot
import io.github.zhh_lgtm.nexo.kernel.api.VoiceSessionState as KernelVoiceSessionState
import io.github.zhh_lgtm.nexo.kernel.api.VoiceSessionSurface
import io.github.zhh_lgtm.nexo.kernel.api.VoiceTransportMode

enum class VoiceState {
    IDLE,
    LISTENING,
    TRANSCRIBING,
    THINKING,
    SPEAKING,
    INTERRUPTED,
    FAILED,
}

fun VoiceState.toKernelSessionState(): KernelVoiceSessionState = when (this) {
    VoiceState.IDLE -> KernelVoiceSessionState.IDLE
    VoiceState.LISTENING -> KernelVoiceSessionState.LISTENING
    VoiceState.TRANSCRIBING -> KernelVoiceSessionState.TRANSCRIBING
    VoiceState.THINKING -> KernelVoiceSessionState.THINKING
    VoiceState.SPEAKING -> KernelVoiceSessionState.SPEAKING
    VoiceState.INTERRUPTED -> KernelVoiceSessionState.INTERRUPTED
    VoiceState.FAILED -> KernelVoiceSessionState.FAILED
}

fun KernelVoiceSessionState.toApplicationVoiceState(): VoiceState = when (this) {
    KernelVoiceSessionState.IDLE -> VoiceState.IDLE
    KernelVoiceSessionState.STARTING, KernelVoiceSessionState.LISTENING -> VoiceState.LISTENING
    KernelVoiceSessionState.TRANSCRIBING -> VoiceState.TRANSCRIBING
    KernelVoiceSessionState.THINKING -> VoiceState.THINKING
    KernelVoiceSessionState.SPEAKING -> VoiceState.SPEAKING
    KernelVoiceSessionState.INTERRUPTED, KernelVoiceSessionState.STOPPING -> VoiceState.INTERRUPTED
    KernelVoiceSessionState.FAILED -> VoiceState.FAILED
}

enum class AudioOwner {
    NONE,
    USER,
    ASSISTANT_CAPTURE,
    ASSISTANT_PLAYBACK,
}

fun AudioOwner.toKernelAudioOwner(): VoiceAudioOwner = when (this) {
    AudioOwner.NONE -> VoiceAudioOwner.NONE
    AudioOwner.USER -> VoiceAudioOwner.USER
    AudioOwner.ASSISTANT_CAPTURE -> VoiceAudioOwner.ASSISTANT_CAPTURE
    AudioOwner.ASSISTANT_PLAYBACK -> VoiceAudioOwner.ASSISTANT_PLAYBACK
}

fun VoiceAudioOwner.toApplicationAudioOwner(): AudioOwner = when (this) {
    VoiceAudioOwner.NONE -> AudioOwner.NONE
    VoiceAudioOwner.USER -> AudioOwner.USER
    VoiceAudioOwner.ASSISTANT_CAPTURE, VoiceAudioOwner.DUPLEX -> AudioOwner.ASSISTANT_CAPTURE
    VoiceAudioOwner.ASSISTANT_PLAYBACK -> AudioOwner.ASSISTANT_PLAYBACK
}

sealed interface VoiceTransition {
    data object StartListening : VoiceTransition
    data object SpeechCaptured : VoiceTransition
    data object ResponseStarted : VoiceTransition
    data object StartSpeaking : VoiceTransition
    data object UserInterrupted : VoiceTransition
    data object Completed : VoiceTransition
    data class Failed(val code: String) : VoiceTransition
    data object Reset : VoiceTransition
}

data class VoiceSessionSnapshot(
    val state: VoiceState = VoiceState.IDLE,
    val audioOwner: AudioOwner = AudioOwner.NONE,
    val turnId: String? = null,
    val errorCode: String? = null,
) {
    fun toKernelSnapshot(
        surface: VoiceSessionSurface? = null,
        transportMode: VoiceTransportMode = VoiceTransportMode.ONLINE,
    ): KernelVoiceSessionSnapshot = KernelVoiceSessionSnapshot(
        state = state.toKernelSessionState(),
        surface = surface,
        audioOwner = audioOwner.toKernelAudioOwner(),
        transportMode = transportMode,
        turnId = turnId,
        errorCode = errorCode,
    )
}

fun KernelVoiceSessionSnapshot.toApplicationSnapshot(): VoiceSessionSnapshot = VoiceSessionSnapshot(
    state = state.toApplicationVoiceState(),
    audioOwner = audioOwner.toApplicationAudioOwner(),
    turnId = turnId,
    errorCode = errorCode,
)

object VoiceStateMachine {
    fun transition(current: VoiceSessionSnapshot, transition: VoiceTransition): VoiceSessionSnapshot = when (transition) {
        VoiceTransition.StartListening -> requireState(current, VoiceState.IDLE, VoiceState.LISTENING)
            .copy(audioOwner = AudioOwner.ASSISTANT_CAPTURE, errorCode = null)
        VoiceTransition.SpeechCaptured -> requireState(current, VoiceState.LISTENING, VoiceState.TRANSCRIBING)
            .copy(audioOwner = AudioOwner.NONE)
        VoiceTransition.ResponseStarted -> requireState(current, VoiceState.TRANSCRIBING, VoiceState.THINKING)
        VoiceTransition.StartSpeaking -> requireState(current, VoiceState.THINKING, VoiceState.SPEAKING)
            .copy(audioOwner = AudioOwner.ASSISTANT_PLAYBACK)
        VoiceTransition.UserInterrupted -> {
            if (current.state !in setOf(VoiceState.SPEAKING, VoiceState.THINKING)) {
                error("Voice interruption is not valid from ${current.state}")
            }
            current.copy(state = VoiceState.INTERRUPTED, audioOwner = AudioOwner.USER)
        }
        VoiceTransition.Completed -> current.copy(state = VoiceState.IDLE, audioOwner = AudioOwner.NONE, turnId = null)
        is VoiceTransition.Failed -> current.copy(
            state = VoiceState.FAILED,
            audioOwner = AudioOwner.NONE,
            errorCode = transition.code,
        )
        VoiceTransition.Reset -> VoiceSessionSnapshot()
    }

    private fun requireState(current: VoiceSessionSnapshot, expected: VoiceState, next: VoiceState): VoiceSessionSnapshot {
        require(current.state == expected) { "Invalid voice transition: ${current.state} -> $next" }
        return current.copy(state = next)
    }
}

enum class WorkloadType {
    FOREGROUND_CHAT,
    USER_TASK,
    NIGHTLY_CONSOLIDATION,
    MODEL_WARMUP,
    PLUGIN_WARMUP,
    LINUX_IDLE_SERVICE,
}

data class ResourcePressure(
    val lowMemory: Boolean = false,
    val batterySaver: Boolean = false,
    val thermalThrottled: Boolean = false,
)

object ResourcePriorityPolicy {
    private val priority = WorkloadType.entries.withIndex().associate { it.value to it.index }

    fun shouldYield(workload: WorkloadType, higherPriorityWork: WorkloadType): Boolean =
        priority.getValue(workload) > priority.getValue(higherPriorityWork)

    fun mayContinue(workload: WorkloadType, pressure: ResourcePressure): Boolean = when (workload) {
        WorkloadType.FOREGROUND_CHAT -> true
        WorkloadType.USER_TASK -> !(pressure.lowMemory && pressure.thermalThrottled)
        WorkloadType.NIGHTLY_CONSOLIDATION -> !pressure.lowMemory && !pressure.batterySaver && !pressure.thermalThrottled
        WorkloadType.MODEL_WARMUP, WorkloadType.PLUGIN_WARMUP -> !pressure.lowMemory && !pressure.batterySaver && !pressure.thermalThrottled
        WorkloadType.LINUX_IDLE_SERVICE -> !pressure.lowMemory && !pressure.batterySaver
    }
}
