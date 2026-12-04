package io.github.mangi.nexo.ui.screens.plugin2

import android.os.Looper
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.text.AnnotatedString
import java.time.Duration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import top.yukonga.miuix.kmp.squircle.LocalSquircleEnabled
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w390dp-h800dp-xhdpi")
class Plugin2DslPageTest {
    @Test fun editingAndInvokingUsesCurrentStateAndRendersTheReply() {
        val host = object : Plugin2DslHost {
            var calls = mutableListOf<Pair<String, JSONObject>>()
            var restores = 0

            override suspend fun loadDocument() = JSONObject("""
                {"state":{"query":"initial"},"root":{"type":"column","children":[
                  {"type":"textField","bindState":"query","placeholder":"Query"},
                  {"type":"button","text":"Send","onClick":{"type":"invoke","handler":"submit","payload":{"mode":"search"}}}
                ]}}
            """)

            override suspend fun invokeHandler(handler: String, args: JSONObject): JSONObject {
                calls.add(handler to args)
                return JSONObject("""{"state":{"status":"sent"},"root":{"type":"text","text":"{{state.query}}: {{state.status}}"}}""")
            }

            override suspend fun restoreDefault() { restores++ }
        }
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup().visible()
        val clock = BroadcastFrameClock()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + clock)
        val recomposer = Recomposer(scope.coroutineContext)
        val view = ComposeView(controller.get())
        try {
            scope.launch { recomposer.runRecomposeAndApplyChanges() }
            view.setParentCompositionContext(recomposer)
            val theme = ThemeController(colorSchemeMode = ColorSchemeMode.Light)
            view.setContent {
                MiuixTheme(controller = theme) {
                    CompositionLocalProvider(LocalSquircleEnabled provides false) {
                        Plugin2DslPage(pluginName = "Demo", host = host)
                    }
                }
            }
            controller.get().setContentView(view)
            val root = view.getChildAt(0) as ViewRootForTest
            fun pump() {
                repeat(8) {
                    Snapshot.sendApplyNotifications()
                    shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
                    clock.sendFrame(SystemClock.uptimeMillis() * 1_000_000L)
                    root.measureAndLayoutForTest()
                }
            }
            fun nodes(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::nodes)
            fun pageNodes() = nodes(root.semanticsOwner.unmergedRootSemanticsNode)
            fun textNode(text: String) = pageNodes().single { node ->
                node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == text }
            }
            fun click(text: String) {
                val action = generateSequence(textNode(text)) { it.parent }
                    .firstNotNullOf { it.config.getOrNull(SemanticsActions.OnClick)?.action }
                assertTrue(action())
                pump()
            }
            pump()
            val input = pageNodes().single { it.config.getOrNull(SemanticsActions.SetText) != null }
            assertTrue(input.config[SemanticsActions.SetText].action!!.invoke(AnnotatedString("updated")))
            pump()
            click("Send")
            val (handler, args) = host.calls.single()
            assertEquals("submit", handler)
            assertEquals("updated", args.getJSONObject("state").getString("query"))
            assertEquals("search", args.getJSONObject("payload").getString("mode"))
            textNode("updated: sent")
            click("恢复默认")
            assertEquals(1, host.restores)
        } finally {
            view.disposeComposition()
            recomposer.cancel()
            scope.cancel()
            controller.pause().stop().destroy()
        }
    }
}
