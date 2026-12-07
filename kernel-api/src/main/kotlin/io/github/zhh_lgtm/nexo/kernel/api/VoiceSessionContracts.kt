package io.github.zhh_lgtm.nexo.kernel.api

import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.flow.Flow

/** Canonical voice session state shared across chat composer, read-aloud, assistant overlay, and realtime voice. */
enum class VoiceSessionState {
    IDLE, STARTING, LISTENING, TRANSCRIBING, THINKING, SPEAKING, INTERRUPTED, STOPPING, FAILED;
    val isActive: Boolean get() = this != IDLE && this != FAILED
    val isTerminal: Boolean get() = this == IDLE || this == FAILED
}

enum class VoiceSessionSurface { CHAT_COMPOSER, ASSISTANT_OVERLAY, READ_ALOUD }
enum class VoiceTransportMode { ONLINE, LOCAL_MODEL, REALTIME_DIRECT }

/** Complete canonical catalog of all 11 supported Nexo speech vendors. */
enum class VoiceVendorId {
    QWEN, DOUBAO, GEMINI, MINIMAX, LOCAL, AZURE, BAIDU, IFLYTEK, TENCENT, XIAOMI, DEEPSEEK,
}

enum class VoiceAudioOwner { NONE, USER, ASSISTANT_CAPTURE, ASSISTANT_PLAYBACK, DUPLEX }

data class VoiceVendorDescriptor(
    val id: VoiceVendorId,
    val displayName: String,
    val supportsStt: Boolean,
    val supportsTts: Boolean,
    val supportsLiveStt: Boolean = false,
    val supportsStreamingTts: Boolean = false,
    val supportsRealtimeDirect: Boolean = false,
    val transportMode: VoiceTransportMode = VoiceTransportMode.ONLINE,
    val notes: String = "",
)

data class VoiceSessionSnapshot(
    val state: VoiceSessionState = VoiceSessionState.IDLE,
    val surface: VoiceSessionSurface? = null,
    val audioOwner: VoiceAudioOwner = VoiceAudioOwner.NONE,
    val transportMode: VoiceTransportMode = VoiceTransportMode.ONLINE,
    val sttVendor: VoiceVendorId? = null,
    val ttsVendor: VoiceVendorId? = null,
    val realtimeProviderId: String? = null,
    val turnId: String? = null,
    val bargeInArmed: Boolean = false,
    val errorCode: String? = null,
    val errorMessage: String? = null,
    val transitionSequence: Long = 0L,
)

sealed interface VoiceSessionAction {
    data class Start(
        val surface: VoiceSessionSurface,
        val transportMode: VoiceTransportMode = VoiceTransportMode.ONLINE,
        val sttVendor: VoiceVendorId? = null,
        val ttsVendor: VoiceVendorId? = null,
        val realtimeProviderId: String? = null,
        val turnId: String? = null,
    ) : VoiceSessionAction

    data class ListeningStarted(
        val surface: VoiceSessionSurface? = null,
        val sttVendor: VoiceVendorId? = null,
        val transportMode: VoiceTransportMode? = null,
        val turnId: String? = null,
    ) : VoiceSessionAction

    data object TranscribingStarted : VoiceSessionAction
    data class ThinkingStarted(val surface: VoiceSessionSurface? = null, val turnId: String? = null) : VoiceSessionAction

    data class SpeakingStarted(
        val surface: VoiceSessionSurface? = null,
        val ttsVendor: VoiceVendorId? = null,
        val transportMode: VoiceTransportMode? = null,
        val bargeInArmed: Boolean = false,
        val turnId: String? = null,
    ) : VoiceSessionAction

    data class BargeInChanged(val armed: Boolean) : VoiceSessionAction
    data class Interrupt(val reason: String = "barge_in") : VoiceSessionAction
    data object StoppingStarted : VoiceSessionAction
    data object Completed : VoiceSessionAction
    data class Failed(val code: String, val message: String? = null) : VoiceSessionAction
    data object Reset : VoiceSessionAction
}

data class VoiceSessionTransitionResult(
    val accepted: Boolean,
    val snapshot: VoiceSessionSnapshot,
    val rejectionReason: String? = null,
)

object VoiceSessionStateMachine {
    fun selectTransportMode(preferRealtimeDirect: Boolean, realtimeAvailable: Boolean, useLocalModel: Boolean): VoiceTransportMode = when {
        preferRealtimeDirect && realtimeAvailable -> VoiceTransportMode.REALTIME_DIRECT
        useLocalModel -> VoiceTransportMode.LOCAL_MODEL
        else -> VoiceTransportMode.ONLINE
    }

    fun reduce(current: VoiceSessionSnapshot, action: VoiceSessionAction): VoiceSessionTransitionResult {
        val nextSeq = current.transitionSequence + 1L
        return when (action) {
            VoiceSessionAction.Reset -> ok(VoiceSessionSnapshot(transitionSequence = nextSeq))
            VoiceSessionAction.Completed -> ok(
                VoiceSessionSnapshot(
                    state = VoiceSessionState.IDLE, transportMode = current.transportMode,
                    sttVendor = current.sttVendor, ttsVendor = current.ttsVendor,
                    realtimeProviderId = current.realtimeProviderId, transitionSequence = nextSeq,
                ),
            )
            is VoiceSessionAction.Failed -> ok(
                current.copy(
                    state = VoiceSessionState.FAILED, audioOwner = VoiceAudioOwner.NONE,
                    bargeInArmed = false, errorCode = action.code, errorMessage = action.message, transitionSequence = nextSeq,
                ),
            )
            is VoiceSessionAction.Start -> {
                if (current.state !in STARTABLE) return reject(current, "Cannot start from ${current.state}")
                val owner = if (action.transportMode == VoiceTransportMode.REALTIME_DIRECT) VoiceAudioOwner.DUPLEX else VoiceAudioOwner.ASSISTANT_CAPTURE
                ok(
                    VoiceSessionSnapshot(
                        state = VoiceSessionState.STARTING, surface = action.surface, audioOwner = owner,
                        transportMode = action.transportMode, sttVendor = action.sttVendor ?: current.sttVendor,
                        ttsVendor = action.ttsVendor ?: current.ttsVendor,
                        realtimeProviderId = action.realtimeProviderId ?: current.realtimeProviderId,
                        turnId = action.turnId, transitionSequence = nextSeq,
                    ),
                )
            }
            is VoiceSessionAction.ListeningStarted -> {
                if (current.state !in LISTEN_ENTRY) return reject(current, "Cannot enter LISTENING from ${current.state}")
                val mode = action.transportMode ?: current.transportMode
                val owner = if (mode == VoiceTransportMode.REALTIME_DIRECT) VoiceAudioOwner.DUPLEX else VoiceAudioOwner.ASSISTANT_CAPTURE
                ok(
                    current.copy(
                        state = VoiceSessionState.LISTENING, surface = action.surface ?: current.surface,
                        audioOwner = owner, transportMode = mode, sttVendor = action.sttVendor ?: current.sttVendor,
                        turnId = action.turnId ?: current.turnId, bargeInArmed = false,
                        errorCode = null, errorMessage = null, transitionSequence = nextSeq,
                    ),
                )
            }
            VoiceSessionAction.TranscribingStarted -> {
                if (current.state != VoiceSessionState.LISTENING) return reject(current, "Cannot enter TRANSCRIBING from ${current.state}")
                ok(current.copy(state = VoiceSessionState.TRANSCRIBING, audioOwner = VoiceAudioOwner.NONE, bargeInArmed = false, transitionSequence = nextSeq))
            }
            is VoiceSessionAction.ThinkingStarted -> {
                if (current.state !in THINK_ENTRY) return reject(current, "Cannot enter THINKING from ${current.state}")
                ok(
                    current.copy(
                        state = VoiceSessionState.THINKING, surface = action.surface ?: current.surface,
                        audioOwner = VoiceAudioOwner.NONE, turnId = action.turnId ?: current.turnId,
                        bargeInArmed = false, errorCode = null, errorMessage = null, transitionSequence = nextSeq,
                    ),
                )
            }
            is VoiceSessionAction.SpeakingStarted -> {
                if (current.state !in SPEAK_ENTRY) return reject(current, "Cannot enter SPEAKING from ${current.state}")
                val mode = action.transportMode ?: current.transportMode
                val owner = if (mode == VoiceTransportMode.REALTIME_DIRECT) VoiceAudioOwner.DUPLEX else VoiceAudioOwner.ASSISTANT_PLAYBACK
                ok(
                    current.copy(
                        state = VoiceSessionState.SPEAKING, surface = action.surface ?: current.surface,
                        audioOwner = owner, transportMode = mode, ttsVendor = action.ttsVendor ?: current.ttsVendor,
                        turnId = action.turnId ?: current.turnId, bargeInArmed = action.bargeInArmed,
                        errorCode = null, errorMessage = null, transitionSequence = nextSeq,
                    ),
                )
            }
            is VoiceSessionAction.BargeInChanged -> {
                if (current.state != VoiceSessionState.SPEAKING) return reject(current, "Barge-in only valid in SPEAKING, got ${current.state}")
                ok(current.copy(bargeInArmed = action.armed, transitionSequence = nextSeq))
            }
            is VoiceSessionAction.Interrupt -> {
                if (current.state !in INTERRUPTIBLE) return reject(current, "Cannot interrupt from ${current.state}")
                ok(
                    current.copy(
                        state = VoiceSessionState.INTERRUPTED, audioOwner = VoiceAudioOwner.USER,
                        bargeInArmed = false, errorCode = null, errorMessage = null, transitionSequence = nextSeq,
                    ),
                )
            }
            VoiceSessionAction.StoppingStarted -> {
                if (current.state !in STOPPABLE) return reject(current, "Cannot enter STOPPING from ${current.state}")
                ok(current.copy(state = VoiceSessionState.STOPPING, audioOwner = VoiceAudioOwner.NONE, bargeInArmed = false, transitionSequence = nextSeq))
            }
        }
    }

    private fun ok(snapshot: VoiceSessionSnapshot) = VoiceSessionTransitionResult(true, snapshot)
    private fun reject(current: VoiceSessionSnapshot, reason: String) = VoiceSessionTransitionResult(false, current, reason)

    private val STARTABLE = setOf(VoiceSessionState.IDLE, VoiceSessionState.INTERRUPTED, VoiceSessionState.STOPPING, VoiceSessionState.FAILED)
    private val LISTEN_ENTRY = setOf(VoiceSessionState.IDLE, VoiceSessionState.STARTING, VoiceSessionState.INTERRUPTED, VoiceSessionState.STOPPING, VoiceSessionState.FAILED)
    private val THINK_ENTRY = setOf(VoiceSessionState.IDLE, VoiceSessionState.STARTING, VoiceSessionState.LISTENING, VoiceSessionState.TRANSCRIBING)
    private val SPEAK_ENTRY = setOf(VoiceSessionState.IDLE, VoiceSessionState.STARTING, VoiceSessionState.TRANSCRIBING, VoiceSessionState.THINKING)
    private val INTERRUPTIBLE = setOf(VoiceSessionState.STARTING, VoiceSessionState.LISTENING, VoiceSessionState.TRANSCRIBING, VoiceSessionState.THINKING, VoiceSessionState.SPEAKING)
    private val STOPPABLE = INTERRUPTIBLE + VoiceSessionState.INTERRUPTED
}

data class SttRequest(
    val language: String = "",
    val sampleRateHz: Int = 16_000,
    val endpointSilenceMs: Int = 0,
    val liveStreaming: Boolean = false,
    val metadata: Map<String, String> = emptyMap(),
)

data class SttResult(val text: String, val vendorId: VoiceVendorId, val transportMode: VoiceTransportMode, val isFinal: Boolean = true)

interface SttProvider {
    val vendorId: VoiceVendorId
    val displayName: String
    val transportMode: VoiceTransportMode
    val supportsLiveStreaming: Boolean
    fun isAvailable(): Boolean
    suspend fun transcribeFile(wavAudio: ByteArray, request: SttRequest = SttRequest(), onProgress: (String) -> Unit = {}): SttResult
    suspend fun transcribeStream(
        frames: ReceiveChannel<ByteArray>, request: SttRequest = SttRequest(),
        onReady: () -> Unit = {}, onPreview: (String) -> Unit = {}, onEndpoint: () -> Unit = {},
    ): SttResult
}

data class TtsRequest(
    val text: String,
    val voiceId: String = "",
    val locale: String = "",
    val speakingRate: Float = 1.0f,
    val metadata: Map<String, String> = emptyMap(),
)

interface TtsProvider {
    val vendorId: VoiceVendorId
    val displayName: String
    val transportMode: VoiceTransportMode
    val supportsStreamingSession: Boolean
    fun isAvailable(): Boolean
    suspend fun synthesize(request: TtsRequest, onAudioChunk: (ByteArray) -> Unit)
    suspend fun synthesizeStream(chunks: List<String>, request: TtsRequest, onAudioChunk: (ByteArray) -> Unit) {
        for (chunk in chunks) synthesize(request.copy(text = chunk), onAudioChunk)
    }
}

data class RealtimeVoiceSessionConfig(
    val surface: VoiceSessionSurface = VoiceSessionSurface.ASSISTANT_OVERLAY,
    val sampleRateHz: Int = 16_000,
    val outputSampleRateHz: Int = 24_000,
    val language: String = "",
    val voiceId: String = "",
    val systemInstruction: String = "",
    val enableBargeIn: Boolean = true,
    val metadata: Map<String, String> = emptyMap(),
)

sealed interface RealtimeVoiceEvent {
    data object SessionReady : RealtimeVoiceEvent
    data class TranscriptDelta(val text: String, val isFinal: Boolean = false) : RealtimeVoiceEvent
    data class AudioOut(val pcmChunk: ByteArray, val sampleRateHz: Int = 24_000) : RealtimeVoiceEvent
    data class ResponseTextDelta(val text: String, val isFinal: Boolean = false) : RealtimeVoiceEvent
    data class BargeInCancelled(val reason: String = "user_barge_in") : RealtimeVoiceEvent
    data object TurnCompleted : RealtimeVoiceEvent
    data class Error(val code: String, val message: String) : RealtimeVoiceEvent
}

interface RealtimeVoiceSession {
    val sessionId: String
    val providerId: String
    val events: Flow<RealtimeVoiceEvent>
    suspend fun sendAudioIn(pcmChunk: ByteArray)
    suspend fun commitAudioIn()
    suspend fun cancelBargeIn(reason: String = "user_barge_in")
    suspend fun close()
}

interface RealtimeVoiceProvider {
    val id: String
    val displayName: String
    val transportMode: VoiceTransportMode get() = VoiceTransportMode.REALTIME_DIRECT
    fun isAvailable(): Boolean
    suspend fun openSession(config: RealtimeVoiceSessionConfig): RealtimeVoiceSession
}
