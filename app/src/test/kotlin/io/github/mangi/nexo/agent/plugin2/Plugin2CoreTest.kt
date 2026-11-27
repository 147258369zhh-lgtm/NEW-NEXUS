package io.github.mangi.nexo.agent.plugin2

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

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
}
