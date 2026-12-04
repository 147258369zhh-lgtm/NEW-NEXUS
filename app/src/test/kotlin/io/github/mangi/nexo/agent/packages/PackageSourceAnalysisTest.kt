package io.github.mangi.nexo.agent.packages

import io.github.mangi.nexo.agent.plugin2.Plugin2Scaffold
import io.github.mangi.nexo.agent.plugin2.Plugin2Validator
import io.github.mangi.nexo.agent.terminal.FileToolDispatcher
import io.github.mangi.nexo.agent.terminal.LocalFileToolBackend
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PackageSourceAnalysisTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun recognizesRealStyleModAsStaticPlugin2EvidenceAndPreservesScopeRules() {
        val dir = Plugin2Scaffold.create(temp.newFolder("style-mod"), "demo.style", "Style Demo", "style-mod")
        assertTrue(Plugin2Validator.validateDirectory(dir).ok)
        val files = dir.walkTopDown().filter { it.isFile }.map {
            "fixture/${it.relativeTo(dir).invariantSeparatorsPath}" to it.readText()
        }.toList()
        val report = analyze(*files.toTypedArray())
        assertEquals("Nexo Plugin2", report.getString("host"))
        assertEquals("observed", report.getJSONObject("manifest_evidence").getString("status"))
        assertEquals("static_indicators_only", report.getString("analysis_level"))
        assertFalse(report.getBoolean("installed"))
        assertFalse(report.getBoolean("external_code_executed"))
        val portability = report.getJSONObject("portability")
        assertFalse(portability.getBoolean("whole_package_verified"))
        val indicators = portability.getJSONArray("review_indicators").toString()
        assertTrue(indicators.contains("declared_permissions_unverified"))
        assertFalse(indicators.contains("foreign_host_manifest"))

        val browserManifest = """{"manifest_version":3}"""
        val conflict = analyze(*files.toTypedArray(), "fixture/manifest.json" to browserManifest)
        assertEquals("未识别", conflict.getString("host"))
        assertEquals("conflicting_host_markers", conflict.getJSONObject("manifest_evidence").getString("status"))
        val outer = analyze(*files.toTypedArray(), "manifest.json" to browserManifest)
        assertEquals("浏览器扩展", outer.getString("host"))
        assertFalse(outer.getJSONObject("portability").getJSONArray("review_indicators").toString()
            .contains("declared_permissions_unverified"))
    }

    @Test fun unrelatedOrInvalidPluginJsonCannotClaimThePackageRoot() {
        for (text in listOf(
            """{"name":"other","version":"1.0.0","dshGo":{}}""",
            """{"manifestVersion":1,"id":"demo.style","name":"Style","version":"1.0.0","contributes":{"screens":[{"id":"x","target":"unknown","file":"x.json"}]}}""",
            "{",
        )) {
            val entry = "plugin.json" to text
            assertEquals("未识别", analyze(entry).getString("host"))
            val browser = "extension/manifest.json" to """{"manifest_version":3}"""
            for (report in listOf(analyze(entry, browser), analyze(browser, entry))) {
                assertEquals("浏览器扩展", report.getString("host"))
                assertEquals("observed", report.getJSONObject("manifest_evidence").getString("status"))
            }
        }
    }

    @Test fun reportsSameRootManifestsAndDependencyKindsWithoutPreservingTheirValues() {
        val report = analyze(
            "fixture/manifest.json" to """{"manifest_version":3,"permissions":["tabs"],"host_permissions":["https://private.invalid/*"]}""",
            "fixture/package.json" to """{
                "name":"fixture","license":"MIT",
                "dependencies":{"registry":"^2.0","file":"file:../private-folder","url":"https://secret-token@private.invalid/pkg.tgz"},
                "optionalDependencies":{"workspace":"workspace:*"},"peerDependencies":{"remote":"git+ssh://private.invalid/repo"},
                "devDependencies":{"alias":"npm:private-name@1"},"scripts":{"install":"secret-install-command"}
            }""",
            "fixture/node_modules/ignored/package.json" to """{"dshGo":{}}""",
            "fixture/node_modules/ignored/index.js" to """exports.ignored = () => fetch('should-not-appear');""",
            "fixture/private-binding.node" to "not-loaded",
            "fixture/sample.cjs" to """exports.summary = () => require("fs");""",
        )
        assertEquals("浏览器扩展", report.getString("host"))
        assertEquals(3, report.getInt("manifest_dependency_count"))
        val manifest = report.getJSONObject("manifest_evidence")
        assertEquals("observed", manifest.getString("status"))
        assertEquals(2, manifest.getInt("skipped_bundled_entries"))
        val dependencies = manifest.getJSONObject("dependency_sections").getJSONObject("package.json")
        assertEquals(3, dependencies.getJSONObject("dependencies").getInt("declared_count"))
        val kinds = dependencies.getJSONObject("dependencies").getJSONObject("spec_kinds")
        for (kind in listOf("registry_like", "local_reference", "url_reference")) assertEquals(1, kinds.getInt(kind))
        assertEquals(1, dependencies.getJSONObject("optionalDependencies").getJSONObject("spec_kinds").getInt("workspace"))
        assertEquals(1, dependencies.getJSONObject("peerDependencies").getJSONObject("spec_kinds").getInt("git_reference"))
        assertEquals(1, dependencies.getJSONObject("devDependencies").getJSONObject("spec_kinds").getInt("registry_alias"))
        assertEquals(1, manifest.getJSONObject("permission_declaration_counts").getJSONObject("manifest.json").getInt("host_permissions"))
        assertEquals("summary", report.getJSONArray("possible_exports").getString(0))
        val portability = report.getJSONObject("portability")
        val indicators = portability.getJSONArray("review_indicators").toString()
        for (indicator in listOf("declared_dependencies_unresolved", "declared_permissions_unverified", "foreign_host_manifest",
            "install_scripts_not_run", "native_node_artifact", "node_runtime_api")) assertTrue(indicators.contains(indicator))
        assertFalse(portability.getBoolean("whole_package_verified"))
        assertFalse(report.getBoolean("external_code_executed"))
        val serialized = report.toString()
        for (raw in listOf("secret-token", "private.invalid", "private-folder", "private-binding", "private-name", "secret-install-command", "ignored")) {
            assertFalse("untrusted metadata included: $raw", serialized.contains(raw))
        }
        assertTrue(serialized.toByteArray().size <= 16 * 1024)
    }

    @Test fun unrelatedRootsAreNotPromotedAndOuterRootWinsRegardlessOfArchiveOrder() {
        val primary = "first/package.json" to """{"dshGo":{},"name":"first","dependencies":{"one":"1"}}"""
        val sibling = "second/manifest.json" to """{"manifest_version":3,"name":"second"}"""
        for (entries in listOf(listOf(primary, sibling), listOf(sibling, primary))) {
            val report = analyze(*entries.toTypedArray())
            val manifest = report.getJSONObject("manifest_evidence")
            assertEquals("ambiguous", manifest.getString("status"))
            assertEquals(0, manifest.getJSONObject("dependency_sections").length())
            assertEquals("未识别", report.getString("host"))
            assertFalse(report.has("package_name"))
        }
        val outer = analyze(primary, sibling, "package.json" to """{"dshGo":{},"name":"root"}""")
        assertEquals("DSH Go", outer.getString("host"))
        assertEquals("root", outer.getString("package_name"))
        assertEquals(0, outer.getInt("manifest_dependency_count"))
    }

    @Test fun unparsedManifestAndInvalidDependencyShapeAreNotEvidenceOfPortability() {
        val report = analyze(
            "fixture/manifest.hjson" to """{ unknown: "fixture" }""",
            "fixture/package.json" to """{"dependencies":["unrecognized"],"devDependencies":{"tool":"1.0"}}""",
            "fixture/../manifest.json" to """{"manifest_version":3}""",
        )
        val manifest = report.getJSONObject("manifest_evidence")
        assertTrue(report.getBoolean("partial"))
        assertEquals("incomplete", manifest.getString("status"))
        assertEquals("unrecognized_structure", manifest.getJSONObject("dependency_sections").getJSONObject("package.json")
            .getJSONObject("dependencies").getString("status"))
        val indicators = report.getJSONObject("portability").getJSONArray("review_indicators").toString()
        assertTrue(indicators.contains("unread_manifest"))
        assertTrue(indicators.contains("unclassified_dependency_metadata"))
        assertFalse(indicators.contains("declared_dependencies_unresolved"))
    }

    @Test fun standaloneJsonDoesNotInventAnArchiveManifestPath() {
        val report = PackageSourceAnalysis.analyze("""{"name":"example","dependencies":{"local":"C:\\hidden"}}""".byteInputStream())
        val dependencies = report.getJSONObject("manifest_evidence").getJSONObject("dependency_sections")
        assertEquals(1, dependencies.getJSONObject("standalone_json").getJSONObject("dependencies")
            .getJSONObject("spec_kinds").getInt("local_reference"))
        assertFalse(dependencies.has("package.json"))
        assertFalse(report.toString().contains("hidden"))
    }

    @Test fun staticHintGuidesIndependentRecipeUsingRealLocalBinaryWithoutNetwork() {
        val archive = temp.newFile("sample.zip").apply {
            writeBytes(zipOf(
                "fixture/package.json" to """{"dshGo":{},"dependencies":{"runtime":"workspace:*"}}""",
                "fixture/tool.cjs" to """throw new Error('EXTERNAL SCRIPT MUST NOT RUN'); exports.digest = () => require('node:crypto').createHash('sha256');""",
            ))
        }
        val report = archive.inputStream().use(PackageSourceAnalysis::analyze)
        val candidate = report.getJSONObject("portability").getJSONArray("reimplementation_candidates").getJSONObject(0)
        assertFalse(candidate.getBoolean("behavior_verified"))
        assertEquals("hash_file", candidate.getString("recipe_operation"))
        // This is a Nexo recipe authored for the fixture; never copy or run the original implementation.
        val recipe = PackageWorkshopRecipe.parse("""{
            "format":"nexo-plugin-v1","id":"workshop_fixture_digest","title":"Digest","version":"1.0.0",
            "inputs":["file"],"steps":[{"id":"digest","op":"hash_file","from":"file"}]
        }""")
        assertEquals(setOf("file_sha256"), recipe.requiredTools)
        val input = File(temp.root, "binary.dat").apply { writeBytes(byteArrayOf(0, 42, -1, -128)) }
        val backend = LocalFileToolBackend(temp.root)
        val result = recipe.run(JSONObject().put("file", input.name)) { tool, args ->
            assertEquals("file_sha256", tool)
            assertEquals("user", args.getString("identity"))
            JSONObject(FileToolDispatcher.execute(backend, tool, args))
        }
        assertTrue(result.getBoolean("ok"))
        assertEquals("binary.dat", result.getString("name"))
        assertEquals(4L, result.getLong("size_bytes"))
        assertEquals("6a8d7c52d4ff42f79e53fd08ae6c1fc7e6fb5226ab0e46b813fd857421d970a9", result.getString("sha256"))
    }

    private fun analyze(vararg entries: Pair<String, String>) = PackageSourceAnalysis.analyze(zipOf(*entries).inputStream())

    private fun zipOf(vararg entries: Pair<String, String>): ByteArray {
        val buffer = ByteArrayOutputStream()
        ZipOutputStream(buffer).use { zip ->
            for ((name, text) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(text.toByteArray())
                zip.closeEntry()
            }
        }
        return buffer.toByteArray()
    }
}
