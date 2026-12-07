package io.github.mangi.nexo.agent.plugin2

import io.github.mangi.nexo.agent.runtime.RuntimeInvocationScope
import io.github.zhh_lgtm.nexo.kernel.api.PluginInvocationPath
import kotlinx.coroutines.CancellationException
import org.json.JSONObject

internal data class Plugin2EventDispatchOutcome(
    val pluginId: String,
    val handler: String,
    val event: String,
    val ok: Boolean,
    val result: JSONObject? = null,
    val error: String? = null,
)

/**
 * Invocation Path #5 (`SYSTEM_EVENT_OR_SCHEDULE`): deterministic, 0-token dispatcher for
 * `Plugin2HookEvents` (including `schedule.fired` & `system.event`), manifest `triggers`,
 * and scheduled task `pluginAction` execution under `PolicyOrigin.AUTOMATION_TASK`.
 *
 * Supports BOTH QuickJS and Ubuntu Python/Node plugins cleanly.
 */
internal class Plugin2EventDispatcher(
    private val runtimeManager: Plugin2RuntimeManager,
) {

    suspend fun dispatchEvent(
        event: String,
        payload: JSONObject = JSONObject(),
        recipientPluginId: String? = null,
    ): List<Plugin2EventDispatchOutcome> {
        if (RuntimeInvocationScope.controller?.isOnDeviceOnly == true || runtimeManager.store.isSafeMode()) {
            return emptyList()
        }
        val candidates = if (!recipientPluginId.isNullOrBlank()) {
            listOfNotNull(runtimeManager.store.findRecord(recipientPluginId)?.takeIf { it.isOperational(false) })
        } else {
            runtimeManager.store.listOperational()
        }
        val outcomes = mutableListOf<Plugin2EventDispatchOutcome>()
        for (record in candidates) {
            if (record.manifest.runtime == null) continue
            val matchedHandlers = buildList {
                record.manifest.contributes.hooks
                    .filter { it.event == event && it.mode == "observe" }
                    .forEach { add(it.handler) }
                record.manifest.triggers
                    .filter { it.event == event }
                    .forEach { add(it.handler) }
            }.distinct()
            for (handler in matchedHandlers) {
                if (RuntimeInvocationScope.controller?.isOnDeviceOnly == true) return outcomes
                val eventPayload = JSONObject(payload.toString())
                    .put("_event", event)
                    .put("_invocationPath", PluginInvocationPath.SYSTEM_EVENT_OR_SCHEDULE.wireValue)
                val outcome = try {
                    val result = runtimeManager.invokeHandler(
                        pluginId = record.id,
                        handler = handler,
                        args = eventPayload,
                        expectedRecord = record,
                        invocationPath = PluginInvocationPath.SYSTEM_EVENT_OR_SCHEDULE,
                    )
                    Plugin2EventDispatchOutcome(
                        pluginId = record.id,
                        handler = handler,
                        event = event,
                        ok = true,
                        result = result,
                    )
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Throwable) {
                    val msg = failure.message ?: failure.javaClass.simpleName
                    runtimeManager.appendLog(record.id, "WARN", "event $event [$handler] failed: $msg")
                    Plugin2EventDispatchOutcome(
                        pluginId = record.id,
                        handler = handler,
                        event = event,
                        ok = false,
                        error = msg,
                    )
                }
                outcomes += outcome
            }
        }
        try {
            runtimeManager.watcherEngine.dispatchEventWatchers(event, payload, recipientPluginId)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            // Watcher errors are already recorded per watcher snapshot.
        }
        return outcomes
    }

    suspend fun dispatchScheduledAction(
        pluginId: String,
        handlerOrTool: String,
        args: JSONObject = JSONObject(),
        taskRunId: String = "",
    ): JSONObject {
        val record = requirePlugin2InvocationRecord(
            current = runtimeManager.store.findRecord(pluginId),
            expected = null,
            safeMode = runtimeManager.store.isSafeMode(),
        )
        val resolvedHandler = record.manifest.contributes.tools
            .firstOrNull {
                it.id == handlerOrTool ||
                    Plugin2Store.qualifyToolName(record.id, it.id) == handlerOrTool ||
                    it.handler == handlerOrTool
            }?.handler
            ?: handlerOrTool
        require(resolvedHandler.isNotBlank()) { "定时任务未指定插件处理器" }
        val payload = JSONObject(args.toString()).apply {
            if (taskRunId.isNotBlank()) put("_taskRunId", taskRunId)
            put("_event", Plugin2HookEvents.SCHEDULE_FIRED)
            put("_invocationPath", PluginInvocationPath.SYSTEM_EVENT_OR_SCHEDULE.wireValue)
        }
        return runtimeManager.invokeHandler(
            pluginId = record.id,
            handler = resolvedHandler,
            args = payload,
            expectedRecord = record,
            invocationPath = PluginInvocationPath.SYSTEM_EVENT_OR_SCHEDULE,
        )
    }
}
