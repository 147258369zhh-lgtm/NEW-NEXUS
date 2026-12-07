package io.github.zhh_lgtm.nexo.kernel.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HookModuleRegistryAndHealthTest {

    @Test
    fun `official registry is strictly closed to the 6 built-in modules`() {
        assertEquals(6, HookModuleId.entries.size)
        assertEquals(6, OfficialHookModuleRegistry.modules.size)
        assertEquals(
            setOf(
                HookModuleId.BREENO_TAKEOVER,
                HookModuleId.XIAOAI_TAKEOVER,
                HookModuleId.ACCESSIBILITY_KEEP_ALIVE,
                HookModuleId.VIRTUAL_DISPLAY_UNLOCK,
                HookModuleId.COLOROS_BREENO_MEMORY_SYNC,
                HookModuleId.ALLOW_SCREENSHOT_FLAG_SECURE,
            ),
            OfficialHookModuleRegistry.modules.map { it.id }.toSet(),
        )
        assertNull(HookModuleId.fromWireId("third_party_plugin"))
        assertFalse(OfficialHookModuleRegistry.isOfficialTargetPackage("com.untrusted.app"))
        assertTrue(OfficialHookModuleRegistry.isOfficialTargetPackage("system"))
        assertTrue(OfficialHookModuleRegistry.isOfficialTargetPackage("android"))
        assertTrue(OfficialHookModuleRegistry.isOfficialTargetPackage("com.heytap.speechassist"))
    }

    @Test
    fun `evaluator reports SYSTEM_INCOMPATIBLE on low sdk missing vendor app or missing hook targets`() {
        val keepAlive = OfficialHookModuleRegistry.descriptor(HookModuleId.ACCESSIBILITY_KEEP_ALIVE)
        val lowSdk = HookModuleHealthEvaluator.evaluate(
            HookModuleHealthInput(
                descriptor = keepAlive,
                sdkInt = 33,
                targetInstalled = true,
                frameworkConnected = true,
                enabledScopes = setOf("android"),
            ),
        )
        assertEquals(HookModuleHealthStatus.SYSTEM_INCOMPATIBLE, lowSdk.status)

        val breeno = OfficialHookModuleRegistry.descriptor(HookModuleId.BREENO_TAKEOVER)
        val missingApp = HookModuleHealthEvaluator.evaluate(
            HookModuleHealthInput(
                descriptor = breeno,
                sdkInt = 35,
                targetInstalled = false,
                frameworkConnected = true,
                enabledScopes = setOf("com.heytap.speechassist"),
            ),
        )
        assertEquals(HookModuleHealthStatus.SYSTEM_INCOMPATIBLE, missingApp.status)

        val missingHooks = HookModuleHealthEvaluator.evaluate(
            HookModuleHealthInput(
                descriptor = breeno,
                sdkInt = 35,
                targetInstalled = true,
                frameworkConnected = true,
                enabledScopes = setOf("com.heytap.speechassist"),
                telemetry = HookModuleTelemetry(
                    moduleId = HookModuleId.BREENO_TAKEOVER,
                    installedCount = 0,
                    missingCount = 2,
                ),
            ),
        )
        assertEquals(HookModuleHealthStatus.SYSTEM_INCOMPATIBLE, missingHooks.status)
    }

    @Test
    fun `evaluator treats system and android scopes as equivalent and handles ACTIVE_INJECTED vs NEEDS_TARGET_RESTART`() {
        val flagSecure = OfficialHookModuleRegistry.descriptor(HookModuleId.ALLOW_SCREENSHOT_FLAG_SECURE)

        val scopeMissing = HookModuleHealthEvaluator.evaluate(
            HookModuleHealthInput(
                descriptor = flagSecure,
                sdkInt = 35,
                targetInstalled = true,
                frameworkConnected = true,
                enabledScopes = setOf("com.heytap.speechassist"),
            ),
        )
        assertEquals(HookModuleHealthStatus.SCOPE_NOT_ENABLED, scopeMissing.status)

        val frameworkMissing = HookModuleHealthEvaluator.evaluate(
            HookModuleHealthInput(
                descriptor = flagSecure,
                sdkInt = 35,
                targetInstalled = true,
                frameworkConnected = false,
                enabledScopes = emptySet(),
            ),
        )
        assertEquals(HookModuleHealthStatus.FRAMEWORK_NOT_CONNECTED, frameworkMissing.status)
        assertEquals("未接入 LSPosed", frameworkMissing.status.badgeLabelZh)
        assertTrue(frameworkMissing.detail.contains("Root 基础能力不受影响"))

        val staleTarget = HookModuleHealthEvaluator.evaluate(
            HookModuleHealthInput(
                descriptor = flagSecure,
                sdkInt = 35,
                targetInstalled = true,
                frameworkConnected = true,
                enabledScopes = setOf("system"),
                runningTargets = listOf(
                    HookRunningTargetSnapshot(
                        packageName = "android",
                        state = HookTargetRunState.STALE,
                        loadedVersionCode = 10L,
                    ),
                ),
                currentModuleVersionCode = 11L,
            ),
        )
        assertEquals(HookModuleHealthStatus.NEEDS_TARGET_RESTART, staleTarget.status)

        val active = HookModuleHealthEvaluator.evaluate(
            HookModuleHealthInput(
                descriptor = flagSecure,
                sdkInt = 35,
                targetInstalled = true,
                frameworkConnected = true,
                enabledScopes = setOf("system"),
                runningTargets = listOf(
                    HookRunningTargetSnapshot(
                        packageName = "android",
                        state = HookTargetRunState.UP_TO_DATE,
                        loadedVersionCode = 11L,
                    ),
                ),
                currentModuleVersionCode = 11L,
            ),
        )
        assertEquals(HookModuleHealthStatus.ACTIVE_INJECTED, active.status)
    }

    @Test
    fun `CIRCUIT_OPEN overrides ACTIVE_INJECTED until resetGeneration advances`() {
        val vdUnlock = OfficialHookModuleRegistry.descriptor(HookModuleId.VIRTUAL_DISPLAY_UNLOCK)
        val trippedTelemetry = HookModuleTelemetry(
            moduleId = HookModuleId.VIRTUAL_DISPLAY_UNLOCK,
            installedCount = 3,
            circuitOpen = true,
            consecutiveFailures = 2,
            lastErrorType = "IllegalStateException",
            resetGeneration = 2L,
        )
        val openEval = HookModuleHealthEvaluator.evaluate(
            HookModuleHealthInput(
                descriptor = vdUnlock,
                sdkInt = 35,
                targetInstalled = true,
                frameworkConnected = true,
                enabledScopes = setOf("android"),
                runningTargets = listOf(HookRunningTargetSnapshot("android", state = HookTargetRunState.UP_TO_DATE)),
                telemetry = trippedTelemetry,
                currentResetGeneration = 2L,
            ),
        )
        assertEquals(HookModuleHealthStatus.CIRCUIT_OPEN, openEval.status)

        // Advancing resetGeneration from UI clears CIRCUIT_OPEN immediately.
        val clearedEval = HookModuleHealthEvaluator.evaluate(
            HookModuleHealthInput(
                descriptor = vdUnlock,
                sdkInt = 35,
                targetInstalled = true,
                frameworkConnected = true,
                enabledScopes = setOf("android"),
                runningTargets = listOf(HookRunningTargetSnapshot("android", state = HookTargetRunState.UP_TO_DATE)),
                telemetry = trippedTelemetry,
                currentResetGeneration = 3L,
            ),
        )
        assertEquals(HookModuleHealthStatus.ACTIVE_INJECTED, clearedEval.status)
    }
}
