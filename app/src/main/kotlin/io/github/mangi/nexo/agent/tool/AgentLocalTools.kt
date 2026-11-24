package io.github.mangi.nexo.agent.tool

import android.content.Context
import android.graphics.Rect
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.SystemClock
import android.view.Display
import io.github.mangi.nexo.NexoApp
import io.github.mangi.nexo.agent.accessibility.AgentAccessibilityService
import io.github.mangi.nexo.agent.browser.AgentBrowserSession
import io.github.mangi.nexo.agent.device.DeviceControlUnavailableException
import io.github.mangi.nexo.agent.device.RootAccess
import io.github.mangi.nexo.agent.device.RootShellDeviceController
import io.github.mangi.nexo.agent.device.BoundedRootCommandExecutor
import io.github.mangi.nexo.agent.model.AgentModelClient
import io.github.mangi.nexo.agent.model.AgentHttpClient
import io.github.mangi.nexo.agent.device.LocalNetworkPermission
import io.github.mangi.nexo.agent.web.AgentWebTools
import io.github.mangi.nexo.agent.web.WebHttpTransport
import io.github.mangi.nexo.agent.model.AgentScreenObservationContract
import io.github.mangi.nexo.agent.model.AgentSensitiveToolPolicy
import io.github.mangi.nexo.agent.model.AgentTerminalToolCatalog
import io.github.mangi.nexo.agent.model.AgentFileToolCatalog
import io.github.mangi.nexo.agent.workflow.WorkflowToolExecutor
import io.github.mangi.nexo.agent.overlay.AgentHapticFeedback
import io.github.mangi.nexo.agent.overlay.AgentOverlayClearance
import io.github.mangi.nexo.agent.overlay.GestureIndicator
import io.github.mangi.nexo.agent.runtime.AgentAppContext
import io.github.mangi.nexo.agent.runtime.AgentRunCancelledException
import io.github.mangi.nexo.agent.runtime.GuiControlCoordinator
import io.github.mangi.nexo.agent.virtualdisplay.CanvasRoutingPolicy
import io.github.mangi.nexo.agent.virtualdisplay.VirtualDisplayController
import io.github.mangi.nexo.agent.virtualdisplay.VirtualDisplayLease
import io.github.mangi.nexo.agent.virtualdisplay.VirtualDisplayLaunchResult
import io.github.mangi.nexo.agent.virtualdisplay.VirtualDisplayReadiness
import io.github.mangi.nexo.agent.virtualdisplay.VirtualDisplaySnapshot
import io.github.mangi.nexo.agent.skill.SkillCompatibilityChecker
import io.github.mangi.nexo.agent.skill.SkillIndexService
import io.github.mangi.nexo.agent.skill.SkillInstallErrorCode
import io.github.mangi.nexo.agent.skill.SkillInstallResult
import io.github.mangi.nexo.agent.skill.SkillLoader
import io.github.mangi.nexo.agent.skill.SkillPackageInstaller
import io.github.mangi.nexo.agent.skill.SkillParser
import io.github.mangi.nexo.agent.skill.SkillResourceReader
import io.github.mangi.nexo.agent.skill.SkillResourceReadResult
import io.github.mangi.nexo.agent.skill.GitHubSkillRepositoryParser
import io.github.mangi.nexo.agent.skill.GitHubSkillInspection
import io.github.mangi.nexo.agent.skill.GitHubSkillRepository
import io.github.mangi.nexo.agent.skill.GitHubSkillSourceException
import io.github.mangi.nexo.agent.skill.PublicGitHubSkillSource
import io.github.mangi.nexo.agent.terminal.TerminalExecutionContext
import io.github.mangi.nexo.agent.terminal.DetachedTaskSupervisor
import io.github.mangi.nexo.agent.terminal.LinuxEnvironmentPaths
import io.github.mangi.nexo.agent.terminal.terminalEnvironment
import io.github.mangi.nexo.agent.terminal.RootShellTerminalController
import io.github.mangi.nexo.agent.terminal.SharedFolderMounts
import io.github.mangi.nexo.config.Prefs
import io.github.mangi.nexo.core.AgentLogger
import io.github.mangi.nexo.core.HookSupport
import io.github.mangi.nexo.data.repository.AgentMemoryException
import io.github.mangi.nexo.data.repository.AgentMemoryMutation
import io.github.mangi.nexo.data.repository.AgentMemoryRepository
import io.github.mangi.nexo.data.repository.AgentMemoryWriteResult
import io.github.zhh_lgtm.nexo.memory.AgentMemoryScope
import io.github.zhh_lgtm.nexo.memory.LayeredMemoryDocument
import io.github.zhh_lgtm.nexo.memory.MemoryLayer
import io.github.mangi.nexo.agent.terminal.LinuxEnvironmentSettingsRepository
import io.github.mangi.nexo.data.repository.WebToolsSettingsRepository
import io.github.mangi.nexo.fork.tasks.AgentScheduleKind
import io.github.mangi.nexo.fork.tasks.AgentScheduleRule
import io.github.mangi.nexo.fork.tasks.AgentSelfSchedulePolicy
import io.github.mangi.nexo.fork.tasks.AgentTaskDatabase
import io.github.mangi.nexo.fork.tasks.AgentTaskDraft
import io.github.mangi.nexo.fork.tasks.AgentTaskRepository
import io.github.mangi.nexo.fork.tasks.AgentTaskRunKind
import io.github.mangi.nexo.fork.tasks.MissedRunPolicy
import io.github.mangi.nexo.fork.tasks.AgentTaskWorkScheduler
import io.github.mangi.nexo.agent.learning.AgentLearningFeedback
import io.github.mangi.nexo.agent.learning.AgentLearningFeedbackStore
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import org.json.JSONArray
import org.json.JSONObject
import kotlinx.coroutines.runBlocking

internal class AgentLocalTools(
    private val context: Context,
    private val logger: AgentLogger,
    private val browserRunId: String = "",
    executionSelection: io.github.mangi.nexo.agent.terminal.LinuxExecutionSelection? = null,
    private val browserToolsEnabled: () -> Boolean = {
        Prefs.isEnabled(Prefs.Keys.AGENT_BROWSER_TOOLS)
    },
    private val terminalToolsEnabled: () -> Boolean = {
        Prefs.isEnabled(Prefs.Keys.AGENT_TERMINAL_TOOLS)
    },
    private val deviceDirectToolsEnabled: () -> Boolean = {
        Prefs.isEnabled(Prefs.Keys.AGENT_DEVICE_DIRECT_TOOLS)
    },
    private val deviceSensitiveReadToolsEnabled: () -> Boolean = {
        Prefs.isEnabled(Prefs.Keys.AGENT_DEVICE_SENSITIVE_READ_TOOLS)
    },
    private val deviceSensitiveActionToolsEnabled: () -> Boolean = {
        Prefs.isEnabled(Prefs.Keys.AGENT_DEVICE_SENSITIVE_ACTION_TOOLS)
    },
    private val memoryToolsEnabled: () -> Boolean = {
        runBlocking { AgentMemoryRepository.isEnabled() }
    },
    private val memoryWritable: Boolean = true,
    private val memoryScope: AgentMemoryScope = AgentMemoryScope.GLOBAL,
    private val projectMemoryScope: AgentMemoryScope? = null,
    private val runMemoryScope: AgentMemoryScope? = null,
    private val workflowScopeId: String? = null,
    private val artifactSubjectType: String? = null,
    private val artifactSubjectId: String? = workflowScopeId,
    private val screenshotExcludedPackages: () -> Set<String> = { emptySet() },
    private val screenObservationProvider: (
        (AgentScreenObservationContract.Options) -> RootShellDeviceController.Observation
    )? = null,
    private val beforeGuiAcquisition: (String) -> ToolExecutionDecision = { ToolExecutionDecision.Allow },
    private val accessibilityDisconnectCount: () -> Int = {
        io.github.mangi.nexo.agent.accessibility.AgentAccessibilityHealth.history.value.disconnectCount
    },
    private val beforeToolExecution: (String) -> ToolExecutionDecision = {
        ToolExecutionDecision.Allow
    },
    private val skillIndexService: SkillIndexService? = null,
    private val skillLoader: SkillLoader? = null,
    private val skillResourceReader: SkillResourceReader? = null,
    private val githubSkillSource: PublicGitHubSkillSource? = null,
    private val skillPackageInstaller: SkillPackageInstaller? = null,
    runAvailableSkillIds: Set<String> = emptySet(),
    pendingSkillConflict: PendingSkillConflictCapability? = null,
    private val rootAvailable: () -> Boolean = { RootAccess.isGranted },
    private val virtualDisplayEnabled: () -> Boolean = {
        Prefs.isEnabled(Prefs.Keys.AGENT_VIRTUAL_DISPLAY_ENABLED)
    },
    private val lsposedAvailable: () -> Boolean = { NexoApp.serviceInstance != null },
    private val guiControl: GuiControlCoordinator.RunControl? = null,
    browserSession: AgentBrowserSession? = null,
    private val automationWritesAllowed: () -> Boolean = { true },
    private val projectWorkspace: io.github.mangi.nexo.fork.projects.ProjectWorkspace? = null,
) : AgentModelClient.ToolExecutor, AutoCloseable {

    private val closed = AtomicBoolean(false)
    @Volatile
    private var activeDisplayId: Int = Display.DEFAULT_DISPLAY
    private val ownedDisplayLeases = ConcurrentHashMap<String, VirtualDisplayLease>()
    @Volatile
    private var activeDisplayLease: VirtualDisplayLease? = null
        set(value) {
            field = value
            if (value != null) ownedDisplayLeases[value.sessionId] = value
        }
    private class DisplayRoutingException : IllegalStateException("虚拟屏已断开；本次未操作主屏，请重新打开目标应用并观察")
    private class DisplayOwnedByAnotherRunException : IllegalStateException(
        "虚拟屏正由另一个运行使用；本次未操作屏幕，请等待该运行结束或由用户释放。",
    )
    private val browserSessionRef = lazy { browserSession ?: AgentBrowserSession() }
    private val deviceController = RootShellDeviceController(
        logger,
        screenshotExcludedPackages,
        rootAvailable,
    )
    private val rootCommandExecutor = BoundedRootCommandExecutor(logger, rootAvailable = rootAvailable)
    private val structuredDeviceTools = AgentStructuredDeviceTools(
        context = context,
        logger = logger,
        root = rootCommandExecutor,
        rootAvailable = rootAvailable,
        foregroundAction = ::executeForegroundIntent,
    )
    private val imageTools = AgentImageTools(context, rootCommandExecutor, rootAvailable)
    private val webTools = AgentWebTools(
        transport = WebHttpTransport(AgentHttpClient.client),
        localNetworkAccess = { LocalNetworkPermission.accessState(context).name.lowercase(Locale.ROOT) },
        runtimeConfig = { runBlocking { WebToolsSettingsRepository.resolveRuntimeConfig(context) } },
    )
    private val linuxLimits = io.github.mangi.nexo.agent.terminal.LinuxExecutionSettings.read(context)
    private val selectedLinux = executionSelection ?: LinuxEnvironmentSettingsRepository.current(context).let { distribution ->
        io.github.mangi.nexo.agent.terminal.LinuxExecutionSelection(distribution, LinuxEnvironmentSettingsRepository.backend(context, distribution))
    }
    val terminalExecutionContext = selectedLinux.distribution.terminalEnvironment.let { environment ->
        TerminalExecutionContext(
            linuxEnvironment = environment,
            linuxRootfsPath = LinuxEnvironmentPaths.rootfsDir(context, selectedLinux.distribution, selectedLinux.backend).absolutePath,
            sharedMounts = SharedFolderMounts.current(),
            userWorkspacePath = projectWorkspace?.binding?.hostPath ?: io.github.mangi.nexo.agent.terminal.TerminalRuntime.userWorkspacePath,
            workspaceBinding = projectWorkspace?.binding,
            limits = linuxLimits,
        )
    }
    private val shellSupervisor = io.github.mangi.nexo.agent.terminal.ShellProcessSupervisor(workspacePath = projectWorkspace?.binding?.hostPath, linuxLimits = linuxLimits)
    private val terminalController = RootShellTerminalController(
        logger = logger,
        rootAvailable = rootAvailable,
        processSupervisor = shellSupervisor,
        linuxMemoryPressure = { io.github.mangi.nexo.agent.terminal.LinuxExecutionSettings.memoryPressure(context) },
        executionContext = terminalExecutionContext,
        backgroundJobs = io.github.mangi.nexo.agent.terminal.TerminalRuntime.backgroundJobs(context),
        detachedSupervisor = DetachedTaskSupervisor(
            logger = logger,
            recordsFile = DetachedTaskSupervisor.defaultRecordsFile(context),
            linuxRootfsPath = terminalExecutionContext.linuxRootfsPath,
            linuxSharedMountsProvider = { SharedFolderMounts.current() },
            rootAvailable = rootAvailable,
            workspacePath = projectWorkspace?.binding?.hostPath,
            linuxLimits = linuxLimits,
        ),
        linuxSharedMountsProvider = { SharedFolderMounts.current() },
    )

    private val publishedObservation = AtomicReference(PublishedObservation())
    fun linuxHost(directory: io.github.zhh_lgtm.nexo.application.api.CapabilityDirectory) =
        io.github.mangi.nexo.agent.terminal.LinuxRunHost.binding(terminalExecutionContext, linuxLimits, directory,
            closed::get, rootAvailable, terminalController::sessionEnvironment, activeProcesses = shellSupervisor::activeProcessCount)
    private val observationPlanner = AgentObservationPlanner()
    private val runAvailableSkillIds = runAvailableSkillIds
        .mapTo(mutableSetOf(), SkillParser::normalizeSkillLookup)
    private val mutatedSkillIds = ConcurrentHashMap.newKeySet<String>()
    private val skillTreeMutationUncertain = AtomicBoolean(false)
    private val pendingSkillConflict = AtomicReference(pendingSkillConflict)
    private val inspectedGitHubSnapshots =
        ConcurrentHashMap<String, GitHubInspectionSnapshot>()

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        publishedObservation.set(PublishedObservation())
        if (browserSessionRef.isInitialized()) browserSessionRef.value.interruptAgentAction(browserRunId)
        webTools.close()
        terminalController.interruptAll()
        deviceController.close()
        // A late close of an old executor must not drop a newer session of the same Run.
        VirtualDisplayController.releaseLease(activeDisplayLease)
        ownedDisplayLeases.values.forEach(VirtualDisplayController::releaseLease)
        ownedDisplayLeases.clear()
        activeDisplayLease = null
        rootCommandExecutor.close()
        githubSkillSource?.close()
        inspectedGitHubSnapshots.clear()
        guiControl?.close()
    }

    override fun execute(toolCall: AgentModelClient.ToolCall): AgentModelClient.ToolResult = executeChecked(toolCall).let { result ->
        if (result.sensitive || !AgentSensitiveToolPolicy.isSensitive(toolCall.name)) result else result.copy(sensitive = true)
    }

    private fun executeChecked(toolCall: AgentModelClient.ToolCall): AgentModelClient.ToolResult {
        if (closed.get()) throw AgentRunCancelledException()
        val control = guiControl
        return if (control != null && AgentToolRequirements.requiresGuiControl(toolCall.name)) {
            try {
                val args = JSONObject(toolCall.argumentsJson.ifBlank { "{}" })
                preflightPermissionError(toolCall.name, args)?.let { return it }
                validateAccessibilityArguments(toolCall.name, args)
                if (publishedObservation.get().disconnectCount != accessibilityDisconnectCount()) {
                    publishedObservation.set(PublishedObservation())
                }
                when (val decision = beforeGuiAcquisition(toolCall.name)) {
                    ToolExecutionDecision.Allow -> Unit
                    is ToolExecutionDecision.Reject -> {
                        if (decision.code.startsWith("ACCESSIBILITY_")) publishedObservation.set(PublishedObservation())
                        return textResult(errorResult(decision.code, decision.message))
                    }
                }
                control.withAction { generation -> executeLocal(toolCall, generation) }
            } catch (error: org.json.JSONException) {
                textResult(errorResult("INVALID_ARGUMENT", error.message.orEmpty()))
            } catch (error: InvalidToolArgumentException) {
                textResult(errorResult("INVALID_ARGUMENT", error.message.orEmpty()))
            }
        } else {
            executeLocal(toolCall, null)
        }
    }

    private fun executeLocal(
        toolCall: AgentModelClient.ToolCall,
        guiGeneration: Long?,
    ): AgentModelClient.ToolResult =
        runCatching {
            if (closed.get()) throw AgentRunCancelledException()
            val args = JSONObject(toolCall.argumentsJson.ifBlank { "{}" })
            preflightPermissionError(toolCall.name, args)?.let { return@runCatching it }
            requireAccessibleDisplayIfActive()
            if (guiGeneration != null && (publishedObservation.get().generation != guiGeneration ||
                    publishedObservation.get().disconnectCount != accessibilityDisconnectCount() ||
                    CanvasRoutingPolicy.isVirtualDisplay(activeDisplayId) && publishedObservation.get().manualInputGeneration != currentDisplaySnapshot().manualInputGeneration)) {
                publishedObservation.set(PublishedObservation())
                if (AgentToolRequirements.requiresFreshObservation(toolCall.name)) {
                    return@runCatching textResult(errorResult(
                        "NO_OBSERVATION", "手机操作权已变化，请先调用 observe_screen 重新观察，再操作当前页面",
                    ))
                }
            }
            val preparation = if (AgentToolRequirements.hasForegroundIntentFallback(toolCall.name)) {
                ToolExecutionDecision.Allow
            } else {
                beforeToolExecution(toolCall.name)
            }
            when (val decision = preparation) {
                ToolExecutionDecision.Allow -> Unit
                is ToolExecutionDecision.Reject -> {
                    if (decision.code.startsWith("ACCESSIBILITY_")) publishedObservation.set(PublishedObservation())
                    return@runCatching textResult(
                        errorResult(
                            code = decision.code,
                            message = decision.message,
                        ),
                    )
                }
            }
            when (toolCall.name) {
                "get_current_context" -> textResult(DeviceContextTool.current(context, args))
                "search_apps" -> textResult(searchApps(args))
                "launch_app" -> {
                    publishedObservation.set(PublishedObservation())
                    textResult(launchApp(args))
                }
                "present_to_user" -> {
                    publishedObservation.set(PublishedObservation())
                    textResult(presentToUser(args))
                }
                "open_uri" -> {
                    publishedObservation.set(PublishedObservation())
                    textResult(openUri(args))
                }
                "browser_use" -> browserUse(args, toolCall.id)
                "web_search", "fetch_url" -> {
                    if (!browserToolsEnabled()) textResult(errorResult("BROWSER_TOOLS_DISABLED", "请先启用网页搜索、读取与浏览器工具"))
                    else textResult(webTools.execute(toolCall.name, args))
                }
                "cloud_document", "cloud_media" -> AgentCloudTools.execute(context, toolCall, args,
                    artifactSubjectType, artifactSubjectId, projectWorkspace?.binding?.hostPath)
                "observe_screen" -> observeScreen(args, guiGeneration)
                "release_gui" -> {
                    publishedObservation.set(PublishedObservation())
                    guiControl?.release()
                    textResult(JSONObject().put("ok", true).put("tool", "release_gui").toString())
                }
                "tap" -> afterAction(tap(args))
                "tap_area" -> afterAction(tapArea(args))
                "tap_element" -> afterAction(tapElement(args))
                "long_press" -> afterAction(longPress(args))
                "long_press_element" -> afterAction(longPressElement(args))
                "swipe" -> afterAction(swipe(args))
                "scroll" -> afterAction(scroll(args))
                "scroll_element" -> afterAction(scrollElement(args))
                "type_text" -> afterAction(typeText(args))
                // 旧会话或旧入口仍可能请求这些工具名；保留执行路径，但不再出现在模型目录里。
                "input_text" -> afterAction(inputText(args))
                "replace_text" -> afterAction(replaceText(args))
                "clear_text" -> afterAction(clearText(args))
                "set_clipboard" -> textResult(setClipboard(args))
                "get_clipboard" -> textResult(getClipboard())
                "paste_text" -> afterAction(pasteText(args))
                "press_key" -> afterAction(deviceController.pressKey(args.optString("button"), currentActiveDisplayId()))
                "wait" -> textResult(deviceController.waitMs(args.optInt("duration_ms", 1_000)))
                "wait_for_text" -> textResult(waitForText(args))
                "wait_for_package" -> textResult(waitForPackage(args))
                "open_system_panel" -> {
                    publishedObservation.set(PublishedObservation())
                    activeDisplayId = Display.DEFAULT_DISPLAY
                    activeDisplayLease = null
                    deviceController.updateDisplayLease(null)
                    textResult(deviceController.openSystemPanel(args.optString("panel")))
                }
                in DEVICE_TOOL_NAMES ->
                    structuredDeviceTools.execute(toolCall.name, args)
                        ?: textResult(errorResult("UNKNOWN_TOOL", "未知设备工具"))
                "read_image" -> fileVisionTool { imageTools.readImage(args) }
                "deliver_file" -> textResult(terminalTool { deliverFile(toolCall, args) })
                "download_media" -> if (!terminalToolsEnabled()) textResult(errorResult("TERMINAL_TOOLS_DISABLED", "请先启用终端/文件工具"))
                    else AgentMediaDownloadTool.execute(context, toolCall, args, artifactSubjectType, artifactSubjectId)
                in AgentTerminalToolCatalog.names -> textResult(terminalTool {
                    if (toolCall.name == "terminal" && args.optString("action").equals("check_root", ignoreCase = true)) checkRoot()
                    else {
                        if (toolCall.name == "terminal" && args.optString("action", "exec") in setOf("open", "exec") ||
                            toolCall.name != "terminal" && args.optString("action") == "start") projectWorkspace?.ensurePrepared()
                        val roots = buildList {
                            add(io.github.mangi.nexo.data.repository.RunArtifactCapture.TerminalScanRoot(
                                "android", io.github.mangi.nexo.agent.terminal.TerminalPrivateStorage.workspace(context.filesDir)))
                            projectWorkspace?.binding?.hostPath?.takeIf(String::isNotBlank)?.let {
                                add(io.github.mangi.nexo.data.repository.RunArtifactCapture.TerminalScanRoot("android", java.io.File(it)))
                            }
                            terminalExecutionContext.linuxHostWorkspacePath.takeIf(String::isNotBlank)?.let {
                                add(io.github.mangi.nexo.data.repository.RunArtifactCapture.TerminalScanRoot(
                                    "linux", java.io.File(it), terminalExecutionContext.linuxWorkspacePath))
                            }
                        }
                        val startedAt = System.currentTimeMillis()
                        val snapshot = if (toolCall.name == "terminal" && args.optString("action", "exec") == "exec") {
                            io.github.mangi.nexo.data.repository.RunArtifactCapture.snapshotTerminalRoots(roots)
                        } else null
                        val raw = terminalController.executeTool(toolCall.name, args)
                        io.github.mangi.nexo.data.repository.RunArtifactCapture.terminalResult(
                            toolCall.name, args, raw, startedAt, roots, snapshot,
                        )
                    }
                })
                in AgentFileToolCatalog.names -> textResult(io.github.mangi.nexo.data.repository.RunArtifactCapture.fileResult(
                    context, toolCall, terminalTool { projectWorkspace?.ensurePrepared(); terminalController.fileTool(toolCall.name, args) }, artifactSubjectType, artifactSubjectId,
                    if (args.optString("environment", "android").equals("linux", ignoreCase = true))
                        terminalExecutionContext.linuxWorkspacePath to terminalExecutionContext.linuxHostWorkspacePath else null))
                "project_workspace_status", "project_workspace_publish" -> textResult(terminalTool {
                    val workspace = projectWorkspace ?: return@terminalTool JSONObject().put("ok", false).put("code", "NO_PROJECT_WORKSPACE").toString()
                    workspace.ensurePrepared()
                    if (toolCall.name == "project_workspace_status") workspace.status(args.optInt("offset", 0), args.optInt("limit", 50)).toString()
                    else {
                        val paths = args.getJSONArray("paths")
                        workspace.publish((0 until paths.length()).map(paths::getString), args.getString("change_fingerprint"),
                            "${io.github.mangi.nexo.agent.runtime.RuntimeInvocationScope.controller?.executionIdentity?.runId?.value}:" + toolCall.id).toString()
                    }
                })
                "memory_get" -> textResult(memoryGet(args))
                "memory_write" -> textResult(memoryWrite(args))
                "request_user_input" -> AgentModelClient.ToolResult(
                    io.github.mangi.nexo.agent.runtime.RunUserInput.execute(context, args).toString(), sensitive = true)
                "goal_manage" -> textResult(workflowTool("goal_manage", args))
                "plan_manage" -> textResult(workflowTool("plan_manage", args))
                "notepad_manage" -> textResult(workflowTool("notepad_manage", args))
                "voice_synthesize" -> textResult(io.github.mangi.nexo.data.repository.RunArtifactCapture.fileResult(
                    context, toolCall, VoiceSynthesisTool.execute(context, args).toString(), artifactSubjectType, artifactSubjectId))
                "learning_feedback" -> textResult(learningFeedback(args))
                "schedule_create" -> {
                    require(automationWritesAllowed()) { "后台任务不能创建新计划" }
                    textResult(scheduleCreate(args))
                }
                "automation_manage" -> textResult(io.github.mangi.nexo.fork.tasks.AgentAutomationTools.execute(context, args, automationWritesAllowed()))
                "nexo_control" -> textResult(io.github.mangi.nexo.agent.control.NexoAppControlTool.execute(context, args))
                "connector_call" -> textResult(io.github.mangi.nexo.agent.connector.ConnectorTool.execute(context, args).toString())
                "schedule_list" -> textResult(scheduleList())
                "schedule_pause" -> textResult(schedulePause(args))
                "schedule_delete" -> textResult(scheduleDelete(args))
                "skills_list" -> textResult(skillsList(args))
                "skills_read" -> textResult(skillsRead(args))
                "skills_read_resource" -> textResult(skillsReadResource(args))
                "skills_prepare_runtime" -> textResult(terminalTool { skillsPrepareRuntime(args) })
                "skills_list_curated" -> textResult(skillsListCurated())
                "skills_inspect_github" -> textResult(skillsInspectGitHub(args))
                "skills_install_from_github" -> textResult(skillsInstallFromGitHub(args))
                else -> textResult(
                    errorResult(
                        code = "UNKNOWN_TOOL",
                        message = "未知工具：${toolCall.name}"
                    )
                )
            }
        }.getOrElse { throwable ->
            if (throwable is AgentRunCancelledException) throw throwable
            textResult(
                errorResult(
                    code = when (throwable) {
                        is InvalidToolArgumentException, is org.json.JSONException -> "INVALID_ARGUMENT"
                        is DeviceControlUnavailableException -> "ACCESSIBILITY_UNAVAILABLE"
                        is DisplayRoutingException -> "DISPLAY_GONE"
                        is DisplayOwnedByAnotherRunException -> "DISPLAY_OWNED_BY_ANOTHER_RUN"
                        else -> "TOOL_ERROR"
                    },
                    message = throwable.message ?: throwable.javaClass.simpleName
                )
            )
        }.let { result ->
            if (result.sensitive || !AgentSensitiveToolPolicy.isSensitive(toolCall.name)) {
                result
            } else {
                result.copy(sensitive = true)
            }
        }

    private fun preflightPermissionError(name: String, args: JSONObject): AgentModelClient.ToolResult? {
        if (AgentToolRequirements.find(name) != null && AgentToolRequirements.rootDenied(name, args, rootAvailable())) {
            return textResult(errorResult("ROOT_REQUIRED", "此操作需要 Root 授权，本次未执行"))
        }
        return deviceToolPermissionError(name) ?: memoryToolPermissionError(name)
    }

    /** 纯参数校验先于恢复设置/等待；不读取屏幕、不申请权限。 */
    private fun validateAccessibilityArguments(name: String, args: JSONObject) {
        when (name) {
            "observe_screen" -> AgentScreenObservationContract.resolve(args)
            "tap", "long_press", "tap_area", "swipe" -> {
                val keys = if (name == "tap" || name == "long_press") listOf("x", "y") else listOf("x1", "y1", "x2", "y2")
                keys.forEach { args.getInt(it) }
                val space = args.optString("coordinate_space").trim().lowercase(Locale.ROOT)
                if (space !in setOf("normalized", "screen")) throw InvalidToolArgumentException("coordinate_space 必须是 normalized 或 screen")
                if (space == "normalized" && keys.any { args.getInt(it) !in 0..999 }) {
                    throw InvalidToolArgumentException("normalized 坐标必须在 0–999 范围内")
                }
            }
            "tap_element", "long_press_element", "scroll_element" -> {
                if (args.getInt("index") < 0) throw InvalidToolArgumentException("index 必须是有效节点序号")
            }
            "type_text", "input_text", "replace_text", "paste_text", "wait_for_text" -> args.requiredText("text")
            "wait_for_package" -> if (args.optString("package_name").isBlank()) throw InvalidToolArgumentException("package_name 不能为空")
            "press_key" -> if (args.optString("button").isBlank()) throw InvalidToolArgumentException("button 不能为空")
            "open_system_panel" -> if (args.optString("panel").isBlank()) throw InvalidToolArgumentException("panel 不能为空")
        }
        if (name == "type_text") {
            val mode = args.optString("mode", "replace").trim().lowercase(Locale.ROOT).ifBlank { "replace" }
            if (mode !in setOf("replace", "append") || (mode == "append" &&
                (args.requiredText("text").isEmpty() || args.optNullableInt("index") != null))) {
                throw InvalidToolArgumentException("mode 只能是 replace 或 append；append 不支持空 text 或指定 index")
            }
        }
    }

    private fun executeForegroundIntent(toolName: String, action: () -> JSONObject): JSONObject {
        fun execute(): JSONObject {
            if (closed.get()) throw AgentRunCancelledException()
            deviceToolPermissionError(toolName)?.let { return JSONObject(it.content) }
            return when (val decision = beforeToolExecution(toolName)) {
                ToolExecutionDecision.Allow -> {
                    publishedObservation.set(PublishedObservation())
                    action()
                }
                is ToolExecutionDecision.Reject -> JSONObject(errorResult(decision.code, decision.message))
            }
        }
        return guiControl?.withAction { execute() } ?: execute()
    }

    private fun scheduleCreate(args: JSONObject): String = runBlocking {
        val title = args.optString("title").trim()
        val prompt = args.optString("prompt").trim()
        AgentSelfSchedulePolicy.validate(title, prompt, args.optBoolean("confirmed", false))
        val kind = runCatching { AgentScheduleKind.valueOf(args.optString("kind")) }
            .getOrElse { throw InvalidToolArgumentException("kind 无效") }
        val startAt = args.optLong("start_at", Long.MIN_VALUE)
        require(startAt > 0L) { "start_at 必须是正的 epoch milliseconds" }
        val zone = args.optString("time_zone_id", "UTC").ifBlank { "UTC" }
        val interval = args.optLong("interval_minutes", 0L).takeIf { it > 0 }
        if (kind == AgentScheduleKind.INTERVAL) require(interval != null && interval >= 15) { "间隔至少 15 分钟" }
        val rule = AgentScheduleRule(
            kind = kind,
            startAt = startAt,
            intervalMinutes = interval,
            localHour = args.optInt("local_hour", 0),
            localMinute = args.optInt("local_minute", 0),
            weekdaysMask = args.optInt("weekdays_mask", AgentScheduleRule.WEEKDAY_ALL),
            timeZoneId = zone,
        )
        val draft = AgentTaskDraft(
            title = title,
            runKind = AgentTaskRunKind.CHAT,
            targetId = args.optString("target_id", "current").ifBlank { "current" },
            promptTemplate = prompt,
            schedule = rule,
            missedRunPolicy = runCatching { MissedRunPolicy.valueOf(args.optString("missed_run_policy", "ASK_USER")) }
                .getOrDefault(MissedRunPolicy.ASK_USER),
        )
        val ids = AgentTaskRepository(AgentTaskDatabase.get(context).agentTaskDao()).create(draft)
        AgentTaskWorkScheduler.refreshNextDeadline(context)
        JSONObject().put("ok", true).put("definition_id", ids.definitionId).put("schedule_id", ids.scheduleId).toString()
    }

    private fun workflowTool(name: String, args: JSONObject): String {
        val scope = workflowScopeId?.takeIf(String::isNotBlank)
            ?: return errorResult("WORKFLOW_SCOPE_REQUIRED", "当前运行没有可绑定的会话、会议或任务作用域")
        return WorkflowToolExecutor.execute(context, scope, name, args).toString()
    }

    private fun learningFeedback(args: JSONObject): String {
        val runId = args.optString("run_id").trim()
        val outcome = args.optString("outcome").trim().lowercase(Locale.ROOT)
        require(runId.isNotBlank()) { "run_id 不能为空" }
        require(outcome in setOf("success", "failure", "correction")) { "outcome 无效" }
        val tags = args.optJSONArray("tags")?.let { array ->
            (0 until array.length()).mapNotNull { index -> array.optString(index).trim().takeIf(String::isNotBlank) }
        }.orEmpty()
        AgentLearningFeedbackStore(context).append(
            AgentLearningFeedback(
                runId = runId,
                outcome = outcome,
                rating = args.optInt("rating").takeIf { it > 0 },
                correction = args.optString("correction").trim(),
                tags = tags,
            ),
        )
        return JSONObject().put("ok", true).put("run_id", runId).put("stored", true).toString()
    }

    private fun scheduleList(): String = runBlocking {
        val dao = AgentTaskDatabase.get(context).agentTaskDao()
        val schedules = dao.schedulesNow()
        val definitions = dao.definitionsNow().associateBy { it.id }
        JSONObject().put("ok", true).put("schedules", JSONArray().also { array -> schedules.forEach { schedule ->
            array.put(JSONObject().put("schedule_id", schedule.id).put("definition_id", schedule.definitionId)
                .put("title", definitions[schedule.definitionId]?.title.orEmpty())
                .put("kind", schedule.kind.name).put("paused", schedule.paused).put("next_run_at", schedule.nextRunAt ?: JSONObject.NULL))
        } }).toString()
    }

    private fun schedulePause(args: JSONObject): String = runBlocking {
        require(automationWritesAllowed()) { "后台任务不能修改其他任务" }
        val id = args.optString("schedule_id").trim()
        require(id.isNotBlank()) { "schedule_id 不能为空" }
        val changed = AgentTaskRepository(AgentTaskDatabase.get(context).agentTaskDao()).setPaused(id, args.optBoolean("paused"))
        AgentTaskWorkScheduler.refreshNextDeadline(context)
        JSONObject().put("ok", changed).put("schedule_id", id).toString()
    }

    private fun scheduleDelete(args: JSONObject): String = runBlocking {
        require(automationWritesAllowed()) { "后台任务不能删除其他任务" }
        require(args.optBoolean("confirmed", false)) { "删除定时任务前需要用户明确确认" }
        val id = args.optString("definition_id").trim()
        require(id.isNotBlank()) { "definition_id 不能为空" }
        AgentTaskRepository(AgentTaskDatabase.get(context).agentTaskDao()).delete(id)
        AgentTaskWorkScheduler.refreshNextDeadline(context)
        JSONObject().put("ok", true).put("definition_id", id).toString()
    }

    private fun deviceToolPermissionError(
        toolName: String,
    ): AgentModelClient.ToolResult? {
        val error = when {
            toolName in DEVICE_DIRECT_TOOL_NAMES && !deviceDirectToolsEnabled() ->
                "DEVICE_DIRECT_TOOLS_DISABLED" to "请先启用设备直达工具"
            toolName in DEVICE_SENSITIVE_READ_TOOL_NAMES && !deviceSensitiveReadToolsEnabled() ->
                "DEVICE_SENSITIVE_READ_TOOLS_DISABLED" to "请先允许读取敏感设备信息"
            toolName in DEVICE_SENSITIVE_ACTION_TOOL_NAMES && !deviceSensitiveActionToolsEnabled() ->
                "DEVICE_SENSITIVE_ACTION_TOOLS_DISABLED" to "请先允许敏感设备操作"
            else -> null
        } ?: return null
        return AgentModelClient.ToolResult(
            content = errorResult(error.first, error.second),
            sensitive = toolName in DEVICE_SENSITIVE_READ_TOOL_NAMES ||
                toolName in DEVICE_SENSITIVE_ACTION_TOOL_NAMES,
        )
    }

    private fun terminalTool(block: () -> String): String {
        if (!terminalToolsEnabled()) {
            return errorResult("TERMINAL_TOOLS_DISABLED", "请先启用终端/文件工具")
        }
        return block()
    }

    private fun deliverFile(toolCall: AgentModelClient.ToolCall, args: JSONObject): String {
        val owner = io.github.mangi.nexo.agent.runtime.RuntimeInvocationScope.controller?.executionIdentity
            ?: return errorResult("RUN_CONTEXT_REQUIRED", "当前没有可记录的运行上下文")
        val root = io.github.mangi.nexo.agent.terminal.TerminalPrivateStorage.workspace(context.filesDir).canonicalFile
        val raw = args.requiredText("path")
        val environment = args.optString("environment", "android").trim().lowercase(Locale.ROOT)
        if (environment !in setOf("android", "linux")) {
            throw InvalidToolArgumentException("environment 必须是 android 或 linux")
        }
        val candidate = when {
            environment == "linux" && raw == terminalExecutionContext.linuxWorkspacePath ->
                java.io.File(terminalExecutionContext.linuxHostWorkspacePath)
            environment == "linux" && raw.startsWith(terminalExecutionContext.linuxWorkspacePath + "/") ->
                java.io.File(
                    terminalExecutionContext.linuxHostWorkspacePath,
                    raw.removePrefix(terminalExecutionContext.linuxWorkspacePath + "/"),
                )
            java.io.File(raw).isAbsolute -> java.io.File(raw)
            else -> java.io.File(root, raw)
        }.canonicalFile
        require(candidate.toPath().startsWith(root.toPath())) {
            "deliver_file 只接受当前 Nexo 私密工作区内的文件；请先把成果复制到工作区"
        }
        require(candidate.isFile && !java.nio.file.Files.isSymbolicLink(candidate.toPath())) {
            "交付目标必须是工作区内的普通文件"
        }
        require(candidate.length() in 1..MAX_DELIVERABLE_BYTES) { "交付文件必须在 1 字节到 32 MiB 之间" }
        val relative = root.toPath().relativize(candidate.toPath()).toString().replace(java.io.File.separatorChar, '/')
        require(relative.length in 1..1024) { "交付文件路径过长" }
        val id = "artifact-" + java.security.MessageDigest.getInstance("SHA-256")
            .digest("${owner.runId.value}\u0000${toolCall.id}\u0000$relative".toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
        val now = System.currentTimeMillis()
        val label = args.optString("label").trim().take(255).ifBlank { candidate.name }
            .substringAfterLast('/').substringAfterLast('\\').ifBlank { candidate.name }
        val mime = android.webkit.MimeTypeMap.getSingleton()
            .getMimeTypeFromExtension(candidate.extension.lowercase(Locale.ROOT))
        val artifact = io.github.mangi.nexo.data.repository.NexoArtifactLedger(context).record(
            io.github.zhh_lgtm.nexo.application.api.ArtifactRecord(
                id = id,
                runId = owner.runId.value,
                path = relative,
                label = label,
                kind = "file",
                status = io.github.zhh_lgtm.nexo.application.api.ArtifactStatus.VERIFIED,
                createdAt = now,
                verifiedAt = now,
                projectId = owner.projectId,
                subjectType = artifactSubjectType.takeIf { artifactSubjectId != null },
                subjectId = artifactSubjectId,
                location = "workspace",
                mediaType = mime,
                sizeBytes = candidate.length(),
            ),
        )
        val receipt = JSONObject().put("ok", true).put("artifact_id", artifact.id).put("path", relative)
            .put("label", label).put("bytes", candidate.length()).put("mime_type", artifact.mediaType ?: JSONObject.NULL)
        return io.github.mangi.nexo.data.repository.GeneratedFilesPublicationStore
            .attachReceipt(context, artifact.id, receipt).toString()
    }

    private fun fileVisionTool(block: () -> AgentModelClient.ToolResult): AgentModelClient.ToolResult {
        if (!terminalToolsEnabled()) {
            return textResult(errorResult("TERMINAL_TOOLS_DISABLED", "请先启用终端/文件工具"))
        }
        return block()
    }

    private fun memoryToolPermissionError(toolName: String): AgentModelClient.ToolResult? {
        if (toolName == "memory_write" && !memoryWritable) {
            return AgentModelClient.ToolResult(
                content = errorResult("REAL_MEMORY_READ_ONLY", "角色会话的现实记忆只读；剧情请使用角色记忆工具"),
                sensitive = true,
            )
        }
        if (toolName !in MEMORY_TOOL_NAMES || memoryToolsEnabled()) return null
        return AgentModelClient.ToolResult(
            content = errorResult("MEMORY_DISABLED", "记忆已在设置中关闭"),
            sensitive = true,
        )
    }

    private fun memoryGet(args: JSONObject): String = try {
        val targetScope = resolveMemoryScope(args.optString("scope"))
        val result = AgentMemoryRepository.read(
            scope = targetScope,
            query = args.optString("query").takeIf(String::isNotBlank),
            startLine = args.optInt("start_line", 1),
            maxChars = args.optInt("max_chars", 12_000),
        )
        JSONObject()
            .put("ok", true)
            .put("scope", targetScope.key)
            .put("revision", result.snapshot.revision)
            .put("bytes", result.snapshot.byteSize)
            .put("line_count", result.snapshot.lineCount)
            .put("start_line", result.startLine ?: JSONObject.NULL)
            .put("end_line", result.endLine ?: JSONObject.NULL)
            .put("matched_lines", result.matchedLines)
            .put("has_more", result.hasMore)
            .put("content", result.content)
            .toString()
    } catch (failure: AgentMemoryException) {
        errorResult(failure.code, failure.message ?: "记忆读取失败")
    }

    private fun memoryWrite(args: JSONObject): String = try {
        val revision = args.getString("revision")
        val mode = args.getString("mode")
        val layer = args.optString("layer").trim().takeIf { it.isNotBlank() }
        val requestedScope = args.optString("scope").trim()
        val targetScope = if (requestedScope.isNotEmpty() || mode != "append") {
            resolveMemoryScope(requestedScope)
        } else {
            // Preserve legacy append defaults without overriding an explicit target scope.
            when (layer?.lowercase(Locale.ROOT)) {
                "project" -> projectMemoryScope ?: throw InvalidToolArgumentException("当前运行没有可用项目记忆作用域")
                "task", "working" -> runMemoryScope ?: memoryScope
                else -> resolveMemoryScope(requestedScope)
            }
        }
        val mutation = when (mode) {
            "replace_range" -> AgentMemoryMutation.ReplaceRange(
                revision = revision,
                startLine = args.getInt("start_line"),
                endLine = args.getInt("end_line"),
                content = args.requiredText("content"),
            )
            "append" -> {
                val content = args.requiredText("content")
                if (layer == null) {
                    AgentMemoryMutation.Append(revision = revision, content = content)
                } else {
                    val target = layerMemoryLayer(layer)
                    val current = AgentMemoryRepository.snapshot(targetScope)
                    val parsed = LayeredMemoryDocument.fromLegacy(current.content)
                    val existing = parsed.sections[target].orEmpty().trim()
                    val merged = listOf(existing, content.trim()).filter { it.isNotBlank() }.joinToString("\n\n")
                    val next = parsed.copy(sections = parsed.sections + (target to merged)).render()
                    if (current.lineCount == 0) {
                        AgentMemoryMutation.Append(revision = revision, content = next)
                    } else {
                        AgentMemoryMutation.ReplaceRange(
                            revision = revision,
                            startLine = 1,
                            endLine = current.lineCount,
                            content = next,
                        )
                    }
                }
            }
            "clear" -> AgentMemoryMutation.Clear(revision)
            else -> error("不支持的记忆写入模式")
        }
        when (val result = AgentMemoryRepository.mutate(targetScope, mutation)) {
            is AgentMemoryWriteResult.Success -> JSONObject()
                .put("ok", true)
                .put("scope", targetScope.key)
                .put("revision", result.snapshot.revision)
                .put("bytes", result.snapshot.byteSize)
                .put("line_count", result.snapshot.lineCount)
                .toString()
            is AgentMemoryWriteResult.Conflict -> JSONObject()
                .put("ok", false)
                .put("scope", targetScope.key)
                .put("code", "MEMORY_CONFLICT")
                .put("message", "记忆已发生变化，请先调用 memory_get 获取最新内容")
                .put("revision", result.snapshot.revision)
                .put("bytes", result.snapshot.byteSize)
                .put("line_count", result.snapshot.lineCount)
                .toString()
        }
    } catch (failure: AgentMemoryException) {
        errorResult(failure.code, failure.message ?: "记忆写入失败")
    }

    private fun layerMemoryLayer(value: String): MemoryLayer = when (value.lowercase(Locale.ROOT)) {
        "core" -> MemoryLayer.CORE
        "project" -> MemoryLayer.PROJECT
        "task" -> MemoryLayer.TASK
        "long_term", "long-term" -> MemoryLayer.LONG_TERM
        "working" -> MemoryLayer.WORKING
        "other" -> MemoryLayer.OTHER
        else -> throw InvalidToolArgumentException("未知记忆层：$value")
    }

    private fun resolveMemoryScope(value: String): AgentMemoryScope {
        return when (value.trim().lowercase(Locale.ROOT)) {
            "" -> runMemoryScope ?: memoryScope
            "global" -> memoryScope
            "project" -> projectMemoryScope ?: throw InvalidToolArgumentException("当前运行没有可用项目记忆作用域")
            "current" -> runMemoryScope?.takeIf { it != AgentMemoryScope.GLOBAL }
                ?: throw InvalidToolArgumentException("当前运行没有可用的局部记忆作用域")
            "conversation", "meeting", "task" -> runMemoryScope?.takeIf { it.type.path == value.trim().lowercase(Locale.ROOT) }
                ?: throw InvalidToolArgumentException("当前运行没有对应类型的记忆作用域")
            else -> throw InvalidToolArgumentException("未知记忆作用域：$value")
        }
    }

    private fun browserUse(args: JSONObject, toolCallId: String): AgentModelClient.ToolResult {
        if (!browserToolsEnabled()) {
            return textResult(errorResult("BROWSER_TOOLS_DISABLED", "请先启用网页浏览工具"))
        }
        val result = browserSessionRef.value.execute(
            context = context,
            args = args,
            runId = browserRunId,
            toolCallId = toolCallId,
            checkCancellation = { if (closed.get()) throw AgentRunCancelledException() },
        )
        return AgentModelClient.ToolResult(
            content = result.content,
            images = result.images.map { image ->
                AgentModelClient.ModelImage(
                    reference = image.dataUrl,
                    mimeType = image.mimeType,
                    bytes = image.bytes,
                    width = image.width,
                    height = image.height,
                    source = "agent_browser",
                    preserveOriginal = true,
                )
            },
        )
    }

    private fun currentActiveDisplayId(): Int {
        val id = activeDisplayId
        if (!CanvasRoutingPolicy.isVirtualDisplay(id)) return Display.DEFAULT_DISPLAY
        val lease = reacquireActiveDisplayLease()
        // Recovery may hand the replacement session a new numeric displayId, so trust the lease.
        if (virtualDisplayEnabled() && lease != null &&
            lease.ownerRunId == browserRunId && VirtualDisplayController.validate(lease)
        ) {
            activeDisplayId = lease.displayId
            return lease.displayId
        }
        publishedObservation.set(PublishedObservation())
        activeDisplayLease = null
        deviceController.updateDisplayLease(null)
        throw DisplayRoutingException()
    }

    /** Snapshot the exact lease for one gesture; the service revalidates it when dispatching. */
    private fun displayLeaseForAction(displayId: Int): VirtualDisplayLease? =
        if (!CanvasRoutingPolicy.isVirtualDisplay(displayId)) null else activeDisplayLease?.takeIf {
            it.ownerRunId == browserRunId && it.displayId == displayId
        }

    /**
     * Lease for a display this Run already drives. A health recovery recreates the session under the
     * same owner, so reacquire only while this Run still owns the display; an owner transfer stays
     * rejected. Callers must keep using the lease they already handed to a queued action.
     */
    private fun currentDisplaySnapshot(): io.github.mangi.nexo.agent.virtualdisplay.VirtualDisplaySnapshot =
        activeDisplayLease?.let(VirtualDisplayController::snapshotFor)
            ?: VirtualDisplayController.snapshotForRun(browserRunId)
            ?: io.github.mangi.nexo.agent.virtualdisplay.VirtualDisplaySnapshot.Inactive

    private fun selectRequestedSession(args: JSONObject): String? {
        val sessionId = args.optString("session_id").trim()
        if (sessionId.isBlank()) return null
        if (args.optBoolean("new_session")) return errorResult("INVALID_ARGUMENT", "new_session 与 session_id 不能同时使用")
        val lease = VirtualDisplayController.chooseSession(browserRunId, sessionId)
            ?: return errorResult("DISPLAY_LEASE_EXPIRED", "该虚拟屏不存在、已恢复替换或不属于当前运行，请使用当前运行返回的 session_id")
        if (activeDisplayLease != lease) publishedObservation.set(PublishedObservation())
        activeDisplayLease = lease
        activeDisplayId = lease.displayId
        deviceController.updateDisplayLease(lease)
        return null
    }

    private fun addDisplaySessions(result: JSONObject): JSONObject = result.apply {
        activeDisplayLease?.takeIf(VirtualDisplayController::validate)?.let { put("session_id", it.sessionId) }
        put("display_sessions", org.json.JSONArray().apply {
            VirtualDisplayController.snapshotsForRun(browserRunId).forEach { snapshot ->
                put(JSONObject().put("session_id", snapshot.sessionId).put("display_id", snapshot.displayId)
                    .put("app_name", snapshot.appName).put("package_name", snapshot.packageName)
                    .put("lifecycle", snapshot.lifecycle.name.lowercase()))
            }
        })
    }

    private fun reacquireActiveDisplayLease(): VirtualDisplayLease? {
        if (!virtualDisplayEnabled()) return activeDisplayLease
        val vd = currentDisplaySnapshot()
        if (!vd.active) return activeDisplayLease
        val lease = activeDisplayLease
        if (lease != null && VirtualDisplayController.validate(lease)) {
            val selected = VirtualDisplayController.currentLease(browserRunId)
            if (selected != null && selected != lease) {
                publishedObservation.set(PublishedObservation())
                activeDisplayLease = selected
                activeDisplayId = selected.displayId
                deviceController.updateDisplayLease(selected)
                return selected
            }
            return lease
        }
        // Renew only a lease this Run already held for a session that was replaced; never claim a
        // display this Run never used, and never follow an owner transfer.
        if (lease == null || lease.ownerRunId != browserRunId) return lease
        if (vd.ownerRunId.isBlank() || vd.ownerRunId != browserRunId) return lease
        val renewed = VirtualDisplayController.claimLease(browserRunId) ?: return lease
        activeDisplayLease = renewed
        activeDisplayId = renewed.displayId
        deviceController.updateDisplayLease(renewed)
        return renewed
    }

    /** The launch may have created a fresh session, so take the lease this Run just established. */
    private fun resolveLeaseAfterLaunch(previous: VirtualDisplayLease?): VirtualDisplayLease? {
        val current = VirtualDisplayController.currentLease(browserRunId)
        if (current != null) return current.takeIf { it.ownerRunId == browserRunId }
        return previous?.takeIf(VirtualDisplayController::validate)
    }

    /** A failed attempt by a non-owner cannot replace the active Run's observation state. */
    private fun preservePublishedObservationUntilOwnerRejects() {
        val vd = currentDisplaySnapshot()
        if (vd.active && CanvasRoutingPolicy.isVirtualDisplay(activeDisplayId) &&
            vd.ownerRunId.isNotBlank() && vd.ownerRunId != browserRunId
        ) return
        publishedObservation.set(PublishedObservation())
    }

    /** Reject before a protected tool reads or acts on another Run's display. */
    private fun requireAccessibleDisplayIfActive(expectedDisplayId: Int? = null) {
        val vd = currentDisplaySnapshot()
        if (!vd.active || expectedDisplayId != null && vd.displayId != expectedDisplayId) return
        val lease = reacquireActiveDisplayLease()
        if (lease == null || lease.ownerRunId != browserRunId || !VirtualDisplayController.validate(lease)) {
            publishedObservation.set(PublishedObservation())
            throw DisplayOwnedByAnotherRunException()
        }
    }

    private fun observeScreen(args: JSONObject, generation: Long?): AgentModelClient.ToolResult {
        selectRequestedSession(args)?.let { return textResult(it) }
        preservePublishedObservationUntilOwnerRejects()
        val startedAt = SystemClock.elapsedRealtime()
        val disconnectCount = accessibilityDisconnectCount()
        val options = AgentScreenObservationContract.resolve(args)
        val displayId = currentActiveDisplayId()
        if (CanvasRoutingPolicy.isVirtualDisplay(displayId)) {
            val snapshot = VirtualDisplayController.refreshLaunchObservation(activeDisplayLease)
                ?: throw DisplayRoutingException()
            if (snapshot.readiness !in setOf(VirtualDisplayReadiness.READY, VirtualDisplayReadiness.VIEW_ONLY)) {
                return textResult(JSONObject(errorResult(snapshot.failureReason ?: "DISPLAY_NOT_READY",
                    "虚拟屏尚未准备好；请依据 readiness 和故障码等待或处理，再重新观察，不要盲目重启。"))
                    .apply { putVirtualReadiness(snapshot) }.toString())
            }
        }
        val observation = screenObservationProvider?.invoke(options)
            ?: deviceController.observe(
                includeScreenshot = options.includeScreenshot,
                includeUiTree = options.includeUiTree,
                maxNodes = options.maxNodes,
                displayId = displayId,
            )
        if (disconnectCount != accessibilityDisconnectCount()) {
            return textResult(errorResult("ACCESSIBILITY_OBSERVATION_INTERRUPTED", "观察期间无障碍连接发生变化，请重新观察。"))
        }
        publishedObservation.set(
            PublishedObservation(
                disconnectCount = disconnectCount,
                elements = observation.elementObservation,
                coordinateSpace = observation.coordinateSpace,
                generation = generation.takeIf { JSONObject(observation.content).optBoolean("ok") },
                manualInputGeneration = currentDisplaySnapshot().manualInputGeneration,
            ),
        )
        observation.elementObservation?.let { observationPlanner.record(observationSignature(it), changed = true) }
        logger.debug {
            "Agent local tool action=observe_screen outcome=completed " +
                "display=$displayId observation=${observation.elementObservation?.id} " +
                "nodes=${observation.elementObservation?.nodes?.size ?: 0} " +
                "image=${observation.image?.bytes ?: 0} elapsed_ms=${SystemClock.elapsedRealtime() - startedAt} " +
                "coordinate=${observation.coordinateSpace?.summary()}"
        }
        return AgentModelClient.ToolResult(
            content = addDisplaySessions(JSONObject(observation.content)).toString(),
            images = listOfNotNull(observation.image)
        )
    }

    /**
     * 成功的 GUI 动作附带一次轻量观察：只读 UI 树、不截图，节点数减半。
     * 模型据此确认动作生效并直接用新的 observation_id 继续操作，不必再单独 observe_screen；
     * 失败或结果未知的动作不附带，保持"先重新观察"的既有约束。
     */
    private fun afterAction(raw: String): AgentModelClient.ToolResult {
        if (closed.get()) throw AgentRunCancelledException()
        val result = runCatching { JSONObject(raw) }.getOrNull()
        if (result == null || !result.optBoolean("ok")) return textResult(raw)
        val before = publishedObservation.get().elements
        val disconnectCount = accessibilityDisconnectCount()
        val actionLease = activeDisplayLease
        val displayId = activeDisplayId
        if (CanvasRoutingPolicy.isVirtualDisplay(displayId) &&
            (actionLease == null || !VirtualDisplayController.validate(actionLease) ||
                VirtualDisplayController.currentLease(browserRunId) != actionLease)) {
            publishedObservation.set(PublishedObservation())
            result.put("after_observation_error", "DISPLAY_SESSION_CHANGED")
            actionLease?.let { result.put("source_session_id", it.sessionId).put("source_display_id", it.displayId) }
            return textResult(result.toString())
        }
        val after = runCatching {
            screenObservationProvider?.invoke(AFTER_ACTION_OPTIONS)
                ?: deviceController.observe(
                    includeScreenshot = false,
                    includeUiTree = true,
                    maxNodes = AFTER_ACTION_OPTIONS.maxNodes,
                    displayId = displayId,
                )
        }.getOrElse { throwable ->
            logger.debug { "Agent local tool after-action observation failed: type=${throwable.javaClass.simpleName}" }
            return textResult(raw)
        }
        if (disconnectCount != accessibilityDisconnectCount()) {
            publishedObservation.set(PublishedObservation())
            result.put("after_observation_error", "ACCESSIBILITY_OBSERVATION_INTERRUPTED")
            return textResult(result.toString()) // 动作已成功，不因后续观察失败诱发模型重放。
        }
        if (actionLease != null && (!VirtualDisplayController.validate(actionLease) ||
                VirtualDisplayController.currentLease(browserRunId) != actionLease)) {
            publishedObservation.set(PublishedObservation())
            result.put("after_observation_error", "DISPLAY_SESSION_CHANGED")
            return textResult(result.toString())
        }
        val elements = after.elementObservation ?: return textResult(raw)
        // 新快照取代动作前的快照：旧 index 在界面变化后本就不可靠，继续保留只会让模型误用。
        publishedObservation.set(publishedObservation.get().copy(elements = elements))
        val previousSignature = before?.let(::observationSignature)
        val nextSignature = observationSignature(elements)
        observationPlanner.record(nextSignature, changed = previousSignature != nextSignature)
        result.put("after", AgentAfterActionSummary.build(before, elements))
        if (observationPlanner.shouldBreakLoop()) {
            result.put("observation_loop", true)
                .put("observation_loop_note", "连续动作没有产生可见变化；请停止重复动作，换目标或请求用户确认")
        }
        return textResult(result.toString())
    }

    private fun observationSignature(observation: RootShellDeviceController.ElementObservation): String =
        observation.nodes.joinToString("\u001f") { node ->
            listOf(node.className, node.viewId, node.text, node.desc, node.bounds.toShortString()).joinToString("|")
        }

    private fun tap(args: JSONObject): String {
        val displayId = currentActiveDisplayId()
        val expectedLease = displayLeaseForAction(displayId)
        val point = convertPoint(
            x = args.getInt("x"),
            y = args.getInt("y"),
            coordinateSpace = args.optString("coordinate_space"),
            displayId = displayId,
        )
        return clearOverlay(displayId, point) {
            if (!CanvasRoutingPolicy.isVirtualDisplay(displayId)) {
                AgentHapticFeedback.perform(context, AgentHapticFeedback.Type.TAP)
            }
            showTap(point.x, point.y, displayId)
            deviceController.tap(point.x, point.y, displayId, expectedLease)
        }
    }

    private fun tapArea(args: JSONObject): String {
        val displayId = currentActiveDisplayId()
        val expectedLease = displayLeaseForAction(displayId)
        val x1 = args.getInt("x1")
        val y1 = args.getInt("y1")
        val x2 = args.getInt("x2")
        val y2 = args.getInt("y2")
        val coordinateSpace = args.optString("coordinate_space")
        val first = convertPoint(x1, y1, coordinateSpace, displayId)
        val second = convertPoint(x2, y2, coordinateSpace, displayId)
        val point = ScreenPoint(
            x = ((first.x.toLong() + second.x.toLong()) / 2L).toInt(),
            y = ((first.y.toLong() + second.y.toLong()) / 2L).toInt(),
        )
        return clearOverlay(displayId, point) {
            if (!CanvasRoutingPolicy.isVirtualDisplay(displayId)) {
                AgentHapticFeedback.perform(context, AgentHapticFeedback.Type.TAP)
            }
            showTap(point.x, point.y, displayId)
            deviceController.tap(point.x, point.y, displayId, expectedLease)
        }
    }

    private fun tapElement(args: JSONObject): String {
        val displayId = currentActiveDisplayId()
        val expectedLease = displayLeaseForAction(displayId)
        val index = args.optInt("index", -1)
        val observation = requireElementObservation(args) ?: return observationError(args)
        val node = observation.nodes.firstOrNull { it.index == index }
        if (node == null) {
            return errorResult("INVALID_NODE_INDEX", "观察快照中不存在节点 index=$index")
        }
        val result = clearOverlay(displayId, ScreenPoint(node.centerX, node.centerY)) {
            deviceController.tapElement(observation, index, displayId, expectedLease)
        }
        if (result.isOkJson()) {
            if (!CanvasRoutingPolicy.isVirtualDisplay(displayId)) {
                AgentHapticFeedback.perform(context, AgentHapticFeedback.Type.TAP)
            }
            showTap(node.centerX, node.centerY, displayId)
        }
        return result
    }

    private fun longPressElement(args: JSONObject): String {
        val displayId = currentActiveDisplayId()
        val expectedLease = displayLeaseForAction(displayId)
        val index = args.optInt("index", -1)
        val observation = requireElementObservation(args) ?: return observationError(args)
        val node = observation.nodes.firstOrNull { it.index == index }
        val durationMs = args.optInt("duration_ms", 800)
        if (node == null) {
            return errorResult("INVALID_NODE_INDEX", "观察快照中不存在节点 index=$index")
        }
        val result = clearOverlay(displayId, ScreenPoint(node.centerX, node.centerY)) {
            deviceController.longPressElement(observation, index, durationMs, displayId, expectedLease)
        }
        if (result.isOkJson()) {
            if (!CanvasRoutingPolicy.isVirtualDisplay(displayId)) {
                AgentHapticFeedback.perform(context, AgentHapticFeedback.Type.LONG_PRESS)
            }
            showLongPress(node.centerX, node.centerY, durationMs, displayId)
        }
        return result
    }

    private fun longPress(args: JSONObject): String {
        val displayId = currentActiveDisplayId()
        val expectedLease = displayLeaseForAction(displayId)
        val point = convertPoint(
            x = args.getInt("x"),
            y = args.getInt("y"),
            coordinateSpace = args.optString("coordinate_space"),
            displayId = displayId,
        )
        val durationMs = args.optInt("duration_ms", 800)
        return clearOverlay(displayId, point) {
            if (!CanvasRoutingPolicy.isVirtualDisplay(displayId)) {
                AgentHapticFeedback.perform(context, AgentHapticFeedback.Type.LONG_PRESS)
            }
            showLongPress(point.x, point.y, durationMs, displayId)
            deviceController.longPress(point.x, point.y, durationMs, displayId, expectedLease)
        }
    }

    private fun swipe(args: JSONObject): String {
        val displayId = currentActiveDisplayId()
        val expectedLease = displayLeaseForAction(displayId)
        val start = convertPoint(
            x = args.getInt("x1"),
            y = args.getInt("y1"),
            coordinateSpace = args.optString("coordinate_space"),
            displayId = displayId,
        )
        val end = convertPoint(
            x = args.getInt("x2"),
            y = args.getInt("y2"),
            coordinateSpace = args.optString("coordinate_space"),
            displayId = displayId,
        )
        val durationMs = args.optInt("duration_ms", 500)
        return clearOverlay(displayId, start, end) {
            if (!CanvasRoutingPolicy.isVirtualDisplay(displayId)) {
                AgentHapticFeedback.perform(context, AgentHapticFeedback.Type.SWIPE)
            }
            showSwipe(start.x, start.y, end.x, end.y, durationMs, displayId)
            deviceController.swipe(
                start.x,
                start.y,
                end.x,
                end.y,
                durationMs,
                displayId,
                expectedLease,
            )
        }
    }

    private fun scrollElement(args: JSONObject): String {
        val displayId = currentActiveDisplayId()
        val expectedLease = displayLeaseForAction(displayId)
        val observation = requireElementObservation(args) ?: return observationError(args)
        return deviceController.scrollElement(
            observation = observation,
            index = args.optInt("index", -1),
            direction = args.optString("direction"),
            amount = args.optString("amount"),
            displayId = displayId,
            expectedLease = expectedLease,
        )
    }

    private fun scroll(args: JSONObject): String {
        val displayId = currentActiveDisplayId()
        return deviceController.scroll(
            args.optString("direction"), args.optString("amount"), displayId,
            displayLeaseForAction(displayId),
        )
    }

    /**
     * 统一的文本输入：replace（默认）整体替换为 text，text 为空即清空；append 在光标处插入。
     * 指定 index 时先确认节点来自最近一次观察；不指定时作用于当前输入焦点。
     * submit=true 在写入成功后按输入法回车，用于搜索、发送等提交动作。
     */
    private fun typeText(args: JSONObject): String {
        val displayId = currentActiveDisplayId()
        val text = args.requiredText("text")
        val mode = args.optString("mode", "replace").trim().lowercase(Locale.ROOT).ifBlank { "replace" }
        val written = when (mode) {
            "replace" -> replaceText(args)
            "append" -> {
                if (text.isEmpty()) return errorResult("INVALID_ARGUMENT", "append 模式的 text 不能为空")
                if (args.optNullableInt("index") != null) {
                    return errorResult("INVALID_ARGUMENT", "append 只作用于当前输入焦点；要写入指定输入框请用 mode=replace")
                }
                // 长文本走选区插入加粘贴回退，比逐字键入更稳定。
                if (text.length > TYPE_TEXT_INCREMENTAL_CHARS) pasteText(args) else deviceController.inputText(text, displayId)
            }
            else -> return errorResult("INVALID_ARGUMENT", "mode 只能是 replace 或 append")
        }
        val json = runCatching { JSONObject(written) }.getOrNull() ?: return written
        json.put("tool", "type_text").put("mode", mode)
        if (!json.optBoolean("ok") || !args.optBoolean("submit")) return json.toString()
        val submitted = runCatching { JSONObject(deviceController.pressKey("ENTER", displayId)) }.getOrNull()
        json.put("submitted", submitted?.optBoolean("ok") == true)
        if (submitted?.optBoolean("ok") != true) {
            // 文本已写入但提交失败：整体仍算成功，避免模型重复输入；由 submitted=false 提示单独补按回车或点按钮。
            json.put("submit_error", submitted?.optString("code").orEmpty().ifBlank { "SUBMIT_FAILED" })
        }
        return json.toString()
    }

    private fun inputText(args: JSONObject): String {
        val text = args.requiredText("text")
        if (text.length > 1_000) {
            return errorResult("TEXT_TOO_LONG", "input_text 最多支持 1000 个字符")
        }
        return when (args.optString("mode", "append").lowercase(Locale.ROOT)) {
            "replace" -> replaceText(args)
            "paste" -> pasteText(args)
            else -> deviceController.inputText(text, currentActiveDisplayId())
        }
    }

    private fun replaceText(args: JSONObject): String {
        val index = args.optNullableInt("index")
        val observation = if (index != null) {
            requireElementObservation(args) ?: return observationError(args)
        } else {
            null
        }
        return deviceController.replaceText(
            text = args.requiredText("text"),
            index = index,
            observation = observation,
            displayId = currentActiveDisplayId(),
        )
    }

    private fun clearText(args: JSONObject): String {
        val index = args.optNullableInt("index")
        val observation = if (index != null) {
            requireElementObservation(args) ?: return observationError(args)
        } else {
            null
        }
        return deviceController.clearText(index = index, observation = observation, displayId = currentActiveDisplayId())
    }

    private fun setClipboard(args: JSONObject): String =
        deviceController.clipboardSet(requireContext(), args.requiredText("text"))

    private fun getClipboard(): String =
        deviceController.clipboardGet(requireContext())

    private fun pasteText(args: JSONObject): String =
        deviceController.pasteText(args.requiredText("text"), currentActiveDisplayId())

    private fun waitForText(args: JSONObject): String =
        deviceController.waitForText(
            text = args.requiredText("text"),
            timeoutMs = args.optInt("timeout_ms", 10_000),
            includeDesc = args.optBoolean("include_desc", true),
            matchMode = args.optString("match", "contains"),
            displayId = currentActiveDisplayId(),
        )

    private fun waitForPackage(args: JSONObject): String =
        deviceController.waitForPackage(
            packageName = args.optString("package_name"),
            timeoutMs = args.optInt("timeout_ms", 10_000),
            displayId = currentActiveDisplayId(),
        )

    /**
     * 坐标系必须显式声明。旧版按"上一次观察是否带截图"隐式切换默认值，模型无从得知，
     * 经常把截图像素当成屏幕像素；缺省时直接报参数错误，让模型在下一步改正。
     */
    private fun convertPoint(
        x: Int,
        y: Int,
        coordinateSpace: String,
        displayId: Int = Display.DEFAULT_DISPLAY,
    ): ScreenPoint {
        val space = publishedObservation.get().coordinateSpace
        val requestedSpace = coordinateSpace.trim().lowercase(Locale.ROOT)
        if (requestedSpace.isBlank()) {
            throw InvalidToolArgumentException(
                "缺少 coordinate_space：看截图定位用 normalized（0–999），坐标来自 ui_nodes 用 screen",
            )
        }
        if (requestedSpace == "normalized") {
            if (x !in 0..NORMALIZED_MAX || y !in 0..NORMALIZED_MAX) {
                throw InvalidToolArgumentException("normalized 坐标必须在 0–$NORMALIZED_MAX 之间：($x,$y)")
            }
            val (width, height) = space?.let { it.screenWidth to it.screenHeight }
                ?: deviceController.screenDimensions(displayId)
            return ScreenPoint(
                x = (x.toLong() * (width - 1) / NORMALIZED_MAX).toInt(),
                y = (y.toLong() * (height - 1) / NORMALIZED_MAX).toInt(),
            )
        }
        if (requestedSpace == "screen") {
            val (width, height) = space?.let { it.screenWidth to it.screenHeight }
                ?: deviceController.screenDimensions(displayId)
            if (x !in 0 until width || y !in 0 until height) {
                throw InvalidToolArgumentException(
                    "屏幕坐标超出范围：($x,$y) not in ${width}x$height",
                )
            }
            return ScreenPoint(x, y)
        }
        if (requestedSpace != "screenshot") {
            throw InvalidToolArgumentException("coordinate_space 只能是 normalized、screen 或 screenshot")
        }
        if (space == null) {
            throw InvalidToolArgumentException(
                "最近一次观察没有附图，没有 screenshot 坐标系；看截图定位请用 normalized，或先带截图重新观察",
            )
        }
        val point = runCatching { space.fromScreenshot(x, y) }
            .getOrElse { throwable ->
                throw InvalidToolArgumentException(
                    throwable.message ?: "截图坐标超出范围",
                )
            }
        return ScreenPoint(point.x, point.y)
    }

    private fun searchApps(args: JSONObject): String {
        val query = args.optString("query").trim()
        if (query.isBlank()) {
            return errorResult("INVALID_ARGUMENT", "query 不能为空")
        }
        val includeSystem = args.optBoolean("include_system", false)
        val limit = args.optInt("limit", 10).coerceIn(1, 20)
        val apps = findAppsByName(query, includeSystem).take(limit)
        return JSONObject()
            .put("ok", true)
            .put("tool", "search_apps")
            .put("query", query)
            .put("apps", apps.toJsonArray())
            .toString()
    }

    private fun planDisplayLaunch(requested: CanvasRoutingPolicy.RequestedDisplay, targetPackage: String?, virtualSessionRequested: Boolean): CanvasRoutingPolicy.LaunchPlan {
        return CanvasRoutingPolicy.planLaunch(
            enabled = virtualDisplayEnabled(),
            backendAvailable = VirtualDisplayController.isBackendAvailable(rootAvailable(), lsposedAvailable()),
            requested = requested,
            keepVirtual = virtualSessionRequested || CanvasRoutingPolicy.isVirtualDisplay(activeDisplayId),
            targetPackage = targetPackage,
            foregroundPackage = AgentAccessibilityService.current()?.currentPackageName(Display.DEFAULT_DISPLAY),
            ownPackage = requireContext().packageName,
        )
    }

    private fun virtualLaunchError(code: String, snapshot: VirtualDisplaySnapshot? = null): String {
        val detail = when (code) {
            "VIRTUAL_DISPLAY_DISABLED" -> "虚拟屏未启用"
            "VIRTUAL_DISPLAY_BACKEND_UNAVAILABLE" -> "虚拟屏需要已授权的 Root 或已连接的系统后端"
            "VIRTUAL_APP_CONFLICT" -> "目标是主屏专用界面，或正在手机主屏前台使用"
            "VIRTUAL_DISPLAY_CREATE_FAILED", "FRAME_SOURCE_CREATE_FAILED" -> "无法创建虚拟屏或图像源"
            "LAUNCH_REJECTED" -> "系统拒绝在虚拟屏启动此应用"
            "LAUNCH_UNCONFIRMED" -> "启动结果未确认，请先检查画面，不要重复启动"
            "HANDOFF_UNCONFIRMED" -> "原应用移交结果未确认，请先检查画面"
            "DISPLAY_OR_BRIDGE_LOST" -> "虚拟屏或后端连接已中断"
            else -> "虚拟屏启动未完成，请检查应用、连接或当前会话"
        }
        val marker = "Virtual display tool failed: code=$code state=${snapshot?.readiness?.name ?: "NO_SESSION"}"
        logger.warn(marker)
        return JSONObject(errorResult(code, "$detail；本次未切换到主屏。"))
            .apply { snapshot?.let { putVirtualReadiness(it) } }.toString()
    }

    private fun JSONObject.putVirtualReadiness(snapshot: VirtualDisplaySnapshot) {
        put("readiness", snapshot.readiness.name.lowercase())
        snapshot.failureReason?.let { put("display_failure", it) }
        put("input_ready", snapshot.canTryInput && !snapshot.userControlling)
        put("backend", snapshot.backend.name.lowercase())
        put("session_id", snapshot.sessionId)
    }

    private fun finishVirtualLaunch(result: VirtualDisplayLaunchResult, previous: VirtualDisplayLease?): VirtualDisplaySnapshot? {
        val id = result.acceptedDisplayId?.takeIf(CanvasRoutingPolicy::isVirtualDisplay) ?: return null
        // Pin the actual destination even if the display is lost between accepting launch and observing.
        activeDisplayId = id
        activeDisplayLease = resolveLeaseAfterLaunch(previous)?.takeIf { it.displayId == id }
        deviceController.updateDisplayLease(activeDisplayLease)
        return result.snapshot
    }

    private fun launchApp(args: JSONObject): String {
        if (args.optBoolean("new_session") && args.optString("session_id").isNotBlank())
            return errorResult("INVALID_ARGUMENT", "new_session 与 session_id 不能同时使用")
        selectRequestedSession(args)?.let { return it }
        val newSession = args.optBoolean("new_session")
        if (newSession && !VirtualDisplayController.additionalSessionAvailable(browserRunId))
            return errorResult("DISPLAY_SESSION_LIMIT", "虚拟屏达到上限：每个运行最多 3 个、全局最多 6 个。请先交接已有会话")
        val packageName = args.optString("package_name").trim().ifBlank { null }
        val appName = args.optString("app_name").trim().ifBlank { null }
        val requestedDisplay = CanvasRoutingPolicy.RequestedDisplay.parse(
            args.optString("display", "auto"),
        ) ?: return errorResult("INVALID_ARGUMENT", "display 仅支持 auto、virtual 或 main")
        if (requestedDisplay == CanvasRoutingPolicy.RequestedDisplay.MAIN && (newSession || args.optString("session_id").isNotBlank()))
            return errorResult("INVALID_ARGUMENT", "虚拟屏会话参数不能与 display=main 同时使用")

        val app = if (packageName != null) {
            findAppByPackage(packageName) ?: AppInfo(packageName = packageName, appName = appName ?: packageName)
        } else {
            if (appName == null) {
                return errorResult("INVALID_ARGUMENT", "package_name 和 app_name 至少提供一个")
            }
            val matches = findAppsByName(appName, includeSystem = false)
            val exactMatches = matches.filter { it.appName.equals(appName, ignoreCase = true) }
            when {
                exactMatches.size == 1 -> exactMatches.single()
                matches.size == 1 -> matches.single()
                matches.isEmpty() -> return errorResult(
                    code = "APP_NOT_FOUND",
                    message = "未找到应用：$appName"
                )
                else -> return JSONObject()
                    .put("ok", false)
                    .put("code", "AMBIGUOUS_APP")
                    .put("message", "匹配到多个应用，请指定 package_name")
                    .put("candidates", matches.take(10).toJsonArray())
                    .toString()
            }
        }

        val context = requireContext()
        val launchIntent = context.packageManager.getLaunchIntentForPackage(app.packageName)
        if (launchIntent == null) {
            return errorResult(
                code = "APP_NOT_LAUNCHABLE",
                message = "应用不可启动或未安装：${app.packageName}"
            )
        }
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)

        val plan = planDisplayLaunch(requestedDisplay, app.packageName, newSession || args.optString("session_id").isNotBlank())
        plan.failure?.let { return virtualLaunchError(it) }
        val targetCanvas = requireNotNull(plan.target)

        val existingLease = if (!newSession && currentDisplaySnapshot().active) reacquireActiveDisplayLease() else null
        val launch = if (targetCanvas == CanvasRoutingPolicy.CanvasTarget.VIRTUAL_DISPLAY) {
            VirtualDisplayController.launchAppOnVirtualDisplay(
                context = context,
                packageName = app.packageName,
                appName = app.appName,
                launchIntent = launchIntent,
                rootAvailable = rootAvailable,
                ownerRunId = browserRunId,
                lease = existingLease,
                newSession = newSession,
            )
        } else {
            null
        }

        val launched = if (launch != null) finishVirtualLaunch(launch, existingLease) else null
        val finalDisplayId = if (launch != null) {
            launched?.displayId ?: return virtualLaunchError(launch.snapshot?.failureReason ?: "VIRTUAL_DISPLAY_LAUNCH_FAILED", launch.snapshot)
        } else {
            context.startActivity(launchIntent)
            activeDisplayId = Display.DEFAULT_DISPLAY
            activeDisplayLease = null
            deviceController.updateDisplayLease(null)
            Display.DEFAULT_DISPLAY
        }
        val finalCanvas = if (CanvasRoutingPolicy.isVirtualDisplay(finalDisplayId)) {
            CanvasRoutingPolicy.CanvasTarget.VIRTUAL_DISPLAY.wireName
        } else {
            CanvasRoutingPolicy.CanvasTarget.MAIN_DISPLAY.wireName
        }

        logger.info("Agent local tool action=launch_app outcome=started canvas=$finalCanvas display=$finalDisplayId")
        return addDisplaySessions(JSONObject()
            .put("ok", true)
            .put("tool", "launch_app")
            .put("app_name", app.appName)
            .put("package_name", app.packageName)
            .put("canvas", finalCanvas)
            .put("display_id", finalDisplayId)
            .apply { launched?.let { putVirtualReadiness(it) } })
            .toString()
    }

    private fun presentToUser(args: JSONObject): String {
        selectRequestedSession(args)?.let { return it }
        val context = requireContext()
        val reason = args.optString("reason").trim()
        val vdSnapshot = currentDisplaySnapshot()
        val wasVirtual = vdSnapshot.active || CanvasRoutingPolicy.isVirtualDisplay(activeDisplayId)
        val presented = if (wasVirtual) {
            VirtualDisplayController.handoffToMainDisplay(
                context,
                rootAvailable,
                ownerRunId = browserRunId,
                lease = reacquireActiveDisplayLease(),
            )
        } else {
            true
        }
        if (!presented && wasVirtual) {
            publishedObservation.set(PublishedObservation())
            return errorResult("DISPLAY_HANDOFF_FAILED", "画面交接未确认完成，请重新观察当前会话后重试")
        }
        activeDisplayId = Display.DEFAULT_DISPLAY
        activeDisplayLease = null
        deviceController.updateDisplayLease(null)
        return addDisplaySessions(JSONObject()
            .put("ok", true)
            .put("tool", "present_to_user")
            .put("canvas", CanvasRoutingPolicy.CanvasTarget.MAIN_DISPLAY.wireName)
            .put("display_id", Display.DEFAULT_DISPLAY)
            .put("presented", presented)
            .put("source_session_id", vdSnapshot.sessionId)
            .put("source_display_id", vdSnapshot.displayId))
            .apply {
                if (vdSnapshot.appName.isNotBlank()) put("app_name", vdSnapshot.appName)
                if (vdSnapshot.packageName.isNotBlank()) put("package_name", vdSnapshot.packageName)
                if (reason.isNotBlank()) put("reason", reason)
            }
            .toString()
    }

    private fun openUri(args: JSONObject): String {
        if (args.optBoolean("new_session") && args.optString("session_id").isNotBlank())
            return errorResult("INVALID_ARGUMENT", "new_session 与 session_id 不能同时使用")
        selectRequestedSession(args)?.let { return it }
        val newSession = args.optBoolean("new_session")
        if (newSession && !VirtualDisplayController.additionalSessionAvailable(browserRunId))
            return errorResult("DISPLAY_SESSION_LIMIT", "虚拟屏达到上限：每个运行最多 3 个、全局最多 6 个。请先交接已有会话")
        val uriText = args.optString("uri").trim()
        if (uriText.isBlank()) {
            return errorResult("INVALID_ARGUMENT", "uri 不能为空")
        }
        val uri = Uri.parse(uriText)
        if (uri.scheme.isNullOrBlank()) {
            return errorResult("INVALID_ARGUMENT", "uri 缺少 scheme")
        }
        val context = requireContext()
        val intent = Intent(Intent.ACTION_VIEW, uri)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (!HookSupport.resolvesActivity(context, intent)) {
            return errorResult("NO_ACTIVITY", "没有应用可以处理该 URI")
        }
        val resolvedPkg = context.packageManager.resolveActivity(intent, 0)?.activityInfo?.packageName
        val plan = planDisplayLaunch(CanvasRoutingPolicy.RequestedDisplay.AUTO, resolvedPkg,
            newSession || args.optString("session_id").isNotBlank())
        plan.failure?.let { return virtualLaunchError(it) }
        val targetCanvas = requireNotNull(plan.target)
        val uriLease = if (!newSession && currentDisplaySnapshot().active) reacquireActiveDisplayLease() else null
        val launch = if (targetCanvas == CanvasRoutingPolicy.CanvasTarget.VIRTUAL_DISPLAY) {
            VirtualDisplayController.openUriOnVirtualDisplay(
                context = context,
                intent = intent,
                targetLabel = uri.host ?: uri.scheme.orEmpty(),
                rootAvailable = rootAvailable,
                ownerRunId = browserRunId,
                lease = uriLease,
                newSession = newSession,
            )
        } else {
            null
        }
        val launched = if (launch != null) finishVirtualLaunch(launch, uriLease) else null
        val finalDisplayId = if (launch != null) {
            launched?.displayId ?: return virtualLaunchError(launch.snapshot?.failureReason ?: "VIRTUAL_DISPLAY_LAUNCH_FAILED", launch.snapshot)
        } else {
            context.startActivity(intent)
            activeDisplayId = Display.DEFAULT_DISPLAY
            activeDisplayLease = null
            deviceController.updateDisplayLease(null)
            Display.DEFAULT_DISPLAY
        }
        val finalCanvas = if (CanvasRoutingPolicy.isVirtualDisplay(finalDisplayId)) {
            CanvasRoutingPolicy.CanvasTarget.VIRTUAL_DISPLAY.wireName
        } else {
            CanvasRoutingPolicy.CanvasTarget.MAIN_DISPLAY.wireName
        }
        logger.info("Agent local tool action=open_uri outcome=started canvas=$finalCanvas")
        return addDisplaySessions(JSONObject()
            .put("ok", true)
            .put("tool", "open_uri")
            .put("scheme", uri.scheme?.lowercase(Locale.ROOT))
            .put("canvas", finalCanvas)
            .put("display_id", finalDisplayId)
            .apply { launched?.let { putVirtualReadiness(it) } })
            .also { result ->
                if (uri.scheme.equals("https", true)) {
                    result.put("display_uri", uriText)
                }
            }
            .toString()
    }

    private fun checkRoot(): String {
        val probe = RootAccess.request(requireContext())
        kotlinx.coroutines.runBlocking {
            while (probe.isActive && !closed.get()) kotlinx.coroutines.delay(100)
        }
        if (closed.get()) return errorResult("CANCELLED", "已取消等待 Root 检测")
        val state = RootAccess.state.value
        return JSONObject().put("ok", true).put("tool", "terminal").put("action", "check_root")
            .put("root_available", state.isGranted).put("status", state.status.name.lowercase(Locale.ROOT))
            .put("checking", state.isChecking).put("su_present", state.suPresent)
            .put("uid", if (state.isGranted) 0 else JSONObject.NULL)
            .put("message", if (state.isGranted) "已确认 Root 授权；后续新命令默认使用 Root" else
                "尚未确认 Root 授权；请根据 status 检查授权或检测结果，默认 user 不表示终端不支持 Root")
            .toString()
    }

    private fun findAppByPackage(packageName: String): AppInfo? =
        installedLauncherApps().firstOrNull { it.packageName == packageName }

    private fun findAppsByName(query: String, includeSystem: Boolean): List<AppInfo> {
        val normalizedQuery = query.normalized()
        return installedLauncherApps()
            .asSequence()
            .filter { includeSystem || !it.isSystemApp }
            .mapNotNull { app ->
                val score = app.matchScore(query, normalizedQuery)
                if (score == Int.MAX_VALUE) null else score to app
            }
            .sortedWith(compareBy<Pair<Int, AppInfo>> { it.first }.thenBy { it.second.appName })
            .map { it.second }
            .toList()
    }

    private fun AppInfo.matchScore(rawQuery: String, normalizedQuery: String): Int {
        val normalizedName = appName.normalized()
        val normalizedPackage = packageName.normalized()
        return when {
            packageName.equals(rawQuery, ignoreCase = true) -> 0
            appName.equals(rawQuery, ignoreCase = true) -> 1
            normalizedName == normalizedQuery -> 2
            normalizedPackage.contains(normalizedQuery) -> 3
            normalizedName.contains(normalizedQuery) -> 4
            else -> Int.MAX_VALUE
        }
    }

    private fun installedLauncherApps(): List<AppInfo> {
        val context = requireContext()
        val packageManager = context.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val resolveInfos = packageManager.queryIntentActivities(
            intent,
            PackageManager.ResolveInfoFlags.of(0L)
        )
        val apps = linkedMapOf<String, AppInfo>()
        resolveInfos.forEach { resolveInfo ->
            val activityInfo = resolveInfo.activityInfo ?: return@forEach
            val applicationInfo = activityInfo.applicationInfo ?: return@forEach
            val packageName = applicationInfo.packageName ?: return@forEach
            val appName = resolveInfo.loadLabel(packageManager).toString().trim()
                .takeIf { it.isNotBlank() }
                ?: packageName
            apps.putIfAbsent(
                packageName,
                AppInfo(
                    packageName = packageName,
                    appName = appName,
                    isSystemApp = applicationInfo.flags and ApplicationInfo.FLAG_SYSTEM != 0
                )
            )
        }
        return apps.values.toList()
    }

    private fun requireContext(): Context =
        AgentAppContext.resolve()
            ?: error("无法获取 Android 进程 Context")

    private fun List<AppInfo>.toJsonArray(): JSONArray =
        JSONArray().also { array ->
            forEach { app ->
                array.put(
                    JSONObject()
                        .put("app_name", app.appName)
                        .put("package_name", app.packageName)
                        .put("is_system_app", app.isSystemApp)
                )
            }
        }

    private fun String.normalized(): String =
        trim().lowercase(Locale.ROOT)

    private fun String.isOkJson(): Boolean =
        runCatching { JSONObject(this).optBoolean("ok", false) }.getOrDefault(false)

    private fun JSONObject.optNullableInt(name: String): Int? =
        if (has(name) && !isNull(name)) optInt(name) else null

    private fun requireElementObservation(
        args: JSONObject,
    ): RootShellDeviceController.ElementObservation? {
        val current = publishedObservation.get().elements ?: return null
        val requestedId = args.optString("observation_id").trim()
        return current.takeIf {
            ObservationReferencePolicy.validate(current.id, requestedId) ==
                ObservationReferencePolicy.Status.MATCH
        }
    }

    private fun observationError(args: JSONObject): String {
        val current = publishedObservation.get().elements
        val requestedId = args.optString("observation_id").trim()
        return when (ObservationReferencePolicy.validate(current?.id, requestedId)) {
            ObservationReferencePolicy.Status.NO_OBSERVATION ->
                errorResult("NO_OBSERVATION", "请先调用 observe_screen 获取 UI 节点")
            ObservationReferencePolicy.Status.ID_REQUIRED -> errorResult(
                "OBSERVATION_ID_REQUIRED",
                "节点动作必须携带同一次 observe_screen 返回的 observation_id",
            )
            ObservationReferencePolicy.Status.STALE -> errorResult(
                "STALE_OBSERVATION",
                "observation_id=$requestedId 已过期；当前为 ${current?.id}，请重新观察屏幕",
            )
            ObservationReferencePolicy.Status.MATCH -> errorResult(
                "OBSERVATION_ERROR",
                "观察快照状态异常，请重新观察屏幕",
            )
        }
    }

    // ==================== Skills tools ====================

    private fun skillsList(args: JSONObject): String {
        if (skillTreeMutationUncertain.get()) return nextTurnRequired("Skill 树")
        val indexService = skillIndexService
            ?: return errorResult("SKILLS_UNAVAILABLE", "技能服务未初始化")
        val query = args.optString("query").trim().lowercase()
        val limit = args.optInt("limit", 50).coerceIn(1, 200)
        val entries = indexService.listInstalledSkills()
            .filter { entry -> SkillCompatibilityChecker.evaluate(entry).available }
            .filter { entry -> isVisibleInCurrentRun(entry.id) }
            .filter { entry ->
                if (query.isBlank()) true
                else listOf(entry.id, entry.name, entry.description, entry.skillFilePath, entry.rootPath)
                    .any { it.lowercase().contains(query) }
            }
            .take(limit)
        val items = JSONArray()
        entries.forEach { entry ->
            val capabilities = JSONArray()
            if (entry.hasScripts) capabilities.put("scripts")
            if (entry.hasReferences) capabilities.put("references")
            if (entry.hasAssets) capabilities.put("assets")
            if (entry.hasEvals) capabilities.put("evals")
            items.put(
                JSONObject()
                    .put("id", entry.id)
                    .put("name", entry.name)
                    .put("description", entry.description)
                    .put("enabled", entry.enabled)
                    .put("source", entry.source)
                    .put("version", entry.provenance?.version ?: entry.declaration.version ?: JSONObject.NULL)
                    .put("priority", entry.declaration.priority)
                    .put("declaredTools", JSONArray(entry.declaration.allowedTools))
                    .put("rootPath", entry.rootPath)
                    .put("skillFilePath", entry.skillFilePath)
                    .put("capabilities", capabilities)
            )
        }
        return JSONObject()
            .put("ok", true)
            .put("query", query)
            .put("count", entries.size)
            .put("items", items)
            .toString()
    }

    private fun skillsRead(args: JSONObject): String {
        if (skillTreeMutationUncertain.get()) return nextTurnRequired("Skill 树")
        val indexService = skillIndexService
            ?: return errorResult("SKILLS_UNAVAILABLE", "技能服务未初始化")
        val loader = skillLoader
            ?: return errorResult("SKILLS_UNAVAILABLE", "技能加载器未初始化")
        val skillId = args.optString("skillId").trim()
        if (skillId.isBlank()) return errorResult("MISSING_PARAM", "缺少 skillId")
        val maxChars = args.optInt("maxChars", 16_000).coerceIn(512, 64_000)
        val entry = indexService.findInstalledSkill(skillId)
            ?: return errorResult("NOT_FOUND", "未找到 skill：$skillId")
        if (!isVisibleInCurrentRun(entry.id)) return nextTurnRequired(entry.id)
        val compat = SkillCompatibilityChecker.evaluate(entry)
        if (!compat.available) return errorResult("INCOMPATIBLE", compat.reason ?: "当前环境不可用")
        val resolved = loader.load(entry, "agent 主动读取 skill")
            ?: return errorResult("READ_FAILED", "读取 SKILL.md 失败：${entry.skillFilePath}")
        val page = try { io.github.mangi.nexo.agent.skill.SkillTextPage.read(resolved.bodyMarkdown, skillTextOffset(args), maxChars) }
            catch (error: IllegalArgumentException) { return errorResult("INVALID_OFFSET", error.message ?: "offset 无效") }
        val references = JSONArray()
        resolved.loadedReferences.forEach { references.put(it) }
        val frontmatter = JSONObject()
        resolved.frontmatter.forEach { (k, v) -> frontmatter.put(k, v) }
        return JSONObject()
            .put("ok", true)
            .put("id", entry.id)
            .put("name", entry.name)
            .put("description", entry.description)
            .put("source", entry.source)
            .put("version", entry.provenance?.version ?: entry.declaration.version ?: JSONObject.NULL)
            .put("priority", entry.declaration.priority)
            .put("declaredTools", JSONArray(entry.declaration.allowedTools))
            .put("rootPath", entry.rootPath)
            .put("skillFilePath", entry.skillFilePath)
            .put("scriptsDir", resolved.scriptsDir ?: JSONObject.NULL)
            .put("runtimePreparationTool", "skills_prepare_runtime")
            .put("runtimePreparationRequired", entry.hasScripts || entry.hasAssets)
            .put("assetsDir", resolved.assetsDir ?: JSONObject.NULL)
            .put("references", references)
            .put("frontmatter", frontmatter)
            .put("bodyMarkdown", page.text)
            .put("offset", page.offset).put("next_offset", page.nextOffset ?: JSONObject.NULL)
            .put("offsetUnit", "utf16-code-unit").put("totalChars", page.totalChars).put("truncated", page.truncated)
            .toString()
    }

    private fun skillsReadResource(args: JSONObject): String {
        if (skillTreeMutationUncertain.get()) return nextTurnRequired("Skill 树")
        val indexService = skillIndexService
            ?: return errorResult("SKILLS_UNAVAILABLE", "技能服务未初始化")
        val reader = skillResourceReader
            ?: return errorResult("SKILLS_UNAVAILABLE", "Skill 资源读取器未初始化")
        val skillId = args.getString("skillId").trim()
        val relativePath = args.getString("relativePath").trim()
        val maxChars = args.optInt("maxChars", 16_000).coerceIn(512, 64_000)
        val entry = indexService.findInstalledSkill(skillId)
            ?: return errorResult("NOT_FOUND", "未找到已启用 Skill：$skillId")
        if (!isVisibleInCurrentRun(entry.id)) return nextTurnRequired(entry.id)
        val compatibility = SkillCompatibilityChecker.evaluate(entry)
        if (!compatibility.available) {
            return errorResult(
                "INCOMPATIBLE",
                compatibility.reason ?: "当前环境不可用",
            )
        }
        return when (val result = reader.readText(entry, relativePath)) {
            is SkillResourceReadResult.Success -> {
                val page = try { io.github.mangi.nexo.agent.skill.SkillTextPage.read(result.text, skillTextOffset(args), maxChars) }
                    catch (error: IllegalArgumentException) { return errorResult("INVALID_OFFSET", error.message ?: "offset 无效") }
                JSONObject()
                    .put("ok", true)
                    .put("skillId", entry.id)
                    .put("relativePath", result.relativePath)
                    .put("text", page.text)
                    .put("truncated", page.truncated)
                    .put("totalChars", page.totalChars)
                    .put("offset", page.offset).put("next_offset", page.nextOffset ?: JSONObject.NULL)
                    .put("offsetUnit", "utf16-code-unit")
                    .toString()
            }
            is SkillResourceReadResult.Failure -> errorResult(
                code = result.error.code.name,
                message = result.error.message,
            )
        }
    }

    private fun skillsPrepareRuntime(args: JSONObject): String {
        if (skillTreeMutationUncertain.get()) return nextTurnRequired("Skill 树")
        val index = skillIndexService ?: return errorResult("SKILLS_UNAVAILABLE", "技能服务未初始化")
        val skillId = args.optString("skillId").trim()
        if (skillId.isBlank()) return errorResult("MISSING_PARAM", "缺少 skillId")
        val selected = index.findInstalledSkill(skillId) ?: return errorResult("NOT_FOUND", "未找到已启用 Skill")
        if (!isVisibleInCurrentRun(selected.id)) return nextTurnRequired(selected.id)
        return try {
            index.withMutationLock {
            val entry = index.listSkillsForManagement(forceRefresh = true)
                .firstOrNull { it.id == selected.id && it.installed && it.enabled }
                ?: return@withMutationLock errorResult("NOT_FOUND", "Skill 已移除或停用")
            val compatibility = SkillCompatibilityChecker.evaluate(entry)
            if (!compatibility.available) return@withMutationLock errorResult("INCOMPATIBLE", compatibility.reason ?: "Skill 当前不可用")
            if (entry.declaration.allowedTools.isNotEmpty() && !io.github.zhh_lgtm.nexo.toolpermissions.AgentToolPolicy(
                    entry.declaration.allowedTools).isAllowed("skills_prepare_runtime")) {
                return@withMutationLock errorResult("SKILL_TOOL_NOT_ALLOWED", "该 Skill 未声明文件写入或终端权限")
            }
            projectWorkspace?.ensurePrepared()
            val workspace = java.io.File(terminalExecutionContext.userWorkspacePath)
            val linuxWorkspace = if (terminalExecutionContext.linuxHostWorkspacePath == workspace.absolutePath) {
                terminalExecutionContext.linuxWorkspacePath
            } else {
                io.github.mangi.nexo.agent.terminal.TerminalRuntime.LINUX_INPUTS_PATH
            }
            val result = index.prepareRuntime(entry, workspace, linuxWorkspace)
            JSONObject().put("ok", true).put("skillId", entry.id)
                .put("androidPath", result.androidPath).put("linuxPath", result.linuxPath)
                .put("contentSha256", result.contentSha256).put("version", result.version ?: JSONObject.NULL)
                .put("fileCount", result.files).put("totalBytes", result.bytes)
                .put("linuxEnvironmentReady", terminalExecutionContext.linuxReady)
                .put("scriptsExecuted", false).put("dependenciesInstalled", false)
                .put("note", "仅准备静态文件；执行时使用已授权的终端与解释器，依赖和厂商占位符须另行处理。")
                .toString()
            }
        } catch (error: Exception) {
            errorResult("SKILL_RUNTIME_PREPARATION_FAILED", error.message?.take(300) ?: "Skill 运行资源准备失败")
        }
    }

    private fun skillTextOffset(args: JSONObject): Int {
        if (!args.has("offset")) return 0
        val raw = args.opt("offset")
        val value = (raw as? Number)?.toString()?.toLongOrNull()
        require(value != null && value in 0L..Int.MAX_VALUE.toLong()) { "offset 必须是文本范围内的非负整数" }
        return value.toInt()
    }

    private fun skillsListCurated(): String {
        val source = githubSkillSource
            ?: return errorResult("SKILL_INSTALLER_UNAVAILABLE", "GitHub Skill 服务未初始化")
        return skillSourceResult {
            val inspection = source.listCurated()
            rememberInspection(
                repository = GitHubSkillRepositoryParser.parse(inspection.repository),
                inspection = inspection,
                rememberDefault = true,
            )
            inspectionResult(inspection)
        }
    }

    private fun skillsInspectGitHub(args: JSONObject): String {
        val source = githubSkillSource
            ?: return errorResult("SKILL_INSTALLER_UNAVAILABLE", "GitHub Skill 服务未初始化")
        return skillSourceResult {
            val repository = GitHubSkillRepositoryParser.resolve(
                repository = args.getString("repository"),
                explicitRef = args.optString("ref").takeIf { args.has("ref") },
                explicitPath = args.optString("path").takeIf { args.has("path") },
            )
            val inspection = source.inspect(repository)
            rememberInspection(
                repository = repository,
                inspection = inspection,
                rememberDefault = repository.ref == null,
            )
            inspectionResult(inspection)
        }
    }

    private fun skillsInstallFromGitHub(args: JSONObject): String {
        val replaceExisting = args.optBoolean("replaceExisting", false)
        return skillSourceResult {
            val requestedRepository = GitHubSkillRepositoryParser.resolve(
                repository = args.getString("repository"),
                explicitRef = args.optString("ref").takeIf { args.has("ref") },
                explicitPath = null,
            )
            val pathsJson = args.getJSONArray("paths")
            val selectedPaths = (0 until pathsJson.length()).map { index ->
                GitHubSkillRepositoryParser.normalizeRelativePath(pathsJson.getString(index))
            }
            if (replaceExisting && selectedPaths.size != 1) {
                return@skillSourceResult errorResult(
                    "SKILL_REPLACE_SCOPE_TOO_BROAD",
                    "一次只能替换一个 Skill 路径；请逐个重试",
                )
            }
            val expectedReplacementId = args.optString("expectedReplacementId").trim()
            val repository = if (replaceExisting) {
                validateReplacementReplay(
                    requestedRepository = requestedRepository,
                    selectedPaths = selectedPaths,
                    expectedReplacementId = expectedReplacementId,
                )?.let { return@skillSourceResult it }
                requestedRepository.copy(ref = pendingSkillConflict.get()!!.commitSha)
            } else {
                val snapshot = inspectedGitHubSnapshots[
                    inspectionKey(requestedRepository.slug, requestedRepository.ref)
                ] ?: return@skillSourceResult errorResult(
                    "SKILL_INSPECTION_REQUIRED",
                    "安装前必须在本轮先检查同一仓库与 ref 的 Skill 候选",
                )
                val invalidSelection = selectedPaths.firstOrNull {
                    it !in snapshot.candidatesByPath
                }
                if (invalidSelection != null) {
                    return@skillSourceResult errorResult(
                        "INVALID_SKILL_SELECTION",
                        "所选路径不在本轮检查返回的候选中：$invalidSelection",
                    )
                }
                val snapshotPrefix = snapshot.prefix
                if (
                    snapshotPrefix != null &&
                    selectedPaths.any {
                        it != snapshotPrefix && !it.startsWith("$snapshotPrefix/")
                    }
                ) {
                    return@skillSourceResult errorResult(
                        "INVALID_SKILL_SELECTION",
                        "所选路径不在本轮检查的目录范围内",
                    )
                }
                requestedRepository.copy(ref = snapshot.commitSha)
            }
            val prefix = requestedRepository.path?.takeUnless { it == "." }
            if (
                prefix != null &&
                selectedPaths.any { it != prefix && !it.startsWith("$prefix/") }
            ) {
                return@skillSourceResult errorResult(
                    "INVALID_SKILL_SELECTION",
                    "所选路径不在 GitHub URL 指定目录内",
                )
            }
            val source = githubSkillSource
                ?: return@skillSourceResult errorResult(
                    "SKILL_INSTALLER_UNAVAILABLE",
                    "GitHub Skill 服务未初始化",
                )
            val installer = skillPackageInstaller
                ?: return@skillSourceResult errorResult(
                    "SKILL_INSTALLER_UNAVAILABLE",
                    "Skill 安装器未初始化",
                )
            source.downloadArchive(repository).use { archive ->
                if (closed.get()) {
                    return@skillSourceResult errorResult(
                        "SKILL_INSTALL_CANCELLED",
                        "Skill 安装已取消，未提交文件",
                    )
                }
                val result = installer.installRepositoryZip(
                    openStream = { archive.file.inputStream() },
                    selectedPaths = selectedPaths,
                    replaceUserSkills = replaceExisting,
                    expectedReplacementIds = if (replaceExisting) {
                        setOf(expectedReplacementId)
                    } else {
                        emptySet()
                    },
                    isCancelled = closed::get,
                )
                installResult(
                    result = result,
                    repository = archive.repository,
                    ref = archive.ref,
                    commitSha = archive.commitSha,
                    selectedPaths = selectedPaths,
                )
            }
        }
    }

    private fun inspectionResult(
        inspection: io.github.mangi.nexo.agent.skill.GitHubSkillInspection,
    ): String {
        val installedIds = skillIndexService
            ?.listSkillsForManagement()
            .orEmpty()
            .filter { it.installed }
            .mapTo(mutableSetOf()) { SkillParser.normalizeSkillLookup(it.id) }
        val items = JSONArray()
        inspection.candidates.forEach { candidate ->
            items.put(
                JSONObject()
                    .put("name", candidate.name)
                    .put("path", candidate.path)
                    .put(
                        "installed",
                        SkillParser.normalizeSkillLookup(candidate.name) in installedIds,
                    ),
            )
        }
        return JSONObject()
            .put("ok", true)
            .put("repository", inspection.repository)
            .put("ref", inspection.ref)
            .put("commitSha", inspection.commitSha)
            .put("prefix", inspection.prefix ?: JSONObject.NULL)
            .put("count", inspection.candidates.size)
            .put("items", items)
            .toString()
    }

    private fun rememberInspection(
        repository: GitHubSkillRepository,
        inspection: GitHubSkillInspection,
        rememberDefault: Boolean,
    ) {
        val snapshot = GitHubInspectionSnapshot(
            commitSha = inspection.commitSha,
            prefix = inspection.prefix,
            candidatesByPath = inspection.candidates.associate { it.path to it.name },
        )
        inspectedGitHubSnapshots[inspectionKey(repository.slug, repository.ref)] = snapshot
        inspectedGitHubSnapshots[inspectionKey(repository.slug, inspection.ref)] = snapshot
        inspectedGitHubSnapshots[inspectionKey(repository.slug, inspection.commitSha)] = snapshot
        if (rememberDefault) {
            inspectedGitHubSnapshots[inspectionKey(repository.slug, null)] = snapshot
        }
    }

    private fun inspectionKey(repository: String, ref: String?): String =
        "${repository.lowercase(Locale.ROOT)}@${ref.orEmpty()}"

    private fun validateReplacementReplay(
        requestedRepository: GitHubSkillRepository,
        selectedPaths: List<String>,
        expectedReplacementId: String,
    ): String? {
        val pending = pendingSkillConflict.get() ?: return errorResult(
            "SKILL_REPLACE_CAPABILITY_REQUIRED",
            "没有可供精确重放的 Skill 冲突",
        )
        if (
            !requestedRepository.slug.equals(pending.repository, ignoreCase = true) ||
            requestedRepository.ref != pending.commitSha ||
            selectedPaths.singleOrNull() != pending.selectedPath ||
            expectedReplacementId != pending.expectedReplacementId
        ) {
            return errorResult(
                "SKILL_REPLACE_CAPABILITY_MISMATCH",
                "覆盖参数必须精确重放冲突结果中的仓库、commitSha、路径与 Skill ID",
            )
        }
        return null
    }

    private fun isVisibleInCurrentRun(skillId: String): Boolean {
        val normalized = SkillParser.normalizeSkillLookup(skillId)
        return normalized in runAvailableSkillIds && normalized !in mutatedSkillIds
    }

    private fun nextTurnRequired(skillId: String): String = errorResult(
        "NEXT_TURN_REQUIRED",
        "Skill $skillId 在本轮已安装或变更，将从下一轮对话开始可用",
    )

    private fun installResult(
        result: SkillInstallResult,
        repository: String,
        ref: String,
        commitSha: String,
        selectedPaths: List<String>,
    ): String = when (result) {
        is SkillInstallResult.Success -> {
            pendingSkillConflict.set(null)
            val installed = JSONArray()
            result.installed.forEach { skill ->
                mutatedSkillIds += SkillParser.normalizeSkillLookup(skill.id)
                installed.put(
                    JSONObject()
                        .put("id", skill.id)
                        .put("name", skill.name),
                )
            }
            JSONObject()
                .put("ok", true)
                .put("repository", repository)
                .put("ref", ref)
                .put("commitSha", commitSha)
                .put("selectedPaths", JSONArray(selectedPaths))
                .put("installed", installed)
                .put("available", "next_turn")
                .put("scriptsExecuted", false)
                .put("message", "Skill 已安装并启用，将从下一轮对话开始可用；安装过程未执行脚本")
                .toString()
        }
        is SkillInstallResult.Conflict -> {
            val conflicts = JSONArray()
            result.conflicts.forEach { conflict ->
                conflicts.put(
                    JSONObject()
                        .put("id", conflict.id)
                        .put("name", conflict.name)
                        .put("replaceAllowed", conflict.replaceAllowed),
                )
            }
            pendingSkillConflict.set(
                result.conflicts.singleOrNull()
                    ?.takeIf { it.replaceAllowed && selectedPaths.size == 1 }
                    ?.let { conflict ->
                        PendingSkillConflictCapability(
                            repository = repository,
                            commitSha = commitSha,
                            selectedPath = selectedPaths.single(),
                            expectedReplacementId = conflict.id,
                            expectedReplacementName = conflict.name,
                        )
                    },
            )
            JSONObject()
                .put("ok", false)
                .put("code", "SKILL_CONFLICT")
                .put("message", "Skill 已存在；可替换的单个用户 Skill 可按返回参数直接重试，内置 Skill 不可覆盖")
                .put("repository", repository)
                .put("ref", ref)
                .put("commitSha", commitSha)
                .put("selectedPaths", JSONArray(selectedPaths))
                .put("conflicts", conflicts)
                .toString()
        }
        is SkillInstallResult.Failure -> {
            if (result.error.code == SkillInstallErrorCode.COMMIT_FAILED) {
                skillTreeMutationUncertain.set(true)
            }
            errorResult(
                code = result.error.code.name,
                message = result.error.message,
            )
        }
    }

    private inline fun skillSourceResult(block: () -> String): String = try {
        block()
    } catch (failure: GitHubSkillSourceException) {
        errorResult(failure.code, failure.message ?: "GitHub Skill 请求失败")
    }

    private fun errorResult(code: String, message: String): String =
        JSONObject()
            .put("ok", false)
            .put("code", code)
            .put("message", message)
            .toString()

    private fun textResult(content: String): AgentModelClient.ToolResult =
        AgentModelClient.ToolResult(content)

    private data class ScreenPoint(val x: Int, val y: Int)

    private class InvalidToolArgumentException(message: String) : IllegalArgumentException(message)

    private data class PublishedObservation(
        val elements: RootShellDeviceController.ElementObservation? = null,
        val coordinateSpace: RootShellDeviceController.CoordinateSpace? = null,
        val generation: Long? = null,
        val disconnectCount: Int = -1,
        val manualInputGeneration: Long = -1,
    )

    private data class GitHubInspectionSnapshot(
        val commitSha: String,
        val prefix: String?,
        val candidatesByPath: Map<String, String>,
    )

    /** 手势经过状态胶囊时让它暂时穿透并淡出；在虚拟屏内操作时不干扰物理屏胶囊。 */
    private fun <T> clearOverlay(displayId: Int, vararg points: ScreenPoint, gesture: () -> T): T {
        if (CanvasRoutingPolicy.isVirtualDisplay(displayId)) {
            return gesture()
        }
        val area = Rect(
            points.minOf { it.x },
            points.minOf { it.y },
            points.maxOf { it.x } + 1,
            points.maxOf { it.y } + 1,
        )
        return AgentOverlayClearance.around(area, gesture)
    }

    private fun showTap(x: Int, y: Int, displayId: Int = Display.DEFAULT_DISPLAY) {
        if (CanvasRoutingPolicy.isVirtualDisplay(displayId)) {
            VirtualDisplayController.emitTapEffect(x, y, longPress = false, lease = activeDisplayLease)
        } else {
            GestureIndicator.showTap(context, x, y)
        }
    }

    private fun showLongPress(
        x: Int,
        y: Int,
        durationMs: Int,
        displayId: Int = Display.DEFAULT_DISPLAY,
    ) {
        if (CanvasRoutingPolicy.isVirtualDisplay(displayId)) {
            VirtualDisplayController.emitTapEffect(x, y, longPress = true, lease = activeDisplayLease)
        } else {
            GestureIndicator.showLongPress(context, x, y, durationMs)
        }
    }

    private fun showSwipe(
        x1: Int,
        y1: Int,
        x2: Int,
        y2: Int,
        durationMs: Int,
        displayId: Int = Display.DEFAULT_DISPLAY,
    ) {
        if (CanvasRoutingPolicy.isVirtualDisplay(displayId)) {
            VirtualDisplayController.emitSwipeEffect(x1, y1, x2, y2, durationMs, lease = activeDisplayLease)
        } else {
            GestureIndicator.showSwipe(context, x1, y1, x2, y2, durationMs)
        }
    }

    private data class AppInfo(
        val packageName: String,
        val appName: String,
        val isSystemApp: Boolean = false
    )

    private companion object {
        const val MAX_DELIVERABLE_BYTES = 32L * 1024 * 1024
        val DEVICE_DIRECT_TOOL_NAMES = io.github.mangi.nexo.agent.model.AgentPhoneToolCatalog.direct + setOf(
            "set_alarm",
            "set_timer",
            "device_status",
            "inspect_app",
            "network_info",
            "top_memory_apps",
            "top_storage_apps",
            "media_control",
            "set_volume",
        )
        val DEVICE_SENSITIVE_READ_TOOL_NAMES = io.github.mangi.nexo.agent.context.PersonalSearchTools.names + io.github.mangi.nexo.agent.model.AgentPhoneToolCatalog.reads + setOf(
            "search_notes", "search_system_memories",
            "get_setting",
            "wifi_credentials",
            "recent_notifications",
            "search_notification_history",
            "recent_app_activity",
            "app_usage_summary",
            "get_current_location",
            "get_device_environment",
            "list_alarms",
            "list_active_timers",
            "search_clipboard_history",
            "get_health_summary",
            "read_sms_code",
            "get_logcat",
            "search_media",
            "search_audio",
            "search_recordings",
            "search_files",
            "search_calendar_events",
            "search_contacts",
            "search_call_history",
            "search_messages",
            "search_downloads",
            "search_coloros_notes",
            "search_coloros_recordings",
            "search_recording_summaries",
            "search_coloros_memories",
            "search_saved_places",
            "search_personal_orders",
            "search_qq_chat_images",
            "search_wechat_chat_images",
        )
        val DEVICE_SENSITIVE_ACTION_TOOL_NAMES = io.github.mangi.nexo.agent.model.AgentPhoneToolCatalog.writes + setOf(
            "set_setting",
            "set_device_state",
            "app_state_control",
        )
        val DEVICE_TOOL_NAMES =
            DEVICE_DIRECT_TOOL_NAMES + DEVICE_SENSITIVE_READ_TOOL_NAMES +
                DEVICE_SENSITIVE_ACTION_TOOL_NAMES
        val MEMORY_TOOL_NAMES = setOf("memory_get", "memory_write")
    }
}

private val AFTER_ACTION_OPTIONS = AgentScreenObservationContract.Options(
    includeScreenshot = false,
    includeUiTree = true,
    maxNodes = 30,
)

/** append 超过该长度改走粘贴路径；逐字键入的增量重建对长文本既慢又容易被输入法打断。 */
private const val TYPE_TEXT_INCREMENTAL_CHARS = 200

/** 归一化坐标上界：0–999，与主流 GUI 模型的输出习惯一致。 */
private const val NORMALIZED_MAX = 999
