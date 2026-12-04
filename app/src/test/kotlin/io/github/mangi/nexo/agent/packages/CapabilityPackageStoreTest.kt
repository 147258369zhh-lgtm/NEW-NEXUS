package io.github.mangi.nexo.agent.packages

import android.app.Application
import android.net.Uri
import io.github.mangi.nexo.agent.capability.NexoRunHosts
import io.github.mangi.nexo.agent.control.NexoSettingsControlPlane
import io.github.zhh_lgtm.nexo.application.api.InMemoryCapabilityDirectory
import io.github.zhh_lgtm.nexo.application.api.SettingsActorKind
import io.github.zhh_lgtm.nexo.kernel.api.EffectClass
import io.github.zhh_lgtm.nexo.kernel.api.HostKind
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.runBlocking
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
class CapabilityPackageStoreTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val store get() = CapabilityPackageStore(context)

    @Test fun completedBuiltinSeedDoesNotRewriteExistingIndex() {
        val root = File(context.filesDir, "capability-packages").apply { mkdirs() }
        val index = File(root, "index.json").apply { writeText("[ ]") }
        File(root, "builtin-packages-seeded-v2").writeText("2")
        store.ensureBuiltinPackages()
        assertEquals("[ ]", index.readText())
        assertTrue(store.list().isEmpty())
    }

    @Test fun rejectsExternalOldVersionRecordBeforeCreatingPreviewOrChangingInstalledPackage() {
        val installed = store.install(store.stage(script("1.0.0")))
        val index = File(context.filesDir, "capability-packages/index.json")
        val indexBefore = index.readText()
        val versions = File(context.filesDir, "capability-packages/versions/${installed.id}")
        val version = File(versions, "${installed.digest}/.nexo-package-version.json")
        val versionBefore = version.readText()
        val staging = File(context.cacheDir, "package-imports")
        val stagedBefore = staging.list().orEmpty().toSet()
        val archive = File.createTempFile("retired-package-", ".zip", context.cacheDir)
        ZipOutputStream(archive.outputStream()).use { zip ->
            for ((name, body) in mapOf(
                "bundle/main.js" to File(checkNotNull(script("2.0.0").path)).readText(),
                "bundle/metadata/.NEXUS-PACKAGE-VERSION.JSON" to versionBefore,
            )) {
                zip.putNextEntry(ZipEntry(name)); zip.write(body.encodeToByteArray()); zip.closeEntry()
            }
        }
        val failure = assertThrows(IllegalArgumentException::class.java) { store.stage(Uri.fromFile(archive)) }
        assertTrue(failure.message.orEmpty().contains("不支持旧版插件版本记录"))
        assertEquals(stagedBefore, staging.list().orEmpty().toSet())
        assertEquals(indexBefore, index.readText())
        assertEquals(versionBefore, version.readText())
        assertEquals(setOf(installed.digest), versions.list().orEmpty().toSet())
    }

    @Test fun rechecksOldVersionRecordWhenAnExistingPreviewIsInstalled() {
        val installed = store.install(store.stage(script("1.0.0")))
        val preview = store.stage(script("2.0.0"))
        val index = File(context.filesDir, "capability-packages/index.json")
        val before = index.readText()
        val marker = File(context.cacheDir, "package-imports/${preview.token}/content/.nexus-package-version.json")
        marker.writeText("{}")

        val failure = assertThrows(IllegalArgumentException::class.java) { store.install(preview) }
        assertTrue(failure.message.orEmpty().contains("不支持旧版插件版本记录"))
        assertEquals(before, index.readText())
        assertEquals(listOf(installed), store.list())
        assertEquals("{}", marker.readText())
    }

    @Test fun storedPackageCallbacksAndVersionRecordMigrateAtomicallyToNexoNames() {
        val installed = store.install(store.stage(script("1.0.0")))
        val declarations = JSONArray().put(JSONObject()
            .put("kind", "NavigationEntry")
            .put("id", "open-fixture")
            .put("title", "Open fixture")
            .put("action", JSONObject().put("nexo_callback", "NavigationEntry/open-fixture/action")))
        val oldDeclarations = JSONArray(declarations.toString().replace("nexo_callback", "nexus_callback"))
        val index = File(context.filesDir, "capability-packages/index.json")
        index.writeText(JSONArray().put(CapabilityPackageStore.encode(installed.copy(registrations = oldDeclarations.toString()))).toString())
        val version = File(context.filesDir, "capability-packages/versions/${installed.id}/${installed.digest}/.nexo-package-version.json")
        val legacyVersion = File(version.parentFile, ".nexus-package-version.json")
        val marker = JSONObject(version.readText()).put("registrations", oldDeclarations)
        legacyVersion.writeText(marker.toString())
        version.delete()

        val migrated = store.list().single()
        val registration = JSONArray(migrated.registrations).getJSONObject(0).getJSONObject("action")
        assertEquals("NavigationEntry/open-fixture/action", registration.getString("nexo_callback"))
        assertFalse(registration.has("nexus_callback"))
        assertTrue(version.isFile)
        assertFalse(legacyVersion.exists())
        val migratedMarker = JSONObject(version.readText()).getJSONArray("registrations").getJSONObject(0)
            .getJSONObject("action")
        assertEquals("NavigationEntry/open-fixture/action", migratedMarker.getString("nexo_callback"))
        assertFalse(migratedMarker.has("nexus_callback"))
    }

    @Test fun existingVersionRecordWithEquivalentLegacyCallbacksIsRewrittenBeforeOldMarkerIsRemoved() {
        val installed = store.install(store.stage(script("1.0.0")))
        val version = File(context.filesDir, "capability-packages/versions/${installed.id}/${installed.digest}/.nexo-package-version.json")
        val legacyVersion = File(version.parentFile, ".nexus-package-version.json")
        val legacyRegistrations = JSONArray().put(JSONObject()
            .put("kind", "NavigationEntry")
            .put("id", "fixture")
            .put("action", JSONObject().put("nexus_callback", "NavigationEntry/fixture/action")))
        val before = JSONObject(version.readText()).put("registrations", legacyRegistrations).toString()
        version.writeText(before)
        legacyVersion.writeText(before)

        assertEquals(installed.id, store.list().single().id)

        val action = JSONObject(version.readText()).getJSONArray("registrations").getJSONObject(0).getJSONObject("action")
        assertEquals("NavigationEntry/fixture/action", action.getString("nexo_callback"))
        assertFalse(action.has("nexus_callback"))
        assertFalse(legacyVersion.exists())
    }

    @Test fun conflictingStoredPackageCallbackKeysArePreservedAndRejected() {
        val installed = store.install(store.stage(script("1.0.0")))
        val declarations = JSONArray().put(JSONObject()
            .put("kind", "NavigationEntry")
            .put("id", "open-fixture")
            .put("title", "Open fixture")
            .put("action", JSONObject().put("nexo_callback", "NavigationEntry/open-fixture/action")))
        val conflict = JSONArray(declarations.toString())
        conflict.getJSONObject(0).getJSONObject("action").put("nexus_callback", "NavigationEntry/other/action")
        val index = File(context.filesDir, "capability-packages/index.json")
        val original = JSONArray().put(CapabilityPackageStore.encode(installed.copy(registrations = conflict.toString()))).toString()
        index.writeText(original)

        val failure = assertThrows(IllegalArgumentException::class.java) { store.list() }
        assertEquals("PACKAGE_LEGACY_CALLBACK_CONFLICT", failure.message)
        assertEquals(original, index.readText())
    }

    @Test fun olderMetadataOnlyPackageDoesNotBlockOtherInstalledConversationActions() {
        val archive = File.createTempFile("legacy-neighbor-", ".toolpkg", context.cacheDir)
        ZipOutputStream(archive.outputStream()).use { zip ->
            mapOf("manifest.json" to """{"toolpkg_id":"fixture.menu","main":"main.js"}""",
                "main.js" to "exports.registerToolPkg=()=>true;").forEach { (name, body) ->
                zip.putNextEntry(ZipEntry(name)); zip.write(body.toByteArray()); zip.closeEntry()
            }
        }
        val active = store.install(store.stage(Uri.fromFile(archive)))
        val actions = JSONArray().put(JSONObject().put("kind", "ChatMessageMenuItem").put("id", "reply")
            .put("senders", JSONArray().put("assistant"))
            .put("function", JSONObject().put("nexo_callback", "ChatMessageMenuItem/reply/function")))
        store.saveRegistration(active, actions)
        store.configure(active.id, enabled = true)
        val index = File(context.filesDir, "capability-packages/index.json")
        val old = JSONObject().put("id", "legacy.metadata").put("title", "Old package")
            .put("digest", "a".repeat(64)).put("kind", "plugin").put("enabled", true)
        val snapshot = JSONArray(index.readText())
        val fixture = JSONArray().put(old).put(snapshot.getJSONObject(0)).toString()
        index.writeText(fixture)

        val records = store.list()
        assertEquals(listOf("legacy.metadata", active.id), records.map { it.id })
        assertTrue(records.first().enabled)
        assertTrue(records.first().tools.isEmpty())
        assertEquals(listOf(active.id), store.conversationActions("ChatMessageMenuItem").map { it.first.id })
        assertTrue(store.conversationActions("ChatMessageMenuItem", sender = "user").isEmpty())
        assertTrue(store.hasConversationSurface())
        assertEquals(fixture, index.readText())

        store.configure(active.id, enabled = false)
        assertFalse(store.hasConversationSurface())
        assertTrue(store.list().first { it.id == "legacy.metadata" }.tools.isEmpty())
    }

    @Test fun malformedToolsAreNotTreatedAsAnEmptyLegacyPackageOrOverwritten() {
        val active = store.install(store.stage(script("1.0.0")))
        val index = File(context.filesDir, "capability-packages/index.json")
        val array = JSONArray(index.readText())
        array.getJSONObject(0).put("tools", "invalid")
        val fixture = array.toString()
        index.writeText(fixture)
        assertThrows(org.json.JSONException::class.java) { store.hasConversationSurface() }
        assertThrows(org.json.JSONException::class.java) { store.configure(active.id, enabled = false) }
        assertEquals(fixture, index.readText())
    }

    @Test fun allDistributedOperitScriptsCanBeReviewedAndInstalledWithoutExecutingOrGrantingTools() {
        val catalog = store.builtinNames()
        assertEquals(31, catalog.size)
        catalog.forEach { name ->
            val preview = store.stageBuiltin(name)
            val installed = store.install(preview)
            assertFalse(name, installed.enabled)
            assertTrue(installed.allowedTools.isEmpty())
            assertTrue(installed.digest.matches(Regex("[a-f0-9]{64}")))
        }
        assertEquals(31, store.list().size)
    }

    @Test fun updateKeepsPreviousVersionAndRollbackRequiresFreshEnableAndDeletionDoesNotRestoreIt() = runBlocking {
        val first = store.install(store.stage(script("1.0.0")))
        store.configure(first.id, enabled = true, allowedTools = setOf("read_file"))
        val second = store.install(store.stage(script("2.0.0")))
        assertFalse(second.enabled)
        assertTrue(second.allowedTools.isEmpty())
        assertEquals(first.digest, second.previous)
        store.rollback(second.id, second.digest)
        val rolledBack = store.list().single()
        assertEquals(first.digest, rolledBack.digest)
        assertFalse(rolledBack.enabled)
        store.delete(rolledBack.id, rolledBack.digest)
        assertTrue(store.list().isEmpty())
    }

    @Test fun previewCannotOverwriteAChangedVersionAndTraversalArchiveIsRejected() {
        val one = store.install(store.stage(script("1.0.0")))
        val two = store.stage(script("2.0.0"))
        val three = store.install(store.stage(script("3.0.0")))
        assertThrows(IllegalArgumentException::class.java) { store.install(two) }
        assertEquals(three.digest, store.list().single().digest)
        val archive = File.createTempFile("package-path-", ".zip", context.cacheDir)
        ZipOutputStream(archive.outputStream()).use { zip -> zip.putNextEntry(ZipEntry("../escape.js")); zip.write("bad".toByteArray()); zip.closeEntry() }
        assertThrows(IllegalArgumentException::class.java) { store.stage(Uri.fromFile(archive)) }
        assertFalse(File(context.cacheDir, "escape.js").exists())
        assertNotEquals(one.digest, three.digest)
    }

    @Test fun toolPkgArchiveKeepsRealScriptsAndResourcesAndIdentifiesUnadaptedRegistration() {
        val source = File(requireNotNull(script("1.0.0").path)).readText()
        val manifest = JSONObject().put("schema_version", 1).put("api_version", "1.0.0").put("toolpkg_id", "fixture.bundle")
            .put("main", "main.js").put("subpackages", JSONArray().put(JSONObject().put("id", "echo").put("entry", "packages/echo.js")))
        val archive = File.createTempFile("package-bundle-", ".toolpkg", context.cacheDir)
        ZipOutputStream(archive.outputStream()).use { zip ->
            mapOf("manifest.json" to manifest.toString(), "main.js" to "exports.registerToolPkg = () => true;",
                "packages/echo.js" to source, "resources/report.txt" to "resource-content").forEach { (path, text) ->
                zip.putNextEntry(ZipEntry(path)); zip.write(text.toByteArray()); zip.closeEntry()
            }
        }
        val preview = store.stage(Uri.fromFile(archive))
        assertEquals("sandbox", preview.content.kind)
        assertTrue(preview.content.issues.contains("MAIN_REGISTRATION_PENDING"))
        val installed = store.install(preview)
        store.configure(installed.id, enabled = true)
        val scripts = store.scripts(installed)
        assertTrue(scripts.has("main.js")); assertTrue(scripts.has("packages/echo.js"))
        assertFalse(scripts.has("resources/report.txt"))
        assertEquals("packages/echo.js", installed.tools.single().entry)
        assertEquals("resource-content", File(context.filesDir, "capability-packages/versions/${installed.id}/${installed.digest}/resources/report.txt").readText())
        store.saveRegistration(installed, JSONArray().put(JSONObject().put("kind", "NavigationEntry").put("id", "open-report")
            .put("title", "查看报告").put("action", JSONObject().put("nexo_callback", "NavigationEntry/open-report/action"))))
        val registered = store.list().single()
        assertFalse(registered.issues.contains("MAIN_REGISTRATION_PENDING"))
        assertEquals("NavigationEntry/open-report/action", registered.tools.single { it.callbackKey != null }.callbackKey)
        assertEquals("main.js", registered.mainEntry)
        val originalTool = registered.tools.single { it.callbackKey == null }
        assertEquals("echo", originalTool.name)
    }

    @Test fun packageSettingsUseTheRealAuditedControlPlaneAndRevocationRemovesRunTools() = runBlocking {
        // Select the real local policy in the fixture; an uninitialized store correctly fails closed.
        io.github.mangi.nexo.data.datastore.SettingsDataStore.init(context)
        io.github.mangi.nexo.data.datastore.SettingsDataStore.setAgentPermissionMode(
            io.github.zhh_lgtm.nexo.approval.AgentPermissionMode.SMART_APPROVAL,
        )
        store.ensureBuiltinTime()
        val record = store.list().single()
        assertTrue("The fixture must exceed the diagnostic audit array limit", record.allowedTools.size > 20)
        val snapshot = PackageRunSnapshot.load(context)
        NexoRunHosts(InMemoryCapabilityDirectory(emptyList()), snapshot.bindings(context)).use { hosts ->
            val name = PackageRunSnapshot.toolName(record.id, record.tools.first())
            assertEquals(HostKind.PLUGIN, hosts.describe(name)!!.hostKind)
            assertEquals(EffectClass.READ, hosts.describe(name)!!.effectClass)
            assertTrue(hosts.isAvailable(name))
            val plane = NexoSettingsControlPlane.get(context)
            val changed = plane.applyJson("settings.packages.configure", JSONObject().put("package_id", record.id)
                .put("digest", record.digest).put("enabled", false).put("memory_mb", 32), SettingsActorKind.LOCAL_USER, "package-fixture")
            assertFalse(hosts.isAvailable(name))
            assertEquals(32, store.list().single().memoryMb)
            val auditId = changed.getString("auditId")
            val entry = plane.audit().single { it.optString("id") == auditId }
            assertTrue(entry.getBoolean("rollbackSafe"))
            assertEquals(record.allowedTools.size, entry.getJSONObject("before").getJSONArray("allowed_tools").length())
            plane.rollback(auditId, SettingsActorKind.LOCAL_USER)
            assertTrue(hosts.isAvailable(name))
            val restored = store.list().single()
            assertEquals(64, restored.memoryMb)
            assertEquals(record.allowedTools, restored.allowedTools)
        }
        store.delete(record.id, record.digest)
        store.ensureBuiltinTime()
        assertTrue(store.list().isEmpty())
    }

    private fun script(version: String): Uri {
        val metadata = JSONObject().put("name", "fixture").put("version", version).put("display_name", "Fixture")
            .put("tools", JSONArray().put(JSONObject().put("name", "echo").put("parameters", JSONArray()
                .put(JSONObject().put("name", "text").put("type", "string").put("required", true)))))
        val file = File.createTempFile("package-source-", ".js", context.cacheDir)
        file.writeText("/* METADATA\n$metadata\n*/\nexports.echo = async function(args) { return args.text; };\n")
        return Uri.fromFile(file)
    }
}
