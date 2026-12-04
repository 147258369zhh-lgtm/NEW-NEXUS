package io.github.mangi.nexo.ui.plugins

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MiniAppQuickLaunchGridTest {
    @Test
    fun orderMiniAppTilesPutsPinnedFirstThenOperationalThenAlphabetical() {
        val raw = listOf(
            MiniAppLauncherTile(id = "z-notes", name = "随手记", operational = true),
            MiniAppLauncherTile(id = "a-calc", name = "科学计算", operational = false),
            MiniAppLauncherTile(id = "b-board", name = "灵感白板", operational = true),
            MiniAppLauncherTile(id = "m-todo", name = "番茄钟", operational = true),
        )
        val ordered = orderMiniAppTiles(raw, pinnedIds = setOf("m-todo"))
        assertEquals(listOf("m-todo", "b-board", "z-notes", "a-calc"), ordered.map { it.id })
        assertTrue(ordered.first().pinned)
        assertFalse(ordered[1].pinned)
    }
}
