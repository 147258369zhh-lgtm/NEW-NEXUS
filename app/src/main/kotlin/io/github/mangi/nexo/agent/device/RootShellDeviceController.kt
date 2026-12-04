package io.github.mangi.nexo.agent.device

import io.github.mangi.nexo.agent.accessibility.AgentAccessibilityService
import io.github.mangi.nexo.agent.accessibility.TextWaitQuery
import io.github.mangi.nexo.agent.accessibility.TextWaitSignal
import io.github.mangi.nexo.agent.runtime.AgentRunCancelledException
import io.github.mangi.nexo.agent.runtime.DeviceExecutionChannel
import io.github.mangi.nexo.agent.runtime.DeviceExecutionStage
import io.github.mangi.nexo.agent.runtime.RuntimeInvocationScope
import io.github.mangi.nexo.agent.media.AgentImageCodec
import io.github.mangi.nexo.agent.model.AgentModelClient
import io.github.mangi.nexo.agent.terminal.ShellProcessSupervisor
import io.github.mangi.nexo.agent.ime.NexoVirtualImeHelper
import io.github.mangi.nexo.agent.virtualdisplay.CanvasRoutingPolicy
import io.github.mangi.nexo.agent.virtualdisplay.VirtualDisplayBridgeInput
import io.github.mangi.nexo.agent.virtualdisplay.VirtualDisplayController
import io.github.mangi.nexo.agent.virtualdisplay.VirtualDisplayFocusObservation
import io.github.mangi.nexo.agent.virtualdisplay.VirtualDisplayLease
import io.github.mangi.nexo.core.AgentLogger
import io.github.mangi.nexo.agent.device.wirelessadb.WirelessAdbRuntime

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Rect
import android.os.Build
import android.os.Looper
import android.os.SystemClock
import android.view.Display
import java.io.IOException
import java.io.StringReader
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory

internal class RootShellDeviceController(
    private val logger: AgentLogger,
    private val screenshotExcludedPackages: () -> Set<String> = { emptySet() },
    private val rootAvailable: () -> Boolean = { RootAccess.isGranted },
    guiLease: VirtualDisplayLease? = null,
    private val context: Context? = null,
) : AutoCloseable {
    private fun accessibilityClient() =
        io.github.mangi.nexo.agent.accessibility.AgentAccessibilityBridge.client(context)
    @Volatile
    private var guiLease: VirtualDisplayLease? = guiLease
    @Volatile private var verifiedInputLease: VirtualDisplayLease? = null
    fun updateDisplayLease(lease: VirtualDisplayLease?) {
        if (guiLease != lease) verifiedInputLease = null
        guiLease = lease
    }
    fun recordVerifiedInput(lease: VirtualDisplayLease) {
        if (guiLease == lease && VirtualDisplayController.validate(lease)) verifiedInputLease = lease
    }

    private val processSupervisor = ShellProcessSupervisor(rootAvailable = rootAvailable)

    override fun close() {
        WirelessAdbRuntime.closeRunConnection()
        processSupervisor.beginClosing()
        val processes = processSupervisor.takeRemainingProcesses()
        if (processes.isEmpty()) return
        thread(name = "agent-gui-cleanup", isDaemon = true) {
            processes.forEach(::finishProcess)
        }
    }

    data class Observation(
        val content: String,
        val image: AgentModelClient.ModelImage?,
        val elementObservation: ElementObservation?,
        val coordinateSpace: CoordinateSpace?,
        val screenSize: Pair<Int, Int>? = null,
    )

    data class ElementObservation(
        val id: String,
        val source: ElementSource,
        val packageName: String,
        val windowId: Int?,
        val nodes: List<UiNode>,
        val maxNodes: Int,
        val truncated: Boolean,
        val treeSignature: String = "",
        internal val accessibilitySnapshot: AgentAccessibilityService.NodeSnapshot? = null,
    )

    enum class ElementSource(val wireName: String) {
        ACCESSIBILITY("accessibility"),
        UIAUTOMATOR("uiautomator"),
    }

    data class CoordinateSpace(
        val screenWidth: Int,
        val screenHeight: Int,
        val screenshotWidth: Int,
        val screenshotHeight: Int
    ) {
        fun fromScreenshot(x: Int, y: Int): ScreenPoint {
            require(x in 0 until screenshotWidth && y in 0 until screenshotHeight) {
                "截图坐标超出范围：($x,$y) not in ${screenshotWidth}x$screenshotHeight"
            }
            return ScreenPoint(
                x = (x.toFloat() * screenWidth / screenshotWidth).toInt(),
                y = (y.toFloat() * screenHeight / screenshotHeight).toInt()
            )
        }

        fun summary(): String =
            "screen=${screenWidth}x$screenHeight,screenshot=${screenshotWidth}x$screenshotHeight"
    }

    data class ScreenPoint(val x: Int, val y: Int)

    fun screenDimensions(displayId: Int = Display.DEFAULT_DISPLAY): Pair<Int, Int> = screenSize(displayId)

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
    ) {
        val centerX: Int get() = bounds.centerX()
        val centerY: Int get() = bounds.centerY()
    }

    fun observe(
        includeScreenshot: Boolean,
        includeUiTree: Boolean,
        maxNodes: Int,
        displayId: Int = Display.DEFAULT_DISPLAY,
    ): Observation {
        if (CanvasRoutingPolicy.isVirtualDisplay(displayId) && !displayOwnedByGuiRun(displayId)) {
            return Observation(displayOwnedByAnotherRun(), null, null, null)
        }
        val accessibility = accessibilityClient()
        if (accessibility == null && !canUseShell(displayId)) {
            return Observation(accessibilityUnavailable(), null, null, null)
        }
        val nodeLimit = maxNodes.coerceIn(1, 120)
        val display = screenSize(displayId)
        val isVirtual = CanvasRoutingPolicy.isVirtualDisplay(displayId)
        val focusLease = guiLease?.takeIf { isVirtual && it.displayId == displayId }
        if (isVirtual && focusLease != null) {
            val observation = accessibility?.observeApplicationWindowFocus(displayId)
                ?: VirtualDisplayFocusObservation.UNAVAILABLE
            VirtualDisplayController.recordFocusObservation(focusLease, observation)
        }
        val focusSnapshot = focusLease?.let { lease ->
            VirtualDisplayController.snapshotFor(lease)
        }
        val observedPackage = accessibility?.currentPackageName(displayId)
        val focus = observedPackage
            ?.takeIf { it.isNotBlank() }
            ?.let { packageName ->
                JSONObject()
                    .put("package", packageName)
                    .put("component", packageName)
                    .put("source", "accessibility")
            }
            ?: if (isVirtual) {
                val vdPkg = VirtualDisplayController.snapshotFor(guiLease)?.packageName.orEmpty()
                JSONObject()
                    .put("package", vdPkg)
                    .put("component", vdPkg)
                    .put("source", "virtual_display")
            } else {
                focusedWindow()
            }
        val elementObservation = if (includeUiTree) {
            val accessibilitySnapshot = accessibility?.captureNodeSnapshot(nodeLimit, displayId)
            if (accessibilitySnapshot != null) {
                accessibilitySnapshot.toElementObservation(nodeLimit)
            } else if (canUseShell(displayId) && !isVirtual) {
                val rootNodes = dumpUiNodes(nodeLimit, displayId)
                ElementObservation(
                    id = "u${ROOT_OBSERVATION_IDS.incrementAndGet()}",
                    source = ElementSource.UIAUTOMATOR,
                    packageName = rootNodes.firstOrNull()?.packageName.orEmpty(),
                    windowId = null,
                    nodes = rootNodes,
                    maxNodes = nodeLimit,
                    truncated = rootNodes.size >= nodeLimit,
                    treeSignature = uiTreeSignature(rootNodes),
                )
            } else {
                null
            }
        } else {
            null
        }
        val nodes = elementObservation?.nodes.orEmpty()
        val effectiveIncludeScreenshot = includeScreenshot || (isVirtual && (elementObservation == null || nodes.size < 3))
        val capture = if (effectiveIncludeScreenshot) captureScreenshot(displayId) else ScreenCapture.notRequested()
        val image = capture.image
        if (focusLease != null && !VirtualDisplayController.validate(focusLease)) {
            return Observation(expiredDisplayLease("observe_screen"), null, null, null)
        }
        val virtualCapabilitySnapshot = if (isVirtual) {
            focusSnapshot ?: return Observation(expiredDisplayLease("observe_screen"), null, null, null)
        } else {
            null
        }
        val coordinateSpace = if (image?.width != null && image.height != null) {
            CoordinateSpace(
                screenWidth = display.first,
                screenHeight = display.second,
                screenshotWidth = image.width,
                screenshotHeight = image.height
            )
        } else {
            null
        }
        val json = JSONObject()
            .put("ok", true)
            .put("tool", "observe_screen")
            .put("canvas", if (isVirtual) CanvasRoutingPolicy.CanvasTarget.VIRTUAL_DISPLAY.wireName else CanvasRoutingPolicy.CanvasTarget.MAIN_DISPLAY.wireName)
            .put("display_id", displayId)
            .put(
                "virtual_display_capability",
                if (isVirtual) {
                    val snapshot = requireNotNull(virtualCapabilitySnapshot)
                    JSONObject()
                        .put("flag_profile", snapshot.flagProfile.wireValue)
                        .put("application_window_focus_observed", snapshot.hasObservedApplicationWindowFocus)
                        .put("input_acceptance_verified", focusLease != null && verifiedInputLease == focusLease)
                        .put("focus_status", focusSnapshot?.focusObservation?.wireValue ?: "unavailable")
                        .put("focus_observed_at_elapsed_ms", focusSnapshot?.focusObservedAtElapsedMs ?: 0L)
                        .put("focus_session_id", focusSnapshot?.sessionId.orEmpty())
                        .put("frame_health", snapshot.failureReason ?: "healthy")
                } else JSONObject.NULL,
            )
            .put("screen", JSONObject().put("width", display.first).put("height", display.second))
            .put(
                "accessibility",
                JSONObject()
                    .put("available", accessibility != null)
                    .put("package", observedPackage.orEmpty())
                    .put(
                        "note",
                        if (accessibility != null) {
                            "节点来自无障碍服务，支持 tap_element、type_text、scroll_element 等稳定节点动作"
                        } else {
                            "无障碍服务未启用，节点来自 uiautomator；坐标工具会回退到 Root Shell"
                        }
                    )
            )
            .put(
                "coordinate_contract",
                if (coordinateSpace == null) {
                    JSONObject()
                        .put("note", "坐标工具必须显式填写 coordinate_space：ui_nodes 的 center/bounds 用 screen；本次未附图")
                } else {
                    JSONObject()
                        .put("recommended_coordinate_space", "normalized")
                        .put(
                            "screenshot",
                            JSONObject()
                                .put("width", coordinateSpace.screenshotWidth)
                                .put("height", coordinateSpace.screenshotHeight)
                        )
                        .put(
                            "screen",
                            JSONObject()
                                .put("width", coordinateSpace.screenWidth)
                                .put("height", coordinateSpace.screenHeight)
                        )
                        .put(
                            "scale_to_screen",
                            JSONObject()
                                .put("x", coordinateSpace.screenWidth.toDouble() / coordinateSpace.screenshotWidth)
                                .put("y", coordinateSpace.screenHeight.toDouble() / coordinateSpace.screenshotHeight)
                        )
                        .put(
                            "note",
                            "看截图定位用 normalized（0–999，相对整屏），不受模型侧图片缩放影响；ui_nodes 的 center/bounds 用 screen",
                        )
                }
            )
            .put("focus", focus)
            .put("observation_id", elementObservation?.id ?: JSONObject.NULL)
            .put("observation_source", elementObservation?.source?.wireName ?: JSONObject.NULL)
            .put("window_id", elementObservation?.windowId ?: JSONObject.NULL)
            .put("node_limit", elementObservation?.maxNodes ?: 0)
            .put("ui_tree_truncated", elementObservation?.truncated ?: false)
            .put("ui_nodes", nodes.toJsonArray(display))
            .put(
                "screenshot",
                if (image == null) {
                    capture.toJson().put("attached", false)
                } else {
                    capture.toJson()
                        .put("attached", true)
                        .put("mime_type", image.mimeType)
                        .put("bytes", image.bytes)
                        .put("width", image.width)
                        .put("height", image.height)
                }
            )
        return Observation(json.toString(), image, elementObservation, coordinateSpace, display)
    }

    fun displayChangeRevision(lease: VirtualDisplayLease): Long? =
        if (VirtualDisplayController.validate(lease)) accessibilityClient()?.displayChangeRevision(lease.displayId, null, 0)
        else null

    fun observeVirtualDisplayAfterAction(
        lease: VirtualDisplayLease,
        previousRevision: Long?,
        maxNodes: Int,
    ): Observation {
        val started = SystemClock.elapsedRealtime()
        val service = accessibilityClient()
        val revision = previousRevision?.let { service?.displayChangeRevision(lease.displayId, it, 220) }
        val waited = SystemClock.elapsedRealtime() - started
        val snapshot = VirtualDisplayController.snapshotFor(lease)
            ?: return Observation(expiredDisplayLease("observe_screen"), null, null, null)
        val elements = service?.captureNodeSnapshot(maxNodes, lease.displayId)?.toElementObservation(maxNodes)
        logger.debug {
            "Agent device action=observe_after_action display=${lease.displayId} wait_ms=$waited " +
                "changed=${revision != null && revision != previousRevision} " +
                "tree_ms=${SystemClock.elapsedRealtime() - started - waited} nodes=${elements?.nodes?.size ?: 0}"
        }
        return Observation("", null, elements, null, snapshot.width to snapshot.height)
    }

    private fun AgentAccessibilityService.NodeSnapshot.toElementObservation(maxNodes: Int): ElementObservation =
        ElementObservation(id, ElementSource.ACCESSIBILITY, packageName, windowId, nodes.map { it.toUiNode() },
            maxNodes, truncated, accessibilitySnapshot = this)

    fun tap(
        x: Int,
        y: Int,
        displayId: Int = Display.DEFAULT_DISPLAY,
        expectedLease: VirtualDisplayLease? = guiLease,
    ): String {
        if (!isActionLeaseCurrent(displayId, expectedLease)) return leaseRejectionJson("tap", expectedLease)
        val service = accessibilityClient()
        if (service == null && !canUseShell(displayId)) return accessibilityUnavailable()
        validatePoint(x, y, displayId)
        val command = "${inputCommandPrefix(displayId)} tap $x $y"
        val result = service?.gestureTap(x.toFloat(), y.toFloat(), displayId = displayId, expectedLease = expectedLease)
        if (CanvasRoutingPolicy.isVirtualDisplay(displayId)) {
            return finishVirtualGesture("tap", displayId, expectedLease, command, result) {
                VirtualDisplayController.injectTapRpc(expectedLease, x, y)
            }
        }
        if (result != null) {
            if (result.ok) {
                waitForUiSettle("tap")
                return nodeActionJson("tap", result)
            }
            if (!GestureFallbackPolicy.mayFallbackToRoot(result.code) || !canUseShell(displayId)) {
                return nodeActionJson("tap", result)
            }
        }
        return inputCommand(command, "tap")
    }

    fun longPress(
        x: Int,
        y: Int,
        durationMs: Int,
        displayId: Int = Display.DEFAULT_DISPLAY,
        expectedLease: VirtualDisplayLease? = guiLease,
    ): String {
        if (!isActionLeaseCurrent(displayId, expectedLease)) return leaseRejectionJson("long_press", expectedLease)
        val service = accessibilityClient()
        if (service == null && !canUseShell(displayId)) return accessibilityUnavailable()
        validatePoint(x, y, displayId)
        val duration = durationMs.coerceIn(300, 3_000)
        val command = "${inputCommandPrefix(displayId)} swipe $x $y $x $y $duration"
        val result = service?.gestureTap(
            x.toFloat(), y.toFloat(), duration.toLong(), displayId = displayId, expectedLease = expectedLease,
        )?.let { if (it.ok) it.copy(method = "GESTURE_LONG_PRESS") else it }
        if (CanvasRoutingPolicy.isVirtualDisplay(displayId)) {
            return finishVirtualGesture("long_press", displayId, expectedLease, command, result) {
                VirtualDisplayController.injectLongPressRpc(expectedLease, x, y, duration)
            }
        }
        if (result != null) {
            if (result.ok) {
                waitForUiSettle("long_press")
                return nodeActionJson("long_press", result)
            }
            if (!GestureFallbackPolicy.mayFallbackToRoot(result.code) || !canUseShell(displayId)) {
                return nodeActionJson("long_press", result)
            }
        }
        return inputCommand(command, "long_press")
    }

    fun swipe(
        x1: Int,
        y1: Int,
        x2: Int,
        y2: Int,
        durationMs: Int,
        displayId: Int = Display.DEFAULT_DISPLAY,
        expectedLease: VirtualDisplayLease? = guiLease,
    ): String {
        if (!isActionLeaseCurrent(displayId, expectedLease)) return leaseRejectionJson("swipe", expectedLease)
        val service = accessibilityClient()
        if (service == null && !canUseShell(displayId)) return accessibilityUnavailable()
        validatePoint(x1, y1, displayId)
        validatePoint(x2, y2, displayId)
        val duration = durationMs.coerceIn(100, 2_000)
        val command = "${inputCommandPrefix(displayId)} swipe $x1 $y1 $x2 $y2 $duration"
        val result = service?.gestureSwipe(
            x1.toFloat(), y1.toFloat(), x2.toFloat(), y2.toFloat(), duration.toLong(),
            displayId = displayId, expectedLease = expectedLease,
        )
        if (CanvasRoutingPolicy.isVirtualDisplay(displayId)) {
            return finishVirtualGesture("swipe", displayId, expectedLease, command, result) {
                VirtualDisplayController.injectSwipeRpc(expectedLease, x1, y1, x2, y2, duration)
            }
        }
        if (result != null) {
            if (result.ok) {
                waitForUiSettle("swipe")
                return nodeActionJson("swipe", result)
            }
            if (!GestureFallbackPolicy.mayFallbackToRoot(result.code) || !canUseShell(displayId)) {
                return nodeActionJson("swipe", result)
            }
        }
        return inputCommand(command, "swipe")
    }

    private fun finishVirtualGesture(
        tool: String,
        displayId: Int,
        lease: VirtualDisplayLease?,
        command: String,
        accessibility: AgentAccessibilityService.NodeActionResult?,
        bridge: () -> VirtualDisplayBridgeInput,
    ): String {
        if (accessibility != null && !GestureFallbackPolicy.mayFallbackToRoot(accessibility.code)) {
            return nodeActionJson(tool, accessibility)
        }
        return when (bridge()) {
            VirtualDisplayBridgeInput.SENT -> okJson(tool, "virtual_display_rpc")
            VirtualDisplayBridgeInput.UNKNOWN -> bridgeOutcomeUnknown(tool)
            VirtualDisplayBridgeInput.NOT_SENT -> {
                if (canUseShell(displayId)) inputCommandForLease(command, tool, displayId, lease)
                else accessibility?.let { nodeActionJson(tool, it) } ?: accessibilityUnavailable()
            }
        }
    }

    fun scroll(
        direction: String,
        amount: String = "",
        displayId: Int = Display.DEFAULT_DISPLAY,
        expectedLease: VirtualDisplayLease? = guiLease,
    ): String {
        if (!isActionLeaseCurrent(displayId, expectedLease)) return scrollErrorJson(
            "scroll", ScrollDirection.parse(direction), "DISPLAY_LEASE_EXPIRED",
            "虚拟屏操作所属会话已变化；本次滚动未发送，请重新观察后再操作。",
        )
        val parsed = ScrollDirection.parse(direction)
            ?: return scrollErrorJson(
                "scroll",
                null,
                "INVALID_ARGUMENT",
                "direction 仅支持 up/down/left/right",
            )
        val parsedAmount = ScrollAmount.parse(amount)
            ?: return scrollErrorJson("scroll", parsed, "INVALID_ARGUMENT", "amount 仅支持 small/page")
        accessibilityClient()?.let { service ->
            return scrollActionJson(
                "scroll", service.scrollCurrent(
                    parsed, parsedAmount, displayId = displayId, expectedLease = expectedLease,
                ),
            )
        }
        if (!canUseShell(displayId)) return accessibilityUnavailable()
        val beforeNodes = dumpUiNodes(120, displayId)
        val targetBounds = beforeNodes
            .asSequence()
            .filter(UiNode::scrollable)
            .maxByOrNull { node -> node.bounds.width().toLong() * node.bounds.height().toLong() }
            ?.bounds
            ?: screenContentBounds(displayId)
        return rootScroll(
            tool = "scroll",
            direction = parsed,
            bounds = targetBounds,
            beforeNodes = beforeNodes,
            maxNodes = 120,
            targetIndex = null,
            amount = parsedAmount,
            displayId = displayId,
            expectedLease = expectedLease,
        )
    }

    fun inputText(text: String, displayId: Int = Display.DEFAULT_DISPLAY): String {
        if (text.isEmpty()) return errorJson("INVALID_ARGUMENT", "text 不能为空")
        if (text.length > MAX_INPUT_TEXT_CHARS) {
            return errorJson("TEXT_TOO_LONG", "input_text 最多支持 $MAX_INPUT_TEXT_CHARS 个字符")
        }
        val isVirtual = CanvasRoutingPolicy.isVirtualDisplay(displayId)
        val lease = guiLease
        if (!isActionLeaseCurrent(displayId, lease)) return leaseRejectionJson("input_text", lease)
        val result = accessibilityClient()?.let { service ->
            dispatchNodeAction(displayId, lease) { service.inputTextFocused(text, displayId = displayId) }
        }
        if (result != null) {
            if (result.ok) {
                if (!isVirtual) waitForUiSettle("input_text")
                return nodeActionJson("input_text", result)
            }
            if (result.code == "ACTION_OUTCOME_UNKNOWN") return nodeActionJson("input_text", result)
        }
        val lastFailure = result?.let { nodeActionJson("input_text", it) }
        if (isVirtual) {
            if (result?.code == "ACTION_FAILED") {
                when (VirtualDisplayController.injectPasteTextRpc(lease, text)) {
                    VirtualDisplayBridgeInput.SENT -> return JSONObject(okJson("input_text", "virtual_display_paste"))
                        .put("chars", text.length).put("clipboard_written", true).toString()
                    VirtualDisplayBridgeInput.UNKNOWN -> return bridgeOutcomeUnknown("input_text")
                    VirtualDisplayBridgeInput.NOT_SENT -> Unit
                }
            }
            return lastFailure ?: accessibilityUnavailable()
        }
        if (rootAvailable()) {
            val ime = tryRootImeInput(text, replaceExisting = false)
            if (ime.outcomeUnknown) return errorJson("ACTION_OUTCOME_UNKNOWN", ime.unknownOutcomeMessage())
            if (ime.exitCode == 0) {
                waitForUiSettle("input_text")
                return JSONObject().put("ok", true).put("tool", "input_text").put("chars", text.length)
                    .put("executor", "nexo_virtual_ime").toString()
            }
        }
        if (canUseShell(displayId)) {
            val focusedFields = dumpUiNodes(120, displayId).filter { it.focused && it.editable && it.enabled }
            if (focusedFields.size != 1) {
                return errorJson("FOCUS_NOT_CONFIRMED", "无线调试只会在界面中恰好一个可编辑输入框获得焦点时输入文本")
            }
            val result = context?.let { WirelessAdbRuntime.inputText(it, text) }
                ?: return errorJson("WIRELESS_ADB_DISABLED", "无线调试当前不可用")
            if (result.outcomeUnknown) return errorJson("ACTION_OUTCOME_UNKNOWN", WIRELESS_ADB_OUTCOME_UNKNOWN)
            return if (result.ok) {
                waitForUiSettle("input_text")
                JSONObject().put("ok", true).put("tool", "input_text").put("chars", text.length)
                    .put("executor", "wireless_adb").toString()
            } else errorJson(result.errorCode.ifBlank { "INPUT_FAILED" }, result.outputText())
        }
        return lastFailure ?: errorJson(
            "ACCESSIBILITY_UNAVAILABLE",
            "input_text 需要无障碍服务确认真实输入焦点；本次未发送任何按键",
        )
    }

    fun replaceText(
        text: String,
        index: Int?,
        observation: ElementObservation?,
        displayId: Int = Display.DEFAULT_DISPLAY,
    ): String {
        if (text.length > MAX_REPLACE_TEXT_CHARS) {
            return errorJson("TEXT_TOO_LONG", "replace_text 最多支持 $MAX_REPLACE_TEXT_CHARS 个字符")
        }
        val targetDisplayId = observation?.accessibilitySnapshot?.displayId ?: displayId
        val isVirtual = CanvasRoutingPolicy.isVirtualDisplay(targetDisplayId)
        val lease = guiLease
        if (!isActionLeaseCurrent(targetDisplayId, lease)) return leaseRejectionJson("replace_text", lease)
        var lastFailure: String? = null
        accessibilityClient()?.let { service ->
            val snapshot = observation?.accessibilitySnapshot
            val result = dispatchNodeAction(targetDisplayId, lease) {
                service.setTextNode(snapshot, index, text, displayId = targetDisplayId)
            }
            if (result.ok) {
                if (!isVirtual) waitForUiSettle("replace_text")
                return nodeActionJson("replace_text", result)
            }
            if (result.code == "ACTION_OUTCOME_UNKNOWN") return nodeActionJson("replace_text", result)
            lastFailure = nodeActionJson("replace_text", result)
        }
        // The bridge paste inserts at the selection and the default IME can target another display.
        if (text.isNotEmpty() && !isVirtual && rootAvailable()) {
            val ime = tryRootImeInput(text, replaceExisting = true)
            if (ime.outcomeUnknown) return errorJson("ACTION_OUTCOME_UNKNOWN", ime.unknownOutcomeMessage())
            if (ime.exitCode == 0) {
                waitForUiSettle("replace_text")
                return JSONObject().put("ok", true).put("tool", "replace_text").put("chars", text.length)
                    .put("executor", "nexo_virtual_ime").toString()
            }
        }
        return lastFailure ?: errorJson("ACCESSIBILITY_UNAVAILABLE", "replace_text 需要先启用 Nexo Agent 无障碍服务")
    }

    fun clearText(
        index: Int?,
        observation: ElementObservation?,
        displayId: Int = Display.DEFAULT_DISPLAY,
    ): String =
        replaceText("", index, observation, displayId = displayId).let { result ->
            val json = JSONObject(result)
            json.put("tool", "clear_text").toString()
        }

    fun tapElement(observation: ElementObservation, index: Int): String {
        return tapElement(
            observation, index,
            observation.accessibilitySnapshot?.displayId ?: Display.DEFAULT_DISPLAY,
            guiLease,
        )
    }

    fun tapElement(
        observation: ElementObservation,
        index: Int,
        displayId: Int,
        expectedLease: VirtualDisplayLease?,
    ): String {
        if (!isActionLeaseCurrent(displayId, expectedLease)) return expiredDisplayLease("tap_element")
        val snapshot = observation.accessibilitySnapshot
        if (snapshot != null) {
            val service = accessibilityClient()
                ?: return errorJson("ACCESSIBILITY_UNAVAILABLE", "无障碍服务已断开，请重新观察屏幕")
            val result = service.clickNode(snapshot, index, expectedLease)
            if (result.ok) {
                if (!CanvasRoutingPolicy.isVirtualDisplay(displayId)) waitForUiSettle("tap")
                return nodeActionJson("tap_element", result)
            }
            return nodeActionJson("tap_element", result)
        }
        if (!canUseShell(displayId)) return rootRequired()
        val resolved = resolveUiAutomatorNode(observation, index)
            ?: return errorJson("STALE_NODE", "无法在当前界面唯一确认目标节点，请重新观察屏幕")
        val node = resolved.node
        return tap(node.centerX, node.centerY, displayId, expectedLease).rewriteTool("tap_element")
    }

    fun longPressElement(
        observation: ElementObservation,
        index: Int,
        durationMs: Int,
    ): String {
        return longPressElement(
            observation, index, durationMs,
            observation.accessibilitySnapshot?.displayId ?: Display.DEFAULT_DISPLAY,
            guiLease,
        )
    }

    fun longPressElement(
        observation: ElementObservation,
        index: Int,
        durationMs: Int,
        displayId: Int,
        expectedLease: VirtualDisplayLease?,
    ): String {
        if (!isActionLeaseCurrent(displayId, expectedLease)) return expiredDisplayLease("long_press_element")
        val snapshot = observation.accessibilitySnapshot
        if (snapshot != null) {
            val service = accessibilityClient()
                ?: return errorJson("ACCESSIBILITY_UNAVAILABLE", "无障碍服务已断开，请重新观察屏幕")
            val result = service.longClickNode(snapshot, index, durationMs.toLong(), expectedLease)
            if (result.ok) {
                if (!CanvasRoutingPolicy.isVirtualDisplay(displayId)) waitForUiSettle("long_press")
                return nodeActionJson("long_press_element", result)
            }
            return nodeActionJson("long_press_element", result)
        }
        if (!canUseShell(displayId)) return rootRequired()
        val resolved = resolveUiAutomatorNode(observation, index)
            ?: return errorJson("STALE_NODE", "无法在当前界面唯一确认目标节点，请重新观察屏幕")
        val node = resolved.node
        return longPress(node.centerX, node.centerY, durationMs, displayId, expectedLease).rewriteTool("long_press_element")
    }

    fun scrollElement(
        observation: ElementObservation,
        index: Int,
        direction: String,
        amount: String = "",
        displayId: Int = observation.accessibilitySnapshot?.displayId ?: Display.DEFAULT_DISPLAY,
        expectedLease: VirtualDisplayLease? = guiLease,
    ): String {
        if (!isActionLeaseCurrent(displayId, expectedLease)) return scrollErrorJson(
            "scroll_element", ScrollDirection.parse(direction), "DISPLAY_LEASE_EXPIRED",
            "虚拟屏操作所属会话已变化；本次滚动未发送，请重新观察后再操作。",
        )
        val parsed = ScrollDirection.parse(direction)
            ?: return scrollErrorJson(
                "scroll_element",
                null,
                "INVALID_ARGUMENT",
                "direction 仅支持 up/down/left/right",
            )
        val parsedAmount = ScrollAmount.parse(amount)
            ?: return scrollErrorJson("scroll_element", parsed, "INVALID_ARGUMENT", "amount 仅支持 small/page")
        val snapshot = observation.accessibilitySnapshot
        if (snapshot != null) {
            val service = accessibilityClient()
                ?: return scrollErrorJson(
                    "scroll_element",
                    parsed,
                    "ACCESSIBILITY_UNAVAILABLE",
                    "无障碍服务已断开，请重新观察屏幕",
                )
            return scrollActionJson(
                tool = "scroll_element",
                result = service.scrollNode(snapshot, index, parsed, parsedAmount, expectedLease),
            )
        }
        if (!canUseShell(displayId)) return rootRequired()
        val resolved = resolveUiAutomatorNode(observation, index)
            ?: return scrollErrorJson(
                "scroll_element",
                parsed,
                "STALE_NODE",
                "无法在当前界面唯一确认滚动目标，请重新观察屏幕",
            )
        val node = resolved.node
        if (!node.scrollable) {
            return scrollErrorJson(
                "scroll_element",
                parsed,
                "NOT_SCROLLABLE",
                "指定节点不可滚动",
            )
        }
        return rootScroll(
            tool = "scroll_element",
            direction = parsed,
            bounds = node.bounds,
            beforeNodes = resolved.currentNodes,
            maxNodes = observation.maxNodes,
            targetIndex = index,
            amount = parsedAmount,
            displayId = displayId,
            expectedLease = expectedLease,
        )
    }

    fun pressKey(
        button: String,
        displayId: Int = Display.DEFAULT_DISPLAY,
    ): String {
        val normalized = button.uppercase()
        if (normalized == "PASTE" && !rootAvailable()) return rootRequired()
        val isVirtual = CanvasRoutingPolicy.isVirtualDisplay(displayId)
        val lease = guiLease
        if (!isActionLeaseCurrent(displayId, lease)) return leaseRejectionJson("press_key", lease)
        if (isVirtual && normalized in setOf("NOTIFICATIONS", "QUICK_SETTINGS")) {
            return errorJson("DISPLAY_KEY_UNSUPPORTED", "系统面板只支持主屏操作；请使用 open_system_panel")
        }
        accessibilityClient()?.let { service ->
            when (normalized) {
                "BACK", "HOME", "RECENTS", "NOTIFICATIONS", "QUICK_SETTINGS" -> {
                    if (!isVirtual) {
                        val actionResult = service.globalActionResult(normalized)
                        if (actionResult.ok) {
                            waitForUiSettle("press_key")
                            return okJson("press_key", "accessibility").let {
                                JSONObject(it).put("button", normalized).toString()
                            }
                        }
                        if (actionResult.code == "ACTION_OUTCOME_UNKNOWN") {
                            return nodeActionJson("press_key", actionResult).let {
                                JSONObject(it).put("button", normalized).toString()
                            }
                        }
                        if (!canUseShell(displayId)) return nodeActionJson("press_key", actionResult)
                    }
                }
                "ENTER" -> {
                    val result = dispatchNodeAction(displayId, lease) { service.imeEnter(displayId = displayId) }
                    if (result.ok) {
                        if (!isVirtual) waitForUiSettle("press_key")
                        return nodeActionJson("press_key", result).let {
                            JSONObject(it).put("button", normalized).toString()
                        }
                    }
                    if (result.code == "ACTION_OUTCOME_UNKNOWN" || result.code == "DISPLAY_LEASE_EXPIRED" ||
                        !canUseShell(displayId)) {
                        return nodeActionJson("press_key", result).let {
                            JSONObject(it).put("button", normalized).toString()
                        }
                    }
                }
            }
        }
        if (isVirtual && normalized in setOf("BACK", "HOME", "ENTER", "RECENTS", "PASTE") &&
            isActionLeaseCurrent(displayId, lease)
        ) {
            val rpcKeyCode = when (normalized) {
                "BACK" -> android.view.KeyEvent.KEYCODE_BACK
                "HOME" -> android.view.KeyEvent.KEYCODE_HOME
                "ENTER" -> android.view.KeyEvent.KEYCODE_ENTER
                "RECENTS" -> android.view.KeyEvent.KEYCODE_APP_SWITCH
                else -> android.view.KeyEvent.KEYCODE_PASTE
            }
            when (VirtualDisplayController.injectKeyRpc(lease, rpcKeyCode)) {
                VirtualDisplayBridgeInput.SENT ->
                    return JSONObject(okJson("press_key", "virtual_display_rpc")).put("button", normalized).toString()
                VirtualDisplayBridgeInput.UNKNOWN -> return bridgeOutcomeUnknown("press_key")
                VirtualDisplayBridgeInput.NOT_SENT -> Unit
            }
        }
        if (!canUseShell(displayId)) return accessibilityUnavailable()
        val keyCode = when (normalized) {
            "BACK" -> 4
            "HOME" -> 3
            "ENTER" -> 66
            "RECENTS" -> 187
            "PASTE" -> 279
            "NOTIFICATIONS" -> return inputCommand(
                "cmd statusbar expand-notifications",
                "press_key",
            ).let { JSONObject(it).put("button", normalized).toString() }
            "QUICK_SETTINGS" -> return inputCommand(
                "cmd statusbar expand-settings",
                "press_key",
            ).let { JSONObject(it).put("button", normalized).toString() }
            else -> return errorJson("INVALID_ARGUMENT", "button 仅支持 BACK/HOME/ENTER/RECENTS/PASTE/NOTIFICATIONS/QUICK_SETTINGS")
        }
        return inputCommandForLease("${inputCommandPrefix(displayId)} keyevent $keyCode", "press_key", displayId, lease)
    }

    fun waitMs(durationMs: Int): String {
        val duration = durationMs.coerceIn(100, 30_000)
        Thread.sleep(duration.toLong())
        return JSONObject()
            .put("ok", true)
            .put("tool", "wait")
            .put("duration_ms", duration)
            .toString()
    }

    fun waitForText(
        text: String,
        timeoutMs: Int,
        includeDesc: Boolean,
        matchMode: String,
        displayId: Int = Display.DEFAULT_DISPLAY,
    ): String {
        val needle = text.trim()
        if (needle.isBlank()) return errorJson("INVALID_ARGUMENT", "text 不能为空")
        if (Looper.getMainLooper().isCurrentThread) return errorJson("MAIN_THREAD_WAIT", "请在工作线程等待屏幕文本")
        val timeout = timeoutMs.coerceIn(500, 60_000)
        val deadline = SystemClock.elapsedRealtime() + timeout
        val query = TextWaitQuery(needle, includeDesc, matchMode)
        var previous: Long? = null
        var attempts = 0
        val isVirtual = CanvasRoutingPolicy.isVirtualDisplay(displayId)
        fun checkActive() {
            if (processSupervisor.isClosing) throw AgentRunCancelledException()
            RuntimeInvocationScope.controller?.throwIfStopped() ?: RuntimeInvocationScope.resourceScope?.checkActive()
            if (Thread.currentThread().isInterrupted) throw InterruptedException()
        }
        while (true) {
            checkActive()
            attempts++
            val service = accessibilityClient()
            if (service == null && !canUseShell(displayId)) return accessibilityUnavailable()
            val sample = if (displayId == Display.DEFAULT_DISPLAY) {
                service?.queryMainText(query, previous, (deadline - SystemClock.elapsedRealtime()).coerceIn(0, TextWaitSignal.POLL_MS))
            } else null
            checkActive()
            val useShell = !isVirtual && sample?.allowShellFallback != false && canUseShell(displayId)
            val match = when {
                sample?.match != null -> sample.match.toUiNode()
                isVirtual -> service?.queryNodes(120, displayId)?.firstOrNull { query.matches(it.text, it.desc) }?.toUiNode()
                useShell -> dumpUiNodes(120, displayId).firstOrNull { query.matches(it.text, it.desc) }
                else -> null
            }
            checkActive()
            if (match != null) {
                val matchedNode = match.toJson(screenSize(displayId))
                matchedNode.remove("index")
                matchedNode.put("actionable", false)
                return JSONObject()
                    .put("ok", true)
                    .put("tool", "wait_for_text")
                    .put("attempts", attempts)
                    .put("matched_node", matchedNode)
                    .put("note", "等待查询不会发布元素快照；如需节点动作，请重新调用 observe_screen")
                    .toString()
            }
            val remaining = deadline - SystemClock.elapsedRealtime()
            if (remaining <= 0) break
            previous = sample?.revision?.takeUnless { useShell }
            if (previous == null) Thread.sleep(minOf(remaining, TextWaitSignal.POLL_MS))
        }
        return JSONObject()
            .put("ok", false)
            .put("tool", "wait_for_text")
            .put("code", "TIMEOUT")
            .put("message", "等待文本超时：$needle")
            .put("attempts", attempts)
            .toString()
    }

    fun waitForPackage(
        packageName: String,
        timeoutMs: Int,
        displayId: Int = Display.DEFAULT_DISPLAY,
    ): String {
        val target = packageName.trim()
        if (target.isBlank()) return errorJson("INVALID_ARGUMENT", "package_name 不能为空")
        val timeout = timeoutMs.coerceIn(500, 60_000)
        val deadline = System.currentTimeMillis() + timeout
        var attempts = 0
        var lastPackage = ""
        val isVirtual = CanvasRoutingPolicy.isVirtualDisplay(displayId)
        while (System.currentTimeMillis() <= deadline) {
            attempts++
            val service = accessibilityClient()
            if (service == null && !canUseShell(displayId)) return accessibilityUnavailable()
            lastPackage = service?.currentPackageName(displayId).orEmpty()
            if (lastPackage == target) {
                return JSONObject()
                    .put("ok", true)
                    .put("tool", "wait_for_package")
                    .put("package_name", target)
                    .put("attempts", attempts)
                    .toString()
            }
            if (!isVirtual) {
                val focus = focusedWindow()
                if (focus.optString("package") == target) {
                    return JSONObject()
                        .put("ok", true)
                        .put("tool", "wait_for_package")
                        .put("package_name", target)
                        .put("attempts", attempts)
                        .put("focus", focus)
                        .toString()
                }
            }
            Thread.sleep(350)
        }
        return JSONObject()
            .put("ok", false)
            .put("tool", "wait_for_package")
            .put("code", "TIMEOUT")
            .put("message", "等待应用前台超时：$target")
            .put("last_package", lastPackage)
            .put("attempts", attempts)
            .toString()
    }

    fun clipboardSet(context: Context, text: String): String {
        if (text.length > MAX_CLIPBOARD_TEXT_CHARS) {
            return errorJson("TEXT_TOO_LONG", "剪贴板文本最多支持 $MAX_CLIPBOARD_TEXT_CHARS 个字符")
        }
        val serviceResult = accessibilityClient()?.copyToClipboard(text)
        val ok = serviceResult?.ok ?: runCatching {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("nexo_agent", text))
            true
        }.getOrDefault(false)
        val json = JSONObject()
            .put("ok", ok)
            .put("tool", "set_clipboard")
            .put("chars", text.length)
        if (!ok) {
            json
                .put("code", serviceResult?.code?.ifBlank { null } ?: "CLIPBOARD_WRITE_FAILED")
                .put(
                    "message",
                    serviceResult?.message?.ifBlank { null } ?: "写入系统剪贴板失败",
                )
        }
        return json.toString()
    }

    fun clipboardGet(context: Context): String {
        val serviceResult = accessibilityClient()?.readClipboard()
        val result = serviceResult ?: run {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = runCatching { clipboard.primaryClip }.getOrNull()
            if (clip == null || clip.itemCount <= 0) {
                AgentAccessibilityService.ClipboardReadResult.failure()
            } else {
                AgentAccessibilityService.ClipboardReadResult(
                    ok = true,
                    text = clip.getItemAt(0).coerceToText(context)?.toString().orEmpty(),
                )
            }
        }
        val json = JSONObject()
            .put("ok", result.ok)
            .put("tool", "get_clipboard")
            .put("text", result.text.take(8_000))
            .put("truncated", result.text.length > 8_000)
        if (!result.ok) {
            json
                .put("code", result.code)
                .put("message", "剪贴板为空，或当前应用无权读取剪贴板")
        }
        return json.toString()
    }

    fun pasteText(
        text: String,
        displayId: Int = Display.DEFAULT_DISPLAY,
    ): String {
        if (text.length > MAX_CLIPBOARD_TEXT_CHARS) {
            return errorJson("TEXT_TOO_LONG", "paste_text 最多支持 $MAX_CLIPBOARD_TEXT_CHARS 个字符")
        }
        val lease = guiLease
        if (!isActionLeaseCurrent(displayId, lease)) return leaseRejectionJson("paste_text", lease)
        accessibilityClient()?.let { service ->
            val result = dispatchNodeAction(displayId, lease) { service.pasteText(text, displayId = displayId) }
            if (result.ok) {
                if (!CanvasRoutingPolicy.isVirtualDisplay(displayId)) waitForUiSettle("input_text")
                return nodeActionJson("paste_text", result)
            }
            return nodeActionJson("paste_text", result)
        }
        return errorJson(
            "ACCESSIBILITY_UNAVAILABLE",
            "paste_text 需要无障碍服务确认真实输入焦点；本次未修改剪贴板",
        )
    }

    fun openSystemPanel(panel: String): String {
        val normalized = panel.lowercase()
        val accessibilityAction = when (normalized) {
            "notifications", "notification" -> "NOTIFICATIONS"
            "quick_settings", "quicksettings", "settings" -> "QUICK_SETTINGS"
            else -> return errorJson("INVALID_ARGUMENT", "panel 仅支持 notifications/quick_settings")
        }
        accessibilityClient()?.let { service ->
            val actionResult = service.globalActionResult(accessibilityAction)
            if (actionResult.ok) {
                waitForUiSettle("press_key")
                return okJson("open_system_panel", "accessibility").let {
                    JSONObject(it).put("panel", normalized).toString()
                }
            }
            if (actionResult.code == "ACTION_OUTCOME_UNKNOWN") {
                return nodeActionJson("open_system_panel", actionResult).let {
                    JSONObject(it).put("panel", normalized).toString()
                }
            }
            if (!canUseShell(Display.DEFAULT_DISPLAY)) return nodeActionJson("open_system_panel", actionResult)
        }
        if (!canUseShell(Display.DEFAULT_DISPLAY)) return accessibilityUnavailable()
        val command = when (accessibilityAction) {
            "NOTIFICATIONS" -> "cmd statusbar expand-notifications"
            else -> "cmd statusbar expand-settings"
        }
        return inputCommand(command, "open_system_panel")
    }

    private fun captureScreenshot(displayId: Int = Display.DEFAULT_DISPLAY): ScreenCapture {
        if (CanvasRoutingPolicy.isVirtualDisplay(displayId)) {
            if (!displayOwnedByGuiRun(displayId)) {
                return ScreenCapture.failed(source = "virtual_display", code = "DISPLAY_OWNED_BY_ANOTHER_RUN")
            }
            val lease = guiLease ?: return ScreenCapture.failed(
                source = "virtual_display", code = "DISPLAY_LEASE_EXPIRED",
            )
            val virtualSnapshot = VirtualDisplayController.snapshotFor(lease)
                ?: return ScreenCapture.failed(source = "virtual_display", code = "DISPLAY_LEASE_EXPIRED")
            if (virtualSnapshot.materializingToMain || virtualSnapshot.failureReason == "HANDOFF_UNCONFIRMED" ||
                virtualSnapshot.surfacePaused) return ScreenCapture.failed(source = "virtual_display", code = "DISPLAY_NOT_READY")
            // The lease already pins the exact session; a mismatched lease must not fall through to
            // accessibility capture of a replacement session.
            val vdBitmap = VirtualDisplayController.captureScreenshotBitmap(
                expectedDisplayId = lease.displayId,
                expectedSessionId = lease.sessionId,
                lease = lease,
            )
            if (vdBitmap != null) {
                val image = try {
                    runCatching {
                        AgentImageCodec.fromScreenBitmap(vdBitmap, source = "screen")
                    }.getOrNull()
                } finally {
                    vdBitmap.recycle()
                }
                if (image != null && image.bytes > 0) {
                    return ScreenCapture(
                        image = image,
                        source = "virtual_display",
                        complete = true,
                        partial = false,
                        expectedWindows = 1,
                        capturedWindows = 1,
                    )
                }
            }
            if (!VirtualDisplayController.validate(lease)) {
                return ScreenCapture.failed(source = "virtual_display", code = "DISPLAY_LEASE_EXPIRED")
            }
            val a11yResult = accessibilityClient()?.captureDisplayScreenshot(displayId)
            val a11yBitmap = a11yResult?.bitmap
            if (a11yBitmap != null) {
                if (!VirtualDisplayController.validate(lease)) {
                    a11yBitmap.recycle()
                    return ScreenCapture.failed(source = "virtual_display", code = "DISPLAY_LEASE_EXPIRED")
                }
                val image = try {
                    runCatching {
                        AgentImageCodec.fromScreenBitmap(a11yBitmap, source = "screen")
                    }.getOrNull()
                } finally {
                    a11yBitmap.recycle()
                }
                if (image != null && image.bytes > 0) {
                    return ScreenCapture(
                        image = image,
                        source = "accessibility",
                        complete = a11yResult.complete,
                        partial = a11yResult.partial,
                        expectedWindows = 1,
                        capturedWindows = 1,
                    )
                }
            }
            val code = if (virtualSnapshot.failureReason == "NO_FIRST_FRAME") "NO_FIRST_FRAME" else "SCREENSHOT_UNAVAILABLE"
            return ScreenCapture.failed(source = "virtual_display", code = code)
        }
        val excludedPackages = screenshotExcludedPackages()
        // Android 14 起优先逐窗口截图，排除 Nexo 浮层；旧系统只保留满足排除合同的 Root 回退。
        val service = accessibilityClient()
        val windowScreenshotSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        if (service != null && windowScreenshotSupported) {
            val captureStartedAt = SystemClock.elapsedRealtime()
            val result = runCatching {
                service.captureScreenshotExcludingOverlays(excludedPackages)
            }.getOrNull()
            val bitmap = result?.bitmap
            if (bitmap != null) {
                val capturedAt = SystemClock.elapsedRealtime()
                val image = try {
                    runCatching {
                        AgentImageCodec.fromScreenBitmap(bitmap, source = "screen")
                    }.onFailure { throwable ->
                        logger.warn(
                            "Agent device action=encode_screenshot outcome=failed " +
                                "source=accessibility type=${throwable.javaClass.simpleName}"
                        )
                    }.getOrNull()
                } finally {
                    bitmap.recycle()
                }
                if (image != null) {
                    logger.debug {
                        "Agent device action=capture_screenshot outcome=completed source=accessibility " +
                            "capture_ms=${capturedAt - captureStartedAt} " +
                            "encode_ms=${SystemClock.elapsedRealtime() - capturedAt} " +
                            "image=${image.width}x${image.height} bytes=${image.bytes}"
                    }
                }
                if (image != null && image.bytes > 0) {
                    return ScreenCapture(
                        image = image,
                        source = "accessibility",
                        complete = result.complete,
                        partial = result.partial,
                        expectedWindows = result.expectedWindows,
                        capturedWindows = result.capturedWindows,
                        missingWindowIds = result.missingWindowIds,
                        failureCodes = result.failureCodes,
                        timedOut = result.timedOut,
                        criticalWindowMissing = result.criticalWindowMissing,
                    )
                }
            }
            if (result?.criticalWindowMissing == true) {
                logger.warn(
                    "Agent device action=capture_screenshot outcome=failed " +
                        "reason=critical_window_missing failures=${result.failureCodes.size}"
                )
                return ScreenCapture(
                    image = null,
                    source = "accessibility",
                    complete = false,
                    partial = false,
                    expectedWindows = result.expectedWindows,
                    capturedWindows = result.capturedWindows,
                    missingWindowIds = result.missingWindowIds,
                    failureCodes = result.failureCodes,
                    timedOut = result.timedOut,
                    criticalWindowMissing = true,
                )
            }
        }
        val useRoot = rootAvailable()
        if (
            (!useRoot && context?.let(WirelessAdbRuntime::canAttemptConnection) != true) ||
            !ScreenshotOutcomePolicy.mayFallbackToRoot(
                excludedPackagesPresent = excludedPackages.isNotEmpty(),
                criticalWindowMissing = false,
            )
        ) {
            val code = if (!windowScreenshotSupported) {
                "WINDOW_SCREENSHOT_UNSUPPORTED"
            } else {
                "SCREENSHOT_UNAVAILABLE"
            }
            logger.debug {
                "Agent device action=capture_screenshot outcome=unavailable " +
                    "code=$code excludedPackages=${excludedPackages.size}"
            }
            return ScreenCapture.failed(source = "accessibility", code = code)
        }
        val source = if (useRoot) "root" else "wireless_adb"
        logger.debug { "Agent device action=capture_screenshot outcome=fallback source=$source" }
        val screenBytes = if (useRoot) {
            val result = runSuBytes("screencap -p", timeoutSeconds = 8)
            if (result.exitCode != 0 || result.output.isEmpty()) {
                logger.warn("Agent device action=capture_screenshot outcome=failed source=$source exitCode=${result.exitCode}")
                return ScreenCapture.failed(source = source)
            }
            result.output
        } else {
            val result = WirelessAdbRuntime.captureScreenshot(requireNotNull(context))
            if (!result.ok || result.stdout.isEmpty()) {
                return ScreenCapture.failed(source = source, code = result.readFailureCode())
            }
            result.stdout
        }
        val encodeStartedAt = SystemClock.elapsedRealtime()
        val image = runCatching {
            AgentImageCodec.fromScreenBytes(screenBytes, source = "screen")
        }.onFailure { throwable ->
            logger.warn(
                "Agent device action=encode_screenshot outcome=failed source=$source " +
                    "type=${throwable.javaClass.simpleName}"
            )
        }.getOrNull() ?: return ScreenCapture.failed(source = source, code = "SCREENSHOT_DECODE_FAILED")
        logger.debug {
            "Agent device action=capture_screenshot outcome=completed source=$source " +
                "encode_ms=${SystemClock.elapsedRealtime() - encodeStartedAt} " +
                "image=${image.width}x${image.height} bytes=${image.bytes}"
        }
        return ScreenCapture(
            image = image,
            source = source,
            complete = true,
            partial = false,
            expectedWindows = 1,
            capturedWindows = 1,
        )
    }

    private fun dumpUiNodes(maxNodes: Int): List<UiNode> {
        return dumpUiNodes(maxNodes, Display.DEFAULT_DISPLAY)
    }

    private fun dumpUiNodes(maxNodes: Int, displayId: Int): List<UiNode> {
        if (!canUseShell(displayId)) return emptyList()
        val useRoot = rootAvailable()
        val result = if (useRoot) runSuText(
            "uiautomator dump --compressed /data/local/tmp/nexo_window.xml >/dev/null && " +
                "cat /data/local/tmp/nexo_window.xml && rm -f /data/local/tmp/nexo_window.xml",
            timeoutSeconds = 10,
        ) else {
            val read = context?.let(WirelessAdbRuntime::readUiTree) ?: return emptyList()
            if (!read.ok || read.stdout.isEmpty()) {
                logger.warn("Agent device action=dump_ui outcome=failed source=wireless_adb code=${read.readFailureCode()}")
                return emptyList()
            }
            ShellTextResult(0, read.outputText())
        }
        if (result.exitCode != 0 || result.output.isBlank()) {
            logger.warn(
                "Agent device action=dump_ui outcome=failed source=${if (useRoot) "root" else "wireless_adb"} " +
                    "exitCode=${result.exitCode} outputChars=${result.output.length}"
            )
            return emptyList()
        }
        return parseUiNodes(result.output, maxNodes)
    }

    private fun parseUiNodes(xml: String, maxNodes: Int): List<UiNode> {
        val nodes = mutableListOf<UiNode>()
        val parser = XmlPullParserFactory.newInstance().newPullParser()
        parser.setInput(StringReader(xml))
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT && nodes.size < maxNodes) {
            if (event == XmlPullParser.START_TAG && parser.name == "node") {
                val visible = parser.attr("visible-to-user") != "false"
                val bounds = parser.attr("bounds").toRectOrNull()
                if (visible && bounds != null && bounds.width() > 2 && bounds.height() > 2) {
                    val text = parser.attr("text").take(120)
                    val desc = parser.attr("content-desc").take(120)
                    val clickable = parser.attr("clickable").toBoolean()
                    val scrollable = parser.attr("scrollable").toBoolean()
                    val focused = parser.attr("focused").toBoolean()
                    val enabled = parser.attr("enabled") != "false"
                    if (text.isNotBlank() || desc.isNotBlank() || clickable || scrollable || focused) {
                        nodes += UiNode(
                            index = nodes.size,
                            text = text,
                            desc = desc,
                            className = parser.attr("class"),
                            packageName = parser.attr("package"),
                            viewId = parser.attr("resource-id"),
                            bounds = bounds,
                            clickable = clickable,
                            longClickable = parser.attr("long-clickable").toBoolean(),
                            scrollable = scrollable,
                            focused = focused,
                            editable = parser.attr("class").contains("EditText", ignoreCase = true),
                            password = parser.attr("password").toBoolean(),
                            enabled = enabled,
                            checked = parser.attr("checked").toBoolean()
                                .takeIf { parser.attr("checkable").toBoolean() },
                            selected = parser.attr("selected").toBoolean(),
                        )
                    }
                }
            }
            event = parser.next()
        }
        return nodes
    }

    private fun focusedWindow(): JSONObject {
        val useRoot = rootAvailable()
        val output = if (useRoot) {
            runSuText("dumpsys window", timeoutSeconds = 8).output
        } else {
            val read = context?.let(WirelessAdbRuntime::readWindowState)
            if (read == null || !read.ok || read.stdout.isEmpty()) {
                return JSONObject().put("source", "unavailable").put("code", read?.readFailureCode())
            }
            read.outputText()
        }
        if (output.isBlank()) return JSONObject().put("source", "unavailable")
        val result = ShellTextResult(0, output)
        val focused = FocusedWindowParser.parse(result.output)
        return JSONObject()
            .put("source", if (useRoot) "root" else "wireless_adb")
            .put("raw", focused?.rawLine?.take(240).orEmpty())
            .put("component", focused?.component.orEmpty())
            .put("package", focused?.packageName.orEmpty())
    }

    private fun screenSize(displayId: Int = Display.DEFAULT_DISPLAY): Pair<Int, Int> {
        if (CanvasRoutingPolicy.isVirtualDisplay(displayId)) {
            val vd = VirtualDisplayController.snapshotFor(guiLease)
            if (vd?.active == true && vd.displayId == displayId && vd.width > 0 && vd.height > 0) {
                return vd.width to vd.height
            }
        }
        accessibilityClient()?.displaySize(displayId)?.let { return it }
        val output = if (rootAvailable()) {
            runSuText("wm size", timeoutSeconds = 5).output
        } else {
            val read = context?.let(WirelessAdbRuntime::readDisplaySize) ?: throw DeviceControlUnavailableException()
            if (!read.ok || read.stdout.isEmpty()) throw DeviceControlUnavailableException(read.readFailureCode())
            read.outputText()
        }
        if (output.isBlank()) throw DeviceControlUnavailableException()
        val result = ShellTextResult(0, output)
        return AndroidDisplaySizeParser.parse(result.output)
            ?: error("无法读取屏幕尺寸：${result.output.take(160)}")
    }

    private fun screenContentBounds(displayId: Int = Display.DEFAULT_DISPLAY): Rect {
        val (width, height) = screenSize(displayId)
        return Rect(
            0,
            (height * 0.1f).toInt(),
            width,
            (height * 0.9f).toInt(),
        )
    }

    private fun rootScroll(
        tool: String,
        direction: ScrollDirection,
        bounds: Rect,
        beforeNodes: List<UiNode>,
        maxNodes: Int,
        targetIndex: Int?,
        amount: ScrollAmount = ScrollAmount.PAGE,
        displayId: Int = Display.DEFAULT_DISPLAY,
        expectedLease: VirtualDisplayLease? = guiLease,
    ): String {
        val startedAt = SystemClock.elapsedRealtime()
        val gesture = direction.gestureWithin(bounds, amount)
            ?: return scrollErrorJson(
                tool,
                direction,
                "INVALID_NODE_BOUNDS",
                "滚动区域过小或不在屏幕内",
            )
        val command = "${inputCommandPrefix(displayId)} swipe ${gesture.start.x} ${gesture.start.y} " +
            "${gesture.end.x} ${gesture.end.y} 300"
        var commandResult: ShellTextResult? = null
        val invoke = { commandResult = runInputCommand(command, timeoutSeconds = 8) }
        val dispatched = if (CanvasRoutingPolicy.isVirtualDisplay(displayId)) {
            VirtualDisplayController.dispatchIfLeaseCurrent(expectedLease, invoke)
        } else {
            invoke()
            true
        }
        if (!dispatched) return scrollErrorJson(
            tool, direction, "DISPLAY_LEASE_EXPIRED",
            "虚拟屏操作所属会话已变化；本次滚动未发送，请重新观察后再操作。",
        )
        val result = commandResult ?: return scrollErrorJson(
            tool, direction, "ACTION_FAILED", "Root 滚动命令未返回结果",
        )
        if (result.outcomeUnknown) {
            return scrollErrorJson(tool, direction, "ACTION_OUTCOME_UNKNOWN", result.unknownOutcomeMessage())
        }
        if (result.output == "ROOT_REQUIRED" && result.exitCode == -1) return rootRequired()
        val commandOutcome = ShellActionOutcomePolicy.classify(result.exitCode)
        if (commandOutcome == ShellActionOutcomePolicy.Outcome.FAILED) {
            return scrollErrorJson(
                tool,
                direction,
                "COMMAND_FAILED",
                result.output.ifBlank { "exit=${result.exitCode}" },
            )
        }
        if (commandOutcome == ShellActionOutcomePolicy.Outcome.SUCCEEDED) {
            Thread.sleep(450L)
        }
        val afterNodes = dumpUiNodes(maxNodes)
        val inferredDelta = inferRootScrollDelta(beforeNodes, afterNodes, bounds, direction)
        val evidence = ScrollEvidenceContract.classify(
            direction = direction,
            delta = inferredDelta,
            movementSource = inferredDelta?.let { ScrollMovementSource.ANCHOR_MOTION },
            atBoundary = false,
        )
        val moved = evidence == ScrollEvidence.MOVED_BY_ANCHOR_MOTION
        val json = JSONObject()
            .put("ok", moved)
            .put("tool", tool)
            .put("direction", direction.name.lowercase())
            .put("moved", moved)
            .put("at_boundary", JSONObject.NULL)
            .put("executor", "root")
            .put("method", "INPUT_SWIPE")
            .put("verified_by", if (moved) "ui_node_motion" else "none")
            .put("elapsed_ms", SystemClock.elapsedRealtime() - startedAt)
        inferredDelta?.let { delta ->
            if (direction.axis == ScrollAxis.VERTICAL) {
                json.put("delta_y", delta)
            } else {
                json.put("delta_x", delta)
            }
        }
        if (targetIndex != null) json.put("target_index", targetIndex)
        if (!moved) {
            if (commandOutcome == ShellActionOutcomePolicy.Outcome.TIMED_OUT) {
                json
                    .put("code", "ACTION_OUTCOME_UNKNOWN")
                    .put(
                        "message",
                        "Root 滚动命令超时，动作可能已经执行但位移无法确认；请先重新观察",
                    )
            } else if (evidence == ScrollEvidence.DIRECTION_MISMATCH) {
                json
                    .put("code", "DIRECTION_MISMATCH")
                    .put("message", "界面向请求方向的反方向移动")
            } else {
                json
                    .put("code", "ACTION_OUTCOME_UNKNOWN")
                    .put(
                        "message",
                        "滚动手势已发出，但无法确认方向或位移；请先重新观察，禁止直接重试",
                    )
            }
        }
        return json.toString()
    }

    private fun resolveUiAutomatorNode(
        observation: ElementObservation,
        index: Int,
    ): ResolvedUiAutomatorNode? {
        if (observation.source != ElementSource.UIAUTOMATOR) return null
        val original = observation.nodes.firstOrNull { node -> node.index == index } ?: return null
        val currentNodes = dumpUiNodes(observation.maxNodes)
        if (uiTreeSignature(currentNodes) != observation.treeSignature) return null
        val current = currentNodes.firstOrNull { node -> node.index == index } ?: return null
        val matched = current.takeIf { candidate ->
            candidate.packageName == original.packageName &&
                candidate.className == original.className &&
                candidate.viewId == original.viewId &&
                candidate.text == original.text &&
                candidate.desc == original.desc &&
                candidate.bounds == original.bounds &&
                candidate.clickable == original.clickable &&
                candidate.longClickable == original.longClickable &&
                candidate.scrollable == original.scrollable &&
                candidate.editable == original.editable &&
                candidate.password == original.password &&
                candidate.enabled == original.enabled
        }
        return matched?.let { node -> ResolvedUiAutomatorNode(node, currentNodes) }
    }

    /**
     * Root 滚动只能用滚动前后都唯一存在的稳定节点证明方向；任意树变化不足以证明滚动。
     * 屏幕内容向上移动代表滚动位置向下，因此最后要反转节点位移符号。
     */
    private fun inferRootScrollDelta(
        beforeNodes: List<UiNode>,
        afterNodes: List<UiNode>,
        region: Rect,
        direction: ScrollDirection,
    ): Int? {
        if (beforeNodes.isEmpty() || afterNodes.isEmpty()) return null

        fun UiNode.motionKey(): String? {
            if (viewId.isBlank() && text.isBlank() && desc.isBlank()) return null
            return "$packageName|$className|$viewId|$text|$desc"
        }

        fun uniqueNodes(nodes: List<UiNode>): Map<String, UiNode> = nodes
            .asSequence()
            .filter { node -> Rect.intersects(node.bounds, region) }
            .mapNotNull { node -> node.motionKey()?.let { key -> key to node } }
            .groupBy({ pair -> pair.first }, { pair -> pair.second })
            .mapNotNull { (key, matches) ->
                matches.singleOrNull()?.let { node -> key to node }
            }
            .toMap()

        val before = uniqueNodes(beforeNodes)
        val after = uniqueNodes(afterNodes)
        val contentDeltas = before.mapNotNull { (key, oldNode) ->
            val newNode = after[key] ?: return@mapNotNull null
            val oldAxis = if (direction.axis == ScrollAxis.VERTICAL) oldNode.centerY else oldNode.centerX
            val newAxis = if (direction.axis == ScrollAxis.VERTICAL) newNode.centerY else newNode.centerX
            newAxis - oldAxis
        }
        return RootScrollMotionContract.inferScrollDelta(contentDeltas)
    }

    private fun uiTreeSignature(nodes: List<UiNode>, region: Rect? = null): String =
        nodes.asSequence()
            .filter { node -> region == null || Rect.intersects(node.bounds, region) }
            .joinToString(separator = "\u001f") { node ->
            "${node.packageName}|${node.className}|${node.viewId}|${node.text}|" +
                "${node.desc}|${node.bounds.toShortString()}"
        }

    private fun inputCommand(command: String, tool: String, lease: VirtualDisplayLease? = null): String {
        val result = runInputCommand(command, timeoutSeconds = 8, lease = lease)
        if (result.output == "GUI_DISPLAY_LEASE_REJECTED" && result.exitCode == -1) return leaseRejectionJson(tool, lease)
        if (result.outcomeUnknown) return errorJson("ACTION_OUTCOME_UNKNOWN", result.unknownOutcomeMessage())
        if (result.output in setOf("ROOT_REVOKED", "WIRELESS_ADB_REVOKED")) {
            return errorJson(result.output, result.output)
        }
        if (result.output == "ROOT_REQUIRED" && result.exitCode == -1) return rootRequired()
        return when (ShellActionOutcomePolicy.classify(result.exitCode)) {
            ShellActionOutcomePolicy.Outcome.SUCCEEDED -> {
                if (lease == null) waitForUiSettle(tool)
                JSONObject()
                    .put("ok", true)
                    .put("tool", tool)
                    .toString()
            }
            ShellActionOutcomePolicy.Outcome.TIMED_OUT -> errorJson(
                "ACTION_OUTCOME_UNKNOWN",
                "Root 动作命令超时，动作可能已经执行；请先重新观察，避免重复操作",
            )
            ShellActionOutcomePolicy.Outcome.FAILED ->
                errorJson("COMMAND_FAILED", result.output.ifBlank { "exit=${result.exitCode}" })
        }
    }

    private fun inputCommandForLease(
        command: String,
        tool: String,
        displayId: Int,
        expectedLease: VirtualDisplayLease?,
    ): String {
        if (!CanvasRoutingPolicy.isVirtualDisplay(displayId)) return inputCommand(command, tool)
        if (expectedLease == null || !isActionLeaseCurrent(displayId, expectedLease)) {
            return leaseRejectionJson(tool, expectedLease)
        }
        return inputCommand(command, tool, expectedLease)
    }

    private fun dispatchNodeAction(
        displayId: Int,
        lease: VirtualDisplayLease?,
        action: () -> AgentAccessibilityService.NodeActionResult,
    ): AgentAccessibilityService.NodeActionResult {
        if (!CanvasRoutingPolicy.isVirtualDisplay(displayId)) return action()
        var result: AgentAccessibilityService.NodeActionResult? = null
        VirtualDisplayController.dispatchIfLeaseCurrent(lease) { result = action() }
        return result ?: AgentAccessibilityService.NodeActionResult.failure(
            "DISPLAY_LEASE_EXPIRED", "虚拟屏操作所属会话已变化，请重新观察后再操作。",
        )
    }

    private fun bridgeOutcomeUnknown(tool: String): String = JSONObject(
        nodeActionJson(tool, AgentAccessibilityService.NodeActionResult.outcomeUnknown()),
    ).put("executor", "virtual_display_rpc").toString()

    private fun waitForUiSettle(tool: String) {
        val delayMs = when (tool) {
            "tap", "long_press", "press_key" -> 350L
            "swipe" -> 650L
            "input_text" -> 500L
            else -> 250L
        }
        Thread.sleep(delayMs)
    }

    private fun inputCommandPrefix(displayId: Int): String =
        if (CanvasRoutingPolicy.isVirtualDisplay(displayId)) "input -d $displayId" else "input"

    private fun validatePoint(x: Int, y: Int, displayId: Int = Display.DEFAULT_DISPLAY) {
        val (width, height) = screenSize(displayId)
        require(x in 0 until width && y in 0 until height) {
            "坐标超出屏幕范围：($x,$y) not in ${width}x$height"
        }
    }

    private fun List<UiNode>.toJsonArray(screenSize: Pair<Int, Int>): JSONArray =
        JSONArray().also { array ->
            forEach { node -> array.put(node.toJson(screenSize)) }
        }

    private fun UiNode.toJson(screenSize: Pair<Int, Int>): JSONObject =
        JSONObject()
            .put("index", index)
            .put("text", text)
            .put("desc", desc)
            .put("class", className)
            .put("package", packageName)
            .put("view_id", viewId)
            .put("bounds", bounds.toShortString())
            .put("clickable", clickable)
            .put("long_clickable", longClickable)
            .put("scrollable", scrollable)
            .put("focused", focused)
            .put("editable", editable)
            .put("password", password)
            .put("enabled", enabled)
            .apply {
                if (centerX in 0 until screenSize.first && centerY in 0 until screenSize.second) {
                    put("center", JSONObject().put("x", centerX).put("y", centerY))
                }
                checked?.let { put("checked", it) }
                if (selected) put("selected", true)
                if (hint.isNotBlank()) put("hint", hint)
            }

    private fun XmlPullParser.attr(name: String): String =
        getAttributeValue(null, name).orEmpty()

    private fun String.toRectOrNull(): Rect? {
        val match = Regex("""\[(\-?\d+),(\-?\d+)]\[(\-?\d+),(\-?\d+)]""").find(this) ?: return null
        return Rect(
            match.groupValues[1].toInt(),
            match.groupValues[2].toInt(),
            match.groupValues[3].toInt(),
            match.groupValues[4].toInt()
        )
    }

    private fun tryRootImeInput(text: String, replaceExisting: Boolean): ShellTextResult {
        val lifetime = RootAccess.executionLifetime
        var uncertain: ShellTextResult? = null
        val injected = NexoVirtualImeHelper.tryInjectText(
            context, text, replaceExisting, canContinue = { !lifetime.isRevoked },
        ) { command ->
            val result = runSuText(command, 4L, lifetime = lifetime)
            if (result.outcomeUnknown) uncertain = result
            result.exitCode to result.output
        }
        return uncertain ?: ShellTextResult(if (injected) 0 else -1, "")
    }

    private fun runSuText(
        command: String,
        timeoutSeconds: Long,
        lease: VirtualDisplayLease? = null,
        lifetime: RootExecutionLifetime = RootAccess.executionLifetime,
    ): ShellTextResult {
        if (lifetime.isRevoked) return ShellTextResult(-1, "ROOT_REVOKED")
        if (!rootAvailable()) return ShellTextResult(-1, "ROOT_REQUIRED")
        val result = runRootProcess(command, timeoutSeconds, lease, lifetime)
        val output = listOf(result.output.decodeToString(), result.stderr.decodeToString())
            .filter(String::isNotBlank).joinToString("\n").trim()
        return ShellTextResult(result.exitCode, output, result.outcomeUnknown)
    }

    private fun canUseShell(displayId: Int): Boolean = rootAvailable() ||
        displayId == Display.DEFAULT_DISPLAY && context?.let(WirelessAdbRuntime::canAttemptConnection) == true

    private fun runInputCommand(command: String, timeoutSeconds: Long, lease: VirtualDisplayLease? = null): ShellTextResult {
        if (rootAvailable()) return runSuText(command, timeoutSeconds, lease)
        if (lease != null) return ShellTextResult(-1, "ROOT_REQUIRED")
        if (context == null) {
            return ShellTextResult(-1, "WIRELESS_ADB_DISABLED")
        }
        val result = WirelessAdbRuntime.executeInputCommand(context, command)
        return ShellTextResult(
            exitCode = result.exitCode ?: -1,
            output = result.outputText().ifBlank { result.errorCode },
            outcomeUnknown = result.outcomeUnknown,
        )
    }

    private fun runSuBytes(command: String, timeoutSeconds: Long): ShellBytesResult {
        if (!rootAvailable()) return ShellBytesResult(-1, ByteArray(0), "ROOT_REQUIRED")
        val result = runRootProcess(command, timeoutSeconds)
        return ShellBytesResult(result.exitCode, result.output, result.stderr.decodeToString())
    }

    private fun runRootProcess(
        command: String,
        timeoutSeconds: Long,
        lease: VirtualDisplayLease? = null,
        lifetime: RootExecutionLifetime = RootAccess.executionLifetime,
    ): ProcessBytesResult {
        val envelope = RootCommandEnvelope(command)
        val result = runProcess(timeoutSeconds, envelope.script, lease, lifetime)
        val rootOutput = envelope.inspect(result.stderr.decodeToString())
        if (rootOutput.granted) {
            RuntimeInvocationScope.recordDeviceExecution(DeviceExecutionChannel.ROOT, DeviceExecutionStage.ROOT_VERIFIED)
        }
        val completed = result.exitCode >= 0 && result.stderrComplete && !processSupervisor.isClosing
        if (rootOutput.denied(completed)) {
            if (rootOutput.confirmsDenial(result.exitCode)) RootAccess.markDenied(lifetime)
            logger.warn("Agent root access outcome=not_verified code=ROOT_REQUIRED")
            return ProcessBytesResult(-1, ByteArray(0), "ROOT_REQUIRED".toByteArray())
        }
        return result.copy(stderr = rootOutput.stderr.toByteArray())
    }

    private fun runProcess(
        timeoutSeconds: Long,
        command: String,
        lease: VirtualDisplayLease?,
        lifetime: RootExecutionLifetime,
    ): ProcessBytesResult {
        var dispatched = false
        fun startRootProcess() = processSupervisor.startShellProcess(
            "root", command, mergeStderr = false, rootLifetime = lifetime,
            onProcessStarted = {
                dispatched = true
                RuntimeInvocationScope.recordDeviceExecution(DeviceExecutionChannel.ROOT, DeviceExecutionStage.PROCESS_STARTED)
            },
        )
        val process = (if (lease == null) {
            startRootProcess()
        } else {
            var started: Process? = null
            if (!VirtualDisplayController.dispatchIfLeaseCurrent(lease) {
                    started = startRootProcess()
                }) return ProcessBytesResult(-1, ByteArray(0), "GUI_DISPLAY_LEASE_REJECTED".toByteArray())
            started
        })
            ?: return if (lifetime.isRevoked) revokedRootProcess(dispatched)
            else ProcessBytesResult(-1, ByteArray(0), "GUI_PROCESS_UNAVAILABLE".toByteArray())

        val output = ByteArrayOutputCollector()
        val stderr = ByteArrayOutputCollector()
        val outputThread = thread(name = "agent-root-stdout") {
            process.inputStream.use { input -> output.readFrom(input) }
        }
        val stderrThread = thread(name = "agent-root-stderr") {
            process.errorStream.use { input -> stderr.readFrom(input) }
        }

        try {
            val finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS)
            if (lifetime.isRevoked) return revokedRootProcess(dispatched = true)
            if (!finished) {
                finishProcess(process)
                outputThread.join(500)
                stderrThread.join(500)
                return ProcessBytesResult(
                    ShellActionOutcomePolicy.PROCESS_TIMEOUT_EXIT_CODE,
                    output.bytes(),
                    "命令执行超时".toByteArray(),
                )
            }
            outputThread.join(500)
            stderrThread.join(500)
            if (lifetime.isRevoked) return revokedRootProcess(dispatched = true)
            return ProcessBytesResult(process.exitValue(), output.bytes(), stderr.bytes(), stderr.completed)
        } catch (interrupted: InterruptedException) {
            Thread.currentThread().interrupt()
            throw interrupted
        } finally {
            finishProcess(process)
        }
    }

    private fun revokedRootProcess(dispatched: Boolean) = ProcessBytesResult(
        -1,
        ByteArray(0),
        (if (dispatched) "ROOT_OUTCOME_UNKNOWN" else "ROOT_REVOKED").toByteArray(),
        outcomeUnknown = dispatched,
    )

    private fun finishProcess(process: Process) {
        // 取消线程与执行线程可能同时回收；清理期间暂存中断，避免特权终止命令立即中断。
        val interrupted = Thread.interrupted()
        try {
            synchronized(process) {
                if (process.isAlive) processSupervisor.terminateAndReap(process)
                else processSupervisor.reapProcess(process)
                processSupervisor.unregisterProcess(process)
            }
        } finally {
            if (interrupted) Thread.currentThread().interrupt()
        }
    }

    private fun errorJson(code: String, message: String): String =
        JSONObject()
            .put("ok", false)
            .put("code", code)
            .put("message", message.take(240))
            .toString()

    private fun accessibilityUnavailable(): String = errorJson(
        "ACCESSIBILITY_UNAVAILABLE",
        "Nexo 无障碍服务未连接；请开启服务后重新观察屏幕",
    )

    private fun rootRequired(): String = errorJson("ROOT_REQUIRED", "此操作需要设备 Root 权限")

    /** The active GUI lease must name this display and still be the current session's lease. */
    private fun displayOwnedByGuiRun(displayId: Int): Boolean {
        val lease = guiLease ?: return false
        return lease.displayId == displayId && VirtualDisplayController.validate(lease)
    }

    private fun isActionLeaseCurrent(displayId: Int, lease: VirtualDisplayLease?): Boolean =
        !CanvasRoutingPolicy.isVirtualDisplay(displayId) ||
            lease != null && lease.displayId == displayId && VirtualDisplayController.validate(lease)

    private fun leaseRejectionJson(tool: String, expectedLease: VirtualDisplayLease?): String =
        when (VirtualDisplayController.leaseRejectionCode(expectedLease)) {
            "DISPLAY_VIEW_ONLY" -> errorJson("DISPLAY_VIEW_ONLY", "当前虚拟屏处于只读截帧模式（缺少触控权限）；请先开启 Root 或系统辅助保护后再试")
            "DISPLAY_USER_CONTROLLING" -> errorJson("DISPLAY_USER_CONTROLLING", "用户正在操作虚拟屏；$tool 未发送")
            else -> expiredDisplayLease(tool)
        }

    private fun expiredDisplayLease(tool: String): String = errorJson(
        "DISPLAY_LEASE_EXPIRED",
        "虚拟屏操作所属会话已变化；$tool 未发送，请重新观察后再操作。",
    )

    private fun displayOwnedByAnotherRun(): String = errorJson(
        "DISPLAY_OWNED_BY_ANOTHER_RUN",
        "虚拟屏正由另一个运行使用；本次未观察或操作该屏幕，请等待该运行结束。",
    )

    private fun scrollErrorJson(
        tool: String,
        direction: ScrollDirection?,
        code: String,
        message: String,
    ): String = JSONObject()
        .put("ok", false)
        .put("tool", tool)
        .put("direction", direction?.name?.lowercase() ?: JSONObject.NULL)
        .put("moved", false)
        .put("at_boundary", JSONObject.NULL)
        .put("code", code)
        .put("message", message.take(240))
        .toString()

    private fun nodeActionJson(
        tool: String,
        result: AgentAccessibilityService.NodeActionResult,
    ): String {
        val json = JSONObject()
            .put("ok", result.ok)
            .put("tool", tool)
            .put("executor", "accessibility")
        if (result.method.isNotBlank()) json.put("method", result.method)
        if (result.clipboardWritten) json.put("clipboard_written", true)
        result.verified?.let { verified -> json.put("verified", verified) }
        if (!result.ok) {
            json
                .put("code", result.code)
                .put("message", result.message.take(240))
        }
        return json.toString()
    }

    private fun scrollActionJson(
        tool: String,
        result: AgentAccessibilityService.ScrollActionResult,
    ): String {
        val json = JSONObject()
            .put("ok", result.ok)
            .put("tool", tool)
            .put("direction", result.direction.name.lowercase())
            .put("moved", result.moved)
            .put("at_boundary", result.atBoundary ?: JSONObject.NULL)
            .put("executor", "accessibility")
            .put("method", result.method)
            .put("verified_by", result.verifiedBy)
            .put("elapsed_ms", result.elapsedMs)
        result.deltaX?.let { json.put("delta_x", it) }
        result.deltaY?.let { json.put("delta_y", it) }
        result.targetIndex?.let { json.put("target_index", it) }
        if (!result.ok) {
            json
                .put("code", result.code)
                .put("message", result.message.take(240))
        }
        return json.toString()
    }

    private fun String.rewriteTool(tool: String): String =
        runCatching { JSONObject(this).put("tool", tool).toString() }.getOrDefault(this)

    private fun okJson(tool: String, executor: String): String =
        JSONObject()
            .put("ok", true)
            .put("tool", tool)
            .put("executor", executor)
            .toString()

    private fun AgentAccessibilityService.UiNode.toUiNode(): UiNode =
        UiNode(
            index = index,
            text = text,
            desc = desc,
            className = className,
            packageName = packageName,
            viewId = viewId,
            bounds = bounds,
            clickable = clickable,
            longClickable = longClickable,
            scrollable = scrollable,
            focused = focused,
            editable = editable,
            password = password,
            enabled = enabled,
            checked = checked,
            selected = selected,
            hint = hint,
        )

    private data class ShellTextResult(val exitCode: Int, val output: String, val outcomeUnknown: Boolean = false) {
        fun unknownOutcomeMessage(): String =
            if (output == "ROOT_OUTCOME_UNKNOWN") "Root 授权已撤销，动作可能已经执行。请先重新观察，避免重复操作。"
            else WIRELESS_ADB_OUTCOME_UNKNOWN
    }
    private data class ShellBytesResult(val exitCode: Int, val output: ByteArray, val stderr: String)
    private data class ProcessBytesResult(
        val exitCode: Int,
        val output: ByteArray,
        val stderr: ByteArray,
        val stderrComplete: Boolean = false,
        val outcomeUnknown: Boolean = false,
    )
    private data class ResolvedUiAutomatorNode(
        val node: UiNode,
        val currentNodes: List<UiNode>,
    )

    private data class ScreenCapture(
        val image: AgentModelClient.ModelImage?,
        val source: String,
        val complete: Boolean,
        val partial: Boolean,
        val expectedWindows: Int,
        val capturedWindows: Int,
        val missingWindowIds: List<Int> = emptyList(),
        val failureCodes: Map<Int, Int> = emptyMap(),
        val timedOut: Boolean = false,
        val criticalWindowMissing: Boolean = false,
        val requested: Boolean = true,
        val code: String? = null,
    ) {
        fun toJson(): JSONObject {
            val failures = JSONArray()
            failureCodes.forEach { (windowId, errorCode) ->
                failures.put(
                    JSONObject()
                        .put("window_id", windowId)
                        .put("error_code", errorCode),
                )
            }
            return JSONObject()
                .put("requested", requested)
                .put("source", source)
                .put(
                    "quality",
                    ScreenshotOutcomePolicy.classify(
                        requested = requested,
                        hasImage = image != null,
                        complete = complete,
                    ).wireName,
                )
                .put("complete", complete)
                .put("partial", partial)
                .put("expected_windows", expectedWindows)
                .put("captured_windows", capturedWindows)
                .put("missing_window_ids", JSONArray(missingWindowIds))
                .put("failures", failures)
                .put("timed_out", timedOut)
                .put("critical_window_missing", criticalWindowMissing)
                .also { result -> code?.let { result.put("code", it) } }
        }

        companion object {
            fun notRequested(): ScreenCapture = ScreenCapture(
                image = null,
                source = "none",
                complete = false,
                partial = false,
                expectedWindows = 0,
                capturedWindows = 0,
                requested = false,
            )

            fun failed(source: String, code: String? = null): ScreenCapture = ScreenCapture(
                image = null,
                source = source,
                complete = false,
                partial = false,
                expectedWindows = 0,
                capturedWindows = 0,
                code = code,
            )
        }
    }

    private class ByteArrayOutputCollector {
        private val output = java.io.ByteArrayOutputStream()
        @Volatile var completed: Boolean = false
            private set

        fun readFrom(input: java.io.InputStream) {
            runCatching {
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) {
                        completed = true
                        break
                    }
                    output.write(buffer, 0, read)
                }
            }.onFailure { throwable ->
                if (throwable !is IOException) throw throwable
            }
        }

        fun bytes(): ByteArray = output.toByteArray()
    }

    companion object {
        private const val WIRELESS_ADB_OUTCOME_UNKNOWN =
            "无线调试连接中断，动作可能已经执行。请先重新观察，避免重复操作。"
        private const val MAX_INPUT_TEXT_CHARS = 1_000
        private const val MAX_REPLACE_TEXT_CHARS = 4_000
        private const val MAX_CLIPBOARD_TEXT_CHARS = 20_000
        private val ROOT_OBSERVATION_IDS = AtomicLong(0)
    }
}
