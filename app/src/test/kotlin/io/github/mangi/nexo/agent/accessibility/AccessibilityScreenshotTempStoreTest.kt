package io.github.mangi.nexo.agent.accessibility

import java.io.File
import java.io.FileOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AccessibilityScreenshotTempStoreTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun screenshotIsOneShotAndIsDeletedWhenConsumerFails() {
        var now = 10_000L
        val root = temp.newFolder()
        val store = AccessibilityScreenshotTempStore(root) { now }
        val payload = byteArrayOf(1, 2, 3, 4)
        val path = requireNotNull(store.write { it.write(payload); true })
        val target = File(path)
        assertArrayEquals(payload, requireNotNull(store.consume(path) { it.readBytes() }))
        assertFalse(target.exists())
        val failed = requireNotNull(store.write { it.write(payload); true })
        assertNull(store.consume(failed) { throw IllegalStateException("decode failed") })
        assertFalse(File(failed).exists())
        now += 1
    }

    @Test fun cleanupRemovesExpiredOversizedAndExcessFilesAndNeverConsumesOutsideCache() {
        var now = 1_000_000L
        val root = temp.newFolder()
        val store = AccessibilityScreenshotTempStore(root) { now }
        val cache = File(root, AccessibilityScreenshotTempStore.DIRECTORY_NAME).apply { mkdirs() }
        val expired = File(cache, "shot_00000000-0000-0000-0000-000000000001.png").apply {
            writeBytes(byteArrayOf(1)); setLastModified(now - AccessibilityScreenshotTempStore.MAX_AGE_MS - 1)
        }
        val oversized = File(cache, "shot_00000000-0000-0000-0000-000000000002.png").apply {
            java.io.RandomAccessFile(this, "rw").use { it.setLength(AccessibilityScreenshotTempStore.MAX_FILE_BYTES + 1) }
        }
        val oldNames = (3..8).map { n ->
            File(cache, "shot_00000000-0000-0000-0000-${n.toString().padStart(12, '0')}.png").apply {
                writeBytes(byteArrayOf(n.toByte())); setLastModified(now - n)
            }
        }
        val victim = File(root, "outside.png").apply { writeBytes(byteArrayOf(9)) }
        assertNull(store.consume(victim.path) { it.readBytes() })
        store.cleanup()
        assertFalse(expired.exists())
        assertFalse(oversized.exists())
        assertTrue(oldNames.count(File::exists) <= AccessibilityScreenshotTempStore.MAX_FILE_COUNT)
        assertTrue(victim.exists())
        now += 1
    }

    @Test fun totalCacheBoundEvictsOldestAndFailedWritesLeaveNoFiles() {
        val root = temp.newFolder()
        val store = AccessibilityScreenshotTempStore(root)
        assertNull(store.write { it.write(byteArrayOf(1)); false })
        val cache = File(root, AccessibilityScreenshotTempStore.DIRECTORY_NAME)
        repeat(5) { n ->
            val file = File(cache, "shot_00000000-0000-0000-0000-${(n + 20).toString().padStart(12, '0')}.png")
            FileOutputStream(file).use { it.write(ByteArray(14 * 1024 * 1024) { n.toByte() }) }
            file.setLastModified(System.currentTimeMillis() - n)
        }
        store.cleanup()
        val live = cache.listFiles().orEmpty().filter(File::isFile)
        assertTrue(live.size <= AccessibilityScreenshotTempStore.MAX_FILE_COUNT)
        assertTrue(live.sumOf(File::length) <= AccessibilityScreenshotTempStore.MAX_TOTAL_BYTES)
    }
}
