package io.github.zhh_lgtm.nexo.ui.capabilities

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SkillMarketContentTest {
    @Test
    fun filtersTagsWithoutChangingSourceOrderAndOnlyChecksVersionsForMatchingEntries() {
        val entries = listOf(entry("first"), entry("other", source = "second"), entry("latest"), entry("last"))
        val checked = mutableListOf<String>()
        val state = projectSkillMarketResults(
            entries, SkillMarketFilters(sourceId = "catalog", tag = "wRiTiNg", versionState = SkillMarketVersionFilter.UPDATES),
            canReadInstalledSkills = true, searchedQuery = "report", sourceCount = 2, failedSourceCount = 0,
            isInstalled = { error("Update filtering already uses the host policy") },
            hasUpdate = { checked += it; it != "latest" },
        )

        assertEquals(listOf("first", "latest", "last"), checked)
        assertEquals(listOf("first", "last"), state.rows.map { it.value })
        assertEquals("“report”的搜索结果 · 2", state.heading)
        assertNull(state.empty)
    }

    @Test
    fun missingInstallDataIsDifferentFromEmptySourcesAndFilteredResults() {
        fun project(entries: List<SkillMarketEntry<String>>, filter: SkillMarketVersionFilter,
            readable: Boolean, sources: Int, failed: Int) = projectSkillMarketResults(
            entries, SkillMarketFilters(versionState = filter), readable, "", sources, failed,
            isInstalled = { true }, hasUpdate = { false },
        )
        assertEquals("无法核对已安装 Skill", project(listOf(entry("known")), SkillMarketVersionFilter.NOT_INSTALLED, false, 2, 0).empty?.title)
        assertEquals("当前筛选没有结果", project(listOf(entry("known")), SkillMarketVersionFilter.NOT_INSTALLED, true, 2, 0).empty?.title)
        assertEquals("已响应的来源中没有结果", project(emptyList(), SkillMarketVersionFilter.ALL, true, 2, 1).empty?.title)
        assertEquals("未能从来源读取 Skill", project(emptyList(), SkillMarketVersionFilter.ALL, true, 2, 2).empty?.title)
    }

    @Test
    fun hundredRowLimitDoesNotTruncateTheResultCountOrChangeTheDisplayedOrder() {
        val entries = (1..101).map { entry(it.toString()) }
        val result = projectSkillMarketResults(entries, SkillMarketFilters(), true, "", 1, 0, { false }, { false })

        assertEquals("全部来源结果 · 101", result.heading)
        assertEquals(entries.take(100), result.rows)
        assertTrue(result.limited)
        assertFalse(projectSkillMarketResults(entries.take(100), SkillMarketFilters(), true, "", 1, 0, { false }, { false }).limited)
    }

    private fun entry(id: String, source: String = "catalog") = SkillMarketEntry(id, "key-$id", source, "curated", listOf("Writing"))
}
