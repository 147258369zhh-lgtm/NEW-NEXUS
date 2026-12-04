package io.github.mangi.nexo.agent.tool

import android.content.Context
import io.github.mangi.nexo.agent.model.AgentModelClient
import io.github.mangi.nexo.agent.model.AgentTerminalToolCatalog
import io.github.mangi.nexo.agent.model.AgentFileToolCatalog
import io.github.mangi.nexo.agent.terminal.OnDeviceWorkspaceRead
import io.github.mangi.nexo.agent.terminal.RootShellTerminalController
import io.github.mangi.nexo.agent.terminal.TerminalExecutionContext
import io.github.mangi.nexo.agent.terminal.TerminalPrivateStorage
import io.github.mangi.nexo.data.repository.RunArtifactCapture
import io.github.mangi.nexo.fork.projects.ProjectWorkspace
import io.github.mangi.nexo.agent.runtime.RuntimeInvocationScope
import java.io.File
import java.util.Locale
import org.json.JSONObject

/** Executes terminal and workspace tools through the controller selected for this run. */
internal class AgentTerminalFileToolDispatcher(
    private val context: Context,
    private val enabled: () -> Boolean,
    private val terminalController: RootShellTerminalController,
    private val terminalContext: TerminalExecutionContext,
    private val projectWorkspace: ProjectWorkspace?,
    private val artifactSubjectType: String?,
    private val artifactSubjectId: String?,
    private val checkRoot: () -> String,
) {
    fun execute(call: AgentModelClient.ToolCall, args: JSONObject): AgentModelClient.ToolResult {
        if (!enabled()) return AgentModelClient.ToolResult(terminalToolsDisabled())
        if (call.name == "download_media") {
            return AgentMediaDownloadTool.execute(context, call, args, artifactSubjectType, artifactSubjectId)
        }
        val raw = when {
            call.name == "deliver_file" -> deliverFile(call, args)
            call.name in AgentTerminalToolCatalog.names -> executeTerminal(call.name, args)
            call.name in AgentFileToolCatalog.names -> executeFile(call, args)
            call.name == "project_workspace_status" || call.name == "project_workspace_publish" -> projectTool(call, args)
            else -> return AgentModelClient.ToolResult(unknownTool(call.name))
        }
        return AgentModelClient.ToolResult(raw)
    }

    private fun executeTerminal(name: String, args: JSONObject): String {
        if (name == "terminal" && args.optString("action").equals("check_root", ignoreCase = true)) {
            return checkRoot()
        }
        if (name == "terminal" && args.optString("action", "exec") in setOf("open", "exec") ||
            name != "terminal" && args.optString("action") == "start") {
            projectWorkspace?.ensurePrepared()
        }
        val roots = terminalScanRoots()
        val startedAt = System.currentTimeMillis()
        val snapshot = if (name == "terminal" && args.optString("action", "exec") == "exec") {
            RunArtifactCapture.snapshotTerminalRoots(roots)
        } else null
        val output = terminalController.executeTool(name, args)
        return RunArtifactCapture.terminalResult(name, args, output, startedAt, roots, snapshot)
    }

    private fun executeFile(call: AgentModelClient.ToolCall, args: JSONObject): String =
        RunArtifactCapture.fileResult(
            context,
            call,
            executeFileRaw(call.name, args),
            artifactSubjectType,
            artifactSubjectId,
            args.optString("environment", "android").equals("linux", ignoreCase = true)
                .takeIf { it }?.let { terminalContext.linuxWorkspacePath to terminalContext.linuxHostWorkspacePath },
        )

    private fun executeFileRaw(name: String, args: JSONObject): String {
        val owner = RuntimeInvocationScope.controller
        if (owner?.isOnDeviceOnly == true) {
            return OnDeviceWorkspaceRead.execute(
                context.filesDir,
                projectWorkspace?.binding?.hostPath,
                name,
                args,
                owner::throwIfCancelled,
            )
        }
        projectWorkspace?.ensurePrepared()
        return terminalController.fileTool(name, args)
    }

    private fun deliverFile(toolCall: AgentModelClient.ToolCall, args: JSONObject): String {
        val owner = RuntimeInvocationScope.controller?.executionIdentity
            ?: return JSONObject().put("ok", false).put("code", "RUN_CONTEXT_REQUIRED").put("message", "当前没有可记录的运行上下文").toString()
        val root = TerminalPrivateStorage.workspace(context.filesDir).canonicalFile
        val raw = args.requiredText("path")
        val environment = args.optString("environment", "android").trim().lowercase(Locale.ROOT)
        if (environment !in setOf("android", "linux")) {
            throw InvalidToolArgumentException("environment 必须是 android 或 linux")
        }
        val candidate = when {
            environment == "linux" && raw == terminalContext.linuxWorkspacePath ->
                File(terminalContext.linuxHostWorkspacePath)
            environment == "linux" && raw.startsWith(terminalContext.linuxWorkspacePath + "/") ->
                File(
                    terminalContext.linuxHostWorkspacePath,
                    raw.removePrefix(terminalContext.linuxWorkspacePath + "/"),
                )
            File(raw).isAbsolute -> File(raw)
            else -> File(root, raw)
        }.canonicalFile
        require(candidate.toPath().startsWith(root.toPath())) {
            "deliver_file 只接受当前 Nexo 私密工作区内的文件；请先把成果复制到工作区"
        }
        require(candidate.isFile && !java.nio.file.Files.isSymbolicLink(candidate.toPath())) {
            "交付目标必须是工作区内的普通文件"
        }
        val size = candidate.length()
        require(size > 0) { "交付文件不能为空" }
        val relative = root.toPath().relativize(candidate.toPath()).toString().replace(File.separatorChar, '/')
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
                sizeBytes = size,
            ),
        )
        val receipt = JSONObject().put("ok", true).put("artifact_id", artifact.id).put("path", relative)
            .put("label", label).put("bytes", size).put("mime_type", artifact.mediaType ?: JSONObject.NULL)
        return io.github.mangi.nexo.data.repository.GeneratedFilesPublicationStore
            .attachReceipt(context, artifact.id, receipt).toString()
    }

    private fun projectTool(toolCall: AgentModelClient.ToolCall, args: JSONObject): String {
        val workspace = projectWorkspace ?: return JSONObject().put("ok", false).put("code", "NO_PROJECT_WORKSPACE").toString()
        workspace.ensurePrepared()
        if (toolCall.name == "project_workspace_status") {
            return workspace.status(args.optInt("offset", 0), args.optInt("limit", 50)).toString()
        }
        val paths = args.getJSONArray("paths")
        return workspace.publish(
            (0 until paths.length()).map(paths::getString), args.getString("change_fingerprint"),
            "${RuntimeInvocationScope.controller?.executionIdentity?.runId?.value}:" + toolCall.id,
        ).toString()
    }

    private fun terminalScanRoots(): List<RunArtifactCapture.TerminalScanRoot> = buildList {
        add(RunArtifactCapture.TerminalScanRoot("android", TerminalPrivateStorage.workspace(context.filesDir)))
        projectWorkspace?.binding?.hostPath?.takeIf(String::isNotBlank)?.let {
            add(RunArtifactCapture.TerminalScanRoot("android", File(it)))
        }
        terminalContext.linuxHostWorkspacePath.takeIf(String::isNotBlank)?.let {
            add(RunArtifactCapture.TerminalScanRoot("linux", File(it), terminalContext.linuxWorkspacePath))
        }
    }

    private fun terminalToolsDisabled(): String = JSONObject()
        .put("ok", false).put("code", "TERMINAL_TOOLS_DISABLED").put("message", "请先启用终端/文件工具").toString()

    private fun unknownTool(name: String): String = JSONObject()
        .put("ok", false).put("code", "UNKNOWN_TOOL").put("message", "未知工具：$name").toString()

    companion object {
        val names = AgentTerminalToolCatalog.names + AgentFileToolCatalog.names +
            setOf("project_workspace_status", "project_workspace_publish")
    }
}
