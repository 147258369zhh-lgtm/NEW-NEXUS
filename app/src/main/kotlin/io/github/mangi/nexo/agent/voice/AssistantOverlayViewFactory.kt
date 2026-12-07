package io.github.mangi.nexo.agent.voice

import android.content.Context
import android.view.View
import androidx.savedstate.SavedStateRegistryOwner
import io.github.mangi.nexo.agent.runtime.AgentEvent
import io.github.mangi.nexo.agent.runtime.AgentRuntimeWire
import io.github.mangi.nexo.application.conversation.AgentChatMessageUi

/** Rendering and message projection supplied by the app; the service owns the Android window. */
internal interface AssistantOverlayViewFactory {
    fun createProjection(): AssistantOverlayProjection

    fun create(
        context: Context,
        owner: SavedStateRegistryOwner,
        playback: SpeechPlaybackController,
        state: () -> State,
        callbacks: Callbacks,
    ): Surface

    class Surface(val view: View, val disposeComposition: () -> Unit)

    data class State(
        val panel: NexoVoiceUiState,
        val speech: NexoSpeechState,
        val recognitionEnabled: Boolean?,
        val playbackEnabled: Boolean,
        val entranceComplete: Boolean,
        val input: String,
        val inputFocusRequestKey: Int,
        val canRequestHandoff: Boolean,
        val handoffRunning: Boolean,
        val exitRequested: Boolean,
    )

    class Callbacks(
        val onEntranceFinished: () -> Unit,
        val onContentReady: () -> Unit,
        val onInputFocus: () -> Unit,
        val speechLevel: () -> Float,
        val speechWaveform: () -> FloatArray,
        val onMicrophone: (Boolean) -> Unit,
        val onCancelSpeech: () -> Unit,
        val onFinishSpeech: () -> Unit,
        val onStopSpeaking: () -> Unit,
        val onSpeechSettingsOpened: () -> Unit,
        val onKeyboard: () -> Unit,
        val onInputChange: (String) -> Unit,
        val onSuggestionClick: (String) -> Unit,
        val onSubmit: () -> Unit,
        val onStop: () -> Unit,
        val onClose: () -> Unit,
        val onOpenConversation: () -> Unit,
        val onToggleDuplexMute: (Boolean) -> Unit = {},
    )

    companion object {
        @Volatile
        var installed: AssistantOverlayViewFactory? = null
            private set

        fun install(factory: AssistantOverlayViewFactory) {
            installed = factory
        }
    }
}

internal interface AssistantOverlayProjection {
    fun appendDelta(runId: String, event: AgentEvent.AssistantBlockDelta): AgentEvent.AssistantBlockDelta?
    fun flushDelta(runId: String): AgentEvent.AssistantBlockDelta?
    fun applyEvent(runId: String, event: AgentEvent, state: NexoVoiceUiState): NexoVoiceUiState
    fun finishRun(runId: String, result: AgentRuntimeWire.RunResult, previous: List<AgentChatMessageUi>): List<AgentChatMessageUi>
    fun stopRun(runId: String, previous: List<AgentChatMessageUi>): List<AgentChatMessageUi>
}
