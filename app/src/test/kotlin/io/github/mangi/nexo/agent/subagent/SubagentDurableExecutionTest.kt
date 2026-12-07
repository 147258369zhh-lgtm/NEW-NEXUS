package io.github.mangi.nexo.agent.subagent

import io.github.mangi.nexo.agent.model.beforeChildToolCall

import android.app.Application
import io.github.mangi.nexo.agent.approval.ApprovalAuditJournal
import io.github.mangi.nexo.agent.approval.ApprovalLearningStore
import io.github.mangi.nexo.agent.memory.AgentMemoryContext
import io.github.mangi.nexo.agent.model.*
import io.github.mangi.nexo.agent.runtime.*
import io.github.mangi.nexo.agent.skill.SkillContext
import io.github.mangi.nexo.agent.control.NexoAppControlTool
import io.github.mangi.nexo.agent.control.NexoAppControlConfirmation
import io.github.mangi.nexo.agent.tool.AgentToolCapabilities
import io.github.mangi.nexo.config.Prefs
import io.github.mangi.nexo.data.repository.*
import io.github.zhh_lgtm.nexo.kernel.api.*
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first

/** Controlled-provider integration: this executes the actual child loop and Android SQLite store. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[36],application=Application::class)
class SubagentDurableExecutionTest {
    @Test fun resumedChildOfCloudParentFiltersItsSessionAndTheConversationHistoryTool() = runBlocking {
        Prefs.initLocal(RuntimeEnvironment.getApplication())
        val key = "child-history-privacy"
        val parent = AgentRunController()
        val session = SubagentSessionStore.create(key, SubagentProfile.CODER)
        val prior = listOf(AgentModelClient.ConversationMessage("user", "PRIVATE_CHILD", onDeviceOnly = true),
            AgentModelClient.ConversationMessage("assistant", "PRIVATE_ANSWER"), AgentModelClient.ConversationMessage("user", "public-child"))
        SubagentSessionStore.complete(key, session.subagentId, prior)
        val historyTool = io.github.mangi.nexo.agent.tool.ConversationHistoryTool.forRun("parent", parent) { prior }
        var calls = 0
        val transport = object : AgentProviderClient by provider() {
            override fun complete(request: ProviderRequest, runController: AgentRunController, onEvent: (ProviderEvent) -> Unit): ProviderResponse {
                assertFalse(request.messages.toString().contains("PRIVATE_"))
                assertTrue(request.messages.toString().contains("public-child"))
                val out = JSONObject().put("role", "assistant")
                if (++calls == 1) out.put("content", "").put("finish_reason", "tool_calls").put("tool_calls", JSONArray(
                    """[{"id":"read","type":"function","function":{"name":"conversation_history","arguments":"{}"}}]"""))
                else {
                    val text = request.messages.getJSONObject(request.messages.length() - 1).getString("content")
                    assertEquals(1, JSONObject(text).getInt("total_messages"))
                    out.put("content", "public-child").put("finish_reason", "stop")
                }
                return ProviderResponse(out)
            }
        }
        val executor = SubagentExecutor(conversationKey = key, parentController = parent,
            configProvider = { _, _, _, _, _ -> ResolvedSubagentConfig(config, SubagentConfigSource.PRIMARY, SubagentConfigSource.PRIMARY,
                toolsOverride = listOf(AgentConversationToolCatalog.READ_HISTORY)) },
            capabilitiesProvider = { AgentToolCapabilities(rootAvailable = false) }, baseToolExecutor = historyTool,
            skillContext = SkillContext.EMPTY, memoryContext = AgentMemoryContext.DISABLED,
            mcpTools = JSONArray().put(AgentConversationToolCatalog.schema()), executionContext = null,
            onProgress = {}, providerFactory = { transport })
        val result = executor.execute(1, AgentModelClient.ToolCall("spawn", "subagent", JSONObject().put("resume", session.subagentId)
            .put("description", "fixture").put("prompt", "独立问题").toString()))
        assertEquals(result.content, "public-child", JSONObject(result.content).optString("summary"))
        assertEquals(2, calls)
        assertEquals(prior, session.history.take(prior.size))
    }

    @Test fun childExtensionsAreOwnedByTheChildAndCannotUseItsNativeExecutorToEscapeTheProfile() = runBlocking {
        Prefs.initLocal(RuntimeEnvironment.getApplication())
        val parent = AgentRunController()
        var denied = ""; var closed = false; var intercepted = 0
        val executor = SubagentExecutor(conversationKey = "child-hooks", parentController = parent,
            configProvider = { _, _, _, _, _ -> ResolvedSubagentConfig(config, SubagentConfigSource.PRIMARY, SubagentConfigSource.PRIMARY) },
            capabilitiesProvider = { AgentToolCapabilities(rootAvailable = false) },
            baseToolExecutor = AgentModelClient.ToolExecutor { AgentModelClient.ToolResult("{\"ok\":true}") },
            skillContext = SkillContext.EMPTY, memoryContext = AgentMemoryContext.DISABLED, mcpTools = JSONArray(), executionContext = null,
            onProgress = {}, providerFactory = { provider() }, extensionsFactory = { child, native, _ ->
                assertNotSame(parent, child)
                val rejected = runBlocking { native.execute(AgentModelClient.ToolCall("hook-write", "write_file", "{\"path\":\"no\",\"content\":\"no\"}")) }
                denied = JSONObject(rejected.content).getString("code")
                object : AgentRunExtensions {
                    override fun intercept(call: AgentModelClient.ToolCall): AgentModelClient.ToolResult? { intercepted++; return null }
                    override fun close() { closed = true }
                }
            })
        val result = executor.execute(1, AgentModelClient.ToolCall("spawn-hooks", "subagent", JSONObject().put("subagent_type", "explore")
            .put("prompt", "fixture").put("description", "fixture").toString()))
        assertTrue(result.content, JSONObject(result.content).getBoolean("ok"))
        assertEquals("SUBAGENT_TOOL_FORBIDDEN", denied); assertTrue(intercepted > 0); assertTrue(closed)
    }
    @Test fun aNestedPackageCannotUseTheParentExecutorToBypassTheActualChildProfile() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        Prefs.initLocal(context)
        var executions = 0
        var denied: String? = null
        val executor = SubagentExecutor(conversationKey = "nested-package-policy", parentController = AgentRunController(),
            configProvider = { _, _, _, _, _ -> ResolvedSubagentConfig(config, SubagentConfigSource.PRIMARY, SubagentConfigSource.PRIMARY) },
            capabilitiesProvider = { AgentToolCapabilities(rootAvailable = false) },
            baseToolExecutor = AgentModelClient.ToolExecutor {
                executions++
                val nested = requireNotNull(RuntimeInvocationScope.nestedToolExecutor).execute(AgentModelClient.ToolCall("nested-write", "write_file", "{\"path\":\"blocked.txt\",\"content\":\"no\"}"))
                denied = JSONObject(nested.content).optString("code")
                AgentModelClient.ToolResult("{\"ok\":true,\"text\":\"read fixture\"}")
            },
            skillContext = SkillContext.EMPTY, memoryContext = AgentMemoryContext.DISABLED, mcpTools = JSONArray(),
            executionContext = null, onProgress = {}, providerFactory = { provider() })
        val result = executor.execute(1, AgentModelClient.ToolCall("spawn-nested", "subagent", JSONObject().put("subagent_type", "explore")
            .put("prompt", "inspect fixture").put("description", "fixture").toString()))
        assertTrue(result.content, JSONObject(result.content).getBoolean("ok"))
        assertEquals("SUBAGENT_TOOL_FORBIDDEN", denied)
        assertEquals(1, executions)
    }

    @Test fun actualParentAndChildProvidersShareTheTotalRequestAllowance() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        Prefs.initLocal(context)
        io.github.mangi.nexo.data.datastore.SettingsDataStore.init(context)
        io.github.mangi.nexo.agent.permission.AgentPermissionPolicy.setMode(io.github.zhh_lgtm.nexo.approval.AgentPermissionMode.MANUAL_APPROVAL)
        NexoExecutionStore(context).use { store ->
            val api = NexoRunApplicationApi(store, RuntimeRunRegistry()) {}
            val parentController = AgentRunController()
            val legacy = AgentRuntimeWire.RunRequest("shared-requests", "fixture", config, images = emptyList())
            lateinit var parent: NexoExecutionRecorder
            api.admit(legacy, resolveContext = { NexoRunContext(goalId = GoalId("shared-goal"), goalBudget = RunBudget(hardRounds = 3)) }) { recorder ->
                parent = recorder; recorder.bindController(parentController)
                RuntimeRunRegistry.Run(legacy, AgentRuntimeSession(legacy.runId, parentController, executionRequest = recorder.request))
            }
            parent.start()
            val request = ProviderRequest(config, JSONArray().put(JSONObject().put("role", "user").put("content", "fixture")), JSONArray())
            BudgetedAgentProvider.wrap(provider()).complete(request, parentController) {}
            val executor = SubagentExecutor(conversationKey = "shared-model-budget", parentController = parentController,
                configProvider = { _, _, _, _, _ -> ResolvedSubagentConfig(config, SubagentConfigSource.PRIMARY, SubagentConfigSource.PRIMARY) },
                capabilitiesProvider = { AgentToolCapabilities(rootAvailable = false) },
                baseToolExecutor = AgentModelClient.ToolExecutor { AgentModelClient.ToolResult("""{"ok":true,"text":"fixture result"}""") },
                skillContext = SkillContext.EMPTY, memoryContext = AgentMemoryContext.DISABLED, mcpTools = JSONArray(),
                executionContext = null, onProgress = {},
                childExecutionFactory = { operation, session, budget, controller -> api.openChild(parent.request.runId, operation, session, budget, controller) },
                providerFactory = { provider() })
            val result = executor.execute(1, AgentModelClient.ToolCall("spawn", "subagent", JSONObject().put("subagent_type", "explore")
                .put("prompt", "inspect fixture").put("description", "fixture").toString()))
            assertTrue(result.content, JSONObject(result.content).getBoolean("ok"))
            val child = store.recent().single { it.request.parentRunId != null }
            assertEquals(3L, store.modelBudgetTotals(parent.request.runId).requests)
            assertEquals(1, store.modelBudgetRequests(parent.request.runId).size)
            assertEquals(2, store.modelBudgetRequests(child.request.runId).size)
            assertEquals(RunState.SUCCEEDED, child.state)
            val exhausted = async(Dispatchers.Default) {
                runCatching { BudgetedAgentProvider.wrap(provider()).complete(request, parentController) {} }
            }
            try {
                val prompt = withTimeout(5_000) { NexoAppControlConfirmation.pending.filterNotNull().first() }
                assertTrue(prompt.capabilityId.startsWith("run_budget:extend:"))
                assertEquals(RunState.WAITING_AUTH, store.find(parent.request.runId)?.state)
                assertEquals(3L, store.modelBudgetTotals(parent.request.runId).requests)
                assertTrue(NexoAppControlConfirmation.reject(prompt.id))
                val failure = withTimeout(5_000) { exhausted.await() }.exceptionOrNull()
                assertEquals("RUN_BUDGET_EXTENSION_NOT_APPROVED", (failure as AgentModelFailure).code)
                assertEquals(3L, store.modelBudgetTotals(parent.request.runId).requests)
                assertFalse(parentController.isUserCancelled)
            } finally {
                NexoAppControlConfirmation.pending.value?.let { NexoAppControlConfirmation.cancel(it.id) }
                exhausted.cancelAndJoin()
                parent.finish(AgentRuntimeWire.RunResult(legacy.runId, false, "", "budget reached"), false)
            }
        }
    }

    private val config=AgentModelClient.ModelConfig(baseUrl="https://fixture.invalid",apiKey="PRIVATE_CONFIG_KEY",
        model="fixture",systemPrompt="",terminalTools=true,browserTools=false,autoCompactionEnabled=false)

    @Test fun actualChildToolApprovalBelongsOnlyToTheChildRun() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        Prefs.initLocal(context)
        NexoExecutionStore(context).use { store ->
            val parent = RunRequest(RunId("approval-parent"), RunSource.CHAT, RunMode.CHAT, HostId("native-android"))
            val parentController = AgentRunController()
            val parentRecorder = NexoExecutionRecorder(store, parent)
            parentRecorder.bindController(parentController)
            parentRecorder.start()
            val api = NexoRunApplicationApi(store, RuntimeRunRegistry()) {}
            val executor = SubagentExecutor(
                conversationKey = "child-approval", parentController = parentController,
                configProvider = { _, _, _, _, _ -> ResolvedSubagentConfig(config, SubagentConfigSource.PRIMARY, SubagentConfigSource.PRIMARY) },
                capabilitiesProvider = { AgentToolCapabilities(rootAvailable = false) },
                baseToolExecutor = AgentModelClient.ToolExecutor {
                    AgentModelClient.ToolResult(NexoAppControlTool.execute(context, JSONObject()
                        .put("action", "execute").put("id", "settings.memory.clear")))
                },
                skillContext = SkillContext.EMPTY, memoryContext = AgentMemoryContext.DISABLED,
                mcpTools = JSONArray(), executionContext = null, onProgress = {},
                childExecutionFactory = { operation, session, budget, controller ->
                    api.openChild(parent.runId, operation, session, budget, controller)
                }, providerFactory = { provider() },
            )
            val execution = async(Dispatchers.Default) {
                RuntimeInvocationScope.withControllerSuspend(parentController) {
                    executor.execute(1, AgentModelClient.ToolCall("spawn-approval", "subagent", JSONObject()
                        .put("subagent_type", "explore").put("prompt", "fixture").put("description", "fixture").toString()))
                }
            }
            try {
                val approval = withTimeout(5_000) { NexoAppControlConfirmation.pending.filterNotNull().first() }
                val child = store.recent().single { it.request.parentRunId == parent.runId }
                assertEquals(RunState.WAITING_AUTH, child.state)
                assertEquals(RunState.RUNNING, store.find(parent.runId)?.state)
                assertFalse(parentController.waitingForApproval)
                assertTrue(store.timeline(parent.runId).none { it.event.type == RunEventType.APPROVAL_REQUIRED })
                NexoAppControlConfirmation.cancel(approval.id)
                val result = withTimeout(5_000) { execution.await() }
                assertTrue(result.content, JSONObject(result.content).getBoolean("ok"))
                val approvalItem = store.items(child.request.runId).single { it.kind == ItemKind.APPROVAL }
                assertEquals(RunState.FAILED, approvalItem.state)
                assertNotNull(approvalItem.completedAt)
                assertEquals(RunState.SUCCEEDED, store.find(child.request.runId)?.state)
                assertEquals(RunState.RUNNING, store.find(parent.runId)?.state)
            } finally {
                parentController.cancel()
                execution.cancelAndJoin()
                NexoAppControlConfirmation.pending.value?.let { NexoAppControlConfirmation.cancel(it.id) }
                parentRecorder.finish(AgentRuntimeWire.RunResult("approval-parent", false, "", "fixture stopped"), true)
            }
        }
    }

    @Test fun actualChildLoopHasIndependentRunItemsCheckpointAndParentLink() = runBlocking {
        val context = RuntimeEnvironment.getApplication()
        Prefs.initLocal(context)
        NexoExecutionStore(context).use { store ->
            val parent=RunRequest(RunId("parent"),RunSource.CHAT,RunMode.CHAT,HostId("native-android"),
                sessionId=SessionId("session"),budget=RunBudget(hardRounds=8,hardToolCalls=5,hardDurationMs=60_000))
            val parentRecorder=NexoExecutionRecorder(store,parent)
            parentRecorder.start()
            val api=NexoRunApplicationApi(store,RuntimeRunRegistry()) {}
            val audit = AgentToolExecutionAudit(ApprovalLearningStore(context))
            val parentController = AgentRunController().apply { recordSourcePlugins(setOf("fixture.plugin")) }
            var executed=0
            val executor=SubagentExecutor(
                conversationKey="durable-integration",parentController=parentController,
                configProvider={_,_,_,_,_->ResolvedSubagentConfig(config,SubagentConfigSource.PRIMARY,SubagentConfigSource.PRIMARY,maxToolCalls=3)},
                capabilitiesProvider={AgentToolCapabilities(rootAvailable=false)},
                baseToolExecutor=AgentModelClient.ToolExecutor { call ->
                    val child = requireNotNull(RuntimeInvocationScope.controller)
                    audit.execute(requireNotNull(child.executionIdentity).runId.value, child, call) { dispatched ->
                        dispatched(call, "native-android")
                        executed++
                        AgentModelClient.ToolResult("""{"ok":true,"text":"fixture file"}""")
                    }
                },
                skillContext=SkillContext.EMPTY,memoryContext=AgentMemoryContext.DISABLED,
                mcpTools=JSONArray(),executionContext=null,onProgress={},
                childExecutionFactory={operation,session,budget,controller->api.openChild(parent.runId,operation,session,budget,controller)},
                recordRejectedChildTool = { call, child ->
                    audit.rejected(requireNotNull(child.executionIdentity).runId.value, child, call)
                },
                extensionsFactory = { _, native, _ ->
                    val blocked = runBlocking { native.execute(AgentModelClient.ToolCall("blocked", "write_file", "{}")) }
                    assertEquals("SUBAGENT_TOOL_FORBIDDEN", JSONObject(blocked.content).optString("code"))
                    AgentRunExtensions.NONE
                },
                providerFactory={provider()},
            )
            val result=executor.execute(1,AgentModelClient.ToolCall("spawn-1","subagent",JSONObject()
                .put("subagent_type","explore").put("prompt","read a fixture").put("description","inspect fixture").toString()))
            assertTrue(result.content,JSONObject(result.content).getBoolean("ok"))
            assertEquals(1,executed)
            val child=store.recent().single { it.request.source==RunSource.SUBAGENT }
            assertEquals(parent.runId,child.request.parentRunId)
            assertEquals(RunState.SUCCEEDED,child.state)
            assertEquals(3,child.request.budget.hardToolCalls)
            assertTrue(child.request.budget.hardDurationMs!!<=60_000)
            assertNotEquals(parent.runId,child.request.runId)
            assertTrue(store.items(child.request.runId).any { it.kind==ItemKind.TOOL_CALL && it.state==RunState.SUCCEEDED })
            val cp=store.checkpoint(child.request.runId)!!
            assertTrue(cp.payload.contains("fixture file"))
            assertFalse(cp.payload.contains("PRIVATE_CONFIG_KEY"))
            assertTrue(store.timeline(parent.runId).none { it.fact.toolName=="read_file" })
            assertEquals(RunState.RUNNING,store.find(parent.runId)?.state)
            ApprovalAuditJournal.closeForRestore()
            val receipts = ApprovalAuditJournal.get(context).records().filter { it.optString("type") == "execution_result" }
            assertEquals(listOf("not_dispatched", "returned"), receipts.map { it.getString("outcome") })
            assertTrue(receipts.all { it.getString("run_id") == child.request.runId.value })
            assertTrue(receipts.all { it.getJSONArray("source_plugin_ids").getString(0) == "fixture.plugin" })
            assertFalse(receipts[0].has("handler_host"))
            assertEquals("native-android", receipts[1].getString("handler_host"))
        }
    }

    @Test fun canonicalChildCancellationReleasesItsControllerWithoutCancellingParent() {
        NexoExecutionStore(RuntimeEnvironment.getApplication()).use { store ->
            val parent=RunRequest(RunId("parent-cancel"),RunSource.CHAT,RunMode.CHAT,HostId("native-android"),budget=RunBudget(hardRounds=2))
            val recorder=NexoExecutionRecorder(store,parent);recorder.start()
            val api=NexoRunApplicationApi(store,RuntimeRunRegistry()) { error("must not cancel parent") }
            val controller=AgentRunController()
            val child=api.openChild(parent.runId,"operation","child-session",RunBudget(hardRounds=9),controller)
            assertEquals(2,child.request.budget.hardRounds)
            child.start()
            api.cancel(child.request.runId,"local user")
            assertTrue(controller.isUserCancelled)
            child.finish(AgentRuntimeWire.RunResult("operation",false,"","stopped"),cancelled=true)
            assertEquals(RunState.CANCELLED,store.find(child.request.runId)?.state)
            assertEquals(RunState.RUNNING,store.find(parent.runId)?.state)
        }
    }

    @Test fun childCannotExceedTheParentsSharedToolAllowanceAndPreservesBudgetFailure() = runBlocking {
        Prefs.initLocal(RuntimeEnvironment.getApplication())
        NexoExecutionStore(RuntimeEnvironment.getApplication()).use { store ->
            val budget=RunBudget(hardRounds=8,hardToolCalls=1,hardDurationMs=60_000)
            val parent=RunRequest(RunId("aggregate-parent"),RunSource.CHAT,RunMode.CHAT,HostId("native-android"),budget=budget)
            NexoExecutionRecorder(store,parent).start()
            val api=NexoRunApplicationApi(store,RuntimeRunRegistry()) {}
            val controller=AgentRunController()
            val guard=AgentRunBudgetGuard(budget)
            guard.beforeToolCall() // Parent already spent its allowance dispatching this child.
            var executed=false
            val executor=SubagentExecutor(
                conversationKey="aggregate-integration",parentController=controller,
                configProvider={_,_,_,_,_->ResolvedSubagentConfig(config,SubagentConfigSource.PRIMARY,SubagentConfigSource.PRIMARY)},
                capabilitiesProvider={AgentToolCapabilities(rootAvailable=false)},
                baseToolExecutor=AgentModelClient.ToolExecutor { executed=true;error("must not execute") },
                skillContext=SkillContext.EMPTY,memoryContext=AgentMemoryContext.DISABLED,mcpTools=JSONArray(),
                executionContext=null,onProgress={},authorizeChildTool={_,_->guard.beforeChildToolCall(controller);null},
                childExecutionFactory={operation,session,childBudget,child->api.openChild(parent.runId,operation,session,childBudget,child)},
                providerFactory={provider()},
            )
            val failure=assertThrows(AgentModelFailure::class.java) { runBlocking { executor.execute(1,
                AgentModelClient.ToolCall("spawn","subagent",JSONObject().put("subagent_type","explore")
                    .put("prompt","fixture").put("description","fixture").toString())) } }
            assertEquals("RUN_BUDGET_EXCEEDED_TOOL_CALLS",failure.code)
            assertFalse(executed)
            assertFalse(controller.isUserCancelled)
            assertEquals(RunState.FAILED,store.recent().single { it.request.parentRunId==parent.runId }.state)
        }
    }

    @Test fun childResponseBasedOnOldTaskCannotStartItsToolAfterParentCorrection() = runBlocking {
        Prefs.initLocal(RuntimeEnvironment.getApplication())
        val parent = AgentRunController()
        var dispatched = 0
        val executor = SubagentExecutor(
            conversationKey = "child-steering-fixture", parentController = parent,
            configProvider = { _, _, _, _, _ ->
                ResolvedSubagentConfig(config, SubagentConfigSource.PRIMARY, SubagentConfigSource.PRIMARY)
            },
            capabilitiesProvider = { AgentToolCapabilities(rootAvailable = false) },
            baseToolExecutor = AgentModelClient.ToolExecutor {
                dispatched++
                AgentModelClient.ToolResult("""{"ok":true}""")
            },
            skillContext = SkillContext.EMPTY, memoryContext = AgentMemoryContext.DISABLED,
            mcpTools = JSONArray(), executionContext = null, onProgress = {},
            providerFactory = { provider { assertTrue(parent.steer("先别读附件")) } },
        )
        val result = executor.execute(1, AgentModelClient.ToolCall("child-late", "subagent", JSONObject()
            .put("subagent_type", "explore").put("prompt", "读取附件").put("description", "读取").toString()))
        assertFalse(JSONObject(result.content).getBoolean("ok"))
        assertEquals(0, dispatched)
        assertEquals("先别读附件", parent.pollSteeringMessage()?.text)
        assertFalse(parent.isCancelled)
    }

    private fun provider(beforeFirstResponse: (() -> Unit)? = null)=object:AgentProviderClient {
        override val id="controlled-fixture"
        override val capabilities=ProviderCapabilities(EndpointKind.CHAT_COMPLETIONS,true,true,false,false,false,false)
        var round=0
        override fun complete(request: ProviderRequest,runController: AgentRunController,onEvent:(ProviderEvent)->Unit):ProviderResponse {
            round++
            if (round == 1) beforeFirstResponse?.invoke()
            onEvent(ProviderEvent.RequestStarted)
            val message=JSONObject().put("role","assistant").put("content",if(round==1) "" else "fixture analyzed")
                .put("finish_reason",if(round==1) "tool_calls" else "stop")
            if(round==1) message.put("tool_calls",JSONArray().put(JSONObject().put("id","read-1").put("type","function")
                .put("function",JSONObject().put("name","read_file").put("arguments","""{"path":"fixture.txt"}"""))))
            return ProviderResponse(message)
        }
    }
}
