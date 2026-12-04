package io.github.zhh_lgtm.nexo.ui.providers

import org.junit.Assert.assertEquals
import org.junit.Test

class LocalModelCatalogContentTest {
    @Test
    fun textGroupsUseTierOrderWithoutLosingMultimodalRowsOrChangingPresetOrder() {
        val vision = candidate("vision", LocalCatalogTier.HIGH, LocalCatalogKind.VISION, input = setOf("text", "image"))
        val light = candidate("light", LocalCatalogTier.LIGHT)
        val large = candidate("large", LocalCatalogTier.LARGE)
        val medium = candidate("medium", LocalCatalogTier.HIGH)
        val keyword = candidate("keyword", LocalCatalogTier.LIGHT, LocalCatalogKind.ASR, setOf("audio"), setOf("keyword"))
        val speaker = candidate("speaker", LocalCatalogTier.LIGHT, LocalCatalogKind.ASR, setOf("audio"), setOf("speaker_embedding"))
        val rows = listOf(vision, light, large, medium, keyword, speaker)

        assertEquals(
            listOf(LocalCatalogTier.LIGHT to listOf("light"), LocalCatalogTier.HIGH to listOf("vision", "medium"),
                LocalCatalogTier.LARGE to listOf("large")),
            groupLocalCatalog(rows, LocalCatalogKind.TEXT).map { it.tier to it.rows.map(LocalCatalogCandidate::id) },
        )
        assertEquals(listOf(LocalCatalogGroup(null, listOf(vision))), groupLocalCatalog(rows, LocalCatalogKind.VISION))
        assertEquals(listOf(LocalCatalogGroup(null, listOf(keyword, speaker))), groupLocalCatalog(rows, LocalCatalogKind.ASR))
        assertEquals(emptyList<LocalCatalogGroup>(), groupLocalCatalog(rows, LocalCatalogKind.EMBEDDING))
    }

    @Test
    fun anotherDownloadDoesNotBlockStartingAnInstalledModel() {
        val available = candidate("available", LocalCatalogTier.LIGHT)
        val installed = candidate("installed", LocalCatalogTier.LIGHT).copy(installed = true)

        assertEquals(LocalCatalogRowState(LocalCatalogAction.Downloading, false), available.rowState(false, true, "available"))
        assertEquals(LocalCatalogRowState(LocalCatalogAction.Download, false), available.rowState(false, true, "other"))
        assertEquals(LocalCatalogRowState(LocalCatalogAction.Start, true), installed.rowState(false, true, "other"))
        assertEquals(LocalCatalogRowState(LocalCatalogAction.Start, false), installed.rowState(true, false, null))
        assertEquals(LocalCatalogRowState(LocalCatalogAction.Download, true), available.rowState(false, false, null))
    }

    private fun candidate(
        id: String,
        tier: LocalCatalogTier,
        kind: LocalCatalogKind = LocalCatalogKind.TEXT,
        input: Set<String> = setOf("text"),
        output: Set<String> = setOf("text"),
    ) = LocalCatalogCandidate(id, tier, kind, input, output, installed = false, recommendedForDevice = false,
        format = "GGUF", size = "1 GB")
}
