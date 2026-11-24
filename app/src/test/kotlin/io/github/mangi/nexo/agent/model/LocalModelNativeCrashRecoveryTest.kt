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
    ): ApplicationExitInfo = ApplicationExitInfoBuilder.newBuilder()
        .setReason(reason).setStatus(status).setPid(pid).setProcessName(processName)
        .setTimestamp(timestamp).setDescription("exit_self_${pid}_10613").build()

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
}
