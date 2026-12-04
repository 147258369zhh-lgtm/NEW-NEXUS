package io.github.mangi.nexo.agent.runtime

import io.github.zhh_lgtm.nexo.run.RunResourceScope
import kotlinx.coroutines.asContextElement
import kotlin.coroutines.CoroutineContext

/** Trusted synchronous tool boundary; never derived from model parameters. */
internal object RuntimeInvocationScope {
    private val owner=ThreadLocal<AgentRunController?>()
    private val resources = ThreadLocal<RunResourceScope?>()
    private val invoker = ThreadLocal<io.github.mangi.nexo.agent.model.AgentModelClient.ToolExecutor?>()
    private val publisher = ThreadLocal<((io.github.mangi.nexo.agent.packages.CapabilityPackage) -> String)?>()
    data class ToolInvocation(val callId: String, val toolName: String, val providerId: String, val model: String,
        val messagesJson: String, val hasLazyDiscovery: Boolean = false, val embeddedModel: Boolean = false,
        val operationId: String = "")
    private val invocation = ThreadLocal<ToolInvocation?>()
    private val deviceTrace = ThreadLocal<DeviceExecutionTrace?>()
    private val egressRecipientCheck = ThreadLocal<(() -> Boolean)?>()
    val toolInvocation: ToolInvocation? get() = invocation.get()
    val workshopPublisher get() = publisher.get()
    val controller: AgentRunController? get()=owner.get()
    val resourceScope: RunResourceScope? get() = resources.get()
    val nestedToolExecutor: io.github.mangi.nexo.agent.model.AgentModelClient.ToolExecutor? get() = invoker.get()

    /** Capture at the synchronous entry, then restore on every coroutine dispatcher hop. */
    fun coroutineContext(controller: AgentRunController? = this.controller): CoroutineContext =
        owner.asContextElement(controller) + resources.asContextElement(resourceScope) +
            invoker.asContextElement(nestedToolExecutor) + invocation.asContextElement(toolInvocation) +
            publisher.asContextElement(workshopPublisher) + deviceTrace.asContextElement(deviceTrace.get()) +
            egressRecipientCheck.asContextElement(egressRecipientCheck.get())

    fun isEgressRecipientCurrent(): Boolean = egressRecipientCheck.get()?.invoke() ?: true

    fun <T> withEgressRecipientCheck(check: (() -> Boolean)?, action: () -> T): T {
        val before = egressRecipientCheck.get()
        egressRecipientCheck.set(check)
        return try { action() } finally {
            if (before == null) egressRecipientCheck.remove() else egressRecipientCheck.set(before)
        }
    }

    fun recordDeviceExecution(channel: DeviceExecutionChannel, stage: DeviceExecutionStage) {
        deviceTrace.get()?.record(channel, stage)
    }

    fun <T> withDeviceExecutionTrace(trace: DeviceExecutionTrace?, action: () -> T): T {
        val before = deviceTrace.get()
        deviceTrace.set(trace)
        return try { action() } finally { if (before == null) deviceTrace.remove() else deviceTrace.set(before) }
    }

    fun <T> withWorkshopPublisher(register: (io.github.mangi.nexo.agent.packages.CapabilityPackage) -> String, action: () -> T): T {
        val before = publisher.get(); publisher.set(register)
        return try { action() } finally { if (before == null) publisher.remove() else publisher.set(before) }
    }

    fun <T> withToolInvocation(value: ToolInvocation, action: () -> T): T {
        val before = invocation.get(); invocation.set(value)
        return try { action() } finally { if (before == null) invocation.remove() else invocation.set(before) }
    }

    fun <T> withResources(scope: RunResourceScope, action: () -> T): T {
        val before = resources.get(); resources.set(scope)
        return try { scope.checkActive(); action() } finally { if (before == null) resources.remove() else resources.set(before) }
    }

    fun <T> withNestedTools(executor: io.github.mangi.nexo.agent.model.AgentModelClient.ToolExecutor, action: () -> T): T {
        val before = invoker.get(); invoker.set(executor)
        return try { action() } finally { if (before == null) invoker.remove() else invoker.set(before) }
    }

    fun <T> withController(controller: AgentRunController, action: () -> T): T {
        val before=owner.get()
        owner.set(controller)
        return try { action() } finally {
            if(before == null) owner.remove() else owner.set(before)
        }
    }
}
