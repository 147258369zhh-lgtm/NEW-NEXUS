package io.github.mangi.nexo.agent.plugin2

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeNoException
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.nio.file.Files

class Plugin2CoreTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun manifestParserHandlesFullDeclaration() {
        val raw = """
            {
              "manifestVersion": 1,
              "id": "demo.studio",
              "name": { "zh-CN": "示例工坊", "en": "Demo Studio" },
              "version": "1.2.3",
              "description": "完整扩展包",
              "engines": { "pluginApi": "^1.0.0" },
              "runtime": { "type": "quickjs", "entry": "dist/main.js", "resident": false },
              "contributes": {
                "tools": [
                  {
                    "id": "run_task",
                    "title": "运行",
                    "description": "执行任务",
                    "inputSchema": "schemas/task.json",
                    "handler": "tools.run"
                  }
                ],
                "commands": [
                  { "id": "go", "name": "go", "title": "Go", "prompt": "run task" }
                ],
                "preferences": [
                  { "key": "endpoint", "type": "string", "title": "Endpoint", "default": "https://example.com" }
                ],
                "uiEntries": [
                  { "id": "composer", "title": "工坊", "slot": "chat.composer.bar", "page": "pages/index.html" }
                ],
                "screens": [
                  { "id": "chat_mod", "title": "接管", "target": "chat", "file": "ui/chat.json" }
                ],
                "styleTokens": {
                  "chatInputRadius": 22,
                  "bubbleRadius": 18,
                  "bubbleUserColor": "#1E293B"
                }
              }
            }
        """.trimIndent()

        val m = Plugin2ManifestParser.parse(raw)
        assertEquals("demo.studio", m.id)
        assertEquals("示例工坊", m.name.resolve("zh-CN"))
        assertEquals("Demo Studio", m.name.resolve("en"))
        assertEquals("quickjs", m.runtime?.type)
        assertEquals(1, m.contributes.tools.size)
        assertEquals(1, m.contributes.commands.size)
        assertEquals(22f, m.contributes.styleTokens?.chatInputRadius)
        assertEquals("#1E293B", m.contributes.styleTokens?.bubbleUserColor)
    }

    @Test(expected = IllegalArgumentException::class)
    fun manifestParserRejectsUnknownSlot() {
        val raw = """
            {
              "manifestVersion": 1,
              "id": "demo.bad_slot",
              "name": "Bad",
              "version": "1.0.0",
              "contributes": {
                "uiEntries": [
                  { "id": "x", "title": "X", "slot": "invalid.slot", "page": "pages/a.html" }
                ]
              }
            }
        """.trimIndent()
        Plugin2ManifestParser.parse(raw)
    }

    @Test
    fun mergeStyleTokensPicksFirstDefinedPerField() {
        val merged = mergePlugin2StyleTokens(
            listOf(
                Plugin2StyleTokens(chatInputRadius = 24f),
                Plugin2StyleTokens(chatInputRadius = 10f, bubbleRadius = 14f, bubbleUserColor = "primary"),
            ),
        )
        assertNotNull(merged)
        assertEquals(24f, merged!!.chatInputRadius)
        assertEquals(14f, merged.bubbleRadius)
        assertEquals("primary", merged.bubbleUserColor)
        assertNull(mergePlugin2StyleTokens(emptyList()))
    }

    @Test
    fun scaffoldTemplatesPassValidatorCleanly() {
        for (tpl in listOf("ui-app", "style-mod", "provider-gateway", "hybrid")) {
            val dir = tempFolder.newFolder("tpl_$tpl")
            Plugin2Scaffold.create(dir, "dev.$tpl".replace('-', '_'), "测试 $tpl", tpl)
            val report = Plugin2Validator.validateDirectory(dir)
            assertTrue("Template $tpl should validate: ${report.errors}", report.ok)
        }
    }

    @Test
    fun validatorFlagsRelativeBridgePathAndMissingFiles() {
        val dir = tempFolder.newFolder("bad_html")
        Plugin2Scaffold.create(dir, "dev.badhtml", "坏脚本路径", "ui-app")
        val page = File(dir, "pages/index.html")
        page.writeText(page.readText().replace("/__nexo/nexo.js", "./nexo.js"))
        val report = Plugin2Validator.validateDirectory(dir)
        assertTrue(report.ok) // warning, not fatal error
        assertFalse(report.warnings.isEmpty())
    }

    @Test
    fun validatorRejectsLinkedPackageEntries() {
        val dir = tempFolder.newFolder()
        writeManifest(dir, """{"configPage":"index.html"}""")
        File(dir, "index.html").writeText("<title>Fixture</title>")
        assertTrue(Plugin2Validator.validateDirectory(dir).ok)
        val link = File(dir, "linked.html").toPath()
        try {
            Files.createSymbolicLink(link, File(dir, "index.html").toPath())
        } catch (failure: IOException) {
            assumeNoException(failure)
        } catch (failure: UnsupportedOperationException) {
            assumeNoException(failure)
        }
        try {
            val result = Plugin2Validator.validateDirectory(dir)
            assertFalse(result.ok)
            assertTrue(result.errors.any { it.contains("linked.html") })
        } finally {
            Files.deleteIfExists(link)
        }
    }

    @Test
    fun screenWithoutExplicitIdReportsItsMissingFileAtTheIndexedField() {
        val dir = tempFolder.newFolder()
        val root = writeManifest(dir, """{"screens":[{"target":"settings","file":"pages/xxx.json"}]}""")
        val manifest = Plugin2ManifestParser.parse(root)
        assertEquals("settings", manifest.contributes.screens.single().id)
        val result = Plugin2Validator.validateDirectory(dir).toJson()
        assertFalse(result.getBoolean("ok"))
        assertEquals("PLUGIN2_VALIDATION_FAILED", result.getString("code"))
        assertEquals("screens[0].file 指向的文件不存在：pages/xxx.json", result.getJSONArray("errors").getString(0))
    }

    @Test
    fun semanticErrorsPreserveIdentityAndMalformedJsonHasItsOwnCode() {
        val dir = tempFolder.newFolder()
        writeManifest(dir, """{"styleTokens":{"chatInputRadius":999,"extraToken":"primary"}}""")
        val result = Plugin2Validator.validateDirectory(dir).toJson()
        assertFalse(result.getBoolean("ok"))
        assertEquals("PLUGIN2_VALIDATION_FAILED", result.getString("code"))
        assertEquals("demo.validation", result.getString("plugin_id"))
        assertEquals("1.2.3", result.getString("version"))
        assertTrue(result.getJSONArray("errors").getString(0).contains("styleTokens.chatInputRadius"))
        assertTrue(result.getJSONArray("warnings").getString(0).contains("extraToken"))

        File(dir, "plugin.json").writeText("""{"id": "demo.validation",""")
        val broken = Plugin2Validator.validateDirectory(dir).toJson()
        assertEquals("PLUGIN2_MANIFEST_PARSE_FAILED", broken.getString("code"))
        assertTrue(broken.isNull("plugin_id"))
    }

    @Test
    fun inlineToolInputSchemaGetsAFieldSpecificPathError() {
        val dir = tempFolder.newFolder()
        writeManifest(dir, """{"tools":[{"id":"run","handler":"run","inputSchema":{"type":"object"}}]}""")
        val report = Plugin2Validator.validateDirectory(dir)
        assertFalse(report.ok)
        assertEquals("demo.validation", report.pluginId)
        assertEquals(
            "plugin.json 校验失败：tools[0].inputSchema 必须是包内相对路径字符串，例如 dist/schema.json",
            report.errors.single(),
        )
    }

    @Test
    fun validPackageReportsSdkAndDevFolderWarningsWithoutRejectingInstallation() {
        val devRoot = tempFolder.newFolder("dev")
        val dir = File(devRoot, "renamed").apply { mkdir() }
        writeManifest(dir, """{"configPage":"index.html","styleTokens":{"extraToken":"primary"}}""")
        File(dir, "index.html").writeText("""
            <link rel="stylesheet" href="./theme.css">
            <link rel="stylesheet" href="./ui.css?v=1">
            <script src="./nexo.js"></script>
            <script src="./nexo-ui.js"></script>
            <script src="/__nexo/nexo.js"></script>
            <script src="https://example.invalid/nexo-ui.js"></script>
        """.trimIndent())

        val report = Plugin2Validator.validateDirectory(dir, devRoot)
        assertTrue(report.errors.toString(), report.ok)
        assertEquals(7, report.warnings.size)
        for (asset in listOf("nexo.js", "nexo-ui.js", "theme.css", "ui.css")) {
            assertTrue(report.warnings.any { it.endsWith("/__nexo/$asset") })
        }
        assertTrue(report.warnings.any { it.contains("example.invalid") && it.contains("network.allowedDomains") })
        assertTrue(report.warnings.any { it.contains("extraToken") })
        assertTrue(report.warnings.any { it.contains("renamed") && it.contains("demo.validation") })
        assertEquals(6, Plugin2Validator.validateDirectory(dir).warnings.size)
    }

    private fun writeManifest(dir: File, contributes: String): JSONObject {
        val root = JSONObject()
            .put("manifestVersion", 1)
            .put("id", "demo.validation")
            .put("name", "Validation")
            .put("version", "1.2.3")
            .put("contributes", JSONObject(contributes))
        File(dir, "plugin.json").writeText(root.toString())
        return root
    }
}
