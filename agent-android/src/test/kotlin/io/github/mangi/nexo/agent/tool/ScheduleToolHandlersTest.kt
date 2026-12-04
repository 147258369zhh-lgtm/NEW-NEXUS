package io.github.mangi.nexo.agent.tool

import java.util.concurrent.CancellationException
import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.startCoroutine
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ScheduleToolHandlersTest {
    @Test fun createUsesOriginalDefaultsAndReturnsIdsAfterRefreshingDeadline() {
        val host = FakeHost()
        val args = createArgs().put("time_zone_id", "").put("target_id", "").put("missed_run_policy", "unknown")
        val create = handlers(host).prepareCreate(args)
        assertEquals(listOf("permission"), host.calls)
        val result = JSONObject(invoke { create() })
        assertEquals(listOf("permission", "create", "refresh"), host.calls)
        assertEquals(ScheduleToolHandlers.NewSchedule("title", "prompt", Kind.ONCE, 500L,
            null, 0, 0, 127, "UTC", "current", Missed.ASK_USER), host.draft)
        assertEquals(setOf("ok", "definition_id", "schedule_id"), result.keys().asSequence().toSet())
        assertTrue(result.getBoolean("ok"))
        assertEquals("definition", result.getString("definition_id"))
        assertEquals("schedule", result.getString("schedule_id"))
    }

    @Test fun confirmationKindAndMinimumIntervalFailBeforeAWrite() {
        val host = FakeHost()
        val tools = handlers(host)
        val unconfirmed = tools.prepareCreate(createArgs().put("confirmed", false))
        val invalidKind = tools.prepareCreate(createArgs().put("kind", "once"))
        val shortInterval = tools.prepareCreate(createArgs().put("kind", "INTERVAL").put("interval_minutes", 14))
        assertEquals("创建定时任务前需要用户明确确认", assertThrows(IllegalArgumentException::class.java) { invoke { unconfirmed() } }.message)
        assertEquals("kind 无效", assertThrows(ScheduleToolHandlers.InvalidKind::class.java) { invoke { invalidKind() } }.message)
        assertEquals("间隔至少 15 分钟", assertThrows(IllegalArgumentException::class.java) { invoke { shortInterval() } }.message)
        assertEquals(listOf("permission", "permission", "permission"), host.calls)
        assertNull(host.draft)
    }

    @Test fun restrictionsBlockAllWritesWithoutBlockingReadsOrChangingListMetadata() {
        val host = FakeHost().apply { writable = false }
        val tools = handlers(host)
        assertEquals("后台任务不能创建新计划", assertThrows(IllegalArgumentException::class.java) { tools.prepareCreate(createArgs()) }.message)
        assertEquals("后台任务不能修改其他任务", assertThrows(IllegalArgumentException::class.java) {
            invoke { tools.pause(JSONObject()) }
        }.message)
        assertEquals("后台任务不能删除其他任务", assertThrows(IllegalArgumentException::class.java) {
            invoke { tools.delete(JSONObject()) }
        }.message)
        val result = JSONObject(invoke { tools.list() })
        val schedule = result.getJSONArray("schedules").getJSONObject(0)
        assertTrue(result.getBoolean("ok"))
        assertEquals("schedule", schedule.getString("schedule_id"))
        assertEquals("definition", schedule.getString("definition_id"))
        assertEquals("", schedule.getString("title"))
        assertEquals("ONCE", schedule.getString("kind"))
        assertTrue(schedule.getBoolean("paused"))
        assertTrue(schedule.has("next_run_at") && schedule.isNull("next_run_at"))
        assertEquals(listOf("permission", "permission", "permission", "list"), host.calls)
    }

    @Test fun pauseRefreshesEvenIfMissingButDeleteNeedsIndependentConfirmation() {
        val host = FakeHost()
        val tools = handlers(host)
        val paused = JSONObject(invoke { tools.pause(JSONObject().put("schedule_id", " absent ")) })
        assertFalse(paused.getBoolean("ok"))
        assertEquals("absent", paused.getString("schedule_id"))
        val params = JSONObject().put("definition_id", " definition ")
        assertEquals("删除定时任务前需要用户明确确认", assertThrows(IllegalArgumentException::class.java) {
            invoke { tools.delete(params) }
        }.message)
        val deleted = JSONObject(invoke { tools.delete(params.put("confirmed", true)) })
        assertTrue(deleted.getBoolean("ok"))
        assertEquals("definition", deleted.getString("definition_id"))
        assertEquals(listOf("permission", "pause:absent:false", "refresh", "permission", "permission", "delete:definition", "refresh"), host.calls)
    }

    @Test fun aCancelledWriteReturnsNoReceiptAndNeverRefreshesTheDeadline() {
        val cancelled = CancellationException("stopped")
        val host = FakeHost().apply { onCreate = { throw cancelled } }
        val create = handlers(host).prepareCreate(createArgs())
        val actual = assertThrows(CancellationException::class.java) { invoke { create() } }
        assertSame(cancelled, actual)
        assertEquals(listOf("permission", "create"), host.calls)
    }

    private enum class Kind { ONCE, INTERVAL }
    private enum class Missed { ASK_USER, SKIP }

    private class FakeHost : ScheduleToolHandlers.Host<Kind, Missed> {
        val calls = arrayListOf<String>()
        var writable = true
        var draft: ScheduleToolHandlers.NewSchedule<Kind, Missed>? = null
        var onCreate: () -> Unit = {}

        override fun writesAllowed() = writable.also { calls += "permission" }
        override suspend fun create(draft: ScheduleToolHandlers.NewSchedule<Kind, Missed>): ScheduleToolHandlers.CreatedSchedule {
            calls += "create"
            onCreate()
            this.draft = draft
            return ScheduleToolHandlers.CreatedSchedule("definition", "schedule")
        }
        override suspend fun list() = listOf(ScheduleToolHandlers.ScheduleRow("schedule", "definition", "", "ONCE", true, null))
            .also { calls += "list" }
        override suspend fun pause(scheduleId: String, paused: Boolean) = false.also { calls += "pause:$scheduleId:$paused" }
        override suspend fun delete(definitionId: String) { calls += "delete:$definitionId" }
        override suspend fun refreshNextDeadline() { calls += "refresh" }
    }

    // The fake host completes synchronously; the module has no coroutine runtime dependency.
    private fun <T> invoke(block: suspend () -> T): T {
        var completion: Result<T>? = null
        block.startCoroutine(object : Continuation<T> {
            override val context = EmptyCoroutineContext
            override fun resumeWith(result: Result<T>) { completion = result }
        })
        return checkNotNull(completion).getOrThrow()
    }

    private fun handlers(host: FakeHost) = ScheduleToolHandlers(host, Kind::valueOf, Missed::valueOf, Kind.INTERVAL, Missed.ASK_USER, 127)
    private fun createArgs() = JSONObject().put("title", " title ").put("prompt", " prompt ").put("confirmed", true)
        .put("kind", "ONCE").put("start_at", 500L)
}
