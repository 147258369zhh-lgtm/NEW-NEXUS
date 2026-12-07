package io.github.zhh_lgtm.nexo.run

import io.github.zhh_lgtm.nexo.kernel.api.RunEventEnvelope
import io.github.zhh_lgtm.nexo.kernel.api.RunEventType
import io.github.zhh_lgtm.nexo.kernel.api.RunId
import io.github.zhh_lgtm.nexo.kernel.api.RunState
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RunEventBusTest {
    @Test
    fun monotonicSequencesAndReconnectAfterSeqReplayWithoutGaps() = runBlocking {
        var now = 100L
        val bus = RunEventBus(maxBufferedEvents = 64, clock = { now++ })
        val runId = RunId("bus-run-1")

        val e0 = bus.publish(runId, RunEventType.RUN_CREATED, RunState.CREATED)
        val e1 = bus.publish(runId, RunEventType.RUN_STARTED, RunState.RUNNING)
        val e2 = bus.publish(runId, RunEventType.ASSISTANT_ITEM_STARTED, RunState.RUNNING, payloadJson = "hi", isDelta = true)
        val e3 = bus.publish(runId, RunEventType.RUN_SUCCEEDED, RunState.SUCCEEDED)
        bus.close(runId)

        assertEquals(listOf(0L, 1L, 2L, 3L), listOf(e0.seq, e1.seq, e2.seq, e3.seq))

        val full = withTimeout(5_000L) { bus.events(runId, afterSequence = -1L).toList() }
        assertEquals(listOf(0L, 1L, 2L, 3L), full.map(RunEventEnvelope::seq))

        val reconnected = withTimeout(5_000L) { bus.events(runId, afterSequence = 1L).toList() }
        assertEquals(listOf(2L, 3L), reconnected.map(RunEventEnvelope::seq))
    }

    @Test
    fun liveSubscriberReceivesAllEventsAndCompletesOnClose() = runBlocking {
        val bus = RunEventBus()
        val runId = RunId("bus-live")
        val collector = async {
            withTimeout(5_000L) { bus.events(runId).toList() }
        }
        bus.publish(runId, RunEventType.RUN_CREATED, RunState.CREATED)
        bus.publish(runId, RunEventType.RUN_STARTED, RunState.RUNNING)
        bus.publish(runId, RunEventType.RUN_SUCCEEDED, RunState.SUCCEEDED)
        bus.close(runId)

        val received = collector.await()
        assertEquals(
            listOf(RunEventType.RUN_CREATED, RunEventType.RUN_STARTED, RunEventType.RUN_SUCCEEDED),
            received.map(RunEventEnvelope::type),
        )
        assertEquals(listOf(0L, 1L, 2L), received.map(RunEventEnvelope::seq))
    }

    @Test
    fun backpressureCoalescesDeltasWithoutDroppingLifecycleEvents() = runBlocking {
        val bus = RunEventBus(maxBufferedEvents = 8)
        val runId = RunId("bus-coalesce")

        bus.publish(runId, RunEventType.RUN_CREATED, RunState.CREATED)
        bus.publish(runId, RunEventType.RUN_STARTED, RunState.RUNNING)
        for (i in 1..20) {
            bus.publish(
                runId,
                RunEventType.ASSISTANT_ITEM_STARTED,
                RunState.RUNNING,
                payloadJson = "c$i;",
                isDelta = true,
            )
        }
        bus.publish(runId, RunEventType.RUN_SUCCEEDED, RunState.SUCCEEDED)
        bus.close(runId)

        val replay = withTimeout(5_000L) { bus.events(runId).toList() }
        assertTrue(replay.any { it.type == RunEventType.RUN_CREATED })
        assertTrue(replay.any { it.type == RunEventType.RUN_STARTED })
        assertTrue(replay.any { it.type == RunEventType.RUN_SUCCEEDED })
        val combinedDeltaText = replay.filter { it.isDelta }.joinToString("") { it.payloadJson }
        assertTrue(combinedDeltaText.contains("c1;"))
        assertTrue(combinedDeltaText.contains("c20;"))
        assertTrue(replay.zipWithNext().all { (a, b) -> a.seq < b.seq })
    }

    @Test
    fun backpressureCoalescesJsonDeltasIntoSingleValidJsonObject() = runBlocking {
        val bus = RunEventBus(maxBufferedEvents = 8)
        val runId = RunId("bus-json-coalesce")

        bus.publish(runId, RunEventType.RUN_CREATED, RunState.CREATED)
        bus.publish(runId, RunEventType.RUN_STARTED, RunState.RUNNING)
        for (i in 1..16) {
            val chunk = "tok$i\""
            val escaped = chunk.replace("\"", "\\\"")
            bus.publish(
                runId,
                RunEventType.ASSISTANT_ITEM_STARTED,
                RunState.RUNNING,
                payloadJson = """{"type":"assistant_delta","round":1,"delta":"$escaped","delta_chars":${chunk.length}}""",
                isDelta = true,
            )
        }
        bus.publish(runId, RunEventType.RUN_SUCCEEDED, RunState.SUCCEEDED)
        bus.close(runId)

        val replay = withTimeout(5_000L) { bus.events(runId).toList() }
        val deltaEvents = replay.filter { it.isDelta }
        assertTrue("Expected coalesced delta events", deltaEvents.isNotEmpty() && deltaEvents.size < 16)
        for (event in deltaEvents) {
            val payload = event.payloadJson
            assertTrue("Must start with '{': $payload", payload.startsWith("{"))
            assertTrue("Must end with '}': $payload", payload.endsWith("}"))
            assertTrue("Must never concatenate adjacent JSON objects: $payload", !payload.contains("}{"))
        }
        val mergedAll = deltaEvents.joinToString("") { it.payloadJson }
        assertTrue(mergedAll.contains("tok1\\\""))
        assertTrue(mergedAll.contains("tok16\\\""))
        assertTrue(mergedAll.contains("\"delta_chars\":"))
    }

    @Test
    fun backpressureDoesNotMergeDifferentRoundOrKindJsonDeltas() = runBlocking {
        val bus = RunEventBus(maxBufferedEvents = 8)
        val runId = RunId("bus-json-discriminator")

        bus.publish(runId, RunEventType.RUN_STARTED, RunState.RUNNING)
        for (c in listOf("r1a", "r1b", "r1c", "r1d", "r1e")) {
            bus.publish(
                runId,
                RunEventType.ASSISTANT_ITEM_STARTED,
                RunState.RUNNING,
                payloadJson = """{"type":"assistant_delta","round":1,"delta":"$c"}""",
                isDelta = true,
            )
        }
        for (c in listOf("r2x", "r2y", "r2z", "r2w", "r2v")) {
            bus.publish(
                runId,
                RunEventType.ASSISTANT_ITEM_STARTED,
                RunState.RUNNING,
                payloadJson = """{"type":"assistant_delta","round":2,"delta":"$c"}""",
                isDelta = true,
            )
        }
        bus.publish(runId, RunEventType.RUN_SUCCEEDED, RunState.SUCCEEDED)
        bus.close(runId)

        val replay = withTimeout(5_000L) { bus.events(runId).toList() }
        val deltas = replay.filter { it.isDelta }
        assertTrue(deltas.none { it.payloadJson.contains("}{") })
        val round1Deltas = deltas.filter { it.payloadJson.contains("\"round\":1") }
        val round2Deltas = deltas.filter { it.payloadJson.contains("\"round\":2") }
        assertEquals(deltas.size, round1Deltas.size + round2Deltas.size)
        assertTrue(round1Deltas.none { it.payloadJson.contains("r2") })
        assertTrue(round2Deltas.none { it.payloadJson.contains("r1") })
        assertTrue("Round-1 oldest pair should coalesce cleanly", round1Deltas.any { it.payloadJson.contains("\"r1ar1b\"") })
        assertTrue("Round-2 tail should coalesce cleanly under backpressure", round2Deltas.any { it.payloadJson.contains("\"r2yr2zr2wr2v\"") })
    }
}
