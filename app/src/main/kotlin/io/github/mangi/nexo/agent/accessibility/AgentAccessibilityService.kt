package io.github.mangi.nexo.agent.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Point
import android.graphics.Rect
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Display
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import io.github.mangi.nexo.agent.device.ScrollAmount
import io.github.mangi.nexo.agent.device.ScrollDirection
import io.github.mangi.nexo.agent.virtualdisplay.VirtualDisplayFocusObservation
import io.github.mangi.nexo.agent.virtualdisplay.VirtualDisplayGestureTarget
import io.github.mangi.nexo.agent.virtualdisplay.VirtualDisplayLease
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.locks.ReentrantLock
import org.json.JSONObject

open class AgentAccessibilityService : AccessibilityService() {

    internal val mainHandler = Handler(Looper.getMainLooper())
    internal val serviceToken = SERVICE_TOKENS.incrementAndGet()

    private val windowChangeLock = ReentrantLock()
    private val windowChanged = windowChangeLock.newCondition()
    private val windowContentGenerations = AccessibilityWindowGenerations()
    private val textWaitSignal = TextWaitSignal()

    private val cachedSnapshots = object : LinkedHashMap<String, NodeSnapshot>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, NodeSnapshot>?): Boolean = size > 12
    }

    internal val nodeCollector = AccessibilityNodeTreeCollector(this)
    internal val actionExecutor = AccessibilityActionExecutor(this, nodeCollector)
    internal val scrollEngine = AccessibilityScrollEngine(this, nodeCollector, actionExecutor)
    internal val screenshotCapturer = AccessibilityScreenshotCapturer(this)

    override fun onServiceConnected() {
        instance = this
        // ColorOS / Android 15+ may strip flags across process restarts; safely assert them after bind.
        runCatching {
            serviceInfo?.let { info ->
                val desired = AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS or
                    AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS
                if ((info.flags and desired) != desired) {
                    info.flags = info.flags or desired
                    serviceInfo = info
                }
            }
        }
        AgentAccessibilityHealth.onConnected(this)
        RootAccessibilityRecovery.markUserAuthorized(this)
        RootAccessibilityRecovery.clearPendingAfterUserConnection(this)
        runCatching { contentResolver.notifyChange(AgentAccessibilityBridge.stateUri(this), null) }
    }

    override fun onUnbind(intent: Intent?): Boolean {
        clearCurrentInstance(AccessibilityDisconnectReason.UNBOUND)
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        clearCurrentInstance(AccessibilityDisconnectReason.DESTROYED)
        scrollEngine.shutdown()
        super.onDestroy()
    }

    private fun clearCurrentInstance(reason: AccessibilityDisconnectReason) {
        if (instance === this) {
            instance = null
            AgentAccessibilityHealth.onDisconnected(this, reason)
            runCatching { contentResolver.notifyChange(AgentAccessibilityBridge.stateUri(this), null) }
        }
        synchronized(cachedSnapshots) { cachedSnapshots.clear() }
        scrollEngine.clearState()
        textWaitSignal.onChange(Display.DEFAULT_DISPLAY)
        signalWindowChanged()
    }

    internal fun isCurrentInstance(): Boolean = instance === this

    internal fun cacheSnapshot(snapshot: NodeSnapshot) {
        synchronized(cachedSnapshots) { cachedSnapshots[snapshot.id] = snapshot }
    }

    internal fun findCachedSnapshot(snapshotId: String): NodeSnapshot? =
        synchronized(cachedSnapshots) { cachedSnapshots[snapshotId] }

    internal fun windowContentGeneration(windowId: Int): Long =
        windowContentGenerations.generation(windowId)

    internal fun showGestureOverlayTap(x: Int, y: Int, longPress: Boolean, durationMs: Int) {
        if (longPress) io.github.mangi.nexo.agent.overlay.GestureIndicator.showLongPress(this, x, y, durationMs)
        else io.github.mangi.nexo.agent.overlay.GestureIndicator.showTap(this, x, y)
    }

    internal fun showGestureOverlaySwipe(x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Int) {
        io.github.mangi.nexo.agent.overlay.GestureIndicator.showSwipe(this, x1, y1, x2, y2, durationMs)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        when (event?.eventType) {
            AccessibilityEvent.TYPE_WINDOWS_CHANGED,
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
            -> {
                windowContentGenerations.bump(event.windowId)
                textWaitSignal.onChange(event.displayId)
                signalWindowChanged()
            }
            AccessibilityEvent.TYPE_VIEW_SCROLLED -> {
                windowContentGenerations.bump(event.windowId)
                textWaitSignal.onChange(event.displayId)
                scrollEngine.observeScrollEvent(event)
            }
            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED,
            AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED,
            AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED,
            -> {
                windowContentGenerations.bump(event.windowId)
                textWaitSignal.onChange(event.displayId)
            }
        }
    }

    override fun onInterrupt() = Unit

    fun captureNodeSnapshot(
        maxNodes: Int,
        displayId: Int = Display.DEFAULT_DISPLAY,
        cacheSnapshot: Boolean = true,
    ): NodeSnapshot? = nodeCollector.captureNodeSnapshot(maxNodes, displayId, cacheSnapshot)

    fun queryNodes(
        maxNodes: Int,
        displayId: Int = Display.DEFAULT_DISPLAY,
    ): List<UiNode> = captureNodeSnapshot(maxNodes, displayId, cacheSnapshot = false)?.nodes.orEmpty()

    internal fun queryMainText(query: TextWaitQuery, previous: Long?, waitMs: Long): TextWaitSample? =
        nodeCollector.queryMainText(query, previous, waitMs, textWaitSignal)

    internal fun displayChangeRevision(displayId: Int, previous: Long?, waitMs: Long): Long? =
        try {
            textWaitSignal.beforeScan(previous, waitMs, displayId)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            null
        }

    fun currentPackageName(displayId: Int = Display.DEFAULT_DISPLAY): String? =
        runCatching { nodeCollector.activeRootOnDisplay(displayId)?.packageName?.toString() }.getOrNull()

    internal fun observeApplicationWindowFocus(displayId: Int): VirtualDisplayFocusObservation = runCatching {
        val displayWindows = if (displayId == Display.DEFAULT_DISPLAY) {
            windows
        } else {
            windowsOnAllDisplays.get(displayId)
        } ?: return@runCatching VirtualDisplayFocusObservation.UNAVAILABLE
        if (displayWindows.any { it.type == AccessibilityWindowInfo.TYPE_APPLICATION && it.isFocused }) {
            VirtualDisplayFocusObservation.FOCUSED_APPLICATION_WINDOW
        } else {
            VirtualDisplayFocusObservation.NO_FOCUSED_APPLICATION_WINDOW
        }
    }.getOrDefault(VirtualDisplayFocusObservation.UNAVAILABLE)

    fun displaySize(displayId: Int = Display.DEFAULT_DISPLAY): Pair<Int, Int>? = runCatching {
        if (displayId != Display.DEFAULT_DISPLAY) {
            val dm = getSystemService(DisplayManager::class.java)
            val targetDisplay = dm?.getDisplay(displayId)
            if (targetDisplay != null) {
                val point = Point()
                @Suppress("DEPRECATION")
                targetDisplay.getRealSize(point)
                if (point.x > 0 && point.y > 0) return@runCatching point.x to point.y
            }
        }
        val windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val point = Point()
        @Suppress("DEPRECATION")
        windowManager.defaultDisplay.getRealSize(point)
        if (point.x > 0 && point.y > 0) point.x to point.y else null
    }.getOrNull()

    internal fun packageWindowVisibility(packageName: String): PackageWindowVisibility =
        runOnMainSync {
            val activeRoot = rootInActiveWindow
            if (activeRoot?.packageName?.toString() == packageName) {
                return@runOnMainSync PackageWindowVisibility.VISIBLE
            }
            var inspectedRoot = activeRoot != null
            var hasUnknownRelevantWindow = false
            for (window in windows.orEmpty()) {
                val root = window.root
                if (root == null) {
                    if (window.type == AccessibilityWindowInfo.TYPE_APPLICATION || window.isActive || window.isFocused) {
                        hasUnknownRelevantWindow = true
                    }
                    continue
                }
                inspectedRoot = true
                if (root.packageName?.toString() == packageName) {
                    return@runOnMainSync PackageWindowVisibility.VISIBLE
                }
            }
            if (inspectedRoot && !hasUnknownRelevantWindow) PackageWindowVisibility.GONE
            else PackageWindowVisibility.UNKNOWN
        } ?: PackageWindowVisibility.UNKNOWN

    fun awaitPackageWindowGone(
        packageName: String,
        timeoutMillis: Long = 1_000L,
        minimumWaitMillis: Long = 160L,
        stableMillis: Long = 80L,
    ): Boolean {
        if (Looper.myLooper() == Looper.getMainLooper()) return false
        val startedAt = SystemClock.elapsedRealtime()
        val deadline = startedAt + timeoutMillis.coerceIn(200L, 2_000L)
        var absentSince = 0L
        do {
            val now = SystemClock.elapsedRealtime()
            when (packageWindowVisibility(packageName)) {
                PackageWindowVisibility.VISIBLE, PackageWindowVisibility.UNKNOWN -> absentSince = 0L
                PackageWindowVisibility.GONE -> {
                    if (absentSince == 0L) absentSince = now
                    if (now - startedAt >= minimumWaitMillis && now - absentSince >= stableMillis) return true
                }
            }
            val remainingMillis = deadline - SystemClock.elapsedRealtime()
            if (remainingMillis > 0L) awaitWindowChanged(remainingMillis.coerceAtMost(WINDOW_POLL_FALLBACK_MS))
        } while (SystemClock.elapsedRealtime() < deadline)
        return false
    }

    internal fun clickNode(
        snapshot: NodeSnapshot,
        index: Int,
        expectedLease: VirtualDisplayLease? = null,
        verifyLeaseInProcess: Boolean = true,
    ): NodeActionResult = actionExecutor.clickNode(snapshot, index, expectedLease, verifyLeaseInProcess)

    internal fun longClickNode(
        snapshot: NodeSnapshot,
        index: Int,
        durationMs: Long,
        expectedLease: VirtualDisplayLease? = null,
        verifyLeaseInProcess: Boolean = true,
    ): NodeActionResult = actionExecutor.longClickNode(snapshot, index, durationMs, expectedLease, verifyLeaseInProcess)

    internal fun scrollNode(
        snapshot: NodeSnapshot,
        index: Int,
        direction: ScrollDirection,
        amount: ScrollAmount = ScrollAmount.PAGE,
        expectedLease: VirtualDisplayLease? = null,
        verifyLeaseInProcess: Boolean = true,
    ): ScrollActionResult = scrollEngine.scrollNode(snapshot, index, direction, amount, expectedLease, verifyLeaseInProcess)

    internal fun scrollCurrent(
        direction: ScrollDirection,
        amount: ScrollAmount = ScrollAmount.PAGE,
        displayId: Int = Display.DEFAULT_DISPLAY,
        expectedLease: VirtualDisplayLease? = null,
        verifyLeaseInProcess: Boolean = true,
    ): ScrollActionResult = scrollEngine.scrollCurrent(direction, amount, displayId, expectedLease, verifyLeaseInProcess)

    fun inputTextFocused(text: String, displayId: Int = Display.DEFAULT_DISPLAY): NodeActionResult =
        actionExecutor.inputTextFocused(text, displayId)

    fun setTextNode(
        snapshot: NodeSnapshot?,
        index: Int?,
        text: String,
        displayId: Int = Display.DEFAULT_DISPLAY,
    ): NodeActionResult = actionExecutor.setTextNode(snapshot, index, text, displayId)

    fun pasteText(text: String, displayId: Int = Display.DEFAULT_DISPLAY): NodeActionResult =
        actionExecutor.pasteText(text, displayId)

    fun imeEnter(displayId: Int = Display.DEFAULT_DISPLAY): NodeActionResult =
        actionExecutor.imeEnter(displayId)

    internal fun gestureTap(
        x: Float,
        y: Float,
        durationMs: Long = 50,
        displayId: Int = Display.DEFAULT_DISPLAY,
        expectedLease: VirtualDisplayLease? = null,
        manualTarget: VirtualDisplayGestureTarget? = null,
        verifyLeaseInProcess: Boolean = true,
    ): NodeActionResult = actionExecutor.gestureTap(
        x, y, durationMs, displayId, expectedLease, manualTarget, verifyLeaseInProcess,
    )

    internal fun gestureSwipe(
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        durationMs: Long,
        displayId: Int = Display.DEFAULT_DISPLAY,
        expectedLease: VirtualDisplayLease? = null,
        manualTarget: VirtualDisplayGestureTarget? = null,
        verifyLeaseInProcess: Boolean = true,
    ): NodeActionResult = actionExecutor.gestureSwipe(
        x1, y1, x2, y2, durationMs, displayId, expectedLease, manualTarget, verifyLeaseInProcess,
    )

    fun globalActionResult(name: String): NodeActionResult = actionExecutor.globalActionResult(name)

    fun globalAction(name: String): Boolean = globalActionResult(name).ok

    fun copyToClipboard(text: String): NodeActionResult = actionExecutor.copyToClipboard(text)

    fun readClipboard(): ClipboardReadResult = actionExecutor.readClipboard()

    fun statusJson(): JSONObject = JSONObject().put("available", true).put("package", currentPackageName().orEmpty())

    fun captureDisplayScreenshot(displayId: Int): ScreenshotCaptureResult =
        screenshotCapturer.captureDisplayScreenshot(displayId)

    fun captureScreenshotExcludingOverlays(
        excludedPackages: Set<String> = emptySet(),
        onWindowsSubmitted: (() -> Unit)? = null,
    ): ScreenshotCaptureResult = screenshotCapturer.captureScreenshotExcludingOverlays(excludedPackages, onWindowsSubmitted)

    private fun signalWindowChanged() {
        windowChangeLock.lock()
        try {
            windowChanged.signalAll()
        } finally {
            windowChangeLock.unlock()
        }
    }

    private fun awaitWindowChanged(timeoutMillis: Long) {
        windowChangeLock.lock()
        try {
            windowChanged.await(timeoutMillis, TimeUnit.MILLISECONDS)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        } finally {
            windowChangeLock.unlock()
        }
    }

    internal fun runNodeActionOnMainSync(block: () -> NodeActionResult): NodeActionResult =
        when (val result = callOnMainSync(block)) {
            is MainThreadCallResult.Completed -> result.value ?: NodeActionResult.failure("ACTION_FAILED", "无障碍动作执行异常")
            MainThreadCallResult.NOT_STARTED -> NodeActionResult.failure("SERVICE_TIMEOUT", "无障碍服务主线程无响应，动作未执行")
            MainThreadCallResult.OUTCOME_UNKNOWN -> NodeActionResult.outcomeUnknown()
        }

    internal fun <T> runOnMainSync(block: () -> T): T? =
        when (val result = callOnMainSync(block)) {
            is MainThreadCallResult.Completed -> result.value
            MainThreadCallResult.NOT_STARTED, MainThreadCallResult.OUTCOME_UNKNOWN -> null
        }

    internal fun <T> callOnMainSync(block: () -> T): MainThreadCallResult<T> {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            return try {
                MainThreadCallResult.Completed(block())
            } catch (_: Throwable) {
                MainThreadCallResult.OUTCOME_UNKNOWN
            }
        }
        val latch = CountDownLatch(1)
        val gate = MainThreadCallGate()
        var value: T? = null
        var failed = false
        val posted = mainHandler.post {
            if (gate.tryStart()) {
                try {
                    value = block()
                } catch (_: Throwable) {
                    failed = true
                } finally {
                    gate.finish()
                }
            }
            latch.countDown()
        }
        if (!posted) return MainThreadCallResult.NOT_STARTED
        val completed = try {
            latch.await(MAIN_SYNC_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            false
        }
        if (!completed) {
            return if (gate.cancelIfPending()) MainThreadCallResult.NOT_STARTED else MainThreadCallResult.OUTCOME_UNKNOWN
        }
        if (failed) return MainThreadCallResult.OUTCOME_UNKNOWN
        return MainThreadCallResult.Completed(value)
    }

    internal sealed interface MainThreadCallResult<out T> {
        data class Completed<T>(val value: T?) : MainThreadCallResult<T>
        data object NOT_STARTED : MainThreadCallResult<Nothing>
        data object OUTCOME_UNKNOWN : MainThreadCallResult<Nothing>
    }

    data class NodeActionResult(
        val ok: Boolean,
        val code: String = "",
        val message: String = "",
        val method: String = "",
        val clipboardWritten: Boolean = false,
        val verified: Boolean? = null,
    ) {
        companion object {
            fun success(method: String, verified: Boolean? = null): NodeActionResult =
                NodeActionResult(ok = true, method = method, verified = verified)

            fun failure(code: String, message: String): NodeActionResult =
                NodeActionResult(ok = false, code = code, message = message)

            fun outcomeUnknown(): NodeActionResult = failure(
                code = "ACTION_OUTCOME_UNKNOWN",
                message = "动作可能已执行，但系统未在时限内返回结果；请先重新观察，避免重复操作",
            )
        }
    }

    data class ScreenshotCaptureResult(
        val bitmap: Bitmap?,
        val complete: Boolean,
        val expectedWindows: Int,
        val capturedWindows: Int,
        val missingWindowIds: List<Int>,
        val failureCodes: Map<Int, Int>,
        val timedOut: Boolean,
        val criticalWindowMissing: Boolean,
    ) {
        val partial: Boolean get() = bitmap != null && !complete

        companion object {
            fun unavailable(): ScreenshotCaptureResult = ScreenshotCaptureResult(
                bitmap = null, complete = false, expectedWindows = 0, capturedWindows = 0,
                missingWindowIds = emptyList(), failureCodes = emptyMap(), timedOut = false, criticalWindowMissing = false,
            )

            fun blockedByUnknownWindow(expectedWindows: Int, windowIds: List<Int>): ScreenshotCaptureResult =
                ScreenshotCaptureResult(
                    bitmap = null, complete = false, expectedWindows = expectedWindows, capturedWindows = 0,
                    missingWindowIds = windowIds, failureCodes = emptyMap(), timedOut = false, criticalWindowMissing = true,
                )
        }
    }

    data class ClipboardReadResult(
        val ok: Boolean,
        val text: String = "",
        val code: String = "",
    ) {
        companion object {
            fun failure(code: String = "CLIPBOARD_UNAVAILABLE_OR_EMPTY"): ClipboardReadResult =
                ClipboardReadResult(ok = false, code = code)
        }
    }

    internal data class ScrollActionResult(
        val ok: Boolean,
        val direction: ScrollDirection,
        val moved: Boolean,
        val atBoundary: Boolean?,
        val code: String = "",
        val message: String = "",
        val method: String = "",
        val deltaX: Int? = null,
        val deltaY: Int? = null,
        val verifiedBy: String = "",
        val elapsedMs: Long = 0L,
        val targetIndex: Int? = null,
    ) {
        companion object {
            fun boundary(
                direction: ScrollDirection,
                method: String,
                targetIndex: Int?,
                elapsedMs: Long,
            ): ScrollActionResult = ScrollActionResult(
                ok = true, direction = direction, moved = false, atBoundary = true,
                method = method, verifiedBy = "action_list", elapsedMs = elapsedMs, targetIndex = targetIndex,
            )

            fun failure(
                direction: ScrollDirection,
                code: String,
                message: String,
                method: String = "",
                targetIndex: Int? = null,
                deltaX: Int? = null,
                deltaY: Int? = null,
                elapsedMs: Long = 0L,
            ): ScrollActionResult = ScrollActionResult(
                ok = false, direction = direction, moved = false, atBoundary = null,
                code = code, message = message, method = method,
                targetIndex = targetIndex, deltaX = deltaX, deltaY = deltaY, elapsedMs = elapsedMs,
            )
        }
    }

    class NodeSnapshot internal constructor(
        val id: String,
        internal val serviceToken: Long,
        val packageName: String,
        val windowId: Int,
        internal val contentGeneration: Long,
        val capturedAtElapsedMs: Long,
        val truncated: Boolean,
        internal val indexedNodes: List<IndexedNode>,
        val displayId: Int = Display.DEFAULT_DISPLAY,
        prebuiltNodes: List<UiNode>? = null,
    ) {
        val nodes: List<UiNode> = prebuiltNodes ?: indexedNodes.map(IndexedNode::toUiNode)

        internal fun hasUnambiguousIdentity(target: IndexedNode): Boolean {
            if (!target.hasStrongIdentity()) return false
            val hasUniqueId = target.uniqueId.isNotBlank()
            val matches = if (hasUniqueId) {
                indexedNodes.count { candidate -> candidate.uniqueId == target.uniqueId }
            } else {
                indexedNodes.count(target::sameSemanticIdentity)
            }
            return AccessibilityIdentityFreshnessPolicy.canBypassContentChange(
                hasUniqueId = hasUniqueId,
                snapshotTruncated = truncated,
                identityMatchCount = matches,
            )
        }
    }

    data class UiNode(
        val index: Int,
        val text: String,
        val desc: String,
        val className: String,
        val packageName: String,
        val viewId: String,
        val bounds: Rect,
        val clickable: Boolean,
        val longClickable: Boolean,
        val scrollable: Boolean,
        val focused: Boolean,
        val editable: Boolean,
        val password: Boolean,
        val enabled: Boolean,
        val checked: Boolean? = null,
        val selected: Boolean = false,
        val hint: String = "",
    )

    internal data class IndexedNode(
        val index: Int,
        val node: AccessibilityNodeInfo,
        val uniqueId: String,
        val windowId: Int,
        val text: String,
        val desc: String,
        val className: String,
        val packageName: String,
        val viewId: String,
        val bounds: Rect,
        val clickable: Boolean,
        val longClickable: Boolean,
        val scrollable: Boolean,
        val focused: Boolean,
        val editable: Boolean,
        val password: Boolean,
        val enabled: Boolean,
        val checked: Boolean?,
        val selected: Boolean,
        val hint: String,
        val clickTarget: NodeActionTarget?,
        val longClickTarget: NodeActionTarget?,
        val scrollTarget: NodeActionTarget?,
    ) {
        fun hasStrongIdentity(): Boolean = identity().strong

        fun sameSemanticIdentity(other: IndexedNode): Boolean =
            windowId == other.windowId && packageName == other.packageName &&
                className == other.className && viewId == other.viewId &&
                text == other.text && desc == other.desc

        fun identityMatches(refreshed: AccessibilityNodeInfo): Boolean =
            identity().matches(refreshed.toIdentity())

        private fun identity(): AccessibilityNodeIdentity = AccessibilityNodeIdentity(
            uniqueId, windowId, packageName, className, viewId, text, desc, password,
        )

        private fun AccessibilityNodeInfo.toIdentity(): AccessibilityNodeIdentity = AccessibilityNodeIdentity(
            uniqueId = uniqueId.orEmpty(),
            windowId = windowId,
            packageName = packageName?.toString().orEmpty(),
            className = className?.toString().orEmpty(),
            viewId = viewIdResourceName.orEmpty(),
            text = (if (isShowingHintText) "" else text?.toString().orEmpty()).take(120),
            description = contentDescription?.toString().orEmpty().take(120),
            password = isPassword,
        )

        fun toUiNode(): UiNode = UiNode(
            index, text, desc, className, packageName, viewId, bounds,
            clickable, longClickable, scrollable, focused, editable, password, enabled, checked, selected, hint,
        )
    }

    internal data class NodeActionTarget(
        val node: AccessibilityNodeInfo,
        val identity: AccessibilityNodeIdentity,
    ) {
        fun resolveFor(descendant: AccessibilityNodeInfo): AccessibilityNodeInfo? {
            if (!runCatching { node.refresh() }.getOrDefault(false)) return null
            if (!node.isVisibleToUser || !node.isEnabled) return null
            val refreshedIdentity = AccessibilityNodeIdentity(
                uniqueId = node.uniqueId.orEmpty(),
                windowId = node.windowId,
                packageName = node.packageName?.toString().orEmpty(),
                className = node.className?.toString().orEmpty(),
                viewId = node.viewIdResourceName.orEmpty(),
                text = node.text?.toString().orEmpty().take(120),
                description = node.contentDescription?.toString().orEmpty().take(120),
                password = node.isPassword,
            )
            if (!identity.matches(refreshedIdentity)) return null
            var current: AccessibilityNodeInfo? = descendant
            var depth = 0
            while (current != null && depth <= AccessibilityNodeTreeCollector.MAX_UI_TREE_DEPTH) {
                if (current == node) return node
                current = current.parent
                depth++
            }
            return null
        }

        companion object {
            fun capture(node: AccessibilityNodeInfo): NodeActionTarget = NodeActionTarget(
                node = node,
                identity = AccessibilityNodeIdentity(
                    uniqueId = node.uniqueId.orEmpty(),
                    windowId = node.windowId,
                    packageName = node.packageName?.toString().orEmpty(),
                    className = node.className?.toString().orEmpty(),
                    viewId = node.viewIdResourceName.orEmpty(),
                    text = node.text?.toString().orEmpty().take(120),
                    description = node.contentDescription?.toString().orEmpty().take(120),
                    password = node.isPassword,
                ),
            )
        }
    }

    companion object {
        private const val WINDOW_POLL_FALLBACK_MS = 80L
        private const val MAIN_SYNC_TIMEOUT_SECONDS = 3L
        private val SERVICE_TOKENS = AtomicLong(0)

        @Volatile
        private var instance: AgentAccessibilityService? = null

        fun current(): AgentAccessibilityService? = instance

        fun isAvailable(): Boolean = instance != null
    }
}
