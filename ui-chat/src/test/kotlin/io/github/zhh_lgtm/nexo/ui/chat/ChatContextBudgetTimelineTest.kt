package io.github.zhh_lgtm.nexo.ui.chat

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ChatContextBudgetTimelineTest {
    @Test
    fun allocatesNonOverlappingSegmentsAndUpdatesBoundsSafely() {
        val seg1 = allocateCompactionSegment(emptyList(), historySize = 12)
        assertNotNull(seg1)
        assertEquals(0..5, seg1)

        val seg2 = allocateCompactionSegment(listOf(seg1!!), historySize = 12)
        assertNotNull(seg2)
        assertEquals(6..11, seg2)

        // Full coverage leaves no room for another segment
        assertNull(allocateCompactionSegment(listOf(0..5, 6..11), historySize = 12))

        // Dragging end of segment 0 cannot overlap segment 1 starting at 6
        val list = listOf(0..3, 6..10)
        val clamped = updateCompactionSegmentBound(list, index = 0, isStart = false, candidateIdx = 8, historySize = 12)
        assertEquals(listOf(0..5, 6..10), clamped)

        // Dragging start of segment 1 cannot go below segment 0 end + 1
        val clampedStart = updateCompactionSegmentBound(list, index = 1, isStart = true, candidateIdx = 2, historySize = 12)
        assertEquals(listOf(0..3, 4..10), clampedStart)
    }
}
