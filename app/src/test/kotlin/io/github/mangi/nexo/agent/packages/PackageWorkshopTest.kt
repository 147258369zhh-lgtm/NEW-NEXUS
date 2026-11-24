package io.github.mangi.nexo.agent.packages

import android.app.Application
import android.net.Uri
import io.github.mangi.nexo.agent.capability.NexoLazyToolCatalog
import io.github.mangi.nexo.agent.capability.NexoRunHosts
import io.github.mangi.nexo.agent.capability.NexoToolDiscoveryCatalog
import io.github.mangi.nexo.agent.mcp.RoutingToolExecutor
import io.github.mangi.nexo.agent.model.AgentModelClient
import io.github.zhh_lgtm.nexo.application.api.InMemoryCapabilityDirectory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import io.github.mangi.nexo.agent.runtime.RuntimeInvocationScope
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class PackageWorkshopTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val store get() = CapabilityPackageStore(context)
    private val service get() = PackageWorkshopService(context)

    @Test fun externalPackageReportsHostAndDigestWithoutRunningOriginalCode() {
        val buffer = ByteArrayOutputStream()
        ZipOutputStream(buffer).use { zip ->
            mapOf("example/package.json" to """{"dshGo":{},"name":"file-summary","license":"MIT"}""",
                "example/index.js" to """throw new Error('DO NOT EXECUTE'); exports.hash = () => require('node:crypto').createHash('sha256');""")
                .forEach { (name, text) -> zip.putNextEntry(ZipEntry(name)); zip.write(text.toByteArray()); zip.closeEntry() }
        }
        val intermediate = PackageSourceAnalysis.analyze(buffer.toByteArray().inputStream())
        assertEquals("DSH Go", intermediate.getString("host"))
        assertFalse(intermediate.getBoolean("external_code_executed"))
        assertTrue(intermediate.getJSONArray("signals").toString().contains("SHA-256"))
        assertEquals("hash", intermediate.getJSONArray("possible_exports").getString(0))
        assertFalse(intermediate.toString().contains("DO NOT EXECUTE"))
        val recipe = PackageWorkshopRecipe.parse(definition("1.0.0", listOf(step("sum", "hash_file", "file")), listOf("file")))
        publish(service.prepare(recipe.json))
        val original = byteArrayOf(0, 42, -1, -128)
        File(context.cacheDir, "fixture.bin").writeBytes(original)
        val backend = io.github.mangi.nexo.agent.terminal.LocalFileToolBackend(context.cacheDir)
        val result = runInstalled(recipe.id, JSONObject().put("file", "fixture.bin")) { tool, args ->
            assertEquals("file_sha256", tool)
            assertEquals("user", args.getString("identity"))
            JSONObject(io.github.mangi.nexo.agent.terminal.FileToolDispatcher.execute(backend, tool, args))
        }
        assertEquals("fixture.bin", result.getString("name"))
        assertEquals(4L, result.getLong("size_bytes"))
        assertEquals("6a8d7c52d4ff42f79e53fd08ae6c1fc7e6fb5226ab0e46b813fd857421d970a9", result.getString("sha256"))
    }

    @Test fun versionCandidateFailureLeavesLiveToolAndValidatedRevisionSwitchesAtomically() {
        val initial = publish(service.prepare(web("1.0.0", unique = false)))
        val id = initial.getString("package_id")
        val base = initial.getString("digest")
        val better = service.prepare(web("1.1.0", unique = true))
        assertEquals(base, store.list().single { it.id == id }.digest)
        assertThrows(IllegalArgumentException::class.java) { service.prepare(web("nonsense", unique = true)) }
        assertThrows(IllegalArgumentException::class.java) { service.publish(JSONObject(better.getJSONObject("publication").toString()).put("digest", base)) }
        var writes = 0
        val written = File(context.cacheDir, "notes/summary.md")
        val backend = io.github.mangi.nexo.agent.terminal.LocalFileToolBackend(context.cacheDir)
        fun invoke(tool: String, args: JSONObject): JSONObject = when (tool) {
            "fetch_url" -> JSONObject().put("ok", true).put("text", "alpha\nalpha\nbeta")
                .put("truncated", false).put("final_url", "https://example.invalid/landing")
            "write_file" -> JSONObject(io.github.mangi.nexo.agent.terminal.FileToolDispatcher.execute(backend, tool, args)).also { writes++ }
            else -> error("UNEXPECTED_TOOL")
        }
        val input = JSONObject().put("url", "https://example.invalid/start").put("target", "notes/summary.md")
        assertTrue(runInstalled(id, input, ::invoke).getBoolean("ok"))
        assertTrue(written.readText().contains("alpha\nalpha"))
        val newer = publish(better)
        assertNotEquals(base, newer.getString("digest"))
        assertTrue(runInstalled(id, input, ::invoke).getBoolean("ok"))
        assertFalse(written.readText().contains("alpha\nalpha"))
        assertTrue(written.readText().contains("<https://example.invalid/landing>"))
        assertEquals(2, writes)
        store.rollback(id)
        assertEquals(base, store.list().single { it.id == id }.digest)
    }

    @Test fun denialOrIncompleteSourceStopsBeforeWriteAndLiveRevocationStopsCurrentRun() {
        val version = publish(service.prepare(web("1.0.0", unique = true)))
        val id = version.getString("package_id")
        val input = JSONObject().put("url", "https://example.invalid/start").put("target", "notes.md")
        assertFalse(runInstalled(id, input) { tool, _ ->
            assertEquals("fetch_url", tool)
            JSONObject().put("ok", true).put("truncated", true)
        }.getBoolean("ok"))
        assertFalse(runInstalled(id, input) { tool, _ ->
            assertEquals("fetch_url", tool)
            store.configure(id, allowedTools = emptySet())
            JSONObject().put("ok", true).put("truncated", false).put("text", "a").put("final_url", "https://example.invalid/")
        }.getBoolean("ok"))
        val next = publish(service.prepare(web("1.1.0", unique = false)))
        assertEquals(id, next.getString("package_id"))
        assertTrue(store.list().single { it.id == id }.allowedTools.isEmpty())
    }

    @Test fun canonicalShareCanBeImportedWithoutRuntimeValuesOrInheritedGrants() {
        val definition = web("1.0.0", true)
        val recipe = PackageWorkshopRecipe.parse(definition)
        val file = File(context.cacheDir, "shared.nexo-plugin.json").apply { writeText(recipe.json) }
        assertFalse(file.readText().contains("example.invalid"))
        val preview = store.stage(Uri.fromFile(file))
        val actual = PackageApplicationService(context).installReviewed(preview)
        assertFalse(actual.enabled)
        assertEquals(recipe.requiredTools, actual.workshopHostTools)
        assertTrue(store.workshop(actual).verify().getInt("passed") >= 5)
        val exported = File(context.cacheDir, "exported.nexo-plugin.json").apply { createNewFile() }
        PackageApplicationService(context).exportReviewed(actual, Uri.fromFile(exported))
        assertEquals(recipe.json, exported.readText())
        assertThrows(IllegalArgumentException::class.java) { PackageWorkshopRecipe.parse(JSONObject(definition).put("secret", "do-not-store").toString()) }
        assertThrows(IllegalArgumentException::class.java) { PackageWorkshopRecipe.parse("{" + "[".repeat(40)) }
    }

    @Test fun staleCandidateCannotOverwriteAnAlreadyPublishedRevision() {
        publish(service.prepare(web("1.0.0", false)))
        val first = service.prepare(web("1.1.0", true))
        val stale = service.prepare(web("1.2.0", true))
        val live = publish(first)
        assertThrows(IllegalArgumentException::class.java) { publish(stale) }
        assertEquals(live.getString("digest"), store.list().single { it.id == live.getString("package_id") }.digest)
    }

    @Test fun publishesDiscoversActivatesAndExecutesInTheSameRun() {
        val prepared = service.prepare(definition("1.0.0", listOf(step("sum", "sha256_text", "text")), listOf("text")))
        val name = PackageRunSnapshot.toolName("workshop_test", PackageWorkshopRecipe.parse(
            prepared.getJSONObject("definition").toString()).tool)
        val id = JSONObject().put("tool_id", name)
        NexoRunHosts(InMemoryCapabilityDirectory(emptyList()), emptyList()).use { hosts ->
            val catalogue = NexoLazyToolCatalog(hosts, hosts::isAvailable, { true }, registeredSchema = hosts::modelSchema)
            val router = RoutingToolExecutor(AgentModelClient.ToolExecutor { error("Expected package route") }, listOf(hosts))
            fun find() = checkNotNull(catalogue.execute(NexoToolDiscoveryCatalog.SEARCH, JSONObject().put("query", name)))
                .getJSONArray("tools")
            fun call(args: String) = JSONObject(router.execute(AgentModelClient.ToolCall("verification", name, args)).content)
            assertEquals(0, find().length())
            assertEquals(0, catalogue.localSchemas(JSONArray()).length())

            val receipt = publishInRun(hosts, prepared)
            assertTrue(receipt.getBoolean("published"))
            assertFalse(receipt.getBoolean("runtime_verified"))
            assertEquals("registered", receipt.getString("catalogue_status"))
            assertEquals(name, find().getJSONObject(0).getString("tool_id"))
            assertEquals(0, catalogue.localSchemas(JSONArray()).length())
            val described = checkNotNull(catalogue.execute(NexoToolDiscoveryCatalog.DESCRIBE, id))
            assertEquals("text", described.getJSONObject("parameters").getJSONArray("required").getString(0))
            assertTrue(checkNotNull(catalogue.execute(NexoToolDiscoveryCatalog.ACTIVATE, id)).getBoolean("ok"))
            val modelSchema = catalogue.localSchemas(JSONArray()).getJSONObject(0).getJSONObject("function")
            assertEquals(name, modelSchema.getString("name"))
            assertEquals(hosts.schema(name).toString(), modelSchema.getJSONObject("parameters").toString())
            assertEquals("INVALID_TOOL_ARGUMENT", call("{}").getString("code"))
            assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
                call("""{"text":"abc"}""").getString("text"))

            store.configure("workshop_test", enabled = false)
            assertEquals(0, find().length())
            assertEquals(0, catalogue.localSchemas(JSONArray()).length())
            assertEquals("HOST_TOOL_UNAVAILABLE", call("""{"text":"abc"}""").getString("code"))
            assertNull(RuntimeInvocationScope.workshopPublisher)
        }
    }

    @Test fun attachmentCatalogueHonorsEnablementGrantsAndSelectedVersion() {
        val pure = definition("1.0.0", listOf(step("sum", "sha256_text", "text")), listOf("text"))
        publish(service.prepare(pure))
        val (record, tool) = store.workshopConversationTools().single()
        val name = PackageRunSnapshot.toolName(record.id, tool)
        fun names(digest: String) = JSONArray().also {
            PackageRunSnapshot.load(context, name, expectedDigest = digest).appendModelTools(it)
        }.let { array -> (0 until array.length()).map { array.getJSONObject(it).getJSONObject("function").getString("name") } }
        val schemaNames = names(record.digest)
        assertTrue(name in schemaNames)
        assertEquals(schemaNames - name, names("0".repeat(64)))
        store.configure(record.id, enabled = false)
        assertTrue(store.workshopConversationTools().isEmpty())
        store.configure(record.id, enabled = true)
        publish(service.prepare(web("1.1.0", true)))
        assertEquals("1.1.0", store.workshopConversationTools().single().first.version)
        store.configure(record.id, allowedTools = emptySet())
        assertTrue(store.workshopConversationTools().isEmpty())
    }

    @Test fun composesMultipleInputsAndPreservesDistinctSources() {
        val lineSteps = listOf(step("merged", "join_text", "first").put("other", "second"),
            step("clean", "trim_text", "merged"), step("unique", "unique_lines", "clean"), step("sorted", "sort_lines", "unique"))
        val textArgs = JSONObject().put("first", " beta\nalpha").put("second", "alpha\n gamma ")
        val sorted = PackageWorkshopRecipe.parse(definition("1.0.0", lineSteps, listOf("first", "second")))
        assertTrue(sorted.requiredTools.isEmpty())
        assertEquals("alpha\nbeta\ngamma", sorted.run(textArgs) { _, _ -> error("No host calls") }.getString("text"))
        val counted = PackageWorkshopRecipe.parse(definition("1.0.0", lineSteps + step("count", "count_lines", "sorted"), listOf("first", "second")))
        assertEquals("3", counted.run(textArgs) { _, _ -> error("No host calls") }.getString("text"))
        assertEquals(4, counted.verify().getInt("passed"))

        val sources = listOf(step("page1", "fetch_public", "first"), step("page2", "fetch_public", "second"),
            step("merged", "join_text", "page1").put("other", "page2"), step("markdown", "format_markdown", "merged"))
        val urls = listOf("https://example.invalid/one", "https://example.invalid/two")
        val args = JSONObject().put("first", urls[0]).put("second", urls[1])
        val withSources = PackageWorkshopRecipe.parse(definition("1.0.0", sources, listOf("first", "second")))
        val result = withSources.run(args) { tool, params ->
            assertEquals("fetch_url", tool)
            JSONObject().put("ok", true).put("text", "content").put("truncated", false).put("final_url", params.getString("url"))
        }
        assertEquals(JSONArray(urls).toString(), result.getJSONArray("source_urls").toString())
        urls.forEach { assertTrue(result.getString("text").contains(it)) }
        val invalid = listOf(step("merged", "join_text", "first").put("other", "later"), step("later", "trim_text", "second"))
        assertThrows(IllegalArgumentException::class.java) {
            PackageWorkshopRecipe.parse(definition("1.0.0", invalid, listOf("first", "second")))
        }
    }

    @Test fun replayedRegistrationCannotSwapTheVersionOfAnExistingTool() {
        fun hash(version: String) = service.prepare(definition(version, listOf(step("sum", "sha256_text", "text")), listOf("text")))
        val native = InMemoryCapabilityDirectory(emptyList())
        NexoRunHosts(native, emptyList()).use { hosts ->
            val first = publishInRun(hosts, hash("1.0.0"))
            val name = first.getString("tool_name")
            val original = store.list().single()
            assertEquals("next_run", PackageRunSnapshot.registerPublishedWorkshop(context, hosts, original))
            assertTrue(hosts.isAvailable(name))
            val next = publishInRun(hosts, hash("1.1.0"))
            assertTrue(next.getBoolean("published"))
            assertEquals("next_run", next.getString("catalogue_status"))
            assertFalse(hosts.isAvailable(name))
            val call = AgentModelClient.ToolCall("stale", name, """{"text":"abc"}""")
            assertEquals("HOST_TOOL_UNAVAILABLE", JSONObject(hosts.execute(call).content).getString("code"))
            assertEquals("disabled_or_revoked", PackageRunSnapshot.registerPublishedWorkshop(context, hosts, original))
            NexoRunHosts(native, PackageRunSnapshot.load(context).bindings(context)).use { later ->
                assertTrue(JSONObject(later.execute(call).content).getBoolean("ok"))
            }
        }
    }

    @Test fun closedRunOrRevokedGrantDoesNotMakeInstalledPluginCallable() {
        val closed = NexoRunHosts(InMemoryCapabilityDirectory(emptyList()), emptyList()).also { it.close() }
        val first = publishInRun(closed, service.prepare(web("1.0.0", true)))
        assertTrue(first.getBoolean("published"))
        assertEquals("next_run", first.getString("catalogue_status"))
        assertFalse(closed.contains(first.getString("tool_name")))
        store.configure("workshop_test", allowedTools = emptySet())
        NexoRunHosts(InMemoryCapabilityDirectory(emptyList()), emptyList()).use { hosts ->
            val next = publishInRun(hosts, service.prepare(web("1.1.0", false)))
            assertTrue(next.getBoolean("published"))
            assertEquals("disabled_or_revoked", next.getString("catalogue_status"))
            assertFalse(hosts.contains(next.getString("tool_name")))
        }
    }

    private fun publishInRun(hosts: NexoRunHosts, prepared: JSONObject) = RuntimeInvocationScope.withWorkshopPublisher(
        { record -> PackageRunSnapshot.registerPublishedWorkshop(context, hosts, record) },
    ) { runBlocking(Dispatchers.IO + RuntimeInvocationScope.coroutineContext()) { publish(prepared) } }

    private fun publish(prepared: JSONObject) = service.publish(prepared.getJSONObject("publication"))

    private fun runInstalled(id: String, args: JSONObject, reply: (String, JSONObject) -> JSONObject): JSONObject {
        val record = store.list().single { it.id == id }
        val name = PackageRunSnapshot.toolName(id, record.tools.single())
        val provider = PackageRunExecutor(context, record)
        return provider.use {
            RuntimeInvocationScope.withNestedTools(AgentModelClient.ToolExecutor { call ->
                AgentModelClient.ToolResult(reply(call.name, JSONObject(call.argumentsJson)).toString())
            }) { JSONObject(provider.execute(AgentModelClient.ToolCall("test", name, args.toString())).content) }
        }
    }

    private fun web(version: String, unique: Boolean): String = definition(version, buildList {
        add(step("page", "fetch_public", "url"))
        if (unique) add(step("clean", "unique_lines", "page"))
        add(step("note", "format_markdown", if (unique) "clean" else "page"))
        add(step("save", "save_markdown", "note").put("target", "target"))
    }, listOf("url", "target"))

    private fun step(id: String, op: String, from: String) = JSONObject().put("id", id).put("op", op).put("from", from)
    private fun definition(version: String, steps: List<JSONObject>, inputs: List<String>) = JSONObject()
        .put("format", "nexo-plugin-v1").put("id", "workshop_test").put("title", "测试流程")
        .put("version", version).put("inputs", JSONArray(inputs)).put("steps", JSONArray(steps)).toString()
}
