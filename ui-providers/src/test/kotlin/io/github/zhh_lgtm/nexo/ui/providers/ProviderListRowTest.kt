package io.github.zhh_lgtm.nexo.ui.providers

import android.app.Application
import android.os.Looper
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import java.time.Duration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
class ProviderListRowTest {
    @Test
    fun detailsSelectionAndDeletionRemainSeparateAndDisabledProvidersCannotBeSelected() {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup().visible()
        val clock = BroadcastFrameClock()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + clock)
        val recomposer = Recomposer(scope.coroutineContext)
        val view = ComposeView(controller.get())
        val actions = mutableListOf<String>()
        try {
            scope.launch { recomposer.runRecomposeAndApplyChanges() }
            view.setParentCompositionContext(recomposer)
            val theme = ThemeController(colorSchemeMode = ColorSchemeMode.Light)
            view.setContent {
                MiuixTheme(controller = theme) {
                    CompositionLocalProvider(LocalSquircleEnabled provides false) {
                        Column {
                            for (enabled in listOf(true, false)) {
                                val id = if (enabled) "active" else "disabled"
                                ProviderListRow(
                                    name = "Provider $id",
                                    enabled = enabled,
                                    selected = enabled,
                                    status = if (enabled) "Connected" else "Off",
                                    statusTone = if (enabled) ProviderListStatusTone.Positive else ProviderListStatusTone.Neutral,
                                    positiveStatusColor = Color.Green,
                                    modelCount = if (enabled) "2 models" else "1 model",
                                    onOpen = { actions += "open $id" },
                                    onDelete = if (enabled) ({ actions += "delete $id" }) else null,
                                    onSelect = { actions += "select $id" },
                                    surface = { modifier, content -> Column(modifier) { content() } },
                                    icon = { BasicText("Mark $id") },
                                    selectedBadge = { BasicText("Current") },
                                )
                            }
                        }
                    }
                }
            }
            controller.get().setContentView(view)
            val root = view.getChildAt(0) as ViewRootForTest
            repeat(8) {
                Snapshot.sendApplyNotifications()
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
                clock.sendFrame(SystemClock.uptimeMillis() * 1_000_000L)
                root.measureAndLayoutForTest()
            }
            fun nodes(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::nodes)
            val all = nodes(root.semanticsOwner.unmergedRootSemanticsNode)
            fun textNode(text: String) = all.single { node ->
                node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == text }
            }
            fun row(name: String) = generateSequence(textNode(name)) { it.parent }
                .first { it.config.getOrNull(SemanticsActions.OnClick) != null }

            val activeRow = row("Provider active")
            val disabledRow = row("Provider disabled")
            textNode("Connected")
            textNode("2 models")
            textNode("Mark active")
            textNode("Current")
            textNode("Off")

            assertTrue(activeRow.config[SemanticsActions.OnClick].action!!.invoke())
            assertTrue(activeRow.config[SemanticsActions.OnLongClick].action!!.invoke())
            val activeCheckbox = nodes(activeRow).first { it.config.getOrNull(SemanticsProperties.ToggleableState) != null }
            assertTrue(activeCheckbox.config[SemanticsActions.OnClick].action!!.invoke())
            assertTrue(disabledRow.config[SemanticsActions.OnClick].action!!.invoke())
            assertNull(disabledRow.config.getOrNull(SemanticsActions.OnLongClick))
            assertTrue(nodes(disabledRow).drop(1).none { it.config.getOrNull(SemanticsActions.OnClick) != null })
            assertEquals(listOf("open active", "delete active", "select active", "open disabled"), actions)
        } finally {
            view.disposeComposition()
            recomposer.cancel()
            scope.cancel()
            controller.pause().stop().destroy()
        }
    }
}
