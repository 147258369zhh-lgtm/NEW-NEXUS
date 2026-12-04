package io.github.mangi.nexo.agent.model

import android.app.ActivityManager
import android.app.Application
import android.app.ApplicationExitInfo
import android.content.Context
import io.github.mangi.nexo.data.repository.LocalModelFormat
import io.github.mangi.nexo.data.repository.LocalModelRecord
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowActivityManager.ApplicationExitInfoBuilder

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class LocalModelNativeCrashRecoveryTest {
    private val context get() = RuntimeEnvironment.getApplication()
    private val prefs get() = context.getSharedPreferences("nexo_local_model_native_crash_guard", Context.MODE_PRIVATE)
    private val record = LocalModelRecord(
        id = "gguf", displayName = "model", fileName = "model.gguf", format = LocalModelFormat.GGUF,
        sizeBytes = 100, sha256 = "a".repeat(64), sourceUrl = null, installedAt = 1,
    )
    private fun attempt(backend: String = "gpu") = NativeAttempt(
        recordId = record.id, modelSha256 = record.sha256, engine = NativeModelEngine.LLAMA_CPP,
        backend = backend, phase = "warmup-generate", startedAt = 1_000,
        processId = 1234, processName = context.packageName,
    )
    private fun exit(
        reason: Int = ApplicationExitInfo.REASON_SIGNALED,
        status: Int = 9,
        pid: Int = 1234,
        processName: String = context.packageName,
        timestamp: Long = 2_000,
        description: String = "exit_self_${pid}_10613",
    ): ApplicationExitInfo = ApplicationExitInfoBuilder.newBuilder()
        .setReason(reason).setStatus(status).setPid(pid).setProcessName(processName)
        .setTimestamp(timestamp).setDescription(description).build()

    @Before fun setUp() {
        prefs.edit().clear().commit()
        LocalModelNativeCrashGuard.initialize(context)
    }

    @After fun tearDown() {
        prefs.edit().clear().commit()
    }

    private fun reconcile(value: NativeAttempt, failure: ApplicationExitInfo = exit()) {
        prefs.edit().putString("active_attempt", value.toJson().toString()).commit()
        shadowOf(context.getSystemService(ActivityManager::class.java)).addApplicationExitInfo(failure)
        LocalModelNativeCrashGuard.reconcilePendingCrash(context)
    }

    @Test fun mnnNativeAttemptPersistsDedicatedHostPidAndProcessName() {
        val mnnRecord = record.copy(id = "mnn", format = LocalModelFormat.MNN)
        val lease = LocalModelNativeCrashGuard.beginAttempt(
            record = mnnRecord,
            engine = NativeModelEngine.MNN,
            backend = "cpu-4",
            phase = "generation",
            processId = 5678,
            processName = "${context.packageName}:mnn",
        )
        val stored = org.json.JSONObject(prefs.getString("active_attempt", null)!!)
        assertEquals(5678, stored.getInt("processId"))
        assertEquals("${context.packageName}:mnn", stored.getString("processName"))
        LocalModelNativeCrashGuard.failed(lease)
    }

    @Test fun adrenoSigkillDuringGpuWarmupFallsBackToCpu() {
        reconcile(attempt())
        assertTrue(LocalModelNativeCrashGuard.gpuRequiresCpuFallback(record, NativeModelEngine.LLAMA_CPP))
        assertFalse(LocalModelNativeCrashGuard.automaticStartBlocked(record, NativeModelEngine.LLAMA_CPP, "cpu-6"))
        assertFalse(prefs.contains("active_attempt"))
    }

    @Test fun legacyJournalAndAppUpdatesRetainFallbackForTheSameNativeRuntime() {
        val legacy = attempt().copy(runtimeId = "0.7.14-debug/2026111707/${NativeModelEngine.LLAMA_CPP.runtimeId}")
            .toJson().apply { remove("processId"); remove("processName") }
        prefs.edit().putString("active_attempt", legacy.toString()).commit()
        shadowOf(context.getSystemService(ActivityManager::class.java)).addApplicationExitInfo(exit())
        LocalModelNativeCrashGuard.reconcilePendingCrash(context)
        assertTrue(LocalModelNativeCrashGuard.gpuRequiresCpuFallback(record, NativeModelEngine.LLAMA_CPP))
        assertFalse(LocalModelNativeCrashGuard.gpuRequiresCpuFallback(record.copy(sha256 = "b".repeat(64)), NativeModelEngine.LLAMA_CPP))
        assertFalse(LocalModelNativeCrashGuard.gpuRequiresCpuFallback(record, NativeModelEngine.MNN))
    }

    @Test fun replacedNativeRuntimeDoesNotInheritOldGpuFailures() {
        reconcile(attempt().copy(runtimeId = "0.7.14-debug/2026111707/llama.cpp@older-native"))
        assertFalse(LocalModelNativeCrashGuard.gpuRequiresCpuFallback(record, NativeModelEngine.LLAMA_CPP))
    }

    @Test fun unrelatedExitsDoNotQuarantineTheModel() {
        listOf(
            exit(pid = 5678),
            exit(processName = "${context.packageName}:artwork"),
            exit(timestamp = 999),
            exit(reason = ApplicationExitInfo.REASON_USER_REQUESTED),
            exit(reason = ApplicationExitInfo.REASON_PACKAGE_UPDATED),
            exit(reason = ApplicationExitInfo.REASON_LOW_MEMORY),
            exit(status = 15),
        ).forEach { unrelated ->
            assertFalse(unrelated.toString(), LocalModelNativeCrashGuard.isNativeAttemptExit(attempt(), unrelated, context.packageName))
        }
        assertFalse(LocalModelNativeCrashGuard.isNativeAttemptExit(attempt("cpu-6"), exit(), context.packageName))
    }

    @Test fun repeatedConfirmedCpuNativeCrashesStillStopAutomaticRetries() {
        repeat(2) { reconcile(attempt("cpu-6"), exit(reason = ApplicationExitInfo.REASON_CRASH_NATIVE)) }
        assertTrue(LocalModelNativeCrashGuard.automaticStartBlocked(record, NativeModelEngine.LLAMA_CPP, "cpu-6"))
        assertFalse(LocalModelNativeCrashGuard.automaticStartBlocked(record, NativeModelEngine.LLAMA_CPP, "cpu-4"))
    }

    @Test fun healthyCpuRunDoesNotReenableTheFailedGpu() {
        reconcile(attempt())
        LocalModelNativeCrashGuard.beginAttempt(record, NativeModelEngine.LLAMA_CPP, "cpu-6", "generation").completed()
        assertTrue(LocalModelNativeCrashGuard.gpuRequiresCpuFallback(record, NativeModelEngine.LLAMA_CPP))
    }

    @Test fun newJournalRecordsTheExactHostProcess() {
        val lease = LocalModelNativeCrashGuard.beginAttempt(record, NativeModelEngine.LLAMA_CPP, "gpu", "native-load")
        val json = org.json.JSONObject(prefs.getString("active_attempt", null)!!)
        assertEquals(android.os.Process.myPid(), json.getInt("processId"))
        assertEquals(Application.getProcessName(), json.getString("processName"))
        LocalModelNativeCrashGuard.failed(lease)
        assertFalse(prefs.contains("active_attempt"))
    }

    private val guard = LocalModelNativeCrashGuard
    private val engine = NativeModelEngine.LLAMA_CPP
    private val hostName get() = "${context.packageName}:gguf"
    private fun remote(pid: Int, backend: String = "gpu") =
        guard.beginAttempt(record, engine, backend, "load", processId = pid, processName = hostName)

    private fun addExit(lease: NativeAttemptLease, reason: Int, description: String = "OS exit") {
        val host = lease.snapshot
        shadowOf(context.getSystemService(ActivityManager::class.java)).addApplicationExitInfo(
            exit(reason = reason, pid = host.processId, processName = host.processName!!,
                timestamp = host.startedAt, description = description))
    }

    @Test fun hotRemoteDeathCountsOnceAndReplacementHostStartsCold() {
        val cold = remote(7070)
        val journal = org.json.JSONObject(prefs.getString("active_attempt", null)!!)
        assertEquals(7070, journal.getInt("processId"))
        assertEquals(hostName, journal.getString("processName"))
        cold.completed()
        fun turn(pid: Int) = guard.beginTurnAttempt(record, engine, "gpu", "turn", pid, hostName)
        val hot = turn(7070)
        val sibling = turn(7070)
        assertFalse(hot.persistent)
        hot.markPhase("decode")
        addExit(hot, ApplicationExitInfo.REASON_CRASH_NATIVE)
        guard.hostDisconnected(hot)
        guard.hostDisconnected(sibling)
        hot.completed()
        guard.hostDisconnected(hot)
        assertTrue(guard.gpuRequiresCpuFallback(record, engine))
        assertFalse(guard.automaticStartBlocked(record, engine, "gpu"))
        val failures = org.json.JSONArray(prefs.getString("native_failures", null)!!)
        assertEquals("decode", failures.getJSONObject(0).getString("lastPhase"))
        val replacement = turn(7071)
        assertTrue(replacement.persistent)
        addExit(replacement, ApplicationExitInfo.REASON_CRASH_NATIVE)
        guard.hostDisconnected(replacement)
        assertTrue(guard.automaticStartBlocked(record, engine, "gpu"))
        assertFalse(guard.automaticStartBlocked(record, engine, "cpu-4"))
    }

    @Test fun delayedRemoteEvidenceSurvivesCleanupAndOnlyMatchesDeadHost() {
        val lost = remote(8100)
        guard.failed(lost)
        guard.hostDisconnected(lost)
        val pending = org.json.JSONArray(prefs.getString("host_disconnects", null)!!).getJSONObject(0)
        assertEquals("unobserved", pending.getString("exitReason"))
        val current = remote(8101, "cpu-4")
        val history = shadowOf(context.getSystemService(ActivityManager::class.java))
        history.addApplicationExitInfo(exit(ApplicationExitInfo.REASON_CRASH_NATIVE, pid = 8100,
            processName = context.packageName, timestamp = lost.snapshot.startedAt))
        history.addApplicationExitInfo(exit(ApplicationExitInfo.REASON_CRASH_NATIVE, pid = 8100,
            processName = hostName, timestamp = pending.getLong("disconnectedAt") + 60_000))
        assertFalse(guard.gpuRequiresCpuFallback(record, engine))
        addExit(lost, ApplicationExitInfo.REASON_CRASH_NATIVE)
        guard.hostDisconnected(lost)
        assertTrue(guard.gpuRequiresCpuFallback(record, engine))
        assertFalse(guard.automaticStartBlocked(record, engine, "gpu"))
        assertEquals(8101, org.json.JSONObject(prefs.getString("active_attempt", null)!!).getInt("processId"))
        current.completed()
        assertTrue(guard.gpuRequiresCpuFallback(record, engine))
    }

    @Test fun reclaimedOrUnexplainedRemoteHostsDoNotQuarantineGpu() {
        listOf(ApplicationExitInfo.REASON_LOW_MEMORY, ApplicationExitInfo.REASON_USER_REQUESTED,
            ApplicationExitInfo.REASON_SIGNALED).forEachIndexed { i, reason ->
            val lease = remote(9000 + i)
            addExit(lease, reason)
            guard.hostDisconnected(lease)
        }
        val unknown = remote(9010)
        guard.hostDisconnected(unknown)
        assertFalse(guard.gpuRequiresCpuFallback(record, engine))
        assertFalse(guard.automaticStartBlocked(record, engine, "gpu"))
        val confirmed = remote(9011)
        addExit(confirmed, ApplicationExitInfo.REASON_SIGNALED, "exit_self_9011_10613")
        guard.hostDisconnected(confirmed)
        assertTrue(guard.gpuRequiresCpuFallback(record, engine))
        assertFalse(guard.automaticStartBlocked(record, engine, "gpu"))
    }

    @Test fun startupReconciliationAndLateBinderCallbackCountTheSameExitOnce() {
        val lost = remote(5010)
        addExit(lost, ApplicationExitInfo.REASON_CRASH_NATIVE)
        guard.reconcilePendingCrash(context)
        val replacement = remote(5011)
        guard.hostDisconnected(lost)
        guard.failed(lost)
        lost.markPhase("late cleanup")
        lost.completed()
        assertTrue(guard.gpuRequiresCpuFallback(record, engine))
        assertFalse(guard.automaticStartBlocked(record, engine, "gpu"))
        val active = org.json.JSONObject(prefs.getString("active_attempt", null)!!)
        assertEquals(replacement.snapshot.attemptId, active.getString("attemptId"))
        assertEquals("load", active.getString("phase"))
    }

    @Test fun delayedOldCrashDoesNotUndoNewHealthyGpuTurn() {
        val old = remote(5000)
        guard.hostDisconnected(old)
        remote(5001).completed()
        addExit(old, ApplicationExitInfo.REASON_CRASH_NATIVE)
        assertFalse(guard.gpuRequiresCpuFallback(record, engine))
        val death = org.json.JSONArray(prefs.getString("host_disconnects", null)!!).getJSONObject(0)
        assertEquals("native-crash", death.getString("exitReason"))
    }
}
