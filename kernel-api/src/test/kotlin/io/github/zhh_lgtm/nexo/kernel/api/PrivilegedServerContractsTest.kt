package io.github.zhh_lgtm.nexo.kernel.api

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PrivilegedServerContractsTest {

    @Test
    fun tierCapabilityMatrixMatchesThreeTierLadder() {
        val tier1 = capabilitiesFor(PrivilegedTier.TIER_1_ROOT)
        val tier2 = capabilitiesFor(PrivilegedTier.TIER_2_WIRELESS_ADB)
        val tier3 = capabilitiesFor(PrivilegedTier.TIER_3_ACCESSIBILITY)

        assertEquals(PrivilegedCapability.entries.toSet(), tier1)
        assertEquals(12, tier1.size)

        assertEquals(9, tier2.size)
        assertFalse(PrivilegedCapability.CHROOT_LINUX in tier2)
        assertFalse(PrivilegedCapability.SYSTEM_KEEP_ALIVE in tier2)
        assertFalse(PrivilegedCapability.VIRTUAL_DISPLAY_HOST in tier2)
        assertTrue(PrivilegedCapability.FAST_SCREENSHOT_MEMORY in tier2)
        assertTrue(PrivilegedCapability.INPUT_INJECTION in tier2)
        assertTrue(PrivilegedCapability.SECURE_INPUT_BYPASS in tier2)
        assertTrue(PrivilegedCapability.ACTIVITY_TASK_QUERY in tier2)
        assertTrue(PrivilegedCapability.TASK_MOVE_DISPLAY in tier2)
        assertTrue(PrivilegedCapability.PACKAGE_GRANT_PERMISSION in tier2)
        assertTrue(PrivilegedCapability.PACKAGE_INSTALL_SILENT in tier2)
        assertTrue(PrivilegedCapability.PACKAGE_QUERY_ALL in tier2)
        assertTrue(PrivilegedCapability.EXEC_SHELL in tier2)

        assertTrue(tier3.isEmpty())
    }

    @Test
    fun tierUidAndWireNameLookupsRoundTrip() {
        assertEquals(PrivilegedTier.TIER_1_ROOT, PrivilegedTier.fromUid(0))
        assertEquals(PrivilegedTier.TIER_2_WIRELESS_ADB, PrivilegedTier.fromUid(2000))
        assertNull(PrivilegedTier.fromUid(10_234))

        for (tier in PrivilegedTier.entries) {
            assertEquals(tier, PrivilegedTier.fromWireName(tier.wireName))
            assertEquals(capabilitiesFor(tier), tier.capabilities())
        }
        assertTrue(PrivilegedTier.TIER_1_ROOT.isPrivilegedDaemonCapable)
        assertTrue(PrivilegedTier.TIER_2_WIRELESS_ADB.isPrivilegedDaemonCapable)
        assertFalse(PrivilegedTier.TIER_3_ACCESSIBILITY.isPrivilegedDaemonCapable)
    }

    @Test
    fun rpcOpWireNamesAndRequiredCapabilitiesRoundTrip() {
        for (op in PrivilegedRpcOp.entries) {
            assertEquals(op, PrivilegedRpcOp.fromWireName(op.wireName))
            assertEquals(op, PrivilegedRpcOp.fromWireName(op.wireName.uppercase()))
        }
        assertNull(PrivilegedRpcOp.fromWireName("non_existent_op"))
        assertNull(PrivilegedRpcOp.PING.requiredCapability)
        assertNull(PrivilegedRpcOp.HEARTBEAT.requiredCapability)
        assertNull(PrivilegedRpcOp.REVOKE.requiredCapability)
        assertEquals(PrivilegedCapability.FAST_SCREENSHOT_MEMORY, PrivilegedRpcOp.SCREENSHOT.requiredCapability)
        assertEquals(PrivilegedCapability.INPUT_INJECTION, PrivilegedRpcOp.INPUT_TAP.requiredCapability)
        assertEquals(PrivilegedCapability.SECURE_INPUT_BYPASS, PrivilegedRpcOp.INPUT_TEXT.requiredCapability)
        assertEquals(PrivilegedCapability.TASK_MOVE_DISPLAY, PrivilegedRpcOp.MOVE_TASK_TO_DISPLAY.requiredCapability)
    }

    @Test
    fun virtualDisplayOpsSeamWorksWithFakeImplementation() {
        val fakePng = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47)
        val tasks = mutableListOf(
            PrivilegedTaskInfo(taskId = 42, displayId = 7, packageName = "com.example.demo", topActivity = "com.example.demo/.Main", visible = true),
        )
        val ops = object : PrivilegedVirtualDisplayOps {
            override fun activeTier() = PrivilegedTier.TIER_1_ROOT
            override fun isServerConnected() = true
            override fun injectTap(displayId: Int, x: Int, y: Int) =
                PrivilegedOpResult(ok = true, executor = "fake", extra = mapOf("d" to "$displayId", "x" to "$x", "y" to "$y"))
            override fun injectLongPress(displayId: Int, x: Int, y: Int, durationMs: Int) =
                PrivilegedOpResult(ok = true, executor = "fake")
            override fun injectSwipe(displayId: Int, x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Int) =
                PrivilegedOpResult(ok = true, executor = "fake")
            override fun injectKey(displayId: Int, keyCode: Int, metaState: Int) =
                PrivilegedOpResult(ok = true, executor = "fake")
            override fun injectText(displayId: Int, text: String) =
                PrivilegedOpResult(ok = true, executor = "fake")
            override fun captureDisplayPng(displayId: Int) = if (displayId == 7) fakePng else null
            override fun queryTopPackageOnDisplay(displayId: Int) = tasks.firstOrNull { it.displayId == displayId }?.packageName
            override fun queryTasks(displayId: Int?) = if (displayId == null) tasks.toList() else tasks.filter { it.displayId == displayId }
            override fun moveRootTaskToDisplay(taskId: Int, targetDisplayId: Int): PrivilegedOpResult {
                val idx = tasks.indexOfFirst { it.taskId == taskId }
                if (idx < 0) return PrivilegedOpResult(ok = false, code = "TASK_NOT_FOUND")
                tasks[idx] = tasks[idx].copy(displayId = targetDisplayId)
                return PrivilegedOpResult(ok = true, code = "MOVED")
            }
            override fun movePackageTaskToDisplay(sourceDisplayId: Int, packageName: String, targetDisplayId: Int): PrivilegedOpResult {
                val task = tasks.firstOrNull { it.displayId == sourceDisplayId && it.packageName == packageName }
                    ?: return PrivilegedOpResult(ok = false, code = "TASK_NOT_FOUND")
                return moveRootTaskToDisplay(task.taskId, targetDisplayId)
            }
        }

        assertEquals(PrivilegedTier.TIER_1_ROOT, ops.activeTier())
        assertTrue(ops.isServerConnected())
        assertTrue(ops.injectTap(7, 120, 240).ok)
        assertArrayEquals(fakePng, ops.captureDisplayPng(7))
        assertEquals("com.example.demo", ops.queryTopPackageOnDisplay(7))
        assertEquals(1, ops.queryTasks(7).size)
        assertTrue(ops.movePackageTaskToDisplay(7, "com.example.demo", 0).ok)
        assertEquals(0, ops.queryTasks(7).size)
        assertEquals(1, ops.queryTasks(0).size)
    }
}
