package io.github.mangi.nexo.agent.runtime

import io.github.mangi.nexo.agent.plugin2.Plugin2RuntimeManager
import io.github.mangi.nexo.agent.plugin2.Plugin2HookEvents
import io.github.mangi.nexo.agent.plugin2.Plugin2ManifestParser
import io.github.mangi.nexo.agent.plugin2.Plugin2Record
import io.github.mangi.nexo.agent.plugin2.Plugin2ToolEntry
import io.github.mangi.nexo.agent.terminal.OnDeviceWorkspaceRead
import io.github.mangi.nexo.agent.terminal.TerminalPrivateStorage
import io.github.zhh_lgtm.nexo.toolpermissions.AgentToolPolicy
import java.io.File
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

@RunWith(RobolectricTestRunner::class)
@org.robolectric.annotation.Config(sdk = [36], application = android.app.Application::class)
class OnDeviceToolBoundaryTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun tighteningParentFiltersPublishedAndDirectChildCalls() {
        val parent = AgentRunController()
        val child = AgentRunController(parent)
        val base = AgentToolPolicy(disallowedTools = listOf("stat_file"))
        val names = listOf("read_file", "stat_file", "terminal", "fetch_url", "cloud_document", "plugin", "mcp_external")
        val schemas = JSONArray(names.map { JSONObject().put("function", JSONObject().put("name", it)) })
        assertTrue(OnDeviceToolBoundary.restrict(base, child).isAllowed("terminal"))
        var stopped = 0
        child.onDeviceProcessingRequired { stopped++ }.use {
            parent.requireOnDeviceProcessing()
            parent.requireOnDeviceProcessing()
        }
        assertEquals(1, stopped)
        for (owner in listOf(parent, child)) {
            val policy = OnDeviceToolBoundary.restrict(base, owner)
            assertFalse(policy.allowsToolDiscovery(io.github.mangi.nexo.agent.capability.NexoToolDiscoveryCatalog.NAMES))
            assertEquals(listOf("read_file"), names.filter(policy::isAllowed))
            val visible = policy.filterSchemas(schemas)
            assertEquals(1, visible.length())
            assertEquals("read_file", visible.getJSONObject(0).getJSONObject("function").getString("name"))
        }
    }

    @Test fun privateCsvIsReadableWithoutCallingAnyProviderOrShell() {
        val files = folder.newFolder("files")
        val workspace = TerminalPrivateStorage.workspace(files).apply { mkdirs() }
        val payroll = File(workspace, "payroll.csv").apply { writeText("name,salary\nA,200\n") }
        fun read(path: String, args: JSONObject = JSONObject()) = JSONObject(OnDeviceWorkspaceRead.execute(
            files, null, "read_file", args.put("path", path)) {})
        assertEquals(payroll.readText(), read("payroll.csv").getString("content"))
        for (args in listOf(JSONObject().put("environment", "linux"), JSONObject().put("identity", "root"),
                JSONObject().put("cwd", files.path))) assertFalse(read(payroll.path, args).getBoolean("ok"))
        for (path in listOf("content://remote.documents/payroll", "../outside.csv", files.absolutePath)) {
            assertFalse(read(path).getBoolean("ok"))
        }
    }

    @Test fun restrictedPlugin2HandlerStopsBeforeRegistryLookup() {
        val runtime = Plugin2RuntimeManager.get(RuntimeEnvironment.getApplication())
        val parent = AgentRunController()
        val child = AgentRunController(parent)
        parent.requireOnDeviceProcessing()
        runBlocking(RuntimeInvocationScope.coroutineContext(child)) {
            val args = JSONObject().put("private", "payroll")
            val manifest = Plugin2ManifestParser.parse(
                """{"manifestVersion":1,"id":"missing.plugin","version":"1.0.0","name":"Fixture",
                    "runtime":{"type":"quickjs","entry":"main.js"},"contributes":{
                    "tools":[{"id":"fixture","title":"Fixture","handler":"callback","inputSchema":"schema.json"}],
                    "hooks":[{"id":"before","event":"agent.tool.before","mode":"transform","handler":"callback"}]}}""",
            )
            val record = Plugin2Record(manifest.id, manifest.version, true, true, "dev", "source",
                "unused", 1L, 1L, manifest = manifest)
            val tool = Plugin2ToolEntry("fixture", record, manifest.contributes.tools.single(), JSONObject())
            assertSame(args, runtime.dispatchToolBefore(tool, args).getJSONObject("arguments"))
            runtime.dispatchToolAfter(tool, args)
            val broadcast = runCatching { runtime.dispatchObserveHook(Plugin2HookEvents.AGENT_TOOL_AFTER, args) }
            assertTrue(broadcast.exceptionOrNull() is IllegalArgumentException)
            val failure = runCatching { runtime.invokeHandler("missing.plugin", "callback", args) }.exceptionOrNull()
            assertEquals("PLUGIN2_ON_DEVICE_ONLY", failure?.message)
        }
    }
}
