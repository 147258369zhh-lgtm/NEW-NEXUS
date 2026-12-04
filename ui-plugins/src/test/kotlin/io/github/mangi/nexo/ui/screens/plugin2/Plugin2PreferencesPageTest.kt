package io.github.mangi.nexo.ui.screens.plugin2

import android.app.Application
import android.os.Looper
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.AnnotatedString
import java.time.Duration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.squircle.LocalSquircleEnabled
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class, qualifiers = "w390dp-h800dp-xhdpi")
class Plugin2PreferencesPageTest {
    @Test
    fun declaredControlsUpdateTheirOwnValueAndEmitEachChangeImmediately() {
        val fields = listOf(
            Plugin2PreferenceField("enabled", Plugin2PreferenceKind.BOOLEAN, "Enabled *"),
            Plugin2PreferenceField("mode", Plugin2PreferenceKind.SELECT, "Mode", options = listOf(
                Plugin2PreferenceChoice("auto", "Automatic"),
                Plugin2PreferenceChoice("manual", "Manual"),
            )),
            Plugin2PreferenceField("name", Plugin2PreferenceKind.TEXT, "Name"),
            Plugin2PreferenceField("password", Plugin2PreferenceKind.PASSWORD, "Password", inputLabel = "加密存储（KeyStore）"),
        )
        val initialValues = mapOf("enabled" to "false", "mode" to "auto", "name" to "initial-name", "password" to "initial-password")
        val state = Plugin2PreferencesUiState("Demo · 设置", fields, initialValues, "unused")
        val writes = mutableListOf<Pair<Plugin2PreferenceField, String>>()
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
                        Plugin2PreferencesPage(
                            state = state,
                            onValueChanged = { field, value -> writes.add(field to value) },
                            page = { title, content ->
                                LazyColumn(modifier = Modifier.fillMaxSize()) {
                                    item { Text(title) }
                                    content()
                                }
                            },
                            choiceChip = { text, selected, click ->
                                Text(text, modifier = Modifier.semantics { this.selected = selected }.clickable(onClick = click))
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
            fun textNode(text: String) = pageNodes().single { node ->
                node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == text }
            }
            fun switchNode() = pageNodes().single { node ->
                node.config.getOrNull(SemanticsProperties.Role) == Role.Switch &&
                    node.config.getOrNull(SemanticsActions.OnClick) != null
            }
            fun click(node: SemanticsNode) {
                val action = generateSequence(node) { it.parent }
                    .firstNotNullOf { it.config.getOrNull(SemanticsActions.OnClick)?.action }
                assertTrue(action())
                pump()
            }
            fun edit(before: String, after: String) {
                val field = pageNodes().single { node ->
                    node.config.getOrNull(SemanticsProperties.EditableText)?.text == before &&
                        node.config.getOrNull(SemanticsActions.SetText) != null
                }
                assertTrue(field.config[SemanticsActions.SetText].action!!.invoke(AnnotatedString(after)))
                pump()
            }

            pump()
            textNode("Demo · 设置")
            textNode("Enabled *")
            assertTrue(writes.isEmpty())
            assertEquals(ToggleableState.Off, switchNode().config.getOrNull(SemanticsProperties.ToggleableState))
            click(switchNode())
            assertEquals(ToggleableState.On, switchNode().config.getOrNull(SemanticsProperties.ToggleableState))
            assertEquals(listOf(fields[0] to "true"), writes)
            click(textNode("Manual"))
            assertEquals(true, textNode("Manual").config.getOrNull(SemanticsProperties.Selected))
            assertEquals(fields[1] to "manual", writes.last())
            edit("initial-name", "new-name")
            assertEquals(fields[2] to "new-name", writes.last())
            edit("initial-password", "new-password")
            assertEquals(fields[3] to "new-password", writes.last())
            assertEquals(4, writes.size)
        } finally {
            view.disposeComposition()
            recomposer.cancel()
            scope.cancel()
            controller.pause().stop().destroy()
        }
    }
}
