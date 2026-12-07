package io.github.mangi.nexo.ui.navigation

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.SuspendingPointerInputModifierNode
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.dp
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.navigationevent.NavigationEventDispatcher
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.LocalNavigationEventDispatcherOwner
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import kotlin.math.abs
import top.yukonga.miuix.kmp.nav.transition.NavSwipeDirection

/**
 * Tracks entry-scoped local subpage back handlers so both system back and Miuix's
 * in-app swipe-dismiss respect innermost [EntryBackHandler] registrations before
 * popping a top-level [top.yukonga.miuix.kmp.nav.core.NavDisplay] route.
 */
@Stable
internal class SubpageBackRegistry {
    internal class Registration(
        val dispatcher: NavigationEventDispatcher?,
        var enabled: Boolean,
        var onBack: () -> Unit,
    ) {
        fun isActive(): Boolean {
            if (!enabled) return false
            val owner = dispatcher ?: return true
            return runCatching { owner.isEnabled }.getOrDefault(false)
        }
    }

    private val entries = mutableStateListOf<Registration>()
    private var version by mutableIntStateOf(0)

    fun register(registration: Registration) {
        entries.add(registration)
        version++
    }

    fun unregister(registration: Registration) {
        if (entries.remove(registration)) {
            version++
        }
    }

    fun notifyStateChanged() {
        version++
    }

    fun hasActiveHandler(): Boolean {
        // Read snapshot state so callers inside derivedStateOf re-evaluate on state/lifecycle transitions.
        val snapshotVersion = version
        if (snapshotVersion < 0 || entries.isEmpty()) return false
        for (i in entries.lastIndex downTo 0) {
            if (entries[i].isActive()) return true
        }
        return false
    }

    fun dispatchTopBack(): Boolean {
        for (i in entries.lastIndex downTo 0) {
            val entry = entries[i]
            if (entry.isActive()) {
                entry.onBack()
                return true
            }
        }
        return false
    }
}

internal val LocalSubpageBackRegistry = staticCompositionLocalOf<SubpageBackRegistry?> { null }

/** Uses the current Miuix entry's dispatcher, not an activity-wide callback that may
 * still be enabled while another entry is transitioning in front of it. */
@Composable
internal fun EntryBackHandler(enabled: Boolean = true, onBack: () -> Unit) {
    val state = rememberNavigationEventState(NavigationEventInfo.None)
    NavigationBackHandler(state = state, isBackEnabled = enabled, onBackCompleted = onBack)

    val registry = LocalSubpageBackRegistry.current ?: return
    val dispatcher = LocalNavigationEventDispatcherOwner.current?.navigationEventDispatcher
    val lifecycleOwner = LocalLifecycleOwner.current
    val registration = remember(registry, dispatcher) {
        SubpageBackRegistry.Registration(
            dispatcher = dispatcher,
            enabled = enabled,
            onBack = onBack,
        )
    }
    SideEffect {
        registration.onBack = onBack
        if (registration.enabled != enabled) {
            registration.enabled = enabled
            registry.notifyStateChanged()
        }
    }
    DisposableEffect(registry, registration) {
        registry.register(registration)
        onDispose { registry.unregister(registration) }
    }
    DisposableEffect(registry, lifecycleOwner) {
        val observer = LifecycleEventObserver { _, _ -> registry.notifyStateChanged() }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
}

/**
 * In-app swipe-back recognizer active only while a local 3rd-level subpage owns back navigation
 * (when NavDisplay's own route-level swipeDismiss is temporarily suspended).
 * Observes unconsumed drags on [PointerEventPass.Final] so sliders, horizontal lists, and row
 * swipes inside the subpage always keep first refusal.
 */
internal fun Modifier.subpageSwipeBack(
    enabled: Boolean,
    direction: NavSwipeDirection,
    onCommit: () -> Unit,
): Modifier {
    if (!enabled || (direction != NavSwipeDirection.LeftToRight && direction != NavSwipeDirection.RightToLeft)) {
        return this
    }
    return this.then(SubpageSwipeBackElement(direction = direction, onCommit = onCommit))
}

private data class SubpageSwipeBackElement(
    val direction: NavSwipeDirection,
    val onCommit: () -> Unit,
) : ModifierNodeElement<SubpageSwipeBackNode>() {
    override fun create(): SubpageSwipeBackNode = SubpageSwipeBackNode(direction, onCommit)
    override fun update(node: SubpageSwipeBackNode) {
        val directionChanged = node.direction != direction
        node.direction = direction
        node.onCommit = onCommit
        if (directionChanged) {
            node.resetGesture()
        }
    }
    override fun InspectorInfo.inspectableProperties() {
        name = "subpageSwipeBack"
        properties["direction"] = direction
    }
}

private class SubpageSwipeBackNode(
    var direction: NavSwipeDirection,
    var onCommit: () -> Unit,
) : DelegatingNode() {
    private val pointerInputNode = delegate(
        SuspendingPointerInputModifierNode {
            val commitDistancePx = 72.dp.toPx()
            val flickDistancePx = 32.dp.toPx()
            val flickVelocityPx = 420.dp.toPx()
            val dismissSign = if (direction == NavSwipeDirection.LeftToRight) 1f else -1f
            val touchSlop = viewConfiguration.touchSlop
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Final)
                val velocityTracker = VelocityTracker()
                velocityTracker.addPosition(down.uptimeMillis, down.position)
                var totalDx = 0f
                var totalDy = 0f
                var tracking = false
                var childOwned = false
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Final)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) {
                        if (tracking && !childOwned) {
                            val axisTravel = dismissSign * totalDx
                            val axisVelocity = dismissSign * velocityTracker.calculateVelocity().x
                            if (axisTravel >= commitDistancePx || (axisTravel >= flickDistancePx && axisVelocity >= flickVelocityPx)) {
                                onCommit()
                            }
                        }
                        break
                    }
                    if (event.changes.any { it.id != down.id && it.pressed }) {
                        tracking = false
                        break
                    }
                    val delta = change.positionChange()
                    if (delta.x != 0f || delta.y != 0f) {
                        if (change.isConsumed && !tracking) {
                            childOwned = true
                            break
                        }
                        totalDx += delta.x
                        totalDy += delta.y
                        velocityTracker.addPosition(change.uptimeMillis, change.position)
                        if (!tracking) {
                            val axisTravel = dismissSign * totalDx
                            if (abs(totalDy) > touchSlop && abs(totalDy) >= abs(totalDx)) {
                                break
                            }
                            if (axisTravel < -touchSlop) {
                                break
                            }
                            if (axisTravel > touchSlop && abs(totalDx) > abs(totalDy) * 1.35f) {
                                tracking = true
                            }
                        }
                    }
                }
            }
        },
    )

    fun resetGesture() {
        pointerInputNode.resetPointerInputHandler()
    }
}
