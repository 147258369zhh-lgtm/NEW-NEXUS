package io.github.zhh_lgtm.nexo.ui.automation

import android.app.Application
import android.os.Looper
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Dp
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import top.yukonga.miuix.kmp.squircle.LocalSquircleEnabled
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [36], qualifiers = "w560dp-h1000dp-xhdpi")
class AutomationEditorBasicsTest {
    @Test
    fun quickEditorKeepsKeyOrderAndUnavailableMemoryDoesNotChangeTheDraft() {
        val controller = Robolectric.buildActivity(ComponentActivity::class.java).setup().visible()
        val clock = BroadcastFrameClock()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + clock)
        val recomposer = Recomposer(scope.coroutineContext)
        val view = ComposeView(controller.get())
        val quickMode = mutableStateOf(true)
        val timed = mutableStateOf(true)
        val events = mutableListOf<String>()
        lateinit var listState: LazyListState
        try {
            scope.launch { recomposer.runRecomposeAndApplyChanges() }
            view.setParentCompositionContext(recomposer)
            val theme = ThemeController(colorSchemeMode = ColorSchemeMode.Light)
            view.setContent {
                MiuixTheme(controller = theme) {
                    CompositionLocalProvider(LocalSquircleEnabled provides false) {
                        listState = rememberLazyListState()
                        LazyColumn(state = listState) {
                            automationEditorBasicsItems(
                                quickMode = quickMode.value,
                                chrome = TestChrome,
                                header = { AutomationEditorHeaderState("日报", timed.value, 2) },
                                basics = {
                                    AutomationEditorBasicsState("日报", "整理报告",
                                        AutomationEditorMemoryState(listOf(AutomationEditorMemoryOption("chat:7", "会话 · 日报")), "missing"),
                                        fromConversation = true, omittedAttachments = true)
                                },
                                quickSchedule = { AutomationEditorQuickScheduleState(timed.value, 8, 30) },
                                preview = { AutomationEditorPreviewState("每天", "日报", "整理报告", 2, "12-02 08:30") },
                                setupCheck = { AutomationEditorSetupCheckState(checking = false, ready = true, result = null) },
                                attentionColor = Color.Red,
                                onTitleChange = { events += "title:$it" },
                                onPromptChange = { events += "prompt:$it" },
                                onMemoryChange = { events += "memory:$it" },
                                onTimedChange = { timed.value = it; events += "timed:$it" },
                                onTimeChange = { h, m -> events += "time:$h:$m" },
                                onMoreSettings = { quickMode.value = false; events += "more" },
                                onCheckSetup = { events += "check" },
                            )
                        }
                    }
                }
            }
            controller.get().setContentView(view)
            val root = view.getChildAt(0) as ViewRootForTest
            fun pump() { repeat(8) {
                Snapshot.sendApplyNotifications()
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
                clock.sendFrame(SystemClock.uptimeMillis() * 1_000_000L)
                root.measureAndLayoutForTest()
            } }
            fun nodes(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::nodes)
            fun texts(label: String) = nodes(root.semanticsOwner.unmergedRootSemanticsNode).filter {
                it.config.getOrNull(SemanticsProperties.Text).orEmpty().any { text -> text.text == label }
            }
            fun click(label: String) {
                val action = generateSequence(texts(label).single()) { it.parent }
                    .firstNotNullOf { it.config.getOrNull(SemanticsActions.OnClick)?.action }
                assertTrue(action())
                pump()
            }

            pump()
            val keys = listOf("editor_header", "editor_basics", "quick_schedule", "editor_preview", "editor_check")
            assertEquals(keys, listState.layoutInfo.visibleItemsInfo.map { it.key })
            assertTrue(texts("原消息的图片或文件未加入任务，请补充任务所需资料。").isNotEmpty())
            click("原来源暂不可用*")
            assertTrue(events.isEmpty())
            click("会话 · 日报")
            click("任务名称:1")
            click("任务目标与输出要求:3")
            click("时间 8:30")
            click("按时间执行")
            assertFalse(texts("仅手动执行").isEmpty())
            assertTrue(texts("时间 8:30").isEmpty())
            click("更多设置")
            assertEquals(keys - "quick_schedule", listState.layoutInfo.visibleItemsInfo.map { it.key })
            click("检查当前配置")
            assertEquals(listOf("memory:chat:7", "title:日报修改", "prompt:整理报告修改", "time:9:31", "timed:false", "more", "check"), events)
        } finally {
            view.disposeComposition()
            recomposer.cancel()
            scope.cancel()
            controller.pause().stop().destroy()
        }
    }

    private object TestChrome : AutomationEditorChrome {
        @Composable override fun Card(modifier: Modifier, content: @Composable ColumnScope.() -> Unit) = Column(modifier, content = content)
        @Composable override fun IconTile(icon: ImageVector) = Unit
        @Composable override fun HeaderIconTile(icon: ImageVector, size: Dp, glyphSize: Dp) = Unit
        @Composable override fun StatusPill(text: String) = BasicText(text)
        @Composable override fun Field(value: String, onChange: (String) -> Unit, label: String, lines: Int) =
            BasicText("$label:$lines", Modifier.clickable { onChange(value + "修改") })
        @Composable override fun Dropdown(title: String, items: List<String>, selectedIndex: Int, onSelect: (Int) -> Unit) {
            items.forEachIndexed { index, label -> BasicText(label + if (index == selectedIndex) "*" else "", Modifier.clickable { onSelect(index) }) }
        }
        @Composable override fun ScheduleSwitch(title: String, summary: String, checked: Boolean, onChange: (Boolean) -> Unit) {
            BasicText(title, Modifier.clickable { onChange(!checked) })
            BasicText(summary)
        }
        @Composable override fun TimeWheel(hour: Int, minute: Int, onChange: (Int, Int) -> Unit) =
            BasicText("时间 $hour:$minute", Modifier.clickable { onChange(hour + 1, minute + 1) })
        @Composable override fun Action(title: String, summary: String, enabled: Boolean, onClick: () -> Unit) =
            BasicText(title, Modifier.clickable(enabled = enabled, onClick = onClick))
    }
}
