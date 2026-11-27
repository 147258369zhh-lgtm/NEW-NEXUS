package io.github.mangi.nexo.agent.runtime

import io.github.mangi.nexo.application.metrics.RunMetricsActions
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ConcurrentHashMap
import android.app.Service
import android.app.ActivityOptions
import android.app.PendingIntent
import android.os.Build
import android.content.Context
import android.content.res.Configuration
import android.content.Intent
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.Process
import android.provider.Settings
import android.view.Gravity
import android.view.KeyEvent
import android.view.WindowManager
import android.view.View
import android.window.OnBackInvokedDispatcher
import android.window.OnBackInvokedCallback
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import io.github.mangi.nexo.NexoApp
import io.github.mangi.nexo.core.NexoUiContract
import io.github.mangi.nexo.core.NexoUiPresence
import io.github.mangi.nexo.agent.accessibility.AgentAccessibilityService
import io.github.mangi.nexo.agent.device.RootAccess
import io.github.mangi.nexo.agent.media.AgentImageCodec
import io.github.mangi.nexo.agent.model.AgentModelClient
import io.github.mangi.nexo.agent.overlay.AgentHapticFeedback
import io.github.mangi.nexo.agent.overlay.AgentOverlayGlow
import io.github.mangi.nexo.agent.overlay.ScreenCornerRadii
import io.github.mangi.nexo.agent.overlay.AgentOverlayCapsule
import io.github.mangi.nexo.agent.overlay.AgentOverlayClearance
import io.github.mangi.nexo.agent.overlay.AgentResultCard
import io.github.mangi.nexo.agent.overlay.AgentOverlayPhase
import io.github.mangi.nexo.agent.overlay.AgentOverlayState
import io.github.mangi.nexo.agent.overlay.AgentOverlayStatus
import io.github.mangi.nexo.agent.overlay.AgentOverlayVisibilityPolicy
import io.github.mangi.nexo.agent.overlay.applyEvent
import io.github.mangi.nexo.agent.virtualdisplay.VirtualDisplayController
import io.github.mangi.nexo.agent.virtualdisplay.VirtualDisplayLease
import io.github.mangi.nexo.agent.virtualdisplay.VirtualDisplaySnapshot
import io.github.mangi.nexo.agent.virtualdisplay.VirtualDisplayGestureTarget
import io.github.mangi.nexo.agent.overlay.VirtualDisplayStageSection
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import io.github.mangi.nexo.config.Prefs
import io.github.mangi.nexo.core.AndroidAgentLogger
import io.github.mangi.nexo.core.ModuleConfig
import io.github.mangi.nexo.core.safeLogType
import io.github.mangi.nexo.data.model.AppearanceSettings
import io.github.mangi.nexo.data.repository.AppearanceSettingsRepository
import io.github.mangi.nexo.data.repository.RuntimeConfigRepository
import io.github.mangi.nexo.core.RuntimeThemeHost
import kotlin.concurrent.thread
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import top.yukonga.miuix.kmp.squircle.LocalSquircleEnabled

private const val INGRESS_STATE_QUEUED = 0
private const val INGRESS_STATE_RUNNING = 1
private const val INGRESS_STATE_CANCELLED = 2

/**
 * 模块进程内的通用 Agent Runtime。
 *
 * Hook 入口只发送请求和接收结果；模型调用、工具执行、运行状态浮窗都在本服务中完成。
 */
internal open class AgentRuntimeService : Service(), LifecycleOwner, SavedStateRegistryOwner {

    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedStateRegistryController = SavedStateRegistryController.create(this)

    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val savedStateRegistry: SavedStateRegistry
        get() = savedStateRegistryController.savedStateRegistry

    private val mainHandler = Handler(Looper.getMainLooper())
    private val resultIo = Executors.newSingleThreadExecutor { runnable -> Thread(runnable, "agent-result-io") }
    private val ingressIo = Executors.newSingleThreadExecutor { runnable -> Thread(runnable, "agent-runtime-ingress") }
    private val queuedStartRuns = ConcurrentHashMap.newKeySet<QueuedStartRun>()
    private val serviceMessenger = Messenger(IncomingHandler(this))

    private val runs = processRuns
    private val runContextResolver by lazy { NexoRunContextResolver(this) }
    private val runApplicationApi by lazy {
        NexoRunApplicationApi(io.github.mangi.nexo.data.repository.NexoExecutionStore.get(this), runs, ::cancelRun).also { api ->
            api.configureBackupGuard(this)
            api.configureModelPrices { config -> AgentTokenPriceStore.resolve(this, config.providerId, config.model) }
        }
    }
    private val guiControl = GuiControlCoordinator()
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    @Volatile private var destroyed = false
    @Volatile private var lastGuiOwnerRunId: String? = null
    private var displayedRun: RuntimeRunRegistry.Run? = null

    private var windowManager: WindowManager? = null
    private var glowView: ComposeView? = null
    private var capsuleView: ComposeView? = null
    private var resultCardView: ComposeView? = null
    private var glowParams: WindowManager.LayoutParams? = null
    private var capsuleParams: WindowManager.LayoutParams? = null
    private var resultCardParams: WindowManager.LayoutParams? = null
    private var resultCardBack: Pair<OnBackInvokedDispatcher, OnBackInvokedCallback>? = null

    /** 窗口只投影当前手机控制者；各运行的状态保留在自己的记录中。 */
    private val state = mutableStateOf(AgentOverlayState.Initial)
    private val fullVirtualPreview = mutableStateOf(false)
    private val pendingVirtualTakeover = mutableStateOf<String?>(null)
    private var previewBack: Pair<OnBackInvokedDispatcher, OnBackInvokedCallback>? = null
    private var virtualOperation: kotlinx.coroutines.Job? = null
    private val virtualDisplayState = mutableStateOf(VirtualDisplaySnapshot.Inactive)
    private val capsuleExpanded = mutableStateOf(false)
    private val capsuleSupplementFocusable = mutableStateOf(false)
    /** Agent 手势穿过胶囊时为 true：窗口不可触摸，胶囊淡出让路。 */
    private val capsuleYielded = mutableStateOf(false)
    private val restoreCapsule = Runnable { setCapsuleYielded(false) }
    private val clearanceHost = object : AgentOverlayClearance.Host {
        override fun capsuleTouchBounds(): Rect? {
            val view = capsuleView?.takeIf { it.isAttachedToWindow } ?: return null
            val location = IntArray(2).also(view::getLocationOnScreen)
            val slop = dpToPx(CAPSULE_CLEARANCE_SLOP_DP)
            return Rect(
                location[0] - slop,
                location[1] - slop,
                location[0] + view.width + slop,
                location[1] + view.height + slop,
            )
        }

        override fun yieldCapsule() = setCapsuleYielded(true)

        override fun scheduleCapsuleRestore(delayMs: Long) {
            mainHandler.removeCallbacks(restoreCapsule)
            mainHandler.postDelayed(restoreCapsule, delayMs)
        }

        override fun cancelRestore() = mainHandler.removeCallbacks(restoreCapsule)
    }
    private val hideToken = Any()

    override fun onCreate() {
        super.onCreate()
        // Ensure the runtime permission source exists even when Android starts this
        // service directly before the main Activity/Application path has opened settings.
        // Without this, a transient null preference store was interpreted as all tool
        // categories disabled.
        Prefs.initLocal(this)
        activeInstance = this
        savedStateRegistryController.performRestore(null)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
        AgentOverlayClearance.attach(clearanceHost)
        serviceScope.launch { guiControl.state.collect(::applyGuiControlState) }
        serviceScope.launch {
            VirtualDisplayController.snapshots.collect { snapshot ->
                val previous = virtualDisplayState.value
                val wasVisible = previous.visible
                val selectedRunId = displayedRun?.runId
                val selectedSnapshot = selectedRunId?.let(VirtualDisplayController::snapshotForRun)
                    ?: snapshot.takeIf { selectedRunId == null }
                    ?: VirtualDisplaySnapshot.Inactive
                virtualDisplayState.value = selectedSnapshot
                if (!selectedSnapshot.visible && fullVirtualPreview.value) setFullVirtualPreview(false)
                if (wasVisible != selectedSnapshot.visible) {
                    updateCapsuleWindowBounds()
                    displayedRun?.let(::syncActiveRunOverlayVisibility)
                } else if (selectedSnapshot.visible &&
                    (selectedSnapshot.width != previous.width || selectedSnapshot.height != previous.height)) {
                    updateCapsuleWindowBounds()
                }
            }
        }
    }

    override fun onBind(intent: Intent): IBinder? {
        if (intent.action != AgentRuntimeWire.ACTION_BIND) return null
        return serviceMessenger.binder
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action != ACTION_KEEP_ALIVE || runs.all().isEmpty()) {
            stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    override fun onUnbind(intent: Intent?): Boolean {
        if (runs.all().isNotEmpty()) {
            AndroidAgentLogger.debug {
                "Agent runtime client unbound while run is active; detached run continues"
            }
        }
        return false
    }

    override fun onDestroy() {
        destroyed = true
        ingressIo.shutdownNow()
        queuedStartRuns.toList().forEach(QueuedStartRun::cancelForServiceStop)
        val liveRuns = runs.all()
        val displaySnapshot = VirtualDisplayController.snapshots.value
        val displayLease = displaySnapshot.lease
        val displayOwner = displaySnapshot.ownerRunId
        val ownersToRelease = liveRuns.mapTo(linkedSetOf()) { it.runId }
        displayOwner.takeIf(String::isNotBlank)?.let(ownersToRelease::add)
        displaySnapshot.previewOwnerRunId.takeIf(String::isNotBlank)?.let(ownersToRelease::add)
        displayedRun?.runId?.let(ownersToRelease::add)
        if (activeInstance === this) activeInstance = null
        setKeepScreenOn(false)
        liveRuns.forEach { run ->
            // Cancellation is not completion: an execution worker still owns its ledger
            // until it has drained tools/resources and committed its terminal result.
            run.session.controller.cancel()
            failBeforeExecution(run, "Agent Runtime 服务已停止")
        }
        displayedRun = null
        serviceScope.cancel()
        AgentExecutionService.updateRunStatus(this, null, activeRunCount = 0)
        // Earlier terminal callbacks may already be queued. Let those small result writes drain;
        // sendResultTo falls back to a direct Messenger write after this executor closes.
        resultIo.shutdown()
        mainHandler.removeCallbacksAndMessages(null)
        AgentOverlayClearance.detach(clearanceHost)
        // Each Run may own its own display session. Release every owner associated with this
        // service, rather than only whichever session was last selected by the facade.
        VirtualDisplayController.releaseOwnedByRuns(this, ownersToRelease)
        removePreviewBack()
        unregisterResultCardBack()
        resultCardView?.let { view -> runCatching { windowManager?.removeView(view) } }
        capsuleView?.let { view -> runCatching { windowManager?.removeView(view) } }
        glowView?.let { view -> runCatching { windowManager?.removeView(view) } }
        resultCardView = null
        capsuleView = null
        glowView = null
        resultCardParams = null
        capsuleParams = null
        glowParams = null
        windowManager = null
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        super.onDestroy()
    }

    private class IncomingHandler(service: AgentRuntimeService) : Handler(Looper.getMainLooper()) {
        private val owner = java.lang.ref.WeakReference(service)

        override fun handleMessage(msg: Message) {
            val service = owner.get()
            if (service == null || service.destroyed) {
                if (msg.what == AgentRuntimeWire.MSG_START_RUN) AgentRuntimeWire.closeImageDescriptors(msg.data)
                return
            }
            service.handleIncomingMessage(msg)
        }
    }

    private fun handleIncomingMessage(msg: Message) {
        val isNexo = msg.sendingUid == Process.myUid()
        val externalSource = if (isNexo) null else externalHandoffSource(msg.sendingUid)
        if (!isNexo && externalSource == null) {
            if (msg.what == AgentRuntimeWire.MSG_START_RUN) {
                AgentRuntimeWire.closeImageDescriptors(msg.data)
            }
            return
        }
        when (msg.what) {
            AgentRuntimeWire.MSG_START_RUN -> {
                val data = msg.data
                if (data == null) {
                    finishWithFailure("Agent Runtime 请求缺少消息体", msg.replyTo)
                    return
                }
                val incoming = runCatching {
                    AgentRuntimeWire.incomingRunRequestFromBundle(data)
                }.getOrElse { throwable ->
                    AndroidAgentLogger.warnThrottled("runtime_invalid_start_request") {
                        "Agent runtime rejected invalid start request: type=${throwable.safeLogType()}"
                    }
                    finishWithFailure("Agent Runtime 请求格式无效", msg.replyTo)
                    return
                }
                val request = incoming.request
                if (request.runId.isBlank() || (request.operation != AgentRuntimeWire.OP_COMPACT && request.prompt.isBlank() && incoming.images.isEmpty() && !incoming.hasDeferredPrompt)) {
                    incoming.close()
                    finishWithFailure("Agent Runtime 请求缺少 runId 或用户输入", msg.replyTo)
                    return
                }
                if (externalSource != null && (request.handoff?.source != externalSource || request.operation != AgentRuntimeWire.OP_CHAT)) {
                    incoming.close()
                    finishWithFailure("Agent Runtime 请求来源不匹配", msg.replyTo)
                    return
                }
                submitStartRun(incoming, msg.replyTo, isNexo)
            }

            AgentRuntimeWire.MSG_CANCEL -> {
                val runId = msg.data?.let(AgentRuntimeWire::runIdFromBundle).orEmpty()
                if (runId.isNotBlank()) dispatchRuntimeIngress("runtime_cancel_ingress_failed") {
                    runs.get(runId)?.takeIf { externalSource == null || it.request.handoff?.source == externalSource }?.let { run ->
                        runApplicationApi.cancel(NexoRunMapper.fromLegacy(run.request).request.runId, "user_request")
                    }
                }
            }

            AgentRuntimeWire.MSG_ACK_RESULT -> {
                val runId = AgentRuntimeWire.runIdFromBundle(msg.data ?: return)
                dispatchResultIo {
                    val live = runs.get(runId)
                    if (externalSource == null || live?.request?.handoff?.source == externalSource) {
                        AgentRuntimeResultStore.remove(this, runId)
                    } else {
                        AgentRuntimeResultStore.remove(this, runId, externalSource)
                    }
                }
            }

            AgentRuntimeWire.MSG_READ_CONTEXT_RESULT -> {
                val runId = AgentRuntimeWire.runIdFromBundle(msg.data ?: return)
                val owner = msg.data.getString("context_owner").orEmpty()
                val replyTo = msg.replyTo
                dispatchResultIo {
                    val target = AgentRuntimeResultStore.readOwned(this, runId, owner)
                        ?.takeIf { externalSource == null || it.handoff.source == externalSource }
                    sendResultNow(replyTo, target?.result ?: AgentRuntimeWire.RunResult(
                        runId, false, "", "完整运行结果不可用", contextSnapshotRef = runId,
                    ))
                }
            }

            AgentRuntimeWire.MSG_DRAIN_RESULTS -> {
                sendDrainedResults(msg.replyTo, msg.data?.getBoolean("complete_result_refs") == true,
                    externalSource ?: msg.data?.getString("handoff_source"),
                    msg.data?.getLong(AgentRuntimeWire.KEY_RESULT_AFTER_CREATED_AT, Long.MIN_VALUE) ?: Long.MIN_VALUE,
                    msg.data?.getString(AgentRuntimeWire.KEY_RESULT_AFTER_RUN_ID).orEmpty())
            }

            AgentRuntimeWire.MSG_QUERY_ACTIVE_RUN -> {
                sendActiveRun(msg.replyTo, externalSource)
            }

            AgentRuntimeWire.MSG_QUERY_ACTIVE_RUNS -> {
                sendActiveRuns(msg.replyTo, externalSource)
            }
            AgentRuntimeWire.MSG_SUPPLEMENT -> {
                // Only Nexo UI/voice surfaces may steer an existing task; a hook cannot target another Run.
                if (!isNexo) return
                val id = AgentRuntimeWire.runIdFromBundle(msg.data)
                val text = msg.data.getString("supplement_text").orEmpty().trim()
                val queueId = msg.data.getString("queue_id")?.takeIf { it.length <= 64 }
                val replyTo = msg.replyTo
                dispatchRuntimeIngress(
                    operation = "runtime_supplement_ingress_failed",
                    onRejected = {
                        runCatching { replyTo?.send(Message.obtain(null, AgentRuntimeWire.MSG_SUPPLEMENT_RESPONSE).apply {
                            data = AgentRuntimeWire.ackBundle(id).apply { putBoolean("accepted", false) }
                        }) }
                    },
                ) {
                    val run = runs.get(id)
                    val accepted = text.length in 1..12_000 && run?.supplement(text, queueId) != null
                    if (accepted) mainHandler.post(::publishExecutionState)
                    runCatching { replyTo?.send(Message.obtain(null, AgentRuntimeWire.MSG_SUPPLEMENT_RESPONSE).apply {
                        data = AgentRuntimeWire.ackBundle(id).apply { putBoolean("accepted", accepted) }
                    }) }
                }
            }

            AgentRuntimeWire.MSG_SAVE_OWNER_GOAL -> if (isNexo) {
                val data = msg.data ?: return
                val replyTo = msg.replyTo ?: return
                saveOwnerGoal(data, replyTo)
            }

            AgentRuntimeWire.MSG_ATTACH_RUN -> {
                val runId = AgentRuntimeWire.runIdFromBundle(msg.data ?: return)
                val replyTo = msg.replyTo
                dispatchRuntimeIngress(
                    operation = "runtime_attach_ingress_failed",
                    onRejected = { sendAttachRunResponse(runId, replyTo, attached = false) },
                ) {
                    if (externalSource != null && runs.get(runId)?.request?.handoff?.source != externalSource) {
                        sendAttachRunResponse(runId, replyTo, attached = false)
                    } else attachRun(runId = runId, replyTo = replyTo)
                }
            }
        }
    }

    private fun saveOwnerGoal(data: android.os.Bundle, replyTo: Messenger) {
        val id = data.getString(RuntimeGoalEditCommand.REQUEST_ID)?.takeIf { it.length == 36 } ?: return
        // Draining a run must not block cancel/result delivery or admissions for other conversations.
        serviceScope.launch(Dispatchers.IO) {
            val error = try {
                val request = RuntimeGoalEditCommand.decode(data)
                val ledger = io.github.mangi.nexo.data.repository.NexoExecutionStore.get(this@AgentRuntimeService)
                io.github.mangi.nexo.data.repository.NexoBackupOperations.exclusive {
                    RuntimeGoalEditor(
                        runs = runs,
                        workflows = io.github.mangi.nexo.agent.workflow.GoalPlanNotepadStore.get(this@AgentRuntimeService),
                        requireSettled = { session, drained -> ledger.requireGoalEditSettled(session, drained) },
                        cancel = { run -> mainHandler.post {
                            if (!destroyed && request.remainingMs() > 0 && runs.contains(run)) cancelRun(run.runId)
                        } },
                        canCommit = {
                            !destroyed && !io.github.mangi.nexo.data.repository.NexoFullBackupArchive
                                .hasPendingRestore(this@AgentRuntimeService)
                        },
                    ).save(request)
                }
                null
            } catch (failure: Exception) {
                RuntimeGoalEditCommand.failureCode(failure)
            }
            runCatching { replyTo.send(Message.obtain(null, AgentRuntimeWire.MSG_SAVE_OWNER_GOAL_RESPONSE).apply {
                this.data = android.os.Bundle().apply {
                    putString(RuntimeGoalEditCommand.REQUEST_ID, id)
                    putString(RuntimeGoalEditCommand.ERROR, error)
                }
            }) }
        }
    }

    private fun submitStartRun(
        incoming: AgentRuntimeWire.IncomingRunRequest,
        replyTo: Messenger?,
        isNexoProcess: Boolean,
    ) {
        if (destroyed) {
            incoming.close()
            sendResultNow(replyTo, AgentRuntimeWire.RunResult(incoming.request.runId, false, "", "Agent Runtime 服务已停止"))
            return
        }
        val task = QueuedStartRun(incoming, replyTo, isNexoProcess)
        queuedStartRuns += task
        try {
            ingressIo.execute(task)
        } catch (_: RejectedExecutionException) {
            queuedStartRuns -= task
            task.cancelForServiceStop()
        }
    }

    private inner class QueuedStartRun(
        private val incoming: AgentRuntimeWire.IncomingRunRequest,
        private val replyTo: Messenger?,
        private val isNexoProcess: Boolean,
    ) : Runnable {
        private val gate = Any()
        private var state = INGRESS_STATE_QUEUED

        override fun run() {
            synchronized(gate) {
                if (state != INGRESS_STATE_QUEUED) return
                state = INGRESS_STATE_RUNNING
            }
            try {
                if (destroyed) {
                    incoming.close()
                    sendRequestIngestedTo(replyTo, incoming.request.runId)
                    sendResultNow(
                        replyTo,
                        AgentRuntimeWire.RunResult(incoming.request.runId, false, "", "Agent Runtime 服务已停止"),
                    )
                    return
                }
                ingestRunRequest(incoming, replyTo, isNexoProcess)
            } catch (failure: Exception) {
                incoming.close()
                AndroidAgentLogger.warnThrottled("runtime_ingress_failed") {
                    "Agent runtime ingress failed: type=${failure.safeLogType()}"
                }
                if (destroyed) sendResultNow(
                    replyTo,
                    AgentRuntimeWire.RunResult(incoming.request.runId, false, "", "Agent Runtime 服务已停止"),
                ) else sendResultTo(
                    replyTo,
                    AgentRuntimeWire.RunResult(incoming.request.runId, false, "", "Agent Runtime 无法受理请求"),
                )
            } finally {
                queuedStartRuns -= this
            }
        }

        fun cancelForServiceStop() {
            val shouldClose = synchronized(gate) {
                if (state != INGRESS_STATE_QUEUED) return@synchronized false
                state = INGRESS_STATE_CANCELLED
                true
            }
            if (shouldClose) {
                incoming.close()
                sendRequestIngestedTo(replyTo, incoming.request.runId)
                sendResultNow(
                    replyTo,
                    AgentRuntimeWire.RunResult(incoming.request.runId, false, "", "Agent Runtime 服务已停止"),
                )
            }
        }
    }

    private fun dispatchRuntimeIngress(
        operation: String,
        onRejected: () -> Unit = {},
        block: () -> Unit,
    ) {
        try {
            ingressIo.execute {
                if (destroyed) {
                    onRejected()
                    return@execute
                }
                try {
                    block()
                } catch (failure: Exception) {
                    AndroidAgentLogger.warnThrottled(operation) {
                        "Agent runtime ingress operation failed: type=${failure.safeLogType()}"
                    }
                }
            }
        } catch (_: RejectedExecutionException) {
            onRejected()
            AndroidAgentLogger.info("Agent runtime ingress deferred after service stop")
        }
    }

    private fun ingestRunRequest(
        incoming: AgentRuntimeWire.IncomingRunRequest,
        replyTo: Messenger?,
        isNexoProcess: Boolean,
    ) {
        val run = admitRun(incoming.request, replyTo, incoming) ?: return
        thread(name = "agent-runtime-image-ingest") {
            val prepared = runCatching {
                run.session.controller.throwIfCancelled()
                run.awaitPredecessors()
                val request = AgentRuntimeRequestConfigResolver.constrainPresentation(
                    AgentRuntimeImageTransfer.materialize(incoming), isNexoProcess,
                )
                if (!AgentRuntimeRequestConfigResolver.requiresRuntimeConfig(request)) {
                    request
                } else {
                    val runtimeConfig = runBlocking {
                        if (AgentRuntimeRequestConfigResolver.usesDefaultRuntimeConfig(request)) {
                            RuntimeConfigRepository.floatingAssistantRuntimeConfig()
                        } else {
                            RuntimeConfigRepository.oauthRuntimeConfigFor(
                                providerId = request.config.providerId,
                                authMode = request.config.authMode,
                                modelName = request.config.model,
                            )
                        }
                    } ?: throw RuntimeConfigUnavailableException()
                    AgentRuntimeRequestConfigResolver.applyRuntimeConfig(request, runtimeConfig)
                }
            }
            mainHandler.post {
                run.releaseIncoming()
                if (destroyed || !runs.contains(run) || run.session.controller.isCancelled) return@post
                prepared.fold(
                    onSuccess = { request ->
                        val permissions = AgentRuntimePolicy.permissions(
                            Prefs.localAgentPreferences()
                        )
                        run.prepared(
                            request.copy(
                                config = AgentRuntimePolicy.constrain(request.config, permissions),
                            ),
                        )
                        executePreparedRun(run)
                    },
                    onFailure = { throwable ->
                        AndroidAgentLogger.warnThrottled("runtime_request_prepare_failed") {
                            "Agent runtime request preparation failed: type=${throwable.safeLogType()}"
                        }
                        failBeforeExecution(
                            run,
                            when (throwable) {
                                is AgentRuntimeImageTransfer.ImageTransferException ->
                                    throwable.message ?: "Agent Runtime 无法读取图片"
                                is RuntimeConfigUnavailableException ->
                                    "请先在 Nexo 中配置可用的模型"
                                else -> "Agent Runtime 无法准备请求"
                            },
                        )
                    },
                )
            }
        }
    }

    private fun startRun(
        request: AgentRuntimeWire.RunRequest,
        replyTo: Messenger? = null,
    ) {
        dispatchRuntimeIngress(
            operation = "runtime_start_ingress_failed",
            onRejected = {
                sendResultNow(replyTo, AgentRuntimeWire.RunResult(request.runId, false, "", "Agent Runtime 服务已停止"))
            },
        ) {
            val run = admitRun(request, replyTo) ?: return@dispatchRuntimeIngress
            run.prepared(request)
            executePreparedRun(run)
        }
    }

    private fun admitRun(
        request: AgentRuntimeWire.RunRequest,
        replyTo: Messenger?,
        incoming: AgentRuntimeWire.IncomingRunRequest? = null,
    ): RuntimeRunRegistry.Run? {
        if (destroyed) {
            incoming?.close()
            sendRequestIngestedTo(replyTo, request.runId)
            sendResultNow(replyTo, AgentRuntimeWire.RunResult(request.runId, false, "", "Agent Runtime 服务已停止"))
            return null
        }
        val admission = try { runApplicationApi.admit(request, resolveContext = runContextResolver::resolve) { durableExecution ->
            lateinit var session: AgentRuntimeSession
            val executionLedger = ExecutionShadowRecorder.create(this, request)
            val controller=AgentRunController()
            controller.bindLocalA2AApproval(
                grant = request.a2aLocalApproval,
                expectedTaskId = request.runId,
                expectedContinuationCount = request.a2aContinuationCount,
            )
            controller.bindA2ASettledCalls(request.a2aSettledCalls)
            val parentConversationId = AgentConversationIdentity.fromHandoff(request.handoff, request.runId)
            val parentTargetId = request.handoff?.payload
            controller.bindConversationId(parentConversationId)
            controller.bindExecutionTargetId(request.handoff?.payload)
            controller.bindRecoverySurface(durableExecution.request.source)
            durableExecution.bindController(controller)
            session = AgentRuntimeSession(
                runId = request.runId,
                controller = controller,
                executionRequest = durableExecution.request,
                operation = request.operation,
                executionStartRecorder = durableExecution::start,
                checkpointRecorder = durableExecution::saveCheckpoint,
                inputRecorder = durableExecution::prepareInput,
                childExecutionFactory = { operation, childSession, budget, childController ->
                    childController.bindConversationId(parentConversationId)
                    childController.bindExecutionTargetId(parentTargetId)
                    childController.bindRecoverySurface(durableExecution.request.source)
                    childController.bindRecoveryActorId(childSession)
                    runApplicationApi.openChild(durableExecution.request.runId, operation, childSession,
                        AgentRunResourceSettings.childBudget(budget), childController)
                },
                eventSink = { event -> sendEventTo(replyTo, event) },
                resultSink = { result -> sendResultTo(replyTo, result) },
                eventRecorder = { event ->
                    durableExecution.record(event)
                    runCatching { executionLedger?.record(event) }
                },
                terminalRecorder = { result ->
                    try { durableExecution.finish(result, session.controller.isUserCancelled) }
                    catch (failure: Exception) {
                        AndroidAgentLogger.error("Execution terminal commit failed: type=${failure.safeLogType()}")
                        throw failure
                    }
                    finally { executionLedger?.finish(result, cancelled = session.controller.isUserCancelled) }
                },
                telemetry = AgentRunTelemetry(request, projectId = durableExecution.request.projectId.orEmpty(),
                    onSnapshot = RunMetricsActions.ingest(this)::record,
                    priceResolver = { provider, model -> AgentTokenPriceStore.resolve(this, provider, model) }),
                beforeTerminalPublish = {
                    runs.finish(request.runId, session)?.releaseIncoming()
                    AgentExecutionService.release("run:${request.runId}")
                    activeInstance?.let { active -> active.mainHandler.post { active.onRunSlotReleased() } }
                },
            )
            RuntimeRunRegistry.Run(request, session, incoming) {
                sendRequestIngestedTo(replyTo, request.runId)
            }
        } } catch (failure: Exception) {
            incoming?.close()
            sendRequestIngestedTo(replyTo, request.runId)
            AndroidAgentLogger.error("Canonical run admission failed: type=${failure.safeLogType()}")
            sendResultTo(replyTo, AgentRuntimeWire.RunResult(request.runId, false, "", "执行记录无法保存，本次任务未启动"))
            return null
        }
        if (destroyed) {
            when (admission) {
                is RuntimeRunRegistry.Admission.Accepted -> {
                    val run = admission.run
                    run.session.controller.cancel()
                    failBeforeExecution(run, "Agent Runtime 服务已停止")
                }
                is RuntimeRunRegistry.Admission.Duplicate -> {
                    incoming?.close()
                    sendRequestIngestedTo(replyTo, request.runId)
                    sendResultNow(
                        replyTo,
                        AgentRuntimeWire.RunResult(request.runId, false, "", "Agent Runtime 服务已停止"),
                    )
                }
                is RuntimeRunRegistry.Admission.Rejected -> {
                    incoming?.close()
                    sendRequestIngestedTo(replyTo, request.runId)
                    sendResultNow(
                        replyTo,
                        AgentRuntimeWire.RunResult(request.runId, false, "", "Agent Runtime 服务已停止"),
                    )
                }
            }
            return null
        }
        val run = when (admission) {
            is RuntimeRunRegistry.Admission.Accepted -> admission.run
            is RuntimeRunRegistry.Admission.Duplicate -> {
                incoming?.close()
                sendRequestIngestedTo(replyTo, request.runId)
                if (replyTo != null) {
                    val attached = admission.run.session.attach(
                        eventSink = { event -> sendEventTo(replyTo, event) },
                        resultSink = { result -> sendResultTo(replyTo, result) },
                    )
                    if (!attached) sendResultTo(replyTo, AgentRuntimeWire.RunResult(
                        request.runId, false, "", "任务已结束，请恢复完整结果",
                        contextSnapshotRef = request.runId, operation = request.operation,
                    ))
                }
                return null
            }
            is RuntimeRunRegistry.Admission.Rejected -> {
                incoming?.close()
                sendRequestIngestedTo(replyTo, request.runId)
                AndroidAgentLogger.debug { "Agent runtime request rejected: code=${admission.code}" }
                sendResultTo(replyTo, AgentRuntimeWire.RunResult(
                    request.runId, false, "", admission.message,
                    failureCode = admission.code,
                    operation = request.operation, rewriteTargetMessageId = request.rewriteTargetMessageId,
                ))
                return null
            }
        }
        // Root 入口保留原有绑定服务生命周期；新增 FGS 不能成为厂商后台入口的新前置权限。
        val readOnlyPresentation = RuntimePackageActions.isReadOnlyPresentation(this, request)
        val allowBoundFallback = RootAccess.isGranted || readOnlyPresentation
        val executionHeld = readOnlyPresentation || AgentExecutionService.acquire(
            this, "run:${request.runId}", allowBoundFallback = allowBoundFallback,
        ) { mainHandler.post { cancelRun(request.runId) } }
        if (!executionHeld && !allowBoundFallback) {
            failBeforeExecution(run, "无法启动后台执行服务，请返回 Nexo 后重试")
            return null
        }
        admission.replacedRuns.forEach { cancelRun(it.runId) }
        if (!readOnlyPresentation) runCatching {
            startService(Intent(this, io.github.mangi.nexo.agent.runtime.AgentRuntimeService::class.java).setAction(ACTION_KEEP_ALIVE))
        }.onFailure { throwable ->
            AndroidAgentLogger.warnThrottled("runtime_keep_alive_start_failed") {
                "Agent runtime keep-alive start failed: type=${throwable.safeLogType()}"
            }
        }
        publishExecutionState()
        return run
    }

    private fun onRunSlotReleased() {
        if (destroyed) return
        publishExecutionState()
        updateKeepScreenOn()
        if (runs.all().isEmpty() && displayedRun == null && !guiControl.state.value.userPaused) stopSelf()
    }

    private fun failBeforeExecution(run: RuntimeRunRegistry.Run, message: String) {
        if (!run.claimExecution()) return
        run.releaseIncoming()
        val result = AgentRuntimeWire.RunResult(
            run.runId, false, "", message,
            operation = run.request.operation, rewriteTargetMessageId = run.request.rewriteTargetMessageId,
        )
        dispatchResultIo(inlineIfClosed = true) {
            run.session.complete(result) { publishResult ->
                runCatching { persistRunArtifacts(run.snapshotRequest(), publishResult, emptyList()) }
                    .onFailure { throwable ->
                        AndroidAgentLogger.error("Agent runtime preparation result persistence failed: type=${throwable.safeLogType()}")
                    }
            }
        }
    }

    private fun executePreparedRun(run: RuntimeRunRegistry.Run) {
        if (!runs.contains(run) || !run.claimExecution()) return
        val screenOnBinding = run.session.controller.register { mainHandler.post(::updateKeepScreenOn) }
        thread(name = "agent-runtime") {
            try {
                if (destroyed) run.session.controller.cancel()
                executeRun(run)
            } catch (failure: Exception) {
                AndroidAgentLogger.error("Runtime execution failed: type=${failure.safeLogType()}")
                run.session.cancel("执行意外中止，请核对运行记录")
            } finally {
                screenOnBinding.close()
            }
        }
    }

    private fun executeRun(run: RuntimeRunRegistry.Run) {
        val outcome = AgentRuntimeRunExecutor(
            context = this,
            guiControl = guiControl,
            currentPermissions = ::currentRuntimePermissions,
            snapshotRequest = run::snapshotRequest,
            onAcceptedEvent = { event, _ ->
                handleAcceptedRunEvent(run, event)
            },
            persistArtifacts = ::persistRunArtifacts,
        ).execute(run.session, run.request)
        if (!outcome.shouldUpdateHost) return
        postTerminalOverlay(
            run = run,
            result = outcome.result,
            completedContext = outcome.response?.let { completedResponse ->
                outcome.completedRequest?.let { completedRequest ->
                    RuntimeRunRegistry.CompletedContext(
                        request = completedRequest,
                        response = completedResponse,
                    )
                }
            },
        )
    }

    private fun handleAcceptedRunEvent(
        run: RuntimeRunRegistry.Run,
        event: AgentEvent,
    ) {
        if (event is AgentEvent.GuiControlChanged) {
            run.guiStatus = event.status
            if (event.status == GuiControlStatus.Acquired) lastGuiOwnerRunId = run.runId
        }
        mainHandler.post {
            if (destroyed) return@post
            val guiState = guiControl.state.value
            val ownsGui = guiState.ownerRunId == run.runId
            // StateFlow 可以合并短暂的获得与释放；终态归属仍以顺序事件记录的最后所有者为准。
            if (event is AgentEvent.GuiControlChanged && event.status == GuiControlStatus.Acquired &&
                !guiState.userPaused && lastGuiOwnerRunId == run.runId && (ownsGui || guiState.ownerRunId == null)) {
                bindDisplayedRun(run)
            }
            if (AgentOverlayVisibilityPolicy.shouldRecordForegroundExecution(event, true)) {
                run.hasExecutedForegroundTool = true
            }
            runCatching {
                run.overlayState = run.overlayState.applyEvent(event)
                if (displayedRun === run && ownsGui && !run.session.isTerminal) {
                    state.value = run.overlayState
                    syncActiveRunOverlayVisibility(run)
                }
                publishExecutionState()
            }.onFailure { throwable ->
                AndroidAgentLogger.warnThrottled("runtime_overlay_event_failed") {
                    "Agent runtime overlay event failed: type=${throwable.safeLogType()}"
                }
            }
        }
    }

    private fun persistRunArtifacts(
        request: AgentRuntimeWire.RunRequest,
        result: AgentRuntimeWire.RunResult,
        events: List<AgentEvent>,
    ) {
        // outbox 是终态与在途 checkpoint 之间的提交点；失败时保留 checkpoint 供下次恢复。
        persistCompletedRun(request, result)
        runCatching { persistArchivedRun(request, result, events) }
            .onFailure { throwable ->
                AndroidAgentLogger.error(
                    "Agent runtime archive persistence failed: type=${throwable.safeLogType()}"
                )
            }
    }

    private fun postTerminalOverlay(
        run: RuntimeRunRegistry.Run,
        result: AgentRuntimeWire.RunResult,
        completedContext: RuntimeRunRegistry.CompletedContext? = null,
    ) {
        mainHandler.post {
            if (destroyed) return@post
            run.completedContext = completedContext
            val guiState = guiControl.state.value
            if (lastGuiOwnerRunId != run.runId || guiState.userPaused ||
                (guiState.ownerRunId != null && guiState.ownerRunId != run.runId)) return@post
            bindDisplayedRun(run)
            updateKeepScreenOn()
            runCatching {
                if (result.ok) {
                    enterFinalState(
                        state.value.copy(
                            phase = AgentOverlayPhase.FINISHED,
                            status = AgentOverlayStatus.ResultReady,
                            detailText = result.content.trim().ifBlank { state.value.detailText },
                        ),
                    )
                } else {
                    enterFinalState(
                        AgentOverlayState(
                            phase = AgentOverlayPhase.FAILED,
                            status = if (result.error == "已停止") {
                                AgentOverlayStatus.Stopped
                            } else {
                                AgentOverlayStatus.RunFailed
                            },
                            detailText = result.error.orEmpty(),
                        ),
                    )
                }
            }.onFailure { throwable ->
                AndroidAgentLogger.warnThrottled("runtime_terminal_overlay_failed") {
                    "Agent runtime terminal overlay failed: type=${throwable.safeLogType()}"
                }
            }
        }
    }

    private fun sendEventTo(
        target: Messenger?,
        event: AgentEvent,
    ) {
        runCatching {
            val msg = Message.obtain(null, AgentRuntimeWire.MSG_EVENT)
            msg.data = AgentRuntimeWire.eventToBundle(event)
            target?.send(msg)
        }.onFailure { throwable ->
            AndroidAgentLogger.warnThrottled("runtime_event_delivery_failed") {
                "Agent runtime event delivery failed: type=${throwable.safeLogType()}"
            }
        }
    }

    private fun dispatchResultIo(inlineIfClosed: Boolean = false, block: () -> Unit) {
        try {
            resultIo.execute {
                try { block() } catch (failure: Exception) {
                    AndroidAgentLogger.warnThrottled("runtime_result_io_failed") {
                        "Agent runtime result I/O failed: type=${failure.safeLogType()}"
                    }
                }
            }
        } catch (_: RejectedExecutionException) {
            if (inlineIfClosed) runCatching(block)
            else AndroidAgentLogger.info("Agent runtime result delivery deferred after service stop")
        }
    }

    private fun sendResultTo(target: Messenger?, result: AgentRuntimeWire.RunResult) {
        try {
            resultIo.execute { sendResultNow(target, result) }
        } catch (_: RejectedExecutionException) {
            // Service shutdown can close resultIo between a terminal callback and its delivery.
            // A terminal result is tiny and must not disappear with the executor.
            sendResultNow(target, result)
        }
    }

    private fun sendResultNow(
        target: Messenger?,
        result: AgentRuntimeWire.RunResult,
    ) {
        runCatching {
            val msg = Message.obtain(null, AgentRuntimeWire.MSG_RESULT)
            msg.data = AgentRuntimeWire.toBundle(result, cacheDir)
            AgentWireText.send(target, msg)
        }.onFailure { throwable ->
            AndroidAgentLogger.warnThrottled("runtime_result_delivery_failed") {
                "Agent runtime result delivery failed: type=${throwable.safeLogType()}"
            }
            // 不把传输失败伪装成已交付终态；引用使新客户端保留 outbox，等待完整恢复。
            val fallback = AgentRuntimeWire.RunResult(result.runId, false, "",
                "完整结果传输失败，已保存的历史未删除。请重新打开会话恢复。",
                contextSnapshotRef = result.runId, operation = result.operation)
            try {
                target?.send(Message.obtain(null, AgentRuntimeWire.MSG_RESULT).apply {
                    data = AgentRuntimeWire.toBundle(fallback)
                })
            } catch (deliveryFailure: Exception) {
                AndroidAgentLogger.warnThrottled("runtime_result_failure_notice_undelivered") {
                    "Agent runtime result notice undelivered: type=${deliveryFailure.safeLogType()}"
                }
            }
        }
    }

    private fun sendRequestIngestedTo(
        target: Messenger?,
        runId: String,
    ) {
        runCatching {
            val msg = Message.obtain(null, AgentRuntimeWire.MSG_REQUEST_INGESTED)
            msg.data = AgentRuntimeWire.ackBundle(runId)
            target?.send(msg)
        }.onFailure { throwable ->
            AndroidAgentLogger.warnThrottled("runtime_ingest_ack_failed") {
                "Agent runtime ingest acknowledgement failed: type=${throwable.safeLogType()}"
            }
        }
    }

    private fun sendDrainedResults(replyTo: Messenger?, referencesOnly: Boolean, source: String?, afterCreatedAt: Long, afterRunId: String) {
        dispatchResultIo { sendDrainedResultsNow(replyTo, referencesOnly, source, afterCreatedAt, afterRunId) }
    }

    private fun sendDrainedResultsNow(replyTo: Messenger?, referencesOnly: Boolean, source: String?, afterCreatedAt: Long, afterRunId: String) {
        runCatching {
            val msg = Message.obtain(null, AgentRuntimeWire.MSG_DRAIN_RESULTS_RESPONSE)
            msg.data = AgentRuntimeWire.completedRunsToBundle(
                if (referencesOnly) AgentRuntimeResultStore.pendingPage(this, source, afterCreatedAt, afterRunId) else
                    AgentRuntimeResultStore.list(this).filter { source.isNullOrBlank() || it.handoff.source == source }
                        .take(AgentRuntimeWire.RESULT_PAGE_SIZE)
            )
            replyTo?.send(msg)
        }.onFailure { throwable ->
            AndroidAgentLogger.warnThrottled("runtime_drain_results_failed") {
                "Agent runtime drain results failed: type=${throwable.safeLogType()}"
            }
        }
    }

    private fun sendActiveRun(replyTo: Messenger?, source: String?) {
        runCatching {
            val msg = Message.obtain(null, AgentRuntimeWire.MSG_QUERY_ACTIVE_RUN_RESPONSE)
            val snapshots = activeRunSnapshots(source)
            val runId = snapshots.firstOrNull { it.runId == guiControl.state.value.ownerRunId }?.runId
                ?: snapshots.firstOrNull()?.runId.orEmpty()
            msg.data = AgentRuntimeWire.ackBundle(runId)
            replyTo?.send(msg)
        }.onFailure { throwable ->
            AndroidAgentLogger.warnThrottled("runtime_active_run_delivery_failed") {
                "Agent runtime active run delivery failed: type=${throwable.safeLogType()}"
            }
        }
    }

    private fun activeRunSnapshots(source: String?) = runs.snapshots().filter { snapshot ->
        source == null || runs.get(snapshot.runId)?.request?.handoff?.source == source
    }

    private fun sendActiveRuns(replyTo: Messenger?, source: String?) {
        runCatching {
            replyTo?.send(Message.obtain(null, AgentRuntimeWire.MSG_QUERY_ACTIVE_RUNS_RESPONSE).apply {
                data = AgentRuntimeWire.activeRunsToBundle(activeRunSnapshots(source))
            })
        }.onFailure { throwable ->
            AndroidAgentLogger.warnThrottled("runtime_active_runs_delivery_failed") {
                "Agent runtime active runs delivery failed: type=${throwable.safeLogType()}"
            }
        }
    }

    private fun attachRun(runId: String, replyTo: Messenger?) {
        val session = runs.get(runId)?.session
        val attached = replyTo != null &&
            runId.isNotBlank() &&
            session?.runId == runId &&
            session.attach(
                eventSink = { event -> sendEventTo(replyTo, event) },
                resultSink = { result -> sendResultTo(replyTo, result) },
                onReplayComplete = { sendAttachRunResponse(runId, replyTo, attached = true) },
            )
        if (!attached) sendAttachRunResponse(runId, replyTo, attached = false)
    }

    private fun sendAttachRunResponse(runId: String, replyTo: Messenger?, attached: Boolean) {
        runCatching {
            val msg = Message.obtain(null, AgentRuntimeWire.MSG_ATTACH_RUN_RESPONSE)
            msg.data = AgentRuntimeWire.attachRunResponseBundle(runId, attached)
            replyTo?.send(msg)
        }.onFailure { throwable ->
            AndroidAgentLogger.warnThrottled("runtime_attach_run_delivery_failed") {
                "Agent runtime attach response failed: type=${throwable.safeLogType()}"
            }
        }
    }

    private fun persistCompletedRun(
        request: AgentRuntimeWire.RunRequest,
        result: AgentRuntimeWire.RunResult
    ) {
        val handoff = request.handoff ?: return
        AgentRuntimeResultStore.add(
            this,
            AgentRuntimeWire.CompletedRun(
                handoff = handoff,
                result = result,
                createdAt = System.currentTimeMillis()
            )
        )
    }

    private fun persistArchivedRun(
        request: AgentRuntimeWire.RunRequest,
        result: AgentRuntimeWire.RunResult,
        events: List<AgentEvent>
    ) {
        val handoff = request.handoff ?: return
        AgentExternalArchivePayload.from(handoff.payload) ?: return
        val userImagePreviews = if (
            handoff.source == AgentRuntimeWire.NEXO_VOICE_HANDOFF_SOURCE
        ) {
            request.images
                .asSequence()
                .take(MAX_ARCHIVED_USER_IMAGE_PREVIEWS)
                .mapNotNull { image ->
                    AgentImageCodec.previewFromReference(this, image)?.reference
                }
                .toList()
        } else {
            emptyList()
        }
        AgentRunArchiveStore.add(
            this,
            AgentRunArchiveStore.ArchivedRun(
                handoff = handoff,
                events = events,
                result = result,
                createdAt = System.currentTimeMillis(),
                userImagePreviews = userImagePreviews,
            )
        )
    }

    private fun finishWithFailure(
        message: String,
        replyTo: Messenger? = null,
    ) {
        sendResultTo(
            replyTo,
            AgentRuntimeWire.RunResult(runId = "", ok = false, content = "", error = message),
        )
    }

    private fun requestStop(runId: String?) {
        if (runId == null) {
            if (!guiControl.state.value.userPaused && displayedRun?.runId == runId &&
                guiControl.state.value.ownerRunId == null) dismissAndStop()
            return
        }
        dispatchRuntimeIngress("runtime_stop_ingress_failed") {
            val exists = runs.get(runId) != null
            mainHandler.post {
                if (exists) cancelRun(runId) else if (!guiControl.state.value.userPaused &&
                    displayedRun?.runId == runId && guiControl.state.value.ownerRunId == null
                ) {
                    dismissAndStop()
                }
            }
        }
    }

    private fun cancelRun(runId: String) {
        if (runId.isBlank()) return
        val run = runs.get(runId) ?: return
        if (run.preparing) {
            run.session.controller.cancel()
            failBeforeExecution(run, "已停止")
            return
        }
        val session = run.session
        if (!session.isTerminal) {
            session.controller.cancel()
            run.overlayState = run.overlayState.copy(status = AgentOverlayStatus.Stopping)
            if (displayedRun === run && !guiControl.state.value.userPaused) state.value = run.overlayState
            updateKeepScreenOn()
            publishExecutionState()
        }
    }

    private fun requestPause(runId: String?) {
        if (runId != null) guiControl.pauseForUser(runId)
    }

    private fun requestResume() {
        guiControl.resumeForUser()
    }

    private fun requestSupplement(runId: String?, text: String) {
        val supplementText = text.trim()
        if (supplementText.isBlank()) return
        val run = displayedRun?.takeIf { it.runId == runId } ?: return
        if (guiControl.state.value.userPaused && guiControl.state.value.ownerRunId == null) return
        setCapsuleInputMode(focusable = false)
        runs.get(run.runId)?.let { active ->
            val event = active.supplement(supplementText)
            if (event == null) {
                if (!active.session.isTerminal) {
                    state.value = state.value.copy(
                        status = AgentOverlayStatus.Finishing,
                    )
                    return
                }
            } else {
                AndroidAgentLogger.info(
                    "Agent runtime supplement received: index=${event.index}, chars=${event.text.length}"
                )
                active.overlayState = active.overlayState.applyEvent(event)
                state.value = active.overlayState
                return
            }
        }

        val completed = run.completedContext ?: return
        if (completed.request.operation != AgentRuntimeWire.OP_CHAT ||
            completed.request.handoff?.source != AgentRuntimeWire.AGENT_UI_HANDOFF_SOURCE) {
            state.value = state.value.copy(status = AgentOverlayStatus.ContinuationUnavailable)
            return
        }
        val continuationRequest = AgentContinuationBuilder.build(
            request = completed.request,
            response = completed.response,
            supplement = supplementText,
        )
        startRun(continuationRequest)
    }

    private fun ensureOverlayVisible() {
        showOverlay()
    }

    private fun suppressQuietProgressOverlay(run: RuntimeRunRegistry.Run?): Boolean {
        val control = guiControl.state.value
        return RunProgressPresentation.hideAmbientOverlay(
            quiet = run?.request?.quietProgress == true,
            needsUserControl = control.userPaused || control.accessibilityWaiting || virtualDisplayState.value.visible ||
                (control.ownerRunId == run?.runId && !AgentExecutionService.hasVisibleControlNotification()),
        )
    }

    private fun syncActiveRunOverlayVisibility(run: RuntimeRunRegistry.Run?) {
        if (suppressQuietProgressOverlay(run) || AgentOverlayVisibilityPolicy.shouldSuppressOverlayInNexoUi(
                handoffSource = run?.request?.handoff?.source,
                nexoUiInForeground = NexoUiPresence.isForeground,
                virtualDisplayActive = virtualDisplayState.value.visible,
            )
        ) {
            removeAmbientWindows()
        } else {
            ensureOverlayVisible()
        }
    }

    private fun handleNexoUiVisibilityChanged() {
        if (destroyed) return
        val run = displayedRun ?: return
        val suppress = AgentOverlayVisibilityPolicy.shouldSuppressOverlayInNexoUi(
            handoffSource = run.request.handoff?.source,
            nexoUiInForeground = NexoUiPresence.isForeground,
            virtualDisplayActive = virtualDisplayState.value.visible,
        )
        if (resultCardView != null) {
            if (suppress) dismissResult(run)
            return
        }
        val guiState = guiControl.state.value
        val activeGuiRun = guiState.userPaused || (guiState.ownerRunId == run.runId && !run.session.isTerminal)
        if (!activeGuiRun) return
        if (suppress || suppressQuietProgressOverlay(run)) {
            removeAmbientWindows()
        } else {
            state.value = run.overlayState
            ensureOverlayVisible()
        }
    }

    private fun updateKeepScreenOn() {
        val guiState = guiControl.state.value
        val session = guiState.ownerRunId?.let(runs::get)?.session
        setKeepScreenOn(
            !guiState.userPaused && session != null && !session.isTerminal &&
                !session.controller.isCancelled && !session.controller.isPaused,
        )
    }

    private fun applyGuiControlState(guiState: GuiControlCoordinator.State) {
        if (destroyed) return
        val owner = guiState.ownerRunId?.let(runs::get)
        if (owner != null && displayedRun !== owner) {
            bindDisplayedRun(owner)
            if (!owner.request.quietProgress) AgentHapticFeedback.perform(this, AgentHapticFeedback.Type.RUN_STARTED)
        }
        if (guiState.ownerRunId != pendingVirtualTakeover.value && pendingVirtualTakeover.value != null) {
            pendingVirtualTakeover.value = null
        }
        when {
            guiState.userPaused -> {
                state.value = (owner?.overlayState ?: AgentOverlayState.Initial).copy(
                    phase = AgentOverlayPhase.PAUSED,
                    status = AgentOverlayStatus.Paused,
                    detailText = "手机操作已暂停",
                )
                owner?.overlayState = state.value
                syncActiveRunOverlayVisibility(owner ?: displayedRun)
            }
            owner != null -> {
                if (owner.overlayState.phase == AgentOverlayPhase.PAUSED) {
                    owner.overlayState = owner.overlayState.copy(
                        phase = AgentOverlayPhase.RUNNING,
                        status = AgentOverlayStatus.Continuing,
                        detailText = "",
                    )
                }
                state.value = owner.overlayState
                syncActiveRunOverlayVisibility(owner)
            }
            else -> removeAmbientWindows()
        }
        updateKeepScreenOn()
        publishExecutionState()
    }

    private fun bindDisplayedRun(run: RuntimeRunRegistry.Run) {
        if (displayedRun === run) return
        removeOverlayWindows()
        displayedRun?.completedContext = null
        displayedRun = run
        VirtualDisplayController.selectRun(run.runId)
        virtualDisplayState.value = VirtualDisplayController.snapshotForRun(run.runId)
            ?: VirtualDisplaySnapshot.Inactive
        capsuleExpanded.value = false
    }

    private fun publishExecutionState() {
        val guiState = guiControl.state.value
        val activeRuns = runs.all().filterNot { it.session.isTerminal }
        val visibleRun = RunProgressPresentation.visibleRun(activeRuns, guiState.ownerRunId,
            id = { it.runId }, quiet = { it.request.quietProgress })
        val status = if (visibleRun != null && visibleRun.runId == guiState.ownerRunId && guiState.userPaused) {
            AgentOverlayStatus.Paused
        } else visibleRun?.overlayState?.status
        val guiRun = guiState.ownerRunId?.let(runs::get) ?: displayedRun?.takeIf { guiState.userPaused }
        AgentExecutionService.updateRunStatus(
            this,
            status,
            activeRunCount = activeRuns.size,
            quietGuiControl = guiRun?.takeIf { it.request.quietProgress && (!it.session.isTerminal || guiState.userPaused) }
                ?.let { RunProgressPresentation.GuiAction(it.runId, resume = guiState.userPaused) },
        )
    }

    private fun setKeepScreenOn(enabled: Boolean) {
        keepScreenOnState.value = enabled
        capsuleView?.keepScreenOn = enabled
    }

    private fun showOverlay() {
        if (capsuleView != null) return
        // TYPE_ACCESSIBILITY_OVERLAY 免 SYSTEM_ALERT_WINDOW 权限；仅回退态（无障碍未启用）才需检查
        if (AgentAccessibilityService.current() == null && !Settings.canDrawOverlays(this)) return
        val wm = overlayContext().getSystemService(Context.WINDOW_SERVICE) as? WindowManager ?: return
        windowManager = wm

        // ── 氛围光窗口：全屏触摸穿透，彩虹光圈（后台虚拟屏运行时隐藏流光，仅承载全屏破壁动画） ─
        val glow = createOverlayComposeView {
            AgentOverlayGlow(
                state = state.value,
                corners = screenCornerRadii(),
                virtualDisplay = virtualDisplayState.value,
            )
        }
        val glowLp = glowLayoutParams()
        runCatching { wm.addView(glow, glowLp) }.onFailure { throwable ->
            AndroidAgentLogger.warnThrottled("runtime_glow_add_view_failed") {
                "Agent runtime glow addView failed: type=${throwable.safeLogType()}"
            }
        }
        glowView = glow
        glowParams = glowLp

        // ── 状态胶囊窗口：状态栏下方居中，收起时一句状态（含微缩镜），点击展开控制与画廊视窗 ─
        val capsule = createOverlayComposeView {
            val gui by guiControl.state.collectAsState()
            val controlRunId = displayedRun?.runId ?: gui.ownerRunId
            val snapshot = virtualDisplayState.value
            val preview = androidx.compose.runtime.remember(snapshot.sessionId, snapshot.active) {
                if (snapshot.active) VirtualDisplayController.previewSource(snapshot.sessionId) else null
            }
            val displaySessions = controlRunId?.let(VirtualDisplayController::snapshotsForRun).orEmpty()
            val paused = gui.userPaused && gui.ownerRunId == controlRunId && !gui.accessibilityWaiting
            val pending = pendingVirtualTakeover.value != null && pendingVirtualTakeover.value == controlRunId
            val canPause = controlRunId != null && gui.ownerRunId == controlRunId && !gui.accessibilityWaiting
            val pauseRun = { requestPause(controlRunId) }
            val resumeRun = {
                if (canPause && !snapshot.userControlling && virtualOperation?.isActive != true) requestResume()
            }
            val stopRun = { requestStop(controlRunId) }
            val selectDisplay: (String) -> Unit = { chooseVirtualDisplaySession(controlRunId, it) }
            val takeover = { takeOverVirtualDisplay(controlRunId, snapshot) }
            val resume = { resumeVirtualDisplay(controlRunId, snapshot) }
            val move = { moveVirtualDisplay(controlRunId, snapshot) }
            val retry = { retryVirtualDisplay(controlRunId, snapshot) }
            if (fullVirtualPreview.value && snapshot.visible) {
                val colors = top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme
                VirtualDisplayStageSection(snapshot, displaySessions, colors.primary, paused, pending,
                    expandedPreview = true, preview = preview, onPause = pauseRun, onResume = resumeRun,
                    onTakeOver = takeover, onResumeAuto = resume, onTogglePreview = { setFullVirtualPreview(false) },
                    onMove = move, onRetry = retry, onSelectSession = selectDisplay, onGesture = ::dispatchVirtualGesture,
                    modifier = Modifier.fillMaxSize().padding(4.dp), onStop = stopRun, canPause = canPause)
                return@createOverlayComposeView
            }
            val supplementVoice by io.github.mangi.nexo.agent.voice.RunVoiceSupplement.state.collectAsState()
            AgentOverlayCapsule(
                state = state.value,
                expanded = capsuleExpanded.value,
                yielded = capsuleYielded.value,
                onToggleExpanded = ::toggleCapsule,
                onCollapsedSettled = ::onCapsuleCollapsedSettled,
                onPause = pauseRun,
                onResume = {
                    if (snapshot.userControlling) resumeVirtualDisplay(controlRunId, snapshot) else if (virtualOperation?.isActive != true) requestResume()
                },
                onStop = { requestStop(controlRunId) },
                onSupplementModeChange = ::setCapsuleInputMode,
                onSupplement = { requestSupplement(controlRunId, it) },
                voice = supplementVoice.takeIf { it.runId == controlRunId } ?: io.github.mangi.nexo.agent.voice.RunVoiceSupplementState(),
                onVoiceStart = { controlRunId?.let { io.github.mangi.nexo.agent.voice.RunVoiceSupplement.start(this, it) } },
                onVoiceFinish = { controlRunId?.let { io.github.mangi.nexo.agent.voice.RunVoiceSupplement.finish(this, it) } },
                onVoiceCancel = { controlRunId?.let { io.github.mangi.nexo.agent.voice.RunVoiceSupplement.cancel(this, it) } },
                virtualDisplay = snapshot,
                virtualDisplaySessions = displaySessions,
                onSelectVirtualDisplay = selectDisplay,
                onTakeOverVirtualDisplay = takeover,
                onResumeVirtualDisplay = resume,
                onEnlargeVirtualDisplay = { setFullVirtualPreview(true) },
                onMoveVirtualDisplay = move,
                onRetryVirtualDisplay = retry,
                onVirtualDisplayGesture = ::dispatchVirtualGesture,
                virtualDisplayPreview = preview,
                virtualDisplayPaused = paused,
                virtualDisplayTakeoverPending = pending,
                canPauseVirtualDisplay = canPause,
            )
        }
        val capsuleLp = capsuleLayoutParams()
        capsule.isFocusableInTouchMode = true
        capsule.setOnKeyListener { _, code, event ->
            if (code == KeyEvent.KEYCODE_BACK && fullVirtualPreview.value) {
                if (event.action == KeyEvent.ACTION_UP) setFullVirtualPreview(false)
                true
            } else false
        }
        capsule.keepScreenOn = keepScreenOn.value
        runCatching { wm.addView(capsule, capsuleLp) }.onFailure { throwable ->
            AndroidAgentLogger.warnThrottled("runtime_capsule_add_view_failed") {
                "Agent runtime capsule addView failed: type=${throwable.safeLogType()}"
            }
            return
        }
        capsuleView = capsule
        capsuleParams = capsuleLp
    }

    /**
     * 让路时同步切换触摸穿透：标志位立刻生效保证手势不被截走，视觉过渡交给胶囊内的动画。
     * 恢复时先淡入再收回触摸，两者顺序无关紧要，因为恢复发生在手势结束之后。
     */
    private fun setCapsuleYielded(yielded: Boolean) {
        if (!yielded) mainHandler.removeCallbacks(restoreCapsule)
        capsuleYielded.value = yielded
        val wm = windowManager ?: return
        val capsule = capsuleView ?: return
        val lp = capsuleParams ?: return
        val nextFlags = if (yielded) {
            lp.flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        } else {
            lp.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE.inv()
        }
        if (lp.flags == nextFlags) return
        lp.flags = nextFlags
        runCatching { wm.updateViewLayout(capsule, lp) }.onFailure { throwable ->
            AndroidAgentLogger.warnThrottled("runtime_capsule_clearance_failed") {
                "Agent runtime capsule clearance update failed: type=${throwable.safeLogType()}"
            }
        }
    }

    private fun toggleCapsule() {
        val expand = !capsuleExpanded.value
        // 先把窗口扩到展开档再开始动画；收起由胶囊在动画结束后回调 onCollapsedSettled 缩窗。
        if (expand) updateCapsuleWindowBounds(expanding = true)
        capsuleExpanded.value = expand
    }

    private fun onCapsuleCollapsedSettled() {
        if (!capsuleExpanded.value) {
            updateCapsuleWindowBounds(expanding = false)
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        updateCapsuleWindowBounds()
    }

    private fun updateCapsuleWindowBounds(expanding: Boolean = capsuleExpanded.value) {
        val snapshot = virtualDisplayState.value
        val vdVisible = snapshot.visible
        val focusable = capsuleSupplementFocusable.value
        val metrics = windowManager?.currentWindowMetrics
        val density = resources.displayMetrics.density
        val insets = metrics?.windowInsets?.getInsetsIgnoringVisibility(
            android.view.WindowInsets.Type.systemBars() or android.view.WindowInsets.Type.displayCutout())
        val screenW = metrics?.bounds?.width() ?: resources.displayMetrics.widthPixels
        val screenH = metrics?.bounds?.height() ?: resources.displayMetrics.heightPixels
        val usableW = ((screenW - (insets?.left ?: 0) - (insets?.right ?: 0)) / density).toInt().coerceAtLeast(1)
        val usableH = ((screenH - statusBarHeightPx() - (insets?.bottom ?: 0)) / density).toInt().coerceAtLeast(1)
        val full = fullVirtualPreview.value && vdVisible
        val ratio = snapshot.aspectRatio
        val stage = vdVisible && (full || expanding && !focusable)
        val widthDp = when {
            focusable && vdVisible && !full -> CAPSULE_MICRO_WINDOW_WIDTH_DP
            full -> (usableW - 16).coerceIn(1, 760)
            stage -> if (ratio > 1f) CAPSULE_LANDSCAPE_STAGE_WIDTH_DP else CAPSULE_PORTRAIT_STAGE_WIDTH_DP
            vdVisible -> CAPSULE_MICRO_WINDOW_WIDTH_DP
            else -> CAPSULE_WINDOW_WIDTH_DP
        }.coerceAtMost(usableW)
        val heightDp = when {
            full -> (usableH - 8).coerceAtLeast(1)
            focusable -> CAPSULE_SUPPLEMENT_HEIGHT_DP
            stage -> (((widthDp - 24).coerceAtLeast(1) / ratio).toInt() + 112)
                .coerceIn(170, CAPSULE_STAGE_HEIGHT_DP)
            expanding -> CAPSULE_CONTROLS_HEIGHT_DP
            else -> CAPSULE_COLLAPSED_HEIGHT_DP
        }.coerceAtMost(usableH)
        setCapsuleWindowSize(widthDp, heightDp)
    }

    private fun setCapsuleWindowSize(widthDp: Int, heightDp: Int) {
        val wm = windowManager ?: return
        val capsule = capsuleView ?: return
        val lp = capsuleParams ?: return
        val width = dpToPx(widthDp)
        val height = dpToPx(heightDp)
        val top = statusBarHeightPx()
        if (lp.width == width && lp.height == height && lp.y == top) return
        lp.y = top
        lp.width = width
        lp.height = height
        runCatching { wm.updateViewLayout(capsule, lp) }.onFailure { throwable ->
            AndroidAgentLogger.warnThrottled("runtime_capsule_resize_failed") {
                "Agent runtime capsule resize failed: type=${throwable.safeLogType()}"
            }
        }
    }

    private fun setFullVirtualPreview(open: Boolean) {
        if (open && !virtualDisplayState.value.visible) return
        fullVirtualPreview.value = open
        updateCapsuleWindowBounds()
        applyCapsuleFocus()
        removePreviewBack()
        if (open) capsuleView?.requestFocus()
        if (open && Build.VERSION.SDK_INT >= 33) {
            val view = capsuleView ?: return
            val dispatcher = view.findOnBackInvokedDispatcher()
            if (dispatcher != null) {
                val callback = OnBackInvokedCallback { setFullVirtualPreview(false) }
                runCatching { dispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_OVERLAY, callback) }
                    .onSuccess { previewBack = dispatcher to callback }
            } else view.requestFocus()
        }
    }

    private fun removePreviewBack() {
        val (dispatcher, callback) = previewBack ?: return
        previewBack = null
        runCatching { dispatcher.unregisterOnBackInvokedCallback(callback) }
    }

    private fun takeOverVirtualDisplay(runId: String?, snapshot: VirtualDisplaySnapshot) {
        val lease = snapshot.lease?.takeIf { it.ownerRunId == runId && snapshot.canTryInput } ?: return
        if (pendingVirtualTakeover.value != null || virtualOperation?.isActive == true) return
        val wasPaused = guiControl.state.value.userPaused
        if (!guiControl.pauseForUser(lease.ownerRunId)) return
        pendingVirtualTakeover.value = lease.ownerRunId
        virtualOperation = serviceScope.launch {
            try {
                val ready = kotlinx.coroutines.withTimeoutOrNull(4_000) {
                    guiControl.state.first { it.ownerRunId != runId || (it.userPaused && !it.accessibilityWaiting) }
                }
                if (ready != null && ready.ownerRunId == runId && ready.userPaused && !ready.accessibilityWaiting &&
                    virtualDisplayState.value.lease == lease && virtualDisplayState.value.canTryInput) {
                    val controlling = kotlinx.coroutines.withContext(Dispatchers.IO) {
                        VirtualDisplayController.setUserControlling(true, lease)
                    }
                    if (!controlling && !wasPaused && guiControl.state.value.ownerRunId == runId) requestResume()
                } else if (guiControl.state.value.ownerRunId == runId) {
                    if (!wasPaused) guiControl.resumeForUser()
                    virtualToast(io.github.mangi.nexo.R.string.vd_input_rejected)
                }
            } finally { pendingVirtualTakeover.value = null }
        }
    }

    private fun resumeVirtualDisplay(runId: String?, snapshot: VirtualDisplaySnapshot) {
        val lease = snapshot.lease?.takeIf { it.ownerRunId == runId } ?: return
        if (virtualOperation?.isActive == true) return
        virtualOperation = serviceScope.launch {
            val returned = kotlinx.coroutines.withContext(Dispatchers.IO) {
                VirtualDisplayController.setUserControlling(false, lease)
            }
            if (returned && guiControl.state.value.ownerRunId == runId) requestResume()
            else if (!returned) virtualToast(io.github.mangi.nexo.R.string.vd_input_rejected)
        }
    }

    private fun dispatchVirtualGesture(target: VirtualDisplayGestureTarget, x1: Float, y1: Float, x2: Float, y2: Float,
        swipeMs: Int?, longPress: Boolean) {
        if (!target.matches(virtualDisplayState.value) || virtualOperation?.isActive == true) return
        // Admission must not wait on the session lock on the composition/UI thread.
        serviceScope.launch(Dispatchers.IO) {
            val accepted = VirtualDisplayController.dispatchUserGesture(target, x1, y1, x2, y2, swipeMs, longPress) { action ->
                guiControl.withUserAction(target.lease.ownerRunId, block = action)
            }
            if (!accepted) mainHandler.post { virtualToast(io.github.mangi.nexo.R.string.vd_input_rejected) }
        }
    }

    private fun moveVirtualDisplay(runId: String?, snapshot: VirtualDisplaySnapshot) {
        val lease = snapshot.lease?.takeIf { it.ownerRunId == runId } ?: return
        val resumeOnFailure = !snapshot.userControlling && !guiControl.state.value.userPaused
        if (virtualOperation?.isActive == true || !guiControl.pauseForUser(lease.ownerRunId)) return
        virtualOperation = serviceScope.launch {
            val moved = kotlinx.coroutines.withContext(Dispatchers.IO) {
                var result = false
                val admitted = guiControl.withUserAction(lease.ownerRunId) {
                    result = VirtualDisplayController.handoffToMainDisplay(this@AgentRuntimeService, lease = lease)
                }
                admitted && result
            }
            if (moved) {
                if (fullVirtualPreview.value) setFullVirtualPreview(false)
                // The user moved the app, not the Agent's tool authority. Resume only on a later explicit request.
            } else {
                val current = VirtualDisplayController.snapshotForRun(lease.ownerRunId)
                if (resumeOnFailure && current?.failureReason != "HANDOFF_UNCONFIRMED" && guiControl.state.value.ownerRunId == runId) requestResume()
                virtualToast(if (current?.failureReason == "HANDOFF_UNCONFIRMED") io.github.mangi.nexo.R.string.vd_move_unknown
                    else io.github.mangi.nexo.R.string.vd_move_unavailable)
            }
        }
    }

    private fun retryVirtualDisplay(runId: String?, snapshot: VirtualDisplaySnapshot) {
        val owner = runId?.takeIf { it == snapshot.ownerRunId } ?: return
        val wasPaused = guiControl.state.value.userPaused
        if (virtualOperation?.isActive == true || !guiControl.pauseForUser(owner)) return
        virtualOperation = serviceScope.launch {
            val success = kotlinx.coroutines.withContext(Dispatchers.IO) {
                var retried = false
                val admitted = guiControl.withUserAction(owner) {
                    retried = VirtualDisplayController.retry(this@AgentRuntimeService, owner, snapshot.sessionId)
                }
                admitted && retried
            }
            if (!wasPaused && guiControl.state.value.ownerRunId == owner) requestResume()
            if (!success) virtualToast(io.github.mangi.nexo.R.string.vd_unavailable)
        }
    }

    private fun virtualToast(message: Int) {
        if (!destroyed) android.widget.Toast.makeText(this, message, android.widget.Toast.LENGTH_SHORT).show()
    }

    private fun chooseVirtualDisplaySession(controlRunId: String?, sessionId: String) {
        val runId = controlRunId?.takeIf(String::isNotBlank) ?: return
        val before = virtualDisplayState.value.lease?.takeIf { it.ownerRunId == runId } ?: return
        val alreadyPaused = guiControl.state.value.userPaused || virtualDisplayState.value.userControlling
        if (virtualOperation?.isActive == true || !guiControl.pauseForUser(runId)) return
        virtualOperation = serviceScope.launch {
            val chosen = kotlinx.coroutines.withContext(Dispatchers.IO) {
                var result: VirtualDisplaySnapshot? = null
                guiControl.withUserAction(runId) {
                    if (VirtualDisplayController.validate(before)) {
                        VirtualDisplayController.setUserControlling(false, before)
                        val lease = VirtualDisplayController.chooseSession(runId, sessionId)
                        result = VirtualDisplayController.snapshotFor(lease)
                    }
                }
                result
            }
            if (chosen != null && guiControl.state.value.ownerRunId == runId) virtualDisplayState.value = chosen
            else virtualToast(io.github.mangi.nexo.R.string.vd_input_rejected)
            if (!alreadyPaused && guiControl.state.value.ownerRunId == runId) requestResume()
        }
    }

    private fun showResultCard(wm: WindowManager) {
        if (resultCardView != null) return
        val card = createOverlayComposeView {
            val resultRun = displayedRun
            AgentResultCard(
                state = state.value,
                onClose = { dismissResult(resultRun) },
                onOpenNexo = { openNexoFromResult(resultRun) },
                hasVirtualDisplayApp = virtualDisplayState.value.active &&
                    virtualDisplayState.value.packageName.isNotBlank(),
                onOpenVirtualApp = {
                    val runId = resultRun?.runId.orEmpty()
                    val preview = virtualDisplayState.value
                    if (runId.isNotBlank() && preview.previewOwnerRunId == runId && virtualOperation?.isActive != true) {
                        virtualOperation = serviceScope.launch {
                            val moved = kotlinx.coroutines.withContext(Dispatchers.IO) {
                                var done = false
                                guiControl.withIdleUserAction {
                                    val lease = VirtualDisplayController.claimLease(runId, preview.sessionId)
                                    if (lease != null) {
                                        try { done = VirtualDisplayController.handoffToMainDisplay(this@AgentRuntimeService, lease = lease) }
                                        finally { if (!done) VirtualDisplayController.releaseLease(lease) }
                                    }
                                }
                                done
                            }
                            if (moved) dismissResult(resultRun) else virtualToast(io.github.mangi.nexo.R.string.vd_move_unavailable)
                        }
                    }
                },
            )
        }
        val lp = resultCardLayoutParams()
        runCatching { wm.addView(card, lp) }.onFailure { throwable ->
            AndroidAgentLogger.warnThrottled("runtime_result_card_add_view_failed") {
                "Agent runtime result card addView failed: type=${throwable.safeLogType()}"
            }
            return
        }
        resultCardView = card
        resultCardParams = lp
        registerResultCardBack(card)
        card.requestFocus()
    }

    /**
     * 结果卡片是任务结束后的停留界面，系统返回应先关闭它，而不是退回底下的应用。
     * 窗口需可获焦才能收到返回；卡片外仍是 FLAG_NOT_TOUCH_MODAL，触摸照常穿透到下层。
     */
    /**
     * 回到 Nexo 本体并定位到本次任务的会话。卡片窗口可见时属于前台可见的用户操作，
     * 允许从服务启动 Activity；启动失败时保留卡片，不让用户丢失结果。
     */
    private fun openNexoFromResult(run: RuntimeRunRegistry.Run?) {
        val handoff = run?.request?.handoff
        val conversationId = handoff
            ?.takeIf { it.source == AgentRuntimeWire.AGENT_UI_HANDOFF_SOURCE }
            ?.let { AgentUiHandoffPayload.from(it.payload).conversationId }
            ?.takeIf(String::isNotBlank)
        val archive = handoff
            ?.takeIf { it.source != AgentRuntimeWire.AGENT_UI_HANDOFF_SOURCE }
            ?.let { item -> AgentExternalArchivePayload.from(item.payload)?.conversationKey?.let { item.source to it } }
        val intent = NexoUiContract.launchIntent(this)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .apply {
                when {
                    conversationId != null -> {
                        action = NexoUiContract.ACTION_OPEN_CONVERSATION_ID
                        putExtra(NexoUiContract.EXTRA_CONVERSATION_ID, conversationId)
                    }
                    archive != null -> {
                        action = NexoUiContract.ACTION_OPEN_ARCHIVED_CONVERSATION
                        putExtra(NexoUiContract.EXTRA_HANDOFF_SOURCE, archive.first)
                        putExtra(NexoUiContract.EXTRA_CONVERSATION_KEY, archive.second)
                    }
                }
            }
        val options = ActivityOptions.makeBasic().apply {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                pendingIntentBackgroundActivityStartMode = if (Build.VERSION.SDK_INT >= 36) {
                    ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOW_IF_VISIBLE
                } else {
                    @Suppress("DEPRECATION")
                    ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                }
            }
        }
        val launched = runCatching {
            PendingIntent.getActivity(
                this, RESULT_OPEN_REQUEST_CODE, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            ).send(this, 0, null, null, null, null, options.toBundle())
        }
        if (launched.isFailure) {
            AndroidAgentLogger.warn("Agent runtime result open failed: type=${launched.exceptionOrNull()?.safeLogType()}")
            return
        }
        dismissResult(run)
    }

    private fun dismissResult(run: RuntimeRunRegistry.Run?) {
        if (run != null && displayedRun === run && lastGuiOwnerRunId == run.runId &&
            guiControl.state.value.ownerRunId == null && !guiControl.state.value.userPaused) dismissAndStop()
    }

    private fun registerResultCardBack(view: View) {
        unregisterResultCardBack()
        val dispatcher = view.findOnBackInvokedDispatcher() ?: run {
            AndroidAgentLogger.warn("Agent runtime result card back dispatcher unavailable")
            return
        }
        val resultRun = displayedRun
        val callback = OnBackInvokedCallback { dismissResult(resultRun) }
        dispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_OVERLAY, callback)
        resultCardBack = dispatcher to callback
    }

    private fun unregisterResultCardBack() {
        val (dispatcher, callback) = resultCardBack ?: return
        resultCardBack = null
        runCatching { dispatcher.unregisterOnBackInvokedCallback(callback) }
    }

    private fun createOverlayComposeView(content: @Composable () -> Unit): ComposeView =
        ComposeView(overlayContext()).apply {
            setViewTreeLifecycleOwner(this@AgentRuntimeService)
            setViewTreeSavedStateRegistryOwner(this@AgentRuntimeService)
            setContent {
                val appearance by AppearanceSettingsRepository.settingsFlow()
                    .collectAsState(initial = AppearanceSettings())
                RuntimeThemeHost.Content(appearance = appearance) {
                    // 部分 ROM 会给 TYPE_ACCESSIBILITY_OVERLAY 分配软件 Canvas；Miuix 的
                    // RuntimeShader 只检查系统版本，因此系统浮层统一使用其普通圆角回退。
                    CompositionLocalProvider(LocalSquircleEnabled provides false) {
                        content()
                    }
                }
            }
        }

    /**
     * 胶囊窗口使用固定宽度与分档高度，动画只在窗口内进行。
     * WRAP_CONTENT 会让每一帧的尺寸变化都触发 WindowManager 重新布局整个窗口，这是卡顿的来源；
     * 但窗口内透明区域同样会吞掉触摸（包括 Agent 自己注入的点击），所以高度只在需要时扩大：
     * 展开前先扩到目标档，收起动画结束后再缩回，见 [setCapsuleWindowHeight]。
     */
    private fun capsuleLayoutParams(): WindowManager.LayoutParams =
        WindowManager.LayoutParams(
            dpToPx(if (virtualDisplayState.value.visible) CAPSULE_MICRO_WINDOW_WIDTH_DP else CAPSULE_WINDOW_WIDTH_DP),
            dpToPx(CAPSULE_COLLAPSED_HEIGHT_DP),
            overlayType(),
            WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            // 贴在状态栏下方居中：远离多数应用的主要点击区，也和系统胶囊、流体云的位置习惯一致。
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = statusBarHeightPx()
            windowAnimations = 0
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
        }

    private fun statusBarHeightPx(): Int {
        val metrics = (overlayContext().getSystemService(Context.WINDOW_SERVICE) as? WindowManager)
            ?.currentWindowMetrics ?: return dpToPx(28)
        return metrics.windowInsets
            .getInsetsIgnoringVisibility(android.view.WindowInsets.Type.statusBars() or android.view.WindowInsets.Type.displayCutout())
            .top
            .takeIf { it > 0 } ?: dpToPx(28)
    }

    private fun resultCardLayoutParams(): WindowManager.LayoutParams =
        WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            resultCardWindowHeightPx(),
            overlayType(),
            WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            // 半屏底部居中，窗口外触摸穿透
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            x = 0
            y = 0
            softInputMode = WindowManager.LayoutParams.SOFT_INPUT_ADJUST_PAN
        }

    private fun overlayType(): Int =
        // 无障碍服务可用时用 TYPE_ACCESSIBILITY_OVERLAY（免 SYSTEM_ALERT_WINDOW 权限，且截图
        // filterValidWindows 可过滤）；需用无障碍服务 context 创建，否则 BadTokenException
        if (AgentAccessibilityService.current() != null)
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
        else
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY

    private fun overlayContext(): Context =
        AgentAccessibilityService.current() ?: this

    @Suppress("DEPRECATION")
    private fun glowLayoutParams(): WindowManager.LayoutParams {
        // 真实屏幕高度（含状态栏 + 导航栏），MATCH_PARENT 在部分设备不含系统栏
        val realHeight = runCatching {
            val point = android.graphics.Point()
            @Suppress("DEPRECATION")
            windowManager?.defaultDisplay?.getRealSize(point)
            point.y
        }.getOrDefault(WindowManager.LayoutParams.MATCH_PARENT)
        return WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            realHeight,
            overlayType(),
            WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED or
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            // 全屏覆盖（含状态栏/导航栏），触摸穿透不拦截页面操作；
            // TYPE_ACCESSIBILITY_OVERLAY 让 takeScreenshotOfWindow 过滤掉，对 Agent 透明
            gravity = Gravity.TOP or Gravity.START
            x = 0
            y = 0
            // 非应用窗口默认按系统栏与挖孔收缩窗口框，光带画出的圆角就会整体下移，和物理屏幕角错位。
            // 显式不避让任何 inset，窗口原点才与屏幕原点重合，Display 上报的圆角半径才对得上。
            setFitInsetsTypes(0)
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        }
    }

    /**
     * 屏幕四角的物理圆角半径。光效窗口覆盖整屏，直接取 Display 上报的值；
     * 部分 ROM 不上报时用 0，兜底按常见大圆角机型估一个保守值，宁可略小也不让光带越出屏幕。
     */
    private fun screenCornerRadii(): ScreenCornerRadii {
        val display = (overlayContext().getSystemService(Context.DISPLAY_SERVICE) as? android.hardware.display.DisplayManager)
            ?.getDisplay(android.view.Display.DEFAULT_DISPLAY)
        val fallback = dpToPx(FALLBACK_SCREEN_CORNER_DP).toFloat()
        fun radius(position: Int): Float = safeScreenCornerRadius(fallback) {
            display?.getRoundedCorner(position)?.radius
        }
        return ScreenCornerRadii(
            topLeft = radius(android.view.RoundedCorner.POSITION_TOP_LEFT),
            topRight = radius(android.view.RoundedCorner.POSITION_TOP_RIGHT),
            bottomRight = radius(android.view.RoundedCorner.POSITION_BOTTOM_RIGHT),
            bottomLeft = radius(android.view.RoundedCorner.POSITION_BOTTOM_LEFT),
        )
    }

    private fun setCapsuleInputMode(focusable: Boolean) {
        capsuleSupplementFocusable.value = focusable
        updateCapsuleWindowBounds()
        applyCapsuleFocus()
    }

    private fun applyCapsuleFocus() {
        val wm = windowManager ?: return
        val capsule = capsuleView ?: return
        val lp = capsuleParams ?: return
        val nextFlags = if (capsuleSupplementFocusable.value || fullVirtualPreview.value) {
            lp.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
        } else {
            lp.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        }
        if (lp.flags == nextFlags) return
        lp.flags = nextFlags
        runCatching { wm.updateViewLayout(capsule, lp) }.onFailure { throwable ->
            AndroidAgentLogger.warnThrottled("runtime_capsule_focus_update_failed") {
                "Agent runtime capsule focus update failed: type=${throwable.safeLogType()}"
            }
        }
    }

    private fun resultCardWindowHeightPx(): Int =
        (resources.displayMetrics.heightPixels * RESULT_CARD_HEIGHT_RATIO).toInt()

    private fun dpToPx(dp: Int): Int =
        (dp * resources.displayMetrics.density).toInt()

    private fun enterFinalState(finalState: AgentOverlayState) {
        state.value = finalState

        val run = displayedRun
        if (AgentOverlayVisibilityPolicy.shouldShowResultCard(
                hasExecutedForegroundTool = run?.hasExecutedForegroundTool == true,
                handoffSource = run?.request?.handoff?.source,
                nexoUiInForeground = NexoUiPresence.isForeground,
            )
        ) {
            // 撤掉胶囊和边缘光，改显半屏结果卡片；无交互时由卡片自身延时退场并回调关闭
            capsuleExpanded.value = false
            removeAmbientWindows()
            if (windowManager == null && (AgentAccessibilityService.current() != null || Settings.canDrawOverlays(this))) {
                windowManager = overlayContext().getSystemService(Context.WINDOW_SERVICE) as? WindowManager
            }
            windowManager?.let(::showResultCard) ?: dismissAndStop()
            mainHandler.removeCallbacksAndMessages(hideToken)
        } else {
            dismissAndStop()
        }
    }

    private fun removeAmbientWindows() {
        fullVirtualPreview.value = false
        removePreviewBack()
        mainHandler.removeCallbacks(restoreCapsule)
        capsuleYielded.value = false
        capsuleView?.keepScreenOn = false
        capsuleView?.let { view -> runCatching { windowManager?.removeView(view) } }
        glowView?.let { view -> runCatching { windowManager?.removeView(view) } }
        capsuleView = null
        glowView = null
        capsuleParams = null
        glowParams = null
    }

    private fun dismissAndStop() {
        // stopSelf 不会销毁仍被客户端绑定的服务；窗口关闭后不再保留完整请求与结果历史。
        val dismissedRunId = displayedRun?.runId
        displayedRun?.completedContext = null
        displayedRun = null
        dismissedRunId?.let(VirtualDisplayController::selectRun)
        removeOverlayWindows()
        if (runs.all().isEmpty() && !guiControl.state.value.userPaused) {
            VirtualDisplayController.releaseAll(this)
            stopSelf()
        }
    }

    private fun removeOverlayWindows() {
        fullVirtualPreview.value = false
        removePreviewBack()
        mainHandler.removeCallbacksAndMessages(hideToken)
        mainHandler.removeCallbacks(restoreCapsule)
        capsuleYielded.value = false
        capsuleView?.keepScreenOn = false
        unregisterResultCardBack()
        resultCardView?.let { view -> runCatching { windowManager?.removeView(view) } }
        capsuleView?.let { view -> runCatching { windowManager?.removeView(view) } }
        glowView?.let { view -> runCatching { windowManager?.removeView(view) } }
        resultCardView = null
        capsuleView = null
        glowView = null
        resultCardParams = null
        capsuleParams = null
        glowParams = null
        windowManager = null
    }

    private fun externalHandoffSource(uid: Int): String? {
        val packages = runCatching { packageManager.getPackagesForUid(uid) }.getOrNull().orEmpty()
        return packages.filter { it in ModuleConfig.AGENT_RUNTIME_ENTRY_PACKAGES }.singleOrNull()?.let { caller ->
            when (caller) {
                ModuleConfig.XIAOAI_PACKAGE -> "xiaoai"
                ModuleConfig.BREENO_PACKAGE -> "breeno"
                else -> null
            }
        }
    }

    private fun currentRuntimePermissions(): AgentRuntimePolicy.Permissions =
        AgentRuntimePolicy.permissions(
            Prefs.localAgentPreferences()
        )

    companion object {
        // A Service instance can be recreated in the same process while old work is draining.
        // Keep the same admission fences until those workers settle.
        private val processRuns = RuntimeRunRegistry()

        @Volatile
        private var activeInstance: AgentRuntimeService? = null

        // 只投影到 App 与 GUI 浮层的现有窗口，窗口不可见时由系统恢复息屏。
        private val keepScreenOnState = MutableStateFlow(false)
        val keepScreenOn = keepScreenOnState.asStateFlow()

        internal fun onQuietGuiAction(action: RunProgressPresentation.GuiAction) {
            val instance = activeInstance ?: return
            val state = instance.guiControl.state.value
            val run = state.ownerRunId?.let(instance.runs::get) ?: instance.displayedRun?.takeIf { state.userPaused }
            if (run?.runId != action.runId || !run.request.quietProgress || action.resume != state.userPaused) return
            if (action.resume) {
                if (instance.virtualOperation?.isActive == true) return
                val snapshot = instance.virtualDisplayState.value
                if (snapshot.userControlling) instance.resumeVirtualDisplay(run.runId, snapshot) else instance.requestResume()
            } else instance.requestPause(run.runId)
        }

        internal fun onNexoUiVisibilityChanged() {
            val instance = activeInstance ?: return
            instance.mainHandler.post { instance.handleNexoUiVisibilityChanged() }
        }

        private const val ACTION_KEEP_ALIVE = "io.github.mangi.nexo.agent.runtime.KEEP_ALIVE"
        private const val HIDE_DELAY_MS = 2_500L
        private const val RESULT_REVIEW_DELAY_MS = 120_000L
        private const val RESULT_CARD_HEIGHT_RATIO = 0.5f
        private const val RESULT_OPEN_REQUEST_CODE = 1108
        private const val CAPSULE_WINDOW_WIDTH_DP = 272
        private const val CAPSULE_MICRO_WINDOW_WIDTH_DP = 290
        private const val CAPSULE_PORTRAIT_STAGE_WIDTH_DP = 234
        private const val CAPSULE_LANDSCAPE_STAGE_WIDTH_DP = 540
        private const val CAPSULE_COLLAPSED_HEIGHT_DP = 68
        private const val CAPSULE_CONTROLS_HEIGHT_DP = 124
        private const val CAPSULE_STAGE_HEIGHT_DP = 524
        private const val CAPSULE_SUPPLEMENT_HEIGHT_DP = 260
        /** 注入点击只是一个点，目标控件常贴着胶囊边缘，判定范围向外多留一点。 */
        private const val CAPSULE_CLEARANCE_SLOP_DP = 8
        private const val FALLBACK_SCREEN_CORNER_DP = 28
        private const val MAX_ARCHIVED_USER_IMAGE_PREVIEWS = 4
    }

    private class RuntimeConfigUnavailableException : IllegalStateException()
}
