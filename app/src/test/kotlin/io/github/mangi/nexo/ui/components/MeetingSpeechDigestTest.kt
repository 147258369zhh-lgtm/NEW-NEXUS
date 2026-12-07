package io.github.mangi.nexo.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MeetingSpeechDigestTest {

    @Test
    fun shortRepliesAreNeverCompacted() {
        assertNull(MeetingSpeechDigestExtractor.extract(""))
        assertNull(MeetingSpeechDigestExtractor.extract("同意方案 A，直接推进。"))
        assertNull(MeetingSpeechDigestExtractor.extract("Looks good to me. Let's ship the patch after unit tests pass."))
    }

    @Test
    fun stripsMarkdownIntoCrispThesisAndAtMostTwoTakeaways() {
        val markdown = """
            ## **核心架构建议**
            我们建议将 [NexoThemeTokens](https://example.com) 收口到 `:ui-foundation` 作为全端唯一视觉真源。

            - **消除双描边**：统一 0.5dp 发丝线与同心圆角，解决卡片发灰发粗问题。
            - **零闪烁注入**：WebView 在首次渲染前直接注入液态玻璃样式，切换无需重载。
            - **小屏可读性**：长发言默认折叠为要点卡片，点击即可展开完整 Markdown。
        """.trimIndent()

        val digest = MeetingSpeechDigestExtractor.extract(markdown)
        assertNotNull(digest)
        val result = requireNotNull(digest)
        assertFalse(result.hasCodeBlock)
        assertFalse(result.thesis.contains("**"))
        assertFalse(result.thesis.contains("##"))
        assertFalse(result.thesis.contains("https://"))
        assertTrue(result.thesis.length <= 88)
        assertEquals(2, result.takeaways.size)
        assertTrue(result.takeaways.all { it.length <= 82 && !it.contains("**") })
        assertTrue(result.paragraphCount >= 2)
    }

    @Test
    fun detectsCodeBlocksAndSupportsCjkAndEnglishSentenceSplitting() {
        val mixed = """
            First, migrate token resolution before changing any WebView client. Second, keep classic canvas unchanged for existing transition tests!

            ```kotlin
            val tokens = resolveNexoThemeTokens(AppearanceSkin.LIQUID_GLASS, isDark = true)
            ```

            最后补充小屏会议室折叠卡片；所有单测都应保持纯 JVM 可快速执行。
        """.trimIndent()

        val digest = MeetingSpeechDigestExtractor.extract(mixed)
        assertNotNull(digest)
        val result = requireNotNull(digest)
        assertTrue(result.hasCodeBlock)
        assertFalse(result.thesis.contains("```"))
        assertTrue(result.thesis.contains("First, migrate token resolution"))
        assertTrue(result.takeaways.isNotEmpty())
        assertTrue(result.takeaways.none { it.contains("resolveNexoThemeTokens") })
    }

    @Test
    fun extractBulletsHonorsLimitAndLengthCaps() {
        val summary = """
            - 第一点：统一经典与液态玻璃双主题 Token。
            - 第二点：消除插件 WebView 切换主题时的白屏与 FOUC 闪烁。
            - 第三点：会议室长回复小屏默认折叠展示论点与关键结论。
            - 第四点：保持现有整体导航与共享底部输入栏协议不变。
        """.trimIndent()

        val bullets = MeetingSpeechDigestExtractor.extractBullets(summary, maxBullets = 3, maxChars = 40)
        assertEquals(3, bullets.size)
        assertTrue(bullets.all { it.length <= 40 })
    }
}
