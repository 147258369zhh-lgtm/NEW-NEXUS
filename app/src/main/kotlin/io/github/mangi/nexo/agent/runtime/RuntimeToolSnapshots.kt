package io.github.mangi.nexo.agent.runtime

import android.content.Context
import androidx.core.os.trace
import io.github.mangi.nexo.agent.capability.ApiConnectorSnapshot
import io.github.mangi.nexo.agent.capability.A2ARunSnapshot
import io.github.mangi.nexo.agent.mcp.McpRunSnapshot
import io.github.mangi.nexo.agent.dsh.DshRunSnapshot
import io.github.mangi.nexo.agent.packages.PackageRunSnapshot
import io.github.mangi.nexo.agent.packages.CapabilityPackageStore
import io.github.mangi.nexo.core.AndroidAgentLogger
import io.github.mangi.nexo.core.safeLogType
import io.github.mangi.nexo.data.model.ConversationSubject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.json.JSONObject

/** Optional connector catalogs are captured once and shared by route bindings and model schemas. */
internal data class RuntimeToolSnapshots(
    val mcp: McpRunSnapshot,
    val api: ApiConnectorSnapshot,
    val a2a: A2ARunSnapshot,
    val packages: PackageRunSnapshot,
    val dsh: DshRunSnapshot,
) {
    companion object {
        fun load(appContext: Context, request: AgentRuntimeWire.RunRequest, runController: AgentRunController,
            conversationId: String?, meetingId: String?): RuntimeToolSnapshots = trace("Nexo/runtime external tools") {
            if (runController.isOnDeviceOnly) return@trace RuntimeToolSnapshots(McpRunSnapshot.EMPTY,
                ApiConnectorSnapshot.EMPTY, A2ARunSnapshot.EMPTY, PackageRunSnapshot.EMPTY, DshRunSnapshot.EMPTY)
            val mcpSnapshot = RuntimeInvocationScope.withController(runController) { runBlocking(RuntimeInvocationScope.coroutineContext()) {
                runCatching { McpRunSnapshot.load() }.getOrElse { throwable ->
                    if (throwable is kotlinx.coroutines.CancellationException || throwable is AgentRunCancelledException ||
                        throwable is AgentRunPauseException) throw throwable
                    runController.throwIfStopped()
                    AndroidAgentLogger.warnThrottled("agent_mcp_snapshot_failed") {
                        "MCP tool snapshot unavailable: type=${throwable.safeLogType()}"
                    }
                    McpRunSnapshot.EMPTY
                }
            } }
            val apiSnapshot = runCatching { ApiConnectorSnapshot.load(appContext) }.getOrElse { throwable ->
                if (throwable is CancellationException || throwable is AgentRunCancelledException || throwable is AgentRunPauseException) throw throwable
                runController.throwIfStopped()
                AndroidAgentLogger.warnThrottled("agent_api_snapshot_failed") {
                    "REST API tool snapshot unavailable: type=${throwable.safeLogType()}"
                }
                ApiConnectorSnapshot.EMPTY
            }
            val a2aSnapshot = runCatching { runBlocking { A2ARunSnapshot.load(appContext) } }.getOrElse { throwable ->
                if (throwable is CancellationException || throwable is AgentRunCancelledException || throwable is AgentRunPauseException) throw throwable
                runController.throwIfStopped()
                AndroidAgentLogger.warnThrottled("agent_a2a_snapshot_failed") { "A2A tool snapshot unavailable: type=${throwable.safeLogType()}" }
                A2ARunSnapshot.EMPTY
            }
            val packageSnapshot = runCatching {
                // Seed every shipped pack before a real run. PackageRunSnapshot keeps
                // the lightweight compatibility bootstrap for package-center/tests.
                CapabilityPackageStore(appContext).ensureBuiltinPackages()
                val packageAction = request.handoff
                    ?.takeIf { request.operation == AgentRuntimeWire.OP_PACKAGE_ACTION && it.source == RuntimePackageActions.SOURCE }
                    ?.let { JSONObject(it.payload) }
                PackageRunSnapshot.load(appContext, requestedTool = packageAction?.optString("tool"),
                    uiAction = packageAction?.optJSONObject("arguments")?.optString("actionId")?.isNotBlank() == true,
                    expectedDigest = packageAction?.optString("digest")?.takeIf(String::isNotBlank))
            }.getOrElse { throwable ->
                if (throwable is CancellationException || throwable is AgentRunCancelledException || throwable is AgentRunPauseException) throw throwable
                runController.throwIfStopped()
                AndroidAgentLogger.warnThrottled("agent_package_snapshot_failed") { "Package tool snapshot unavailable: type=${throwable.safeLogType()}" }
                PackageRunSnapshot.EMPTY
            }
            val dshSnapshot = runCatching { DshRunSnapshot.load(appContext, when {
                meetingId != null -> ConversationSubject.meeting(meetingId).key
                conversationId != null -> ConversationSubject.chat(conversationId).key
                else -> null
            }) }.getOrElse { throwable ->
                if (throwable is CancellationException || throwable is AgentRunCancelledException || throwable is AgentRunPauseException) throw throwable
                runController.throwIfStopped()
                AndroidAgentLogger.warnThrottled("agent_dsh_snapshot_failed") { "DSH tool snapshot unavailable: type=${throwable.safeLogType()}" }
                DshRunSnapshot.EMPTY
            }
            RuntimeToolSnapshots(mcpSnapshot, apiSnapshot, a2aSnapshot, packageSnapshot, dshSnapshot)
        }
    }
}
