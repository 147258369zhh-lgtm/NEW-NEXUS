package io.github.mangi.nexo.agent.device

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class AndroidCpuTopologyTest {
    @Test
    fun returnsNoPerformanceCoresWhenTopologyIsTooSmallOrUniform() {
        assertArrayEquals(intArrayOf(), AndroidCpuTopology.performanceCoreIds(emptyList()))
        assertArrayEquals(intArrayOf(), AndroidCpuTopology.performanceCoreIds(listOf(0 to 1L, 1 to 2L, 2 to 3L)))
        assertArrayEquals(
            intArrayOf(),
            AndroidCpuTopology.performanceCoreIds(listOf(0 to 2L, 1 to 2L, 2 to 2L, 3 to 2L)),
        )
    }

    @Test
    fun returnsNonEfficiencyCoresFastestFirst() {
        val ids = AndroidCpuTopology.performanceCoreIds(
            listOf(0 to 1_000L, 1 to 1_000L, 2 to 2_000L, 3 to 3_000L, 4 to 3_000L),
        )

        assertArrayEquals(intArrayOf(3, 4, 2), ids)
    }

    @Test
    fun keepsFourThreadFallbackWhenTopologyCannotIdentifyPerformanceCores() {
        assertEquals(4, AndroidCpuTopology.recommendedInferenceThreads(emptyList()))
    }

    @Test
    fun clampsRecommendedThreadCountToTheExistingSupportedRange() {
        val sixPerformanceCores = (0..7).map { id -> id to if (id < 2) 1_000L else 2_000L }
        assertEquals(6, AndroidCpuTopology.recommendedInferenceThreads(sixPerformanceCores))
    }
}
