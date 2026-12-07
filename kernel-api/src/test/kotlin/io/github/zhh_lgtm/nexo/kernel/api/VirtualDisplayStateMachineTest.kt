package io.github.zhh_lgtm.nexo.kernel.api

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VirtualDisplayStateMachineTest {

    @Test
    fun `default boot transitions Idle to Starting to RunningBackground silent Mode A`() {
        var now = 100L
        val sm = VirtualDisplayStateMachine(clockMs = { now })
        assertEquals(VirtualDisplayState.Idle, sm.current)
        assertFalse(sm.current.supportsVoice)

        val r1 = sm.dispatch(VirtualDisplayEvent.StartRequested(sessionId = "s-1", ownerRunId = "run-1", reason = "launch"))
        assertTrue(r1.accepted)
        assertTrue(sm.current is VirtualDisplayState.Starting)

        now = 250L
        val r2 = sm.dispatch(
            VirtualDisplayEvent.DisplayReady(
                sessionId = "s-1",
                ownerRunId = "run-1",
                displayId = 7,
                packageName = "com.example.shop",
                appName = "Shop",
                stepSummary = "打开商品页",
            ),
        )
        assertTrue(r2.accepted)
        val running = sm.current as VirtualDisplayState.RunningBackground
        assertEquals(VirtualDisplayMode.BACKGROUND_SILENT, running.mode)
        assertEquals(7, running.displayId)
        assertFalse(running.supportsVoice)
        assertEquals("打开商品页", running.stepSummary)
    }

    @Test
    fun `Mode A to Mode B expand takeover and one-tap ReturnToBackground roundtrip`() {
        val sm = VirtualDisplayStateMachine()
        sm.dispatch(VirtualDisplayEvent.StartRequested("s-1", "run-1"))
        sm.dispatch(VirtualDisplayEvent.DisplayReady("s-1", "run-1", 4, "com.demo.app", "Demo"))

        val expand = sm.dispatch(VirtualDisplayEvent.ExpandForUser(manualTakeover = false))
        assertTrue(expand.accepted)
        val expanded = sm.current as VirtualDisplayState.ExpandedForUser
        assertEquals(VirtualDisplayMode.EXPANDED_INTERACTIVE, expanded.mode)
        assertFalse(expanded.manualTakeover)

        val takeover = sm.dispatch(VirtualDisplayEvent.SetManualTakeover(true))
        assertTrue(takeover.accepted)
        assertTrue((sm.current as VirtualDisplayState.ExpandedForUser).manualTakeover)

        val ret = sm.dispatch(VirtualDisplayEvent.ReturnToBackground(stepSummary = "用户交还后台"))
        assertTrue(ret.accepted)
        val back = sm.current as VirtualDisplayState.RunningBackground
        assertEquals(VirtualDisplayMode.BACKGROUND_SILENT, back.mode)
        assertEquals("用户交还后台", back.stepSummary)
    }

    @Test
    fun `NeedsIntervention flow handles captcha payment login takeover and resolution`() {
        assertEquals(VirtualDisplayInterventionReason.CAPTCHA, VirtualDisplayInterventionReason.classify("请完成滑块验证"))
        assertEquals(VirtualDisplayInterventionReason.PAYMENT, VirtualDisplayInterventionReason.classify("payment confirmation"))
        assertEquals(VirtualDisplayInterventionReason.LOGIN, VirtualDisplayInterventionReason.classify("需要用户登录账号"))
        assertEquals(VirtualDisplayInterventionReason.SECURE_SCREEN, VirtualDisplayInterventionReason.classify("FLAG_SECURE blocked"))

        val sm = VirtualDisplayStateMachine()
        sm.dispatch(VirtualDisplayEvent.StartRequested("s-2", "run-2"))
        sm.dispatch(VirtualDisplayEvent.DisplayReady("s-2", "run-2", 9, "com.bank.app", "Bank"))

        val need = sm.dispatch(
            VirtualDisplayEvent.InterventionRequired(
                reason = VirtualDisplayInterventionReason.CAPTCHA,
                prompt = "请完成滑块验证后继续",
                handoffToMainSuggested = false,
            ),
        )
        assertTrue(need.accepted)
        val intervention = sm.current as VirtualDisplayState.NeedsIntervention
        assertEquals(VirtualDisplayMode.NEEDS_INTERVENTION, intervention.mode)
        assertEquals(VirtualDisplayInterventionReason.CAPTCHA, intervention.reason)

        val takeover = sm.dispatch(VirtualDisplayEvent.ExpandForUser())
        assertTrue(takeover.accepted)
        assertTrue((sm.current as VirtualDisplayState.ExpandedForUser).manualTakeover)

        val back = sm.dispatch(VirtualDisplayEvent.ReturnToBackground())
        assertTrue(back.accepted)
        assertTrue(sm.current is VirtualDisplayState.RunningBackground)

        // Direct InterventionResolved -> Mode A or Mode B.
        sm.dispatch(VirtualDisplayEvent.InterventionRequired(VirtualDisplayInterventionReason.PAYMENT, "确认支付"))
        val resolvedToExpanded = sm.dispatch(VirtualDisplayEvent.InterventionResolved(returnToBackground = false))
        assertTrue(resolvedToExpanded.accepted)
        assertFalse((sm.current as VirtualDisplayState.ExpandedForUser).manualTakeover)
    }

    @Test
    fun `illegal transitions are rejected with reason and preserve state`() {
        val sm = VirtualDisplayStateMachine()

        val idleExpand = sm.dispatch(VirtualDisplayEvent.ExpandForUser())
        assertFalse(idleExpand.accepted)
        assertNotNull(idleExpand.rejectionReason)
        assertEquals(VirtualDisplayState.Idle, sm.current)

        val idleReady = sm.dispatch(VirtualDisplayEvent.DisplayReady("s-1", "run-1", 3))
        assertFalse(idleReady.accepted)
        assertEquals(VirtualDisplayState.Idle, sm.current)

        // Idempotent release from Idle is accepted.
        assertTrue(sm.dispatch(VirtualDisplayEvent.Release("noop")).accepted)

        // Failed -> RunningBackground directly via DisplayReady is rejected.
        sm.dispatch(VirtualDisplayEvent.StartRequested("s-3", "run-3"))
        sm.dispatch(VirtualDisplayEvent.Fail("BRIDGE_DEAD", "process exited", recoveryAttempt = 1, recoverable = true))
        assertTrue(sm.current is VirtualDisplayState.Failed)
        val badReady = sm.dispatch(VirtualDisplayEvent.DisplayReady("s-3", "run-3", 5))
        assertFalse(badReady.accepted)
        assertTrue(sm.current is VirtualDisplayState.Failed)

        // Recoverable Failed -> StartRequested succeeds with incremented recoveryAttempt.
        val retry = sm.dispatch(VirtualDisplayEvent.StartRequested("s-3", "run-3", "retry"))
        assertTrue(retry.accepted)
        assertEquals(2, (sm.current as VirtualDisplayState.Starting).recoveryAttempt)

        // Non-recoverable Failed rejects StartRequested and RecoveryStarted, only allows Release.
        sm.dispatch(VirtualDisplayEvent.Fail("FATAL", "unrecoverable", recoverable = false))
        assertFalse(sm.dispatch(VirtualDisplayEvent.StartRequested("s-3", "run-3")).accepted)
        assertFalse(sm.dispatch(VirtualDisplayEvent.RecoveryStarted(3)).accepted)
        assertTrue(sm.dispatch(VirtualDisplayEvent.Release("cleanup")).accepted)
        assertEquals(VirtualDisplayState.Idle, sm.current)
    }

    @Test
    fun `history audit ring stays bounded at maxHistorySize`() {
        val sm = VirtualDisplayStateMachine(maxHistorySize = 4)
        sm.dispatch(VirtualDisplayEvent.StartRequested("s-1", "r-1"))
        sm.dispatch(VirtualDisplayEvent.DisplayReady("s-1", "r-1", 2))
        repeat(10) { idx ->
            sm.dispatch(VirtualDisplayEvent.StepUpdated(stepSummary = "step-$idx"))
        }
        val history = sm.history()
        assertEquals(4, history.size)
        assertEquals(12L, history.last().sequence)
    }
}
