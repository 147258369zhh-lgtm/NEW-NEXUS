package io.github.zhh_lgtm.nexo.kernel.api

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** High-level presentation mode of the virtual display session. */
enum class VirtualDisplayMode {
    NONE,
    BACKGROUND_SILENT,
    EXPANDED_INTERACTIVE,
    NEEDS_INTERVENTION,
    FAILED,
}

/** Explicit reasons requiring user intervention on a virtual display session. */
enum class VirtualDisplayInterventionReason(val wireName: String) {
    CAPTCHA("captcha"),
    PAYMENT("payment"),
    LOGIN("login"),
    SECURE_SCREEN("secure_screen"),
    MANUAL_CONFIRMATION("manual_confirmation"),
    OTHER("other"),
    ;

    companion object {
        fun classify(rawReason: String?): VirtualDisplayInterventionReason {
            val normalized = rawReason.orEmpty().trim().lowercase()
            if (normalized.isEmpty()) return MANUAL_CONFIRMATION
            return when {
                listOf("captcha", "verify", "验证", "拼图", "滑块").any(normalized::contains) -> CAPTCHA
                listOf("pay", "checkout", "transfer", "支付", "付款", "转账").any(normalized::contains) -> PAYMENT
                listOf("login", "signin", "sign_in", "auth", "登录", "账号", "密码").any(normalized::contains) -> LOGIN
                listOf("secure", "flag_secure", "protected", "安全键盘", "防截屏").any(normalized::contains) -> SECURE_SCREEN
                listOf("confirm", "approve", "manual", "确认", "人工").any(normalized::contains) -> MANUAL_CONFIRMATION
                else -> OTHER
            }
        }
    }
}

/**
 * Explicit 6-state virtual display lifecycle & interaction state machine.
 *
 * Mode A ([RunningBackground]) is the default silent background bar (ZERO voice controls).
 * Mode B ([ExpandedForUser]) is full-screen live preview / manual takeover with one-tap return.
 */
sealed interface VirtualDisplayState {
    val stateName: String
    val mode: VirtualDisplayMode
    val sessionId: String
    val ownerRunId: String
    val displayId: Int?
    val isActiveDisplay: Boolean
    val supportsVoice: Boolean get() = false

    data object Idle : VirtualDisplayState {
        override val stateName = "Idle"
        override val mode = VirtualDisplayMode.NONE
        override val sessionId = ""
        override val ownerRunId = ""
        override val displayId: Int? = null
        override val isActiveDisplay = false
    }

    data class Starting(
        override val sessionId: String,
        override val ownerRunId: String = "",
        val recoveryAttempt: Int = 0,
        val reason: String = "",
    ) : VirtualDisplayState {
        override val stateName = "Starting"
        override val mode = VirtualDisplayMode.BACKGROUND_SILENT
        override val displayId: Int? = null
        override val isActiveDisplay = false
    }

    data class RunningBackground(
        override val sessionId: String,
        override val ownerRunId: String = "",
        override val displayId: Int,
        val packageName: String = "",
        val appName: String = "",
        val stepSummary: String = "",
        val surfacePaused: Boolean = false,
    ) : VirtualDisplayState {
        override val stateName = "RunningBackground"
        override val mode = VirtualDisplayMode.BACKGROUND_SILENT
        override val isActiveDisplay = true
    }

    data class ExpandedForUser(
        override val sessionId: String,
        override val ownerRunId: String = "",
        override val displayId: Int,
        val packageName: String = "",
        val appName: String = "",
        val manualTakeover: Boolean = false,
        val surfacePaused: Boolean = false,
        val stepSummary: String = "",
    ) : VirtualDisplayState {
        override val stateName = "ExpandedForUser"
        override val mode = VirtualDisplayMode.EXPANDED_INTERACTIVE
        override val isActiveDisplay = true
    }

    data class NeedsIntervention(
        override val sessionId: String,
        override val ownerRunId: String = "",
        override val displayId: Int,
        val reason: VirtualDisplayInterventionReason,
        val prompt: String = "",
        val packageName: String = "",
        val appName: String = "",
        val handoffToMainSuggested: Boolean = false,
    ) : VirtualDisplayState {
        override val stateName = "NeedsIntervention"
        override val mode = VirtualDisplayMode.NEEDS_INTERVENTION
        override val isActiveDisplay = true
    }

    data class Failed(
        override val sessionId: String = "",
        override val ownerRunId: String = "",
        val code: String = "",
        val detail: String = "",
        val recoveryAttempt: Int = 0,
        val recoverable: Boolean = true,
    ) : VirtualDisplayState {
        override val stateName = "Failed"
        override val mode = VirtualDisplayMode.FAILED
        override val displayId: Int? = null
        override val isActiveDisplay = false
    }
}

sealed interface VirtualDisplayEvent {
    val eventName: String

    data class StartRequested(val sessionId: String, val ownerRunId: String = "", val reason: String = "") : VirtualDisplayEvent {
        override val eventName = "StartRequested"
    }

    data class DisplayReady(
        val sessionId: String,
        val ownerRunId: String = "",
        val displayId: Int,
        val packageName: String = "",
        val appName: String = "",
        val stepSummary: String = "",
    ) : VirtualDisplayEvent {
        override val eventName = "DisplayReady"
    }

    data class StepUpdated(
        val packageName: String? = null,
        val appName: String? = null,
        val stepSummary: String? = null,
        val ownerRunId: String? = null,
    ) : VirtualDisplayEvent {
        override val eventName = "StepUpdated"
    }

    data class SurfacePauseChanged(val paused: Boolean) : VirtualDisplayEvent {
        override val eventName = "SurfacePauseChanged"
    }

    data class ExpandForUser(val manualTakeover: Boolean = false) : VirtualDisplayEvent {
        override val eventName = "ExpandForUser"
    }

    data class SetManualTakeover(val enabled: Boolean) : VirtualDisplayEvent {
        override val eventName = "SetManualTakeover"
    }

    data class ReturnToBackground(val stepSummary: String? = null) : VirtualDisplayEvent {
        override val eventName = "ReturnToBackground"
    }

    data class InterventionRequired(
        val reason: VirtualDisplayInterventionReason,
        val prompt: String = "",
        val handoffToMainSuggested: Boolean = false,
        val packageName: String? = null,
        val appName: String? = null,
    ) : VirtualDisplayEvent {
        override val eventName = "InterventionRequired"
    }

    data class InterventionResolved(val returnToBackground: Boolean = true, val stepSummary: String? = null) : VirtualDisplayEvent {
        override val eventName = "InterventionResolved"
    }

    data class RecoveryStarted(val recoveryAttempt: Int, val reason: String = "") : VirtualDisplayEvent {
        override val eventName = "RecoveryStarted"
    }

    data class Fail(val code: String, val detail: String = "", val recoveryAttempt: Int = 0, val recoverable: Boolean = true) : VirtualDisplayEvent {
        override val eventName = "Fail"
    }

    data class Release(val reason: String = "") : VirtualDisplayEvent {
        override val eventName = "Release"
    }
}

data class VirtualDisplayTransitionResult(
    val accepted: Boolean,
    val previous: VirtualDisplayState,
    val current: VirtualDisplayState,
    val event: VirtualDisplayEvent,
    val rejectionReason: String? = null,
)

data class VirtualDisplayTransitionRecord(
    val sequence: Long,
    val timestampMs: Long,
    val fromState: String,
    val event: String,
    val toState: String,
    val accepted: Boolean,
    val rejectionReason: String? = null,
)

/**
 * Pure-Kotlin deterministic 6-state machine enforcing legal virtual display transitions
 * and recording a bounded audit ring of recent transitions.
 */
class VirtualDisplayStateMachine(
    private val clockMs: () -> Long = System::currentTimeMillis,
    private val maxHistorySize: Int = DEFAULT_MAX_HISTORY,
) {
    init {
        require(maxHistorySize > 0) { "maxHistorySize must be positive" }
    }

    private val lock = Any()
    private val mutableState = MutableStateFlow<VirtualDisplayState>(VirtualDisplayState.Idle)
    private val ring = ArrayDeque<VirtualDisplayTransitionRecord>(maxHistorySize)
    private var sequence: Long = 0L

    val state: StateFlow<VirtualDisplayState> = mutableState.asStateFlow()
    val current: VirtualDisplayState get() = mutableState.value

    fun dispatch(event: VirtualDisplayEvent): VirtualDisplayTransitionResult = synchronized(lock) {
        val prev = mutableState.value
        val eval = reduce(prev, event)
        if (eval.accepted) mutableState.value = eval.nextState
        val next = mutableState.value
        if (ring.size >= maxHistorySize) ring.removeFirst()
        ring.addLast(
            VirtualDisplayTransitionRecord(
                sequence = ++sequence,
                timestampMs = clockMs(),
                fromState = prev.stateName,
                event = event.eventName,
                toState = next.stateName,
                accepted = eval.accepted,
                rejectionReason = eval.rejectionReason,
            ),
        )
        VirtualDisplayTransitionResult(eval.accepted, prev, next, event, eval.rejectionReason)
    }

    fun history(): List<VirtualDisplayTransitionRecord> = synchronized(lock) { ring.toList() }

    private data class Eval(val accepted: Boolean, val nextState: VirtualDisplayState, val rejectionReason: String? = null)
    private fun ok(next: VirtualDisplayState) = Eval(true, next)
    private fun no(cur: VirtualDisplayState, reason: String) = Eval(false, cur, reason)

    private fun reduce(cur: VirtualDisplayState, ev: VirtualDisplayEvent): Eval = when (cur) {
        is VirtualDisplayState.Idle -> when (ev) {
            is VirtualDisplayEvent.StartRequested -> ok(VirtualDisplayState.Starting(ev.sessionId, ev.ownerRunId, 0, ev.reason))
            is VirtualDisplayEvent.Release -> ok(VirtualDisplayState.Idle)
            else -> no(cur, "Illegal transition ${ev.eventName} from Idle")
        }

        is VirtualDisplayState.Starting -> when (ev) {
            is VirtualDisplayEvent.DisplayReady -> ok(
                VirtualDisplayState.RunningBackground(
                    sessionId = ev.sessionId.ifBlank { cur.sessionId },
                    ownerRunId = ev.ownerRunId.ifBlank { cur.ownerRunId },
                    displayId = ev.displayId,
                    packageName = ev.packageName,
                    appName = ev.appName,
                    stepSummary = ev.stepSummary,
                ),
            )
            is VirtualDisplayEvent.Fail -> ok(
                VirtualDisplayState.Failed(cur.sessionId, cur.ownerRunId, ev.code, ev.detail, maxOf(cur.recoveryAttempt, ev.recoveryAttempt), ev.recoverable),
            )
            is VirtualDisplayEvent.Release -> ok(VirtualDisplayState.Idle)
            else -> no(cur, "Illegal transition ${ev.eventName} from Starting")
        }

        is VirtualDisplayState.RunningBackground -> when (ev) {
            is VirtualDisplayEvent.StepUpdated -> ok(
                cur.copy(
                    packageName = ev.packageName ?: cur.packageName,
                    appName = ev.appName ?: cur.appName,
                    stepSummary = ev.stepSummary ?: cur.stepSummary,
                    ownerRunId = ev.ownerRunId ?: cur.ownerRunId,
                ),
            )
            is VirtualDisplayEvent.SurfacePauseChanged -> ok(cur.copy(surfacePaused = ev.paused))
            is VirtualDisplayEvent.ExpandForUser -> ok(
                VirtualDisplayState.ExpandedForUser(cur.sessionId, cur.ownerRunId, cur.displayId, cur.packageName, cur.appName, ev.manualTakeover, cur.surfacePaused, cur.stepSummary),
            )
            is VirtualDisplayEvent.SetManualTakeover -> if (ev.enabled) {
                ok(VirtualDisplayState.ExpandedForUser(cur.sessionId, cur.ownerRunId, cur.displayId, cur.packageName, cur.appName, true, cur.surfacePaused, cur.stepSummary))
            } else {
                no(cur, "SetManualTakeover(false) requires ExpandedForUser state")
            }
            is VirtualDisplayEvent.InterventionRequired -> ok(
                VirtualDisplayState.NeedsIntervention(cur.sessionId, cur.ownerRunId, cur.displayId, ev.reason, ev.prompt, ev.packageName ?: cur.packageName, ev.appName ?: cur.appName, ev.handoffToMainSuggested),
            )
            is VirtualDisplayEvent.RecoveryStarted -> ok(VirtualDisplayState.Starting(cur.sessionId, cur.ownerRunId, ev.recoveryAttempt, ev.reason))
            is VirtualDisplayEvent.Fail -> ok(VirtualDisplayState.Failed(cur.sessionId, cur.ownerRunId, ev.code, ev.detail, ev.recoveryAttempt, ev.recoverable))
            is VirtualDisplayEvent.Release -> ok(VirtualDisplayState.Idle)
            else -> no(cur, "Illegal transition ${ev.eventName} from RunningBackground")
        }

        is VirtualDisplayState.ExpandedForUser -> when (ev) {
            is VirtualDisplayEvent.StepUpdated -> ok(
                cur.copy(
                    packageName = ev.packageName ?: cur.packageName,
                    appName = ev.appName ?: cur.appName,
                    stepSummary = ev.stepSummary ?: cur.stepSummary,
                    ownerRunId = ev.ownerRunId ?: cur.ownerRunId,
                ),
            )
            is VirtualDisplayEvent.SurfacePauseChanged -> ok(cur.copy(surfacePaused = ev.paused))
            is VirtualDisplayEvent.SetManualTakeover -> ok(cur.copy(manualTakeover = ev.enabled))
            is VirtualDisplayEvent.ReturnToBackground -> ok(
                VirtualDisplayState.RunningBackground(cur.sessionId, cur.ownerRunId, cur.displayId, cur.packageName, cur.appName, ev.stepSummary ?: cur.stepSummary, cur.surfacePaused),
            )
            is VirtualDisplayEvent.InterventionRequired -> ok(
                VirtualDisplayState.NeedsIntervention(cur.sessionId, cur.ownerRunId, cur.displayId, ev.reason, ev.prompt, ev.packageName ?: cur.packageName, ev.appName ?: cur.appName, ev.handoffToMainSuggested),
            )
            is VirtualDisplayEvent.RecoveryStarted -> ok(VirtualDisplayState.Starting(cur.sessionId, cur.ownerRunId, ev.recoveryAttempt, ev.reason))
            is VirtualDisplayEvent.Fail -> ok(VirtualDisplayState.Failed(cur.sessionId, cur.ownerRunId, ev.code, ev.detail, ev.recoveryAttempt, ev.recoverable))
            is VirtualDisplayEvent.Release -> ok(VirtualDisplayState.Idle)
            else -> no(cur, "Illegal transition ${ev.eventName} from ExpandedForUser")
        }

        is VirtualDisplayState.NeedsIntervention -> when (ev) {
            is VirtualDisplayEvent.ExpandForUser -> ok(
                VirtualDisplayState.ExpandedForUser(cur.sessionId, cur.ownerRunId, cur.displayId, cur.packageName, cur.appName, manualTakeover = true),
            )
            is VirtualDisplayEvent.SetManualTakeover -> if (ev.enabled) {
                ok(VirtualDisplayState.ExpandedForUser(cur.sessionId, cur.ownerRunId, cur.displayId, cur.packageName, cur.appName, manualTakeover = true))
            } else {
                no(cur, "SetManualTakeover(false) is illegal from NeedsIntervention")
            }
            is VirtualDisplayEvent.InterventionResolved -> if (ev.returnToBackground) {
                ok(VirtualDisplayState.RunningBackground(cur.sessionId, cur.ownerRunId, cur.displayId, cur.packageName, cur.appName, ev.stepSummary ?: ""))
            } else {
                ok(VirtualDisplayState.ExpandedForUser(cur.sessionId, cur.ownerRunId, cur.displayId, cur.packageName, cur.appName, manualTakeover = false, stepSummary = ev.stepSummary ?: ""))
            }
            is VirtualDisplayEvent.ReturnToBackground -> ok(
                VirtualDisplayState.RunningBackground(cur.sessionId, cur.ownerRunId, cur.displayId, cur.packageName, cur.appName, ev.stepSummary ?: ""),
            )
            is VirtualDisplayEvent.RecoveryStarted -> ok(VirtualDisplayState.Starting(cur.sessionId, cur.ownerRunId, ev.recoveryAttempt, ev.reason))
            is VirtualDisplayEvent.Fail -> ok(VirtualDisplayState.Failed(cur.sessionId, cur.ownerRunId, ev.code, ev.detail, ev.recoveryAttempt, ev.recoverable))
            is VirtualDisplayEvent.Release -> ok(VirtualDisplayState.Idle)
            else -> no(cur, "Illegal transition ${ev.eventName} from NeedsIntervention")
        }

        is VirtualDisplayState.Failed -> when (ev) {
            is VirtualDisplayEvent.StartRequested -> if (cur.recoverable) {
                ok(VirtualDisplayState.Starting(ev.sessionId, ev.ownerRunId, cur.recoveryAttempt + 1, ev.reason))
            } else {
                no(cur, "Failed state is not recoverable")
            }
            is VirtualDisplayEvent.RecoveryStarted -> if (cur.recoverable) {
                ok(VirtualDisplayState.Starting(cur.sessionId, cur.ownerRunId, maxOf(cur.recoveryAttempt + 1, ev.recoveryAttempt), ev.reason))
            } else {
                no(cur, "Failed state is not recoverable")
            }
            is VirtualDisplayEvent.Release -> ok(VirtualDisplayState.Idle)
            else -> no(cur, "Illegal transition ${ev.eventName} from Failed")
        }
    }

    companion object {
        const val DEFAULT_MAX_HISTORY = 16
    }
}
