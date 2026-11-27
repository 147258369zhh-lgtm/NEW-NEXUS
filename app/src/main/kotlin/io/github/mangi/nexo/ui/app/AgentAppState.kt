package io.github.mangi.nexo.ui.app

import io.github.mangi.nexo.application.metrics.RunMetricsActions
import io.github.mangi.nexo.application.conversation.RoleplayConversationReducer
import io.github.mangi.nexo.application.conversation.ConversationBranchDraft
import io.github.mangi.nexo.application.conversation.ConversationSaveQueue
import io.github.mangi.nexo.agent.cloud.OnlineImageGeneration
import io.github.mangi.nexo.agent.runtime.RuntimeDirectMediaActions
import org.json.JSONObject
import io.github.mangi.nexo.application.conversation.AgentConversationStore
import io.github.mangi.nexo.agent.model.AgentContextSnapshot
import io.github.mangi.nexo.agent.model.AgentContextRestore

import android.content.ContentResolver
import android.content.Context
import io.github.mangi.nexo.data.model.ConversationSubject
import io.github.mangi.nexo.data.db.ConversationBranchEntity
import io.github.mangi.nexo.data.repository.ConversationDraftRepository
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import io.github.mangi.nexo.NexoApp
import io.github.mangi.nexo.agent.accessibility.textResource
import io.github.mangi.nexo.R
import io.github.mangi.nexo.agent.device.AgentFileReferenceGateway
import io.github.mangi.nexo.agent.device.RootAccess
import io.github.mangi.nexo.agent.media.AgentImageCodec
import io.github.mangi.nexo.agent.model.AgentFileReference
import io.github.mangi.nexo.agent.model.AgentFileReferenceKind
import io.github.mangi.nexo.agent.model.AgentFileReferencePolicy
import io.github.mangi.nexo.agent.model.AgentFileReferencePromptCodec
import io.github.mangi.nexo.agent.model.AutomaticTitleGenerator
import io.github.mangi.nexo.agent.model.AgentModelClient
import io.github.mangi.nexo.agent.model.ContextBudgetPolicy
import io.github.mangi.nexo.agent.model.ModelCandidateRouteRequest
import io.github.mangi.nexo.agent.roleplay.RoleplayBinding
import io.github.mangi.nexo.agent.roleplay.CharacterMacros
import io.github.mangi.nexo.agent.roleplay.CharacterCardCodec
import io.github.mangi.nexo.agent.roleplay.RoleplayMessageLink
import io.github.mangi.nexo.agent.roleplay.RoleplayMessageState
import io.github.mangi.nexo.data.repository.CharacterRepository
import io.github.mangi.nexo.agent.runtime.AgentEvent
import io.github.mangi.nexo.agent.runtime.AgentExecutionPort
import io.github.mangi.nexo.agent.runtime.AgentConversationIdentity
import io.github.mangi.nexo.agent.runtime.AgentConversationIdentity.archiveConversationId
import io.github.mangi.nexo.agent.browser.BrowserSessionRegistry
import io.github.mangi.nexo.agent.runtime.AgentExecutionService
import io.github.mangi.nexo.agent.runtime.AgentExternalArchivePayload
import io.github.mangi.nexo.agent.runtime.AgentRunArchiveStore
import io.github.mangi.nexo.agent.runtime.AgentRunCheckpointStore
import io.github.mangi.nexo.agent.runtime.AgentRuntimeClient
import io.github.mangi.nexo.agent.runtime.AgentRuntimeWire
import io.github.mangi.nexo.agent.runtime.AgentUiHandoffPayload
import io.github.mangi.nexo.agent.runtime.NexoRunMapper
import io.github.mangi.nexo.agent.runtime.RunInputRequest
import io.github.mangi.nexo.agent.runtime.RunUserInput
import io.github.mangi.nexo.agent.workflow.GoalPlanNotepadStore
import io.github.zhh_lgtm.nexo.application.api.WorkflowMode
import io.github.mangi.nexo.config.Prefs
import io.github.mangi.nexo.core.AndroidAgentLogger
import io.github.mangi.nexo.core.safeLogType
import io.github.mangi.nexo.data.model.ModelReasoningCapabilities
import io.github.mangi.nexo.data.model.ModelCandidatePurpose
import io.github.mangi.nexo.data.model.ProviderSetting
import io.github.mangi.nexo.data.model.ReasoningEffort
import io.github.mangi.nexo.data.model.chatSelectionIssue
import io.github.mangi.nexo.data.model.enabledModel
import io.github.mangi.nexo.data.repository.NexoBackupRepository
import io.github.mangi.nexo.data.repository.NexoFullBackupArchive
import io.github.mangi.nexo.data.repository.NexoBackupSummary
import io.github.mangi.nexo.data.repository.ConversationBranchSetupCoordinator
import io.github.mangi.nexo.data.repository.NexoBackupProgress
import io.github.mangi.nexo.data.repository.ProviderRepository
import io.github.mangi.nexo.data.repository.RuntimeConfigRepository
import io.github.mangi.nexo.fork.conversations.ConversationExtensionRepository
import io.github.mangi.nexo.fork.conversations.ConversationExtensionSnapshot
import io.github.mangi.nexo.fork.conversations.MANUAL_ARCHIVE_REASON
import io.github.mangi.nexo.fork.meeting.MeetingRunCoordinator
import io.github.mangi.nexo.ui.IncomingShareRequest
import io.github.mangi.nexo.ui.model.AgentChatHomeUiState
import io.github.mangi.nexo.ui.model.AgentChatMessageUi
import io.github.mangi.nexo.ui.model.AgentMessageUi
import io.github.mangi.nexo.data.repository.ProviderConnectionHealthStore
import io.github.mangi.nexo.ui.model.AgentModelPickerProjector
import io.github.mangi.nexo.ui.model.AgentModelPickerUiState
import io.github.mangi.nexo.ui.model.ConversationFolderUi
import io.github.mangi.nexo.ui.model.ConversationPaneUiState
import io.github.mangi.nexo.ui.model.ConversationSummaryUi
import io.github.mangi.nexo.ui.model.ConversationHistoryLoadState
import io.github.mangi.nexo.ui.model.MessageEditUiState
import io.github.mangi.nexo.ui.model.PendingFileReferenceUi
import io.github.mangi.nexo.ui.model.PendingImageUi
import io.github.mangi.nexo.ui.model.QueuedMessageUi
import io.github.mangi.nexo.ui.model.SystemNoticeCode
import io.github.mangi.nexo.ui.model.SystemNoticeMessageUi
import io.github.mangi.nexo.ui.model.ThinkingMessageUi
import io.github.mangi.nexo.ui.model.ToolActivityMessageUi
import io.github.mangi.nexo.ui.model.UserMessageUi
import io.github.mangi.nexo.ui.model.contentMatches
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.collections.immutable.persistentHashMapOf
import kotlinx.collections.immutable.toPersistentMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal class AgentAppState(
    context: Context,
    private val scope: CoroutineScope,
    initialConversations: AgentConversationStore.Snapshot = AgentConversationStore.load(context),
    private val prepareRuntimeConfig: suspend (String?) -> AgentModelClient.ModelConfig? = RuntimeConfigRepository::runtimeConfigForSelection,
) {
    private val appContext = context.applicationContext
    private val runMessageProjector = AgentRunMessageProjector()
    private val runStore = AgentRunStore(scope) { runId, event -> applyRunEvent(runId, event) }
    private val pendingConversationDeletes = mutableSetOf<String>()
    private val pendingGoalEdits = mutableSetOf<String>()
    // Never infer ownership from title text: an imported or manually entered title can equal a fallback.
    private val autoTitleFallbacks = mutableMapOf<String, String>()
    private val autoTitleJobs = mutableMapOf<String, Job>()
    private val autoTitleGenerator = AutomaticTitleGenerator()
    private val saveQueue = ConversationSaveQueue(appContext, scope, initialConversations)
    private val runtimeRecoveryInProgress = AtomicBoolean(false)
    private val defaultThinkingEnabled = agentBooleanForUi(Prefs.Keys.AGENT_THINKING_ENABLED)
    private var currentReasoningCapabilities: ModelReasoningCapabilities? = null
    private val summaryProjector = ConversationSummaryProjector(appContext)
    private var activeSummaries = emptyList<ConversationSummaryUi>()
    private var archivedSummaries = emptyList<ConversationSummaryUi>()
    private var sidebarFolders = emptyList<ConversationFolderUi>()
    private var providers: List<ProviderSetting> = emptyList()
    private var defaultPickerState = AgentModelPickerUiState()
    private var fileAttachmentOwnerVersion = 0L
    private val conversationLoadMutex = Mutex()
    private val conversationContentPins = mutableMapOf<String, Int>()
    private data class PendingChatSupplement(val queueId: String, val job: Job)
    private val pendingChatSupplements = mutableMapOf<String, PendingChatSupplement>()
    private val unconfirmedChatSupplements = mutableMapOf<String, String>()
    private var conversationSelectionJob: Job? = null
    private var conversationSelectionVersion = 0L
    private var historyPageJob: Job? = null
    private var historyPageVersion = 0L
    private var historyPageReleasesEarlier = false
    private var conversationSearchJob: Job? = null
    private var persistedSearchMatches: Set<String> = emptySet()
    private var localSearchMatches: Set<String> = emptySet()
    private var searchKey = ""
    private var lastSearchSnapshot: Map<String, AgentChatHomeUiState>? = null
    private var localSearchJob: Job? = null

    var isLoadingConversation by mutableStateOf(false)
        private set
    var conversationLoadFailed by mutableStateOf(false)
        private set
    var historyLoadState by mutableStateOf(ConversationHistoryLoadState.Idle)
        private set
    val isLoadingEarlierMessages: Boolean get() = historyLoadState == ConversationHistoryLoadState.Loading

    private var selectedConversationId: String? = initialConversations.selectedConversationId
    // Save captures a stable ordered snapshot; streaming replaces just one entry without copying the map.
    private var conversationsById = initialConversations.conversationsById.toPersistentMap()
    private var conversationTitles: Map<String, String> = initialConversations.titles
    private var conversationUpdatedAt = initialConversations.updatedAt.toPersistentMap()
    private var conversationMessageActivity = persistentHashMapOf<String, Long>()
    private var conversationPinnedIds: Set<String> = initialConversations.pinnedIds
    private var pendingBranchDrafts: Map<String, ConversationBranchDraft> = emptyMap()
    var isCreatingConversationBranch by mutableStateOf(false)
        private set
    var canCancelConversationBranch by mutableStateOf(false)
        private set
    var conversationBranchPhase by mutableIntStateOf(R.string.branch_stage_save_source)
        private set
    private var conversationBranchJob: Job? = null
    private var conversationExtensions = ConversationExtensionSnapshot()
    private var conversationBranches: Map<String, ConversationBranchEntity> = emptyMap()

    var homeState by mutableStateOf(
        selectedConversationId?.let(conversationsById::get) ?: emptyChatState(defaultThinkingEnabled)
    )
        private set

    var modelPickerState by mutableStateOf(AgentModelPickerUiState())
        private set

    var conversationPaneState by mutableStateOf(
        ConversationPaneUiState(
            conversations = emptyList(),
            selectedConversationId = selectedConversationId,
            searchQuery = "",
        )
    )
        private set

    private val attachmentDraftCoordinator = ChatAttachmentDraftCoordinator(appContext, scope) { resource ->
        Toast.makeText(appContext, resource, Toast.LENGTH_LONG).show()
    }

    private fun restoreAttachmentDraft(conversationId: String? = selectedConversationId) {
        scope.launch { ensureAttachmentDraftLoaded(ConversationSubject.chat(conversationId)) }
    }

    private suspend fun ensureAttachmentDraftLoaded(subject: ConversationSubject) {
        val id = subject.id.takeIf { subject.kind != ConversationSubject.Kind.NEW_CHAT }
        attachmentDraftCoordinator.restore(
            subject,
            readCurrent = {
                if (id == null) homeState.takeIf { selectedConversationId == null } else conversationsById[id]
            },
            apply = { next ->
                if (id == null) homeState = next else {
                    conversationsById = conversationsById.putting(id, next)
                    if (selectedConversationId == id) homeState = next
                }
            },
        )
    }

    init {
        restoreAttachmentDraft()
        refreshConversationSummaries()
        observeConversationExtensions()
        observeConversationBranches()
        observeRuntimeSelection()
        runtimeRecoveryInProgress.set(true)
        scope.launch(Dispatchers.IO) {
            try {
                recoverRuntimeRuns()
                importArchivedExternalRuns()
                val executionStore = io.github.mangi.nexo.data.repository.NexoExecutionStore.get(appContext)
                val recoveredAt = System.currentTimeMillis()
                // A tool whose result is unknown must become a review item before wait/approval
                // reconciliation decides the run's remaining state. Nothing is replayed.
                executionStore.reconcileAbandonedToolEffects(recoveredAt)
                // Resolve event waits first so a run that also lost an approval can still reach
                // the approval reconciler without leaving an invisible open ledger item.
                executionStore.reconcileAbandonedEventWaits(recoveredAt)
                executionStore.reconcileAbandonedApprovals(recoveredAt)
                val pendingDispatch = RunUserInput.restore(appContext)
                pendingDispatch.forEach { (request, answer) ->
                    try {
                        resumeRecoveredRunInput(request, answer, retryPendingDispatch = true)
                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        AndroidAgentLogger.warnThrottled("agent_pending_input_dispatch_failed") {
                            "Pending input dispatch failed: type=${failure.safeLogType()}"
                        }
                    }
                }
            } finally {
                runtimeRecoveryInProgress.set(false)
            }
        }
    }

    private fun observeConversationExtensions() {
        scope.launch(Dispatchers.IO) {
            ConversationExtensionRepository.ensureConversations(
                context = appContext,
                conversationIds = conversationsById.keys,
                defaultLastActiveAt = System.currentTimeMillis(),
                lastActiveAt = { id -> conversationUpdatedAt[id] },
            )
            ConversationExtensionRepository.snapshot(appContext).collectLatest { snapshot ->
                withContext(Dispatchers.Main.immediate) {
                    conversationExtensions = snapshot
                    sidebarFolders = snapshot.folders.map { ConversationFolderUi(it.id, it.name, it.sortOrder, it.parentId) }
                    refreshConversationSummaries()
                }
            }
        }
    }

    private fun observeConversationBranches() {
        scope.launch(Dispatchers.IO) {
            AgentConversationStore.observeBranches(appContext).collectLatest { branches ->
                withContext(Dispatchers.Main.immediate) {
                    conversationBranches = branches.associateBy(ConversationBranchEntity::conversationId)
                    refreshConversationSummaries()
                }
            }
        }
    }

    private fun ensureConversationExtension(conversationId: String) {
        scope.launch(Dispatchers.IO) {
            ConversationExtensionRepository.ensureConversations(
                context = appContext,
                conversationIds = listOf(conversationId),
                defaultLastActiveAt = conversationUpdatedAt[conversationId] ?: System.currentTimeMillis(),
            )
        }
    }

    private fun observeRuntimeSelection() {
        scope.launch(Dispatchers.IO) {
            ProviderConnectionHealthStore.observe(appContext)
            combine(
                RuntimeConfigRepository.modelCandidateSettingsFlow(),
                combine(ProviderRepository.providersFlow().distinctUntilChanged(), ProviderConnectionHealthStore.modelRecords) { providers, health ->
                    providers to AgentModelPickerProjector.projectGroups(providers, health)
                },
            ) { order, (providers, groups) ->
                val chosen = order.candidates.firstNotNullOfOrNull { binding ->
                    if (!binding.enabled) null else groups.firstOrNull { it.providerId == binding.providerId }
                        ?.models?.firstOrNull { it.id == binding.modelId && it.canSelect }
                }
                providers to AgentModelPickerUiState(providerGroups = groups, selectedModel = chosen)
            }
                .distinctUntilChanged()
                .collectLatest { (providers, defaultPicker) ->
                    withContext(Dispatchers.Main) {
                        this@AgentAppState.providers = providers
                        defaultPickerState = defaultPicker
                        refreshConversationModel()
                    }
                }
        }
    }

    /**
     * 选择器、思考强度与上下文窗口统一投影自当前会话的有效模型：
     * 会话绑定的模型仍可用时用它，否则用默认模型。回落只影响显示与发送，不改写会话绑定，
     * 模型重新启用后会话自动回到原模型；本轮回退不会改写会话绑定。
     */
    private fun refreshConversationModel() {
        val bound = catalogBoundModel(homeState.modelId)
        val pickerState = if (bound != null) {
            AgentModelPickerProjector.select(defaultPickerState.providerGroups, bound.provider.id, bound.model.id)
        } else {
            defaultPickerState
        }
        modelPickerState = pickerState.copy(isChanging = modelPickerState.isChanging)
        val effective = bound ?: providers.enabledModel(pickerState.selectedModel?.id)
        currentReasoningCapabilities = effective?.let { (provider, model) ->
            RuntimeConfigRepository.reasoningCapabilities(provider, model)
        }
        effective?.let { (provider, model) ->
            scope.launch(Dispatchers.IO) {
                runCatching {
                    io.github.mangi.nexo.agent.model.LocalModelStartupCoordinator.warmSelectedOnSwitch(
                        appContext,
                        provider.id,
                        model.id,
                    )
                }
            }
        }
        if (!homeState.isConversationLoaded) return
        val resolved = homeState.withCurrentReasoningCapabilities()
        val conversationId = selectedConversationId
        if (conversationId == null) homeState = resolved
        else updateConversation(conversationId, resolved, updateTimestamp = false)
    }

    private fun AgentChatHomeUiState.withCurrentReasoningCapabilities(): AgentChatHomeUiState {
        val normalized = currentReasoningCapabilities?.normalize(reasoningEffort) ?: ReasoningEffort.OFF
        return copy(
            thinkingEnabled = normalized.enablesReasoning,
            reasoningEffort = normalized,
            availableReasoningEfforts = currentReasoningCapabilities?.selectableEfforts.orEmpty(),
        )
    }

    private fun catalogBoundModel(modelId: String?) =
        providers.enabledModel(modelId)?.takeIf { (provider, model) -> provider.chatSelectionIssue(model) == null }

    private val AgentChatHomeUiState.effectiveModelId: String?
        get() = catalogBoundModel(modelId)?.model?.id
            ?: defaultPickerState.selectedModel?.id

    fun refreshRuntimeResults() {
        if (!runtimeRecoveryInProgress.compareAndSet(false, true)) return
        scope.launch(Dispatchers.IO) {
            try {
                recoverRuntimeRuns()
                importArchivedExternalRuns()
            } finally {
                runtimeRecoveryInProgress.set(false)
            }
        }
    }

    suspend fun exportBackup(
        output: OutputStream,
        password: String? = null,
        onProgress: (NexoBackupProgress) -> Unit = {},
        options: io.github.mangi.nexo.data.repository.NexoBackupOptions = io.github.mangi.nexo.data.repository.NexoBackupOptions(),
    ): NexoBackupSummary = io.github.mangi.nexo.data.repository.NexoBackupOperations.exclusive(backup = true) {
        io.github.mangi.nexo.data.repository.NexoBackupOperations.requireIdle(appContext)
        onProgress(NexoBackupProgress("checking_runtime"))
        val locallyBusy = withContext(Dispatchers.Main.immediate) {
            runStore.hasActiveRuns || conversationsById.values.any { it.isStreaming }
        }
        if (locallyBusy) throw IllegalStateException("请先停止正在运行的 Agent 任务再导出完整备份")
        val activeRunQuery = runInterruptible(Dispatchers.IO) {
            AgentRuntimeClient(appContext, AndroidAgentLogger).queryActiveRuns()
        }
        when (val active = activeRunQuery) {
            is AgentRuntimeClient.ActiveRunsQuery.Known -> if (active.runIds.isNotEmpty()) {
                throw IllegalStateException("请先停止正在运行的 Agent 任务再导出完整备份")
            }
            AgentRuntimeClient.ActiveRunsQuery.Unavailable ->
                throw IllegalStateException("无法确认 Agent Runtime 状态，请稍后重试")
        }
        saveQueue.awaitPending()
        io.github.mangi.nexo.data.repository.NexoBackupOperations.export(appContext, output, password, options, onProgress)
    }

    suspend fun importBackup(input: InputStream, password: String? = null,
        onPhase: (String) -> Unit = {},
    ): NexoBackupSummary = io.github.mangi.nexo.data.repository.NexoBackupOperations.exclusive(backup = true) {
        io.github.mangi.nexo.data.repository.NexoBackupOperations.requireIdle(appContext)
        onPhase("checking_runtime")
        val locallyBusy = withContext(Dispatchers.Main.immediate) {
            runStore.hasActiveRuns || conversationsById.values.any { it.isStreaming }
        }
        if (locallyBusy) {
            throw IllegalStateException("请先停止正在运行的 Agent 任务")
        }

        val activeRunQuery = withContext(Dispatchers.IO) {
            AgentRuntimeClient(appContext, AndroidAgentLogger).queryActiveRuns()
        }
        when (val active = activeRunQuery) {
            is AgentRuntimeClient.ActiveRunsQuery.Known -> {
                if (active.runIds.isNotEmpty()) {
                    throw IllegalStateException("请先停止正在运行的 Agent 任务")
                }
            }
            AgentRuntimeClient.ActiveRunsQuery.Unavailable -> {
                throw IllegalStateException("无法确认 Agent Runtime 状态，请稍后重试")
            }
        }

        val pendingPersistence = saveQueue.pauseForRestore()
        var imported = false
        var reloaded = false
        try {
            pendingPersistence?.join()
            conversationLoadMutex.withLock {
                try {
                    val summary = NexoFullBackupArchive.import(
                        context = appContext,
                        input = input,
                        password = password,
                        onCommitted = { imported = true },
                        onPhase = onPhase,
                    )
                    if (!summary.restartRequired) {
                        reloadConversationsAfterBackup()
                        reloaded = true
                    }
                    summary
                } catch (failure: Throwable) {
                    if (imported && !reloaded) {
                        try {
                            withContext(NonCancellable) { reloadConversationsAfterBackup() }
                            reloaded = true
                        } catch (reloadFailure: Throwable) {
                            failure.addSuppressed(reloadFailure)
                        }
                    }
                    throw failure
                }
            }
        } finally {
            // 导入已提交但重载失败时内存仍是旧状态，继续暂停，避免覆盖导入结果；重启后按库内数据加载。
            if (!imported || reloaded) {
                saveQueue.resumeAfterRestore()
            }
            // 仅提交前失败才回写旧内存；提交后的清理失败或取消仍以导入数据为准。
            if (!imported) withContext(Dispatchers.Main.immediate + NonCancellable) { persistConversations() }
        }
    }

    private suspend fun reloadConversationsAfterBackup() {
        val snapshot = withContext(Dispatchers.IO) {
            try { ConversationBranchSetupCoordinator.recoverPending(appContext) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { AndroidAgentLogger.warn("Imported branch settings recovery unavailable: type=${failure.safeLogType()}") }
            AgentConversationStore.loadForUi(appContext)
        }
        withContext(Dispatchers.Main.immediate) {
            autoTitleJobs.values.toList().forEach(Job::cancel)
            autoTitleJobs.clear()
            autoTitleFallbacks.clear()
            pendingBranchDrafts = emptyMap()
            conversationSelectionVersion += 1
            cancelHistoryPageLoad()
            conversationSelectionJob?.cancel()
            isLoadingConversation = false
            conversationLoadFailed = false
            resetConversationSearch()
            selectedConversationId = snapshot.selectedConversationId
            conversationsById = snapshot.conversationsById.toPersistentMap()
            conversationTitles = snapshot.titles
            conversationUpdatedAt = snapshot.updatedAt.toPersistentMap()
            conversationMessageActivity = persistentHashMapOf()
            conversationPinnedIds = snapshot.pinnedIds
            saveQueue.replaceRestoreBaseline(snapshot)
            fileAttachmentOwnerVersion += 1
            attachmentDraftCoordinator.resetLoaded()
            restoreAttachmentDraft()
            homeState = selectedConversationId
                ?.let(conversationsById::get)
                ?: emptyChatState(defaultThinkingEnabled)
            refreshConversationModel()
            conversationPaneState = conversationPaneState.copy(
                selectedConversationId = selectedConversationId,
                searchQuery = "",
            )
            refreshConversationSummaries()
        }
    }

    /** 用 checkpoint、终态 outbox 与 active session 一次性对账，避免用进程存活推断 run 状态。 */
    private suspend fun recoverRuntimeRuns() {
        val client = AgentRuntimeClient(appContext, AndroidAgentLogger)
        val checkpoints = withContext(Dispatchers.IO) {
            AgentRunCheckpointStore.list(appContext)
        }
        fun readChatResults() = listOf(AgentRuntimeWire.AGENT_UI_HANDOFF_SOURCE, RuntimeDirectMediaActions.SOURCE)
            .map(client::queryCompletedRuns)
        fun List<AgentRuntimeClient.CompletedRunsQuery>.knownRuns() =
            filterIsInstance<AgentRuntimeClient.CompletedRunsQuery.Known>().flatMap { it.runs }
        val initialCompletedQuery = readChatResults()
        if (AgentRuntimeClient.CompletedRunsQuery.Unavailable in initialCompletedQuery) {
            AndroidAgentLogger.warnThrottled("agent_ui_drain_results_failed") {
                "Agent UI pending result recovery failed"
            }
        }
        val initialCompletedRuns = initialCompletedQuery.knownRuns()
        val activeRunQuery = client.queryActiveRuns()
        val terminalRaceQuery = if (
            activeRunQuery is AgentRuntimeClient.ActiveRunsQuery.Known
        ) {
            readChatResults()
        } else {
            initialCompletedQuery
        }
        val terminalRaceCompletedRuns = terminalRaceQuery.knownRuns()
        val completedRuns = (initialCompletedRuns + terminalRaceCompletedRuns)
            .associateBy { completed ->
                completed.result.runId.ifBlank { completed.handoff.id }
            }
            .values
            .toList()
        val activeStateKnown = activeRunQuery is AgentRuntimeClient.ActiveRunsQuery.Known
        val terminalStateKnown = terminalRaceQuery.all { it is AgentRuntimeClient.CompletedRunsQuery.Known }
        val activeRunIds = (activeRunQuery as? AgentRuntimeClient.ActiveRunsQuery.Known)?.runIds.orEmpty()
        val locallyObservedRunIds = withContext(Dispatchers.Main) { runStore.observedRunIds }
        val plan = AgentRunRecoveryCoordinator.plan(
            checkpoints = checkpoints,
            completedRuns = completedRuns,
            activeStateKnown = activeStateKnown,
            terminalStateKnown = terminalStateKnown,
            activeRunIds = activeRunIds,
            locallyObservedRunIds = locallyObservedRunIds,
        )
        val knownRunIds = checkpoints.mapTo(mutableSetOf()) { it.runId }.apply {
            addAll(completedRuns.map { it.result.runId.ifBlank { it.handoff.id } })
            addAll(locallyObservedRunIds)
        }
        val preparingRuns = (activeRunQuery as? AgentRuntimeClient.ActiveRunsQuery.Known)?.runs.orEmpty()
            .filter { it.handoffSource == AgentRuntimeWire.AGENT_UI_HANDOFF_SOURCE && it.runId !in knownRunIds }
        val recoveringConversationIds = buildSet {
            plan.completed.forEach { AgentRunRecoveryCoordinator.owner(it.result.handoff)?.let { owner -> add(owner.conversationId) } }
            plan.interrupted.forEach { AgentRunRecoveryCoordinator.owner(it.handoff)?.let { owner -> add(owner.conversationId) } }
            plan.reattach.forEach { AgentRunRecoveryCoordinator.owner(it.handoff)?.let { owner -> add(owner.conversationId) } }
            preparingRuns.forEach { add(it.conversationId) }
        }
        withLoadedConversations(recoveringConversationIds) {
            val orphanRewrites = if (activeStateKnown && terminalStateKnown) withContext(Dispatchers.Main) {
                val observed = checkpoints.mapTo(mutableSetOf()) { it.runId }.apply {
                    addAll(completedRuns.map { it.result.runId })
                    addAll(activeRunIds)
                    addAll(runStore.observedRunIds)
                }
                conversationsById.flatMap { (id, state) ->
                    state.roleplayMessages.pendingRewrites.keys.filterNot { it in observed }.map { id to it }
                }
            } else emptyList()
            if (
                plan.completed.isEmpty() &&
                plan.interrupted.isEmpty() &&
                plan.reattach.isEmpty() && preparingRuns.isEmpty() && orphanRewrites.isEmpty()
            ) {
                return@withLoadedConversations
            }

            val acknowledgeAfterSave = mutableListOf<String>()
            val removeAfterSave = mutableListOf<String>()
            val changed = withContext(Dispatchers.Main) {
                var stateChanged = false
                plan.completed.forEach { recoveryPlan ->
                    val completedRun = recoveryPlan.result
                    val runId = completedRun.result.runId.ifBlank { completedRun.handoff.id }
                    val payload = AgentRunRecoveryCoordinator.owner(completedRun.handoff) ?: return@forEach
                    val conversationId = payload.conversationId
                    val state = conversationsById[conversationId]
                    if (state == null) {
                        // App 请求先保存会话才启动；缺失会话的结果已被用户删除或备份替换，不能重新建会话。
                        acknowledgeAfterSave += runId
                        return@forEach
                    }
                    recoveryPlan.checkpoint?.let { checkpoint ->
                        stateChanged = restoreCheckpointTrace(
                            checkpoint = checkpoint,
                            interrupted = false,
                        ) || stateChanged
                    }
                    val result = completedRun.result
                    val recovery = AgentPendingResultRecovery.apply(
                        state = conversationsById[conversationId] ?: state,
                        runId = runId,
                        result = result,
                        promptSupplement = payload.promptSupplement,
                        supplements = payload.supplements,
                    )
                    if (recovery.alreadyApplied) {
                        acknowledgeAfterSave += runId
                        return@forEach
                    }
                    updateConversation(conversationId, recovery.state)
                    acknowledgeAfterSave += runId
                    stateChanged = true
                }

                plan.interrupted.forEach { checkpoint ->
                    removeAfterSave += checkpoint.runId
                    stateChanged = restoreCheckpointTrace(
                        checkpoint = checkpoint,
                        interrupted = true,
                    ) || stateChanged
                }
                orphanRewrites.forEach { (conversationId, runId) ->
                    conversationsById[conversationId]?.let { state ->
                        updateConversation(conversationId, RoleplayConversationReducer.applyRewrite(state, runId,
                            AgentRuntimeWire.RunResult(runId, false, "", "重新生成已中断，原回复已保留。",
                                operation = AgentRuntimeWire.OP_REWRITE_REPLY)))
                        stateChanged = true
                    }
                }
                if (stateChanged) refreshConversationSummaries()
                stateChanged || acknowledgeAfterSave.isNotEmpty() || removeAfterSave.isNotEmpty()
            }

            if (changed) {
                val saved = withContext(Dispatchers.Main) { persistConversations() }.await()
                if (saved) {
                    val acknowledged = acknowledgeAfterSave.filterTo(mutableSetOf(), client::ackResult)
                    removeAfterSave.forEach { runId ->
                        AgentRunCheckpointStore.remove(appContext, runId)
                    }
                    withContext(Dispatchers.Main) {
                        plan.completed.forEach { completed ->
                            val runId = completed.result.result.runId.ifBlank { completed.result.handoff.id }
                            val id = AgentRunRecoveryCoordinator.owner(completed.result.handoff)?.conversationId ?: return@forEach
                            if (id in pendingConversationDeletes && runStore.activeRunId(id) == null) {
                                if (runId in acknowledged) deleteSettledConversation(id)
                                else abortPendingConversationDelete(id)
                            }
                        }
                        plan.interrupted.forEach { checkpoint ->
                            val id = AgentRunRecoveryCoordinator.owner(checkpoint.handoff)?.conversationId ?: return@forEach
                            if (id in pendingConversationDeletes && runStore.activeRunId(id) == null) {
                                deleteSettledConversation(id)
                            }
                        }
                    }
                }
            }

            plan.reattach.forEach { checkpoint ->
                withContext(Dispatchers.Main) {
                    AgentRunRecoveryCoordinator.owner(checkpoint.handoff)?.let { owner ->
                        startReattachedRun(checkpoint.runId, owner.conversationId, checkpoint.operation, checkpoint.rewriteTargetMessageId)
                    }
                }
            }
            preparingRuns.forEach { run ->
                withContext(Dispatchers.Main) { startReattachedRun(run.runId, run.conversationId, run.operation) }
            }
        }
    }

    /** 把安全事件恢复为 UI 轨迹；半截回复不进入模型 history，设备工具也不会重放。 */
    private fun restoreCheckpointTrace(
        checkpoint: AgentRunCheckpointStore.Checkpoint,
        interrupted: Boolean,
    ): Boolean {
        val runId = checkpoint.runId
        if (runId.isBlank()) return false
        val conversationId = AgentRunRecoveryCoordinator.owner(checkpoint.handoff)?.conversationId ?: return false
        val existing = conversationsById[conversationId] ?: return false
        if (AgentRuntimeHistoryReducer.wasApplied(existing, runId)) return false
        if (checkpoint.operation == AgentRuntimeWire.OP_REWRITE_REPLY) {
            val restored = RoleplayConversationReducer.restorePendingRewrite(existing, runId, checkpoint.rewriteTargetMessageId)
            if (interrupted) updateConversation(conversationId, RoleplayConversationReducer.applyRewrite(
                restored, runId, AgentRuntimeWire.RunResult(runId, false, "", "重新生成已中断，原回复已保留。",
                    operation = AgentRuntimeWire.OP_REWRITE_REPLY, rewriteTargetMessageId = checkpoint.rewriteTargetMessageId),
            )) else updateConversation(conversationId, restored)
            return interrupted || restored != existing
        }

        if (!runStore.register(runId, conversationId, observed = false)) return false
        updateConversation(conversationId, existing.copy(isStreaming = true, isCompacting = checkpoint.operation == AgentRuntimeWire.OP_COMPACT))
        restoreRunEvents(runId, checkpoint.events)
        flushPendingRunDelta(runId)
        updateRunTrace(runId) { messages ->
            val finalizedThinking = runMessageProjector.finalizeThinking(runId, messages)
            val finalizedText = runMessageProjector.finalizeText(runId, finalizedThinking)
            if (interrupted) {
                val interruptedTools = runMessageProjector.interruptRunningTools(
                    reason = if (checkpoint.operation == AgentRuntimeWire.OP_DIRECT_MEDIA && checkpoint.events.any { it is AgentEvent.ToolStarted })
                        "媒体请求结果未确认，请先核对作品或原请求，不要重新提交。"
                    else appContext.getString(R.string.system_notice_interrupted),
                    messages = runMessageProjector.finishContextCompaction(runId, finalizedText, "上下文压缩已中断"),
                )
                val noticeId = "interrupted-$runId"
                if (interruptedTools.any { it.id == noticeId }) {
                    interruptedTools
                } else {
                    interruptedTools + SystemNoticeMessageUi(
                        id = noticeId,
                        code = SystemNoticeCode.Interrupted,
                    )
                }
            } else {
                runMessageProjector.finalizeRun(runId, finalizedText)
            }
        }
        if (interrupted && (checkpoint.contextSnapshot != null || checkpoint.transcript.isNotEmpty())) {
            // 恢复顺序：事件账本 → 摘要/检查点 → 工作集 → 任务状态；任一不匹配时只回放 transcript。
            val workflow = runCatching { GoalPlanNotepadStore.get(appContext).snapshot(conversationId) }.getOrNull()
            val decision = AgentContextRestore.decide(
                snapshot = checkpoint.contextSnapshot,
                runId = runId,
                ledgerRunId = NexoRunMapper.canonicalRunId(runId).value,
                conversationId = conversationId,
                scopeId = conversationId,
                mode = workflow?.mode?.name,
                goalId = workflow?.goal?.goalId?.value,
                goalRevision = workflow?.goal?.revision ?: 0,
                planRevision = workflow?.plan?.revision ?: 0,
            )
            decision.failure?.let { code ->
                AndroidAgentLogger.warnThrottled("context_link_restore_rejected") {
                    "Context link rejected at restore: layer=${decision.layer?.name} code=$code"
                }
            }
            applyConversationHistoryResult(runId, checkpoint.transcript, decision.snapshot, true)
        }
        conversationsById[conversationId]?.let { state ->
            updateConversation(conversationId, RoleplayConversationReducer.linkRun(state, runId))
        }
        setConversationStreaming(runId, false)
        runMessageProjector.clearRun(runId)
        runStore.remove(runId)
        conversationUpdatedAt = conversationUpdatedAt.putting(conversationId, checkpoint.updatedAt)
        return true
    }

    private fun startReattachedRun(
        runId: String,
        conversationId: String,
        operation: String,
        rewriteTargetMessageId: String? = null,
    ) {
        val existing = conversationsById[conversationId] ?: return
        if (AgentRuntimeHistoryReducer.wasApplied(existing, runId) ||
            !runStore.register(runId, conversationId)) return
        val restored = if (operation == AgentRuntimeWire.OP_REWRITE_REPLY) {
            RoleplayConversationReducer.restorePendingRewrite(existing, runId, rewriteTargetMessageId)
        } else existing
        updateConversation(conversationId, restored.copy(isStreaming = true, isCompacting = operation == AgentRuntimeWire.OP_COMPACT))
        refreshConversationSummaries()
        val observationJob = scope.launch(Dispatchers.IO, start = CoroutineStart.LAZY) {
            val client = AgentRuntimeClient(appContext, AndroidAgentLogger)
            val outcome = try { client.attachRun(
                runId = runId,
                onReplay = { events -> restoreRunEvents(runId, events) },
                onEvent = { event -> enqueueRunEvent(runId, event) },
            ) } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                AndroidAgentLogger.warn("Run reattachment failed: type=${failure.safeLogType()}")
                AgentRuntimeClient.AttachOutcome.Unavailable
            }
            when (outcome) {
                is AgentRuntimeClient.AttachOutcome.Completed -> withContext(Dispatchers.Main) {
                    applyRunResult(
                        runId = runId,
                        result = outcome.result,
                        acknowledgeRuntimeResult = true,
                    )
                }
                AgentRuntimeClient.AttachOutcome.NotActive -> {
                    withContext(Dispatchers.Main) {
                        setConversationStreaming(runId, false)
                        runStore.remove(runId)
                    }
                    recoverRuntimeRuns()
                    withContext(Dispatchers.Main) {
                        if (runStore.activeRunId(conversationId) == null) abortPendingConversationDelete(conversationId)
                    }
                }
                AgentRuntimeClient.AttachOutcome.Unavailable -> withContext(Dispatchers.Main) {
                    setConversationStreaming(runId, false)
                    runStore.remove(runId)
                    abortPendingConversationDelete(conversationId)
                    refreshConversationSummaries()
                }
            }
        }
        runStore.observe(runId, observationJob)
        observationJob.start()
    }

    private suspend fun importArchivedExternalRuns() {
        val archivedRuns = withContext(Dispatchers.IO) {
            AgentRunArchiveStore.list(appContext)
                .filter { AgentExternalArchivePayload.from(it.handoff.payload) != null }
        }
        if (archivedRuns.isEmpty()) return

        for (archivedRun in archivedRuns) {
            val payload = AgentExternalArchivePayload.from(archivedRun.handoff.payload) ?: continue
            val conversationId = archiveConversationId(archivedRun.handoff.source, payload.conversationKey)
            val saved = withLoadedConversations(setOf(conversationId)) {
                val importedRunId = withContext(Dispatchers.Main) {
                    importExternalRun(archivedRun).also { refreshConversationSummaries() }
                } ?: return@withLoadedConversations true
                if (!withContext(Dispatchers.Main) { persistConversations() }.await()) return@withLoadedConversations false
                AgentRunArchiveStore.remove(appContext, importedRunId)
                true
            }
            if (!saved) break
        }
    }

    suspend fun openAssistantConversation(conversationKey: String): Boolean =
        openArchivedConversation(AgentRuntimeWire.NEXO_VOICE_HANDOFF_SOURCE, conversationKey)

    /** 打开外部入口按 [source] 与 [conversationKey] 归档的会话；先导入尚未入库的归档结果。 */
    suspend fun openArchivedConversation(source: String, conversationKey: String): Boolean {
        if (source.isBlank() || conversationKey.isBlank()) return false
        importArchivedExternalRuns()
        return withContext(Dispatchers.Main.immediate) {
            val conversationId = archiveConversationId(
                source = source,
                conversationKey = conversationKey,
            )
            if (conversationsById[conversationId] == null) {
                false
            } else {
                selectConversation(conversationId)
                true
            }
        }
    }

    private fun importExternalRun(archivedRun: AgentRunArchiveStore.ArchivedRun): String? {
        val runId = archivedRun.result.runId.ifBlank { archivedRun.handoff.id }
        if (runId.isBlank()) return null
        val payload = AgentExternalArchivePayload.from(archivedRun.handoff.payload) ?: return null
        val conversationId = archiveConversationId(
            source = archivedRun.handoff.source,
            conversationKey = payload.conversationKey,
        )
        val archivedEffort = payload.reasoningEffort
            ?: payload.thinkingEnabled?.let(ReasoningEffort::fromLegacy)
            ?: ReasoningEffort.fromLegacy(defaultThinkingEnabled)
        val existingState = conversationsById[conversationId] ?: emptyChatState(
            archivedEffort.enablesReasoning
        ).copy(reasoningEffort = archivedEffort)
        val alreadyImported = AgentRuntimeHistoryReducer.wasApplied(existingState, runId) ||
            existingState.messages.any {
                it is AgentMessageUi &&
                    (it.id == "assistant-$runId" || it.id.startsWith("assistant-$runId-")) &&
                    !it.isStreaming
            }
        if (alreadyImported) return runId

        if (conversationTitles[conversationId].isNullOrBlank()) {
            conversationTitles = conversationTitles + (conversationId to payload.title)
        }
        if (runStore.activeRunId(conversationId) != null ||
            !runStore.register(runId, conversationId, observed = false)) return null
        updateConversation(
            conversationId,
            existingState.copy(
                input = "",
                isStreaming = true,
                thinkingEnabled = archivedEffort.enablesReasoning,
                reasoningEffort = archivedEffort,
                pendingImages = emptyList(),
                messages = existingState.messages +
                    UserMessageUi(
                        id = "user-$runId",
                        content = payload.userText,
                        images = archivedRun.userImagePreviews,
                    ) +
                    AgentMessageUi(
                        id = "assistant-$runId",
                        content = "",
                        isStreaming = true,
                        renderMarkdown = false,
                    ),
            )
        )
        archivedRun.events.forEach { event -> applyRunEvent(runId, event) }
        payload.supplements.forEach { supplement -> applyRunEvent(runId, AgentEvent.UserSupplementReceived(supplement.index, supplement.text)) }
        applyRunResult(runId, archivedRun.result)
        conversationUpdatedAt = conversationUpdatedAt.putting(conversationId, archivedRun.createdAt)
        return runId
    }

    fun updateThinkingEnabled(enabled: Boolean) {
        updateReasoningEffort(ReasoningEffort.fromLegacy(enabled))
    }

    fun updateReasoningEffort(effort: ReasoningEffort) {
        if (!homeState.isConversationLoaded) return
        val normalized = currentReasoningCapabilities?.normalize(effort) ?: ReasoningEffort.OFF
        updateCurrentConversation(
            homeState.copy(
                thinkingEnabled = normalized.enablesReasoning,
                reasoningEffort = normalized,
            )
        )
        if (selectedConversationId != null) persistConversations()
    }

    suspend fun saveWorkflowGoal(conversationId: String, edit: io.github.mangi.nexo.agent.workflow.OwnerGoalEdit) {
        check(selectedConversationId == conversationId) { "GOAL_EDIT_CONFLICT" }
        val runId = runStore.activeRunId(conversationId)
        check(conversationId !in pendingConversationDeletes && (runId != null || !homeState.isStreaming)) {
            "GOAL_EDIT_STILL_RUNNING"
        }
        check(pendingGoalEdits.add(conversationId)) { "GOAL_EDIT_STILL_RUNNING" }
        try {
            runInterruptible(Dispatchers.IO) {
                AgentRuntimeClient(appContext, AndroidAgentLogger).saveOwnerGoal(conversationId, runId, edit)
            }
        } finally { pendingGoalEdits.remove(conversationId) }
    }

    fun updateWorkflowMode(mode: WorkflowMode) {
        if (!homeState.isConversationLoaded || homeState.isStreaming) return
        updateCurrentConversation(homeState.copy(workflowMode = mode), updateTimestamp = false)
        selectedConversationId?.let { conversationId ->
            scope.launch(Dispatchers.IO) {
                GoalPlanNotepadStore.get(appContext).setMode(conversationId, mode)
            }
        }
    }

    fun updateSelectedSkillIds(skillIds: List<String>) {
        if (!homeState.isConversationLoaded) return
        val normalized = skillIds.map(String::trim).filter(String::isNotBlank).distinct().take(3)
        if (normalized == homeState.selectedSkillIds) return
        updateCurrentConversation(homeState.copy(selectedSkillIds = normalized), updateTimestamp = false)
    }

    /** 聊天内切换只修改当前会话绑定，不重排全局模型。 */
    fun selectModel(modelId: String) {
        if (modelPickerState.providerGroups.none { group -> group.models.any { it.id == modelId && it.canSelect } }) return
        if (
            !homeState.isConversationLoaded ||
            homeState.isStreaming ||
            modelPickerState.isChanging ||
            modelPickerState.selectedModel?.id == modelId
        ) {
            return
        }
        updateCurrentConversation(homeState.copy(modelId = modelId))
        refreshConversationModel()
        if (selectedConversationId != null) persistConversations()
    }

    fun updateSearchQuery(query: String) {
        val normalized = query.trim()
        conversationPaneState = conversationPaneState.copy(searchQuery = query)
        if (normalized == searchKey) return
        resetConversationSearch(normalized)
        publishConversationSearch()
        if (normalized.isEmpty()) return
        searchConversationContent()
        conversationSearchJob = scope.launch {
            delay(200)
            try {
                val matches = AgentConversationStore.searchConversationIds(
                    appContext, normalized,
                    SystemNoticeCode.entries.filter { noticeText(it).contains(normalized, ignoreCase = true) },
                )
                if (searchKey == normalized && conversationPaneState.searchQuery.trim() == normalized) {
                    persistedSearchMatches = matches
                    publishConversationSearch()
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                AndroidAgentLogger.warn("Agent conversation search failed: type=${failure.safeLogType()}")
            }
        }
    }

    fun setConversationArchiveViewOpen(open: Boolean) {
        if (open) updateSearchQuery("")
        conversationPaneState = conversationPaneState.copy(archiveViewOpen = open)
    }

    suspend fun createConversationFolder(name: String, parentId: String? = null): String = withContext(Dispatchers.IO) {
        ConversationExtensionRepository.createFolder(appContext, name, parentId = parentId)
    }

    suspend fun renameConversationFolder(folderId: String, name: String) = withContext(Dispatchers.IO) {
        val folder = conversationExtensions.folders.firstOrNull { it.id == folderId }
            ?: throw io.github.mangi.nexo.fork.conversations.ConversationFolderException("NOT_FOUND")
        ConversationExtensionRepository.renameFolder(appContext, folder, name)
    }

    suspend fun setConversationFolderPinned(folderId: String, pinned: Boolean) = withContext(Dispatchers.IO) {
        ConversationExtensionRepository.setFolderPinned(appContext, folderId, pinned)
    }

    suspend fun moveConversationToFolder(conversationId: String, folderId: String?) = withContext(Dispatchers.IO) {
        ConversationExtensionRepository.moveConversation(appContext, conversationId, folderId)
    }

    suspend fun moveConversationFolder(folderId: String, parentId: String?) = withContext(Dispatchers.IO) {
        ConversationExtensionRepository.moveFolder(appContext, folderId, parentId)
    }

    suspend fun deleteConversationFolder(folderId: String) = withContext(Dispatchers.IO) {
        ConversationExtensionRepository.deleteFolder(appContext, folderId)
    }

    fun archiveConversation(conversationId: String) {
        if (conversationId !in conversationsById) return
        scope.launch(Dispatchers.IO) {
            ConversationExtensionRepository.archiveConversation(
                context = appContext,
                conversationId = conversationId,
                reason = MANUAL_ARCHIVE_REASON,
            )
        }
    }

    fun restoreConversation(conversationId: String) {
        if (conversationId !in conversationsById) return
        scope.launch(Dispatchers.IO) {
            ConversationExtensionRepository.restoreConversation(appContext, conversationId)
        }
    }

    fun selectConversation(conversationId: String) {
        if (homeState.messageEdit != null) cancelMessageEdit()
        val state = conversationsById[conversationId] ?: return
        val selectionVersion = ++conversationSelectionVersion
        cancelHistoryPageLoad()
        conversationSelectionJob?.cancel()
        fileAttachmentOwnerVersion += 1
        selectedConversationId = conversationId
        homeState = state
        restoreAttachmentDraft(conversationId)
        conversationLoadFailed = false
        isLoadingConversation = !state.isConversationLoaded
        conversationPaneState = conversationPaneState.copy(selectedConversationId = conversationId)
        scope.launch(Dispatchers.IO) {
            ConversationExtensionRepository.touchConversation(appContext, conversationId)
        }
        conversationSelectionJob = scope.launch {
            try {
                if (!ensureConversationLoaded(conversationId)) {
                    if (conversationSelectionVersion == selectionVersion) conversationLoadFailed = true
                    return@launch
                }
                if (conversationSelectionVersion != selectionVersion) return@launch
                refreshConversationModel()
                if (homeState.roleplayMessages.pendingRewrites.isNotEmpty()) refreshRuntimeResults()
                if (homeState.modelId != null && catalogBoundModel(homeState.modelId) == null) {
                    modelPickerState.selectedModel?.let { fallback ->
                        Toast.makeText(appContext, appContext.getString(
                            R.string.conversation_model_unavailable, fallback.displayName,
                        ), Toast.LENGTH_SHORT).show()
                    }
                }
                persistConversations()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                AndroidAgentLogger.error("Agent conversation load failed: type=${failure.safeLogType()}")
                if (conversationSelectionVersion == selectionVersion) conversationLoadFailed = true
            } finally {
                if (conversationSelectionVersion == selectionVersion) isLoadingConversation = false
            }
        }
    }

    fun retryConversationLoad() {
        selectedConversationId?.let(::selectConversation)
    }

    private suspend fun ensureConversationLoaded(conversationId: String): Boolean =
        withContext(Dispatchers.Main.immediate) {
            conversationLoadMutex.withLock {
                val state = conversationsById[conversationId] ?: return@withLock false
                if (state.isConversationLoaded) return@withLock true
                saveQueue.awaitPending()
                val loaded = AgentConversationStore.loadConversation(appContext, conversationId)
                    ?: return@withLock false
                val workflowMode = withContext(Dispatchers.IO) {
                    GoalPlanNotepadStore.get(appContext).snapshot(conversationId).mode
                }
                val current = conversationsById[conversationId] ?: return@withLock false
                val restored = loaded.copy(
                    input = current.input,
                    pendingImages = current.pendingImages,
                    pendingFileReferences = current.pendingFileReferences,
                    workflowMode = workflowMode,
                )
                saveQueue.adoptConversation(
                    conversationId, restored, conversationTitles[conversationId].orEmpty(),
                    conversationUpdatedAt[conversationId] ?: 0L,
                    conversationId in conversationPinnedIds,
                )
                val latest = conversationsById[conversationId] ?: return@withLock false
                updateConversation(conversationId, restored.copy(
                    input = latest.input,
                    pendingImages = latest.pendingImages,
                    pendingFileReferences = latest.pendingFileReferences,
                ), updateTimestamp = false)
                refreshConversationSummaries()
                true
            }
        }

    private suspend fun <T> withLoadedConversations(ids: Set<String>, block: suspend () -> T): T {
        withContext(Dispatchers.Main.immediate) {
            ids.forEach { conversationContentPins[it] = (conversationContentPins[it] ?: 0) + 1 }
        }
        try {
            ids.forEach { id ->
                val loaded = ensureConversationLoaded(id)
                check(loaded || withContext(Dispatchers.Main.immediate) { id !in conversationsById }) {
                    "Conversation content unavailable"
                }
            }
            return block()
        } finally {
            withContext(Dispatchers.Main.immediate + NonCancellable) {
                ids.forEach { id ->
                    val count = (conversationContentPins[id] ?: 1) - 1
                    if (count == 0) conversationContentPins.remove(id) else conversationContentPins[id] = count
                }
                if (ids.isNotEmpty()) persistConversations()
            }
        }
    }

    fun loadEarlierMessages() = changeMessageWindow(loadEarlier = true)


    fun updateHistoryViewport(atLatest: Boolean) {
        if (!atLatest) {
            if (historyPageReleasesEarlier) cancelHistoryPageLoad()
        } else if (AgentConversationStore.shouldReleaseEarlierMessages(homeState.messages.size)) {
            changeMessageWindow(loadEarlier = false)
        }
    }

    private fun changeMessageWindow(loadEarlier: Boolean) {
        val conversationId = selectedConversationId ?: return
        if (historyPageJob?.isActive == true || !homeState.isConversationLoaded ||
            (loadEarlier && !homeState.hasEarlierMessages) ||
            homeState.isStreaming || homeState.messageEdit != null) return
        val pageVersion = ++historyPageVersion
        historyPageReleasesEarlier = !loadEarlier
        historyLoadState = ConversationHistoryLoadState.Loading
        historyPageJob = scope.launch {
            try {
                conversationLoadMutex.withLock {
                    // 翻页或释放旧页都先提交当前窗口，避免覆盖编辑结果或丢弃未保存的记录。
                    val state = conversationsById[conversationId] ?: return@withLock
                    val title = conversationTitles[conversationId].orEmpty()
                    val updatedAt = conversationUpdatedAt[conversationId] ?: 0L
                    check(persistConversations().await()) { "Conversation persistence failed" }
                    if (historyPageVersion != pageVersion) return@withLock
                    val page = if (loadEarlier) {
                        AgentConversationStore.loadEarlierMessages(appContext, conversationId, state.messageStartIndex)
                    } else {
                        AgentConversationStore.loadRecentMessages(appContext, conversationId)
                    }
                    if (historyPageVersion != pageVersion) return@withLock
                    val current = conversationsById[conversationId] ?: return@withLock
                    if (!current.canReplaceMessageWindowOf(state)) return@withLock
                    var window = RoleplayConversationReducer.decorate(state.copy(
                        messages = if (loadEarlier) page.messages + state.messages else page.messages,
                        messageStartIndex = page.startIndex,
                        hasEarlierMessages = page.hasEarlierMessages,
                    ))
                    window = window.copy(roleplayOriginalContents = AgentConversationStore.loadRoleplayMessageContents(
                        appContext, conversationId, RoleplayConversationReducer.requiredOriginalContentIds(window),
                    ))
                    if (!saveQueue.adoptConversation(
                            conversationId, window, title, updatedAt,
                            conversationId in conversationPinnedIds,
                        ) {
                            historyPageVersion == pageVersion &&
                                conversationsById[conversationId]?.canReplaceMessageWindowOf(state) == true
                        }
                    ) return@withLock
                    val latest = conversationsById[conversationId] ?: return@withLock
                    if (historyPageVersion != pageVersion || !latest.canReplaceMessageWindowOf(state)) return@withLock
                    updateConversation(conversationId, latest.copy(
                        messages = window.messages,
                        messageStartIndex = window.messageStartIndex,
                        hasEarlierMessages = window.hasEarlierMessages,
                        roleplayOriginalContents = window.roleplayOriginalContents,
                    ), updateTimestamp = false)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                AndroidAgentLogger.error("Agent message page load failed: type=${failure.safeLogType()}")
                if (historyPageVersion == pageVersion && loadEarlier) {
                    historyLoadState = ConversationHistoryLoadState.Failed
                }
            } finally {
                if (historyPageVersion == pageVersion) {
                    historyPageReleasesEarlier = false
                    if (historyLoadState == ConversationHistoryLoadState.Loading) {
                        historyLoadState = ConversationHistoryLoadState.Idle
                    }
                }
            }
        }
    }

    private fun cancelHistoryPageLoad() {
        historyPageVersion += 1
        historyPageReleasesEarlier = false
        historyPageJob?.cancel()
        historyPageJob = null
        historyLoadState = ConversationHistoryLoadState.Idle
    }

    private suspend fun releaseInactiveConversations(saved: Map<String, AgentChatHomeUiState>) {
        conversationLoadMutex.withLock {
            for ((id, state) in saved) {
                // 较旧的排队保存可能在卸载后重新持有该会话基线，必须再次释放。
                if (conversationsById[id]?.isConversationLoaded != true) {
                    saveQueue.forgetConversation(id)
                    continue
                }
                if (!state.isConversationLoaded || id == selectedConversationId || id in conversationContentPins ||
                    state.isStreaming || runStore.activeRunId(id) != null ||
                    state.messageEdit != null || conversationsById[id] !== state) continue
                saveQueue.forgetConversation(id)
                if (id == selectedConversationId || id in conversationContentPins ||
                    runStore.activeRunId(id) != null || conversationsById[id] !== state) continue
                conversationsById = conversationsById.putting(id, AgentConversationStore.unloadConversation(state))
            }
        }
    }

    fun createConversation() {
        conversationSelectionVersion += 1
        cancelHistoryPageLoad()
        conversationSelectionJob?.cancel()
        isLoadingConversation = false
        conversationLoadFailed = false
        if (homeState.messageEdit != null) cancelMessageEdit()
        fileAttachmentOwnerVersion += 1
        selectedConversationId = null
        homeState = emptyChatState(defaultThinkingEnabled)
        restoreAttachmentDraft()
        refreshConversationModel()
        updateSearchQuery("")
        conversationPaneState = conversationPaneState.copy(selectedConversationId = null)
        persistConversations()
    }

    fun startCharacterConversation(binding: RoleplayBinding, greeting: String) {
        createConversation()
        val id = newConversationId()
        val greetingId = "greeting-$id"
        val text = CharacterMacros.expand(
            text = greeting, card = CharacterCardCodec.decodeJson(binding.cardSnapshotJson),
            userName = binding.userName, userDescription = binding.userDescription,
        )
        val transcript = if (text.isBlank()) emptyList() else listOf(
            AgentModelClient.ConversationMessage(role = "assistant", content = text, messageId = greetingId),
        )
        selectedConversationId = id
        homeState = emptyChatState(defaultThinkingEnabled).withCurrentReasoningCapabilities().copy(
            roleplay = binding,
            history = transcript,
            journal = transcript,
            messages = if (text.isBlank()) emptyList() else listOf(AgentMessageUi(greetingId, text, characterEditable = true)),
            roleplayMessages = RoleplayMessageState(links = if (text.isBlank()) emptyMap() else mapOf(
                greetingId to RoleplayMessageLink(greetingId),
            )),
        )
        conversationTitles = conversationTitles + (id to uniqueConversationTitle(binding.characterName, id))
        updateConversation(id, homeState)
        updateSearchQuery("")
        conversationPaneState = conversationPaneState.copy(selectedConversationId = id)
        refreshConversationSummaries()
        persistConversations()
    }

    fun selectReplyCandidate(messageId: String, index: Int) {
        if (homeState.isStreaming || homeState.messageEdit != null) return
        val updated = RoleplayConversationReducer.select(homeState, messageId, index) ?: return
        updateCurrentConversation(updated)
        refreshConversationSummaries()
        persistConversations()
    }

    fun deleteConversation(conversationId: String) {
        val runId = runStore.activeRunId(conversationId)
        if (runId != null) {
            pendingConversationDeletes.add(conversationId)
            stopRun(runId)
            return
        }
        deleteSettledConversation(conversationId)
    }

    private fun deleteSettledConversation(conversationId: String) {
        pendingBranchDrafts = pendingBranchDrafts - conversationId
        pendingConversationDeletes.remove(conversationId)
        invalidateAutoTitle(conversationId)
        BrowserSessionRegistry.requestRemove(conversationId)
        val wasSelected = selectedConversationId == conversationId
        conversationsById = conversationsById.removing(conversationId)
        conversationTitles = conversationTitles - conversationId
        conversationUpdatedAt = conversationUpdatedAt.removing(conversationId)
        conversationMessageActivity = conversationMessageActivity.removing(conversationId)
        conversationPinnedIds = conversationPinnedIds - conversationId
        if (wasSelected) {
            conversationSelectionVersion += 1
            cancelHistoryPageLoad()
            conversationSelectionJob?.cancel()
            isLoadingConversation = false
            conversationLoadFailed = false
            fileAttachmentOwnerVersion += 1
            val nextId = conversationsById.keys.firstOrNull()
            if (nextId != null) {
                selectedConversationId = nextId
                homeState = conversationsById.getValue(nextId)
                restoreAttachmentDraft(nextId)
            } else {
                selectedConversationId = null
                homeState = emptyChatState(defaultThinkingEnabled)
            }
            if (nextId != null) selectConversation(nextId) else refreshConversationModel()
        }
        conversationPaneState = conversationPaneState.copy(selectedConversationId = selectedConversationId)
        refreshConversationSummaries()
        val saved = persistConversations()
        scope.launch(Dispatchers.IO) {
            try { if (saved.await()) {
                if (!io.github.mangi.nexo.agent.prompt.PromptInjectionStore.unbind(
                        io.github.mangi.nexo.agent.prompt.PromptTarget.conversation(conversationId),
                    )) {
                    AndroidAgentLogger.warn("Conversation prompt binding cleanup failed")
                }
                ConversationDraftRepository.get(appContext).remove(ConversationSubject.chat(conversationId))
                attachmentDraftCoordinator.delete(ConversationSubject.chat(conversationId))
                ConversationBranchSetupCoordinator.cleanDeleted(appContext, conversationId)
                val storyMemory = io.github.mangi.nexo.data.repository.CharacterMemoryRepository
                storyMemory.discard(appContext, storyMemory.storyKey(conversationId))
            } }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { AndroidAgentLogger.warn("Conversation link cleanup failed: type=${failure.safeLogType()}") }
        }
    }

    private fun abortPendingConversationDelete(conversationId: String) {
        if (pendingConversationDeletes.remove(conversationId)) {
            Toast.makeText(appContext, R.string.conversation_delete_save_failed, Toast.LENGTH_LONG).show()
        }
    }

    fun renameConversation(conversationId: String, title: String) {
        val trimmed = title.trim()
        if (trimmed.isBlank()) return
        invalidateAutoTitle(conversationId)
        conversationTitles = conversationTitles + (conversationId to trimmed)
        conversationUpdatedAt = conversationUpdatedAt.putting(conversationId, System.currentTimeMillis())
        refreshConversationSummaries()
        persistConversations()
    }

    fun toggleConversationPin(conversationId: String) {
        setConversationPinned(conversationId, conversationId !in conversationPinnedIds)
    }

    fun setConversationPinned(conversationId: String, pinned: Boolean): Deferred<Boolean>? {
        if (conversationId !in conversationsById) return null
        if ((conversationId in conversationPinnedIds) == pinned) return null
        conversationPinnedIds = if (pinned) conversationPinnedIds + conversationId else conversationPinnedIds - conversationId
        refreshConversationSummaries()
        return persistConversations()
    }

    suspend fun exportConversationMarkdown(conversationId: String): String? {
        if (conversationId !in conversationsById) return null
        if (!persistConversations().await()) error(appContext.getString(R.string.conversation_persistence_failed))
        val title = conversationTitles[conversationId]?.takeIf { it.isNotBlank() }
            ?: appContext.getString(R.string.conversation_unnamed)
        return withContext(Dispatchers.IO) { ConversationMarkdownExporter.export(
            title = title,
            messages = AgentConversationStore.loadAllMessages(appContext, conversationId),
            labels = ConversationMarkdownExporter.Labels(
                user = appContext.getString(R.string.conversation_export_user),
                assistant = appContext.getString(R.string.conversation_export_assistant),
                thinking = appContext.getString(R.string.conversation_export_thinking),
                toolLineFormat = appContext.getString(R.string.conversation_export_tool_line),
                toolsLineFormat = appContext.getString(R.string.conversation_export_tools_line),
                argumentsFormat = appContext.getString(R.string.conversation_export_tool_arguments),
                resultFormat = appContext.getString(R.string.conversation_export_tool_result),
                imagesFormat = appContext.getString(R.string.conversation_export_images),
                toolStatusRunning = appContext.getString(R.string.tool_status_running),
                toolStatusSuccess = appContext.getString(R.string.tool_status_success),
                toolStatusFailed = appContext.getString(R.string.tool_status_failed),
                toolStatusUnknown = appContext.getString(R.string.tool_status_unknown),
                noticeStopped = noticeText(SystemNoticeCode.Stopped),
                noticeEmptyResult = noticeText(SystemNoticeCode.EmptyResult),
                noticeModelRetry = noticeText(SystemNoticeCode.ModelRetry),
                noticeContextCompaction = noticeText(SystemNoticeCode.ContextCompaction),
                noticeAccessibility = noticeText(SystemNoticeCode.AccessibilityWaiting),
                accessibilityPhases = io.github.mangi.nexo.agent.accessibility.AccessibilityWaitPhase.entries.associate {
                    it.wireValue to appContext.getString(it.textResource())
                },
                noticeRuntimeFailed = noticeText(SystemNoticeCode.RuntimeFailed),
                noticeInterrupted = noticeText(SystemNoticeCode.Interrupted),
            ),
        ) }
    }

    fun createConversationBranch(messageId: String) {
        val sourceId = selectedConversationId ?: return
        if (isCreatingConversationBranch) return
        isCreatingConversationBranch = true
        canCancelConversationBranch = true
        conversationBranchPhase = R.string.branch_stage_save_source
        conversationBranchJob = scope.launch {
            try {
                withLoadedConversations(setOf(sourceId)) {
                    conversationLoadMutex.withLock {
                        val source = conversationsById[sourceId] ?: error("BRANCH_SOURCE_MISSING")
                        check(runStore.activeRunId(sourceId) == null && !source.isStreaming && !source.isCompacting && source.messageEdit == null)
                        check(persistConversations().await()) { "BRANCH_SAVE_FAILED" }
                        conversationBranchPhase = R.string.branch_stage_read_history
                        val stored = AgentConversationStore.loadBranchSource(appContext, sourceId, messageId)
                        val current = conversationsById[sourceId] ?: error("BRANCH_SOURCE_MISSING")
                        check(runStore.activeRunId(sourceId) == null && !current.isStreaming && !current.isCompacting && current.messageEdit == null)
                        check(source.messages == current.messages && source.history == current.history && source.journal == current.journal &&
                            source.roleplayMessages == current.roleplayMessages && source.roleplay == current.roleplay)
                        val full = RoleplayConversationReducer.decorate(source.copy(messages = stored.messages,
                            messageStartIndex = 0, hasEarlierMessages = false))
                        val planned = withContext(Dispatchers.Default) {
                            AgentConversationBranchPlanner.create(sourceId, full, stored.positions, messageId, stored.node,
                                verifiedPrefix = stored.verifiedPrefix)
                        }
                        val setup = ConversationBranchSetupCoordinator.capture(appContext, sourceId,
                            planned.draft.node.conversationId, planned.draft.node.createdAt)
                        val plan = planned.copy(draft = planned.draft.copy(setup = setup))
                        // 计算期间源会话仍可能收到运行/编辑事件；提交前再次核对。
                        val latest = conversationsById[sourceId] ?: error("BRANCH_SOURCE_MISSING")
                        check(runStore.activeRunId(sourceId) == null && !latest.isStreaming && !latest.isCompacting && latest.messageEdit == null &&
                            current.messages == latest.messages && current.journal == latest.journal && current.history == latest.history &&
                            current.roleplayMessages == latest.roleplayMessages && current.roleplay == latest.roleplay)
                        val id = plan.draft.node.conversationId
                        if (plan.state.roleplay == null) {
                            check(io.github.mangi.nexo.agent.prompt.PromptInjectionStore.bindNewConversationDefault(id)) {
                                "BRANCH_PROMPT_BINDING_FAILED"
                            }
                        }
                        canCancelConversationBranch = false
                        conversationBranchPhase = R.string.branch_stage_save_branch
                        conversationsById = conversationsById.putting(id, plan.state)
                        conversationTitles = conversationTitles + (id to uniqueConversationTitle(
                            appContext.getString(R.string.branch_title_from,
                                conversationTitles[sourceId]?.takeIf(String::isNotBlank)
                                    ?: appContext.getString(R.string.conversation_unnamed)),
                            id,
                        ))
                        conversationUpdatedAt = conversationUpdatedAt.putting(id, plan.draft.node.createdAt)
                        pendingBranchDrafts = pendingBranchDrafts + (id to plan.draft)
                        refreshConversationSummaries()
                        // 先把 child 纳入 UI 保存快照；同一事务再写消息、检查点及分支关系。
                        check(persistConversations().await()) { "BRANCH_SAVE_FAILED" }
                        conversationBranchPhase = R.string.branch_stage_inherit_settings
                        val initialized = ConversationBranchSetupCoordinator.ensure(appContext, id)
                        refreshConversationSummaries()
                        selectConversation(id)
                        Toast.makeText(appContext, if (!initialized) R.string.branch_setup_required
                            else if (plan.draft.node.historyMode == "journal") R.string.branch_created
                            else R.string.branch_created_reconstructed, Toast.LENGTH_LONG).show()
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                AndroidAgentLogger.error("Conversation branch failed: type=${failure.safeLogType()}")
                val message = when (failure.message) {
                    "BRANCH_HISTORY_TOO_LARGE" -> R.string.branch_prefix_too_large
                    "BRANCH_INTERMEDIATE_REPLY" -> R.string.branch_prefix_intermediate_reply
                    "BRANCH_SOURCE_MESSAGE_MISSING" -> R.string.branch_prefix_source_changed
                    "BRANCH_UNFINISHED_TOOLS" -> R.string.branch_prefix_unfinished_tools
                    else -> R.string.branch_create_failed
                }
                Toast.makeText(appContext, message, Toast.LENGTH_LONG).show()
            } finally {
                isCreatingConversationBranch = false
                canCancelConversationBranch = false
                conversationBranchJob = null
            }
        }
    }

    fun isConversationBusy(id: String): Boolean = runStore.activeRunId(id) != null ||
        conversationsById[id]?.let { it.isStreaming || it.isCompacting || it.messageEdit != null } == true

    fun cancelConversationBranch() {
        if (canCancelConversationBranch) conversationBranchJob?.cancel()
    }

    private fun noticeText(code: SystemNoticeCode): String = appContext.getString(
        when (code) {
            SystemNoticeCode.Stopped -> R.string.system_notice_stopped
            SystemNoticeCode.EmptyResult -> R.string.system_notice_empty_result
            SystemNoticeCode.ContextCompaction -> R.string.context_compaction
            SystemNoticeCode.AccessibilityWaiting -> R.string.accessibility_wait_title
            SystemNoticeCode.ModelRetry -> R.string.system_notice_model_retry
            SystemNoticeCode.RuntimeFailed -> R.string.system_notice_runtime_failed
            SystemNoticeCode.Interrupted -> R.string.system_notice_interrupted
        },
    )

    fun sendCurrentMessage(submittedText: String? = null): Boolean =
        submitOrQueueCurrentMessage(submittedText = submittedText, immediateInterrupt = false)

    fun interruptAndSendCurrentMessage(submittedText: String? = null): Boolean =
        submitOrQueueCurrentMessage(submittedText = submittedText, immediateInterrupt = true)

    /** One-shot media command; the chat model and workflow binding are not changed. */
    fun sendDirectMedia(submittedText: String, action: RuntimeDirectMediaActions.Action): Boolean {
        val state = homeState
        val prompt = submittedText.trim()
        val originalId = selectedConversationId
        val query = action is RuntimeDirectMediaActions.Action.Status
        if (!state.isConversationLoaded || state.isStreaming || state.isCompacting || state.messageEdit != null ||
            originalId in pendingConversationDeletes || originalId?.isReadOnlyExternalArchiveConversation() == true) return false
        if (query && originalId == null || !query && (state.pendingImages.isNotEmpty() ||
                state.pendingFileReferences.isNotEmpty() || prompt.isBlank())) return false
        if (action is RuntimeDirectMediaActions.Action.Image &&
            OnlineImageGeneration.boundCandidate(providers, edit = action.artifactId != null, binding = action.selection) == null) {
            Toast.makeText(appContext, "所选图片模型已不可用，请重新选择。", Toast.LENGTH_SHORT).show()
            return false
        }
        if (originalId == null && (action is RuntimeDirectMediaActions.Action.Image && action.artifactId != null ||
                action is RuntimeDirectMediaActions.Action.Video && action.artifactId != null)) return false
        val conversationId = originalId ?: newConversationId()
        val request = try {
            RuntimeDirectMediaActions.request(action, prompt, ConversationSubject.chat(conversationId))
        } catch (_: IllegalArgumentException) {
            Toast.makeText(appContext, "媒体请求超出可提交范围。", Toast.LENGTH_SHORT).show()
            return false
        }
        if (originalId == null) {
            if (!io.github.mangi.nexo.agent.prompt.PromptInjectionStore.bindNewConversationDefault(conversationId)) {
                Toast.makeText(appContext, "无法保存新会话的默认提示词。", Toast.LENGTH_SHORT).show()
                return false
            }
            selectedConversationId = conversationId
            attachmentDraftCoordinator.markLoaded(ConversationSubject.chat(conversationId))
        }
        val previousTitle = conversationTitles[conversationId]
        if (previousTitle.isNullOrBlank()) {
            conversationTitles = conversationTitles + (conversationId to
                uniqueConversationTitle(defaultConversationTitle(prompt, emptyList()), conversationId))
        }
        conversationPaneState = conversationPaneState.copy(selectedConversationId = conversationId)
        val userMessage = UserMessageUi(id = "user-${request.runId}", content =
            if (query) action.label else "${action.label}：$prompt")
        val accepted = launchConversationRun(
            conversationId = conversationId,
            runId = request.runId,
            prompt = request.prompt,
            images = emptyList(),
            history = state.history,
            userHistoryMessage = if (query) null else AgentModelClient.buildUserHistoryMessage(text = userMessage.content, images = emptyList())
                .copy(messageId = userMessage.id),
            messages = state.messages + userMessage,
            state = if (query) state else state.copy(input = ""),
            reasoningEffort = ReasoningEffort.OFF,
            operation = request.operation,
            directMediaRequest = request,
        )
        if (originalId == null) {
            if (accepted) {
                attachmentDraftCoordinator.clear(ConversationSubject.chat(null))
            } else {
                selectedConversationId = null
                conversationTitles = conversationTitles - conversationId
                conversationPaneState = conversationPaneState.copy(selectedConversationId = null)
                attachmentDraftCoordinator.forgetLoaded(ConversationSubject.chat(conversationId))
                if (!io.github.mangi.nexo.agent.prompt.PromptInjectionStore.unbind(
                        io.github.mangi.nexo.agent.prompt.PromptTarget.conversation(conversationId))) {
                    AndroidAgentLogger.warn("Direct media prompt binding rollback failed")
                }
            }
        }
        return accepted
    }

    /** Continues an interrupted chat from its recovered question and checkpoint history. */
    suspend fun resumeRecoveredRunInput(request: RunInputRequest, answer: String, retryPendingDispatch: Boolean = false): Boolean {
        val text = answer.trim()
        if (!retryPendingDispatch && request.part.deadlineAtMillis?.let { System.currentTimeMillis() > it } == true) return false
        val answerLabel = if (request.part.questions.isNotEmpty()) {
            val forms = runCatching { io.github.mangi.nexo.agent.runtime.RunInputForms.answer(request.part.questions, text) }.getOrNull() ?: return false
            io.github.mangi.nexo.agent.runtime.RunInputForms.summary(request.part.questions, forms)
        } else {
            if (text.isEmpty() || text.length > 4000 || !request.part.allowFreeText && text !in request.part.options) return false
            text
        }
        if (request.source == io.github.zhh_lgtm.nexo.kernel.api.RunSource.MEETING_HOST ||
            request.source == io.github.zhh_lgtm.nexo.kernel.api.RunSource.MEETING_PARTICIPANT
        ) {
            return MeetingRunCoordinator.resumeInput(appContext, request, text)
        }
        val conversationId = request.conversationId ?: return false
        return withLoadedConversations(setOf(conversationId)) {
            withContext(Dispatchers.Main.immediate) {
                if (conversationId in pendingConversationDeletes) return@withContext false
                val state = conversationsById[conversationId] ?: return@withContext false
                if (state.isStreaming || state.isCompacting) return@withContext false
                // Consumption is committed with the answer/outbox before any Runtime submission.
                val continuation = withContext(Dispatchers.IO) {
                    io.github.mangi.nexo.agent.runtime.RecoveredRunInputStore(appContext).use { store ->
                        if (retryPendingDispatch) store.retryPending(appContext, request.part.requestId, request.runId)
                        else store.prepare(appContext, request, text, state.history)
                    }
                } ?: return@withContext false
                val current = conversationsById[conversationId] ?: return@withContext false
                if (current.isStreaming || current.isCompacting || conversationId in pendingConversationDeletes) return@withContext false
                val notice = if (continuation.exact) "补充回答（恢复原工具结果）\n" else
                    "补充回答（旧记录无法恢复原工具调用；本轮仅核对资料与整理答复，未重放操作）\n"
                launchConversationRun(
                    conversationId = conversationId, runId = continuation.runId,
                    prompt = continuation.requestId, images = emptyList(), history = continuation.messages,
                    userHistoryMessage = null,
                    messages = current.messages + UserMessageUi(id = "user-${continuation.runId}", content = notice + answerLabel),
                    state = current.copy(workflowMode = continuation.workflowMode?.let(WorkflowMode::valueOf) ?: current.workflowMode),
                    reasoningEffort = current.reasoningEffort,
                    operation = AgentRuntimeWire.OP_RESUME_INPUT,
                )
            }
        }
    }

    /** External input is a one-shot handoff; local editing belongs to the draft repository. */
    fun consumeInputSync(conversationId: String?, version: Int, text: String) {
        if (selectedConversationId != conversationId || homeState.inputSyncVersion != version ||
            homeState.messageEdit != null || homeState.input != text || text.isEmpty()) return
        updateCurrentConversation(homeState.copy(input = ""), updateTimestamp = false)
    }

    suspend fun insertPluginDraft(expectedConversation: String?, text: String): Boolean = withContext(Dispatchers.Main.immediate) {
        if (selectedConversationId != expectedConversation || homeState.messageEdit != null) return@withContext false
        ConversationDraftRepository.get(appContext).insertExternal(ConversationSubject.chat(expectedConversation), text) {
            selectedConversationId == expectedConversation && homeState.messageEdit == null
        }
    }

    suspend fun pluginDraft(expectedConversation: String?): String? = withContext(Dispatchers.Main.immediate) {
        if (selectedConversationId != expectedConversation || homeState.messageEdit != null) return@withContext null
        val repository = ConversationDraftRepository.get(appContext)
        val subject = ConversationSubject.chat(expectedConversation)
        val draft = repository.activeDraft(subject) ?: repository.load(repository.open(subject))
        draft?.text?.takeIf { selectedConversationId == expectedConversation }
    }

    fun steerQueuedMessage(id: String) {
        if (!homeState.isConversationLoaded || selectedConversationId in pendingGoalEdits) return
        val (nextState, promoted) = AgentMessageQueueReducer.promoteToInterrupt(homeState, id)
        if (promoted == null) return
        updateCurrentConversation(nextState, updateTimestamp = false)
        if (nextState.isStreaming && !nextState.isCompacting) {
            submitChatSupplement(selectedConversationId, promoted)
        } else if (!nextState.isStreaming && !nextState.isCompacting) {
            dispatchQueuedMessage(selectedConversationId, promoted)
        }
    }

    fun recallQueuedMessage(id: String, currentDraftText: String) {
        if (!homeState.isConversationLoaded || pendingChatSupplements.values.any { it.queueId == id }) return
        val nextState = AgentMessageQueueReducer.recallToDraft(
            state = homeState,
            currentInputText = currentDraftText,
            id = id,
        ) ?: return
        updateCurrentConversation(nextState, updateTimestamp = false)
    }

    fun removeQueuedMessage(id: String) {
        if (!homeState.isConversationLoaded || pendingChatSupplements.values.any { it.queueId == id }) return
        val nextState = AgentMessageQueueReducer.remove(homeState, id)
        if (nextState !== homeState) {
            updateCurrentConversation(nextState, updateTimestamp = false)
        }
    }

    private fun submitOrQueueCurrentMessage(
        submittedText: String?,
        immediateInterrupt: Boolean,
    ): Boolean {
        if (!homeState.isConversationLoaded || homeState.isCompacting ||
            selectedConversationId in pendingConversationDeletes) return false
        val prompt = (submittedText ?: homeState.input).trim()
        val pendingImages = homeState.pendingImages
        val pendingFileReferences = homeState.pendingFileReferences
        if (prompt.isBlank() && pendingImages.isEmpty() && pendingFileReferences.isEmpty()) {
            return false
        }
        if (!homeState.isStreaming) {
            homeState.messageEdit?.takeIf { it.preserveFollowingMessages }?.let { edit ->
                val updated = RoleplayConversationReducer.edit(homeState, edit.targetMessageId, prompt) ?: return false
                updateCurrentConversation(updated.copy(
                    input = edit.previousInput,
                    pendingImages = edit.previousImages,
                    pendingFileReferences = edit.previousFileReferences,
                    messageEdit = null,
                ))
                refreshConversationSummaries()
                persistConversations()
                return true
            }
        }
        val fileReferences = pendingFileReferences.map { it.reference }
        if (
            !AgentFileReferencePolicy.canSend(
                references = fileReferences,
                terminalToolsEnabled = agentBooleanForUi(Prefs.Keys.AGENT_TERMINAL_TOOLS),
            )
        ) {
            Toast.makeText(
                appContext,
                appContext.getString(R.string.state_ui_file_path_reference_requires_opening_the_termina_deca4c),
                Toast.LENGTH_SHORT,
            ).show()
            return false
        }

        if (homeState.isStreaming) {
            val queued = QueuedMessageUi(
                id = "queue-${UUID.randomUUID()}",
                content = prompt,
                pendingImages = pendingImages,
                pendingFileReferences = pendingFileReferences,
                immediateInterrupt = immediateInterrupt,
                selectedSkillIds = homeState.selectedSkillIds,
            )
            updateCurrentConversation(
                state = AgentMessageQueueReducer.enqueue(homeState, queued),
                updateTimestamp = false,
            )
            if (immediateInterrupt) {
                submitChatSupplement(selectedConversationId, queued)
            }
            return true
        }

        val edit = homeState.messageEdit
        if (edit == null && selectedConversationId?.isReadOnlyExternalArchiveConversation() == true) {
            moveCurrentDraftToNewConversation()
        }

        val editBoundary = edit?.let {
            AgentConversationRevisionReducer.boundary(homeState, it.targetMessageId)
        }
        if (edit != null && editBoundary == null) {
            cancelMessageEdit()
            return false
        }

        val wasNew = selectedConversationId == null
        val conversationId = selectedConversationId ?: newConversationId().also {
            if (!io.github.mangi.nexo.agent.prompt.PromptInjectionStore.bindNewConversationDefault(it)) {
                Toast.makeText(appContext, "无法保存新会话的默认提示词，请检查提示词设置后重试。", Toast.LENGTH_LONG).show()
                return false
            }
            selectedConversationId = it
            attachmentDraftCoordinator.markLoaded(ConversationSubject.chat(it))
        }
        val accepted = dispatchMessageToConversation(
            conversationId = conversationId,
            state = homeState,
            prompt = prompt,
            pendingImages = pendingImages,
            pendingFileReferences = pendingFileReferences,
            editBoundary = editBoundary,
            selectedSkillIds = homeState.selectedSkillIds,
        )
        if (!accepted && wasNew) {
            invalidateAutoTitle(conversationId)
            selectedConversationId = null
            conversationTitles = conversationTitles - conversationId
            attachmentDraftCoordinator.forgetLoaded(ConversationSubject.chat(conversationId))
            if (!io.github.mangi.nexo.agent.prompt.PromptInjectionStore.unbind(
                    io.github.mangi.nexo.agent.prompt.PromptTarget.conversation(conversationId),
                )) {
                AndroidAgentLogger.warn("New conversation prompt binding rollback failed")
            }
        }
        if (accepted && wasNew) attachmentDraftCoordinator.clear(ConversationSubject.chat(null))
        return accepted
    }

    private fun dispatchQueuedMessage(
        conversationId: String?,
        item: QueuedMessageUi,
    ) {
        val targetConversationId = conversationId ?: return
        if (targetConversationId in pendingConversationDeletes) return
        val state = conversationsById[targetConversationId] ?: return
        if (state.isStreaming || state.isCompacting) return
        val fileReferences = item.pendingFileReferences.map { it.reference }
        if (
            !AgentFileReferencePolicy.canSend(
                references = fileReferences,
                terminalToolsEnabled = agentBooleanForUi(Prefs.Keys.AGENT_TERMINAL_TOOLS),
            )
        ) {
            Toast.makeText(
                appContext,
                appContext.getString(R.string.state_ui_file_path_reference_requires_opening_the_termina_deca4c),
                Toast.LENGTH_SHORT,
            ).show()
            return
        }
        dispatchMessageToConversation(
            conversationId = targetConversationId,
            state = state,
            prompt = item.content,
            pendingImages = item.pendingImages,
            pendingFileReferences = item.pendingFileReferences,
            editBoundary = null,
            preserveCurrentDraft = true,
            selectedSkillIds = item.selectedSkillIds,
        )
    }

    private fun dispatchMessageToConversation(
        conversationId: String,
        state: AgentChatHomeUiState,
        prompt: String,
        pendingImages: List<PendingImageUi>,
        pendingFileReferences: List<PendingFileReferenceUi>,
        editBoundary: AgentConversationRevisionReducer.Boundary?,
        preserveCurrentDraft: Boolean = false,
        selectedSkillIds: List<String> = state.selectedSkillIds,
    ): Boolean {
        val fileReferences = pendingFileReferences.map { it.reference }
        val runtimePrompt = AgentFileReferencePromptCodec.format(prompt, fileReferences)
        val runId = "run-${UUID.randomUUID()}"
        val userMessage = UserMessageUi(
            id = editBoundary?.userMessage?.id ?: "user-$runId",
            content = runtimePrompt,
            images = pendingImages.map { it.dataUrl },
            isEdited = editBoundary != null,
        )
        val history = editBoundary?.historyPrefix ?: state.history
        val messages = if (editBoundary == null) {
            state.messages + userMessage
        } else {
            state.messages.take(editBoundary.userMessageIndex) + userMessage
        }
        val userHistoryMessage = AgentModelClient.buildUserHistoryMessage(
            text = runtimePrompt,
            images = pendingImages.toHistoryImages(),
        ).copy(messageId = userMessage.id)

        val currentTitle = conversationTitles[conversationId]
        val ownedFallback = autoTitleFallbacks[conversationId]
        if (editBoundary != null) autoTitleJobs.remove(conversationId)?.cancel()
        val nextAutoTitle = uniqueConversationTitle(defaultConversationTitle(prompt, fileReferences), conversationId)
        val title = if (
            editBoundary?.userMessageIndex == 0 &&
            (currentTitle.isNullOrBlank() || (ownedFallback != null && currentTitle == ownedFallback))
        ) {
            nextAutoTitle
        } else {
            currentTitle?.takeIf(String::isNotBlank) ?: nextAutoTitle
        }

        conversationTitles = conversationTitles + (conversationId to title)
        if (!state.hasEarlierMessages && state.roleplay == null && state.workflowMode == WorkflowMode.CHAT &&
            ((ownedFallback != null && currentTitle == ownedFallback) ||
                (currentTitle.isNullOrBlank() && state.messages.isEmpty()))
        ) {
            autoTitleFallbacks[conversationId] = title
        }
        if (selectedConversationId == conversationId) {
            conversationPaneState = conversationPaneState.copy(selectedConversationId = conversationId)
        }
        return launchConversationRun(
            conversationId = conversationId,
            runId = runId,
            prompt = runtimePrompt,
            images = pendingImages,
            history = history,
            userHistoryMessage = userHistoryMessage,
            messages = messages,
            state = if (preserveCurrentDraft) {
                state.copy(
                    history = history,
                    journal = editBoundary?.journalPrefix ?: state.journal,
                    messageEdit = null,
                )
            } else {
                state.copy(
                    history = history,
                    journal = editBoundary?.journalPrefix ?: state.journal,
                    input = "",
                    pendingImages = emptyList(),
                    pendingFileReferences = emptyList(),
                    messageEdit = null,
                )
            },
            reasoningEffort = state.reasoningEffort,
            selectedSkillIds = selectedSkillIds,
        )
    }

    fun beginMessageEdit(messageId: String) {
        if (homeState.isStreaming || homeState.messageEdit != null) return
        if (homeState.roleplay != null) {
            if (messageId !in homeState.roleplayMessages.links) return
            val content = when (val message = homeState.messages.firstOrNull { it.id == messageId }) {
                is UserMessageUi -> message.content
                is AgentMessageUi -> message.content
                else -> return
            }
            updateCurrentConversation(homeState.copy(
                input = content, pendingImages = emptyList(), pendingFileReferences = emptyList(),
                messageEdit = MessageEditUiState(messageId, homeState.input, homeState.pendingImages,
                    homeState.pendingFileReferences, hasLaterTurns = false, preserveFollowingMessages = true),
            ))
            return
        }
        val boundary = revisionBoundary(messageId) ?: return
        val images = boundary.userMessage.images.mapIndexed { index, dataUrl ->
            PendingImageUi(
                id = "edit-${boundary.userMessage.id}-$index",
                uri = dataUrl,
                dataUrl = dataUrl,
                mimeType = dataUrl.imageMimeType(),
            )
        }
        val parsedPrompt = AgentFileReferencePromptCodec.parse(boundary.userMessage.content)
        val fileReferences = parsedPrompt.references.mapIndexed { index, reference ->
            PendingFileReferenceUi(
                id = "edit-${boundary.userMessage.id}-file-$index",
                reference = reference,
            )
        }
        updateCurrentConversation(
            homeState.copy(
                input = parsedPrompt.request,
                pendingImages = images,
                pendingFileReferences = fileReferences,
                messageEdit = MessageEditUiState(
                    targetMessageId = boundary.userMessage.id,
                    previousInput = homeState.input,
                    previousImages = homeState.pendingImages,
                    previousFileReferences = homeState.pendingFileReferences,
                    hasLaterTurns = boundary.laterTurnCount > 0,
                ),
            )
        )
        if (boundary.contextWasCompacted) showCompactedRevisionNotice()
    }

    fun cancelMessageEdit() {
        val edit = homeState.messageEdit ?: return
        updateCurrentConversation(
            homeState.copy(
                input = edit.previousInput,
                pendingImages = edit.previousImages,
                pendingFileReferences = edit.previousFileReferences,
                messageEdit = null,
            )
        )
    }

    fun messageRevisionImpact(messageId: String): MessageRevisionImpact? =
        if (homeState.roleplay != null && messageId.startsWith("greeting-")) MessageRevisionImpact(0)
        else revisionBoundary(messageId)?.let { boundary ->
            MessageRevisionImpact(laterTurnCount = boundary.laterTurnCount)
        }

    private fun revisionBoundary(messageId: String): AgentConversationRevisionReducer.Boundary? =
        AgentConversationRevisionReducer.boundary(homeState, messageId).also { boundary ->
            if (boundary == null && homeState.hasEarlierMessages) {
                Toast.makeText(appContext, R.string.conversation_load_turn_start, Toast.LENGTH_SHORT).show()
            }
        }

    fun deleteMessageTurn(messageId: String) {
        if (homeState.isStreaming || homeState.messageEdit != null) return
        val conversationId = selectedConversationId ?: return
        if (homeState.roleplay != null && messageId.startsWith("greeting-")) {
            val originalId = homeState.roleplayMessages.links[messageId]?.transcriptMessageId ?: return
            val updated = homeState.copy(
                messages = homeState.messages.filterNot { it.id == messageId },
                journal = homeState.journal.filterNot { it.messageId == originalId },
                history = homeState.history.filterNot { it.messageId == originalId || it.contextSummary },
                roleplayMessages = homeState.roleplayMessages.copy(
                    links = homeState.roleplayMessages.links - messageId,
                    revisions = homeState.roleplayMessages.revisions - messageId,
                ),
            )
            val history = RoleplayConversationReducer.projectJournal(updated) ?: return
            updateConversation(conversationId, updated.copy(history = history))
            refreshConversationSummaries()
            persistConversations()
            return
        }
        if (revisionBoundary(messageId) == null) return
        val removed = AgentConversationRevisionReducer.deleteFromTurn(homeState, messageId) ?: return
        invalidateAutoTitle(conversationId)
        val removedIds = homeState.messages.mapTo(mutableSetOf()) { it.id }.apply {
            removeAll(removed.messages.map { it.id }.toSet())
        }
        val revised = if (removed.roleplay == null) removed else removed.copy(roleplayMessages = removed.roleplayMessages.copy(
            links = removed.roleplayMessages.links.filterKeys { it !in removedIds },
            revisions = removed.roleplayMessages.revisions.filterKeys { it !in removedIds },
        ))
        if (revised.messages.isEmpty() && !revised.hasEarlierMessages) {
            conversationsById = conversationsById.removing(conversationId)
            conversationTitles = conversationTitles - conversationId
            conversationUpdatedAt = conversationUpdatedAt.removing(conversationId)
            conversationMessageActivity = conversationMessageActivity.removing(conversationId)
            fileAttachmentOwnerVersion += 1
            selectedConversationId = null
            homeState = emptyChatState(defaultThinkingEnabled)
            refreshConversationModel()
            conversationPaneState = conversationPaneState.copy(selectedConversationId = null)
            refreshConversationSummaries()
            persistConversations(onSaved = {
                if (!io.github.mangi.nexo.agent.prompt.PromptInjectionStore.unbind(
                        io.github.mangi.nexo.agent.prompt.PromptTarget.conversation(conversationId),
                    )) {
                    AndroidAgentLogger.warn("Conversation prompt binding cleanup failed")
                }
            })
            return
        }
        updateConversation(conversationId, revised)
        refreshConversationSummaries()
        persistConversations()
    }

    fun regenerateMessage(messageId: String) {
        if (homeState.isStreaming || homeState.messageEdit != null) return
        val conversationId = selectedConversationId ?: return
        if (homeState.roleplay != null) {
            val target = homeState.messages.filterIsInstance<AgentMessageUi>().firstOrNull { it.id == messageId } ?: return
            val prefix = RoleplayConversationReducer.rewriteHistory(homeState, messageId) ?: return
            val runId = "run-${UUID.randomUUID()}"
            launchConversationRun(
                conversationId, runId, target.content, emptyList(), prefix, null, homeState.messages,
                homeState.copy(roleplayMessages = homeState.roleplayMessages.copy(
                    pendingRewrites = homeState.roleplayMessages.pendingRewrites + (runId to messageId),
                )), homeState.reasoningEffort, operation = AgentRuntimeWire.OP_REWRITE_REPLY,
                rewriteTargetMessageId = messageId,
            )
            return
        }
        val boundary = revisionBoundary(messageId) ?: return
        if (boundary.userMessageIndex == 0) autoTitleJobs.remove(conversationId)?.cancel()
        val images = boundary.userMessage.images.mapIndexed { index, dataUrl ->
            PendingImageUi(
                id = "regenerate-${boundary.userMessage.id}-$index",
                uri = dataUrl,
                dataUrl = dataUrl,
                mimeType = dataUrl.imageMimeType(),
            )
        }
        val runId = "run-${UUID.randomUUID()}"
        val userHistoryMessage = AgentModelClient.buildUserHistoryMessage(
            text = boundary.userMessage.content,
            images = images.toHistoryImages(),
        ).copy(messageId = boundary.userMessage.id)
        if (boundary.contextWasCompacted) showCompactedRevisionNotice()
        launchConversationRun(
            conversationId = conversationId,
            runId = runId,
            prompt = boundary.userMessage.content,
            images = images,
            history = boundary.historyPrefix,
            userHistoryMessage = userHistoryMessage,
            messages = homeState.messages.take(boundary.userMessageIndex + 1),
            state = homeState.copy(history = boundary.historyPrefix, journal = boundary.journalPrefix),
            reasoningEffort = homeState.reasoningEffort,
        )
    }

    fun compactCurrentContext(selection: IntRange? = null) {
        val conversationId = selectedConversationId ?: return
        if (runStore.activeRunId(conversationId) != null || !homeState.canCompactContext || modelPickerState.isChanging) return
        launchConversationRun(
            conversationId = conversationId,
            runId = java.util.UUID.randomUUID().toString(),
            prompt = "", images = emptyList(), history = homeState.history,
            userHistoryMessage = null, messages = homeState.messages, state = homeState,
            reasoningEffort = homeState.reasoningEffort, operation = AgentRuntimeWire.OP_COMPACT,
            compactionSelection = selection,
        )
    }

    private fun launchConversationRun(
        conversationId: String,
        runId: String,
        prompt: String,
        images: List<PendingImageUi>,
        history: List<AgentModelClient.ConversationMessage>,
        userHistoryMessage: AgentModelClient.ConversationMessage?,
        messages: List<AgentChatMessageUi>,
        state: AgentChatHomeUiState,
        reasoningEffort: ReasoningEffort,
        operation: String = AgentRuntimeWire.OP_CHAT,
        rewriteTargetMessageId: String? = null,
        compactionSelection: IntRange? = null,
        selectedSkillIds: List<String> = state.selectedSkillIds,
        directMediaRequest: AgentRuntimeWire.RunRequest? = null,
    ): Boolean {
        require((operation == AgentRuntimeWire.OP_DIRECT_MEDIA) == (directMediaRequest != null))
        if (conversationId in pendingConversationDeletes || conversationId in pendingGoalEdits ||
            !runStore.register(runId, conversationId)) return false
        val submissionController = io.github.mangi.nexo.agent.runtime.AgentRunController()
        runStore.registerLocalCancellation(runId, submissionController::cancel)
        // Resolve the run separately so a temporary fallback does not overwrite the conversation binding.
        val runModelId = state.effectiveModelId
        val titleFallback = autoTitleFallbacks[conversationId]?.takeIf {
            operation == AgentRuntimeWire.OP_CHAT && userHistoryMessage != null && state.roleplay == null &&
                state.workflowMode == WorkflowMode.CHAT && !conversationId.isReadOnlyExternalArchiveConversation()
        }
        val runReasoningEffort = providers.enabledModel(runModelId)?.let { (provider, model) ->
            RuntimeConfigRepository.reasoningCapabilities(provider, model)?.normalize(reasoningEffort)
        } ?: ReasoningEffort.OFF

        updateConversation(
            conversationId,
            state.copy(
                isStreaming = true,
                history = if (operation == AgentRuntimeWire.OP_REWRITE_REPLY) state.history else history + listOfNotNull(userHistoryMessage),
                journal = state.journal.ifEmpty { state.history } + listOfNotNull(userHistoryMessage),
                isCompacting = operation == AgentRuntimeWire.OP_COMPACT,
                messages = messages,
                messageEdit = null,
            )
        )
        refreshConversationSummaries()
        val initialPersistence = persistConversations()

        val preparationJob = scope.launch(Dispatchers.IO, start = CoroutineStart.LAZY) {
            var runtimeRequested = false
            try {
            // write-ahead：用户消息未提交前不把可能产生副作用的 run 交给 Runtime。
            if (!initialPersistence.await()) {
                withContext(Dispatchers.Main) {
                    applyRunResult(
                        runId,
                        AgentRuntimeWire.RunResult(
                            runId = runId,
                            ok = false,
                            content = "",
                            error = appContext.getString(R.string.conversation_persistence_failed),
                        )
                    )
                }
                return@launch
            }
            if (directMediaRequest != null) {
                if (!ConversationBranchSetupCoordinator.ensure(appContext, conversationId)) {
                    withContext(Dispatchers.Main) {
                        applyRunResult(runId, AgentRuntimeWire.RunResult(runId, false, "",
                            appContext.getString(R.string.branch_setup_required), operation = operation))
                    }
                    return@launch
                }
                val result = runInterruptible {
                    submissionController.throwIfStopped()
                    runtimeRequested = true
                    AgentExecutionPort.run(appContext, directMediaRequest,
                        onEvent = { event -> enqueueRunEvent(runId, event) }, controller = submissionController)
                }
                withContext(Dispatchers.Main) {
                    applyRunResult(runId, result, acknowledgeRuntimeResult = true)
                }
                return@launch
            }
            state.roleplay?.let { binding ->
                try {
                    CharacterRepository.initialize(appContext)
                    CharacterRepository.get(binding.characterId)?.let { profile ->
                        val updatedBinding = binding.copy(
                            cardSnapshotJson = CharacterCardCodec.encodeJson(profile.card),
                            characterName = profile.card.name, avatarPath = profile.avatarPath,
                        )
                        val saved = withContext(Dispatchers.Main) {
                            conversationsById[conversationId]?.let { current ->
                                updateConversation(conversationId, current.copy(roleplay = updatedBinding))
                            }
                            persistConversations()
                        }.await()
                        check(saved) { "无法保存角色会话设定" }
                    }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    AndroidAgentLogger.warnThrottled("character_run_prepare_failed") {
                        "Character preparation failed: type=${failure.safeLogType()}"
                    }
                    withContext(Dispatchers.Main) {
                        applyRunResult(runId, AgentRuntimeWire.RunResult(runId, false, "", "无法读取或保存角色设定，请重试。",
                            operation = operation, rewriteTargetMessageId = rewriteTargetMessageId))
                    }
                    return@launch
                }
            }
            val permittedReasoningEffort = if (
                agentBooleanForUi(Prefs.Keys.AGENT_THINKING_ENABLED)
            ) {
                runReasoningEffort
            } else {
                ReasoningEffort.OFF
            }
            submissionController.throwIfStopped()
            val pinnedModel = !state.modelId.isNullOrBlank() && state.modelId == runModelId
            val selectedConfig = if (pinnedModel) prepareRuntimeConfig(runModelId) else null
            val config = (selectedConfig ?: RuntimeConfigRepository.currentRuntimeConfig())?.copy(
                terminalTools = agentBooleanForUi(Prefs.Keys.AGENT_TERMINAL_TOOLS),
                browserTools = agentBooleanForUi(Prefs.Keys.AGENT_BROWSER_TOOLS),
                deviceDirectTools = agentBooleanForUi(Prefs.Keys.AGENT_DEVICE_DIRECT_TOOLS),
                deviceSensitiveReadTools =
                    agentBooleanForUi(Prefs.Keys.AGENT_DEVICE_SENSITIVE_READ_TOOLS),
                deviceSensitiveActionTools =
                    agentBooleanForUi(Prefs.Keys.AGENT_DEVICE_SENSITIVE_ACTION_TOOLS),
                subagentTools = agentBooleanForUi(Prefs.Keys.AGENT_SUBAGENT_ENABLED),
                thinkingEnabled = permittedReasoningEffort.enablesReasoning,
                reasoningEffort = permittedReasoningEffort,
            )
            submissionController.throwIfStopped()
            if (config == null) {
                withContext(Dispatchers.Main) {
                    applyRunResult(
                        runId,
                        AgentRuntimeWire.RunResult(
                            runId = runId,
                            ok = false,
                            content = "",
                            error = appContext.getString(R.string.state_ui_please_configure_the_model_provider_and_model_fi_a36e15),
                        )
                    )
                }
                return@launch
            }
            if (!ConversationBranchSetupCoordinator.ensure(appContext, conversationId)) {
                withContext(Dispatchers.Main) {
                    applyRunResult(runId, AgentRuntimeWire.RunResult(runId, false, "", appContext.getString(R.string.branch_setup_required),
                        operation = operation, rewriteTargetMessageId = rewriteTargetMessageId))
                }
                return@launch
            }
            val conversationContextOverride = ConversationExtensionRepository.contextWindowOverride(
                appContext,
                conversationId,
            )
            val effectiveConfig = config.let { base ->
                conversationContextOverride?.let { requested ->
                    val ceiling = base.knownContextWindow ?: base.contextWindow
                    base.copy(contextWindow = ceiling?.let { minOf(it, requested) } ?: requested)
                } ?: base
            }
            val modelImages = images.map { p ->
                AgentModelClient.ModelImage(
                    reference = p.uri,
                    mimeType = p.mimeType,
                    bytes = 0,
                    source = "user_attach",
                )
            }
            val routeDecision = withContext(Dispatchers.IO) {
                RuntimeConfigRepository.routeChatRuntimeConfig(
                    primary = effectiveConfig,
                    primaryModelId = runModelId.orEmpty(),
                    pinned = selectedConfig != null,
                    contextWindowLimit = conversationContextOverride,
                    requirements = ModelCandidateRouteRequest(
                        purpose = ModelCandidatePurpose.CHAT,
                        estimatedInputTokens = ContextBudgetPolicy.estimateTextTokens(prompt) +
                            ContextBudgetPolicy.estimateTextTokens(effectiveConfig.systemPrompt) +
                            ContextBudgetPolicy.estimateMessages(history) +
                            ContextBudgetPolicy.estimateImages(modelImages.size),
                        requiredTools = operation == AgentRuntimeWire.OP_CHAT && state.workflowMode != WorkflowMode.CHAT,
                        requiredVision = modelImages.isNotEmpty(),
                    ),
                )
            }
            val routedConfig = routeDecision.selected?.config?.let { routed ->
                val effort = if (agentBooleanForUi(Prefs.Keys.AGENT_THINKING_ENABLED)) {
                    routed.reasoningCapabilities?.normalize(reasoningEffort) ?: ReasoningEffort.OFF
                } else ReasoningEffort.OFF
                routed.copy(reasoningEffort = effort, thinkingEnabled = effort.enablesReasoning)
            }
            if (routedConfig == null) {
                withContext(Dispatchers.Main) {
                    applyRunResult(
                        runId,
                        AgentRuntimeWire.RunResult(
                            runId = runId,
                            ok = false,
                            content = "",
                            error = "没有符合本次会话工具、视觉或上下文约束的候选模型。请调整候选模型集合。",
                            operation = operation,
                            rewriteTargetMessageId = rewriteTargetMessageId,
                        ),
                    )
                }
                return@launch
            }
            if (withContext(Dispatchers.Main) { runStore.isStopRequested(runId) }) {
                withContext(Dispatchers.Main) {
                    applyRunResult(runId, AgentRuntimeWire.RunResult(runId, false, "", "已停止", operation = operation))
                }
                return@launch
            }
            val request = AgentRuntimeWire.RunRequest(
                operation = operation,
                rewriteTargetMessageId = rewriteTargetMessageId,
                runId = runId,
                prompt = prompt,
                config = routedConfig.copy(supportsSearchSuggestions = true),
                images = modelImages,
                history = history,
                handoff = AgentRuntimeWire.EntryHandoff(
                    id = runId,
                    source = AgentRuntimeWire.AGENT_UI_HANDOFF_SOURCE,
                    payload = AgentUiHandoffPayload(
                        conversationId = conversationId,
                        workflowMode = state.workflowMode.name,
                        selectedSkillIds = selectedSkillIds,
                    ).toJson(),
                ),
                compactionSelection = compactionSelection,
            )
            val providerFallback = AtomicBoolean(false)
            val runtimeResult = runInterruptible {
                submissionController.throwIfStopped()
                runtimeRequested = true
                AgentExecutionPort.run(
                    context = appContext,
                    request = request,
                    onEvent = { event ->
                        if (AutomaticTitleGenerator.isModelFallback(event)) providerFallback.set(true)
                        enqueueRunEvent(runId, event)
                    },
                    controller = submissionController,
                )
            }
            val result = if (state.roleplay == null && AgentRuntimeLocalFallback.shouldUse(request, runtimeResult)) {
                runInterruptible {
                    AgentRuntimeLocalFallback.run(request, submissionController,
                        executionStore = io.github.mangi.nexo.data.repository.NexoExecutionStore.get(appContext),
                        onTelemetry = RunMetricsActions.ingest(appContext)::record, priceResolver = { provider, model ->
                        RunMetricsActions.prices(appContext).resolve(provider, model)
                    }) { event ->
                        // Runtime IPC events arrive on Main; the local model runs on IO.
                        // Keep the same delivery ordering and thread ownership for both paths.
                        runBlocking(Dispatchers.Main.immediate) {
                            enqueueRunEvent(runId, event)
                        }
                    }
                }
            } else {
                runtimeResult
            }
            withContext(Dispatchers.Main) {
                applyRunResult(runId, result, acknowledgeRuntimeResult = true,
                    autoTitle = titleFallback?.let {
                        ChatTitleInput(it, AgentFileReferencePromptCodec.parse(prompt).request,
                            routedConfig.takeUnless { providerFallback.get() })
                    })
            }
            } catch (cancelled: CancellationException) {
                // ViewModel disposal must not acknowledge or replay an uncertain Runtime result.
                throw cancelled
            } catch (failure: Exception) {
                AndroidAgentLogger.warn("Conversation submission failed: type=${failure.safeLogType()}")
                withContext(Dispatchers.Main) {
                    applyRunResult(runId, AgentRuntimeWire.RunResult(
                        runId = runId, ok = false, content = "",
                        error = if (submissionController.isUserCancelled) "已停止" else if (runtimeRequested)
                            "任务连接或结果处理异常，请重新打开会话核对已保存的结果，勿直接重复执行。"
                        else "任务准备失败，请检查模型和会话配置后重试。",
                        contextSnapshotRef = if (runtimeRequested) runId else "",
                        operation = operation, rewriteTargetMessageId = rewriteTargetMessageId,
                    ))
                }
            }
        }
        runStore.observe(runId, preparationJob)
        if (!RootAccess.isGranted) {
            val leaseId = "prepare:$runId"
            val acquired = AgentExecutionService.acquire(appContext, leaseId) {
                scope.launch(Dispatchers.Main.immediate) {
                    if (runId in runStore.observedRunIds) stopRun(runId)
                }
            }
            if (!acquired) {
                preparationJob.cancel()
                applyRunResult(runId, AgentRuntimeWire.RunResult(
                    runId = runId,
                    ok = false,
                    content = "",
                    error = appContext.getString(R.string.capability_background_failed),
                ))
                return true // The user message and failure are retained for editing/retry.
            }
            preparationJob.invokeOnCompletion { AgentExecutionService.release(leaseId) }
        }
        preparationJob.start()
        return true
    }

    private fun List<PendingImageUi>.toHistoryImages(): List<AgentModelClient.ModelImage> =
        map { image ->
            AgentModelClient.ModelImage(
                reference = image.uri,
                mimeType = image.mimeType,
                bytes = 0,
                source = image.uri,
            )
        }

    private fun String.imageMimeType(): String =
        takeIf { startsWith("data:") }
            ?.substringAfter("data:")
            ?.substringBefore(';')
            ?.takeIf { it.startsWith("image/") }
            ?: "image/jpeg"

    private fun String.defaultConversationTitle(): String =
        lineSequence().firstOrNull().orEmpty().trim().take(MAX_TITLE_CHARS)

    private fun defaultConversationTitle(
        request: String,
        references: List<AgentFileReference>,
    ): String = AgentFileReferencePolicy
        .titleSource(request, references)
        .defaultConversationTitle()

    /** 自动标题重名时补序号；手动重命名仍保持用户输入的原文。 */
    private fun uniqueConversationTitle(candidate: String, conversationId: String, maxChars: Int = MAX_TITLE_CHARS): String {
        val base = candidate.trim().ifBlank { appContext.getString(R.string.conversation_unnamed) }
        val existing = conversationTitles
            .filterKeys { it != conversationId }
            .values
            .toSet()
        if (base !in existing) return base
        var index = 2
        while (true) {
            val suffix = " ($index)"
            val stem = base.take((maxChars - suffix.length).coerceAtLeast(1))
                .trimEnd { it.isWhitespace() || it.isHighSurrogate() }
            val next = stem + suffix
            if (next !in existing) return next
            index++
        }
    }

    private fun showCompactedRevisionNotice() {
        Toast.makeText(
            appContext,
            appContext.getString(R.string.state_ui_the_earlier_context_has_been_compressed_and_will_cf6c86),
            Toast.LENGTH_LONG,
        ).show()
    }

    fun attachImage(uri: String) {
        val ownerVersion = fileAttachmentOwnerVersion
        val subject = ConversationSubject.chat(selectedConversationId)
        scope.launch(Dispatchers.IO) {
            try {
                val image = AgentImageCodec.fromReference(
                    context = appContext,
                    value = uri,
                    source = "user_attach",
                )
                if (image == null) {
                    withContext(Dispatchers.Main) {
                        Toast.makeText(
                            appContext,
                            appContext.getString(R.string.state_ui_unable_to_read_this_image_please_try_again_or_us_d94978),
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                    return@launch
                }
                val preview = AgentImageCodec.previewFromReference(appContext, image) ?: image
                val pending = PendingImageUi(
                    id = "img-${UUID.randomUUID()}",
                    // 后续发送使用首次读取后的稳定引用，不再依赖 ROM Photo Picker URI 的授权生命周期。
                    uri = image.reference,
                    dataUrl = preview.reference,
                    mimeType = image.mimeType,
                )
                withContext(Dispatchers.Main) {
                    if (ownerVersion != fileAttachmentOwnerVersion) {
                        Toast.makeText(appContext, R.string.state_ui_conversation_switched_selected_path_not_added_5bf91e, Toast.LENGTH_SHORT).show()
                        return@withContext
                    }
                    updateCurrentConversation(homeState.copy(pendingImages = homeState.pendingImages + pending))
                }
            } finally {
                val selectedUri = Uri.parse(uri)
                if (selectedUri.scheme == ContentResolver.SCHEME_CONTENT) {
                    runCatching {
                        appContext.contentResolver.releasePersistableUriPermission(
                            selectedUri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION,
                        )
                    }
                }
            }
        }
    }

    fun removePendingImage(id: String) {
        updateCurrentConversation(homeState.copy(pendingImages = homeState.pendingImages.filterNot { it.id == id }))
    }

    fun attachFiles(uris: List<String>) {
        if (uris.isEmpty()) return
        resolveAndAttachFileReferences {
            val gateway = AgentFileReferenceGateway(appContext, AndroidAgentLogger)
            uris.map { uri ->
                gateway.resolveDocumentUri(
                    uri = Uri.parse(uri),
                    expectedKind = AgentFileReferenceKind.File,
                )
            }
        }
    }

    fun attachFolder(uri: String) {
        resolveAndAttachFileReferences {
            val gateway = AgentFileReferenceGateway(appContext, AndroidAgentLogger)
            listOf(
                gateway.resolveDocumentUri(
                    uri = Uri.parse(uri),
                    expectedKind = AgentFileReferenceKind.Directory,
                )
            )
        }
    }

    fun attachFilePath(path: String) {
        resolveAndAttachFileReferences {
            listOf(AgentFileReferenceGateway(AndroidAgentLogger).resolveAbsolutePath(path))
        }
    }

    fun removePendingFileReference(id: String) {
        updateCurrentConversation(
            homeState.copy(
                pendingFileReferences = homeState.pendingFileReferences.filterNot { it.id == id }
            )
        )
    }

    fun acceptSharedContent(request: IncomingShareRequest) {
        val currentDraft = ConversationDraftRepository.get(appContext)
            .activeDraft(ConversationSubject.chat(selectedConversationId))
        // Only an active, restored editor can supply the true local text. A share received from
        // settings or while loading opens a new conversation instead of replacing an unseen draft.
        val canReuseCurrentDraft = currentDraft != null && homeState.isConversationLoaded &&
            homeState.roleplay == null &&
            selectedConversationId?.isReadOnlyExternalArchiveConversation() != true &&
            homeState.messages.isEmpty() &&
            !homeState.hasEarlierMessages &&
            !homeState.isStreaming &&
            !homeState.isCompacting &&
            homeState.messageEdit == null &&
            homeState.input.isBlank() &&
            homeState.pendingImages.isEmpty() &&
            homeState.pendingFileReferences.isEmpty() &&
            homeState.queuedMessages.isEmpty()
        if (!canReuseCurrentDraft) {
            createConversation()
        }
        request.text?.takeIf(String::isNotBlank)?.let { sharedText ->
            val mergedInput = when {
                canReuseCurrentDraft && currentDraft.text.isNotBlank() ->
                    currentDraft.text.trimEnd() + "\n" + sharedText
                homeState.input.isBlank() -> sharedText
                else -> homeState.input.trimEnd() + "\n" + sharedText
            }
            updateCurrentConversation(
                homeState.copy(
                    input = mergedInput,
                    inputSyncVersion = homeState.inputSyncVersion + 1,
                    focusInputOnSync = false,
                ),
                updateTimestamp = false,
            )
        }
        if (request.uris.isEmpty()) return
        val ownerVersion = fileAttachmentOwnerVersion
        val subject = ConversationSubject.chat(selectedConversationId)
        scope.launch(Dispatchers.IO) {
            val gateway = AgentFileReferenceGateway(appContext, AndroidAgentLogger)
            val resolvedImages = mutableListOf<PendingImageUi>()
            val resolvedFileReferences = mutableListOf<AgentFileReference>()
            val failures = mutableListOf<AgentFileReferenceGateway.Error>()
            request.uris.forEach { rawUri ->
                val uri = Uri.parse(rawUri)
                if (isSharedImageCandidate(uri, request.mimeType, isSingleUri = request.uris.size == 1)) {
                    val image = AgentImageCodec.fromReference(
                        context = appContext,
                        value = rawUri,
                        source = "user_attach",
                    )
                    if (image != null) {
                        val preview = AgentImageCodec.previewFromReference(appContext, image) ?: image
                        resolvedImages += PendingImageUi(
                            id = "img-${UUID.randomUUID()}",
                            uri = image.reference,
                            dataUrl = preview.reference,
                            mimeType = image.mimeType,
                        )
                        return@forEach
                    }
                }
                when (val resolution = resolveSharedFileUri(gateway, uri)) {
                    is AgentFileReferenceGateway.Resolution.Success -> resolvedFileReferences += resolution.reference
                    is AgentFileReferenceGateway.Resolution.Failure -> failures += resolution.error
                }
            }
            withContext(Dispatchers.Main) {
                if (ownerVersion != fileAttachmentOwnerVersion) {
                    Toast.makeText(
                        appContext,
                        appContext.getString(R.string.state_ui_conversation_switched_selected_path_not_added_5bf91e),
                        Toast.LENGTH_SHORT,
                    ).show()
                    return@withContext
                }
                val existingPaths = homeState.pendingFileReferences
                    .mapTo(mutableSetOf()) { it.reference.absolutePath }
                val fileAdditions = resolvedFileReferences
                    .distinctBy { it.absolutePath }
                    .filter { existingPaths.add(it.absolutePath) }
                    .map { reference ->
                        PendingFileReferenceUi(
                            id = "file-${UUID.randomUUID()}",
                            reference = reference,
                        )
                    }
                if (resolvedImages.isNotEmpty() || fileAdditions.isNotEmpty()) {
                    updateCurrentConversation(
                        homeState.copy(
                            pendingImages = homeState.pendingImages + resolvedImages,
                            pendingFileReferences = homeState.pendingFileReferences + fileAdditions,
                        ),
                        updateTimestamp = false,
                    )
                }
                val addedCount = resolvedImages.size + fileAdditions.size
                val message = when {
                    failures.size == 1 && addedCount == 0 -> failures.single().userMessage
                    failures.isNotEmpty() -> appContext.resources.getQuantityString(
                        R.plurals.file_references_added_with_failures,
                        failures.size,
                        addedCount,
                        failures.size,
                    )
                    addedCount == 0 && resolvedFileReferences.isNotEmpty() ->
                        appContext.getString(R.string.state_ui_the_selected_path_has_been_added_42b432)
                    else -> null
                }
                if (message != null) {
                    Toast.makeText(appContext, message, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun isSharedImageCandidate(
        uri: Uri,
        intentMimeType: String?,
        isSingleUri: Boolean,
    ): Boolean {
        val resolverType = if (uri.scheme == ContentResolver.SCHEME_CONTENT) {
            runCatching { appContext.contentResolver.getType(uri) }.getOrNull()
        } else {
            null
        }
        if (resolverType != null && resolverType != "*/*" && resolverType != "application/octet-stream") {
            return resolverType.startsWith("image/", ignoreCase = true)
        }
        val path = uri.lastPathSegment ?: uri.path.orEmpty()
        val extension = path.substringAfterLast('.', "").lowercase()
        if (extension in SHARED_IMAGE_EXTENSIONS) return true
        return isSingleUri && intentMimeType?.startsWith("image/", ignoreCase = true) == true
    }

    private fun resolveSharedFileUri(
        gateway: AgentFileReferenceGateway,
        uri: Uri,
    ): AgentFileReferenceGateway.Resolution = when (uri.scheme) {
        ContentResolver.SCHEME_FILE -> gateway.resolveAbsolutePath(
            rawPath = uri.path.orEmpty(),
            expectedKind = AgentFileReferenceKind.File,
        )
        else -> gateway.resolveDocumentUri(
            uri = uri,
            expectedKind = AgentFileReferenceKind.File,
        )
    }

    private fun resolveAndAttachFileReferences(
        resolver: () -> List<AgentFileReferenceGateway.Resolution>,
    ) {
        val ownerVersion = fileAttachmentOwnerVersion
        val subject = ConversationSubject.chat(selectedConversationId)
        scope.launch(Dispatchers.IO) {
            ensureAttachmentDraftLoaded(subject)
            if (withContext(Dispatchers.Main.immediate) { !attachmentDraftCoordinator.isLoaded(subject) || ownerVersion != fileAttachmentOwnerVersion }) return@launch
            val resolutions = resolver()
            val references = resolutions.mapNotNull { resolution ->
                (resolution as? AgentFileReferenceGateway.Resolution.Success)?.reference
            }
            val failures = resolutions.mapNotNull { resolution ->
                (resolution as? AgentFileReferenceGateway.Resolution.Failure)?.error
            }
            withContext(Dispatchers.Main) {
                if (ownerVersion != fileAttachmentOwnerVersion) {
                    Toast.makeText(appContext, appContext.getString(R.string.state_ui_conversation_switched_selected_path_not_added_5bf91e), Toast.LENGTH_SHORT).show()
                    return@withContext
                }
                val existingPaths = homeState.pendingFileReferences
                    .mapTo(mutableSetOf()) { it.reference.absolutePath }
                val additions = references
                    .distinctBy { it.absolutePath }
                    .filter { existingPaths.add(it.absolutePath) }
                    .map { reference ->
                        PendingFileReferenceUi(
                            id = "file-${UUID.randomUUID()}",
                            reference = reference,
                        )
                    }
                if (additions.isNotEmpty()) {
                    updateCurrentConversation(
                        homeState.copy(
                            pendingFileReferences = homeState.pendingFileReferences + additions
                        )
                    )
                }
                val message = when {
                    failures.size == 1 && references.isEmpty() -> failures.single().userMessage
                    failures.isNotEmpty() -> appContext.resources.getQuantityString(
                        R.plurals.file_references_added_with_failures,
                        failures.size,
                        additions.size,
                        failures.size,
                    )
                    additions.isEmpty() -> appContext.getString(R.string.state_ui_the_selected_path_has_been_added_42b432)
                    else -> null
                }
                if (message != null) {
                    Toast.makeText(appContext, message, Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private val AgentFileReferenceGateway.Error.userMessage: String
        get() = when (this) {
            AgentFileReferenceGateway.Error.UnsupportedDocumentProvider ->
                appContext.getString(R.string.capability_import_denied)
            AgentFileReferenceGateway.Error.InvalidPath -> appContext.getString(R.string.state_ui_please_enter_a_valid_absolute_path_6afeb4)
            AgentFileReferenceGateway.Error.PathNotFound -> appContext.getString(R.string.state_ui_the_path_does_not_exist_or_is_no_longer_accessib_a9776e)
            AgentFileReferenceGateway.Error.UnsupportedFileType -> appContext.getString(R.string.state_ui_only_supports_normal_files_and_folders_4adea0)
            AgentFileReferenceGateway.Error.TypeMismatch -> appContext.getString(R.string.state_ui_the_selected_project_type_does_not_match_3a5c49)
            AgentFileReferenceGateway.Error.RootUnavailable -> appContext.getString(R.string.state_ui_root_is_not_available_and_the_path_cannot_be_ver_fc4c81)
            AgentFileReferenceGateway.Error.AccessDenied -> appContext.getString(R.string.capability_import_denied)
            AgentFileReferenceGateway.Error.ImportFailed -> appContext.getString(R.string.capability_import_failed)
            AgentFileReferenceGateway.Error.ImportTooLarge -> appContext.getString(R.string.capability_import_too_large)
            AgentFileReferenceGateway.Error.ValidationTimedOut -> appContext.getString(R.string.state_ui_path_verification_timed_out_please_try_again_703687)
        }

    fun stopCurrentRun() {
        val runId = runStore.activeRunId(selectedConversationId) ?: return
        stopRun(runId)
    }

    private fun stopRun(runId: String) {
        conversationIdForRun(runId)?.let { id ->
            conversationsById[id]?.let { state ->
                val cleared = AgentMessageQueueReducer.clearInterruptFlags(state)
                if (cleared !== state) {
                    updateConversation(id, cleared, updateTimestamp = false)
                }
            }
        }
        requestCancelRun(runId, byUser = true)
    }

    private fun submitChatSupplement(conversationId: String?, item: QueuedMessageUi) {
        val id = conversationId ?: return
        val runId = runStore.activeRunId(id) ?: return
        if (!AgentMessageQueueReducer.canSupplement(item) || runId in pendingChatSupplements ||
            runId in unconfirmedChatSupplements || runStore.isStopRequested(runId)) return
        // Settlement waits for the admission decision before advancing the queue.
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val outcome = withContext(Dispatchers.IO) {
                    AgentRuntimeClient(appContext, AndroidAgentLogger).supplement(runId, item.content, item.id)
                }
                when (outcome) {
                    AgentRuntimeClient.SupplementOutcome.ACCEPTED -> removeAcceptedSupplement(id, item.id)
                    AgentRuntimeClient.SupplementOutcome.NOT_ACCEPTING -> Unit
                    // IPC can time out after delivery. Preserve the draft without auto-sending it twice.
                    AgentRuntimeClient.SupplementOutcome.UNAVAILABLE -> unconfirmedChatSupplements[runId] = item.id
                }
            } finally {
                pendingChatSupplements.remove(runId)
            }
        }
        pendingChatSupplements[runId] = PendingChatSupplement(item.id, job)
        job.start()
    }

    private fun removeAcceptedSupplement(conversationId: String, queueId: String) {
        val state = conversationsById[conversationId] ?: return
        val next = AgentMessageQueueReducer.remove(state, queueId)
        if (next !== state) updateConversation(conversationId, next, updateTimestamp = false)
    }

    private fun requestCancelRun(runId: String, byUser: Boolean = false) {
        if (!runStore.requestStop(runId, byUser)) return
        scope.launch(Dispatchers.IO) {
            AgentRuntimeClient(appContext, AndroidAgentLogger).cancelRun(runId)
        }
    }

    private fun isReplyRewrite(runId: String): Boolean =
        conversationsById[conversationIdForRun(runId)]?.roleplayMessages?.pendingRewrites?.containsKey(runId) == true

    private fun restoreRunEvents(runId: String, events: List<AgentEvent>) {
        if (isReplyRewrite(runId)) return
        // 恢复是完整快照：先清除同一 run 的旧投影，再一次发布，避免历史增量重复追加
        // 或中途的 Running 状态使已结束的思考重新展开、播放动画。
        Snapshot.withMutableSnapshot {
            flushPendingRunDelta(runId)
            val projection = runMessageProjector.replay(runId, events, conversationStateForRun(runId).messages)
            updateMessages(runId, updateTimestamp = projection.updateTimestamp) { projection.messages }
            events.filterIsInstance<AgentEvent.GuiControlChanged>().lastOrNull()?.let {
                runStore.updateGuiStatus(runId, it.status)
            }
            if (runStore.isStopRequested(runId) && events.any { it is AgentEvent.RunStarted }) {
                scope.launch(Dispatchers.IO) { AgentRuntimeClient(appContext, AndroidAgentLogger).cancelRun(runId) }
            }
            refreshConversationSummaries()
        }
    }

    private fun enqueueRunEvent(runId: String, event: AgentEvent) {
        runStore.enqueue(runId, event)
    }

    private fun flushPendingRunDelta(runId: String) {
        runStore.flush(runId)
    }

    private fun applyRunEvent(
        runId: String,
        event: AgentEvent,
        persistSupplement: Boolean = true,
    ) {
        if (isReplyRewrite(runId)) {
            if (event is AgentEvent.RunStarted && runStore.isStopRequested(runId)) scope.launch(Dispatchers.IO) {
                AgentRuntimeClient(appContext, AndroidAgentLogger).cancelRun(runId)
            }
            return
        }
        when (event) {
            is AgentEvent.GuiControlChanged -> {
                runStore.updateGuiStatus(runId, event.status)
                refreshConversationSummaries()
            }
            is AgentEvent.UserSupplementReceived -> {
                val conversationId = conversationIdForRun(runId)
                if (conversationId != null && event.queueId != null) {
                    removeAcceptedSupplement(conversationId, event.queueId)
                }
                insertSupplementMessage(runId, event.index, event.text, persist = persistSupplement)
            }
            is AgentEvent.RunStarted -> if (runStore.isStopRequested(runId)) scope.launch(Dispatchers.IO) {
                AgentRuntimeClient(appContext, AndroidAgentLogger).cancelRun(runId)
            }
            // 流式增量与 Subagent 过程快照只刷新消息，不推进会话时间戳，也不重算侧栏摘要；其余可见变化两者都更新。
            is AgentEvent.AssistantBlockDelta,
            is AgentEvent.SubagentProgress,
            -> updateMessages(runId, updateTimestamp = false) { messages ->
                runMessageProjector.applyEvent(runId, event, messages)
            }
            else -> updateRunTrace(runId) { messages -> runMessageProjector.applyEvent(runId, event, messages) }
        }
    }

    private data class ChatTitleInput(val expected: String, val prompt: String, val config: AgentModelClient.ModelConfig?)

    private fun invalidateAutoTitle(conversationId: String) {
        autoTitleFallbacks.remove(conversationId)
        autoTitleJobs.remove(conversationId)?.cancel()
    }

    private fun scheduleAutoTitle(conversationId: String, input: ChatTitleInput, reply: String) {
        if (autoTitleFallbacks[conversationId] != input.expected || conversationTitles[conversationId] != input.expected) return
        autoTitleFallbacks.remove(conversationId) // One attempt, even if the model gives no valid title.
        val config = input.config ?: return
        if (input.prompt.isBlank()) return
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val generated = autoTitleGenerator.generate(config, input.prompt, reply) ?: return@launch
                if (conversationId !in conversationsById || conversationId in pendingConversationDeletes ||
                    io.github.mangi.nexo.data.repository.NexoBackupOperations.dataOperationActive ||
                    conversationTitles[conversationId] != input.expected
                ) return@launch
                val title = uniqueConversationTitle(generated, conversationId, AutomaticTitleGenerator.MAX_TITLE_CHARS)
                if (title == input.expected) return@launch
                conversationTitles = conversationTitles + (conversationId to title)
                refreshConversationSummaries()
                if (!persistConversations().await() && conversationTitles[conversationId] == title) {
                    conversationTitles = conversationTitles + (conversationId to input.expected)
                    refreshConversationSummaries()
                    persistConversations()
                }
            } finally {
                if (autoTitleJobs[conversationId] === coroutineContext[Job]) autoTitleJobs.remove(conversationId)
            }
        }
        autoTitleJobs[conversationId] = job
        job.start()
    }

    private fun applyRunResult(
        runId: String,
        result: AgentRuntimeWire.RunResult,
        acknowledgeRuntimeResult: Boolean = false,
        autoTitle: ChatTitleInput? = null,
    ) {
        flushPendingRunDelta(runId)
        val completedConversationId = conversationIdForRun(runId) ?: return
        if (!runStore.beginSettlement(runId)) return
        val explicitlyStoppedByUser = runStore.wasStoppedByUser(runId)
        val rewriting = result.operation == AgentRuntimeWire.OP_REWRITE_REPLY || isReplyRewrite(runId)
        if (rewriting) {
            val conversationId = conversationIdForRun(runId)
            val existing = conversationsById[conversationId]
            if (conversationId != null && existing != null && result.contextSnapshotRef.isBlank()) {
                updateConversation(conversationId, RoleplayConversationReducer.applyRewrite(existing, runId, result).copy(isStreaming = true))
            }
            runMessageProjector.clearRun(runId)
            refreshConversationSummaries()
            persistRunResult(runId, completedConversationId, result, acknowledgeRuntimeResult,
                explicitlyStoppedByUser, resumeQueue = false)
            return
        }
        updateRunTrace(runId) { messages ->
            runMessageProjector.finishContextCompaction(runId,
                runMessageProjector.finalizeRun(runId, messages),
                if (result.ok) "上下文压缩完成" else result.error ?: "上下文压缩已停止")
        }
        if (result.contextSnapshotRef.isBlank()) {
            applyConversationHistoryResult(runId, result.transcript, result.contextSnapshot, !result.ok || result.contextSnapshot != null)
        }
        when {
            result.operation == AgentRuntimeWire.OP_COMPACT ||
                conversationsById[conversationIdForRun(runId)]?.isCompacting == true -> updateMessages(runId) { messages ->
                    AgentRunMessageProjector.mergeCompactionResultNotice(
                        runId = runId,
                        messages = messages,
                        ok = result.ok,
                        detail = if (result.ok) "上下文压缩完成" else result.error ?: "上下文压缩失败",
                    )
                }
            else -> {
                val userContent = AgentPendingResultRecovery.resultDisplayContent(result)
                val notice = when {
                    result.ok && userContent.isNotBlank() -> null
                    result.ok -> SystemNoticeCode.EmptyResult
                    result.error == LEGACY_STOPPED_ERROR || result.error == SYNTHETIC_STATUS_STOPPED ->
                        SystemNoticeCode.Stopped
                    else -> SystemNoticeCode.RuntimeFailed
                }
                updateMessages(runId) { messages ->
                    AgentRunMessageProjector.applyDirectMediaArtifacts(runId, result,
                        AgentRunMessageProjector.applyResult(
                            runId, messages, userContent, notice,
                            detail = result.error.takeIf { notice == SystemNoticeCode.RuntimeFailed },
                        ))
                }
            }
        }
        conversationIdForRun(runId)?.let { id -> conversationsById[id]?.let {
            updateConversation(id, RoleplayConversationReducer.linkRun(it, runId))
        } }
        runMessageProjector.clearRun(runId)
        refreshConversationSummaries()
        persistRunResult(runId, completedConversationId, result, acknowledgeRuntimeResult,
            explicitlyStoppedByUser, resumeQueue = true, autoTitle = autoTitle)
    }

    private fun persistRunResult(
        runId: String,
        conversationId: String,
        result: AgentRuntimeWire.RunResult,
        acknowledgeRuntimeResult: Boolean,
        explicitlyStoppedByUser: Boolean,
        resumeQueue: Boolean,
        autoTitle: ChatTitleInput? = null,
    ) {
        var acknowledged = !acknowledgeRuntimeResult
        val saved = persistConversations(
            onSaved = if (acknowledgeRuntimeResult && result.contextSnapshotRef.isBlank()) {
                {
                    acknowledged = AgentRuntimeClient(appContext, AndroidAgentLogger).ackResult(runId)
                }
            } else {
                null
            }
        )
        scope.launch {
            val resultSaved = saved.await() && result.contextSnapshotRef.isBlank()
            pendingChatSupplements[runId]?.job?.join()
            val unconfirmedQueueId = unconfirmedChatSupplements.remove(runId)
            val stoppedDuringSettlement = runStore.wasStoppedByUser(runId)
            setConversationStreaming(runId, false)
            runStore.remove(runId)
            refreshConversationSummaries()
            if (conversationId in pendingConversationDeletes) {
                if (resultSaved && acknowledged) {
                    deleteSettledConversation(conversationId)
                } else {
                    abortPendingConversationDelete(conversationId)
                }
                return@launch
            }
            if (!resultSaved || !resumeQueue || conversationId in pendingGoalEdits ||
                runStore.activeRunId(conversationId) != null) return@launch
            if (autoTitle != null && result.operation == AgentRuntimeWire.OP_CHAT && result.ok && result.pause == null &&
                result.content.isNotBlank() && !explicitlyStoppedByUser && !stoppedDuringSettlement
            ) {
                scheduleAutoTitle(conversationId, autoTitle, result.content)
            }
            val finishedState = conversationsById[conversationId]
            if (finishedState != null && finishedState.queuedMessages.isNotEmpty()) {
                if (finishedState.queuedMessages.any { it.id == unconfirmedQueueId }) return@launch
                val stoppedByUser = explicitlyStoppedByUser || stoppedDuringSettlement ||
                    (!result.ok && (result.error == LEGACY_STOPPED_ERROR || result.error == SYNTHETIC_STATUS_STOPPED))
                val (afterPopState, nextQueued) = AgentMessageQueueReducer.pollNextToSendAfterRun(
                    state = finishedState,
                    stoppedByUser = stoppedByUser,
                )
                updateConversation(conversationId, afterPopState, updateTimestamp = false)
                if (nextQueued != null) {
                    dispatchQueuedMessage(conversationId, nextQueued)
                }
            }
        }
    }

    private fun updateRunTrace(
        runId: String,
        transform: (List<AgentChatMessageUi>) -> List<AgentChatMessageUi>,
    ) {
        if (updateMessages(runId, transform = transform)) refreshConversationSummaries()
    }

    private fun insertSupplementMessage(
        runId: String,
        index: Int,
        text: String,
        persist: Boolean = true,
    ) {
        updateMessages(runId) { messages ->
            AgentPendingResultRecovery.mergeSupplements(
                runId = runId,
                supplements = listOf(
                    AgentUiHandoffPayload.Supplement(
                        index = index,
                        text = text,
                        createdAt = System.currentTimeMillis(),
                    )
                ),
                messages = messages,
            )
        }
        refreshConversationSummaries()
        if (persist) persistConversations()
    }

    private fun updateMessages(
        runId: String,
        updateTimestamp: Boolean = true,
        transform: (List<AgentChatMessageUi>) -> List<AgentChatMessageUi>,
    ): Boolean {
        val conversationId = conversationIdForRun(runId) ?: return false
        val state = conversationsById[conversationId] ?: return false
        val messages = transform(state.messages)
        // 投影对无可见变化的事件返回原列表；此时不推进会话时间戳，避免请求开始、轮次开始等事件改变排序。
        if (messages === state.messages) return false
        updateConversation(
            conversationId = conversationId,
            state = state.copy(messages = messages),
            updateTimestamp = updateTimestamp,
        )
        return true
    }

    private fun applyConversationHistoryResult(
        runId: String,
        additions: List<AgentModelClient.ConversationMessage>,
        snapshot: AgentContextSnapshot? = null,
        retainPendingSupplements: Boolean = snapshot != null,
    ) {
        val conversationId = conversationIdForRun(runId) ?: return
        val state = conversationsById[conversationId] ?: return
        val outcome = AgentRuntimeHistoryReducer.apply(state, runId, additions, snapshot, retainPendingSupplements)
        if (!outcome.alreadyApplied) updateConversation(conversationId, outcome.state)
    }

    private fun updateCurrentConversation(
        state: AgentChatHomeUiState,
        updateTimestamp: Boolean = true,
    ) {
        val conversationId = selectedConversationId
        if (conversationId == null) {
            attachmentDraftCoordinator.saveChanges(ConversationSubject.chat(null), homeState, state)
            homeState = state
        } else {
            updateConversation(conversationId, state, updateTimestamp = updateTimestamp)
        }
    }

    private fun moveCurrentDraftToNewConversation() {
        val draft = homeState
        selectedConversationId = null
        homeState = emptyChatState(defaultThinkingEnabled).copy(
            input = draft.input,
            thinkingEnabled = draft.reasoningEffort.enablesReasoning,
            reasoningEffort = draft.reasoningEffort,
            availableReasoningEfforts = currentReasoningCapabilities?.selectableEfforts.orEmpty(),
            pendingImages = draft.pendingImages,
            pendingFileReferences = draft.pendingFileReferences,
            modelId = draft.modelId,
        )
        conversationPaneState = conversationPaneState.copy(selectedConversationId = null)
    }

    private fun updateConversation(
        conversationId: String,
        state: AgentChatHomeUiState,
        updateTimestamp: Boolean = true,
    ) {
        val before = conversationsById[conversationId]
        val isNewConversation = before == null
        val last = state.messages.lastOrNull()
        val hasNewUserMessage = before != null && before.isConversationLoaded &&
            last is UserMessageUi && last.id != before.messages.lastOrNull()?.id
        if (isNewConversation || hasNewUserMessage || (before.isStreaming == true && !state.isStreaming)) {
            val now = System.currentTimeMillis()
            conversationMessageActivity = conversationMessageActivity.putting(conversationId, now)
            scope.launch(Dispatchers.IO) {
                try {
                    ConversationExtensionRepository.recordMessageActivity(appContext, conversationId, now)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    AndroidAgentLogger.warn("Message activity persistence failed: type=${failure.safeLogType()}")
                }
            }
        }
        attachmentDraftCoordinator.saveChanges(ConversationSubject.chat(conversationId), before ?: emptyChatState(defaultThinkingEnabled), state)
        conversationsById = conversationsById.putting(conversationId, state)
        if (isNewConversation) ensureConversationExtension(conversationId)
        if (updateTimestamp) {
            conversationUpdatedAt = conversationUpdatedAt.putting(conversationId, System.currentTimeMillis())
        }
        if (conversationId == selectedConversationId) {
            homeState = state
        }
    }

    private fun setConversationStreaming(runId: String, isStreaming: Boolean) {
        val conversationId = conversationIdForRun(runId) ?: return
        val state = conversationsById[conversationId] ?: return
        updateConversation(conversationId, state.copy(isStreaming = isStreaming, isCompacting = state.isCompacting && isStreaming))
    }

    private fun conversationIdForRun(runId: String): String? = runStore.conversationId(runId)

    private fun conversationStateForRun(runId: String): AgentChatHomeUiState {
        val conversationId = conversationIdForRun(runId) ?: return emptyChatState(defaultThinkingEnabled)
        return conversationsById[conversationId] ?: emptyChatState(defaultThinkingEnabled)
    }

    private fun refreshConversationSummaries() {
        val summaries = summaryProjector.project(
            conversationsById, conversationTitles, conversationUpdatedAt, conversationPinnedIds,
            conversationMessageActivity, conversationExtensions, conversationBranches, runStore, ::noticeText,
        )
        activeSummaries = summaries.filterNot(ConversationSummaryUi::isArchived)
        archivedSummaries = summaries.filter(ConversationSummaryUi::isArchived)
            .sortedByDescending(ConversationSummaryUi::updatedAtMillis)
        publishConversationSearch()
        searchConversationContent()
    }

    private fun publishConversationSearch() {
        val query = conversationPaneState.searchQuery.trim()
        fun filter(rows: List<ConversationSummaryUi>): List<ConversationSummaryUi> = if (query.isEmpty()) rows else rows.filter {
            it.title.contains(query, ignoreCase = true) || it.preview.contains(query, ignoreCase = true) ||
                query == searchKey && (it.id in persistedSearchMatches || it.id in localSearchMatches)
        }
        conversationPaneState = conversationPaneState.copy(
            selectedConversationId = selectedConversationId,
            conversations = filter(activeSummaries),
            unfilteredConversations = activeSummaries,
            archivedConversations = filter(archivedSummaries),
            folders = sidebarFolders,
        )
    }

    private fun searchConversationContent() {
        val query = conversationPaneState.searchQuery.trim()
        if (query.isEmpty() || query != searchKey) return
        val snapshot = conversationsById
        if (lastSearchSnapshot === snapshot) return
        lastSearchSnapshot = snapshot
        localSearchJob?.cancel()
        localSearchJob = scope.launch {
            delay(120)
            val notices = SystemNoticeCode.entries.associateWith(::noticeText)
            val matches = withContext(Dispatchers.Default) {
                val searchContext = coroutineContext
                buildSet {
                    snapshot.forEach { (id, state) ->
                        searchContext.ensureActive()
                        if (state.contentMatches(query, notices::getValue, searchContext::ensureActive)) add(id)
                    }
                }
            }
            if (lastSearchSnapshot === snapshot && searchKey == query && conversationPaneState.searchQuery.trim() == query) {
                localSearchMatches = matches
                publishConversationSearch()
            }
        }
    }

    private fun resetConversationSearch(query: String = "") {
        conversationSearchJob?.cancel()
        localSearchJob?.cancel()
        lastSearchSnapshot = null
        searchKey = query
        persistedSearchMatches = emptySet()
        localSearchMatches = emptySet()
    }

    private fun persistConversations(onSaved: (() -> Unit)? = null): Deferred<Boolean> {
        val selected = selectedConversationId
        val conversations = conversationsById
        val titles = conversationTitles
        val timestamps = conversationUpdatedAt
        val pinned = conversationPinnedIds
        val drafts = pendingBranchDrafts.values.toList()
        val snapshot = AgentConversationStore.Snapshot(selected, conversations, titles, timestamps, pinned, branchDrafts = drafts)
        return saveQueue.enqueue(snapshot, onSaved) { loaded ->
            drafts.forEach { draft ->
                if (pendingBranchDrafts[draft.node.conversationId] == draft) pendingBranchDrafts = pendingBranchDrafts - draft.node.conversationId
            }
            releaseInactiveConversations(loaded)
        }
    }

    private companion object {
        const val MAX_TITLE_CHARS = 24
        const val LEGACY_STOPPED_ERROR = "已停止"
        const val SYNTHETIC_STATUS_STOPPED = "nexo_status:stopped"
        private val SHARED_IMAGE_EXTENSIONS = setOf(
            "jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif",
        )

        fun emptyChatState(thinkingEnabled: Boolean): AgentChatHomeUiState =
            AgentChatHomeUiState(
                messages = emptyList(),
                history = emptyList(),
                journal = emptyList(),
                input = "",
                isStreaming = false,
                thinkingEnabled = thinkingEnabled,
            )

        fun newConversationId(): String = "conv-${UUID.randomUUID()}"
    }
}

internal data class MessageRevisionImpact(
    val laterTurnCount: Int,
)

private fun AgentChatHomeUiState.canReplaceMessageWindowOf(saved: AgentChatHomeUiState): Boolean =
    isConversationLoaded && !isStreaming && messageEdit == null &&
        messages === saved.messages && messageStartIndex == saved.messageStartIndex &&
        history === saved.history && journal === saved.journal && roleplayMessages == saved.roleplayMessages

private fun String.isReadOnlyExternalArchiveConversation(): Boolean =
    startsWith(AgentConversationIdentity.EXTERNAL_ARCHIVE_PREFIX)

private fun agentBooleanForUi(key: String): Boolean {
    return Prefs.isEnabled(key)
}
