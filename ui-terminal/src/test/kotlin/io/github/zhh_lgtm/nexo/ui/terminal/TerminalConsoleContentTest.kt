package io.github.zhh_lgtm.nexo.ui.terminal

import android.app.Application
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.font.FontFamily
import io.github.zhh_lgtm.nexo.application.api.TerminalCell
import io.github.zhh_lgtm.nexo.application.api.TerminalFrame
import io.github.zhh_lgtm.nexo.application.api.TerminalKey
import io.github.zhh_lgtm.nexo.application.api.TerminalModifiers
import io.github.zhh_lgtm.nexo.application.api.TerminalRenderLine
import java.time.Duration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import top.yukonga.miuix.kmp.squircle.LocalSquircleEnabled
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class, qualifiers = "w560dp-h800dp-xhdpi")
class TerminalConsoleContentTest {
    @Test
    fun mountedConsoleOffersTypedResizeShowsTheKeyBarAndUsesTheHostPlaceholderAfterExit() {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup().visible()
        val clock = BroadcastFrameClock()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + clock)
        val recomposer = Recomposer(scope.coroutineContext)
        val view = ComposeView(controller.get())
        val sizes = mutableListOf<Pair<Int, Int>>()
        val frame = TerminalFrame(
            lines = listOf(TerminalRenderLine(0, 1, listOf(TerminalCell("中"), TerminalCell("", continuation = true)))),
            sessionId = "session", screenRows = 1,
        )
        val state = mutableStateOf(TerminalConsoleGridState(frame, hasSession = true, connected = true, exited = false, failMessage = null))
        val labels = TerminalKeyLabels("Left", "Up", "Down", "Right", "Enter", "Paste", "Show keyboard", "Hide keyboard")
        try {
            scope.launch { recomposer.runRecomposeAndApplyChanges() }
            view.setParentCompositionContext(recomposer)
            val theme = ThemeController(colorSchemeMode = ColorSchemeMode.Light)
            view.setContent {
                MiuixTheme(controller = theme) {
                    CompositionLocalProvider(LocalSquircleEnabled provides false) {
                        TerminalConsoleContent(
                            state = state.value,
                            fontFamily = FontFamily.Monospace,
                            keyLabels = labels,
                            characterWidth = { if (it == '中'.code) 2 else 1 },
                            onGridSize = { columns, rows -> sizes += columns to rows },
                            onText = { _, _ -> error("Layout must not type") },
                            onKey = { _, _ -> error("Layout must not press keys") },
                            onPaste = { error("Layout must not paste") },
                            toolbar = { BasicText("Host toolbar") },
                            placeholder = { error, modifier -> Box(modifier) { BasicText(error ?: "Closed") } },
                            modifier = androidx.compose.ui.Modifier.fillMaxSize(),
                        )
                    }
                }
            }
            controller.get().setContentView(view)
            val root = view.getChildAt(0) as ViewRootForTest
            fun pump(frames: Int) {
                repeat(frames) {
                    Snapshot.sendApplyNotifications()
                    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
                    clock.sendFrame(SystemClock.uptimeMillis() * 1_000_000L)
                    root.measureAndLayoutForTest()
                }
            }
            fun nodes(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::nodes)
            fun rendered() = nodes(root.semanticsOwner.unmergedRootSemanticsNode)
            fun hasText(text: String) = rendered().any { it.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == text } }
            fun hasDescription(text: String) = rendered().any { text in it.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty() }

            pump(4)
            assertTrue(sizes.isEmpty())
            pump(20)
            assertTrue(sizes.single().let { (columns, rows) -> columns > 0 && rows > 0 })
            assertTrue(hasText("Host toolbar"))
            assertTrue(hasDescription("Left"))
            assertTrue(hasDescription("Show keyboard") || hasDescription("Hide keyboard"))
            assertFalse(hasText("Disconnected"))
            state.value = state.value.copy(connected = false, exited = true, failMessage = "Disconnected")
            pump(8)
            assertTrue(hasText("Disconnected"))
            assertEquals(1, sizes.size)
        } finally {
            view.disposeComposition()
            recomposer.cancel()
            scope.cancel()
            controller.pause().stop().destroy()
        }
    }

    @Test
    fun composingAndSpecialKeysAreDeliveredInOrderWithoutSendingIntermediateText() {
        val events = mutableListOf<String>()
        val sink = object : ConsoleInputSink {
            override fun onText(text: String, modifiers: TerminalModifiers) { events += "text:$text:$modifiers" }
            override fun onKey(key: TerminalKey, modifiers: TerminalModifiers) { events += "key:$key:$modifiers" }
            override fun onComposingChange(text: String) { events += "compose:$text" }
        }
        val connection = ConsoleInputConnection(View(RuntimeEnvironment.getApplication())) { sink }
        val noModifiers = TerminalModifiers.NONE
        assertTrue(connection.setComposingText("ni", 1))
        assertEquals(listOf("compose:ni"), events)
        assertTrue(connection.commitText("你", 1))
        assertTrue(connection.finishComposingText())
        assertTrue(connection.deleteSurroundingText(1, 1))
        assertTrue(connection.sendKeyEvent(KeyEvent(0, 0, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP, 0, KeyEvent.META_ALT_ON)))
        assertTrue(connection.sendKeyEvent(KeyEvent(0, 0, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_UP, 0, KeyEvent.META_ALT_ON)))
        assertEquals(listOf(
            "compose:ni", "compose:", "text:你:$noModifiers", "compose:",
            "key:BACKSPACE:$noModifiers", "key:DELETE:$noModifiers", "key:UP:${TerminalModifiers(alt = true)}",
        ), events)
    }

    @Test
    fun oneShotControlIsConsumedWhileLockedAltCombinesWithHardwareModifiers() {
        val sticky = ConsoleModifierKeys()
        sticky.tapCtrl()
        sticky.lockAlt()
        assertEquals(TerminalModifiers(ctrl = true, alt = true, shift = true), sticky.consume(TerminalModifiers(shift = true)))
        assertEquals(TerminalModifiers(alt = true), sticky.consume())
        sticky.tapAlt()
        assertEquals(TerminalModifiers.NONE, sticky.consume())
    }
}
