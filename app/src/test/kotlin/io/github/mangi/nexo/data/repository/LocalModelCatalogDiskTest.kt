package io.github.mangi.nexo.data.repository

import kotlinx.serialization.json.Json
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class LocalModelCatalogDiskTest {
    @get:Rule val temp = TemporaryFolder()
    private val codec = Json { encodeDefaults = true }

    @Test fun missingIndexIsEmptyAndRoundTripsAcrossReplacements() {
        val index = temp.root.resolve("index.json")
        val disk = LocalModelCatalogDisk(index, codec)
        assertEquals(LocalModelCatalog(), disk.read())
        assertFalse(index.exists())
        disk.exclusiveWrite { disk.write(LocalModelCatalog(version = 1)) }
        disk.exclusiveWrite { disk.write(disk.read().copy(version = 2)) }
        assertEquals(LocalModelCatalog(version = 2), disk.read())
        assertFalse(temp.root.listFiles().orEmpty().any { it.name.endsWith(".new") })
    }

    @Test fun invalidBytesDoNotBecomeEmptyCatalogOrGetRewritten() {
        val index = temp.newFile("index.json")
        val bytes = "{\"models\":".encodeToByteArray()
        index.writeBytes(bytes)
        val disk = LocalModelCatalogDisk(index, codec)
        val failed = runCatching { disk.exclusiveWrite { disk.write(disk.read().copy(version = 2)) } }
        assertTrue(failed.exceptionOrNull() is LocalModelException)
        assertArrayEquals(bytes, index.readBytes())
    }

    @Test fun readAndAtomicReplaceFailuresLeaveTargetIntact() {
        val index = temp.newFolder("index.json")
        val original = index.resolve("original").apply { writeText("keep") }
        val disk = LocalModelCatalogDisk(index, codec)
        assertTrue(runCatching { disk.read() }.exceptionOrNull() is LocalModelException)
        assertTrue(runCatching { disk.exclusiveWrite { disk.write(LocalModelCatalog()) } }.exceptionOrNull() is LocalModelException)
        assertEquals("keep", original.readText())
        assertFalse(temp.root.listFiles().orEmpty().any { it.name.endsWith(".new") })
    }
}
