package io.github.zhh_lgtm.nexo.ui.providers

import android.app.Application
import android.os.Looper
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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
@Config(sdk = [36], application = Application::class, qualifiers = "w390dp-h800dp-xhdpi")
class RemoteModelImportContentTest {
    @Test
    fun searchingAndTogglingVisibleModelsPreservesHiddenSelectionsUntilConfirmation() {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup().visible()
        val clock = BroadcastFrameClock()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + clock)
        val recomposer = Recomposer(scope.coroutineContext)
        val view = ComposeView(controller.get())
        val confirmed = mutableListOf<Set<String>>()
        val candidates = listOf(
            RemoteModelCandidate("deepseek/v4.1-flash", "DeepSeek V4.1 Flash"),
            RemoteModelCandidate("example-embed", "Embedding model"),
        )
        try {
            scope.launch { recomposer.runRecomposeAndApplyChanges() }
            view.setParentCompositionContext(recomposer)
            val theme = ThemeController(colorSchemeMode = ColorSchemeMode.Light)
            view.setContent {
                MiuixTheme(controller = theme) {
                    CompositionLocalProvider(LocalSquircleEnabled provides false) {
                        RemoteModelImportContent(
                            candidates = candidates,
                            labels = RemoteModelImportLabels(
                                summary = "2 new models available",
                                selectAll = "Select all",
                                selectNone = "Select none",
                                search = "Search model",
                                noResults = "No matching model found",
                                pickHint = "Pick the models to add",
                                confirm = { "Add $it" },
                            ),
                            onConfirm = { confirmed.add(it) },
                            searchField = { query, setQuery, _, modifier ->
                                BasicTextField(value = query, onValueChange = setQuery, modifier = modifier)
                            },
                            primaryButton = { button, click ->
                                BasicText(
                                    text = button.text,
                                    modifier = button.modifier.clickable(enabled = button.enabled, onClick = click),
                                )
                            },
                        )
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
            fun textNodes(text: String) = pageNodes().filter { node ->
                node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == text }
            }
            fun click(text: String) {
                val action = generateSequence(textNodes(text).single()) { it.parent }
                    .firstNotNullOf { it.config.getOrNull(SemanticsActions.OnClick)?.action }
                assertTrue(action())
                pump()
            }

            pump()
            val emptyConfirm = textNodes("Pick the models to add").single()
            assertNotNull(generateSequence(emptyConfirm) { it.parent }
                .firstOrNull { it.config.getOrNull(SemanticsProperties.Disabled) != null })
            click("Embedding model")
            val input = pageNodes().single { it.config.getOrNull(SemanticsActions.SetText) != null }
            assertTrue(input.config[SemanticsActions.SetText].action!!.invoke(AnnotatedString("v4flash")))
            pump()
            assertEquals(1, textNodes("DeepSeek V4.1 Flash").size)
            assertTrue(textNodes("Embedding model").isEmpty())
            click("Select all")
            assertEquals(1, textNodes("Add 2").size)
            click("Select none")
            assertEquals(1, textNodes("Add 1").size)
            assertTrue(confirmed.isEmpty())
            click("Add 1")
            assertEquals(listOf(setOf("example-embed")), confirmed)
        } finally {
            view.disposeComposition()
            recomposer.cancel()
            scope.cancel()
            controller.pause().stop().destroy()
        }
    }
}
