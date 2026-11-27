package io.github.mangi.nexo.ui.screens.skills

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SkillMarkdownTranslationTest {
    @Test fun `only prose is sent to the translator`() = runBlocking {
        val source = listOf(
            "---", "name: My Skill", "description: Do not translate metadata", "---", "# Quick start",
            "- Review the current options.  ", "See [the guide](https://example.com/docs).",
            "Use `--dry-run` before saving.", "    indented code here", "```sh", "echo Run this step", "```",
            "~~~sh", "shell prose example", "~~~", "curl example.com", "version: major version", "保持中文原文。",
            "- ```text", "  Example from code", "  ```", "> Quoted example", "",
        ).joinToString("\n")
        val calls = mutableListOf<String>()
        val result = SkillMarkdownTranslation.project(source) { calls.add(it); "译文" }
        assertEquals(listOf("Quick start", "Review the current options."), calls)
        assertEquals(source.replace("Quick start", "译文").replace("Review the current options.", "译文"), result)
    }

    @Test fun `configured model receives one deduplicated prose-only batch`() = runBlocking {
        val source = "# Quick start\r\n- Review the current options.\r\nQuick start\r\nUse `--dry-run` before saving.\r\n"
        val result = SkillMarkdownTranslation.projectWithModel(source) { input ->
            assertEquals("[\"Quick start\",\"Review the current options.\"]", input)
            "[\"快速开始\",\"检查当前选项。\"]"
        }
        assertEquals(source.replace("Quick start", "快速开始").replace("Review the current options.", "检查当前选项。"), result)
    }

    @Test fun `configured model rejects incomplete or structural replacements`() = runBlocking {
        val source = "# Quick start\nFollow these steps."
        for (response in listOf("[\"快速开始\"]", "[\"快速开始\",12]",
            "[\"快速开始\",\"- 新增列表\"]", "[\"快速开始\",\"[链接](https://example.com)\"]",
            "[\"快速开始\",\"说明\\n第二行\"]")) {
            assertNull(SkillMarkdownTranslation.projectWithModel(source) { response })
        }
    }

    @Test fun `unsafe multiline translation falls back to the exact source`() = runBlocking {
        val source = "# Quick start\r\nSome useful advice.\r\n"
        assertEquals(source, SkillMarkdownTranslation.project(source) { "第一行\n第二行" })
    }
}
