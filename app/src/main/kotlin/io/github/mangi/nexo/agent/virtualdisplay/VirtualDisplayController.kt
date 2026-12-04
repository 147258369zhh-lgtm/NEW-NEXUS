package io.github.mangi.nexo.agent.virtualdisplay

import io.github.mangi.nexo.agent.runtime.DeviceExecutionChannel
import io.github.mangi.nexo.agent.runtime.DeviceExecutionStage
import io.github.mangi.nexo.agent.runtime.RuntimeInvocationScope
import android.app.ActivityManager
import android.app.ActivityOptions
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.graphics.Point
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.hardware.display.VirtualDisplayConfig
import android.media.Image
import android.media.ImageReader
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.SystemClock
import android.view.Display
import android.view.WindowManager
import androidx.core.graphics.scale
import io.github.mangi.nexo.agent.accessibility.AgentAccessibilityService
import io.github.mangi.nexo.agent.device.BoundedRootCommandExecutor
import io.github.mangi.nexo.agent.device.DeviceToolContract
import io.github.mangi.nexo.agent.device.RootAccess
import io.github.mangi.nexo.agent.terminal.ShellProcessSupervisor
import io.github.mangi.nexo.core.AndroidAgentLogger
import io.github.mangi.nexo.core.safeLogType
import io.github.mangi.nexo.config.Prefs
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import java.util.UUID
import kotlin.concurrent.thread
import kotlin.concurrent.withLock
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import org.json.JSONObject
import org.lsposed.hiddenapibypass.HiddenApiBypass

internal enum class VirtualDisplayBridgeInput { NOT_SENT, SENT, UNKNOWN }

internal data class VirtualDisplayBridgeReply(val body: JSONObject?)

internal fun VirtualDisplayBridgeReply?.inputOutcome(): VirtualDisplayBridgeInput = when {
    this == null -> VirtualDisplayBridgeInput.NOT_SENT
    body?.optBoolean("ok") == true -> VirtualDisplayBridgeInput.SENT
    body?.optString("code") == "UNKNOWN_CMD" -> VirtualDisplayBridgeInput.NOT_SENT
    else -> VirtualDisplayBridgeInput.UNKNOWN
}

/**
 * 虚拟屏会话与生命周期中枢。
 *
 * 画面通过常驻 [ImageReader] 接收：
 * - 收起时不制作 UI 位图，原画保留给截图和重新展开；
 * - 展开时预览独立发布，不逐帧刷新控制面板状态。
 * - Agent 调用 observe_screen(include_screenshot=true) 时直接提取最新原尺寸 Bitmap，无需等待无障碍截图冷却。
 */
/** Owns one virtual-display resource bundle. Each live display must have its own instance. */
internal class VirtualDisplaySessionController(
    internal val registryKey: String = UUID.randomUUID().toString(),
) {

    private val HEALTH_CHECK_INTERVAL_MS = 3_000L
    private val RECOVERY_WINDOW_MS = 60_000L
    private val MAX_RECOVERY_ATTEMPTS = 1

    private val lock = java.util.concurrent.locks.ReentrantLock()
    @Volatile private var disposed = false
    private val mutableSnapshots = MutableStateFlow(VirtualDisplaySnapshot.Inactive)
    val snapshots: StateFlow<VirtualDisplaySnapshot> = mutableSnapshots.asStateFlow()

    private val mutablePreview = MutableStateFlow<Bitmap?>(null)
    val preview = mutablePreview.asStateFlow()
    val previewSource = VirtualDisplayPreviewSource(preview, ::setPreviewHeight)
    @Volatile private var previewHeight = 0
    private var lastDecodedAt = 0L
    private var pictureGeneration = 0L
    private var pendingReadAt = 0L
    private var pendingReadEpoch = 0L
    private var lastPreviewAt = 0L
    private val manualBusy = java.util.concurrent.atomic.AtomicBoolean()
    private val touchSequenceGenerator = AtomicLong(0L)
    private val manualGeneration = AtomicLong(0L)
    private val sessionSequence = AtomicLong(0L)
    private val releaseGeneration = AtomicLong(0L)
    private val healthScheduleGeneration = AtomicLong(0L)
    private val manualInputExecutor = java.util.concurrent.Executors.newSingleThreadExecutor { action -> Thread(action, "nexo-vd-manual-input").apply { isDaemon = true } }
    private val healthExecutor: ScheduledExecutorService = Executors.newSingleThreadScheduledExecutor { action ->
        Thread(action, "nexo-vd-health").apply { isDaemon = true }
    }

    private var frameThread: HandlerThread? = null
    @Volatile private var frameHandler: Handler? = null
    private var imageReader: ImageReader? = null
    private var inProcessVirtualDisplay: VirtualDisplay? = null
    private var rootBridgeProcess: Process? = null
    private var rootSurfaceToken: String? = null
    private var processSupervisor: ShellProcessSupervisor? = null
    private val pendingRpcCommands = java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.CompletableFuture<JSONObject>>()

    private var activeDisplayId: Int = Display.DEFAULT_DISPLAY
    private var displayWidth: Int = 1080
    private var displayHeight: Int = 2400
    private var displayDensityDpi: Int = 420
    private var latestFullBitmap: Bitmap? = null
    private val mutedPackages = linkedSetOf<String>()
    private var controllerContext: Context? = null
    @Volatile private var rootAvailability: () -> Boolean = { RootAccess.isGranted }
    private var currentSessionId: String = ""
    private var currentBackend: VirtualDisplayBackend = VirtualDisplayBackend.NONE
    private var currentFlagProfile = VirtualDisplayFlagProfile.UNKNOWN
    private var healthCheck: ScheduledFuture<*>? = null
    private var recoveryAttempt: Int = 0
    private var lastRecoveryAtElapsedMs: Long = Long.MIN_VALUE
    private var recoveryInFlight: Boolean = false
    private var lastLaunch: LaunchSnapshot? = null
    private var unownedSinceElapsedMs: Long = 0L

    private sealed interface LaunchSnapshot {
        val packageName: String
        val appName: String
        val intent: Intent

        data class App(
            override val packageName: String,
            override val appName: String,
            override val intent: Intent,
        ) : LaunchSnapshot

        data class Uri(
            override val packageName: String,
            override val appName: String,
            override val intent: Intent,
        ) : LaunchSnapshot
    }

    private data class InProcessDisplayCreation(
        val display: VirtualDisplay,
        val flagProfile: VirtualDisplayFlagProfile,
    )

    private data class RootDisplayCreation(
        val displayId: Int,
        val flagProfile: VirtualDisplayFlagProfile,
    )

    fun isBackendAvailable(rootAvailable: Boolean, lsposedAvailable: Boolean): Boolean =
        rootAvailable || lsposedAvailable

    private fun setPreviewHeight(heightPx: Int) {
        val desired = heightPx.coerceIn(0, 1600)
        if (previewHeight == desired) return
        previewHeight = desired
        if (desired == 0) {
            mutablePreview.value = null
            return
        }
        // A still screen need not submit another buffer just because the user opened the panel.
        frameHandler?.post {
            val (image, reader) = lock.withLock { latestFullBitmap to imageReader }
            if (image != null) publishPreview(image, desired, SystemClock.elapsedRealtime(), force = true)
            if (reader != null) scheduleLatestRead(reader, immediate = true)
        }
    }

    fun currentLease(): VirtualDisplayLease? = lock.withLock { mutableSnapshots.value.lease }

    fun validate(lease: VirtualDisplayLease?): Boolean = lease != null && mutableSnapshots.value.lease == lease

    /** Accept focus evidence only for the exact active display lease and its current session. */
    internal fun recordFocusObservation(
        lease: VirtualDisplayLease?,
        observation: VirtualDisplayFocusObservation,
        observedAtElapsedMs: Long = SystemClock.elapsedRealtime(),
    ): Boolean = lock.withLock {
        val current = mutableSnapshots.value
        if (
            lease == null || current.lease != lease ||
            observation == VirtualDisplayFocusObservation.UNKNOWN || observedAtElapsedMs <= 0L
        ) return false
        mutableSnapshots.value = current.copy(
            focusObservation = observation,
            focusObservedAtElapsedMs = observedAtElapsedMs,
        )
        true
    }

    /** Fence an external display launch and its snapshot update against session/owner replacement. */
    internal fun dispatchIfSessionCurrent(
        expected: VirtualDisplaySnapshot,
        dispatch: () -> Unit,
    ): Boolean = lock.withLock {
        val current = mutableSnapshots.value
        if (
            !current.active || current.lifecycle != VirtualDisplayLifecycle.ACTIVE ||
            current.sessionId != expected.sessionId || current.displayId != expected.displayId ||
            current.ownerRunId != expected.ownerRunId ||
            (expected.lease != null && current.lease != expected.lease)
        ) return false
        if (current.failureReason == "HANDOFF_UNCONFIRMED" || current.failureReason == "LAUNCH_UNCONFIRMED" ||
            current.materializingToMain && !expected.materializingToMain) return false
        dispatch()
        true
    }

    internal fun dispatchIfManualTargetCurrent(target: VirtualDisplayGestureTarget, dispatch: () -> Unit): Boolean {
        // Runs on the accessibility main thread: refuse this gesture instead of spinning
        // behind a bridge start, audio restoration or display teardown.
        if (!lock.tryLock()) return false
        try {
            if (!virtualDisplayEnabled() || !target.matches(mutableSnapshots.value)) return false
            dispatch()
            return true
        } finally { lock.unlock() }
    }

    /** Non-blocking lease rejection code so callers distinguish VIEW_ONLY from genuine expiry. */
    internal fun leaseRejectionCode(lease: VirtualDisplayLease?): String = lock.withLock {
        val current = mutableSnapshots.value
        when {
            !virtualDisplayEnabled() -> "VIRTUAL_DISPLAY_DISABLED"
            lease == null || current.lease != lease -> "DISPLAY_LEASE_EXPIRED"
            current.userControlling -> "DISPLAY_USER_CONTROLLING"
            !current.canTryInput -> "DISPLAY_VIEW_ONLY"
            else -> "DISPLAY_LEASE_EXPIRED"
        }
    }

    private fun executeBridgeRpc(
        lease: VirtualDisplayLease?,
        cmd: String,
        params: JSONObject = JSONObject(),
        timeoutMs: Long = 2_500L,
    ): VirtualDisplayBridgeReply? {
        val reqId = UUID.randomUUID().toString()
        val future = java.util.concurrent.CompletableFuture<JSONObject>()
        val line = JSONObject(params.toString()).put("id", reqId).put("cmd", cmd).toString() + "\n"
        try {
            var attempted = false
            var written = false
            dispatchIfLeaseCurrent(lease) {
                val process = rootBridgeProcess?.takeIf { it.isAlive } ?: return@dispatchIfLeaseCurrent
                pendingRpcCommands[reqId] = future
                attempted = true
                written = runCatching {
                    RuntimeInvocationScope.recordDeviceExecution(DeviceExecutionChannel.VIRTUAL_DISPLAY_RPC, DeviceExecutionStage.REQUEST_STARTED)
                    process.outputStream.write(line.toByteArray(Charsets.UTF_8))
                    process.outputStream.flush()
                }.isSuccess
            }
            if (!attempted) return null
            val reply = if (written) {
                try {
                    future.get(timeoutMs, TimeUnit.MILLISECONDS)
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    null
                } catch (_: java.util.concurrent.TimeoutException) {
                    null
                } catch (_: java.util.concurrent.ExecutionException) {
                    null
                } catch (_: java.util.concurrent.CancellationException) {
                    null
                }
            } else null
            if (reply != null) {
                RuntimeInvocationScope.recordDeviceExecution(DeviceExecutionChannel.VIRTUAL_DISPLAY_RPC, DeviceExecutionStage.REPLY_RECEIVED)
            }
            return VirtualDisplayBridgeReply(reply)
        } finally {
            pendingRpcCommands.remove(reqId)
        }
    }

    internal fun injectTapRpc(lease: VirtualDisplayLease?, x: Int, y: Int): VirtualDisplayBridgeInput =
        executeBridgeRpc(lease, "tap", JSONObject().put("x", x).put("y", y)).inputOutcome()

    internal fun injectLongPressRpc(lease: VirtualDisplayLease?, x: Int, y: Int, durationMs: Int): VirtualDisplayBridgeInput =
        executeBridgeRpc(lease, "long_press", JSONObject().put("x", x).put("y", y).put("duration_ms", durationMs),
            timeoutMs = durationMs + 2_500L).inputOutcome()

    internal fun injectSwipeRpc(lease: VirtualDisplayLease?, x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Int): VirtualDisplayBridgeInput =
        executeBridgeRpc(lease, "swipe", JSONObject().put("x1", x1).put("y1", y1).put("x2", x2).put("y2", y2).put("duration_ms", durationMs),
            timeoutMs = durationMs + 2_500L).inputOutcome()

    internal fun injectKeyRpc(lease: VirtualDisplayLease?, keyCode: Int, meta: Int = 0): VirtualDisplayBridgeInput =
        executeBridgeRpc(lease, "key", JSONObject().put("keycode", keyCode).put("meta", meta)).inputOutcome()

    internal fun injectPasteTextRpc(lease: VirtualDisplayLease?, text: String): VirtualDisplayBridgeInput =
        executeBridgeRpc(lease, "paste_text", JSONObject().put("text", text), timeoutMs = 4_000L).inputOutcome()

    internal fun queryTopPackageRpc(lease: VirtualDisplayLease?): String? =
        executeBridgeRpc(lease, "top_window")?.body?.takeIf { it.optBoolean("ok") }
            ?.optString("package_name")?.takeIf(String::isNotBlank)

    /** Run one bounded Agent dispatch; user takeover and lease transfer share this lock. */
    internal fun dispatchIfLeaseCurrent(lease: VirtualDisplayLease?, dispatch: () -> Unit): Boolean =
        lock.withLock {
            val current = mutableSnapshots.value
            if (!virtualDisplayEnabled() || lease == null || current.lease != lease ||
                !current.canTryInput || current.userControlling) return false
            dispatch()
            true
        }

    /** Creation must still own the allocation after teardown or a competing owner has run. */
    internal fun reservationStamp(): Pair<Long, Long> = lock.withLock {
        releaseGeneration.get() to mutableSnapshots.value.ownershipGeneration
    }

    internal fun <T> withRunReservation(ownerRunId: String, expected: Pair<Long, Long>, action: () -> T): T? = lock.withLock {
        if (disposed || reservationStamp() != expected ||
            (ownerRunId.isNotBlank() && mutableSnapshots.value.ownerRunId != ownerRunId)) return null
        action()
    }

    /**
     * A caller is allowed when it presents the exact active lease. The legacy owner-string form is
     * accepted only when no lease was captured, so an old lease can never act on a newer session.
     */
    private fun ownedByCallerLocked(lease: VirtualDisplayLease?, ownerRunId: String): Boolean {
        val current = mutableSnapshots.value
        if (lease != null) return current.lease == lease
        if (ownerRunId.isBlank()) return current.ownerRunId.isBlank()
        return current.ownerRunId.isBlank() || current.ownerRunId == ownerRunId
    }

    fun setUserControlling(controlling: Boolean, lease: VirtualDisplayLease? = null): Boolean = lock.withLock {
        val current = mutableSnapshots.value
        if (!validate(lease) || controlling && !current.canTryInput ||
            !current.active || current.lifecycle != VirtualDisplayLifecycle.ACTIVE) return false
        if (current.userControlling != controlling) {
            mutableSnapshots.value = current.copy(userControlling = controlling,
                manualInputGeneration = manualGeneration.incrementAndGet())
        }
        true
    }

    fun currentDisplayId(): Int = lock.withLock {
        activeDisplayId.takeIf { CanvasRoutingPolicy.isVirtualDisplay(it) } ?: Display.DEFAULT_DISPLAY
    }

    /** Claim the existing single display for one Run; the empty owner state is reusable. */
    fun claimRunOwnership(runId: String): Boolean = lock.withLock {
        if (runId.isBlank() || disposed) return false
        val current = mutableSnapshots.value
        val owner = current.ownerRunId
        if (owner.isNotBlank() && owner != runId) return false
        if (owner.isBlank()) mutableSnapshots.value = current.copy(ownerRunId = runId, previewOwnerRunId = "", ownershipGeneration = current.ownershipGeneration + 1L)
        unownedSinceElapsedMs = 0L
        true
    }

    /** Return the exact active lease to its current owner, or claim a reusable single display. */
    fun claimLease(ownerRunId: String): VirtualDisplayLease? = lock.withLock {
        if (ownerRunId.isBlank()) return null
        val current = mutableSnapshots.value
        if (!current.active || current.lifecycle != VirtualDisplayLifecycle.ACTIVE) return null
        if (current.ownerRunId.isNotBlank() && current.ownerRunId != ownerRunId) return null
        if (current.ownerRunId.isBlank()) mutableSnapshots.value = current.copy(ownerRunId = ownerRunId, previewOwnerRunId = "", ownershipGeneration = current.ownershipGeneration + 1L)
        mutableSnapshots.value.lease
    }

    /**
     * Release exactly one lease. A late closer holding an old (owner, session, display) triple must not
     * drop the ownership of a newer session of the same Run.
     */
    fun releaseLease(lease: VirtualDisplayLease?): Boolean {
        if (lease == null) return false
        return lock.withLock {
            val current = mutableSnapshots.value
            if (current.lease != lease) return false
            mutableSnapshots.value = current.copy(ownerRunId = "", previewOwnerRunId = current.ownerRunId,
                userControlling = false, ownershipGeneration = current.ownershipGeneration + 1L)
            unownedSinceElapsedMs = SystemClock.elapsedRealtime()
            true
        }
    }

    /**
     * 确保受信任虚拟屏已就绪并返回其 displayId；不可用时返回 null，调用方必须明确报告失败。
     */
    fun ensureVirtualDisplay(
        context: Context,
        rootAvailable: () -> Boolean = { RootAccess.isGranted },
        ownerRunId: String = "",
        expectedLease: VirtualDisplayLease? = null,
    ): Int? {
        val appContext = context.applicationContext
        lock.withLock {
            if (disposed) return null
            // A stale lease must never trigger session creation; the caller has to reacquire first.
            if (expectedLease != null && !validate(expectedLease)) return null
            controllerContext = appContext
            rootAvailability = rootAvailable
            if (isCurrentDisplayHealthyLocked(appContext)) {
                if (ownerRunId.isNotBlank() && !claimRunOwnership(ownerRunId)) return null
                if (ownerRunId.isBlank() && mutableSnapshots.value.ownerRunId.isNotBlank()) return null
                return activeDisplayId
            }
            if (ownerRunId.isNotBlank() && !claimRunOwnership(ownerRunId)) return null
            if (ownerRunId.isBlank() && mutableSnapshots.value.ownerRunId.isNotBlank()) return null
        }
        val (width, height, densityDpi) = resolvePhysicalDisplayMetrics(appContext)
        lock.withLock {
            if (disposed) return null
            if (expectedLease != null && !validate(expectedLease)) return null
            if (isCurrentDisplayHealthyLocked(appContext)) {
                if (ownerRunId.isNotBlank() && !claimRunOwnership(ownerRunId)) return null
                if (ownerRunId.isBlank() && mutableSnapshots.value.ownerRunId.isNotBlank()) return null
                return activeDisplayId
            }
            releaseResourcesLocked(
                appContext,
                rootAvailable,
                restoreAudio = !recoveryInFlight,
            )
            currentSessionId = "vd-$registryKey-${sessionSequence.incrementAndGet()}"
            currentBackend = VirtualDisplayBackend.NONE
            currentFlagProfile = VirtualDisplayFlagProfile.UNKNOWN
            mutableSnapshots.value = VirtualDisplaySnapshot(
                width = width,
                height = height,
                sessionId = currentSessionId,
                ownerRunId = ownerRunId,
                lifecycle = VirtualDisplayLifecycle.STARTING,
                recoveryAttempt = recoveryAttempt,
            )

            var workerToClean: HandlerThread? = null
            val frameResources = runCatching {
                val worker = HandlerThread("nexo-virtual-display-frame").apply { start() }
                workerToClean = worker
                val workerHandler = Handler(worker.looper)
                val frameReader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 3)
                frameReader.setOnImageAvailableListener(::onFrameAvailable, workerHandler)
                Triple(worker, workerHandler, frameReader)
            }.getOrElse { throwable ->
                workerToClean?.let { worker -> runCatching { worker.quitSafely() } }
                val failedSession = currentSessionId
                releaseResourcesLocked(
                    appContext,
                    rootAvailable,
                    restoreAudio = !recoveryInFlight,
                )
                mutableSnapshots.value = VirtualDisplaySnapshot(
                    width = width,
                    height = height,
                    sessionId = failedSession,
                    ownerRunId = ownerRunId,
                    lifecycle = VirtualDisplayLifecycle.FAILED,
                    recoveryAttempt = recoveryAttempt,
                    failureReason = "FRAME_SOURCE_CREATE_FAILED",
                )
                AndroidAgentLogger.error(
                    "Virtual display frame source creation failed",
                    throwable,
                )
                return null
            }
            val thread = frameResources.first
            val handler = frameResources.second
            val reader = frameResources.third

            frameThread = thread
            frameHandler = handler
            imageReader = reader
            displayWidth = width
            displayHeight = height
            displayDensityDpi = densityDpi

            fun createInProcess(flags: List<Int>): Int? {
                val creation = tryCreateInProcessVirtualDisplay(appContext, reader, handler, width, height, densityDpi, flags)
                    ?: return null
                val id = creation.display.display?.displayId ?: Display.INVALID_DISPLAY
                if (!CanvasRoutingPolicy.isVirtualDisplay(id)) {
                    runCatching { creation.display.release() }
                    return null
                }
                inProcessVirtualDisplay = creation.display
                activeDisplayId = id
                currentBackend = VirtualDisplayBackend.IN_PROCESS
                currentFlagProfile = creation.flagProfile
                publishActiveLocked()
                scheduleHealthCheckLocked(appContext, rootAvailable)
                AndroidAgentLogger.info("Virtual display created in-process: displayId=$id profile=${creation.flagProfile.wireValue} size=${width}x$height")
                return id
            }

            // A view-only app display is not a successful substitute for a usable Root display.
            createInProcess(CanvasRoutingPolicy.FLAG_CANDIDATES.dropLast(1))?.let { return it }

            if (rootAvailable()) {
                val rootDisplay = tryCreateRootBridgedVirtualDisplay(
                    appContext = appContext,
                    surface = reader.surface,
                    width = width,
                    height = height,
                    densityDpi = densityDpi,
                    rootAvailable = rootAvailable,
                )
                if (rootDisplay != null && CanvasRoutingPolicy.isVirtualDisplay(rootDisplay.displayId)) {
                    activeDisplayId = rootDisplay.displayId
                    currentBackend = VirtualDisplayBackend.ROOT_BRIDGE
                    currentFlagProfile = rootDisplay.flagProfile
                    publishActiveLocked()
                    scheduleHealthCheckLocked(appContext, rootAvailable)
                    AndroidAgentLogger.info("Virtual display created via root bridge: displayId=${rootDisplay.displayId} profile=${rootDisplay.flagProfile.wireValue} size=${width}x$height")
                    return rootDisplay.displayId
                }
            }

            createInProcess(listOf(CanvasRoutingPolicy.CAPTURE_COMPAT_FLAGS))?.let { return it }
            val failedSession = currentSessionId
            releaseResourcesLocked(
                appContext,
                rootAvailable,
                restoreAudio = !recoveryInFlight,
            )
            mutableSnapshots.value = VirtualDisplaySnapshot(
                width = width,
                height = height,
                sessionId = failedSession,
                ownerRunId = ownerRunId,
                lifecycle = VirtualDisplayLifecycle.FAILED,
                recoveryAttempt = recoveryAttempt,
                failureReason = "VIRTUAL_DISPLAY_CREATE_FAILED",
            )
            AndroidAgentLogger.warn("Virtual display creation failed after compatibility fallbacks")
            return null
        }
    }

    private enum class LaunchOutcome { SENT, REJECTED, UNCONFIRMED }

    private fun launchInProcess(context: Context, displayId: Int, intent: Intent): LaunchOutcome {
        val allowed = runCatching {
            context.getSystemService(ActivityManager::class.java)?.isActivityStartAllowedOnDisplay(context, displayId, intent)
        }.getOrNull() == true
        if (!allowed) return LaunchOutcome.REJECTED
        return try {
            context.startActivity(intent, ActivityOptions.makeBasic().setLaunchDisplayId(displayId).toBundle())
            LaunchOutcome.SENT
        } catch (_: android.content.ActivityNotFoundException) { LaunchOutcome.REJECTED }
        catch (_: SecurityException) { LaunchOutcome.REJECTED }
        catch (_: Exception) { LaunchOutcome.UNCONFIRMED }
    }

    private fun launchFromRoot(command: String, rootAvailable: () -> Boolean): LaunchOutcome {
        val result = BoundedRootCommandExecutor(AndroidAgentLogger, rootAvailable = rootAvailable).use {
            it.execute(command, timeoutMillis = 6_000L)
        }
        return when {
            !result.timedOut && hasVirtualActivityLaunchError(result.stdout, result.stderr) -> LaunchOutcome.REJECTED
            result.exitCode == 0 && !result.timedOut && result.errorCode.isBlank() -> LaunchOutcome.SENT
            result.errorCode in setOf("ROOT_REQUIRED", "ROOT_UNAVAILABLE", "ROOT_EXECUTOR_CLOSED") -> LaunchOutcome.REJECTED
            else -> LaunchOutcome.UNCONFIRMED
        }
    }

    /**
     * 在虚拟屏上启动指定应用，并对其施加后台音频焦点静默保护。
     */
    fun launchAppOnVirtualDisplay(
        context: Context,
        packageName: String,
        appName: String,
        launchIntent: Intent,
        rootAvailable: () -> Boolean = { RootAccess.isGranted },
        ownerRunId: String = "",
        lease: VirtualDisplayLease? = null,
    ): Int? {
        val requestedLaunch = LaunchSnapshot.App(packageName, appName, Intent(launchIntent))
        val expectedLease = lease
        val displayId = if (expectedLease != null) {
            if (ownerRunId.isNotBlank() && ownerRunId != expectedLease.ownerRunId) return null
            if (!validate(expectedLease)) return null
            ensureVirtualDisplay(
                context,
                rootAvailable,
                ownerRunId = expectedLease.ownerRunId,
                expectedLease = expectedLease,
            )
        } else {
            ensureVirtualDisplay(context, rootAvailable, ownerRunId)
        } ?: run {
            lock.withLock {
                val current = mutableSnapshots.value
                if (current.ownerRunId == ownerRunId && current.lifecycle == VirtualDisplayLifecycle.FAILED) {
                    lastLaunch = requestedLaunch
                    mutableSnapshots.value = current.copy(appName = requestedLaunch.appName, packageName = requestedLaunch.packageName)
                }
            }
            return null
        }
        val appContext = context.applicationContext
        val launchSession = lock.withLock {
            mutableSnapshots.value.takeIf { current ->
                current.active && current.lifecycle == VirtualDisplayLifecycle.ACTIVE &&
                    current.displayId == displayId &&
                    (ownerRunId.isBlank() || current.ownerRunId == ownerRunId)
            }
        } ?: return null
        var launched = false
        val sessionCurrent = dispatchIfSessionCurrent(launchSession) {
            lastLaunch = requestedLaunch
            mutePackageAudioFocusIfPossible(appContext, packageName, rootAvailable)
            var outcome = launchInProcess(appContext, displayId, Intent(launchIntent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED))
            if (outcome == LaunchOutcome.REJECTED && rootAvailable()) {
                outcome = launchIntent.component?.flattenToShortString()?.let { component ->
                    launchFromRoot("am start --user ${DeviceToolContract.appUserId(appContext)} --display $displayId -n ${DeviceToolContract.quote(component)}", rootAvailable)
                } ?: LaunchOutcome.REJECTED
            }
            if (outcome != LaunchOutcome.SENT) {
                val current = mutableSnapshots.value
                mutableSnapshots.value = current.copy(failureReason = if (outcome == LaunchOutcome.REJECTED)
                    "LAUNCH_REJECTED" else "LAUNCH_UNCONFIRMED", userControlling = false,
                    manualInputGeneration = manualGeneration.incrementAndGet())
                return@dispatchIfSessionCurrent
            }
            markLaunchAccepted(appName, packageName, reuseCurrentFrame = true)
            if (!recoveryInFlight) recoveryAttempt = 0
            launched = true
        }
        return displayId.takeIf { sessionCurrent && launched }
    }

    /**
     * 在虚拟屏上打开外部 URI。
     */
    fun openUriOnVirtualDisplay(
        context: Context,
        intent: Intent,
        targetLabel: String,
        rootAvailable: () -> Boolean = { RootAccess.isGranted },
        ownerRunId: String = "",
        lease: VirtualDisplayLease? = null,
    ): Int? {
        val requestedLaunch = LaunchSnapshot.Uri(intent.resolveActivity(context.packageManager)?.packageName.orEmpty(),
            targetLabel.ifBlank { uriDisplayName(intent) }, Intent(intent))
        val expectedLease = lease
        val displayId = if (expectedLease != null) {
            if (ownerRunId.isNotBlank() && ownerRunId != expectedLease.ownerRunId) return null
            if (!validate(expectedLease)) return null
            ensureVirtualDisplay(
                context,
                rootAvailable,
                ownerRunId = expectedLease.ownerRunId,
                expectedLease = expectedLease,
            )
        } else {
            ensureVirtualDisplay(context, rootAvailable, ownerRunId)
        } ?: run {
            lock.withLock {
                val current = mutableSnapshots.value
                if (current.ownerRunId == ownerRunId && current.lifecycle == VirtualDisplayLifecycle.FAILED) {
                    lastLaunch = requestedLaunch
                    mutableSnapshots.value = current.copy(appName = requestedLaunch.appName, packageName = requestedLaunch.packageName)
                }
            }
            return null
        }
        val appContext = context.applicationContext
        val launchSession = lock.withLock {
            mutableSnapshots.value.takeIf { current ->
                current.active && current.lifecycle == VirtualDisplayLifecycle.ACTIVE &&
                    current.displayId == displayId &&
                    (ownerRunId.isBlank() || current.ownerRunId == ownerRunId)
            }
        } ?: return null
        var launched = false
        val sessionCurrent = dispatchIfSessionCurrent(launchSession) {
            val resolvedPackage = requestedLaunch.packageName
            lastLaunch = requestedLaunch
            var outcome = launchInProcess(appContext, displayId, Intent(intent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            if (outcome == LaunchOutcome.REJECTED && rootAvailable()) {
                outcome = intent.dataString?.let { uri ->
                    launchFromRoot("am start --user ${DeviceToolContract.appUserId(appContext)} --display $displayId -a android.intent.action.VIEW -d ${DeviceToolContract.quote(uri)}", rootAvailable)
                } ?: LaunchOutcome.REJECTED
            }
            if (outcome != LaunchOutcome.SENT) {
                val current = mutableSnapshots.value
                mutableSnapshots.value = current.copy(failureReason = if (outcome == LaunchOutcome.REJECTED)
                    "LAUNCH_REJECTED" else "LAUNCH_UNCONFIRMED", userControlling = false,
                    manualInputGeneration = manualGeneration.incrementAndGet())
                return@dispatchIfSessionCurrent
            }
            markLaunchAccepted(targetLabel, resolvedPackage)
            if (!recoveryInFlight) recoveryAttempt = 0
            launched = true
        }
        return displayId.takeIf { sessionCurrent && launched }
    }

    /**
     * 将虚拟屏中正在运行的应用无缝破壁移交到物理主屏（DEFAULT_DISPLAY）。
     * 先触发 UI 层的 260ms 全屏放大贴合过渡，同时在底层原位迁移 RootTask。
     */
    fun handoffToMainDisplay(
        context: Context,
        rootAvailable: () -> Boolean = { RootAccess.isGranted },
        ownerRunId: String = "",
        lease: VirtualDisplayLease? = null,
    ): Boolean {
        val snapshot = lock.withLock {
            val before = mutableSnapshots.value
            if (!virtualDisplayEnabled() || !before.active || !CanvasRoutingPolicy.isVirtualDisplay(before.displayId)) {
                return false
            }
            if (!ownedByCallerLocked(lease, ownerRunId)) return false
            val authorized = if (before.ownerRunId.isBlank() && ownerRunId.isNotBlank()) {
                before.copy(ownerRunId = ownerRunId)
            } else {
                before
            }
            if (before.materializingToMain || before.failureReason == "HANDOFF_UNCONFIRMED") return false
            val marked = authorized.copy(materializingToMain = true, failureReason = null)
            mutableSnapshots.value = marked
            marked
        }

        val appContext = context.applicationContext
        var moved = false
        val current = try { dispatchIfSessionCurrent(snapshot) {
            val outcome = moveVirtualTaskToMainDisplay(
                context = appContext, displayId = snapshot.displayId,
                packageName = snapshot.packageName, rootAvailable = rootAvailable,
            )
            moved = outcome == VirtualDisplayMoveResult.MOVED
            if (moved) {
                val transition = mutablePreview.value
                mutableSnapshots.value = mutableSnapshots.value.copy(frame = transition, userControlling = false)
                restoreMutedPackages(appContext, rootAvailable)
            } else mutableSnapshots.value = mutableSnapshots.value.copy(materializingToMain = false,
                userControlling = snapshot.userControlling && outcome != VirtualDisplayMoveResult.UNCONFIRMED,
                failureReason = if (outcome == VirtualDisplayMoveResult.UNCONFIRMED) "HANDOFF_UNCONFIRMED" else "HANDOFF_UNAVAILABLE")
        } } catch (failure: Exception) {
            lock.withLock {
                val currentSnapshot = mutableSnapshots.value
                if (currentSnapshot.sessionId == snapshot.sessionId) {
                    mutableSnapshots.value = currentSnapshot.copy(materializingToMain = false,
                        userControlling = false, failureReason = "HANDOFF_UNCONFIRMED")
                }
            }
            AndroidAgentLogger.warn("Virtual display handoff failed: ${failure.safeLogType()}")
            false
        }
        if (!current || !moved) return false

        // 留出 260ms 让 VirtualDisplayMaterializeOverlay 完成从画板到物理全屏的弹簧贴合动画
        try {
            Thread.sleep(260L)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }

        release(appContext, rootAvailable, lease = snapshot.lease)
        return moved
    }

    /**
     * 提取虚拟屏最新一帧的完整 Bitmap 副本（供 observe_screen 使用，调用方负责 recycle）。
     */
    fun captureScreenshotBitmap(waitUpToMs: Long = 450L, expectedDisplayId: Int? = null,
        expectedSessionId: String? = null, ownerRunId: String = "",
        lease: VirtualDisplayLease? = null): Bitmap? {
        val deadline = SystemClock.elapsedRealtime() + waitUpToMs.coerceIn(0L, 2_000L)
        val session = expectedSessionId ?: mutableSnapshots.value.sessionId
        val requestedOwner = mutableSnapshots.value.ownerRunId
        while (true) {
            val bitmap = lock.withLock {
                val current = mutableSnapshots.value
                if (!current.active || current.lifecycle != VirtualDisplayLifecycle.ACTIVE || current.sessionId != session ||
                    expectedDisplayId != null && current.displayId != expectedDisplayId) return null
                if (!ownedByCallerLocked(lease, ownerRunId) || current.surfacePaused || current.materializingToMain ||
                    current.failureReason == "HANDOFF_UNCONFIRMED") return null
                if (current.ownerRunId.isBlank() && ownerRunId.isNotBlank()) {
                    mutableSnapshots.value = current.copy(ownerRunId = ownerRunId)
                }
                latestFullBitmap?.let { it to pictureGeneration }
            }
            if (bitmap != null) {
                val copy = runCatching { bitmap.first.copy(Bitmap.Config.ARGB_8888, false) }.getOrNull() ?: return null
                val stillCurrent = lock.withLock {
                    val latest = mutableSnapshots.value
                    bitmap.second == pictureGeneration && latest.sessionId == session && latest.active &&
                        !latest.surfacePaused && !latest.materializingToMain && latest.failureReason != "HANDOFF_UNCONFIRMED" &&
                        (lease == null || latest.lease == lease) && latest.ownerRunId == ownerRunId.ifBlank { requestedOwner }
                }
                if (stillCurrent) return copy
                copy.recycle()
                return null
            }
            if (SystemClock.elapsedRealtime() >= deadline) return null
            try { Thread.sleep(30L) } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return null
            }
        }
    }

    fun emitTapEffect(x: Int, y: Int, longPress: Boolean = false) {
        lock.withLock {
            val current = mutableSnapshots.value
            if (!current.active || current.width <= 0 || current.height <= 0) return
            val nx = (x.toFloat() / current.width).coerceIn(0f, 1f)
            val ny = (y.toFloat() / current.height).coerceIn(0f, 1f)
            val effect = VirtualTouchEffect.Tap(
                sequence = touchSequenceGenerator.incrementAndGet(),
                createdAtMs = SystemClock.uptimeMillis(),
                normalizedX = nx,
                normalizedY = ny,
                longPress = longPress,
            )
            mutableSnapshots.value = current.copy(touchEffect = effect)
        }
    }

    fun emitSwipeEffect(x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Int = 420) {
        lock.withLock {
            val current = mutableSnapshots.value
            if (!current.active || current.width <= 0 || current.height <= 0) return
            val effect = VirtualTouchEffect.Swipe(
                sequence = touchSequenceGenerator.incrementAndGet(),
                createdAtMs = SystemClock.uptimeMillis(),
                startX = (x1.toFloat() / current.width).coerceIn(0f, 1f),
                startY = (y1.toFloat() / current.height).coerceIn(0f, 1f),
                endX = (x2.toFloat() / current.width).coerceIn(0f, 1f),
                endY = (y2.toFloat() / current.height).coerceIn(0f, 1f),
                durationMs = durationMs.coerceIn(160, 1_500),
            )
            mutableSnapshots.value = current.copy(touchEffect = effect)
        }
    }

    /**
     * 用户在画廊视窗画布上直接触摸时，将归一化坐标注入虚拟屏。
     */
    fun dispatchUserGesture(
        target: VirtualDisplayGestureTarget,
        fromX: Float, fromY: Float, toX: Float, toY: Float,
        swipeMs: Int?, longPress: Boolean,
        rootAvailable: () -> Boolean = { RootAccess.isGranted },
        withControl: ((() -> Unit) -> Boolean),
    ): Boolean {
        val before = mutableSnapshots.value
        if (!virtualDisplayEnabled() || !target.matches(before) || !listOf(fromX, fromY, toX, toY).all { it.isFinite() && it in 0f..1f } ||
            !manualBusy.compareAndSet(false, true)) return false
        val x1 = (fromX * (target.width - 1)).roundToInt()
        val y1 = (fromY * (target.height - 1)).roundToInt()
        val x2 = (toX * (target.width - 1)).roundToInt()
        val y2 = (toY * (target.height - 1)).roundToInt()
        val duration = swipeMs?.coerceIn(180, 900) ?: if (longPress) 650 else 55
        try {
            manualInputExecutor.execute {
                try {
                    var outcome = VirtualDisplayInputOutcome.REJECTED
                    withControl {
                        if (target.matches(mutableSnapshots.value)) {
                            val service = io.github.mangi.nexo.agent.accessibility.AgentAccessibilityBridge.client(controllerContext)
                            val result = if (swipeMs != null) service?.gestureSwipe(x1.toFloat(), y1.toFloat(),
                                x2.toFloat(), y2.toFloat(), duration.toLong(), displayId = target.lease.displayId,
                                expectedLease = target.lease, manualTarget = target)
                            else service?.gestureTap(x2.toFloat(), y2.toFloat(), durationMs = duration.toLong(),
                                displayId = target.lease.displayId, expectedLease = target.lease, manualTarget = target)
                            outcome = when {
                                result?.ok == true -> VirtualDisplayInputOutcome.SENT
                                result?.code == "ACTION_OUTCOME_UNKNOWN" -> VirtualDisplayInputOutcome.UNCONFIRMED
                                result?.code == "DISPLAY_LEASE_EXPIRED" -> VirtualDisplayInputOutcome.REJECTED
                                // Only use the existing alternate transport when no accessibility dispatch occurred.
                                (result == null || result.code == "GESTURE_NOT_DISPATCHED") && rootAvailable() -> {
                                    val exec = BoundedRootCommandExecutor(AndroidAgentLogger, rootAvailable = rootAvailable)
                                    try {
                                        var commandResult: BoundedRootCommandExecutor.Result? = null
                                        val displayId = target.lease.displayId
                                        val gesture = if (swipeMs != null || longPress) "swipe $x1 $y1 $x2 $y2 $duration" else "tap $x2 $y2"
                                        lock.withLock {
                                            if (virtualDisplayEnabled() && target.matches(mutableSnapshots.value)) {
                                                commandResult = exec.execute("input -d $displayId $gesture", timeoutMillis = 5_000L)
                                            }
                                        }
                                        val command = commandResult
                                        when {
                                            command == null -> VirtualDisplayInputOutcome.REJECTED
                                            command.exitCode == 0 && !command.timedOut && command.errorCode.isBlank() -> VirtualDisplayInputOutcome.SENT
                                            command.errorCode in setOf("ROOT_REQUIRED", "ROOT_UNAVAILABLE", "ROOT_EXECUTOR_CLOSED") -> VirtualDisplayInputOutcome.REJECTED
                                            else -> VirtualDisplayInputOutcome.UNCONFIRMED
                                        }
                                    } finally { exec.close() }
                                }
                                else -> VirtualDisplayInputOutcome.REJECTED
                            }
                        }
                    }
                    publishInputOutcome(target, outcome, x1, y1, x2, y2, swipeMs, longPress, duration)
                } catch (e: Exception) {
                    publishInputOutcome(target, VirtualDisplayInputOutcome.UNCONFIRMED, x1, y1, x2, y2, swipeMs, longPress, duration)
                } finally { manualBusy.set(false) }
            }
        } catch (_: java.util.concurrent.RejectedExecutionException) {
            manualBusy.set(false)
            return false
        }
        return true
    }

    private fun publishInputOutcome(target: VirtualDisplayGestureTarget, outcome: VirtualDisplayInputOutcome,
        x1: Int, y1: Int, x2: Int, y2: Int, swipeMs: Int?, longPress: Boolean, duration: Int) = lock.withLock {
        if (target.matches(mutableSnapshots.value)) {
            if (outcome == VirtualDisplayInputOutcome.SENT) {
                if (swipeMs != null) emitSwipeEffect(x1, y1, x2, y2, duration) else emitTapEffect(x2, y2, longPress)
            }
            mutableSnapshots.value = mutableSnapshots.value.copy(inputResult =
                VirtualDisplayInputResult(touchSequenceGenerator.incrementAndGet(), outcome))
        }
    }

    fun release(
        context: Context? = null,
        rootAvailable: () -> Boolean = { RootAccess.isGranted },
        ownerRunId: String = "",
        lease: VirtualDisplayLease? = null,
    ) {
        lock.withLock {
            val current = mutableSnapshots.value
            if (lease != null) {
                if (current.lease != lease) return
            } else if (!ownedByCallerLocked(null, ownerRunId)) return
            releaseGeneration.incrementAndGet()
            if (!hasResourcesLocked() && mutableSnapshots.value.lifecycle == VirtualDisplayLifecycle.IDLE) {
                recoveryInFlight = false
                recoveryAttempt = 0
                lastLaunch = null
                return
            }
            if (current.active || current.lifecycle != VirtualDisplayLifecycle.IDLE) {
                mutableSnapshots.value = current.copy(
                    active = false,
                    lifecycle = VirtualDisplayLifecycle.RELEASING,
                    userControlling = false,
                    frame = null,
                    touchEffect = null,
                )
            }
            releaseResourcesLocked(
                context = context,
                rootAvailable = rootAvailable,
                restoreAudio = true,
            )
            recoveryInFlight = false
            recoveryAttempt = 0
            lastLaunch = null
            currentSessionId = ""
            currentBackend = VirtualDisplayBackend.NONE
            currentFlagProfile = VirtualDisplayFlagProfile.UNKNOWN
            controllerContext = null
            mutableSnapshots.value = VirtualDisplaySnapshot.Inactive
        }
    }

    internal fun shutdownExecutors() {
        lock.withLock {
            disposed = true
            healthExecutor.shutdownNow()
            manualInputExecutor.shutdownNow()
        }
    }

    internal fun releaseCurrent(context: Context?, rootAvailable: () -> Boolean = { RootAccess.isGranted }) =
        lock.withLock {
            release(context, rootAvailable, ownerRunId = mutableSnapshots.value.ownerRunId)
        }

    internal fun releaseForOwner(ownerRunId: String, context: Context?, expectedReleaseGeneration: Long? = null): Boolean = lock.withLock {
        if (expectedReleaseGeneration != null && releaseGeneration.get() != expectedReleaseGeneration) return false
        val current = mutableSnapshots.value
        if (ownerRunId.isBlank() || (current.ownerRunId != ownerRunId &&
                (current.ownerRunId.isNotBlank() || current.previewOwnerRunId != ownerRunId))) return false
        releaseCurrent(context)
        true
    }

    internal fun releaseIfIdle(nowElapsedMs: Long, idleAfterMs: Long): Boolean = lock.withLock {
        val current = mutableSnapshots.value
        if (!current.active || current.ownerRunId.isNotBlank() || current.userControlling ||
            current.materializingToMain || unownedSinceElapsedMs <= 0L ||
            nowElapsedMs - unownedSinceElapsedMs < idleAfterMs) return false
        releaseCurrent(controllerContext)
        true
    }

    private fun releaseResourcesLocked(
        context: Context?,
        rootAvailable: () -> Boolean,
        restoreAudio: Boolean,
    ) {
        activeDisplayId = Display.DEFAULT_DISPLAY
        // A queued health task may already be waiting for this lock. Invalidate it before its
        // display and image resources are torn down, even though cancel(false) cannot stop it.
        healthScheduleGeneration.incrementAndGet()
        healthCheck?.cancel(false)
        healthCheck = null

        if (restoreAudio && mutedPackages.isNotEmpty()) restoreMutedPackages(context ?: controllerContext, rootAvailable)

        inProcessVirtualDisplay?.let { vd ->
            runCatching { vd.release() }
        }
        inProcessVirtualDisplay = null

        val bridge = rootBridgeProcess
        val supervisor = processSupervisor
        rootBridgeProcess = null
        processSupervisor = null
        rootSurfaceToken?.let(VirtualDisplaySurfaceRegistry::unregister)
        rootSurfaceToken = null
        if (bridge != null) {
            thread(name = "nexo-vd-bridge-cleanup", isDaemon = true) {
                runCatching {
                    bridge.outputStream.write("release\n".toByteArray(Charsets.UTF_8))
                    bridge.outputStream.flush()
                    bridge.outputStream.close()
                }
                if (supervisor != null) {
                    supervisor.beginClosing()
                    if (bridge.isAlive) supervisor.terminateAndReap(bridge) else supervisor.reapProcess(bridge)
                    supervisor.unregisterProcess(bridge)
                } else {
                    runCatching { bridge.destroyForcibly() }
                }
            }
        }

        imageReader?.let { reader ->
            runCatching { reader.setOnImageAvailableListener(null, null) }
            runCatching { reader.close() }
        }
        imageReader = null

        frameThread?.let { thread ->
            runCatching { thread.quitSafely() }
        }
        frameThread = null
        frameHandler = null

        latestFullBitmap = null
        lastDecodedAt = 0L
        pendingReadAt = 0L
        pendingReadEpoch++
        lastPreviewAt = 0L
        mutablePreview.value = null
    }

    private fun hasResourcesLocked(): Boolean =
        imageReader != null || inProcessVirtualDisplay != null || rootBridgeProcess != null || frameThread != null

    private fun publishActiveLocked() {
        val current = mutableSnapshots.value
        val now = SystemClock.elapsedRealtime()
        mutableSnapshots.value = current.copy(
            active = true,
            displayId = activeDisplayId,
            width = displayWidth,
            height = displayHeight,
            sessionId = currentSessionId,
            lifecycle = VirtualDisplayLifecycle.ACTIVE,
            backend = currentBackend,
            flagProfile = currentFlagProfile,
            focusObservation = VirtualDisplayFocusObservation.UNKNOWN,
            focusObservedAtElapsedMs = 0L,
            recoveryAttempt = recoveryAttempt,
            failureReason = null,
            startedAtElapsedMs = now,
        )
    }

    private fun isCurrentDisplayHealthyLocked(context: Context): Boolean {
        if (imageReader == null || !CanvasRoutingPolicy.isVirtualDisplay(activeDisplayId)) return false
        if (currentBackend == VirtualDisplayBackend.ROOT_BRIDGE && rootBridgeProcess?.isAlive != true) {
            return false
        }
        val displayManager = context.getSystemService(DisplayManager::class.java) ?: return false
        return displayManager.getDisplay(activeDisplayId) != null
    }

    private fun scheduleHealthCheckLocked(
        context: Context,
        rootAvailable: () -> Boolean,
    ) {
        healthCheck?.cancel(false)
        val probe = VirtualDisplayHealthProbe(
            sessionId = currentSessionId,
            displayId = activeDisplayId,
            scheduleGeneration = healthScheduleGeneration.incrementAndGet(),
        )
        healthCheck = healthExecutor.scheduleWithFixedDelay(
            {
                val failure = lock.withLock {
                    val snapshot = mutableSnapshots.value
                    when {
                        !isHealthProbeCurrentLocked(probe, snapshot) -> null
                        snapshot.materializingToMain || snapshot.failureReason == "HANDOFF_UNCONFIRMED" -> null
                        !isCurrentDisplayHealthyLocked(context) -> "DISPLAY_OR_BRIDGE_LOST"
                        !snapshot.surfacePaused && !snapshot.hasPicture &&
                            !snapshot.hasFreshFrame(SystemClock.elapsedRealtime()) -> {
                            if (snapshot.failureReason == null) {
                                mutableSnapshots.value = snapshot.copy(failureReason = "NO_FIRST_FRAME")
                            }
                            null
                        }
                        else -> null
                    }
                }
                if (failure != null) requestRecovery(context, rootAvailable, failure, probe)
                else probeTargetWindow(probe)
            },
            HEALTH_CHECK_INTERVAL_MS,
            HEALTH_CHECK_INTERVAL_MS,
            TimeUnit.MILLISECONDS,
        )
    }

    internal fun refreshLaunchObservation(lease: VirtualDisplayLease): VirtualDisplaySnapshot? {
        val current = mutableSnapshots.value
        if (current.lease != lease) return null
        // The first observe shouldn't have to wait for the periodic health check. The probe
        // already verifies display generation and launch identity again after the platform read.
        if (current.awaitingTargetWindow) {
            probeTargetWindow(VirtualDisplayHealthProbe(lease.sessionId, lease.displayId, healthScheduleGeneration.get()))
        }
        return mutableSnapshots.value.takeIf { it.lease == lease }
    }

    private fun probeTargetWindow(probe: VirtualDisplayHealthProbe) {
        val before = mutableSnapshots.value
        if (!before.awaitingTargetWindow || before.packageName.isBlank() || before.surfacePaused ||
            before.materializingToMain || before.sessionId != probe.sessionId) return
        // Binder/UI probe outside the session lock; validate again before publishing.
        val observed = io.github.mangi.nexo.agent.accessibility.AgentAccessibilityBridge.client(controllerContext)?.currentPackageName(probe.displayId)
        lock.withLock {
            val current = mutableSnapshots.value
            if (!isHealthProbeCurrentLocked(probe, current) || current.startedAtElapsedMs != before.startedAtElapsedMs ||
                !current.awaitingTargetWindow || current.packageName != before.packageName) return
            val frameConfirmed = current.hasPicture &&
                current.lastFrameAtElapsedMs > current.startedAtElapsedMs &&
                SystemClock.elapsedRealtime() - current.startedAtElapsedMs >= 1_500L
            if (observed == current.packageName || frameConfirmed) {
                mutableSnapshots.value = current.copy(awaitingTargetWindow = false,
                    failureReason = current.failureReason.takeUnless { it == "NO_TARGET_WINDOW" })
            } else if (current.failureReason == null && SystemClock.elapsedRealtime() - current.startedAtElapsedMs >= 8_000L) {
                mutableSnapshots.value = current.copy(failureReason = "NO_TARGET_WINDOW")
            }
        }
    }

    private fun requestRecovery(
        context: Context,
        rootAvailable: () -> Boolean,
        failureReason: String,
        probe: VirtualDisplayHealthProbe,
    ) {
        val recoveryPlan = lock.withLock {
            if (!isHealthProbeCurrentLocked(probe, mutableSnapshots.value)) return
            if (recoveryInFlight) return
            val current = mutableSnapshots.value
            if (current.materializingToMain || current.failureReason in setOf("HANDOFF_UNCONFIRMED", "LAUNCH_UNCONFIRMED") || !virtualDisplayEnabled()) return
            val ownerLease = current.lease
            val now = SystemClock.elapsedRealtime()
            if (now - lastRecoveryAtElapsedMs < RECOVERY_WINDOW_MS && recoveryAttempt >= MAX_RECOVERY_ATTEMPTS) {
                failLocked(context, rootAvailable, current.copy(active = false), "RECOVERY_EXHAUSTED")
                return
            }
            recoveryInFlight = true
            lastRecoveryAtElapsedMs = now
            recoveryAttempt += 1
            mutableSnapshots.value = current.copy(
                active = false,
                lifecycle = VirtualDisplayLifecycle.RECOVERING,
                recoveryAttempt = recoveryAttempt,
                failureReason = failureReason,
                userControlling = false,
                touchEffect = null,
            )
            releaseResourcesLocked(context, rootAvailable, restoreAudio = false)
            Triple(lastLaunch, releaseGeneration.get(), ownerLease)
        }
        AndroidAgentLogger.warn("Virtual display recovery started: reason=$failureReason")
        val launch = recoveryPlan.first
        val generation = recoveryPlan.second
        val ownerLease = recoveryPlan.third
        val recoveredDisplayId = lock.withLock {
            if (releaseGeneration.get() != generation) {
                recoveryInFlight = false
                return
            }
            ensureVirtualDisplay(
                context,
                rootAvailable,
                ownerRunId = ownerLease?.ownerRunId.orEmpty(),
            )
        }
        val relaunched = lock.withLock {
            if (releaseGeneration.get() != generation || disposed ||
                mutableSnapshots.value.ownerRunId != ownerLease?.ownerRunId.orEmpty()) return
            if (recoveredDisplayId != null && launch != null) when (launch) {
                is LaunchSnapshot.App -> launchAppOnVirtualDisplay(
                    context = context,
                    packageName = launch.packageName,
                    appName = launch.appName,
                    launchIntent = launch.intent,
                    rootAvailable = rootAvailable,
                    ownerRunId = ownerLease?.ownerRunId.orEmpty(),
                ) != null
                is LaunchSnapshot.Uri -> openUriOnVirtualDisplay(
                    context = context,
                    intent = launch.intent,
                    targetLabel = launch.appName,
                    rootAvailable = rootAvailable,
                    ownerRunId = ownerLease?.ownerRunId.orEmpty(),
                ) != null
            } else recoveredDisplayId != null
        }
        lock.withLock {
            recoveryInFlight = false
            if (releaseGeneration.get() != generation) return
            if (!relaunched) {
                failLocked(
                    context,
                    rootAvailable,
                    mutableSnapshots.value.copy(active = false),
                    "RESTORE_FAILED",
                )
            } else {
                AndroidAgentLogger.info("Virtual display recovery completed: displayId=$recoveredDisplayId")
            }
        }
    }

    /** A queued scheduler task is valid only for the exact active display session that scheduled it. */
    internal fun isHealthProbeCurrentLocked(
        probe: VirtualDisplayHealthProbe,
        snapshot: VirtualDisplaySnapshot,
    ): Boolean =
        !recoveryInFlight &&
            probe.scheduleGeneration == healthScheduleGeneration.get() &&
            snapshot.active &&
            snapshot.lifecycle == VirtualDisplayLifecycle.ACTIVE &&
            snapshot.sessionId == probe.sessionId &&
            snapshot.displayId == probe.displayId

    private fun failLocked(
        context: Context,
        rootAvailable: () -> Boolean,
        failedSnapshot: VirtualDisplaySnapshot,
        reason: String,
    ) {
        releaseResourcesLocked(context, rootAvailable, restoreAudio = true)
        currentBackend = VirtualDisplayBackend.NONE
        currentFlagProfile = VirtualDisplayFlagProfile.UNKNOWN
        mutableSnapshots.value = failedSnapshot.copy(
            active = false,
            displayId = failedSnapshot.displayId,
            lifecycle = VirtualDisplayLifecycle.FAILED,
            backend = VirtualDisplayBackend.NONE,
            flagProfile = VirtualDisplayFlagProfile.UNKNOWN,
            focusObservation = VirtualDisplayFocusObservation.UNKNOWN,
            focusObservedAtElapsedMs = 0L,
            userControlling = false,
            materializingToMain = false,
            frame = null,
            touchEffect = null,
            recoveryAttempt = recoveryAttempt,
            failureReason = reason,
        )
        AndroidAgentLogger.warn("Virtual display stopped: reason=$reason")
    }

    fun retry(context: Context, owner: String, sessionId: String): Boolean {
        val plan = lock.withLock {
            val current = mutableSnapshots.value
            if (disposed || !virtualDisplayEnabled() || owner.isBlank() || current.ownerRunId != owner || current.sessionId != sessionId ||
                recoveryInFlight || current.materializingToMain || current.failureReason !in setOf(
                    "NO_FIRST_FRAME", "NO_TARGET_WINDOW", "DISPLAY_OR_BRIDGE_LOST", "RESTORE_FAILED", "RECOVERY_EXHAUSTED",
                    "FRAME_SOURCE_CREATE_FAILED", "VIRTUAL_DISPLAY_CREATE_FAILED", "LAUNCH_REJECTED")) return false
            if (current.failureReason == "NO_FIRST_FRAME" && lastLaunch == null) return false
            Triple(lastLaunch, reservationStamp(), rootAvailability)
        }
        return withRunReservation(owner, plan.second) {
            val root = plan.third
            if (mutableSnapshots.value.active && mutableSnapshots.value.failureReason in setOf("NO_FIRST_FRAME", "NO_TARGET_WINDOW")) {
                releaseResourcesLocked(context, root, restoreAudio = true)
                mutableSnapshots.value = mutableSnapshots.value.copy(active = false, lifecycle = VirtualDisplayLifecycle.RECOVERING,
                    userControlling = false, lastFrameAtElapsedMs = 0)
            }
            when (val launch = plan.first) {
                is LaunchSnapshot.App -> launchAppOnVirtualDisplay(context, launch.packageName, launch.appName, launch.intent, root, owner)
                is LaunchSnapshot.Uri -> openUriOnVirtualDisplay(context, launch.intent, launch.appName, root, owner)
                null -> ensureVirtualDisplay(context, root, owner)
            } != null
        } ?: false
    }

    private fun markLaunchAccepted(appName: String, packageName: String, reuseCurrentFrame: Boolean = false) {
        val current = mutableSnapshots.value
        // Reopening the app already confirmed on this very display may draw no new frame.
        val reusePicture = reuseCurrentFrame && packageName.isNotBlank() && current.packageName == packageName &&
            !current.awaitingTargetWindow && current.hasPicture && !current.surfacePaused && current.failureReason == null
        if (!reusePicture) {
            pictureGeneration++
            latestFullBitmap = null
            mutablePreview.value = null
            lastPreviewAt = 0L
        }
        mutableSnapshots.value = current.copy(appName = appName.ifBlank { current.appName }, packageName = packageName,
            startedAtElapsedMs = SystemClock.elapsedRealtime(), lastFrameAtElapsedMs = if (reusePicture) current.lastFrameAtElapsedMs else 0L,
            userControlling = false, manualInputGeneration = manualGeneration.incrementAndGet(),
            focusObservation = VirtualDisplayFocusObservation.UNKNOWN, inputResult = null, touchEffect = null,
            awaitingTargetWindow = packageName.isNotBlank() && io.github.mangi.nexo.agent.accessibility.AgentAccessibilityBridge.isAvailable(controllerContext),
            materializingToMain = false, failureReason = null)
    }

    private fun onFrameAvailable(reader: ImageReader) = scheduleLatestRead(reader, immediate = false)

    private fun scheduleLatestRead(reader: ImageReader, immediate: Boolean) {
        val request = lock.withLock {
            if (imageReader !== reader) return
            val handler = frameHandler ?: return
            val now = SystemClock.uptimeMillis()
            val interval = if (previewHeight > 0) 42L else 180L
            val due = if (immediate || latestFullBitmap == null) now else maxOf(now, lastDecodedAt + interval)
            if (pendingReadAt != 0L && pendingReadAt <= due) return
            pendingReadAt = due.coerceAtLeast(1)
            Triple(handler, pendingReadAt, ++pendingReadEpoch)
        }
        request.first.postAtTime({
            lock.withLock {
                if (imageReader !== reader || request.third != pendingReadEpoch) return@postAtTime
                pendingReadAt = 0L
            }
            // Trailing read: the last frame of a burst should be shown even if rendering stops.
            readLatest(reader)
        }, request.second)
    }

    private fun readLatest(reader: ImageReader) {
        val image = runCatching { reader.acquireLatestImage() }.getOrNull() ?: return
        try {
            val pictureEpoch = lock.withLock { if (imageReader !== reader) return; pictureGeneration }
            val bitmap = decodeImageToBitmap(image) ?: return
            val now = SystemClock.elapsedRealtime()
            lock.withLock {
                if (imageReader !== reader || pictureGeneration != pictureEpoch || !CanvasRoutingPolicy.isVirtualDisplay(activeDisplayId)) return
                latestFullBitmap = bitmap
                lastDecodedAt = SystemClock.uptimeMillis()
                val current = mutableSnapshots.value
                if (current.active) {
                    mutableSnapshots.value = current.copy(
                        lastFrameAtElapsedMs = now.coerceAtLeast(1),
                        failureReason = current.failureReason.takeUnless { it == "NO_FIRST_FRAME" },
                    )
                }
            }
            val height = previewHeight
            if (height > 0) publishPreview(bitmap, height, now)
        } catch (e: Exception) {
            AndroidAgentLogger.warnThrottled("virtual_display_frame_decode") { "Virtual display frame rejected: ${e.safeLogType()}" }
        } finally {
            runCatching { image.close() }
        }
    }

    private fun publishPreview(bitmap: Bitmap, targetHeight: Int, now: Long, force: Boolean = false) {
        lock.withLock {
            if (previewHeight != targetHeight || latestFullBitmap !== bitmap ||
                (!force && mutablePreview.value != null && now <= lastPreviewAt)) return
        }
        val preview = createUiPreviewBitmap(bitmap, targetHeight)
        lock.withLock {
            if (previewHeight == targetHeight && latestFullBitmap === bitmap) {
                lastPreviewAt = now
                mutablePreview.value = preview
            }
        }
    }

    private fun decodeImageToBitmap(image: Image): Bitmap? {
        val width = image.width
        val height = image.height
        if (width <= 0 || height <= 0) return null
        val plane = image.planes.firstOrNull() ?: return null
        val buffer = plane.buffer ?: return null
        buffer.rewind()
        val pixelStride = plane.pixelStride
        val rowStride = plane.rowStride
        if (pixelStride <= 0 || rowStride <= 0) return null
        val rowPadding = rowStride - pixelStride * width
        val paddedWidth = width + rowPadding / pixelStride
        if (paddedWidth < width) return null

        val rawBitmap = Bitmap.createBitmap(paddedWidth, height, Bitmap.Config.ARGB_8888)
        rawBitmap.copyPixelsFromBuffer(buffer)
        return if (paddedWidth == width) {
            rawBitmap
        } else {
            val cropped = Bitmap.createBitmap(rawBitmap, 0, 0, width, height)
            rawBitmap.recycle()
            cropped
        }
    }

    private fun createUiPreviewBitmap(source: Bitmap, maxTargetHeight: Int): Bitmap {
        if (source.height <= maxTargetHeight) return source
        val ratio = maxTargetHeight.toFloat() / source.height.toFloat()
        val targetW = (source.width * ratio).roundToInt().coerceAtLeast(1)
        val targetH = maxTargetHeight
        return source.scale(targetW, targetH)
    }

    @android.annotation.SuppressLint("WrongConstant")
    private fun tryCreateInProcessVirtualDisplay(
        appContext: Context,
        reader: ImageReader,
        callbackHandler: Handler,
        width: Int,
        height: Int,
        densityDpi: Int,
        candidates: List<Int>,
    ): InProcessDisplayCreation? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching { HiddenApiBypass.addHiddenApiExemptions("Landroid/hardware/display/") }
        }
        val dm = appContext.getSystemService(DisplayManager::class.java) ?: return null
        val session = currentSessionId
        for (flags in candidates) {
            var candidate: VirtualDisplay? = null
            val callback = object : VirtualDisplay.Callback() {
                private fun update(paused: Boolean, stopped: Boolean = false) {
                    val probe = lock.withLock {
                        val current = mutableSnapshots.value
                        if (current.sessionId != session || imageReader !== reader || !current.active ||
                            currentBackend != VirtualDisplayBackend.IN_PROCESS || candidate == null ||
                            inProcessVirtualDisplay !== candidate) return
                        mutableSnapshots.value = current.copy(surfacePaused = paused,
                            manualInputGeneration = manualGeneration.incrementAndGet())
                        VirtualDisplayHealthProbe(session, current.displayId, healthScheduleGeneration.get())
                    }
                    if (stopped) runCatching { healthExecutor.execute {
                        requestRecovery(appContext, rootAvailability, "DISPLAY_OR_BRIDGE_LOST", probe)
                    } }
                }
                override fun onPaused() = update(true)
                override fun onResumed() = update(false)
                override fun onStopped() = update(true, stopped = true)
            }
            val display = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    val config = VirtualDisplayConfig.Builder(
                        CanvasRoutingPolicy.VIRTUAL_DISPLAY_NAME,
                        width,
                        height,
                        densityDpi,
                    )
                        .setSurface(reader.surface)
                        .setFlags(flags)
                        .build()
                    dm.createVirtualDisplay(config, callbackHandler, callback)
                } else {
                    dm.createVirtualDisplay(
                        CanvasRoutingPolicy.VIRTUAL_DISPLAY_NAME,
                        width,
                        height,
                        densityDpi,
                        reader.surface,
                        flags,
                        callback,
                        callbackHandler,
                    )
                }
            }.onFailure { failure ->
                AndroidAgentLogger.warnThrottled("vd_create_$flags") {
                    "Virtual display in-process rejected: flags=$flags type=${failure.safeLogType()}"
                }
            }.getOrNull()
            candidate = display
            val displayId = display?.display?.displayId ?: Display.INVALID_DISPLAY
            if (display != null && CanvasRoutingPolicy.isVirtualDisplay(displayId)) {
                if (flags != CanvasRoutingPolicy.TRUSTED_INTERACTIVE_FLAGS) {
                    AndroidAgentLogger.warn("Virtual display in-process compatibility flags=$flags")
                }
                return InProcessDisplayCreation(display, CanvasRoutingPolicy.flagProfile(flags))
            }
            display?.let { runCatching { it.release() } }
        }
        return null
    }

    private fun tryCreateRootBridgedVirtualDisplay(
        appContext: Context,
        surface: android.view.Surface,
        width: Int,
        height: Int,
        densityDpi: Int,
        rootAvailable: () -> Boolean,
    ): RootDisplayCreation? {
        val token = VirtualDisplaySurfaceRegistry.register(surface)
        val supervisor = ShellProcessSupervisor(rootAvailable = rootAvailable)
        val apkPath = appContext.applicationInfo.sourceDir
        val cmd = "CLASSPATH=${DeviceToolContract.quote(apkPath)} app_process /system/bin " +
            "io.github.mangi.nexo.agent.virtualdisplay.VirtualDisplayCommandMain"
        val process = supervisor.startShellProcess("root", cmd, mergeStderr = true)
        if (process == null) {
            VirtualDisplaySurfaceRegistry.unregister(token)
            AndroidAgentLogger.warn("Virtual display root bridge failed: process_unavailable")
            return null
        }

        val readyLatch = CountDownLatch(1)
        var resolvedDisplay: RootDisplayCreation? = null
        val rootFailure = java.util.concurrent.atomic.AtomicReference<String?>(null)
        val payload = JSONObject()
            .put("action", "hold_display")
            .put("user_id", DeviceToolContract.appUserId(appContext))
            .put("surface_token", token)
            .put("width", width)
            .put("height", height)
            .put("density_dpi", densityDpi)
            .toString() + "\n"

        thread(name = "nexo-vd-bridge-stdout", isDaemon = true) {
            runCatching {
                BufferedReader(InputStreamReader(process.inputStream, Charsets.UTF_8)).use { reader ->
                    while (true) {
                        val line = reader.readLine() ?: break
                        val ready = VirtualDisplayCommandMain.parseDisplayReadyLine(line)
                        if (ready != null) {
                            resolvedDisplay = RootDisplayCreation(
                                ready.displayId,
                                CanvasRoutingPolicy.flagProfile(ready.flags),
                            )
                            readyLatch.countDown()
                        } else if (line.startsWith(VirtualDisplayCommandMain.CMD_PREFIX)) {
                            val reply = runCatching {
                                JSONObject(line.removePrefix(VirtualDisplayCommandMain.CMD_PREFIX))
                            }.getOrNull()
                            val id = reply?.optString("id").orEmpty()
                            if (id.isNotEmpty()) {
                                pendingRpcCommands.remove(id)?.complete(reply)
                            }
                        } else if (line.startsWith(VirtualDisplayCommandMain.RESULT_PREFIX)) {
                            val result = runCatching { JSONObject(line.removePrefix(VirtualDisplayCommandMain.RESULT_PREFIX)) }.getOrNull()
                            val code = result?.optString("code").orEmpty()
                            rootFailure.set(code.takeIf { it.matches(Regex("[A-Z_]{1,48}")) } ?: "INVALID_BRIDGE_RESULT")
                            readyLatch.countDown()
                        }
                    }
                }
            }
            pendingRpcCommands.values.forEach { it.cancel(false) }
            pendingRpcCommands.clear()
            readyLatch.countDown()
        }

        val written = runCatching {
            process.outputStream.write(payload.toByteArray(Charsets.UTF_8))
            process.outputStream.flush()
            true
        }.getOrDefault(false)

        if (!written) {
            VirtualDisplaySurfaceRegistry.unregister(token)
            supervisor.beginClosing()
            supervisor.terminateAndReap(process)
            supervisor.unregisterProcess(process)
            return null
        }

        val awaited = runCatching { readyLatch.await(4, TimeUnit.SECONDS) }.getOrDefault(false)
        val displayCreation = resolvedDisplay
        if (!awaited || displayCreation == null || !CanvasRoutingPolicy.isVirtualDisplay(displayCreation.displayId)) {
            val reason = rootFailure.get() ?: if (awaited) "NO_DISPLAY_ID" else "TIMEOUT"
            AndroidAgentLogger.warn("Virtual display root bridge failed: $reason")
            VirtualDisplaySurfaceRegistry.unregister(token)
            supervisor.beginClosing()
            if (process.isAlive) supervisor.terminateAndReap(process) else supervisor.reapProcess(process)
            supervisor.unregisterProcess(process)
            return null
        }

        rootBridgeProcess = process
        processSupervisor = supervisor
        rootSurfaceToken = token
        return displayCreation
    }

    private fun moveVirtualTaskToMainDisplay(
        context: Context,
        displayId: Int,
        packageName: String,
        rootAvailable: () -> Boolean,
    ): VirtualDisplayMoveResult {
        if (packageName.isBlank() || !CanvasRoutingPolicy.isVirtualDisplay(displayId)) return VirtualDisplayMoveResult.UNAVAILABLE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching { HiddenApiBypass.addHiddenApiExemptions("Landroid/app/ActivityTaskManager", "Landroid/app/IActivityTaskManager") }
        }
        val direct = VirtualDisplayTaskMove.move(displayId, packageName)
        if (direct.result != VirtualDisplayMoveResult.UNAVAILABLE) return direct.result
        // 2. Root 特权桥调用 moveRootTaskToDisplay
        if (rootAvailable()) {
            val apkPath = context.applicationInfo.sourceDir
            val cmd = "CLASSPATH=${DeviceToolContract.quote(apkPath)} app_process /system/bin " +
                "io.github.mangi.nexo.agent.virtualdisplay.VirtualDisplayCommandMain"
            val req = JSONObject()
                .put("action", "move_to_main")
                .put("display_id", displayId)
                .put("package_name", packageName)
                .toString() + "\n"
            val supervisor = ShellProcessSupervisor(rootAvailable = rootAvailable)
            val proc = supervisor.startShellProcess("root", cmd, mergeStderr = true)
            if (proc != null) {
                val outputReader = Executors.newSingleThreadExecutor { action ->
                    Thread(action, "nexo-vd-handoff-output").apply { isDaemon = true }
                }
                val output = outputReader.submit<String> {
                    proc.inputStream.bufferedReader().use { reader ->
                        val buffer = CharArray(2_048)
                        val result = StringBuilder()
                        while (result.length < 32_768) {
                            val count = reader.read(buffer, 0, minOf(buffer.size, 32_768 - result.length))
                            if (count < 0) break
                            result.append(buffer, 0, count)
                        }
                        result.toString()
                    }
                }
                val rootResult = try {
                    proc.outputStream.write(req.toByteArray(Charsets.UTF_8))
                    proc.outputStream.flush()
                    proc.outputStream.close()
                    if (!proc.waitFor(4, TimeUnit.SECONDS)) throw java.util.concurrent.TimeoutException()
                    val out = output.get(250L, TimeUnit.MILLISECONDS)
                    val json = VirtualDisplayCommandMain.parseMoveResultOutput(out)
                    when {
                        json?.optBoolean("ok") == true && json.optInt("task_id", -1) > 0 &&
                            json.optInt("target_display_id", -1) == Display.DEFAULT_DISPLAY -> VirtualDisplayMoveResult.MOVED
                        json?.optString("code") in setOf("TASK_NOT_FOUND", "MOVE_UNAVAILABLE") -> VirtualDisplayMoveResult.UNAVAILABLE
                        else -> VirtualDisplayMoveResult.UNCONFIRMED
                    }
                } catch (_: Throwable) {
                    VirtualDisplayMoveResult.UNCONFIRMED
                } finally {
                    supervisor.beginClosing()
                    if (proc.isAlive) supervisor.terminateAndReap(proc) else supervisor.reapProcess(proc)
                    supervisor.unregisterProcess(proc)
                    output.cancel(true)
                    outputReader.shutdownNow()
                }
                return rootResult
            }
        }

        return VirtualDisplayMoveResult.UNAVAILABLE
    }

    private fun mutePackageAudioFocusIfPossible(
        context: Context,
        packageName: String,
        rootAvailable: () -> Boolean,
    ) {
        if (!rootAvailable() || !DeviceToolContract.validPackageName(packageName)) return
        val added = lock.withLock { mutedPackages.add(packageName) }
        if (!added) return
        VirtualDisplayAudioFocusRegistry.acquire(packageName) { muted ->
            applyPackageAudioFocus(context, packageName, rootAvailable, muted)
        }
    }

    private fun restoreMutedPackages(
        context: Context?,
        rootAvailable: () -> Boolean,
    ) {
        val toRestore = lock.withLock {
            val copy = mutedPackages.toList()
            mutedPackages.clear()
            copy
        }
        if (toRestore.isEmpty()) return
        val appContext = context?.applicationContext ?: controllerContext
        for (pkg in toRestore) {
            VirtualDisplayAudioFocusRegistry.release(pkg) { muted ->
                if (appContext != null) applyPackageAudioFocus(appContext, pkg, rootAvailable, muted)
            }
        }
    }

    private fun applyPackageAudioFocus(
        context: Context,
        packageName: String,
        rootAvailable: () -> Boolean,
        muted: Boolean,
    ) {
        if (!rootAvailable() || !DeviceToolContract.validPackageName(packageName)) return
        val exec = BoundedRootCommandExecutor(AndroidAgentLogger, rootAvailable = rootAvailable)
        try {
            val action = if (muted) "ignore" else "allow"
            exec.execute(
                "cmd appops set --user ${DeviceToolContract.appUserId(context)} ${DeviceToolContract.quote(packageName)} TAKE_AUDIO_FOCUS $action",
                timeoutMillis = 3_000L,
            )
        } catch (_: Throwable) {
            // Some ROMs do not expose this app-op.
        } finally {
            exec.close()
        }
    }

    private fun resolvePhysicalDisplayMetrics(context: Context): Triple<Int, Int, Int> {
        val dm = context.resources.displayMetrics
        var width = dm.widthPixels.coerceAtLeast(720)
        var height = dm.heightPixels.coerceAtLeast(1280)
        val density = dm.densityDpi.coerceIn(160, 640)
        runCatching {
            val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
            val point = Point()
            @Suppress("DEPRECATION")
            wm?.defaultDisplay?.getRealSize(point)
            if (point.x > 0 && point.y > 0) {
                width = point.x
                height = point.y
            }
        }
        val sourcePixels = width.toLong() * height.toLong()
        val scale = if (sourcePixels > MAX_FRAME_PIXELS) {
            sqrt(MAX_FRAME_PIXELS.toDouble() / sourcePixels.toDouble()).toFloat()
        } else {
            1f
        }
        val safeWidth = (width * scale).roundToInt().coerceAtLeast(1)
        val safeHeight = (height * scale).roundToInt().coerceAtLeast(1)
        val safeDensity = (density * scale).roundToInt().coerceIn(160, 640)
        return Triple(safeWidth, safeHeight, safeDensity)
    }

    private fun uriDisplayName(intent: Intent): String =
        intent.data?.host?.takeIf { it.isNotBlank() }
            ?: intent.data?.scheme?.takeIf { it.isNotBlank() }
            ?: intent.`package`.orEmpty()

    private val MAX_FRAME_PIXELS = 1080L * 2400L
}

/** Prevent one display teardown from unmuting an app still used by a sibling display. */
internal object VirtualDisplayAudioFocusRegistry {
    private val lock = Any()
    private val references = mutableMapOf<String, Int>()
    private val executor = Executors.newSingleThreadExecutor { action ->
        Thread(action, "nexo-vd-audio-focus").apply { isDaemon = true }
    }

    fun acquire(packageName: String, apply: (muted: Boolean) -> Unit) {
        synchronized(lock) {
            val count = references[packageName] ?: 0
            references[packageName] = count + 1
            if (count == 0) executor.execute { runCatching { apply(true) } }
        }
    }

    fun release(packageName: String, apply: (muted: Boolean) -> Unit) {
        synchronized(lock) {
            val count = references[packageName] ?: return
            if (count <= 1) {
                references.remove(packageName)
                executor.execute { runCatching { apply(false) } }
            } else {
                references[packageName] = count - 1
            }
        }
    }
}

internal data class VirtualDisplayHealthProbe(
    val sessionId: String,
    val displayId: Int,
    val scheduleGeneration: Long,
)

/** Compatibility facade that routes session-scoped work to the controller owning that lease. */
private fun virtualDisplayEnabled() = Prefs.isEnabled(Prefs.Keys.AGENT_VIRTUAL_DISPLAY_ENABLED)

internal object VirtualDisplayController {
    private val primary = VirtualDisplaySessionController()
    private val registry = VirtualDisplaySessionRegistry()
    private val runControllers = java.util.concurrent.ConcurrentHashMap<String, VirtualDisplaySessionController>()
    private val controllers = java.util.concurrent.ConcurrentHashMap<String, VirtualDisplaySessionController>().apply {
        put(primary.registryKey, primary)
    }
    internal const val MAX_SESSIONS_PER_RUN = 3
    internal const val MAX_SESSIONS = 6
    private val allocationLock = Any()
    private val selectionLock = Any()
    private val snapshotScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val snapshotJobs = java.util.concurrent.ConcurrentHashMap<VirtualDisplaySessionController, Job>()
    private val idleCleanup = Executors.newSingleThreadScheduledExecutor { action ->
        Thread(action, "nexo-vd-idle-cleanup").apply { isDaemon = true }
    }
    @Volatile private var selectedController: VirtualDisplaySessionController = primary
    @Volatile private var requestedOwnerRunId: String? = null
    private val mutableSnapshots = MutableStateFlow(VirtualDisplaySnapshot.Inactive)
    val snapshots: StateFlow<VirtualDisplaySnapshot> = mutableSnapshots.asStateFlow()
    internal val primaryForTest: VirtualDisplaySessionController get() = primary

    init {
        observe(primary)
        idleCleanup.scheduleWithFixedDelay({
            controllers.values.toList().forEach { controller ->
                if (controller.releaseIfIdle(SystemClock.elapsedRealtime(), 120_000L)) cleanupReleased(controller)
            }
        }, 60L, 60L, TimeUnit.SECONDS)
    }

    private fun observe(controller: VirtualDisplaySessionController) {
        snapshotJobs.computeIfAbsent(controller) {
            snapshotScope.launch {
                controller.snapshots.collect { snapshot ->
                    if (snapshot.active && snapshot.sessionId.isNotBlank()) registry.register(controller)
                    synchronized(selectionLock) {
                        if (snapshot.active && requestedOwnerRunId == snapshot.ownerRunId &&
                            runControllers[snapshot.ownerRunId] === controller) {
                            if (selectedController !== controller) selectedController.previewSource.requestHeight(0)
                            selectedController = controller
                        }
                        if (selectedController === controller) mutableSnapshots.value = snapshot
                    }
                }
            }
        }
    }

    private fun select(controller: VirtualDisplaySessionController): VirtualDisplaySessionController {
        synchronized(selectionLock) {
            if (selectedController !== controller) selectedController.previewSource.requestHeight(0)
            selectedController = controller
            mutableSnapshots.value = controller.snapshots.value
        }
        observe(controller)
        return controller
    }

    private fun controllerForRun(runId: String): VirtualDisplaySessionController? = synchronized(allocationLock) {
        if (runId.isBlank()) return primary
        runControllers[runId]?.let { existing ->
            if ((!existing.snapshots.value.active || existing.snapshots.value.ownerRunId.isBlank() || existing.snapshots.value.ownerRunId == runId) &&
                existing.claimRunOwnership(runId)) return existing
        }
        val primarySnapshot = primary.snapshots.value
        val reserved = runControllers.filterKeys { it != runId }.values.filter {
            it.snapshots.value.ownerRunId.isNotBlank() || it.snapshots.value.lifecycle == VirtualDisplayLifecycle.STARTING
        }.toSet()
        val controller = when {
            primary !in reserved && (!primarySnapshot.active || primarySnapshot.ownerRunId.isBlank() || primarySnapshot.ownerRunId == runId) -> primary
            else -> registry.activeSessions().lastOrNull { it !in reserved && it.snapshots.value.ownerRunId.isBlank() }
                ?: controllers.values.firstOrNull { it !in reserved && !it.snapshots.value.active && it.snapshots.value.ownerRunId.isBlank() }
                ?: if (controllers.size < MAX_SESSIONS) VirtualDisplaySessionController() else return null
        }
        check(controller.claimRunOwnership(runId)) { "Display allocation ownership changed" }
        runControllers.entries.removeIf { it.key != runId && it.value === controller }
        runControllers[runId] = controller
        controllers[controller.registryKey] = controller
        observe(controller)
        return controller
    }

    private fun additionalController(runId: String): VirtualDisplaySessionController? = synchronized(allocationLock) {
        if (runId.isBlank()) return null
        val existing = (controllers.values + registry.activeSessions()).distinct()
        if (existing.count { it.snapshots.value.ownerRunId == runId } >= MAX_SESSIONS_PER_RUN) return null
        val idle = existing.firstOrNull { it.snapshots.value.ownerRunId.isBlank() &&
            !it.snapshots.value.userControlling && !it.snapshots.value.materializingToMain &&
            it.snapshots.value.lifecycle in setOf(VirtualDisplayLifecycle.IDLE, VirtualDisplayLifecycle.ACTIVE) }
        if (idle == null && existing.size >= MAX_SESSIONS) return null
        val controller = idle ?: VirtualDisplaySessionController()
        if (!controller.claimRunOwnership(runId)) return null
        controllers[controller.registryKey] = controller
        runControllers[runId] = controller
        observe(controller)
        controller
    }

    fun additionalSessionAvailable(runId: String): Boolean = synchronized(allocationLock) {
        val existing = (controllers.values + registry.activeSessions()).distinct()
        existing.count { it.snapshots.value.ownerRunId == runId } < MAX_SESSIONS_PER_RUN &&
            (existing.size < MAX_SESSIONS || existing.any { it.snapshots.value.ownerRunId.isBlank() &&
                !it.snapshots.value.userControlling && !it.snapshots.value.materializingToMain &&
                it.snapshots.value.lifecycle in setOf(VirtualDisplayLifecycle.IDLE, VirtualDisplayLifecycle.ACTIVE) })
    }

    private fun controllerFor(lease: VirtualDisplayLease?, runId: String = ""): VirtualDisplaySessionController? =
        if (lease != null) registry.resolve(lease) ?: primary.takeIf { it.validate(lease) }
        else if (runId.isNotBlank()) controllerForRun(runId)
        else select(primary)

    private fun registerIfActive(controller: VirtualDisplaySessionController) {
        if (controller.snapshots.value.active) registry.register(controller)
    }

    fun snapshotFor(lease: VirtualDisplayLease?): VirtualDisplaySnapshot? =
        lease?.let { registry.resolve(it) ?: primary.takeIf { controller -> controller.validate(it) } }?.snapshots?.value

    fun refreshLaunchObservation(lease: VirtualDisplayLease?): VirtualDisplaySnapshot? =
        lease?.let { controllerFor(it)?.refreshLaunchObservation(it) }

    fun snapshotForRun(runId: String): VirtualDisplaySnapshot? =
        runControllers[runId]?.snapshots?.value?.takeIf { it.ownerRunId == runId || it.previewOwnerRunId == runId }
            ?: registry.sessionsForOwner(runId).lastOrNull()?.snapshots?.value

    fun snapshotsForRun(ownerRunId: String): List<VirtualDisplaySnapshot> =
        registry.sessionsForOwner(ownerRunId).map { it.snapshots.value }

    fun chooseSession(ownerRunId: String, sessionId: String): VirtualDisplayLease? = synchronized(allocationLock) {
        if (ownerRunId.isBlank()) return null
        val controller = registry.resolve(sessionId)?.takeIf {
            it.snapshots.value.ownerRunId == ownerRunId ||
                (it.snapshots.value.ownerRunId.isBlank() && it.snapshots.value.previewOwnerRunId == ownerRunId)
        } ?: return null
        val lease = controller.claimLease(ownerRunId) ?: return null
        runControllers[ownerRunId] = controller
        if (requestedOwnerRunId == ownerRunId || requestedOwnerRunId == null) select(controller)
        lease
    }

    fun releaseRunLeases(ownerRunId: String): Boolean {
        var released = false
        registry.sessionsForOwner(ownerRunId).forEach { controller ->
            val lease = controller.currentLease()?.takeIf { it.ownerRunId == ownerRunId }
            if (lease != null) released = controller.releaseLease(lease) || released
        }
        return released
    }

    fun selectRun(ownerRunId: String): Boolean {
        requestedOwnerRunId = ownerRunId
        val controller = runControllers[ownerRunId]?.takeIf { it.snapshots.value.ownerRunId.isBlank() || it.snapshots.value.ownerRunId == ownerRunId }
            ?: registry.sessionsForOwner(ownerRunId).lastOrNull()
            ?: primary.takeIf { it.snapshots.value.ownerRunId == ownerRunId }
            ?: return false
        select(controller)
        return true
    }

    fun releaseOwnedByRuns(context: Context?, ownerRunIds: Set<String>) {
        val ownedControllers = (registry.activeSessions() + controllers.values).distinct()
        for (controller in ownedControllers) {
            val snapshot = controller.snapshots.value
            val owner = snapshot.ownerRunId.ifBlank { snapshot.previewOwnerRunId }
            if (owner in ownerRunIds && controller.releaseForOwner(owner, context)) cleanupReleased(controller)
        }
    }

    fun releaseAll(context: Context?): Unit = synchronized(allocationLock) {
        val allControllers = (registry.activeSessions() + controllers.values).distinct()
        for (controller in allControllers) {
            controller.releaseCurrent(context)
            if (controller !== primary) {
                snapshotJobs.remove(controller)?.cancel()
                controller.shutdownExecutors()
            }
            registry.unregisterController(controller)
        }
        runControllers.clear()
        controllers.clear()
        controllers[primary.registryKey] = primary
        select(primary)
    }

    fun isBackendAvailable(rootAvailable: Boolean, lsposedAvailable: Boolean) =
        primary.isBackendAvailable(rootAvailable, lsposedAvailable)
    fun previewSource(sessionId: String): VirtualDisplayPreviewSource? =
        (registry.resolve(sessionId) ?: selectedController.takeIf { it.snapshots.value.sessionId == sessionId })?.previewSource
    fun retry(context: Context, owner: String, sessionId: String): Boolean =
        virtualDisplayEnabled() &&
            (runControllers[owner]?.retry(context, owner, sessionId) ?: false)
    fun currentLease() = selectedController.currentLease()
    fun currentLease(ownerRunId: String) = snapshotForRun(ownerRunId)?.lease
        ?: primary.currentLease()?.takeIf { it.ownerRunId == ownerRunId }
    fun validate(lease: VirtualDisplayLease?) = if (lease == null) false else
        (registry.resolve(lease) ?: primary.takeIf { it.validate(lease) })?.validate(lease) == true
    internal fun recordFocusObservation(
        lease: VirtualDisplayLease?,
        observation: VirtualDisplayFocusObservation,
        observedAtElapsedMs: Long = android.os.SystemClock.elapsedRealtime(),
    ) = controllerFor(lease)?.recordFocusObservation(lease, observation, observedAtElapsedMs) ?: false
    internal fun dispatchIfSessionCurrent(expected: VirtualDisplaySnapshot, dispatch: () -> Unit) =
        controllerFor(expected.lease)?.dispatchIfSessionCurrent(expected, dispatch) ?: false
    internal fun dispatchIfLeaseCurrent(lease: VirtualDisplayLease?, dispatch: () -> Unit) =
        controllerFor(lease)?.dispatchIfLeaseCurrent(lease, dispatch) ?: false
    internal fun leaseRejectionCode(lease: VirtualDisplayLease?): String =
        controllerFor(lease)?.leaseRejectionCode(lease) ?: "DISPLAY_LEASE_EXPIRED"
    internal fun injectTapRpc(lease: VirtualDisplayLease?, x: Int, y: Int): VirtualDisplayBridgeInput =
        controllerFor(lease)?.injectTapRpc(lease, x, y) ?: VirtualDisplayBridgeInput.NOT_SENT
    internal fun injectLongPressRpc(lease: VirtualDisplayLease?, x: Int, y: Int, durationMs: Int): VirtualDisplayBridgeInput =
        controllerFor(lease)?.injectLongPressRpc(lease, x, y, durationMs) ?: VirtualDisplayBridgeInput.NOT_SENT
    internal fun injectSwipeRpc(lease: VirtualDisplayLease?, x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Int): VirtualDisplayBridgeInput =
        controllerFor(lease)?.injectSwipeRpc(lease, x1, y1, x2, y2, durationMs) ?: VirtualDisplayBridgeInput.NOT_SENT
    internal fun injectKeyRpc(lease: VirtualDisplayLease?, keyCode: Int, meta: Int = 0): VirtualDisplayBridgeInput =
        controllerFor(lease)?.injectKeyRpc(lease, keyCode, meta) ?: VirtualDisplayBridgeInput.NOT_SENT
    internal fun injectPasteTextRpc(lease: VirtualDisplayLease?, text: String): VirtualDisplayBridgeInput =
        controllerFor(lease)?.injectPasteTextRpc(lease, text) ?: VirtualDisplayBridgeInput.NOT_SENT
    internal fun queryTopPackageRpc(lease: VirtualDisplayLease?): String? =
        controllerFor(lease)?.queryTopPackageRpc(lease)
    internal fun dispatchIfManualTargetCurrent(target: VirtualDisplayGestureTarget, dispatch: () -> Unit): Boolean =
        controllerFor(target.lease)?.dispatchIfManualTargetCurrent(target, dispatch) ?: false
    fun setUserControlling(controlling: Boolean, lease: VirtualDisplayLease? = null) =
        controllerFor(lease)?.setUserControlling(controlling, lease) ?: false
    fun currentDisplayId() = selectedController.currentDisplayId()
    fun claimRunOwnership(runId: String) = controllerForRun(runId)?.claimRunOwnership(runId) ?: false
    fun claimLease(ownerRunId: String, sessionId: String? = null): VirtualDisplayLease? = synchronized(allocationLock) {
        if (sessionId != null) return chooseSession(ownerRunId, sessionId)
        val controller = runControllers[ownerRunId]?.takeIf { it.snapshots.value.ownerRunId == ownerRunId }
            ?: registry.sessionsForOwner(ownerRunId).lastOrNull()
            ?: runControllers[ownerRunId]?.takeIf { it.snapshots.value.active && it.snapshots.value.ownerRunId.isBlank() }
            ?: primary.takeIf { it.snapshots.value.active &&
                (it.snapshots.value.ownerRunId.isBlank() || it.snapshots.value.ownerRunId == ownerRunId) }
            ?: registry.activeSessions().lastOrNull { it.snapshots.value.ownerRunId.isBlank() }
            ?: return null
        val lease = controller.claimLease(ownerRunId)
        if (lease != null) {
            runControllers.entries.removeIf { it.key != ownerRunId && it.value === controller }
            runControllers[ownerRunId] = controller
            registerIfActive(controller)
            if (requestedOwnerRunId == null || requestedOwnerRunId == ownerRunId) select(controller)
        }
        return lease
    }
    fun releaseLease(lease: VirtualDisplayLease?): Boolean {
        if (lease == null) return false
        val controller = registry.resolve(lease) ?: primary.takeIf { it.validate(lease) } ?: return false
        val released = controller.releaseLease(lease)
        return released
    }
    fun ensureVirtualDisplay(
        context: Context,
        rootAvailable: () -> Boolean = { RootAccess.isGranted },
        ownerRunId: String = "",
        expectedLease: VirtualDisplayLease? = null,
    ): Int? {
        val (controller, reservation) = synchronized(allocationLock) {
            val controller = controllerFor(expectedLease, ownerRunId) ?: return null
            controller to controller.reservationStamp()
        }
        val displayId = controller.withRunReservation(ownerRunId, reservation) {
            controller.ensureVirtualDisplay(context, rootAvailable, ownerRunId, expectedLease)
        }
        registerIfActive(controller)
        return displayId
    }
    fun launchAppOnVirtualDisplay(
        context: Context,
        packageName: String,
        appName: String,
        launchIntent: Intent,
        rootAvailable: () -> Boolean = { RootAccess.isGranted },
        ownerRunId: String = "",
        lease: VirtualDisplayLease? = null,
        newSession: Boolean = false,
    ): VirtualDisplayLaunchResult {
        if (newSession && lease != null) return VirtualDisplayLaunchResult()
        val previous = runControllers[ownerRunId]
        val (controller, reservation) = synchronized(allocationLock) {
            val controller = (if (newSession) additionalController(ownerRunId) else controllerFor(lease, ownerRunId)) ?: return VirtualDisplayLaunchResult()
            controller to controller.reservationStamp()
        }
        val result = controller.withRunReservation(ownerRunId, reservation) {
            val id = controller.launchAppOnVirtualDisplay(context, packageName, appName, launchIntent, rootAvailable, ownerRunId, lease)
            VirtualDisplayLaunchResult(id, controller.snapshots.value)
        } ?: VirtualDisplayLaunchResult()
        if (result.acceptedDisplayId != null) registerIfActive(controller)
        else if (newSession) discardFailedAdditional(context, ownerRunId, controller, previous, reservation.first)
        return result
    }
    fun openUriOnVirtualDisplay(
        context: Context,
        intent: Intent,
        targetLabel: String,
        rootAvailable: () -> Boolean = { RootAccess.isGranted },
        ownerRunId: String = "",
        lease: VirtualDisplayLease? = null,
        newSession: Boolean = false,
    ): VirtualDisplayLaunchResult {
        if (newSession && lease != null) return VirtualDisplayLaunchResult()
        val previous = runControllers[ownerRunId]
        val (controller, reservation) = synchronized(allocationLock) {
            val controller = (if (newSession) additionalController(ownerRunId) else controllerFor(lease, ownerRunId)) ?: return VirtualDisplayLaunchResult()
            controller to controller.reservationStamp()
        }
        val result = controller.withRunReservation(ownerRunId, reservation) {
            val id = controller.openUriOnVirtualDisplay(context, intent, targetLabel, rootAvailable, ownerRunId, lease)
            VirtualDisplayLaunchResult(id, controller.snapshots.value)
        } ?: VirtualDisplayLaunchResult()
        if (result.acceptedDisplayId != null) registerIfActive(controller)
        else if (newSession) discardFailedAdditional(context, ownerRunId, controller, previous, reservation.first)
        return result
    }

    private fun discardFailedAdditional(context: Context, ownerRunId: String, controller: VirtualDisplaySessionController, previous: VirtualDisplaySessionController?, expectedReleaseGeneration: Long) {
        if (!controller.releaseForOwner(ownerRunId, context, expectedReleaseGeneration)) return
        cleanupReleased(controller)
        runControllers.remove(ownerRunId, controller)
        if (previous != null) runControllers.putIfAbsent(ownerRunId, previous)
    }
    fun handoffToMainDisplay(
        context: Context,
        rootAvailable: () -> Boolean = { RootAccess.isGranted },
        ownerRunId: String = "",
        lease: VirtualDisplayLease? = null,
    ): Boolean {
        val controller = controllerFor(lease, ownerRunId) ?: return false
        return controller.handoffToMainDisplay(context, rootAvailable, ownerRunId, lease).also { cleanupReleased(controller) }
    }
    fun captureScreenshotBitmap(
        waitUpToMs: Long = 450L,
        expectedDisplayId: Int? = null,
        expectedSessionId: String? = null,
        ownerRunId: String = "",
        lease: VirtualDisplayLease? = null,
    ) = controllerFor(lease, ownerRunId)?.captureScreenshotBitmap(waitUpToMs, expectedDisplayId, expectedSessionId, ownerRunId, lease)
    fun emitTapEffect(x: Int, y: Int, longPress: Boolean = false, lease: VirtualDisplayLease? = null) =
        (controllerFor(lease) ?: if (lease == null) selectedController else null)?.emitTapEffect(x, y, longPress)
    fun emitSwipeEffect(x1: Int, y1: Int, x2: Int, y2: Int, durationMs: Int = 420, lease: VirtualDisplayLease? = null) =
        (controllerFor(lease) ?: if (lease == null) selectedController else null)?.emitSwipeEffect(x1, y1, x2, y2, durationMs)
    fun dispatchUserGesture(target: VirtualDisplayGestureTarget, fromX: Float, fromY: Float, toX: Float, toY: Float,
        swipeMs: Int?, longPress: Boolean, withControl: ((() -> Unit) -> Boolean)): Boolean =
        controllerFor(target.lease)?.dispatchUserGesture(target, fromX, fromY, toX, toY, swipeMs, longPress,
            withControl = withControl) ?: false

    fun release(
        context: Context? = null,
        rootAvailable: () -> Boolean = { RootAccess.isGranted },
        ownerRunId: String = "",
        lease: VirtualDisplayLease? = null,
    ) {
        val controller = controllerFor(lease, ownerRunId) ?: return
        controller.release(context, rootAvailable, ownerRunId, lease)
        cleanupReleased(controller)
    }

    private fun cleanupReleased(controller: VirtualDisplaySessionController): Unit = synchronized(allocationLock) {
        if (controller.snapshots.value.active || controller.snapshots.value.ownerRunId.isNotBlank()) return
        registry.unregisterController(controller)
        if (controller !== primary) {
            controllers.remove(controller.registryKey, controller)
            snapshotJobs.remove(controller)?.cancel()
            controller.shutdownExecutors()
            if (selectedController === controller) {
                val fallback = registry.activeSessions().lastOrNull() ?: primary
                select(fallback)
            }
        }
        runControllers.entries.removeIf { it.value === controller }
    }
    internal fun isHealthProbeCurrentLocked(
        probe: VirtualDisplayHealthProbe,
        snapshot: VirtualDisplaySnapshot,
    ) = controllerFor(snapshot.lease)?.isHealthProbeCurrentLocked(probe, snapshot) ?: false
}
