package io.github.mangi.nexo.ui.voice.assistant

import android.app.Application
import android.view.View
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.findViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.findViewTreeSavedStateRegistryOwner
import io.github.mangi.nexo.agent.voice.AssistantOverlayViewFactory
import io.github.mangi.nexo.agent.voice.SpeechPlaybackController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class ComposeAssistantOverlayViewFactoryTest {
    @Test
    fun surfaceKeepsServiceWindowOwnersAndReadsStateOnlyInsideComposition() {
        val context = RuntimeEnvironment.getApplication()
        val owner = object : SavedStateRegistryOwner {
            override val lifecycle = LifecycleRegistry(this)
            override val savedStateRegistry = SavedStateRegistryController.create(this).savedStateRegistry
        }
        val playback = SpeechPlaybackController(context, CoroutineScope(Dispatchers.Unconfined))
        val unexpected: () -> Unit = { error("No user action occurred") }
        val surface = ComposeAssistantOverlayViewFactory.create(context, owner, playback,
            state = { error("State must be read during composition") },
            callbacks = AssistantOverlayViewFactory.Callbacks(
                onEntranceFinished = unexpected,
                onContentReady = unexpected,
                onInputFocus = unexpected,
                speechLevel = { error("Waveform is not drawn") },
                speechWaveform = { error("Waveform is not drawn") },
                onMicrophone = { unexpected() },
                onCancelSpeech = unexpected,
                onFinishSpeech = unexpected,
                onStopSpeaking = unexpected,
                onSpeechSettingsOpened = unexpected,
                onKeyboard = unexpected,
                onInputChange = { unexpected() },
                onSuggestionClick = { unexpected() },
                onSubmit = unexpected,
                onStop = unexpected,
                onClose = unexpected,
                onOpenConversation = unexpected,
            ),
        )

        assertTrue(surface.view is ComposeView)
        assertSame(context, surface.view.context)
        assertSame(owner, surface.view.findViewTreeLifecycleOwner())
        assertSame(owner, surface.view.findViewTreeSavedStateRegistryOwner())
        assertTrue(surface.view.isFocusableInTouchMode)
        assertEquals(View.LAYER_TYPE_HARDWARE, surface.view.layerType)
        surface.disposeComposition()
    }
}
