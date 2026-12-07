package io.github.mangi.nexo.ui.screens.meeting

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import io.github.mangi.nexo.agent.voice.SpeechInputController
import io.github.mangi.nexo.ui.components.ConversationEditorState
import io.github.mangi.nexo.ui.voice.SpeechDictationOverlay
import io.github.mangi.nexo.ui.voice.SpeechDraftInsertion
import io.github.mangi.nexo.ui.voice.rememberSpeechInput

internal class MeetingDictationBridge(
    val controller: SpeechInputController,
    val isPanelOpen: () -> Boolean,
    val start: () -> Unit,
    val finish: () -> Unit,
    val cancel: () -> Unit,
    val onUserEdit: () -> Unit,
    val onSendCleanup: () -> Unit,
)

@Composable
internal fun rememberMeetingDictationBridge(editor: ConversationEditorState): MeetingDictationBridge {
    val speechInsertion = remember(editor.field) { SpeechDraftInsertion(editor.field) }
    var voicePanelOpen by remember { mutableStateOf(false) }
    val dictation = rememberSpeechInput(
        onPreview = { preview ->
            if (!speechInsertion.hasSession()) speechInsertion.begin()
            if (speechInsertion.update(preview)) editor.onUserEdit()
        },
        onResult = { recognized ->
            voicePanelOpen = false
            if (!speechInsertion.hasSession()) speechInsertion.begin()
            if (speechInsertion.commit(recognized)) editor.onUserEdit()
        },
    )
    DisposableEffect(dictation, speechInsertion) {
        onDispose {
            dictation.cancel()
            speechInsertion.cancel()
        }
    }
    return remember(dictation, speechInsertion) {
        MeetingDictationBridge(
            controller = dictation,
            isPanelOpen = { voicePanelOpen },
            start = {
                speechInsertion.detach()
                speechInsertion.begin()
                voicePanelOpen = true
            },
            finish = {
                voicePanelOpen = false
                if (dictation.state.value.active) dictation.finish() else speechInsertion.detach()
            },
            cancel = {
                voicePanelOpen = false
                dictation.cancel()
                speechInsertion.cancel()
            },
            onUserEdit = {
                if (dictation.state.value.active || voicePanelOpen) {
                    speechInsertion.detach()
                    dictation.cancel()
                    voicePanelOpen = false
                }
            },
            onSendCleanup = {
                voicePanelOpen = false
                speechInsertion.detach()
                dictation.cancel()
            },
        )
    }
}

@Composable
internal fun MeetingDictationOverlayHost(bridge: MeetingDictationBridge) {
    SpeechDictationOverlay(
        controller = bridge.controller,
        visible = bridge.isPanelOpen(),
        onStart = bridge.start,
        onDismiss = bridge.cancel,
        onFinish = bridge.finish,
    )
}
