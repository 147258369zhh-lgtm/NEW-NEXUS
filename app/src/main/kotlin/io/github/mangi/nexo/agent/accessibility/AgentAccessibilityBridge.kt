package io.github.mangi.nexo.agent.accessibility

import io.github.mangi.nexo.agent.runtime.DeviceExecutionChannel
import io.github.mangi.nexo.agent.runtime.DeviceExecutionStage
import io.github.mangi.nexo.agent.runtime.RuntimeInvocationScope
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Rect
import android.net.Uri
import android.os.Binder
import android.os.IBinder
import android.os.Parcel
import android.view.Display
import io.github.mangi.nexo.agent.device.ScrollAmount
import io.github.mangi.nexo.agent.device.ScrollDirection
import io.github.mangi.nexo.agent.virtualdisplay.CanvasRoutingPolicy
import io.github.mangi.nexo.agent.virtualdisplay.VirtualDisplayController
import io.github.mangi.nexo.agent.virtualdisplay.VirtualDisplayFocusObservation
import io.github.mangi.nexo.agent.virtualdisplay.VirtualDisplayGestureTarget
import io.github.mangi.nexo.agent.virtualdisplay.VirtualDisplayLease
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

internal data class TextWaitSample(val revision: Long, val allowShellFallback: Boolean, val match: AgentAccessibilityService.UiNode?)

internal interface AgentAccessibilityClient {
    fun queryMainText(query: TextWaitQuery, previous: Long?, waitMs: Long): TextWaitSample?
    fun displayChangeRevision(displayId: Int, previous: Long?, waitMs: Long): Long?
    fun currentPackageName(displayId: Int = Display.DEFAULT_DISPLAY): String?
    fun displaySize(displayId: Int = Display.DEFAULT_DISPLAY): Pair<Int, Int>?
    fun observeApplicationWindowFocus(displayId: Int): VirtualDisplayFocusObservation
    fun packageWindowVisibility(packageName: String): PackageWindowVisibility
    fun awaitPackageWindowGone(
        packageName: String,
        timeoutMillis: Long = 1_000L,
        minimumWaitMillis: Long = 160L,
        stableMillis: Long = 80L,
    ): Boolean

    fun captureNodeSnapshot(maxNodes: Int, displayId: Int = Display.DEFAULT_DISPLAY): AgentAccessibilityService.NodeSnapshot?
    fun queryNodes(maxNodes: Int, displayId: Int = Display.DEFAULT_DISPLAY): List<AgentAccessibilityService.UiNode>

    fun clickNode(
        snapshot: AgentAccessibilityService.NodeSnapshot,
        index: Int,
        expectedLease: VirtualDisplayLease? = null,
    ): AgentAccessibilityService.NodeActionResult

    fun longClickNode(
        snapshot: AgentAccessibilityService.NodeSnapshot,
        index: Int,
        durationMs: Long,
        expectedLease: VirtualDisplayLease? = null,
    ): AgentAccessibilityService.NodeActionResult

    fun scrollNode(
        snapshot: AgentAccessibilityService.NodeSnapshot,
        index: Int,
        direction: ScrollDirection,
        amount: ScrollAmount = ScrollAmount.PAGE,
        expectedLease: VirtualDisplayLease? = null,
    ): AgentAccessibilityService.ScrollActionResult

    fun scrollCurrent(
        direction: ScrollDirection,
        amount: ScrollAmount = ScrollAmount.PAGE,
        displayId: Int = Display.DEFAULT_DISPLAY,
        expectedLease: VirtualDisplayLease? = null,
    ): AgentAccessibilityService.ScrollActionResult

    fun inputTextFocused(text: String, displayId: Int = Display.DEFAULT_DISPLAY): AgentAccessibilityService.NodeActionResult
    fun setTextNode(
        snapshot: AgentAccessibilityService.NodeSnapshot?,
        index: Int?,
        text: String,
        displayId: Int = Display.DEFAULT_DISPLAY,
    ): AgentAccessibilityService.NodeActionResult

    fun pasteText(text: String, displayId: Int = Display.DEFAULT_DISPLAY): AgentAccessibilityService.NodeActionResult
    fun imeEnter(displayId: Int = Display.DEFAULT_DISPLAY): AgentAccessibilityService.NodeActionResult

    fun gestureTap(
        x: Float,
        y: Float,
        durationMs: Long = 50L,
        displayId: Int = Display.DEFAULT_DISPLAY,
        expectedLease: VirtualDisplayLease? = null,
        manualTarget: VirtualDisplayGestureTarget? = null,
    ): AgentAccessibilityService.NodeActionResult

    fun gestureSwipe(
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        durationMs: Long,
        displayId: Int = Display.DEFAULT_DISPLAY,
        expectedLease: VirtualDisplayLease? = null,
        manualTarget: VirtualDisplayGestureTarget? = null,
    ): AgentAccessibilityService.NodeActionResult

    fun globalActionResult(name: String): AgentAccessibilityService.NodeActionResult
    fun copyToClipboard(text: String): AgentAccessibilityService.NodeActionResult
    fun readClipboard(): AgentAccessibilityService.ClipboardReadResult
    fun captureDisplayScreenshot(displayId: Int): AgentAccessibilityService.ScreenshotCaptureResult
    fun captureScreenshotExcludingOverlays(
        excludedPackages: Set<String> = emptySet(),
        onWindowsSubmitted: (() -> Unit)? = null,
    ): AgentAccessibilityService.ScreenshotCaptureResult

    fun showGestureTap(x: Int, y: Int, longPress: Boolean = false, durationMs: Int = 500)
    fun showGestureSwipe(x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Int)
}

internal class LocalAccessibilityClient(
    private val service: AgentAccessibilityService,
) : AgentAccessibilityClient {
    private inline fun <T> trace(action: () -> T): T {
        RuntimeInvocationScope.recordDeviceExecution(DeviceExecutionChannel.ACCESSIBILITY, DeviceExecutionStage.SERVICE_ENTERED)
        return action().also {
            RuntimeInvocationScope.recordDeviceExecution(DeviceExecutionChannel.ACCESSIBILITY, DeviceExecutionStage.REPLY_RECEIVED)
        }
    }

    override fun currentPackageName(displayId: Int): String? = trace { service.currentPackageName(displayId) }
    override fun displaySize(displayId: Int): Pair<Int, Int>? = trace { service.displaySize(displayId) }
    override fun observeApplicationWindowFocus(displayId: Int): VirtualDisplayFocusObservation =
        trace { service.observeApplicationWindowFocus(displayId) }

    override fun packageWindowVisibility(packageName: String): PackageWindowVisibility =
        trace { service.packageWindowVisibility(packageName) }

    override fun awaitPackageWindowGone(
        packageName: String,
        timeoutMillis: Long,
        minimumWaitMillis: Long,
        stableMillis: Long,
    ): Boolean = trace { service.awaitPackageWindowGone(packageName, timeoutMillis, minimumWaitMillis, stableMillis) }

    override fun captureNodeSnapshot(maxNodes: Int, displayId: Int): AgentAccessibilityService.NodeSnapshot? =
        trace { service.captureNodeSnapshot(maxNodes, displayId) }

    override fun queryNodes(maxNodes: Int, displayId: Int): List<AgentAccessibilityService.UiNode> =
        trace { service.queryNodes(maxNodes, displayId) }

    override fun queryMainText(query: TextWaitQuery, previous: Long?, waitMs: Long): TextWaitSample? =
        trace { service.queryMainText(query, previous, waitMs) }

    override fun displayChangeRevision(displayId: Int, previous: Long?, waitMs: Long): Long? =
        trace { service.displayChangeRevision(displayId, previous, waitMs) }

    override fun clickNode(
        snapshot: AgentAccessibilityService.NodeSnapshot,
        index: Int,
        expectedLease: VirtualDisplayLease?,
    ): AgentAccessibilityService.NodeActionResult = trace { service.clickNode(snapshot, index, expectedLease) }

    override fun longClickNode(
        snapshot: AgentAccessibilityService.NodeSnapshot,
        index: Int,
        durationMs: Long,
        expectedLease: VirtualDisplayLease?,
    ): AgentAccessibilityService.NodeActionResult = trace { service.longClickNode(snapshot, index, durationMs, expectedLease) }

    override fun scrollNode(
        snapshot: AgentAccessibilityService.NodeSnapshot,
        index: Int,
        direction: ScrollDirection,
        amount: ScrollAmount,
        expectedLease: VirtualDisplayLease?,
    ): AgentAccessibilityService.ScrollActionResult = trace { service.scrollNode(snapshot, index, direction, amount, expectedLease) }

    override fun scrollCurrent(
        direction: ScrollDirection,
        amount: ScrollAmount,
        displayId: Int,
        expectedLease: VirtualDisplayLease?,
    ): AgentAccessibilityService.ScrollActionResult = trace { service.scrollCurrent(direction, amount, displayId, expectedLease) }

    override fun inputTextFocused(text: String, displayId: Int): AgentAccessibilityService.NodeActionResult =
        trace { service.inputTextFocused(text, displayId) }

    override fun setTextNode(
        snapshot: AgentAccessibilityService.NodeSnapshot?,
        index: Int?,
        text: String,
        displayId: Int,
    ): AgentAccessibilityService.NodeActionResult = trace { service.setTextNode(snapshot, index, text, displayId) }

    override fun pasteText(text: String, displayId: Int): AgentAccessibilityService.NodeActionResult =
        trace { service.pasteText(text, displayId) }

    override fun imeEnter(displayId: Int): AgentAccessibilityService.NodeActionResult =
        trace { service.imeEnter(displayId) }

    override fun gestureTap(
        x: Float,
        y: Float,
        durationMs: Long,
        displayId: Int,
        expectedLease: VirtualDisplayLease?,
        manualTarget: VirtualDisplayGestureTarget?,
    ): AgentAccessibilityService.NodeActionResult =
        trace { service.gestureTap(x, y, durationMs, displayId, expectedLease, manualTarget) }

    override fun gestureSwipe(
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        durationMs: Long,
        displayId: Int,
        expectedLease: VirtualDisplayLease?,
        manualTarget: VirtualDisplayGestureTarget?,
    ): AgentAccessibilityService.NodeActionResult =
        trace { service.gestureSwipe(x1, y1, x2, y2, durationMs, displayId, expectedLease, manualTarget) }

    override fun globalActionResult(name: String): AgentAccessibilityService.NodeActionResult =
        trace { service.globalActionResult(name) }

    override fun copyToClipboard(text: String): AgentAccessibilityService.NodeActionResult =
        trace { service.copyToClipboard(text) }

    override fun readClipboard(): AgentAccessibilityService.ClipboardReadResult = trace { service.readClipboard() }

    override fun captureDisplayScreenshot(displayId: Int): AgentAccessibilityService.ScreenshotCaptureResult =
        trace { service.captureDisplayScreenshot(displayId) }

    override fun captureScreenshotExcludingOverlays(
        excludedPackages: Set<String>,
        onWindowsSubmitted: (() -> Unit)?,
    ): AgentAccessibilityService.ScreenshotCaptureResult =
        trace { service.captureScreenshotExcludingOverlays(excludedPackages, onWindowsSubmitted) }

    override fun showGestureTap(x: Int, y: Int, longPress: Boolean, durationMs: Int) {
        service.showGestureOverlayTap(x, y, longPress, durationMs)
    }

    override fun showGestureSwipe(x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Int) {
        service.showGestureOverlaySwipe(x1, y1, x2, y2, durationMs)
    }
}

/**
 * Pure JSON serialization helpers shared between the `:accessibility` Binder server and main-process client.
 */
internal object AgentAccessibilityBridgeCodec {
    fun encodeNodeActionResult(r: AgentAccessibilityService.NodeActionResult): JSONObject = JSONObject()
        .put("ok", r.ok)
        .put("code", r.code)
        .put("message", r.message)
        .put("method", r.method)
        .put("clipboardWritten", r.clipboardWritten)
        .apply { r.verified?.let { put("verified", it) } }

    fun decodeNodeActionResult(o: JSONObject): AgentAccessibilityService.NodeActionResult =
        AgentAccessibilityService.NodeActionResult(
            ok = o.optBoolean("ok", false),
            code = o.optString("code"),
            message = o.optString("message"),
            method = o.optString("method"),
            clipboardWritten = o.optBoolean("clipboardWritten", false),
            verified = if (o.has("verified") && !o.isNull("verified")) o.optBoolean("verified") else null,
        )

    fun encodeScrollActionResult(r: AgentAccessibilityService.ScrollActionResult): JSONObject = JSONObject()
        .put("ok", r.ok)
        .put("direction", r.direction.name)
        .put("moved", r.moved)
        .put("code", r.code)
        .put("message", r.message)
        .put("method", r.method)
        .put("verifiedBy", r.verifiedBy)
        .put("elapsedMs", r.elapsedMs)
        .apply {
            r.atBoundary?.let { put("atBoundary", it) }
            r.deltaX?.let { put("deltaX", it) }
            r.deltaY?.let { put("deltaY", it) }
            r.targetIndex?.let { put("targetIndex", it) }
        }

    fun decodeScrollActionResult(o: JSONObject): AgentAccessibilityService.ScrollActionResult =
        AgentAccessibilityService.ScrollActionResult(
            ok = o.optBoolean("ok", false),
            direction = runCatching { ScrollDirection.valueOf(o.optString("direction")) }
                .getOrDefault(ScrollDirection.DOWN),
            moved = o.optBoolean("moved", false),
            atBoundary = if (o.has("atBoundary") && !o.isNull("atBoundary")) o.optBoolean("atBoundary") else null,
            code = o.optString("code"),
            message = o.optString("message"),
            method = o.optString("method"),
            deltaX = if (o.has("deltaX") && !o.isNull("deltaX")) o.optInt("deltaX") else null,
            deltaY = if (o.has("deltaY") && !o.isNull("deltaY")) o.optInt("deltaY") else null,
            verifiedBy = o.optString("verifiedBy"),
            elapsedMs = o.optLong("elapsedMs", 0L),
            targetIndex = if (o.has("targetIndex") && !o.isNull("targetIndex")) o.optInt("targetIndex") else null,
        )

    fun encodeClipboardResult(r: AgentAccessibilityService.ClipboardReadResult): JSONObject = JSONObject()
        .put("ok", r.ok)
        .put("text", r.text)
        .put("code", r.code)

    fun decodeClipboardResult(o: JSONObject): AgentAccessibilityService.ClipboardReadResult =
        AgentAccessibilityService.ClipboardReadResult(
            ok = o.optBoolean("ok", false),
            text = o.optString("text"),
            code = o.optString("code"),
        )

    fun encodeUiNode(n: AgentAccessibilityService.UiNode): JSONObject = JSONObject()
        .put("index", n.index)
        .put("text", n.text)
        .put("desc", n.desc)
        .put("className", n.className)
        .put("packageName", n.packageName)
        .put("viewId", n.viewId)
        .put("left", n.bounds.left)
        .put("top", n.bounds.top)
        .put("right", n.bounds.right)
        .put("bottom", n.bounds.bottom)
        .put("clickable", n.clickable)
        .put("longClickable", n.longClickable)
        .put("scrollable", n.scrollable)
        .put("focused", n.focused)
        .put("editable", n.editable)
        .put("password", n.password)
        .put("enabled", n.enabled)
        .put("selected", n.selected)
        .put("hint", n.hint)
        .apply { n.checked?.let { put("checked", it) } }

    fun decodeUiNode(o: JSONObject): AgentAccessibilityService.UiNode =
        AgentAccessibilityService.UiNode(
            index = o.getInt("index"),
            text = o.optString("text"),
            desc = o.optString("desc"),
            className = o.optString("className"),
            packageName = o.optString("packageName"),
            viewId = o.optString("viewId"),
            bounds = Rect(o.optInt("left"), o.optInt("top"), o.optInt("right"), o.optInt("bottom")),
            clickable = o.optBoolean("clickable"),
            longClickable = o.optBoolean("longClickable"),
            scrollable = o.optBoolean("scrollable"),
            focused = o.optBoolean("focused"),
            editable = o.optBoolean("editable"),
            password = o.optBoolean("password"),
            enabled = o.optBoolean("enabled"),
            checked = if (o.has("checked") && !o.isNull("checked")) o.optBoolean("checked") else null,
            selected = o.optBoolean("selected"),
            hint = o.optString("hint"),
        )

    fun encodeSnapshot(s: AgentAccessibilityService.NodeSnapshot): JSONObject = JSONObject()
        .put("id", s.id)
        .put("serviceToken", s.serviceToken)
        .put("packageName", s.packageName)
        .put("windowId", s.windowId)
        .put("contentGeneration", s.contentGeneration)
        .put("capturedAtElapsedMs", s.capturedAtElapsedMs)
        .put("truncated", s.truncated)
        .put("displayId", s.displayId)
        .put("nodes", JSONArray().apply { s.nodes.forEach { put(encodeUiNode(it)) } })

    fun decodeSnapshot(o: JSONObject): AgentAccessibilityService.NodeSnapshot {
        val arr = o.optJSONArray("nodes") ?: JSONArray()
        val nodes = buildList(arr.length()) {
            for (i in 0 until arr.length()) {
                arr.optJSONObject(i)?.let { add(decodeUiNode(it)) }
            }
        }
        return AgentAccessibilityService.NodeSnapshot(
            id = o.getString("id"),
            serviceToken = o.optLong("serviceToken", 0L),
            packageName = o.optString("packageName"),
            windowId = o.optInt("windowId", 0),
            contentGeneration = o.optLong("contentGeneration", 0L),
            capturedAtElapsedMs = o.optLong("capturedAtElapsedMs", 0L),
            truncated = o.optBoolean("truncated", false),
            indexedNodes = emptyList(),
            displayId = o.optInt("displayId", Display.DEFAULT_DISPLAY),
            prebuiltNodes = nodes,
        )
    }

    fun encodeScreenshotMeta(
        r: AgentAccessibilityService.ScreenshotCaptureResult,
        pngPath: String?,
    ): JSONObject = JSONObject()
        .put("pngPath", pngPath ?: "")
        .put("complete", r.complete)
        .put("expectedWindows", r.expectedWindows)
        .put("capturedWindows", r.capturedWindows)
        .put("missingWindowIds", JSONArray(r.missingWindowIds))
        .put(
            "failureCodes",
            JSONObject().apply { r.failureCodes.forEach { (k, v) -> put(k.toString(), v) } },
        )
        .put("timedOut", r.timedOut)
        .put("criticalWindowMissing", r.criticalWindowMissing)

    fun decodeScreenshotResult(
        o: JSONObject,
        bitmap: Bitmap?,
    ): AgentAccessibilityService.ScreenshotCaptureResult {
        val missing = buildList {
            val arr = o.optJSONArray("missingWindowIds") ?: JSONArray()
            for (i in 0 until arr.length()) add(arr.optInt(i))
        }
        val codes = linkedMapOf<Int, Int>()
        o.optJSONObject("failureCodes")?.let { fc ->
            val keys = fc.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                k.toIntOrNull()?.let { id -> codes[id] = fc.optInt(k) }
            }
        }
        return AgentAccessibilityService.ScreenshotCaptureResult(
            bitmap = bitmap,
            complete = o.optBoolean("complete", false) && (bitmap != null || !o.optBoolean("complete")),
            expectedWindows = o.optInt("expectedWindows", 0),
            capturedWindows = o.optInt("capturedWindows", 0),
            missingWindowIds = missing,
            failureCodes = codes,
            timedOut = o.optBoolean("timedOut", false),
            criticalWindowMissing = o.optBoolean("criticalWindowMissing", false),
        )
    }

    fun encodeHistory(h: AccessibilityConnectionHistory): JSONObject = JSONObject()
        .put("connected", h.connected)
        .put("disconnectCount", h.disconnectCount)
        .apply {
            h.lastConnectedAtMs?.let { put("lastConnectedAtMs", it) }
            h.lastDisconnectedAtMs?.let { put("lastDisconnectedAtMs", it) }
            h.connectionBootCount?.let { put("connectionBootCount", it) }
            h.lastDisconnectReason?.let { put("lastDisconnectReason", it.name) }
        }

    fun decodeHistory(o: JSONObject): AccessibilityConnectionHistory = AccessibilityConnectionHistory(
        connected = o.optBoolean("connected", false),
        lastConnectedAtMs = if (o.has("lastConnectedAtMs") && !o.isNull("lastConnectedAtMs")) o.optLong("lastConnectedAtMs") else null,
        lastDisconnectedAtMs = if (o.has("lastDisconnectedAtMs") && !o.isNull("lastDisconnectedAtMs")) o.optLong("lastDisconnectedAtMs") else null,
        connectionBootCount = if (o.has("connectionBootCount") && !o.isNull("connectionBootCount")) o.optInt("connectionBootCount") else null,
        disconnectCount = o.optInt("disconnectCount", 0),
        lastDisconnectReason = o.optString("lastDisconnectReason").takeIf { it.isNotBlank() }
            ?.let { runCatching { AccessibilityDisconnectReason.valueOf(it) }.getOrNull() },
    )
}

/**
 * Coordinates cross-process access to [AgentAccessibilityService] (which lives in `:accessibility`).
 * Calls remain zero-overhead in-process whenever [AgentAccessibilityService.current] is non-null.
 */
internal object AgentAccessibilityBridge {
    const val METHOD_GET_BINDER = "get_binder"
    const val KEY_BINDER = "binder"
    const val DESCRIPTOR = "io.github.mangi.nexo.agent.accessibility.Bridge"
    const val TRANSACT_CALL = IBinder.FIRST_CALL_TRANSACTION

    @Volatile
    private var hostContext: Context? = null

    @Volatile
    private var cachedBinder: IBinder? = null

    private val lock = Any()

    fun authority(context: Context): String = "${context.packageName}.accessibility.bridge"

    fun bridgeUri(context: Context): Uri = Uri.parse("content://${authority(context)}")

    // Fixed notification URI shared across processes for ContentObserver registration.
    val STATE_URI: Uri = Uri.parse("content://io.github.zhh_lgtm.nexo.accessibility.bridge/state/changed")

    fun stateUri(context: Context): Uri = Uri.parse("content://${authority(context)}/state/changed")

    fun initHostContext(context: Context) {
        hostContext = context.applicationContext
    }

    fun hostContextOrNull(): Context? = hostContext

    fun isAvailable(context: Context? = hostContext): Boolean {
        if (AgentAccessibilityService.isAvailable()) return true
        val ctx = context?.applicationContext ?: hostContext ?: return false
        if (AgentAccessibilityHealth.configured(ctx) == false) return false
        val reply = transactRaw(ctx, JSONObject().put("op", "ping")) ?: return false
        return reply.optBoolean("available", false)
    }

    fun client(context: Context? = hostContext): AgentAccessibilityClient? {
        AgentAccessibilityService.current()?.let { return LocalAccessibilityClient(it) }
        val ctx = context?.applicationContext ?: hostContext ?: return null
        if (!isAvailable(ctx)) return null
        return RemoteAccessibilityClient(ctx)
    }

    fun healthHistory(context: Context? = hostContext): AccessibilityConnectionHistory? {
        if (AgentAccessibilityService.current() != null) return AgentAccessibilityHealth.history.value
        val ctx = context?.applicationContext ?: hostContext ?: return null
        if (AgentAccessibilityHealth.configured(ctx) == false) return null
        val reply = transactRaw(ctx, JSONObject().put("op", "health_history")) ?: return null
        val obj = reply.optJSONObject("history") ?: return null
        return AgentAccessibilityBridgeCodec.decodeHistory(obj)
    }

    internal fun clearCachedBinder() {
        synchronized(lock) { cachedBinder = null }
    }

    internal fun transact(context: Context, payload: JSONObject): JSONObject {
        return transactRaw(context, payload, observeDeviceExecution = true)
            ?: JSONObject().put("ok", false).put("error", "ACCESSIBILITY_BRIDGE_UNAVAILABLE")
    }

    private fun transactRaw(context: Context, payload: JSONObject, observeDeviceExecution: Boolean = false): JSONObject? {
        val binder = resolveBinder(context) ?: return null
        val input = Parcel.obtain()
        val output = Parcel.obtain()
        return try {
            input.writeInterfaceToken(DESCRIPTOR)
            input.writeString(payload.toString())
            if (observeDeviceExecution) {
                RuntimeInvocationScope.recordDeviceExecution(DeviceExecutionChannel.ACCESSIBILITY, DeviceExecutionStage.REQUEST_STARTED)
            }
            if (!binder.transact(TRANSACT_CALL, input, output, 0)) {
                clearCachedBinder()
                return null
            }
            output.readException()
            val raw = output.readString() ?: return null
            JSONObject(raw).also {
                if (observeDeviceExecution) {
                    RuntimeInvocationScope.recordDeviceExecution(DeviceExecutionChannel.ACCESSIBILITY, DeviceExecutionStage.REPLY_RECEIVED)
                }
            }
        } catch (_: Throwable) {
            clearCachedBinder()
            null
        } finally {
            input.recycle()
            output.recycle()
        }
    }

    private fun resolveBinder(context: Context): IBinder? {
        synchronized(lock) {
            cachedBinder?.takeIf { it.isBinderAlive }?.let { return it }
        }
        val bundle = runCatching {
            context.contentResolver.call(bridgeUri(context), METHOD_GET_BINDER, null, null)
        }.getOrNull() ?: return null
        val binder = bundle.getBinder(KEY_BINDER) ?: return null
        synchronized(lock) {
            cachedBinder = binder
            runCatching {
                binder.linkToDeath({ synchronized(lock) { if (cachedBinder === binder) cachedBinder = null } }, 0)
            }
        }
        return binder
    }
}

private class RemoteAccessibilityClient(
    private val context: Context,
) : AgentAccessibilityClient {
    private fun call(op: String, build: JSONObject.() -> Unit = {}): JSONObject =
        AgentAccessibilityBridge.transact(context, JSONObject().put("op", op).apply(build))

    private fun missingActionReceipt(displayId: Int, code: String): AgentAccessibilityService.NodeActionResult =
        if (CanvasRoutingPolicy.isVirtualDisplay(displayId)) AgentAccessibilityService.NodeActionResult.outcomeUnknown()
        else AgentAccessibilityService.NodeActionResult.failure(code, "无障碍连接已断开")

    private fun missingScrollReceipt(displayId: Int, direction: ScrollDirection, index: Int? = null): AgentAccessibilityService.ScrollActionResult {
        val receipt = missingActionReceipt(displayId, "ACCESSIBILITY_DISCONNECTED")
        return AgentAccessibilityService.ScrollActionResult.failure(direction, receipt.code, receipt.message, targetIndex = index)
    }

    private inline fun <T> withLeaseGuard(
        displayId: Int,
        expectedLease: VirtualDisplayLease?,
        manualTarget: VirtualDisplayGestureTarget? = null,
        staleResult: () -> T,
        noinline rpc: () -> T,
    ): T {
        if (manualTarget != null) {
            if (manualTarget.lease.displayId != displayId || manualTarget.lease != expectedLease) return staleResult()
            var out: T? = null
            val ok = VirtualDisplayController.dispatchIfManualTargetCurrent(manualTarget) {
                out = rpc()
            }
            return if (ok) out ?: staleResult() else staleResult()
        }
        if (CanvasRoutingPolicy.isVirtualDisplay(displayId)) {
            var out: T? = null
            val ok = VirtualDisplayController.dispatchIfLeaseCurrent(expectedLease) {
                out = rpc()
            }
            return if (ok) out ?: staleResult() else staleResult()
        }
        return rpc()
    }

    override fun currentPackageName(displayId: Int): String? {
        val res = call("currentPackageName") { put("displayId", displayId) }
        return res.optString("value").takeIf { it.isNotBlank() && !res.isNull("value") }
    }

    override fun displaySize(displayId: Int): Pair<Int, Int>? {
        val res = call("displaySize") { put("displayId", displayId) }
        if (!res.optBoolean("present", false)) return null
        return res.getInt("width") to res.getInt("height")
    }

    override fun observeApplicationWindowFocus(displayId: Int): VirtualDisplayFocusObservation {
        val res = call("observeApplicationWindowFocus") { put("displayId", displayId) }
        return runCatching { VirtualDisplayFocusObservation.valueOf(res.optString("value")) }
            .getOrDefault(VirtualDisplayFocusObservation.UNAVAILABLE)
    }

    override fun packageWindowVisibility(packageName: String): PackageWindowVisibility {
        val res = call("packageWindowVisibility") { put("packageName", packageName) }
        return runCatching { PackageWindowVisibility.valueOf(res.optString("value")) }
            .getOrDefault(PackageWindowVisibility.UNKNOWN)
    }

    override fun awaitPackageWindowGone(
        packageName: String,
        timeoutMillis: Long,
        minimumWaitMillis: Long,
        stableMillis: Long,
    ): Boolean {
        val res = call("awaitPackageWindowGone") {
            put("packageName", packageName)
            put("timeoutMillis", timeoutMillis)
            put("minimumWaitMillis", minimumWaitMillis)
            put("stableMillis", stableMillis)
        }
        return res.optBoolean("value", false)
    }

    override fun captureNodeSnapshot(maxNodes: Int, displayId: Int): AgentAccessibilityService.NodeSnapshot? {
        val res = call("captureNodeSnapshot") {
            put("maxNodes", maxNodes)
            put("displayId", displayId)
        }
        val snap = res.optJSONObject("snapshot") ?: return null
        return AgentAccessibilityBridgeCodec.decodeSnapshot(snap)
    }

    override fun queryNodes(maxNodes: Int, displayId: Int): List<AgentAccessibilityService.UiNode> {
        val res = call("captureNodeSnapshot") {
            put("maxNodes", maxNodes)
            put("displayId", displayId)
            put("cacheSnapshot", false)
        }
        val snap = res.optJSONObject("snapshot") ?: return emptyList()
        return AgentAccessibilityBridgeCodec.decodeSnapshot(snap).nodes
    }

    override fun queryMainText(query: TextWaitQuery, previous: Long?, waitMs: Long): TextWaitSample? {
        val res = call("queryMainText") {
            put("text", query.text)
            put("includeDesc", query.includeDesc)
            put("matchMode", query.matchMode)
            previous?.let { put("previous", it) }
            put("waitMs", waitMs)
        }
        if (!res.has("revision")) return null
        return TextWaitSample(res.getLong("revision"), res.getBoolean("allowShellFallback"),
            res.optJSONObject("match")?.let(AgentAccessibilityBridgeCodec::decodeUiNode))
    }

    override fun displayChangeRevision(displayId: Int, previous: Long?, waitMs: Long): Long? {
        val res = call("displayChangeRevision") {
            put("displayId", displayId)
            previous?.let { put("previous", it) }
            put("waitMs", waitMs)
        }
        return if (res.has("revision")) res.getLong("revision") else null
    }

    override fun clickNode(
        snapshot: AgentAccessibilityService.NodeSnapshot,
        index: Int,
        expectedLease: VirtualDisplayLease?,
    ): AgentAccessibilityService.NodeActionResult = withLeaseGuard(
        displayId = snapshot.displayId,
        expectedLease = expectedLease,
        staleResult = ::leaseExpiredNodeResult,
        rpc = {
            val res = call("clickNode") {
                put("snapshotId", snapshot.id)
                put("index", index)
            }
            res.optJSONObject("result")?.let(AgentAccessibilityBridgeCodec::decodeNodeActionResult)
                ?: missingActionReceipt(snapshot.displayId, "ACCESSIBILITY_DISCONNECTED")
        },
    )

    override fun longClickNode(
        snapshot: AgentAccessibilityService.NodeSnapshot,
        index: Int,
        durationMs: Long,
        expectedLease: VirtualDisplayLease?,
    ): AgentAccessibilityService.NodeActionResult = withLeaseGuard(
        displayId = snapshot.displayId,
        expectedLease = expectedLease,
        staleResult = ::leaseExpiredNodeResult,
        rpc = {
            val res = call("longClickNode") {
                put("snapshotId", snapshot.id)
                put("index", index)
                put("durationMs", durationMs)
            }
            res.optJSONObject("result")?.let(AgentAccessibilityBridgeCodec::decodeNodeActionResult)
                ?: missingActionReceipt(snapshot.displayId, "ACCESSIBILITY_DISCONNECTED")
        },
    )

    override fun scrollNode(
        snapshot: AgentAccessibilityService.NodeSnapshot,
        index: Int,
        direction: ScrollDirection,
        amount: ScrollAmount,
        expectedLease: VirtualDisplayLease?,
    ): AgentAccessibilityService.ScrollActionResult = withLeaseGuard(
        displayId = snapshot.displayId,
        expectedLease = expectedLease,
        staleResult = { leaseExpiredScrollResult(direction, index) },
        rpc = {
            val res = call("scrollNode") {
                put("snapshotId", snapshot.id)
                put("index", index)
                put("direction", direction.name)
                put("amount", amount.name)
            }
            res.optJSONObject("result")?.let(AgentAccessibilityBridgeCodec::decodeScrollActionResult)
                ?: missingScrollReceipt(snapshot.displayId, direction, index)
        },
    )

    override fun scrollCurrent(
        direction: ScrollDirection,
        amount: ScrollAmount,
        displayId: Int,
        expectedLease: VirtualDisplayLease?,
    ): AgentAccessibilityService.ScrollActionResult = withLeaseGuard(
        displayId = displayId,
        expectedLease = expectedLease,
        staleResult = { leaseExpiredScrollResult(direction, null) },
        rpc = {
            val res = call("scrollCurrent") {
                put("direction", direction.name)
                put("amount", amount.name)
                put("displayId", displayId)
            }
            res.optJSONObject("result")?.let(AgentAccessibilityBridgeCodec::decodeScrollActionResult)
                ?: missingScrollReceipt(displayId, direction)
        },
    )

    override fun inputTextFocused(text: String, displayId: Int): AgentAccessibilityService.NodeActionResult {
        val res = call("inputTextFocused") {
            put("text", text)
            put("displayId", displayId)
        }
        return res.optJSONObject("result")?.let(AgentAccessibilityBridgeCodec::decodeNodeActionResult)
            ?: missingActionReceipt(displayId, "ACCESSIBILITY_DISCONNECTED")
    }

    override fun setTextNode(
        snapshot: AgentAccessibilityService.NodeSnapshot?,
        index: Int?,
        text: String,
        displayId: Int,
    ): AgentAccessibilityService.NodeActionResult {
        val res = call("setTextNode") {
            if (snapshot != null) put("snapshotId", snapshot.id)
            if (index != null) put("index", index)
            put("text", text)
            put("displayId", snapshot?.displayId ?: displayId)
        }
        return res.optJSONObject("result")?.let(AgentAccessibilityBridgeCodec::decodeNodeActionResult)
            ?: missingActionReceipt(snapshot?.displayId ?: displayId, "ACCESSIBILITY_DISCONNECTED")
    }

    override fun pasteText(text: String, displayId: Int): AgentAccessibilityService.NodeActionResult {
        val res = call("pasteText") {
            put("text", text)
            put("displayId", displayId)
        }
        return res.optJSONObject("result")?.let(AgentAccessibilityBridgeCodec::decodeNodeActionResult)
            ?: missingActionReceipt(displayId, "ACCESSIBILITY_DISCONNECTED")
    }

    override fun imeEnter(displayId: Int): AgentAccessibilityService.NodeActionResult {
        val res = call("imeEnter") { put("displayId", displayId) }
        return res.optJSONObject("result")?.let(AgentAccessibilityBridgeCodec::decodeNodeActionResult)
            ?: missingActionReceipt(displayId, "ACCESSIBILITY_DISCONNECTED")
    }

    override fun gestureTap(
        x: Float,
        y: Float,
        durationMs: Long,
        displayId: Int,
        expectedLease: VirtualDisplayLease?,
        manualTarget: VirtualDisplayGestureTarget?,
    ): AgentAccessibilityService.NodeActionResult = withLeaseGuard(
        displayId = displayId,
        expectedLease = expectedLease,
        manualTarget = manualTarget,
        staleResult = ::leaseExpiredNodeResult,
        rpc = {
            val res = call("gestureTap") {
                put("x", x.toDouble())
                put("y", y.toDouble())
                put("durationMs", durationMs)
                put("displayId", displayId)
            }
            res.optJSONObject("result")?.let(AgentAccessibilityBridgeCodec::decodeNodeActionResult)
                ?: missingActionReceipt(displayId, "GESTURE_NOT_DISPATCHED")
        },
    )

    override fun gestureSwipe(
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        durationMs: Long,
        displayId: Int,
        expectedLease: VirtualDisplayLease?,
        manualTarget: VirtualDisplayGestureTarget?,
    ): AgentAccessibilityService.NodeActionResult = withLeaseGuard(
        displayId = displayId,
        expectedLease = expectedLease,
        manualTarget = manualTarget,
        staleResult = ::leaseExpiredNodeResult,
        rpc = {
            val res = call("gestureSwipe") {
                put("x1", x1.toDouble())
                put("y1", y1.toDouble())
                put("x2", x2.toDouble())
                put("y2", y2.toDouble())
                put("durationMs", durationMs)
                put("displayId", displayId)
            }
            res.optJSONObject("result")?.let(AgentAccessibilityBridgeCodec::decodeNodeActionResult)
                ?: missingActionReceipt(displayId, "GESTURE_NOT_DISPATCHED")
        },
    )

    override fun globalActionResult(name: String): AgentAccessibilityService.NodeActionResult {
        val res = call("globalActionResult") { put("name", name) }
        return res.optJSONObject("result")?.let(AgentAccessibilityBridgeCodec::decodeNodeActionResult)
            ?: AgentAccessibilityService.NodeActionResult.failure("ACCESSIBILITY_DISCONNECTED", "无障碍连接已断开")
    }

    override fun copyToClipboard(text: String): AgentAccessibilityService.NodeActionResult {
        val res = call("copyToClipboard") { put("text", text) }
        return res.optJSONObject("result")?.let(AgentAccessibilityBridgeCodec::decodeNodeActionResult)
            ?: AgentAccessibilityService.NodeActionResult.failure("ACCESSIBILITY_DISCONNECTED", "无障碍连接已断开")
    }

    override fun readClipboard(): AgentAccessibilityService.ClipboardReadResult {
        val res = call("readClipboard")
        return res.optJSONObject("result")?.let(AgentAccessibilityBridgeCodec::decodeClipboardResult)
            ?: AgentAccessibilityService.ClipboardReadResult.failure()
    }

    override fun captureDisplayScreenshot(displayId: Int): AgentAccessibilityService.ScreenshotCaptureResult {
        val res = call("captureDisplayScreenshot") { put("displayId", displayId) }
        return decodeScreenshotWithTempFile(res.optJSONObject("result"))
    }

    override fun captureScreenshotExcludingOverlays(
        excludedPackages: Set<String>,
        onWindowsSubmitted: (() -> Unit)?,
    ): AgentAccessibilityService.ScreenshotCaptureResult {
        val res = call("captureScreenshotExcludingOverlays") {
            put("excludedPackages", JSONArray(excludedPackages.toList()))
        }
        onWindowsSubmitted?.invoke()
        return decodeScreenshotWithTempFile(res.optJSONObject("result"))
    }

    override fun showGestureTap(x: Int, y: Int, longPress: Boolean, durationMs: Int) {
        call("showGestureTap") {
            put("x", x)
            put("y", y)
            put("longPress", longPress)
            put("durationMs", durationMs)
        }
    }

    override fun showGestureSwipe(x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Int) {
        call("showGestureSwipe") {
            put("x1", x1)
            put("y1", y1)
            put("x2", x2)
            put("y2", y2)
            put("durationMs", durationMs)
        }
    }

    private fun decodeScreenshotWithTempFile(meta: JSONObject?): AgentAccessibilityService.ScreenshotCaptureResult {
        if (meta == null) return AgentAccessibilityService.ScreenshotCaptureResult.unavailable()
        val path = meta.optString("pngPath").trim()
        val bitmap = path.takeIf(String::isNotEmpty)?.let {
            val appContext = io.github.mangi.nexo.data.datastore.SettingsDataStore.applicationContext()
            AccessibilityScreenshotTempStore(appContext.cacheDir)
                .consume(it) { file -> BitmapFactory.decodeFile(file.absolutePath) }
        }
        return AgentAccessibilityBridgeCodec.decodeScreenshotResult(meta, bitmap)
    }

    private fun leaseExpiredNodeResult() = AgentAccessibilityService.NodeActionResult.failure(
        "DISPLAY_LEASE_EXPIRED",
        "虚拟屏操作所属会话已变化；本次操作未发送，请重新观察后再操作。",
    )

    private fun leaseExpiredScrollResult(direction: ScrollDirection, targetIndex: Int?) =
        AgentAccessibilityService.ScrollActionResult.failure(
            direction = direction,
            code = "DISPLAY_LEASE_EXPIRED",
            message = "虚拟屏操作所属会话已变化；本次操作未发送，请重新观察后再操作。",
            targetIndex = targetIndex,
        )
}
