package io.github.zhh_lgtm.nexo.ui.capabilities.mcp

import android.app.Application
import android.os.Looper
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.BroadcastFrameClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Recomposer
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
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
@Config(sdk = [36], application = Application::class, qualifiers = "w560dp-h800dp-xhdpi")
class McpInstalledConnectionsTest {
    @Test
    fun itemKeysPreserveOrderAndTheNormalOverviewSlotAcrossLoadStates() {
        val loaded = McpInstalledConnectionsState.Loaded(listOf(healthy, failed))
        assertEquals(listOf("mcp_overview", "servers_loading"), keys(McpInstalledConnectionsState.Loading))
        assertEquals(listOf("mcp_overview"), keys(McpInstalledConnectionsState.Failed))
        assertEquals(listOf("mcp_overview", "servers_heading", "servers_empty"), keys(McpInstalledConnectionsState.Loaded(emptyList())))
        assertEquals(listOf("mcp_overview", "servers_heading", "server:z", "server:a"), keys(loaded))
        assertEquals(listOf("servers_heading", "server:z", "server:a"), keys(loaded, workshop = true))
        assertEquals(emptyList<Any>(), keys(McpInstalledConnectionsState.Failed, workshop = true))
    }

    @Test
    fun loadTransitionsKeepTheEmptyActionAndBothRowSurfacesOpenTheCorrectConnection() {
        val state = mutableStateOf<McpInstalledConnectionsState>(McpInstalledConnectionsState.Loading)
        val workshop = mutableStateOf(false)
        val actions = mutableListOf<String>()
        withComposition({
            val workshopRow: (@Composable (McpInstalledConnection, () -> Unit) -> Unit)? = if (workshop.value) {
                { connection, open ->
                    McpWorkshopInstalledRow(
                        server = connection,
                        credentialProblem = if (connection.id == failed.id) McpWorkshopCredentialProblem.Missing else null,
                        chrome = TestChrome,
                        leading = {},
                        onClick = open,
                    )
                }
            } else null
            LazyColumn(Modifier.fillMaxSize()) {
                mcpInstalledConnections(
                    state = state.value,
                    chrome = TestChrome,
                    loading = { BasicText("加载中") },
                    heading = { BasicText("已配置 $it") },
                    empty = { BasicText("添加连接", Modifier.clickable { actions += "add" }) },
                    onOpenConnection = { actions += it },
                    workshopRow = workshopRow,
                )
            }
        }) {
            assertTrue(hasText("加载中"))
            assertFalse(hasText("MCP 连接"))
            assertFalse(hasText("添加连接"))

            state.value = McpInstalledConnectionsState.Failed
            pump()
            assertFalse(hasText("加载中"))
            assertFalse(hasText("添加连接"))
            assertFalse(hasText("MCP 连接"))

            state.value = McpInstalledConnectionsState.Loaded(emptyList())
            pump()
            assertTrue(hasText("未配置"))
            assertTrue(hasText("已配置 0"))
            click("添加连接")

            state.value = McpInstalledConnectionsState.Loaded(listOf(healthy, failed))
            pump()
            assertTrue(hasText("已配置 2"))
            assertTrue(hasText("1 个正常"))
            assertTrue(hasText("2 项工具"))
            assertTrue(hasText("曾连接成功"))
            assertTrue(hasText("最近检测成功"))
            assertTrue(hasText("需处理"))
            assertTrue(hasText("STDIO · Android"))
            assertTrue(hasText("relay refused"))
            assertFalse(hasText("添加连接"))
            click(healthy.name)
            click(failed.name)

            workshop.value = true
            pump()
            assertFalse(hasText("MCP 连接"))
            assertTrue(hasText("STDIO · 已启用 2 / 3 个工具"))
            assertTrue(hasText("上次检测正常"))
            assertTrue(hasText("待授权"))
            assertFalse(hasText("需处理"))
            click(failed.name)
            assertEquals(listOf("add", "z", "a", "a"), actions)
        }
    }

    private fun keys(state: McpInstalledConnectionsState, workshop: Boolean = false): List<Any?> {
        val scope = RecordingScope()
        val workshopRow: (@Composable (McpInstalledConnection, () -> Unit) -> Unit)? =
            if (workshop) ({ _, _ -> }) else null
        scope.mcpInstalledConnections(state, TestChrome, {}, {}, {}, {}, workshopRow)
        return scope.keys
    }

    private class RecordingScope : LazyListScope {
        val keys = mutableListOf<Any?>()
        override fun item(key: Any?, contentType: Any?, content: @Composable LazyItemScope.() -> Unit) {
            keys += key
        }
    }

    private fun withComposition(content: @Composable () -> Unit, assertions: Harness.() -> Unit) {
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
                    CompositionLocalProvider(LocalSquircleEnabled provides false, content = content)
                }
            }
            controller.get().setContentView(view)
            Harness(view.getChildAt(0) as ViewRootForTest, clock).apply {
                pump()
                assertions()
            }
        } finally {
            view.disposeComposition()
            recomposer.cancel()
            scope.cancel()
            controller.pause().stop().destroy()
        }
    }

    private class Harness(private val root: ViewRootForTest, private val clock: BroadcastFrameClock) {
        fun pump() = repeat(8) {
            Snapshot.sendApplyNotifications()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(16))
            clock.sendFrame(SystemClock.uptimeMillis() * 1_000_000L)
            root.measureAndLayoutForTest()
        }

        fun hasText(text: String) = textNodes(text).isNotEmpty()

        fun click(text: String) {
            val action = generateSequence(textNodes(text).single()) { it.parent }
                .firstNotNullOf { it.config.getOrNull(SemanticsActions.OnClick)?.action }
            assertTrue(action())
            pump()
        }

        private fun textNodes(text: String) = flatten(root.semanticsOwner.unmergedRootSemanticsNode).filter { node ->
            node.config.getOrNull(SemanticsProperties.Text).orEmpty().any { it.text == text }
        }

        private fun flatten(node: SemanticsNode): List<SemanticsNode> = listOf(node) + node.children.flatMap(::flatten)
    }

    private object TestChrome : McpConnectionChrome {
        @Composable override fun Card(modifier: Modifier, edgeToEdge: Boolean, content: @Composable ColumnScope.() -> Unit) =
            Column(modifier, content = content)
        @Composable override fun HubTile(risk: Boolean, overview: Boolean) = Unit
        @Composable override fun StatusPill(text: String, tone: McpConnectionTone) = BasicText(text)
        @Composable override fun TagChip(text: String, emphasized: Boolean) = BasicText(text)
        @Composable override fun WorkshopClickableRow(
            modifier: Modifier, padding: PaddingValues, enabled: Boolean, onClick: () -> Unit,
            content: @Composable RowScope.() -> Unit,
        ) = Row(modifier.clickable(enabled = enabled, onClick = onClick).padding(padding), content = content)
    }

    private val healthy = McpInstalledConnection("z", "Healthy connection", true, null, true, false, 2, 3, "stdio-command", "Android")
    private val failed = McpInstalledConnection("a", "Failed connection", true, "relay refused", true, true, 0, 2, "https://example.invalid", null)
}
