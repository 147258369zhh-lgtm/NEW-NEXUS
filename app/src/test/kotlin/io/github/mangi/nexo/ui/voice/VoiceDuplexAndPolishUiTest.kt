package io.github.mangi.nexo.ui.voice

import android.content.ComponentName
import android.graphics.Bitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import io.github.mangi.nexo.agent.voice.NexoSpeechState
import io.github.mangi.nexo.agent.voice.NexoVoiceUiState
import io.github.mangi.nexo.data.datastore.SettingsDataStore
import io.github.mangi.nexo.data.model.AsrProvider
import io.github.mangi.nexo.data.model.SpeechSettings
import io.github.mangi.nexo.data.repository.ProviderRepository
import io.github.mangi.nexo.data.repository.SpeechSettingsRepository
import io.github.mangi.nexo.data.repository.testProviderApiKeyCipher
import io.github.mangi.nexo.fork.tasks.TaskTestApplication
import io.github.mangi.nexo.storage.DatabaseRegistry
import io.github.mangi.nexo.ui.navigation.AppRoute
import io.github.mangi.nexo.ui.screens.characters.preblurCharacterBackdrop
import io.github.mangi.nexo.ui.screens.memory.MemoryLearningPresentationTest
import io.github.mangi.nexo.ui.voice.assistant.AssistantComposer
import io.github.mangi.nexo.ui.voice.assistant.NexoVoicePanelColors
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.SQLiteMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = TaskTestApplication::class, qualifiers = "zh-rCN-w411dp-h896dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@SQLiteMode(SQLiteMode.Mode.NATIVE)
class VoiceDuplexAndPolishUiTest {
    private val context get() = RuntimeEnvironment.getApplication()

    @Before
    fun setUp() {
        Shadows.shadowOf(context).declareComponentUnbindable(
            ComponentName(context, "androidx.room.MultiInstanceInvalidationService"),
        )
        DatabaseRegistry.deleteAllForTests(context)
        SettingsDataStore.init(context)
        ProviderRepository.init(context, testProviderApiKeyCipher())
    }

    @After
    fun tearDown() {
        DatabaseRegistry.closeAllForTests(context)
    }

    @Test
    fun speechSettingsRoutesCredentialsToServiceConnectionsAndClarifiesDuplexScope() {
        runBlocking {
            SpeechSettingsRepository.save(
                SpeechSettings(
                    recognitionEnabled = true,
                    asr = AsrProvider.QWEN_REALTIME,
                    duplexConversation = true,
                ),
            )
        }
        val navigated = mutableListOf<AppRoute>()
        MemoryLearningPresentationTest.Panel {
            SpeechSettingsScreen(
                onBack = {},
                onNavigate = { navigated += it },
            )
        }.use { panel ->
            panel.await { "服务账户与凭据" in panel.texts() }
            panel.click("服务账户与凭据")
            assertEquals(listOf(AppRoute.ServiceConnections()), navigated)
            panel.scrollUntil("双工对话")
            assertTrue(panel.texts().any { it.contains("系统语音助手浮层") })
        }
    }

    @Test
    fun assistantComposerShowsDuplexListeningPillAndMidSessionMuteToggle() {
        val muteTransitions = mutableListOf<Boolean>()
        val testColors = NexoVoicePanelColors(
            content = Color.Black,
            input = Color.DarkGray,
            focusedInput = Color.DarkGray,
            chipBackground = Color.DarkGray,
            inputPrimary = Color.White,
            inputSecondary = Color.LightGray,
            inputTertiary = Color.Gray,
            tertiary = Color.Gray,
            panelStroke = Color.Gray,
            chipStroke = Color.Gray,
            scrim = Color.Black,
            bottomBackdrop = Color.Black,
        )
        MemoryLearningPresentationTest.Panel {
            AssistantComposer(
                state = NexoVoiceUiState(),
                input = "",
                speech = NexoSpeechState(speaking = true, bargeInArmed = true),
                recognitionEnabled = true,
                inputFocusRequestKey = -1,
                onInputFocus = {},
                onMicrophone = {},
                onCancelSpeech = {},
                onFinishSpeech = {},
                onStopSpeaking = {},
                onOpenSpeechSettings = {},
                onKeyboard = {},
                keyboardVisible = false,
                colors = testColors,
                onInputChange = {},
                onSubmit = {},
                onStop = {},
                onToggleDuplexMute = { muted -> muteTransitions += muted },
            )
        }.use { panel ->
            panel.await { "双工监听中" in panel.texts() && "双工静音" in panel.texts() }
            panel.click("双工静音")
            panel.await { "双工已静音" in panel.texts() && "恢复监听" in panel.texts() }
            assertEquals(listOf(true), muteTransitions)
            panel.click("恢复监听")
            panel.await { "双工监听中" in panel.texts() }
            assertEquals(listOf(true, false), muteTransitions)
        }
    }

    @Test
    fun preblurCharacterBackdropDownsamplesAndBlursSafely() {
        val source = Bitmap.createBitmap(120, 160, Bitmap.Config.ARGB_8888).apply {
            eraseColor(android.graphics.Color.rgb(80, 140, 220))
        }.asImageBitmap()
        val blurred = preblurCharacterBackdrop(source, maxSide = 40, radius = 3)
        assertNotNull(blurred)
        assertTrue(blurred!!.width <= 40 && blurred.height <= 40)
    }
}
