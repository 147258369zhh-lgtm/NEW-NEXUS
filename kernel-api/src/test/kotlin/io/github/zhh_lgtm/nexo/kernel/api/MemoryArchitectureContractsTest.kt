package io.github.zhh_lgtm.nexo.kernel.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryArchitectureContractsTest {

    @Test
    fun threeLayerArchitectureEnumExposesWireAndAuthorities() {
        assertEquals(3, MemoryArchitectureLayer.entries.size)
        assertEquals(
            MemoryArchitectureLayer.PERSONA_RULES,
            MemoryArchitectureLayer.fromWire("persona_rules"),
        )
        assertEquals(
            MemoryArchitectureLayer.CORE_FACTS_GRAPH,
            MemoryArchitectureLayer.fromWire("CORE_FACTS_GRAPH"),
        )
        assertEquals(
            MemoryArchitectureLayer.EPISODIC_EXPERIENCE,
            MemoryArchitectureLayer.fromWire("episodic_experience"),
        )
        assertNull(MemoryArchitectureLayer.fromWire("unknown"))
        assertTrue(MemoryArchitectureLayer.PERSONA_RULES.storageAuthority.contains("PERSONA.md"))
    }

    @Test
    fun temporalKnowledgeEdgeTracksValidityWindowAndObservationTime() {
        val edge = TemporalKnowledgeEdge(
            id = "edge:1",
            sourceEntityId = "ent:nexo",
            targetEntityId = "ent:kotlin",
            relation = "使用",
            entryId = "mem:1",
            scope = "project:nexo",
            validFrom = 1_000L,
            validTo = null,
            observedAt = 1_050L,
            weight = 1.2,
        )
        assertFalse(edge.isClosed)
        assertFalse(edge.isActiveAt(999L))
        assertTrue(edge.isActiveAt(1_000L))
        assertTrue(edge.isActiveAt(5_000L))
        assertEquals(1_050L, edge.observedAt)

        val closed = edge.closeAt(3_000L)
        assertTrue(closed.isClosed)
        assertEquals(3_000L, closed.validTo)
        assertTrue(closed.isActiveAt(2_999L))
        assertFalse(closed.isActiveAt(3_000L))
        assertFalse(closed.isActiveAt(4_000L))

        // Closing again at a later timestamp keeps the earlier close time; closing before validFrom clamps.
        assertEquals(3_000L, closed.closeAt(9_000L).validTo)
        assertEquals(1_000L, edge.closeAt(500L).validTo)

        assertThrows(IllegalArgumentException::class.java) {
            edge.copy(sourceEntityId = "ent:same", targetEntityId = "ent:same")
        }
        assertThrows(IllegalArgumentException::class.java) {
            edge.copy(validFrom = 2_000L, validTo = 1_000L)
        }
    }

    @Test
    fun conflictResolutionCoversAllFourActions() {
        assertEquals(4, MemoryConflictResolution.entries.size)
        for (action in MemoryConflictResolution.entries) {
            assertEquals(action, MemoryConflictResolution.fromWire(action.wire))
            assertTrue(action.labelZh.isNotBlank())
        }
        assertNotNull(MemoryConflictResolution.fromWire("merge_edit"))
    }

    @Test
    fun breenoSyncPolicyDefaultsToThreeDaysAndClampsIntervals() {
        val defaults = BreenoSyncPolicy()
        assertEquals(3, defaults.intervalDays)
        assertEquals(BreenoSyncPolicy.DEFAULT_INTERVAL_DAYS, defaults.intervalDays)
        assertEquals(listOf(1, 3, 7, 14), BreenoSyncPolicy.ALLOWED_INTERVAL_DAYS)
        assertEquals(3L * 86_400_000L, defaults.intervalMillis)

        // Clamps non-standard values to nearest allowed interval
        assertEquals(1, BreenoSyncPolicy(intervalDays = 0).normalized().intervalDays)
        assertEquals(3, BreenoSyncPolicy(intervalDays = 4).normalized().intervalDays)
        assertEquals(7, BreenoSyncPolicy(intervalDays = 6).normalized().intervalDays)
        assertEquals(14, BreenoSyncPolicy(intervalDays = 30).normalized().intervalDays)

        val t0 = 1_700_000_000_000L
        assertTrue(defaults.isDue(lastSyncAtMs = 0L, nowMs = t0))
        assertFalse(defaults.isDue(lastSyncAtMs = t0, nowMs = t0 + 2L * 86_400_000L))
        assertTrue(defaults.isDue(lastSyncAtMs = t0, nowMs = t0 + 3L * 86_400_000L))
        assertFalse(defaults.copy(enabled = false).isDue(lastSyncAtMs = 0L, nowMs = t0))
    }

    @Test
    fun breenoSyncCursorAdvancesMonotonicallyWithTieBreak() {
        var cursor = BreenoSyncCursor()
        assertTrue(cursor.isInitial)

        cursor = cursor.advance(updatedTimeMs = 1_000L, memoryId = "m-001", addedCount = 2, syncedAtMs = 5_000L)
        assertFalse(cursor.isInitial)
        assertEquals(1_000L, cursor.lastUpdatedTimeMs)
        assertEquals("m-001", cursor.lastMemoryId)
        assertEquals(2L, cursor.totalSyncedCount)

        // Same timestamp, larger memory_id advances tie-breaker
        cursor = cursor.advance(updatedTimeMs = 1_000L, memoryId = "m-009", addedCount = 1, syncedAtMs = 6_000L)
        assertEquals("m-009", cursor.lastMemoryId)
        assertEquals(3L, cursor.totalSyncedCount)

        // Older timestamp does not regress cursor
        cursor = cursor.advance(updatedTimeMs = 900L, memoryId = "m-999", addedCount = 0, syncedAtMs = 7_000L)
        assertEquals(1_000L, cursor.lastUpdatedTimeMs)
        assertEquals("m-009", cursor.lastMemoryId)
        assertEquals(7_000L, cursor.lastSyncAtMs)
    }
}
