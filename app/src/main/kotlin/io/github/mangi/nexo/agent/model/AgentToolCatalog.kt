package io.github.mangi.nexo.agent.model

import org.json.JSONArray
import io.github.mangi.nexo.agent.tool.AgentToolCapabilities

/** 声明模型可见的工具及其 JSON Schema；不包含任何执行逻辑。 */
internal object AgentToolCatalog {
    fun build(
        terminalTools: Boolean,
        browserTools: Boolean,
        deviceDirectTools: Boolean = true,
        deviceSensitiveReadTools: Boolean = false,
        deviceSensitiveActionTools: Boolean = false,
        skillGitHubDiscovery: Boolean = false,
        skillGitHubInstall: Boolean = false,
        memoryTools: Boolean = false,
        memoryWritable: Boolean = true,
        capabilities: AgentToolCapabilities = AgentToolCapabilities(rootAvailable = true),
        localWebSearch: Boolean = true,
        cloudTools: Boolean = true,
    ): JSONArray =
        capabilities.project(JSONArray().also { tools ->
            AgentContextAppToolCatalog.appendTo(tools)
            AgentGestureToolCatalog.appendTo(tools)
            AgentTextSystemToolCatalog.appendTo(tools, includeWirelessTextInput = capabilities.wirelessAdbAvailable)
            AgentDeviceToolCatalog.appendTo(
                tools,
                directTools = deviceDirectTools,
                sensitiveReadTools = deviceSensitiveReadTools,
                sensitiveActionTools = deviceSensitiveActionTools,
            )
            if (browserTools) {
                AgentWebToolCatalog.appendTo(tools, includeSearch = localWebSearch)
                AgentBrowserToolCatalog.appendTo(tools)
            }
            AgentSkillToolCatalog.appendTo(
                tools,
                githubDiscovery = skillGitHubDiscovery,
                githubInstall = skillGitHubInstall,
                runtimePreparation = terminalTools,
            )
            if (memoryTools) AgentMemoryToolCatalog.appendTo(tools, writable = memoryWritable)
            AgentVoiceToolCatalog.appendTo(tools)
            if (cloudTools) AgentCloudToolCatalog.appendTo(tools)
            AgentLearningToolCatalog.appendTo(tools)
            AgentScheduleToolCatalog.appendTo(tools)
            AgentWorkflowToolCatalog.appendTo(tools)
            NexoAppControlToolCatalog.appendTo(tools)
            io.github.mangi.nexo.agent.plugin2.Plugin2ToolCatalog.appendTo(tools)
            io.github.mangi.nexo.agent.connector.ConnectorToolCatalog.appendTo(tools)
            tools.put(io.github.mangi.nexo.fork.tasks.AgentAutomationTools.schema())
            if (terminalTools) {
                AgentFileVisionToolCatalog.appendTo(tools)
                AgentTerminalToolCatalog.appendTo(tools)
                AgentFileToolCatalog.appendTo(tools)
                AgentProjectToolCatalog.appendTo(tools)
            }
        })
}
