package io.github.mangi.nexo.ui.components

import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import io.github.mangi.nexo.ui.layout.horizontalCutoutPadding

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.ui.unit.sp
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.RocketLaunch
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.mangi.nexo.R
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import io.github.mangi.nexo.agent.runtime.RuntimeDirectMediaActions.Action
import io.github.mangi.nexo.data.model.ReasoningEffort
import io.github.mangi.nexo.ui.app.LocalBlurEnabled
import io.github.mangi.nexo.ui.app.LocalNexoDesignTokens
import io.github.mangi.nexo.ui.markdown.StreamingMarkdownStateCache
import io.github.mangi.nexo.ui.model.ConversationHistoryLoadState
import io.github.mangi.nexo.ui.model.AgentChatMessageUi
import io.github.mangi.nexo.ui.model.AgentContextUsageUi
import io.github.mangi.nexo.ui.model.AgentMessageUi
import io.github.mangi.nexo.ui.model.AgentModelPickerUiState
import io.github.mangi.nexo.ui.model.MessageEditUiState
import io.github.mangi.nexo.ui.model.PendingFileReferenceUi
import io.github.mangi.nexo.ui.model.PendingImageUi
import io.github.mangi.nexo.ui.model.QueuedMessageUi
import io.github.mangi.nexo.ui.model.TailOverlayList
import io.github.mangi.nexo.ui.model.ThinkingMessageUi
import io.github.mangi.nexo.ui.model.ToolActivityMessageUi
import io.github.mangi.nexo.ui.model.ToolActivityStatusUi
import io.github.mangi.nexo.ui.model.ToolSummaryMessageUi
import io.github.mangi.nexo.ui.model.UserMessageUi
import io.github.zhh_lgtm.nexo.application.api.WorkflowMode
import io.github.zhh_lgtm.nexo.application.api.WorkflowSnapshot
import io.github.mangi.nexo.ui.model.latestContextUsage
import io.github.mangi.nexo.ui.voice.SpeechAutoReadAloud
import io.github.mangi.nexo.ui.voice.SpeechPlaybackHost
import kotlin.math.exp
import kotlin.math.min
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.Icon
import io.github.mangi.nexo.ui.components.NexoIconButton as IconButton
import top.yukonga.miuix.kmp.basic.IconButtonDefaults
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.BlendColorEntry
import top.yukonga.miuix.kmp.blur.BlurDefaults
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.blur.textureBlur
import top.yukonga.miuix.kmp.squircle.squircleBorder
import top.yukonga.miuix.kmp.squircle.squircleSurface
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

/**
 * 聊天主体：消息流 + 底部输入框。
 *
 * AI 对话使用正向时间线：第一条消息从对话区顶部开始，后续回复顺序向下追加。
 * 空 assistant 占位不参与布局，避免刚发送时出现一个无内容消息节点。
 */
@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun AgentChatBody(
    messages: List<AgentChatMessageUi>,
    modelPickerState: AgentModelPickerUiState,
    isCompacting: Boolean,
    input: String,
    isStreaming: Boolean,
    reasoningEffort: ReasoningEffort,
    workflowMode: WorkflowMode = WorkflowMode.CHAT,
    selectedSkillIds: List<String> = emptyList(),
    availableSkills: List<io.github.mangi.nexo.ui.model.SkillChoiceUi> = emptyList(),
    onSelectedSkillIdsChange: (List<String>) -> Unit = {},
    skillChoicesLoading: Boolean = false,
    skillChoicesLoadFailed: Boolean = false,
    onRetrySkillChoices: () -> Unit = {},
    workflowSnapshot: WorkflowSnapshot? = null,
    availableReasoningEfforts: List<ReasoningEffort>,
    pendingImages: List<PendingImageUi>,
    pendingFileReferences: List<PendingFileReferenceUi>,
    queuedMessages: List<QueuedMessageUi> = emptyList(),
    inputSyncVersion: Int = 0,
    onInputSyncApplied: (Int, String) -> Unit = { _, _ -> },
    focusInputOnSync: Boolean = true,
    messageEdit: MessageEditUiState?,
    onReasoningEffortChange: (ReasoningEffort) -> Unit,
    onWorkflowModeChange: (WorkflowMode) -> Unit = {},
    onCompactContext: () -> Unit,
    onConfigureContextBudget: () -> Unit = {},
    canCompactContext: Boolean,
    onModelSelected: (String) -> Unit,
    onDirectMedia: ((String, Action) -> Boolean)? = null,
    onSubmit: (String) -> Boolean,
    onInterruptAndSubmit: (String) -> Boolean = onSubmit,
    onSteerQueuedMessage: (String) -> Unit = {},
    onRecallQueuedMessage: (String, String) -> Unit = { _, _ -> },
    onRemoveQueuedMessage: (String) -> Unit = {},
    onStop: () -> Unit,
    onAttachImage: (String) -> Unit,
    onRemoveImage: (String) -> Unit,
    onAttachFiles: (List<String>) -> Unit,
    onAttachFolder: (String) -> Unit,
    onAttachFilePath: (String) -> Unit,
    onRemoveFileReference: (String) -> Unit,
    onEditMessage: (String) -> Unit,
    onCancelMessageEdit: () -> Unit,
    onDeleteMessage: (String) -> Unit,
    onRegenerateMessage: (String) -> Unit,
    onForkMessage: ((String) -> Unit)? = null,
    onCreateTaskFromMessage: ((String) -> Unit)? = null,
    onSelectReplyCandidate: (String, Int) -> Unit,
    onSuggestionClick: (String) -> Unit,
    onRunTraceClick: () -> Unit,
    onOpenPermissions: (() -> Unit)? = null,
    onOpenBrowser: () -> Unit,
    onNewConversation: () -> Unit,
    onOpenNotepad: (() -> Unit)? = null,
    onOpenMcp: (() -> Unit)? = null,
    onOpenTools: (() -> Unit)? = null,
    onOpenSettings: (() -> Unit)? = null,
    hasEarlierMessages: Boolean = false,
    messageStartIndex: Int = 0,
    historyLoadState: ConversationHistoryLoadState = ConversationHistoryLoadState.Idle,
    onLoadEarlierMessages: () -> Unit = {},
    onHistoryViewportChanged: (Boolean) -> Unit = {},
    isDrawerOpen: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val scrollState = rememberLazyListState(initialFirstVisibleItemIndex = messages.size + if (hasEarlierMessages) 1 else 0)
    ObserveStartupScrollActivity(scrollState)
    val keyboard = LocalSoftwareKeyboardController.current
    // Browser frames carry image/viewport state, which must not invalidate the whole chat.
    val browserSession = LocalAgentBrowserSession.current
    val browserMessageKey = remember(browserSession) {
        browserSession?.snapshots?.map { snapshot ->
            if (!snapshot.available) null
            else snapshot.lastAgentRunId?.let { run -> snapshot.lastAgentToolCallId?.let { run to it } }
        }?.distinctUntilChanged()
    }?.collectAsState(initial = null)?.value
    val overlay = messages as? TailOverlayList
    val streamedTail = overlay?.tail
    val stablePrefix = overlay?.prefix?.takeIf { streamedTail is AgentMessageUi || streamedTail is ThinkingMessageUi }
    val selectedModel = modelPickerState.selectedModel
    val tailTokens = (streamedTail as? AgentMessageUi)?.usage?.contextTokens
    val usageMessages = stablePrefix ?: messages
    val prefixUsage = remember(usageMessages, selectedModel) { latestContextUsage(usageMessages, selectedModel) }
    val contextUsage = if (tailTokens == null) prefixUsage else AgentContextUsageUi(tailTokens, selectedModel?.contextWindow)

    val editTarget = messageEdit?.takeUnless { it.preserveFollowingMessages }?.targetMessageId
    val visibleMessages = if (stablePrefix != null && streamedTail != null && editTarget == null) {
        val prefix = remember(stablePrefix) { visibleChatMessages(stablePrefix, null) }
        remember(prefix, streamedTail) {
            if (streamedTail.isVisibleChatMessage()) TailOverlayList(prefix, streamedTail) else prefix
        }
    } else remember(messages, editTarget) { visibleChatMessages(messages, editTarget) }
    // Neither a streamed answer nor a reasoning block can introduce a browser tool message.
    val browserMessages = (visibleMessages as? TailOverlayList)?.prefix ?: visibleMessages
    val currentBrowserMessageId = remember(browserMessages, browserMessageKey) {
        browserMessageKey?.let { (runId, toolCallId) ->
            browserMessages.lastOrNull { message ->
                message is ToolActivityMessageUi && message.toolName == "browser_use" &&
                    message.id.startsWith("$runId-tool-") && message.id.endsWith("-$toolCallId")
            }?.id
        }
    }
    var sentFromKeyboard by remember { mutableStateOf(false) }
    var keepBottomAnchored by rememberSaveable { mutableStateOf(true) }

    LaunchedEffect(isStreaming) {
        if (isStreaming && sentFromKeyboard) {
            keyboard?.hide()
            sentFromKeyboard = false
        }
    }

    LaunchedEffect(isDrawerOpen) {
        if (isDrawerOpen) {
            keyboard?.hide()
        }
    }

    SpeechPlaybackHost {
        SpeechAutoReadAloud(messages = messages, isStreaming = isStreaming)
        Box(modifier = modifier.fillMaxSize()) {
            AgentChatScaffold(
            visibleMessages = visibleMessages,
            hasMessages = visibleMessages.isNotEmpty() || hasEarlierMessages,
            scrollState = scrollState,
            input = input,
            modelPickerState = modelPickerState,
            isCompacting = isCompacting,
            contextUsage = contextUsage,
            isStreaming = isStreaming,
            reasoningEffort = reasoningEffort,
            workflowMode = workflowMode,
            selectedSkillIds = selectedSkillIds,
            availableSkills = availableSkills,
            onSelectedSkillIdsChange = onSelectedSkillIdsChange,
            skillChoicesLoading = skillChoicesLoading,
            skillChoicesLoadFailed = skillChoicesLoadFailed,
            onRetrySkillChoices = onRetrySkillChoices,
            workflowSnapshot = workflowSnapshot,
            availableReasoningEfforts = availableReasoningEfforts,
            pendingImages = pendingImages,
            pendingFileReferences = pendingFileReferences,
            queuedMessages = queuedMessages,
            inputSyncVersion = inputSyncVersion,
            onInputSyncApplied = onInputSyncApplied,
            focusInputOnSync = focusInputOnSync,
            messageEdit = messageEdit,
            keepBottomAnchored = keepBottomAnchored,
            onBottomAnchorChanged = { keepBottomAnchored = it },
            onSubmit = { text ->
                // 发送即重新锚定底部：用户从历史上方直接发送时，同帧内 isStreaming 与
                // 新消息一起到位，立即回到底部并恢复后续的流式平滑跟底。
                onSubmit(text).also { accepted ->
                    if (accepted) { sentFromKeyboard = true; keepBottomAnchored = true }
                }
            },
            onInterruptAndSubmit = { text ->
                onInterruptAndSubmit(text).also { accepted ->
                    if (accepted) { sentFromKeyboard = true; keepBottomAnchored = true }
                }
            },
            onSteerQueuedMessage = { id ->
                keepBottomAnchored = true
                onSteerQueuedMessage(id)
            },
            onRecallQueuedMessage = onRecallQueuedMessage,
            onRemoveQueuedMessage = onRemoveQueuedMessage,
            onReasoningEffortChange = onReasoningEffortChange,
            onWorkflowModeChange = onWorkflowModeChange,
            onCompactContext = onCompactContext,
            onConfigureContextBudget = onConfigureContextBudget,
            canCompactContext = canCompactContext,
            onModelSelected = onModelSelected,
            onDirectMedia = onDirectMedia,
            onStop = onStop,
            onAttachImage = onAttachImage,
            onRemoveImage = onRemoveImage,
            onAttachFiles = onAttachFiles,
            onAttachFolder = onAttachFolder,
            onAttachFilePath = onAttachFilePath,
            onRemoveFileReference = onRemoveFileReference,
            onEditMessage = onEditMessage,
            onCancelMessageEdit = onCancelMessageEdit,
            onDeleteMessage = onDeleteMessage,
            onRegenerateMessage = onRegenerateMessage,
            onForkMessage = onForkMessage,
            onCreateTaskFromMessage = onCreateTaskFromMessage,
            onSelectReplyCandidate = onSelectReplyCandidate,
            onSuggestionClick = onSuggestionClick,
            onRunTraceClick = onRunTraceClick,
            onOpenPermissions = onOpenPermissions,
            onOpenBrowser = onOpenBrowser,
            onNewConversation = onNewConversation,
            onOpenNotepad = onOpenNotepad,
            onOpenMcp = onOpenMcp,
            onOpenTools = onOpenTools,
            onOpenSettings = onOpenSettings,
            currentBrowserMessageId = currentBrowserMessageId,
            hasEarlierMessages = hasEarlierMessages,
            messageStartIndex = messageStartIndex,
            historyLoadState = historyLoadState,
            onLoadEarlierMessages = onLoadEarlierMessages,
            onHistoryViewportChanged = onHistoryViewportChanged,
            isDrawerOpen = isDrawerOpen,
            modifier = Modifier.fillMaxSize(),
        )
            if (onOpenNotepad != null && visibleMessages.isNotEmpty()) {
                NexoNotepadPullHandle(
                    onOpen = onOpenNotepad,
                    modifier = Modifier.align(Alignment.TopCenter),
                )
            }
        }
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
private fun AgentChatScaffold(
    visibleMessages: List<AgentChatMessageUi>,
    hasMessages: Boolean,
    scrollState: LazyListState,
    input: String,
    modelPickerState: AgentModelPickerUiState,
    isCompacting: Boolean,
    contextUsage: AgentContextUsageUi,
    isStreaming: Boolean,
    reasoningEffort: ReasoningEffort,
    workflowMode: WorkflowMode,
    selectedSkillIds: List<String>,
    availableSkills: List<io.github.mangi.nexo.ui.model.SkillChoiceUi>,
    onSelectedSkillIdsChange: (List<String>) -> Unit,
    skillChoicesLoading: Boolean,
    skillChoicesLoadFailed: Boolean,
    onRetrySkillChoices: () -> Unit,
    workflowSnapshot: WorkflowSnapshot?,
    availableReasoningEfforts: List<ReasoningEffort>,
    pendingImages: List<PendingImageUi>,
    pendingFileReferences: List<PendingFileReferenceUi>,
    queuedMessages: List<QueuedMessageUi>,
    inputSyncVersion: Int,
    onInputSyncApplied: (Int, String) -> Unit,
    focusInputOnSync: Boolean,
    messageEdit: MessageEditUiState?,
    keepBottomAnchored: Boolean,
    onBottomAnchorChanged: (Boolean) -> Unit,
    onSubmit: (String) -> Boolean,
    onInterruptAndSubmit: (String) -> Boolean,
    onSteerQueuedMessage: (String) -> Unit,
    onRecallQueuedMessage: (String, String) -> Unit,
    onRemoveQueuedMessage: (String) -> Unit,
    onReasoningEffortChange: (ReasoningEffort) -> Unit,
    onWorkflowModeChange: (WorkflowMode) -> Unit,
    onCompactContext: () -> Unit,
    onConfigureContextBudget: () -> Unit = {},
    canCompactContext: Boolean,
    onModelSelected: (String) -> Unit,
    onDirectMedia: ((String, Action) -> Boolean)? = null,
    onStop: () -> Unit,
    onAttachImage: (String) -> Unit,
    onRemoveImage: (String) -> Unit,
    onAttachFiles: (List<String>) -> Unit,
    onAttachFolder: (String) -> Unit,
    onAttachFilePath: (String) -> Unit,
    onRemoveFileReference: (String) -> Unit,
    onEditMessage: (String) -> Unit,
    onCancelMessageEdit: () -> Unit,
    onDeleteMessage: (String) -> Unit,
    onRegenerateMessage: (String) -> Unit,
    onForkMessage: ((String) -> Unit)? = null,
    onCreateTaskFromMessage: ((String) -> Unit)? = null,
    onSelectReplyCandidate: (String, Int) -> Unit,
    onSuggestionClick: (String) -> Unit,
    onRunTraceClick: () -> Unit,
    onOpenPermissions: (() -> Unit)? = null,
    onOpenBrowser: () -> Unit,
    onNewConversation: () -> Unit,
    onOpenNotepad: (() -> Unit)?,
    onOpenMcp: (() -> Unit)?,
    onOpenTools: (() -> Unit)?,
    onOpenSettings: (() -> Unit)?,
    currentBrowserMessageId: String?,
    hasEarlierMessages: Boolean,
    messageStartIndex: Int,
    historyLoadState: ConversationHistoryLoadState,
    onLoadEarlierMessages: () -> Unit,
    onHistoryViewportChanged: (Boolean) -> Unit,
    isDrawerOpen: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val frostEnabled = rememberGlassRenderPolicy().sampleBackdrop
    val messageBackdrop: LayerBackdrop? = if (frostEnabled) rememberLayerBackdrop() else null

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(
            left = 0.dp,
            top = 0.dp,
            right = 0.dp,
            bottom = 0.dp,
        ),
        bottomBar = {
            AgentChatBottomBar(
                messageBackdrop = messageBackdrop.takeIf { frostEnabled },
                input = input,
                modelPickerState = modelPickerState,
                isCompacting = isCompacting,
                contextUsage = contextUsage,
                showContextUsage = hasMessages,
                isStreaming = isStreaming,
                reasoningEffort = reasoningEffort,
                workflowMode = workflowMode,
                selectedSkillIds = selectedSkillIds,
                availableSkills = availableSkills,
                onSelectedSkillIdsChange = onSelectedSkillIdsChange,
                skillChoicesLoading = skillChoicesLoading,
                skillChoicesLoadFailed = skillChoicesLoadFailed,
                onRetrySkillChoices = onRetrySkillChoices,
                workflowSnapshot = workflowSnapshot,
                availableReasoningEfforts = availableReasoningEfforts,
                pendingImages = pendingImages,
                pendingFileReferences = pendingFileReferences,
                queuedMessages = queuedMessages,
                inputSyncVersion = inputSyncVersion,
                onInputSyncApplied = onInputSyncApplied,
                focusInputOnSync = focusInputOnSync,
                messageEdit = messageEdit,
                onSubmit = onSubmit,
                onInterruptAndSubmit = onInterruptAndSubmit,
                onSteerQueuedMessage = onSteerQueuedMessage,
                onRecallQueuedMessage = onRecallQueuedMessage,
                onRemoveQueuedMessage = onRemoveQueuedMessage,
                onReasoningEffortChange = onReasoningEffortChange,
                onWorkflowModeChange = onWorkflowModeChange,
                onCompactContext = onCompactContext,
                onConfigureContextBudget = onConfigureContextBudget,
                canCompactContext = canCompactContext,
                onModelSelected = onModelSelected,
                onDirectMedia = onDirectMedia,
                onStop = onStop,
                onAttachImage = onAttachImage,
                onRemoveImage = onRemoveImage,
                onAttachFiles = onAttachFiles,
                onAttachFolder = onAttachFolder,
                onAttachFilePath = onAttachFilePath,
                onRemoveFileReference = onRemoveFileReference,
                onCancelMessageEdit = onCancelMessageEdit,
                onNewConversation = {
                    NexoEmptyStageRotation.advance()
                    onNewConversation()
                },
                onOpenMcp = onOpenMcp,
                onOpenTools = onOpenTools,
                onOpenSettings = onOpenSettings,
            )
        },
    ) { innerPadding ->
        val bottomPadding = innerPadding.calculateBottomPadding()
        val glassBackdropCanvas = io.github.mangi.nexo.ui.app.LocalNexoDesignTokens.current.skin.isGlass
        if (!hasMessages) {
            EmptyChatState(
                active = !isDrawerOpen,
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (frostEnabled && messageBackdrop != null) Modifier.layerBackdrop(messageBackdrop) else Modifier)
                    .then(if (glassBackdropCanvas) Modifier.nexoPageAtmosphere() else Modifier)
                    .padding(bottom = bottomPadding),
            )
        } else {
            AgentConversationMessages(
                visibleMessages = visibleMessages,
                scrollState = scrollState,
                isStreaming = isStreaming,
                bottomInset = bottomPadding,
                keepBottomAnchored = keepBottomAnchored,
                onBottomAnchorChanged = onBottomAnchorChanged,
                onSuggestionClick = onSuggestionClick,
                onRunTraceClick = onRunTraceClick,
                onOpenPermissions = onOpenPermissions,
                onStopWaiting = onStop,
                onOpenBrowser = onOpenBrowser,
                hasNotepadHandle = onOpenNotepad != null && visibleMessages.isNotEmpty(),
                onEditMessage = onEditMessage,
                onDeleteMessage = onDeleteMessage,
                onRegenerateMessage = onRegenerateMessage,
                onForkMessage = onForkMessage,
                onCreateTaskFromMessage = onCreateTaskFromMessage,
                onSelectReplyCandidate = onSelectReplyCandidate,
                messageActionsEnabled = !isStreaming && messageEdit == null,
                editTargetMessageId = messageEdit?.targetMessageId,
                currentBrowserMessageId = currentBrowserMessageId,
                hasEarlierMessages = hasEarlierMessages,
                messageStartIndex = messageStartIndex,
                historyLoadState = historyLoadState,
                onLoadEarlierMessages = onLoadEarlierMessages,
                onHistoryViewportChanged = onHistoryViewportChanged,
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (frostEnabled && messageBackdrop != null) Modifier.layerBackdrop(messageBackdrop) else Modifier)
                    .then(if (glassBackdropCanvas) Modifier.nexoPageAtmosphere() else Modifier),
            )
        }
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun AgentConversationMessages(
    visibleMessages: List<AgentChatMessageUi>,
    scrollState: LazyListState,
    isStreaming: Boolean,
    bottomInset: Dp,
    keepBottomAnchored: Boolean,
    onBottomAnchorChanged: (Boolean) -> Unit,
    assistantOverlay: Boolean = false,
    onSuggestionClick: (String) -> Unit = {},
    onRunTraceClick: () -> Unit = {},
    onOpenPermissions: (() -> Unit)? = null,
    onStopWaiting: (() -> Unit)? = null,
    onOpenBrowser: () -> Unit = {},
    hasNotepadHandle: Boolean = false,
    onEditMessage: (String) -> Unit = {},
    onDeleteMessage: (String) -> Unit = {},
    onRegenerateMessage: (String) -> Unit = {},
    onForkMessage: ((String) -> Unit)? = null,
    onCreateTaskFromMessage: ((String) -> Unit)? = null,
    onSelectReplyCandidate: (String, Int) -> Unit = { _, _ -> },
    messageActionsEnabled: Boolean = false,
    editTargetMessageId: String? = null,
    currentBrowserMessageId: String? = null,
    hasEarlierMessages: Boolean = false,
    messageStartIndex: Int = 0,
    historyLoadState: ConversationHistoryLoadState = ConversationHistoryLoadState.Idle,
    onLoadEarlierMessages: () -> Unit = {},
    onHistoryViewportChanged: (Boolean) -> Unit = {},
    messageIdentities: Map<String, ConversationMessageIdentity> = emptyMap(),
    completedReplyMessageIds: Set<String>? = null,
    allowMessageChanges: Boolean = true,
    followIncomingMessages: Boolean = true,
    initiallyScrollToBottom: Boolean = false,
    modifier: Modifier = Modifier,
) {
    val questionNavigation = LocalConversationQuestionNavigation.current
    var historyPreview by remember(questionNavigation?.key) { mutableStateOf<List<AgentChatMessageUi>?>(null) }
    var previewLoading by remember(questionNavigation?.key) { mutableStateOf(false) }
    var previewError by remember(questionNavigation?.key) { mutableStateOf<String?>(null) }
    var previewGeneration by remember(questionNavigation?.key) { mutableIntStateOf(0) }
    var previewNode by remember(questionNavigation?.key) { mutableStateOf<String?>(null) }
    var previewPage by remember(questionNavigation?.key) { mutableIntStateOf(0) }
    var previewHasMore by remember(questionNavigation?.key) { mutableStateOf(false) }
    var pendingQuestion by remember(questionNavigation?.key) { mutableStateOf<String?>(null) }
    val currentQuestionNavigation by rememberUpdatedState(questionNavigation)
    val questionScope = rememberCoroutineScope()
    fun loadQuestionPage(nodeId: String, page: Int) {
        val navigation = currentQuestionNavigation ?: return
        val owner = navigation.key
        val generation = ++previewGeneration
        previewLoading = true
        previewError = null
        questionScope.launch {
            try {
                val window = navigation.loadWindow(nodeId, page)
                if (generation != previewGeneration || currentQuestionNavigation?.key != owner) return@launch
                if (window.isEmpty()) previewError = "暂时无法定位该问题，请重试"
                else {
                    historyPreview = window.take(128)
                    previewHasMore = window.size > 128
                    previewNode = nodeId
                    previewPage = page
                    pendingQuestion = window.first().id
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) {
                if (generation == previewGeneration && currentQuestionNavigation?.key == owner) previewError = "历史记录读取失败，请重试"
            } finally {
                if (generation == previewGeneration && currentQuestionNavigation?.key == owner) previewLoading = false
            }
        }
    }
    val renderedMessages = historyPreview ?: visibleMessages
    val displayStreaming = historyPreview == null && isStreaming
    val displayEarlier = historyPreview == null && hasEarlierMessages
    val displayAnchored = historyPreview == null && keepBottomAnchored
    val displayFollow = historyPreview == null && followIncomingMessages
    val displayActions = historyPreview == null && messageActionsEnabled

    // 上一版条目只作复用比对，不参与组合观察。
    val previousTimeline = remember { arrayOfNulls<ChatTimelineProjection>(1) }
    val workGroups = remember(messageIdentities) { messageIdentities.mapValues { it.value.workGroup } }
    val projection = remember(renderedMessages, workGroups) {
        projectChatTimeline(renderedMessages, workGroups, previousTimeline[0])
    }
    val timelineEntries = projection.entries
    SideEffect { previousTimeline[0] = projection }
    val activeWorkProcessKey = if (displayStreaming) {
        (timelineEntries.lastOrNull() as? AgentTimelineEntry.WorkProcess)?.key
    } else {
        null
    }
    // 复制按钮只出现在每轮对话的最终结果上，中间步骤的过渡文本不提供复制入口。
    // 流式进行中当前这一轮尚未收尾，此时的“最后一条正文”只是中间步骤，不标记。
    val finalResultMessageIds = completedReplyMessageIds ?: remember(projection.structure, displayStreaming) {
        resolveFinalResultMessageIds(renderedMessages, isStreaming = displayStreaming)
    }
    // 流式消息的渲染会话按 id 提升到列表层持有：item 滚出视口被 LazyColumn 销毁后，
    // 滑回时复用同一解析会话与打字机进度，避免整段内容重新解析并重放显现动画。
    val streamingMarkdownCache = remember { StreamingMarkdownStateCache() }
    val streamingMarkdownStates = streamingMarkdownCache.states
    val streamingMessageIds = projection.streamingMessageIds
    LaunchedEffect(streamingMarkdownCache, streamingMessageIds) {
        snapshotFlow { streamingMarkdownCache.unusedMessageIds(streamingMessageIds) }
            .collect { unused ->
                if (unused.isNotEmpty()) streamingMarkdownCache.discardUnused(streamingMessageIds)
            }
    }
    val earlierMessagesItemCount = if (displayEarlier) 1 else 0
    val timelineShape = projection.structure
    val questionNodes = questionNavigation?.nodes ?: remember(timelineShape) { timelineShape.mapNotNull { entry ->
        (entry as? AgentTimelineEntry.Message)?.message?.let { it as? io.github.mangi.nexo.ui.model.UserMessageUi }
            ?.let { ConversationQuestionNode(it.id, it.content.take(160)) }
    } }
    val questionPositions = remember(timelineShape, questionNodes) {
        val ranks = questionNodes.withIndex().associate { it.value.id to it.index }
        timelineShape.mapIndexedNotNull { index, entry -> ranks[entry.key]?.let { index to it } }
    }
    val previewQuestionIndex = remember(questionNodes, previewNode) { questionNodes.indexOfFirst { it.id == previewNode }.coerceAtLeast(0) }
    val currentQuestionIndex by remember(scrollState, questionPositions, earlierMessagesItemCount, previewQuestionIndex) {
        derivedStateOf {
            val target = scrollState.firstVisibleItemIndex - earlierMessagesItemCount
            val found = questionPositions.binarySearchBy(target) { it.first }
            questionPositions.getOrNull(if (found >= 0) found else -found - 2)?.second ?: previewQuestionIndex
        }
    }
    LaunchedEffect(pendingQuestion, timelineShape) {
        val requested = pendingQuestion ?: return@LaunchedEffect
        val position = timelineEntries.indexOfFirst { it.key == requested }.let {
            if (it < 0 && historyPreview?.firstOrNull()?.id == requested && timelineEntries.isNotEmpty()) 0 else it
        }
        if (position >= 0) {
            onBottomAnchorChanged(false)
            scrollState.scrollToItem(position + earlierMessagesItemCount)
            pendingQuestion = null
        }
    }
    val bottomItemIndex = timelineEntries.size + earlierMessagesItemCount
    val isUserDragging by scrollState.interactionSource.collectIsDraggedAsState()
    val isAtBottom by remember(scrollState) {
        derivedStateOf { !scrollState.canScrollForward }
    }
    val isListMeasured by remember(scrollState) {
        derivedStateOf {
            scrollState.layoutInfo.let { it.totalItemsCount > 0 && it.viewportEndOffset > it.viewportStartOffset }
        }
    }
    val densityScale = LocalDensity.current.density
    val coroutineScope = rememberCoroutineScope()
    var initialPositionRequested by remember { mutableStateOf(false) }
    LaunchedEffect(initiallyScrollToBottom, isListMeasured) {
        if (initiallyScrollToBottom && isListMeasured && !initialPositionRequested) {
            scrollState.requestScrollToItem(bottomItemIndex)
            initialPositionRequested = true
        }
    }

    LaunchedEffect(
        isListMeasured,
        isUserDragging,
        isAtBottom,
        displayAnchored,
    ) {
        if (!isListMeasured) return@LaunchedEffect
        val next = resolveKeepBottomAnchored(
            current = displayAnchored,
            isUserDragging = isUserDragging,
            isAtBottom = isAtBottom,
        )
        if (next != displayAnchored) {
            onBottomAnchorChanged(next)
        }
    }

    val tailMessage = renderedMessages.lastOrNull() as? AgentMessageUi
    val currentTailMessage by rememberUpdatedState(tailMessage)
    // 显现进度属于尾部条目的高频状态；列表作用域只观察离散化后的布尔值。
    val isTailRendering by remember {
        derivedStateOf {
            currentTailMessage?.let { message ->
                streamingMarkdownStates[message.id]?.let { state ->
                    state.revealedContent != message.content
                }
            } == true
        }
    }
    var isBottomSettling by remember { mutableStateOf(displayStreaming) }

    LaunchedEffect(displayStreaming, isTailRendering, displayAnchored, isUserDragging, displayFollow) {
        if (!displayAnchored || isUserDragging || !displayFollow) {
            isBottomSettling = false
        } else if (displayStreaming || isTailRendering) {
            isBottomSettling = true
        } else if (isBottomSettling) {
            // 显现完成后还会切换稳定排版并插入操作行，等其完成测量再收口跟底。
            withFrameNanos { }
            withFrameNanos { }
            snapshotFlow { !scrollState.canScrollForward }.first { it }
            isBottomSettling = false
        }
    }

    val historyPaging = rememberChatHistoryPaging(
        scrollState = scrollState,
        entries = timelineEntries,
        messageStartIndex = messageStartIndex,
        messageCount = renderedMessages.size,
        hasEarlier = displayEarlier,
        loadState = historyLoadState,
        enabled = !displayStreaming && editTargetMessageId == null,
        canReleasePages = !isTailRendering && !isBottomSettling,
        keepBottomAnchored = displayAnchored,
        onBottomAnchorChanged = onBottomAnchorChanged,
        onLoadEarlier = onLoadEarlierMessages,
        onViewportChanged = { if (historyPreview == null) onHistoryViewportChanged(it) },
    )

    val shouldFollowBottom by rememberUpdatedState(
        displayFollow && resolveBottomFollowEnabled(
            isStreaming = displayStreaming,
            keepBottomAnchored = displayAnchored,
            isUserDragging = isUserDragging,
            isBottomSettling = isBottomSettling,
        )
    )
    val currentBottomItemIndex by rememberUpdatedState(bottomItemIndex)
    val bottomFollowDecisions = remember(scrollState) {
        Channel<BottomFollowDecision>(Channel.CONFLATED)
    }

    LaunchedEffect(
        bottomItemIndex,
        displayAnchored,
        isUserDragging,
        displayStreaming,
        displayFollow,
    ) {
        if (displayFollow && shouldRequestInitialBottom(
                isStreaming = displayStreaming,
                keepBottomAnchored = displayAnchored,
                isUserDragging = isUserDragging,
            )
        ) {
            scrollState.requestScrollToItem(bottomItemIndex)
        }
    }

    // 流式输出及渲染收尾期间发布最新的跟底距离。历史消息中的步骤/思考展开同样会改变
    // 列表高度，但那是用户主动查看内容，不能被误判成尾部文字增长。
    LaunchedEffect(scrollState) {
        snapshotFlow {
            if (!shouldFollowBottom) {
                BottomFollowLayout(false, 0, null, 0, null)
            } else {
                val layoutInfo = scrollState.layoutInfo
                val sentinel = layoutInfo.visibleItemsInfo.firstOrNull { item ->
                    item.key == ChatBottomSentinelKey
                }
                BottomFollowLayout(
                    enabled = true,
                    bottomItemIndex = currentBottomItemIndex,
                    sentinelBottom = sentinel?.let { it.offset + it.size },
                    // 输入器高度属于滚动内容的 bottom inset，而不是滚动容器高度。
                    // 跟底目标应是 afterContentPadding 之前的正文边界。
                    viewportEnd = layoutInfo.viewportEndOffset - layoutInfo.afterContentPadding,
                    lastVisibleIndex = layoutInfo.visibleItemsInfo.lastOrNull()?.index,
                )
            }
        }
            .distinctUntilChanged()
            .collect { layout ->
                val decision = resolveBottomFollowDecision(
                    enabled = layout.enabled,
                    bottomItemIndex = layout.bottomItemIndex,
                    sentinelBottom = layout.sentinelBottom,
                    viewportEnd = layout.viewportEnd,
                    lastVisibleIndex = layout.lastVisibleIndex,
                )
                bottomFollowDecisions.trySend(decision)
            }
    }

    // 一个持续存在的帧时钟从当前屏幕位置追向最新目标。新字符继续到达时只更新目标，
    // 不取消并重启动画，因此速度连续；用户开始拖动后，enabled=false 会立即停止跟随。
    LaunchedEffect(scrollState, bottomFollowDecisions) {
        var remainingDistancePx = 0f
        var requestIndex: Int? = null
        var previousFrameNanos = 0L

        fun accept(decision: BottomFollowDecision) {
            remainingDistancePx = decision.scrollByPx.toFloat()
            requestIndex = decision.requestIndex
        }

        while (currentCoroutineContext().isActive) {
            if (remainingDistancePx <= 0f && requestIndex == null) {
                accept(bottomFollowDecisions.receive())
                previousFrameNanos = 0L
            }
            while (true) {
                val latest = bottomFollowDecisions.tryReceive().getOrNull() ?: break
                accept(latest)
            }

            if (!shouldFollowBottom) {
                remainingDistancePx = 0f
                requestIndex = null
                continue
            }

            requestIndex?.let { targetIndex ->
                scrollState.requestScrollToItem(targetIndex)
                requestIndex = null
                remainingDistancePx = 0f
                return@let
            }
            if (remainingDistancePx <= 0f) continue

            val frameNanos = withFrameNanos { it }
            val elapsedSeconds = if (previousFrameNanos == 0L) {
                1f / 60f
            } else {
                ((frameNanos - previousFrameNanos) / 1_000_000_000f).coerceIn(0f, 0.05f)
            }
            previousFrameNanos = frameNanos

            while (true) {
                val latest = bottomFollowDecisions.tryReceive().getOrNull() ?: break
                accept(latest)
            }
            if (!shouldFollowBottom || requestIndex != null || remainingDistancePx <= 0f) continue

            val step = smoothBottomFollowStep(
                distancePx = remainingDistancePx,
                elapsedSeconds = elapsedSeconds,
                density = densityScale,
            )
            var consumedStep = 0f
            try {
                scrollState.scroll {
                    scrollBy(step)
                    consumedStep = step
                }
                remainingDistancePx = if (consumedStep > 0f) {
                    (remainingDistancePx - consumedStep).coerceAtLeast(0f)
                } else {
                    0f
                }
            } catch (cancelled: CancellationException) {
                if (!currentCoroutineContext().isActive) throw cancelled
                remainingDistancePx = 0f
            }
        }
    }

    // 滚动层保持整屏，输入器作为后绘制浮层；输入器高度进入列表的
    // afterContentPadding，确保跟到底部时最后一行停在输入器上方。
    Box(modifier = modifier.clipToBounds()) {
        LazyColumn(
            state = scrollState,
            verticalArrangement = Arrangement.Top,
            modifier = Modifier
                .fillMaxSize()
                .scrollEndHaptic()
                .nestedScroll(historyPaging.scrollConnection)
                .overScrollVertical(),
            contentPadding = PaddingValues(
                top = if (hasNotepadHandle) NexoNotepadHandleTouchHeight else 16.dp,
                bottom = bottomInset + 16.dp,
            ),
            overscrollEffect = null,
        ) {
            if (displayEarlier) {
                item(key = ChatHistoryBoundaryKey) {
                    AgentHistoryLoadStatus(
                        state = historyLoadState,
                        enabled = !displayStreaming && editTargetMessageId == null,
                        onRetry = historyPaging.retry,
                    )
                }
            }
            items(
                items = timelineEntries,
                key = { it.key },
                contentType = { it.contentType() },
            ) { entry ->
                val itemModifier = Modifier.animateItem(
                    fadeInSpec = tween(durationMillis = 180),
                    placementSpec = null,
                    // 历史轮次被编辑、删除或重新生成时必须立即退出；退出动画会让已从
                    // 状态中裁掉的旧消息继续绘制，并与同位置的新流式消息短暂重叠。
                    fadeOutSpec = null,
                )
                when (entry) {
                    is AgentTimelineEntry.Message -> {
                        val message = entry.message
                        ChatMessageItem(
                            message = message,
                            assistantOverlay = assistantOverlay,
                            retainedStreamingState = (message as? AgentMessageUi)
                                ?.takeIf { it.isStreaming || streamingMarkdownStates.containsKey(it.id) }
                                ?.let { agentMessage ->
                                    streamingMarkdownCache.getOrCreate(agentMessage.id)
                                },
                            onSuggestionClick = onSuggestionClick,
                            onRunTraceClick = onRunTraceClick,
                            onOpenPermissions = onOpenPermissions,
                            onStopWaiting = onStopWaiting,
                            onOpenBrowser = onOpenBrowser,
                            showBrowserShortcut = message is ToolActivityMessageUi &&
                                message.toolName == "browser_use" &&
                                message.id == currentBrowserMessageId,
                            showCopyAction = message !is AgentMessageUi ||
                                message.characterEditable || message.id in finalResultMessageIds,
                            showMessageActions = !assistantOverlay && (
                                message.id in finalResultMessageIds ||
                                    (message is AgentMessageUi && message.characterEditable)
                                ),
                            messageActionsEnabled = displayActions,
                            isEditing = message.id == editTargetMessageId,
                            onEditMessage = onEditMessage,
                            onDeleteMessage = onDeleteMessage,
                            onRegenerateMessage = onRegenerateMessage,
                            onForkMessage = onForkMessage?.takeIf {
                                !assistantOverlay && (message is UserMessageUi || message.id in finalResultMessageIds)
                            },
                            onCreateTaskFromMessage = onCreateTaskFromMessage?.takeIf {
                                !assistantOverlay && message is UserMessageUi &&
                                    io.github.mangi.nexo.agent.model.AgentFileReferencePromptCodec.parse(message.content).request.isNotBlank()
                            },
                            onSelectReplyCandidate = onSelectReplyCandidate,
                            allowMessageChanges = allowMessageChanges,
                            identity = messageIdentities[message.id],
                            modifier = itemModifier,
                        )
                    }

                    is AgentTimelineEntry.WorkProcess -> {
                        entry.messages.forEach { message ->
                            if (message is ThinkingMessageUi && message.isStreaming) {
                                streamingMarkdownCache.getOrCreate(message.id)
                            }
                        }
                        Column(modifier = itemModifier) {
                            messageIdentities[entry.messages.first().id]?.let { ConversationAuthorHeader(it) }
                            AgentWorkProcess(
                                id = entry.key,
                                active = if (messageIdentities.isEmpty()) entry.key == activeWorkProcessKey else
                                    displayStreaming && entry.messages.any { message ->
                                        (message is ToolActivityMessageUi && message.status == ToolActivityStatusUi.Running) ||
                                            (message is ThinkingMessageUi && message.isStreaming)
                                    },
                                messages = entry.messages,
                                assistantOverlay = assistantOverlay,
                                onOpenBrowser = onOpenBrowser,
                                currentBrowserMessageId = currentBrowserMessageId,
                                retainedStreamingStates = streamingMarkdownStates,
                            )
                        }
                    }
                }
            }
            item(key = ChatBottomSentinelKey) {
                Spacer(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp),
                )
            }
        }

        if (historyPreview != null || previewLoading || previewError != null) {
            Column(Modifier.align(Alignment.TopCenter).padding(top = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!previewLoading && previewPage > 0 && previewNode != null) {
                        NexoCompactAction("上一段", onClick = { loadQuestionPage(previewNode!!, previewPage - 1) })
                    }
                    NexoCompactAction(if (previewLoading) "正在定位…" else "返回最新对话", onClick = {
                        previewGeneration++; previewLoading = false; previewError = null; historyPreview = null; pendingQuestion = null
                        previewNode = null; previewPage = 0; previewHasMore = false
                        onBottomAnchorChanged(true)
                    })
                    if (!previewLoading && previewHasMore && previewNode != null) {
                        NexoCompactAction("下一段", onClick = { loadQuestionPage(previewNode!!, previewPage + 1) })
                    }
                }
                previewError?.let { Text(it, style = MiuixTheme.textStyles.footnote2, color = MiuixTheme.colorScheme.error) }
            }
        }
        if (questionNavigation?.enabled != false && editTargetMessageId == null) ConversationQuestionRail(
            nodes = questionNodes,
            currentIndex = currentQuestionIndex,
            onSelect = { node ->
                onBottomAnchorChanged(false)
                previewError = null
                if (visibleMessages.any { it.id == node.id }) {
                    previewGeneration++
                    previewLoading = false
                    historyPreview = null
                    previewNode = null; previewPage = 0; previewHasMore = false
                    pendingQuestion = node.id
                } else if (questionNavigation != null) {
                    loadQuestionPage(node.id, 0)
                } else pendingQuestion = node.id
            },
            modifier = Modifier.align(Alignment.CenterEnd).padding(end = 2.dp),
        )
        AnimatedVisibility(
            visible = historyPreview == null && !displayAnchored && !isAtBottom,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = bottomInset + 12.dp),
            enter = fadeIn(tween(160)) + scaleIn(NexoMotion.overlaySpring(), initialScale = 0.80f),
            exit = fadeOut(tween(100)) + scaleOut(tween(120), targetScale = 0.86f),
        ) {
            val backToBottomInteraction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
            val backPressed by backToBottomInteraction.collectIsPressedAsState()
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .nexoPressScale(backToBottomInteraction, enabled = true, pressedScale = 0.91f, label = "back-to-bottom")
                    .nexoControlSurface(
                        cornerRadius = 21.dp,
                        elevated = true,
                        pressed = backPressed,
                        shadowElevation = 2.dp,
                    )
                    .clickable(
                        interactionSource = backToBottomInteraction,
                        indication = null,
                        onClick = {
                            onBottomAnchorChanged(true)
                            coroutineScope.launch {
                                scrollState.animateScrollToItem(bottomItemIndex)
                            }
                        },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.ArrowDownward,
                    contentDescription = stringResource(R.string.ui_back_to_bottom_32282e),
                    modifier = Modifier.size(18.dp),
                    tint = MiuixTheme.colorScheme.onSurface,
                )
            }
        }
    }
}

private data class BottomFollowLayout(
    val enabled: Boolean,
    val bottomItemIndex: Int,
    val sentinelBottom: Int?,
    val viewportEnd: Int,
    val lastVisibleIndex: Int?,
)

internal data class BottomFollowDecision(
    val scrollByPx: Int = 0,
    val requestIndex: Int? = null,
)

internal fun resolveBottomFollowDecision(
    enabled: Boolean,
    bottomItemIndex: Int,
    sentinelBottom: Int?,
    viewportEnd: Int,
    lastVisibleIndex: Int?,
): BottomFollowDecision {
    if (!enabled) return BottomFollowDecision()
    val overflow = sentinelBottom?.minus(viewportEnd)
    return when {
        overflow != null && overflow > 0 -> BottomFollowDecision(scrollByPx = overflow)
        sentinelBottom == null &&
            lastVisibleIndex != null &&
            lastVisibleIndex < bottomItemIndex -> BottomFollowDecision(requestIndex = bottomItemIndex)
        else -> BottomFollowDecision()
    }
}

internal fun smoothBottomFollowStep(
    distancePx: Float,
    elapsedSeconds: Float,
    density: Float,
): Float {
    if (distancePx <= 0f || elapsedSeconds <= 0f) return 0f
    if (distancePx <= BOTTOM_FOLLOW_SNAP_DISTANCE_PX) return distancePx

    val frameSeconds = elapsedSeconds.coerceAtMost(BOTTOM_FOLLOW_MAX_FRAME_SECONDS)
    val easedStep = distancePx * (1f - exp(-frameSeconds / BOTTOM_FOLLOW_RESPONSE_SECONDS))
    val speedLimitedStep = BOTTOM_FOLLOW_MAX_SPEED_DP_PER_SECOND * density * frameSeconds
    return min(distancePx, min(easedStep.coerceAtLeast(BOTTOM_FOLLOW_MIN_STEP_PX), speedLimitedStep))
}

@Composable
private fun AgentChatBottomBar(
    messageBackdrop: LayerBackdrop?,
    input: String,
    modelPickerState: AgentModelPickerUiState,
    isCompacting: Boolean,
    contextUsage: AgentContextUsageUi,
    showContextUsage: Boolean,
    isStreaming: Boolean,
    reasoningEffort: ReasoningEffort,
    workflowMode: WorkflowMode,
    selectedSkillIds: List<String>,
    availableSkills: List<io.github.mangi.nexo.ui.model.SkillChoiceUi>,
    onSelectedSkillIdsChange: (List<String>) -> Unit,
    skillChoicesLoading: Boolean,
    skillChoicesLoadFailed: Boolean,
    onRetrySkillChoices: () -> Unit,
    workflowSnapshot: WorkflowSnapshot?,
    availableReasoningEfforts: List<ReasoningEffort>,
    pendingImages: List<PendingImageUi>,
    pendingFileReferences: List<PendingFileReferenceUi>,
    queuedMessages: List<QueuedMessageUi>,
    inputSyncVersion: Int,
    onInputSyncApplied: (Int, String) -> Unit,
    focusInputOnSync: Boolean,
    messageEdit: MessageEditUiState?,
    onSubmit: (String) -> Boolean,
    onInterruptAndSubmit: (String) -> Boolean,
    onSteerQueuedMessage: (String) -> Unit,
    onRecallQueuedMessage: (String, String) -> Unit,
    onRemoveQueuedMessage: (String) -> Unit,
    onReasoningEffortChange: (ReasoningEffort) -> Unit,
    onWorkflowModeChange: (WorkflowMode) -> Unit,
    onCompactContext: () -> Unit,
    onConfigureContextBudget: () -> Unit = {},
    canCompactContext: Boolean,
    onModelSelected: (String) -> Unit,
    onDirectMedia: ((String, Action) -> Boolean)? = null,
    onStop: () -> Unit,
    onAttachImage: (String) -> Unit,
    onRemoveImage: (String) -> Unit,
    onAttachFiles: (List<String>) -> Unit,
    onAttachFolder: (String) -> Unit,
    onAttachFilePath: (String) -> Unit,
    onRemoveFileReference: (String) -> Unit,
    onCancelMessageEdit: () -> Unit,
    onNewConversation: () -> Unit,
    onOpenMcp: (() -> Unit)?,
    onOpenTools: (() -> Unit)?,
    onOpenSettings: (() -> Unit)?,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .imePadding(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
        ) {
            CompositionLocalProvider(LocalNexoBackdrop provides messageBackdrop) {
                io.github.mangi.nexo.ui.screens.control.PendingRunDecisionChip(
                    io.github.mangi.nexo.ui.screens.control.LocalRunInputChatId.current,
                )
                workflowSnapshot?.let { snapshot ->
                    NexoWorkflowStatusCard(
                        snapshot = snapshot,
                        selectedMode = workflowMode,
                        running = isStreaming,
                        onResumeGoal = { onSubmit("继续这个持久目标。以当前保存的目标和验收条件为准；若没有关联计划，先创建。先核对实际结果，不重复已完成的动作。") },
                        onResumeChecklist = { onSubmit("继续当前清单。保留已完成的步骤，先核对上次未结算的操作，再做剩余步骤。") },
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                }
                Box(modifier = Modifier.fillMaxWidth()) {
                    AgentChatInputBar(
                        input = input,
                        modelPickerState = modelPickerState,
                        isCompacting = isCompacting,
                        contextUsage = contextUsage,
                        showContextUsage = showContextUsage,
                        isStreaming = isStreaming,
                        reasoningEffort = reasoningEffort,
                        workflowMode = workflowMode,
                        selectedSkillIds = selectedSkillIds,
                        availableSkills = availableSkills,
                        onSelectedSkillIdsChange = onSelectedSkillIdsChange,
                        skillChoicesLoading = skillChoicesLoading,
                        skillChoicesLoadFailed = skillChoicesLoadFailed,
                        onRetrySkillChoices = onRetrySkillChoices,
                        availableReasoningEfforts = availableReasoningEfforts,
                        pendingImages = pendingImages,
                        pendingFileReferences = pendingFileReferences,
                        queuedMessages = queuedMessages,
                        inputSyncVersion = inputSyncVersion,
                        onInputSyncApplied = onInputSyncApplied,
                        focusInputOnSync = focusInputOnSync,
                        isEditingMessage = messageEdit != null,
                        editHasLaterTurns = messageEdit?.hasLaterTurns == true,
                        preserveFollowingMessages = messageEdit?.preserveFollowingMessages == true,
                        onSubmit = onSubmit,
                        onInterruptAndSubmit = onInterruptAndSubmit,
                        onSteerQueuedMessage = onSteerQueuedMessage,
                        onRecallQueuedMessage = onRecallQueuedMessage,
                        onRemoveQueuedMessage = onRemoveQueuedMessage,
                        onReasoningEffortChange = onReasoningEffortChange,
                        onWorkflowModeChange = onWorkflowModeChange,
                        onCompactContext = onCompactContext,
                        onConfigureContextBudget = onConfigureContextBudget,
                        canCompactContext = canCompactContext,
                        onModelSelected = onModelSelected,
                        onDirectMedia = onDirectMedia,
                        onStop = onStop,
                        onAttachImage = onAttachImage,
                        onRemoveImage = onRemoveImage,
                        onAttachFiles = onAttachFiles,
                        onAttachFolder = onAttachFolder,
                        onAttachFilePath = onAttachFilePath,
                        onRemoveFileReference = onRemoveFileReference,
                        onCancelMessageEdit = onCancelMessageEdit,
                        onNewConversation = onNewConversation,
                        onOpenMcp = onOpenMcp,
                        onOpenTools = onOpenTools,
                        onOpenSettings = onOpenSettings,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

@Composable
private fun AgentNewConversationPill(
    messageBackdrop: LayerBackdrop?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MiuixTheme.colorScheme
    val glass = LocalNexoDesignTokens.current.skin.isGlass
    val interaction = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val pillPressed by interaction.collectIsPressedAsState()
    val pillShape = remember { smoothShape(20.dp) }
    Box(modifier = modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Box(
            modifier = Modifier
                .nexoPressScale(interaction, enabled = true, pressedScale = 0.95f, label = "new-conversation-pill")
                .nexoControlSurface(
                    cornerRadius = 20.dp,
                    accent = colors.primary,
                    elevated = true,
                    pressed = pillPressed,
                    shadowElevation = 2.dp,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Row(
                modifier = Modifier
                    .widthIn(min = 128.dp, max = 192.dp)
                    .height(40.dp)
                    .clickable(
                        interactionSource = interaction,
                        indication = null,
                        onClick = onClick,
                    )
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                NexoSculptedIcon(
                    icon = Icons.Rounded.Add,
                    contentDescription = null,
                    size = 17.dp,
                    tint = colors.primary,
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.action_new_conversation_pill),
                    style = MiuixTheme.textStyles.body2,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private val ChatBottomFrostHeight = 24.dp

private const val BOTTOM_FOLLOW_RESPONSE_SECONDS = 0.085f
private const val BOTTOM_FOLLOW_MAX_FRAME_SECONDS = 0.05f
private const val BOTTOM_FOLLOW_MAX_SPEED_DP_PER_SECOND = 720f
private const val BOTTOM_FOLLOW_MIN_STEP_PX = 0.5f
private const val BOTTOM_FOLLOW_SNAP_DISTANCE_PX = 0.75f

internal fun resolveKeepBottomAnchored(
    current: Boolean,
    isUserDragging: Boolean,
    isAtBottom: Boolean,
): Boolean = when {
    isUserDragging -> isAtBottom
    isAtBottom -> true
    else -> current
}

internal fun resolveBottomFollowEnabled(
    isStreaming: Boolean,
    keepBottomAnchored: Boolean,
    isUserDragging: Boolean,
    isBottomSettling: Boolean = false,
): Boolean = (isStreaming || isBottomSettling) && keepBottomAnchored && !isUserDragging

internal fun shouldRequestInitialBottom(
    isStreaming: Boolean,
    keepBottomAnchored: Boolean,
    isUserDragging: Boolean,
): Boolean = isStreaming && keepBottomAnchored && !isUserDragging

@Composable
private fun EmptyChatState(
    active: Boolean = true,
    modifier: Modifier = Modifier,
) {
    val character = LocalRoleplayChat.current
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (character == null) {
            NexoLogoParticleStage(
                active = active,
                contentDescriptionText = stringResource(R.string.app_name),
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Column(Modifier.padding(bottom = 56.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                CharacterAvatar(
                    name = character.characterName,
                    avatarPath = character.avatarPath,
                    size = 88.dp,
                    shape = CircleShape,
                )
                Spacer(Modifier.height(16.dp))
                Text(character.characterName, style = MiuixTheme.textStyles.title2, color = MiuixTheme.colorScheme.onSurface)
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.chat_character_story_start), style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            }
        }
    }
}
