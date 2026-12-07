package io.github.mangi.nexo.ui.voice.assistant

import io.github.mangi.nexo.fork.tasks.ProactiveProposalCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NexoAssistantSuggestionsTest {

    @Test
    fun emptyContextFallsBackToConciseDefaultChips() {
        val chips = AssistantSuggestionResolver.resolve(AssistantSuggestionContext())
        assertEquals(3, chips.size)
        assertValidConciseChips(chips)
        assertEquals(listOf("总结屏幕", "解释页面", "提取文字"), chips.map { it.label })
    }

    @Test
    fun expressAndPendingProposalContextPrioritizesPickupCodeChip() {
        val chips = AssistantSuggestionResolver.resolve(
            AssistantSuggestionContext(
                packageName = "com.cainiao.wireless",
                screenText = "菜鸟驿站 取件码 3-2-1048 请及时取件",
                pendingProposalCategories = listOf(ProactiveProposalCategory.EXPRESS),
            ),
        )
        assertValidConciseChips(chips)
        assertEquals("提取取件码", chips.first().label)
    }

    @Test
    fun shoppingAndForeignArticleAndScreenshotContextsProduceDynamicChips() {
        val shopping = AssistantSuggestionResolver.resolve(
            AssistantSuggestionContext(
                packageName = "com.taobao.taobao",
                screenText = "商品详情 券后到手价 ¥199 加入购物车",
            ),
        )
        assertValidConciseChips(shopping)
        assertTrue("比价查券" in shopping.map { it.label })

        val foreignArticle = AssistantSuggestionResolver.resolve(
            AssistantSuggestionContext(
                packageName = "com.android.chrome",
                screenText = "Android Jetpack Compose introduces deterministic layout measurement and animation " +
                    "primitives that keep frame times predictable across high refresh displays and large lists. " +
                    "This long technical overview explains state hoisting and recomposition scopes in detail.",
            ),
        )
        assertValidConciseChips(foreignArticle)
        assertTrue("翻译当前页" in foreignArticle.map { it.label })
        assertTrue("总结长文" in foreignArticle.map { it.label })

        val meetingAndScreenshot = AssistantSuggestionResolver.resolve(
            AssistantSuggestionContext(
                screenText = "腾讯会议：明天上午10点产品评审日程",
                hasRecentScreenshot = true,
            ),
        )
        assertValidConciseChips(meetingAndScreenshot)
        assertTrue("提取文字" in meetingAndScreenshot.map { it.label })
        assertTrue("整理日程" in meetingAndScreenshot.map { it.label })
    }

    private fun assertValidConciseChips(chips: List<AssistantSuggestionChip>) {
        assertTrue("Expected at least 3 chips", chips.size >= 3)
        assertEquals("Chip labels must be unique", chips.size, chips.map { it.label }.distinct().size)
        chips.forEach { chip ->
            assertTrue("Chip label must not be blank", chip.label.isNotBlank())
            assertTrue(
                "Chip label '${chip.label}' exceeds ${AssistantSuggestionResolver.MAX_LABEL_LENGTH} chars",
                chip.label.length <= AssistantSuggestionResolver.MAX_LABEL_LENGTH,
            )
            assertTrue("Chip prompt must not be blank", chip.prompt.isNotBlank())
        }
    }
}
