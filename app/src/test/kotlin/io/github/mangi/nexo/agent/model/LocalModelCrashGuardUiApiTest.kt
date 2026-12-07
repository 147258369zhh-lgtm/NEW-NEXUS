package io.github.mangi.nexo.agent.model

import android.app.Application
import android.content.Context
import io.github.mangi.nexo.data.repository.LocalModelFormat
import io.github.mangi.nexo.data.repository.LocalModelRecord
import io.github.mangi.nexo.ui.screens.localmodel.formatArbiterIdleStatus
import io.github.mangi.nexo.ui.screens.localmodel.formatCrashGuardRemainingCooldown
import io.github.mangi.nexo.ui.screens.localmodel.localEngineKindLabel
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class LocalModelCrashGuardUiApiTest {
    private lateinit var app: Application
    private val sampleRecord = LocalModelRecord(
        id = "local-gemma-test",
        displayName = "Gemma Test",
        fileName = "gemma.litertlm",
        format = LocalModelFormat.LITERT_LM,
        sizeBytes = 1_024L * 1024L * 512L,
        sha256 = "sha256-gemma-test",
    )

    @Before
    fun setup() {
        app = RuntimeEnvironment.getApplication()
        app.getSharedPreferences("nexo_local_model_native_crash_guard", Context.MODE_PRIVATE).edit().clear().commit()
        LocalModelNativeCrashGuard.nowMs = System::currentTimeMillis
    }

    @After
    fun teardown() {
        LocalModelNativeCrashGuard.nowMs = System::currentTimeMillis
        app.getSharedPreferences("nexo_local_model_native_crash_guard", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test
    fun statusForModelExposesActiveCooldownAndResetClearsProtection() {
        val baseTime = 1_700_000_000_000L
        LocalModelNativeCrashGuard.nowMs = { baseTime + 2L * 60L * 60L * 1_000L }

        val failureRow = JSONObject()
            .put("recordId", sampleRecord.id)
            .put("modelSha256", sampleRecord.sha256)
            .put("engine", NativeModelEngine.LITERT_LM.name)
            .put("backend", "gpu")
            .put("runtimeId", "2.0/1/${NativeModelEngine.LITERT_LM.runtimeId}")
            .put("consecutiveCount", 2)
            .put("lastPhase", "engine-initialize")
            .put("lastCrashAt", baseTime)
            .put("lastDescription", "SIGSEGV")
            .put("recordedAt", baseTime)
        app.getSharedPreferences("nexo_local_model_native_crash_guard", Context.MODE_PRIVATE)
            .edit()
            .putString("native_failures", JSONArray().put(failureRow).toString())
            .commit()

        val status = LocalModelNativeCrashGuard.statusForModel(app, sampleRecord)
        assertNotNull(status)
        assertTrue(status!!.hasActiveProtection)
        assertTrue(status.gpuForcedCpuFallback)
        assertTrue(status.automaticStartBlocked)
        assertEquals(2, status.activeFailureCount)
        assertEquals(22L * 60L * 60L * 1_000L, status.remainingCooldownMs)
        assertTrue(formatCrashGuardRemainingCooldown(status.remainingCooldownMs).contains("22 小时"))

        val activeMap = LocalModelNativeCrashGuard.activeStatuses(app, listOf(sampleRecord))
        assertEquals(1, activeMap.size)

        assertTrue(LocalModelNativeCrashGuard.resetCrashGuard(app, sampleRecord.id, sampleRecord.sha256))
        assertNull(LocalModelNativeCrashGuard.statusForModel(app, sampleRecord))
        assertFalse(LocalModelNativeCrashGuard.resetCrashGuard(app, sampleRecord.id, sampleRecord.sha256))
    }

    @Test
    fun statusDecaysAfter24HoursAndArbiterLabelsFormatCleanly() {
        val baseTime = 1_700_000_000_000L
        val failureRow = JSONObject()
            .put("recordId", sampleRecord.id)
            .put("modelSha256", sampleRecord.sha256)
            .put("engine", NativeModelEngine.LLAMA_CPP.name)
            .put("backend", "gpu")
            .put("runtimeId", "2.0/1/${NativeModelEngine.LLAMA_CPP.runtimeId}")
            .put("consecutiveCount", 1)
            .put("lastPhase", "warmup")
            .put("lastCrashAt", baseTime)
            .put("lastDescription", "SIGKILL")
            .put("recordedAt", baseTime)
        app.getSharedPreferences("nexo_local_model_native_crash_guard", Context.MODE_PRIVATE)
            .edit()
            .putString("native_failures", JSONArray().put(failureRow).toString())
            .commit()

        LocalModelNativeCrashGuard.nowMs = { baseTime + LocalModelNativeCrashGuard.FAILURE_COOLDOWN_MS + 1_000L }
        assertNull(LocalModelNativeCrashGuard.statusForModel(app, sampleRecord))

        assertEquals("LiteRT-LM", localEngineKindLabel(LocalEngineKind.LITERT_TEXT))
        assertEquals("GGUF (llama.cpp)", localEngineKindLabel(LocalEngineKind.GGUF_TEXT))
        assertEquals("MNN", localEngineKindLabel(LocalEngineKind.MNN_TEXT))
        assertEquals("Embedding", localEngineKindLabel(LocalEngineKind.EMBEDDING))

        val readyStatus = LocalEngineStatus(
            kind = LocalEngineKind.GGUF_TEXT,
            phase = LocalEnginePhase.READY,
            recordId = sampleRecord.id,
            idleTimeoutMs = 10L * 60_000L,
        )
        assertTrue(formatArbiterIdleStatus(readyStatus).contains("10 分钟"))
    }
}
