package io.github.mangi.nexo.ui.components

import android.widget.Toast
import androidx.compose.foundation.focusable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import io.github.mangi.nexo.agent.dsh.DshMediaController
import io.github.mangi.nexo.agent.voice.ComposerVoiceCapture
import io.github.mangi.nexo.agent.workflow.transcribeComposerSpeech
import io.github.mangi.nexo.ui.voice.rememberSpeechReadiness
import io.github.mangi.nexo.agent.workflow.NotebookRecording
import io.github.mangi.nexo.agent.workflow.NotebookRepository
import io.github.mangi.nexo.ui.voice.ComposerVoiceDestination
import io.github.mangi.nexo.ui.voice.ComposerVoiceDropOverlay
import io.github.mangi.nexo.ui.voice.ComposerVoiceDropTarget
import io.github.mangi.nexo.ui.voice.ComposerVoiceGestureState
import io.github.mangi.nexo.ui.voice.SpeechLifecycle
import io.github.mangi.nexo.ui.voice.composerVoiceGesture
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withContext
import io.github.mangi.nexo.ui.voice.SpeechDictationButton
import io.github.mangi.nexo.ui.voice.SpeechInputFeedback
import io.github.mangi.nexo.ui.voice.rememberSpeechInput
import io.github.mangi.nexo.ui.voice.SpeechDictationOverlay
import io.github.mangi.nexo.ui.voice.SpeechDraftInsertion
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.mangi.nexo.R
import io.github.mangi.nexo.agent.permission.AgentPermissionPolicy
import io.github.mangi.nexo.ui.app.LocalNexoDesignTokens
import io.github.zhh_lgtm.nexo.approval.AgentPermissionMode
import io.github.mangi.nexo.data.model.ImageModelBinding
import io.github.mangi.nexo.agent.runtime.RuntimeDirectMediaActions
import io.github.mangi.nexo.agent.runtime.RuntimeDirectMediaActions.Action
import io.github.mangi.nexo.data.model.ConversationSubject
import io.github.mangi.nexo.data.repository.SubjectFilesRepository
import io.github.mangi.nexo.data.repository.SubjectMediaTasksRepository
import io.github.mangi.nexo.agent.voice.AgentVoiceRoute
import androidx.compose.runtime.produceState
import io.github.mangi.nexo.agent.cloud.OnlineImageGeneration
import io.github.mangi.nexo.agent.cloud.OnlineVideoGeneration
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import io.github.mangi.nexo.data.model.VideoModelBinding
import io.github.mangi.nexo.data.repository.CloudToolsSettingsRepository
import io.github.mangi.nexo.data.repository.ProviderRepository
import io.github.mangi.nexo.data.model.ReasoningEffort
import io.github.mangi.nexo.data.repository.SpeechSettingsRepository
import io.github.mangi.nexo.ui.model.AgentContextUsageUi
import io.github.mangi.nexo.ui.model.AgentModelPickerUiState
import io.github.mangi.nexo.ui.model.PendingFileReferenceUi
import io.github.mangi.nexo.ui.model.PendingImageUi
import io.github.mangi.nexo.ui.model.QueuedMessageUi
import io.github.zhh_lgtm.nexo.application.api.WorkflowMode
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import top.yukonga.miuix.kmp.basic.DropdownImpl
import top.yukonga.miuix.kmp.basic.Icon
import io.github.mangi.nexo.ui.components.NexoIconButton as IconButton
import top.yukonga.miuix.kmp.basic.ListPopupColumn
import top.yukonga.miuix.kmp.basic.ListPopupDefaults
import top.yukonga.miuix.kmp.basic.PopupPositionProvider
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.squircle.squircleBorder
import top.yukonga.miuix.kmp.squircle.squircleSurface
import top.yukonga.miuix.kmp.theme.LocalDismissState
import top.yukonga.miuix.kmp.theme.MiuixTheme
import io.github.mangi.nexo.ui.components.NexoWindowListPopup as WindowListPopup

private val SendButtonVisualSize = 42.dp
private val SendIconSize = 19.dp
private val StopIconSize = 10.dp
private val ThinkingIconSize = 21.dp
private val ChatModeAccent = Color(0xFF3C8CFF)
private val PlanModeAccent = Color(0xFF8B6CFF)
private val GoalModeAccent = Color(0xFF4A7DFF)
private val FullAccessAccent = Color(0xFF27C47B)
private val SmartApprovalAccent = Color(0xFFFFB13B)
private val ManualApprovalAccent = Color(0xFFFF5C72)
@Composable
private fun AgentSessionStatusStrip(
    mode: WorkflowMode,
    permissionMode: AgentPermissionMode,
    enabled: Boolean,
    onModeClick: () -> Unit,
    onPermissionClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MiuixTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Row(
        modifier = modifier
            .height(32.dp)
            .nexoPressScale(interaction, enabled = enabled, pressedScale = 0.91f, label = "session-status-strip")
            .nexoControlSurface(
                cornerRadius = 16.dp,
                accent = mode.accent,
                elevated = true,
                pressed = pressed && enabled,
                shadowElevation = 1.5.dp,
            )
            .padding(horizontal = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AgentSessionStatusSegment(
            label = mode.compactLabel,
            contentDescription = mode.title,
            accent = mode.accent,
            enabled = enabled,
            onClick = onModeClick,
        )
        Box(
            modifier = Modifier
                .width(0.8.dp)
                .height(12.dp)
                .background(colors.dividerLine.copy(alpha = 0.55f)),
        )
        AgentSessionStatusSegment(
            label = permissionMode.compactLabel,
            contentDescription = permissionMode.settingsLabel,
            accent = permissionMode.accent,
            enabled = enabled,
            onClick = onPermissionClick,
        )
    }
}

@Composable
private fun AgentSessionStatusSegment(
    label: String,
    contentDescription: String,
    accent: Color,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val animatedAccent by animateColorAsState(
        targetValue = accent,
        animationSpec = tween(220),
        label = "status-seg-accent",
    )
    Row(
        modifier = Modifier
            .nexoPressScale(interaction, enabled = enabled, pressedScale = 0.89f, label = "status-seg-$label")
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                onClick = onClick,
            )
            .padding(horizontal = 2.dp, vertical = 2.dp)
            .semantics { this.contentDescription = contentDescription },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .background(animatedAccent.copy(alpha = 0.20f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(5.5.dp)
                    .background(animatedAccent, CircleShape),
            )
        }
        AnimatedContent(
            targetState = label,
            transitionSpec = {
                (fadeIn(tween(150)) + scaleIn(NexoMotion.jellyBounceSpring(), initialScale = 0.82f))
                    .togetherWith(fadeOut(tween(90)) + scaleOut(tween(90), targetScale = 0.86f))
            },
            label = "status-seg-text",
        ) { currentLabel ->
            Text(
                text = currentLabel,
                style = MiuixTheme.textStyles.footnote2.copy(
                    fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                ),
                color = MiuixTheme.colorScheme.onSurface,
                maxLines = 1,
            )
        }
    }
}

private val WorkflowMode.compactLabel: String
    get() = when (this) {
        WorkflowMode.CHAT -> "对话"
        WorkflowMode.PLAN -> "计划"
        WorkflowMode.GOAL -> "目标"
    }

private val WorkflowMode.badgeGlyph: String
    get() = when (this) {
        WorkflowMode.CHAT -> "聊"
        WorkflowMode.PLAN -> "划"
        WorkflowMode.GOAL -> "标"
    }

private val AgentPermissionMode.compactLabel: String
    get() = when (this) {
        AgentPermissionMode.FULL_ACCESS -> "全权"
        AgentPermissionMode.SMART_APPROVAL -> "智能"
        AgentPermissionMode.MANUAL_APPROVAL -> "审慎"
    }

private val AgentPermissionMode.badgeGlyph: String
    get() = when (this) {
        AgentPermissionMode.FULL_ACCESS -> "全"
        AgentPermissionMode.SMART_APPROVAL -> "智"
        AgentPermissionMode.MANUAL_APPROVAL -> "审"
    }

private val WorkflowMode.accent: Color
    get() = when (this) {
        WorkflowMode.CHAT -> ChatModeAccent
        WorkflowMode.PLAN -> PlanModeAccent
        WorkflowMode.GOAL -> GoalModeAccent
    }

private val AgentPermissionMode.accent: Color
    get() = when (this) {
        AgentPermissionMode.FULL_ACCESS -> FullAccessAccent
        AgentPermissionMode.SMART_APPROVAL -> SmartApprovalAccent
        AgentPermissionMode.MANUAL_APPROVAL -> ManualApprovalAccent
    }

private val WorkflowMode.popupSummary: String
    get() = when (this) {
        WorkflowMode.CHAT -> "直接交流与执行"
        WorkflowMode.PLAN -> "先列清单，再按步骤执行"
        WorkflowMode.GOAL -> "按验收条件持续推进"
    }

private val AgentPermissionMode.popupSummary: String
    get() = when (this) {
        AgentPermissionMode.FULL_ACCESS -> "常规操作自动执行"
        AgentPermissionMode.SMART_APPROVAL -> "高风险操作转人工确认"
        AgentPermissionMode.MANUAL_APPROVAL -> "写入与敏感操作先确认"
    }

private val AgentPermissionMode.settingsLabel: String
    get() = when (this) {
        AgentPermissionMode.FULL_ACCESS -> "完全访问"
        AgentPermissionMode.SMART_APPROVAL -> "智能审批"
        AgentPermissionMode.MANUAL_APPROVAL -> "手动审批"
    }

/**
 * Agent 输入器始终保持同一空间结构，聚焦、输入和执行过程只改变状态，不搬动操作入口。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun AgentChatInputBar(
    input: String,
    modelPickerState: AgentModelPickerUiState,
    isCompacting: Boolean,
    contextUsage: AgentContextUsageUi,
    showContextUsage: Boolean,
    isStreaming: Boolean,
    reasoningEffort: ReasoningEffort,
    workflowMode: WorkflowMode = WorkflowMode.CHAT,
    selectedSkillIds: List<String> = emptyList(),
    availableSkills: List<io.github.mangi.nexo.ui.model.SkillChoiceUi> = emptyList(),
    onSelectedSkillIdsChange: (List<String>) -> Unit = {},
    skillChoicesLoading: Boolean = false,
    skillChoicesLoadFailed: Boolean = false,
    onRetrySkillChoices: () -> Unit = {},
    availableReasoningEfforts: List<ReasoningEffort>,
    pendingImages: List<PendingImageUi>,
    pendingFileReferences: List<PendingFileReferenceUi>,
    queuedMessages: List<QueuedMessageUi> = emptyList(),
    inputSyncVersion: Int = 0,
    onInputSyncApplied: (Int, String) -> Unit = { _, _ -> },
    focusInputOnSync: Boolean = true,
    isEditingMessage: Boolean,
    editHasLaterTurns: Boolean,
    preserveFollowingMessages: Boolean,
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
    onCancelMessageEdit: () -> Unit,
    onNewConversation: () -> Unit = {},
    onOpenMcp: (() -> Unit)? = null,
    onOpenTools: (() -> Unit)? = null,
    onOpenSettings: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val keyboard = LocalSoftwareKeyboardController.current
    val hapticFeedback = LocalHapticFeedback.current
    val focusRequester = remember { FocusRequester() }
    val draftEditor = rememberConversationEditor(initialText = if (isEditingMessage) "" else input)
    val draftStatus by draftEditor.status.collectAsState()
    // Editing a historical message never overwrites the unsent draft for this conversation.
    val editFieldState = rememberTextFieldState(initialText = input)
    val textFieldState = if (isEditingMessage) editFieldState else draftEditor.field
    val speechSettings by remember { SpeechSettingsRepository.settingsFlow() }.collectAsState(initial = null)
    val recognitionEnabled = speechSettings?.recognitionEnabled == true
    val recognitionReadiness by rememberSpeechReadiness(speechSettings)
    val permissionMode by AgentPermissionPolicy.modeFlow()
        .collectAsState(initial = AgentPermissionMode.SMART_APPROVAL)
    val settingsScope = rememberCoroutineScope()
    var showSessionControls by remember { mutableStateOf(false) }
    var voicePanelOpen by remember { mutableStateOf(false) }
    val speechInsertion = remember(textFieldState) { SpeechDraftInsertion(textFieldState) }
    val dictation = rememberSpeechInput(onPreview = { preview ->
        if (speechInsertion.update(preview) && !isEditingMessage) draftEditor.onUserEdit()
    }) { recognized ->
        if (speechInsertion.commit(recognized) && !isEditingMessage) draftEditor.onUserEdit()
    }
    val context = LocalContext.current
    val holdVoice = remember(draftEditor) { ComposerVoiceGestureState() }
    var voiceDelivery by remember(draftEditor) { mutableStateOf<Job?>(null) }
    val submitVoice by rememberUpdatedState(onSubmit)
    val currentDraftReady by rememberUpdatedState(draftStatus != ConversationDraftStatus.LOADING && draftStatus != ConversationDraftStatus.LOAD_FAILED)
    fun cancelHeldVoice() {
        holdVoice.capture?.cancel()
        holdVoice.capture = null
        holdVoice.throwFrom = null
        holdVoice.transcribing = false
        voiceDelivery?.cancel()
        voiceDelivery = null
    }
    SpeechLifecycle(::cancelHeldVoice)
    DisposableEffect(holdVoice) { onDispose { cancelHeldVoice() } }
    fun voiceMessage(text: String) = Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
    fun startHeldVoice(): Boolean {
        if (voiceDelivery?.isActive == true || voicePanelOpen || dictation.state.value.active || NotebookRecording.state.value.active) return false
        DshMediaController.stopForInput(context)
        holdVoice.pointer.value = Offset.Zero
        holdVoice.throwFrom = null
        if (!recognitionReadiness.ready && recognitionReadiness.label != "正在检查配置") voiceMessage("识别不可用 · 上滑可保存录音")
        holdVoice.capture = ComposerVoiceCapture(context)
        return true
    }
    fun releaseHeldVoice(destination: ComposerVoiceDestination, point: Offset) {
        val capture = holdVoice.capture ?: return
        holdVoice.capture = null
        val toNotebook = destination == ComposerVoiceDestination.NOTEBOOK
        capture.stop()
        if (toNotebook) holdVoice.throwFrom = point else holdVoice.transcribing = true
        // Once the notebook drop has been accepted, persist it even if the composer is closed mid-flight.
        val start = if (toNotebook) CoroutineStart.UNDISPATCHED else CoroutineStart.DEFAULT
        voiceDelivery = settingsScope.launch(start = start) {
            try {
                if (toNotebook) {
                    val saved = withContext(NonCancellable + Dispatchers.IO) {
                        val pcm = capture.finish()
                        if (pcm.isEmpty()) false else { NotebookRepository(context).saveComposerRecording(pcm); true }
                    }
                    voiceMessage(if (saved) "语音已记入笔记" else "没有录到声音，请按住后再说话")
                } else {
                    val pcm = capture.finish()
                    if (pcm.isEmpty()) { voiceMessage("没有录到声音，请按住后再说话"); return@launch }
                    val text = transcribeComposerSpeech(context, pcm)
                    if (!currentDraftReady || !submitVoice(text)) {
                        // The user may already have typed a draft; keep it when sending is rejected.
                        if (currentDraftReady) {
                            val previous = draftEditor.field.text.toString()
                            draftEditor.replace(listOf(previous, text).filter { it.isNotBlank() }.joinToString("\n"))
                            draftEditor.persistNow()
                        }
                        voiceMessage(if (currentDraftReady) "未发出，转写已放入输入框" else "会话未就绪，语音未发送")
                    }
                }
            } catch (_: TimeoutCancellationException) {
                voiceMessage("语音处理超时，请重试")
            } catch (error: CancellationException) {
                throw error
            } catch (error: io.github.mangi.nexo.agent.voice.SpeechFailure) {
                voiceMessage(error.userMessage)
            } catch (_: Exception) {
                voiceMessage(if (toNotebook) "语音未能保存，请检查记事本后重试" else "语音未能发送，请检查识别设置后重试")
            } finally {
                capture.cancel()
                if (voiceDelivery === coroutineContext[Job]) {
                    voiceDelivery = null
                    holdVoice.transcribing = false
                }
            }
        }
    }
    val startDictation = { speechInsertion.detach(); speechInsertion.begin(); voicePanelOpen = true }
    val finishDictation = {
        voicePanelOpen = false
        if (dictation.state.value.active) dictation.finish() else speechInsertion.detach()
    }
    val cancelDictation = { voicePanelOpen = false; dictation.cancel(); speechInsertion.cancel() }
    LaunchedEffect(isEditingMessage, recognitionEnabled, inputSyncVersion) { cancelDictation(); cancelHeldVoice() }
    DisposableEffect(dictation, speechInsertion) {
        onDispose { dictation.cancel(); speechInsertion.cancel() }
    }
    var syncedVersion by remember { mutableIntStateOf(inputSyncVersion) }
    val draftReady = isEditingMessage || draftStatus == ConversationDraftStatus.READY || draftStatus == ConversationDraftStatus.SAVE_FAILED
    val skillSelectionCallback by androidx.compose.runtime.rememberUpdatedState(onSelectedSkillIdsChange)
    LaunchedEffect(textFieldState, draftReady, availableSkills, selectedSkillIds, isEditingMessage) {
        if (!draftReady || isEditingMessage || availableSkills.isEmpty()) return@LaunchedEffect
        val codec = io.github.mangi.nexo.agent.model.AgentInvocationReferences
        val references = codec.parse(textFieldState.text)
        val missing = availableSkills.filter { skill -> skill.id in selectedSkillIds && references.none { it.isSkill && it.id == skill.id } }
        if (missing.isNotEmpty()) {
            textFieldState.edit {
                missing.forEach { skill -> append(" " + codec.token("Skill", skill.id, skill.name) + " ") }
            }
            draftEditor.onUserEdit()
        }
        var previous = codec.parse(textFieldState.text).filter { it.isSkill }.mapNotNull { it.id }.toSet()
        androidx.compose.runtime.snapshotFlow { textFieldState.text.toString() }.collect { text ->
            val current = codec.parse(text).filter { it.isSkill }.mapNotNull { it.id }.toSet()
            val removed = previous - current
            if (removed.isNotEmpty()) skillSelectionCallback(selectedSkillIds.filterNot { it in removed })
            previous = current
        }
    }
    val canSend = draftReady && (textFieldState.text.isNotBlank() ||
        pendingImages.isNotEmpty() ||
        pendingFileReferences.isNotEmpty())
    val density = LocalDensity.current
    val statusBarTopPx = WindowInsets.statusBars.getTop(density)
    var popupAnchorY by remember { mutableIntStateOf(0) }
    val thinkingPopupMaxHeight = with(density) {
        (popupAnchorY - statusBarTopPx).coerceAtLeast(0).toDp()
    }.minus(ChatInputPopupMargin * 2)
        .coerceAtLeast(ListPopupDefaults.MinPopupHeight)

    LaunchedEffect(isEditingMessage, inputSyncVersion) {
        // 编辑态与排队消息撤回由外部业务状态驱动；普通输入只保留在本地，避免每个字符把聊天舞台
        // 的消息流、滚动和 Markdown 一起带入重组。
        val versionChanged = inputSyncVersion != syncedVersion
        if (isEditingMessage) editFieldState.setTextAndPlaceCursorAtEnd(input)
        else if (versionChanged) draftEditor.replace(input)
        if (isEditingMessage || (versionChanged && input.isNotEmpty() && focusInputOnSync)) {
            focusRequester.requestFocus()
            keyboard?.show()
        }
        syncedVersion = inputSyncVersion
        if (!isEditingMessage) {
            // Transfer external input once. A later remount restores the newer local draft instead
            // of replaying stale share/recall text kept in the business model.
            draftEditor.persistNow()
            onInputSyncApplied(inputSyncVersion, input)
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth(),
    ) {
        if (!isEditingMessage) ConversationDraftFeedback(draftEditor)
        if (!isEditingMessage) io.github.mangi.nexo.ui.screens.capability.DshComposerPlugins(generating = isStreaming || isCompacting)
        if (!isEditingMessage) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .onGloballyPositioned { coordinates ->
                        popupAnchorY = coordinates.positionInWindow().y.roundToInt()
                    }
                    .padding(start = 4.dp, end = 4.dp, bottom = 6.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                AgentSessionStatusStrip(
                    mode = workflowMode,
                    permissionMode = permissionMode,
                    enabled = !isStreaming,
                    onModeClick = {
                        keyboard?.hide()
                        showSessionControls = true
                    },
                    onPermissionClick = {
                        keyboard?.hide()
                        showSessionControls = true
                    },
                )
                AgentNewConversationFloatingButton(
                    onClick = { if (holdVoice.capture == null && voiceDelivery?.isActive != true) onNewConversation() },
                    gestureState = holdVoice,
                    availableRisePx = popupAnchorY - statusBarTopPx,
                    onStart = ::startHeldVoice,
                    onRelease = ::releaseHeldVoice,
                    onCancel = ::cancelHeldVoice,
                    modifier = Modifier.align(Alignment.Center),
                )
            }
        }
        if (recognitionEnabled) {
            SpeechDictationOverlay(dictation, voicePanelOpen, startDictation, cancelDictation, finishDictation)
        }
        AnimatedVisibility(
            visible = queuedMessages.isNotEmpty(),
            enter = fadeIn(tween(160)) + expandVertically(
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMediumLow,
                ),
                expandFrom = Alignment.Bottom,
            ),
            exit = fadeOut(tween(100)) + shrinkVertically(tween(150)),
        ) {
            AgentChatQueueStrip(
                queuedMessages = queuedMessages,
                isStreaming = isStreaming,
                onSteer = onSteerQueuedMessage,
                onRecall = { id -> onRecallQueuedMessage(id, textFieldState.text.toString()) },
                onRemove = onRemoveQueuedMessage,
                modifier = Modifier.padding(bottom = 8.dp),
            )
        }
        AnimatedVisibility(
            visible = pendingFileReferences.isNotEmpty(),
            enter = fadeIn(tween(180)) + expandVertically(
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMediumLow,
                ),
                expandFrom = Alignment.Bottom,
            ),
            exit = fadeOut(tween(120)) + shrinkVertically(
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMedium,
                ),
                shrinkTowards = Alignment.Bottom,
            ),
        ) {
            PendingFileReferenceStrip(
                references = pendingFileReferences,
                onRemoveReference = onRemoveFileReference,
                modifier = Modifier.padding(bottom = 8.dp),
            )
        }

        AnimatedVisibility(
            visible = pendingImages.isNotEmpty(),
            enter = fadeIn(tween(180)) + expandVertically(
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMediumLow,
                ),
                expandFrom = Alignment.Bottom,
            ),
            exit = fadeOut(tween(120)) + shrinkVertically(
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMedium,
                ),
                shrinkTowards = Alignment.Bottom,
            ),
        ) {
            PendingImageStrip(
                images = pendingImages,
                onRemoveImage = onRemoveImage,
                modifier = Modifier.padding(bottom = 8.dp),
            )
        }

        AnimatedVisibility(
            visible = isEditingMessage,
            enter = fadeIn(tween(160)),
            exit = fadeOut(tween(100)) + shrinkVertically(tween(140)),
        ) {
            Text(
                text = if (preserveFollowingMessages) {
                    stringResource(R.string.chat_edit_preserve_following)
                } else if (editHasLaterTurns) {
                    stringResource(R.string.chat_edit_replace_later)
                } else {
                    stringResource(R.string.chat_edit_replace_message)
                },
                style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                // 与输入框内正文同一起点（容器 10dp + 文本 8dp）。
                modifier = Modifier.padding(start = 18.dp, end = 18.dp, bottom = 8.dp),
            )
        }

        val plugin2Nav = io.github.mangi.nexo.ui.screens.plugin2.LocalPlugin2Navigator.current
        if (plugin2Nav != null) {
            io.github.mangi.nexo.ui.screens.plugin2.Plugin2SlashCommandBar(
                inputText = textFieldState.text.toString(),
                onSelectCommand = { entry ->
                    val raw = textFieldState.text.toString().trimStart()
                    val trailingArgs = raw.substringAfter(' ', "").trim()
                    val cmd = entry.command
                    if (cmd.prompt != null) {
                        val combined = if (trailingArgs.isNotEmpty()) "${cmd.prompt}\n$trailingArgs" else cmd.prompt
                        textFieldState.edit { replace(0, length, combined) }
                        if (!isEditingMessage) draftEditor.onUserEdit()
                    } else if (cmd.handler != null) {
                        settingsScope.launch {
                            runCatching {
                                io.github.mangi.nexo.agent.plugin2.Plugin2RuntimeManager.get(context)
                                    .invokeHandler(entry.plugin.id, cmd.handler, org.json.JSONObject().put("args", trailingArgs))
                            }.onSuccess { out ->
                                val msg = out.optString("prompt").ifBlank { out.optString("text", "") }
                                if (msg.isNotBlank()) {
                                    textFieldState.edit { replace(0, length, msg) }
                                    if (!isEditingMessage) draftEditor.onUserEdit()
                                }
                            }.onFailure { err ->
                                Toast.makeText(context, err.message ?: "命令执行失败", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                },
            )
            io.github.mangi.nexo.ui.screens.plugin2.Plugin2ComposerQuickBar(
                onOpenPluginPage = { pluginId, pagePath, title ->
                    plugin2Nav(io.github.mangi.nexo.ui.navigation.AppRoute.Plugin2Page(pluginId, pagePath, title))
                },
                onFillPrompt = { prompt ->
                    textFieldState.edit { replace(0, length, prompt) }
                    if (!isEditingMessage) draftEditor.onUserEdit()
                },
            )
        }

        Box(modifier = Modifier.fillMaxWidth()) {
            val glass = LocalNexoDesignTokens.current.skin.isGlass
            ConversationComposerSurface {
                val character = LocalRoleplayChat.current
                ConversationTextEditor(
                    state = textFieldState,
                    onUserEdit = {
                        // IME edits take over the visible transcript; do not mutate the field
                        // recursively from inside its InputTransformation.
                        if (dictation.state.value.active || voicePanelOpen) {
                            speechInsertion.detach()
                            dictation.cancel()
                            voicePanelOpen = false
                        }
                        if (!isEditingMessage) draftEditor.onUserEdit()
                    },
                    placeholder = when {
                        character != null && isStreaming -> stringResource(R.string.chat_character_typing, character.characterName)
                        character != null -> stringResource(R.string.chat_character_input_hint, character.characterName)
                        isStreaming -> stringResource(R.string.chat_nexo_working)
                        else -> stringResource(R.string.chat_input_hint)
                    },
                    focusRequester = focusRequester,
                    modifier = Modifier.fillMaxWidth(),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                        if (isEditingMessage) {
                            NexoGlassIconButton(
                                onClick = onCancelMessageEdit,
                                modifier = Modifier.padding(end = 4.dp),
                                size = 36.dp,
                                elevated = false,
                            ) {
                                NexoSculptedIcon(
                                    icon = Icons.Rounded.Close,
                                    contentDescription = stringResource(R.string.ui_cancel_edit_c698df),
                                    size = ChatInputActionIconSize,
                                    tint = MiuixTheme.colorScheme.onSurface,
                                )
                            }
                        } else {
                            AgentAttachmentPickerButton(
                                popupAnchorTopPx = popupAnchorY,
                                popupMaxHeight = thinkingPopupMaxHeight,
                                onAttachImage = onAttachImage,
                                onAttachFiles = onAttachFiles,
                                onAttachFolder = onAttachFolder,
                                onAttachFilePath = onAttachFilePath,
                                onInsertText = { reference ->
                                    val current = textFieldState.text.toString()
                                    val range = textFieldState.selection
                                    val needsSpace = range.min > 0 &&
                                        !current[range.min - 1].isWhitespace()
                                    val insertion = (if (needsSpace) " " else "") + reference
                                    textFieldState.edit {
                                        replace(range.min, range.max, insertion)
                                        selection = TextRange(range.min + insertion.length)
                                    }
                                    if (!isEditingMessage) draftEditor.onUserEdit()
                                },
                                availableSkills = availableSkills,
                                onRemoveReference = { kind, id ->
                                    val references = io.github.mangi.nexo.agent.model.AgentInvocationReferences.parse(textFieldState.text)
                                    textFieldState.edit {
                                        references.filter { it.kind == kind && it.id == id }.asReversed().forEach { ref ->
                                            replace(ref.start, ref.end, "")
                                        }
                                    }
                                    if (!isEditingMessage) draftEditor.onUserEdit()
                                },
                                selectedSkillIds = selectedSkillIds,
                                onSelectedSkillIdsChange = onSelectedSkillIdsChange,
                                skillChoicesLoading = skillChoicesLoading,
                                skillChoicesLoadFailed = skillChoicesLoadFailed,
                                onRetrySkillChoices = onRetrySkillChoices,
                                onOpenMcp = onOpenMcp,
                                onOpenTools = onOpenTools,
                            )

                            if (onOpenSettings != null) {
                                val sliderShift by animateFloatAsState(
                                    targetValue = if (showSessionControls) 1f else 0f,
                                    animationSpec = NexoMotion.jellyBounceSpring(),
                                    label = "controls-slider-shift",
                                )
                                NexoGlassIconButton(
                                    onClick = {
                                        keyboard?.hide()
                                        showSessionControls = !showSessionControls
                                    },
                                    modifier = Modifier.padding(end = 4.dp),
                                    size = 36.dp,
                                    selected = showSessionControls,
                                    elevated = showSessionControls,
                                    shadowElevation = if (showSessionControls) 1.dp else 0.dp,
                                ) {
                                    ComposerAnimatedControlsGlyph(
                                        progress = sliderShift,
                                        tint = if (showSessionControls) {
                                            MiuixTheme.colorScheme.primary
                                        } else {
                                            MiuixTheme.colorScheme.onSurface
                                        },
                                    )
                                }
                            }

                            if (availableReasoningEfforts.isNotEmpty()) {
                                ThinkingEffortChip(
                                    effort = reasoningEffort,
                                    options = availableReasoningEfforts,
                                    enabled = !isStreaming,
                                    popupAnchorTopPx = popupAnchorY,
                                    popupMaxHeight = thinkingPopupMaxHeight,
                                    onEffortChange = onReasoningEffortChange,
                                )
                            }
                        }

                        Spacer(modifier = Modifier.weight(1f))

                        if (showContextUsage) {
                            AgentContextUsageButton(
                                usage = contextUsage,
                                popupAnchorTopPx = popupAnchorY,
                                popupMaxHeight = thinkingPopupMaxHeight,
                                isCompacting = isCompacting,
                                onCompact = onCompactContext,
                                onConfigure = onConfigureContextBudget,
                                canCompact = canCompactContext && !isStreaming,
                            )

                        }

                        if (recognitionEnabled) {
                            SpeechDictationButton(dictation, enabled = !isCompacting && draftReady && holdVoice.capture == null && voiceDelivery?.isActive != true,
                                onStart = startDictation, onFinish = finishDictation)
                        }

                        AgentModelPickerButton(
                            state = modelPickerState,
                            isStreaming = isStreaming,
                            onModelSelected = onModelSelected,
                        )

                        val showStreamingSend = isStreaming && !isCompacting && canSend
                        val submitCurrentDraft: (Boolean) -> Unit = { interrupt ->
                            if (canSend) {
                                voicePanelOpen = false
                                speechInsertion.detach()
                                dictation.cancel()
                                val submitted = if (isEditingMessage) null else draftEditor.snapshot()
                                val submittedText = textFieldState.text.toString()
                                val accepted = if (interrupt) onInterruptAndSubmit(submittedText) else onSubmit(submittedText)
                                if (accepted) {
                                    if (submitted != null) draftEditor.clearSubmitted(submitted)
                                    else if (textFieldState.text.toString() == submittedText) textFieldState.clearText()
                                }
                            }
                        }

                        AnimatedVisibility(
                            visible = showStreamingSend,
                            enter = fadeIn(tween(140)) + scaleIn(tween(160), initialScale = 0.78f) + expandHorizontally(tween(160)),
                            exit = fadeOut(tween(100)) + scaleOut(tween(120), targetScale = 0.78f) + shrinkHorizontally(tween(140)),
                        ) {
                            NexoGlassIconButton(
                                onClick = onStop,
                                modifier = Modifier.padding(end = 4.dp),
                                size = 36.dp,
                                elevated = false,
                            ) {
                                NexoSculptedIcon(
                                    icon = Icons.Rounded.Stop,
                                    contentDescription = stringResource(R.string.chat_stop),
                                    size = 15.dp,
                                    tint = MiuixTheme.colorScheme.onSurface,
                                )
                            }
                        }
                        var showSubmitChoices by remember { mutableStateOf(false) }
                        LaunchedEffect(showStreamingSend) { if (!showStreamingSend) showSubmitChoices = false }
                        val showPrimaryStop = isStreaming && !showStreamingSend
                        val sendColors = MiuixTheme.colorScheme
                        val sendDark = sendColors.surface.luminance() < 0.42f
                        // 当草稿由空变为可发送时触发一次 Q 弹充能跳起
                        val sendReadyPop = remember { androidx.compose.animation.core.Animatable(1f) }
                        var prevCanSend by remember { mutableStateOf(canSend) }
                        LaunchedEffect(canSend) {
                            if (canSend && !prevCanSend) {
                                sendReadyPop.snapTo(0.82f)
                                sendReadyPop.animateTo(1f, NexoMotion.jellyBounceSpring())
                            }
                            prevCanSend = canSend
                        }
                        val sendBrush = when {
                            showPrimaryStop -> Brush.verticalGradient(
                                listOf(Color(0xFF333946), Color(0xFF191C24)),
                            )
                            canSend -> Brush.verticalGradient(
                                listOf(
                                    sendColors.primary.copy(alpha = 0.96f),
                                    sendColors.primary,
                                ),
                            )
                            else -> Brush.verticalGradient(
                                listOf(
                                    if (sendDark) Color(0xFF282B34) else Color(0xFFEDF0F5),
                                    if (sendDark) Color(0xFF1E2027) else Color(0xFFE2E5EC),
                                ),
                            )
                        }
                        val sendInteraction = remember { MutableInteractionSource() }
                        Box(contentAlignment = Alignment.TopEnd) {
                            Box(
                                modifier = Modifier
                                    .size(ChatInputActionSize)
                                    .nexoPressScale(
                                        interactionSource = sendInteraction,
                                        enabled = isStreaming || canSend,
                                        pressedScale = 0.84f,
                                        label = "composer-send",
                                    )
                                    .graphicsLayer {
                                        val pop = sendReadyPop.value
                                        scaleX = pop
                                        scaleY = pop
                                    }
                                    .clip(CircleShape)
                                    .combinedClickable(
                                        interactionSource = sendInteraction,
                                        indication = null,
                                        enabled = isStreaming || canSend,
                                        onClick = {
                                            when {
                                                showPrimaryStop -> onStop()
                                                showStreamingSend -> showSubmitChoices = true
                                                else -> submitCurrentDraft(false)
                                            }
                                        },
                                        onLongClick = if (showStreamingSend) {
                                            {
                                                hapticFeedback.performHapticFeedback(HapticFeedbackType.LongPress)
                                                showSubmitChoices = true
                                            }
                                        } else null,
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                            Box(
                                modifier = Modifier
                                    .size(SendButtonVisualSize)
                                    .clip(CircleShape)
                                    .dropShadow(
                                        shape = CircleShape,
                                        shadow = Shadow(
                                            radius = if (canSend || showPrimaryStop) 8.dp else 3.dp,
                                            color = if (canSend && !showPrimaryStop) MiuixTheme.colorScheme.primary else Color.Black,
                                            alpha = if (canSend) 0.28f else if (showPrimaryStop) 0.20f else 0.05f,
                                        ),
                                    )
                                    .background(sendBrush)
                                    .border(
                                        width = 0.80.dp,
                                        brush = Brush.verticalGradient(
                                            listOf(
                                                Color.White.copy(alpha = if (canSend) 0.62f else if (sendDark) 0.26f else 0.92f),
                                                if (canSend) Color.White.copy(alpha = 0.16f) else if (sendDark) Color.Black.copy(alpha = 0.45f) else Color(0xFF0F172A).copy(alpha = 0.12f),
                                            ),
                                        ),
                                        shape = CircleShape,
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .matchParentSize()
                                        .background(
                                            Brush.verticalGradient(
                                                listOf(
                                                    Color.White.copy(alpha = if (canSend) 0.28f else 0.12f),
                                                    Color.Transparent,
                                                    Color.Black.copy(alpha = if (canSend) 0.08f else 0.02f),
                                                ),
                                            ),
                                        ),
                                )
                                AnimatedContent(
                                    targetState = showPrimaryStop,
                                    transitionSpec = {
                                        (fadeIn(tween(130)) + scaleIn(NexoMotion.jellyBounceSpring(), initialScale = 0.62f))
                                            .togetherWith(
                                                fadeOut(tween(90)) +
                                                    scaleOut(tween(110), targetScale = 0.68f)
                                            )
                                    },
                                    label = "send_stop_icon",
                                ) { stopIcon ->
                                    if (stopIcon) {
                                        Box(
                                            modifier = Modifier
                                                .size(12.dp)
                                                .clip(smoothShape(3.5.dp))
                                                .background(MiuixTheme.colorScheme.surface),
                                                contentAlignment = Alignment.Center,
                                        ) {
                                            Box(
                                                modifier = Modifier.semantics {
                                                    contentDescription = context.getString(R.string.chat_stop)
                                                },
                                            )
                                        }
                                    } else {
                                        Icon(
                                            imageVector = ConversationActionIcons.SendArrow,
                                            contentDescription = when {
                                                isEditingMessage && preserveFollowingMessages -> stringResource(R.string.chat_save_message)
                                                showStreamingSend -> stringResource(R.string.chat_queue_send)
                                                else -> stringResource(R.string.chat_send)
                                            },
                                            modifier = Modifier.size(SendIconSize),
                                            tint = if (canSend) MiuixTheme.colorScheme.onPrimary else MiuixTheme.colorScheme.onSurfaceVariantActions,
                                        )
                                    }
                                }
                            }
                            }
                            WindowListPopup(
                                show = showStreamingSend && showSubmitChoices && popupAnchorY > 0,
                                onDismissRequest = { showSubmitChoices = false },
                                popupPositionProvider = remember(popupAnchorY) { InputPopupPositionProvider(popupAnchorY) },
                                alignment = PopupPositionProvider.Align.TopStart,
                            ) {
                                ListPopupColumn {
                                    DropdownImpl(text = stringResource(R.string.chat_queue_send), optionSize = 2,
                                        isSelected = false, index = 0, onSelectedIndexChange = {
                                        showSubmitChoices = false; submitCurrentDraft(false)
                                    })
                                    DropdownImpl(text = stringResource(R.string.chat_interrupt_send), optionSize = 2,
                                        isSelected = false, index = 1, onSelectedIndexChange = {
                                        showSubmitChoices = false; submitCurrentDraft(true)
                                    })
                                }
                            }
                        }
                }
            }
        }
    }

    SessionControlsPopup(
        show = showSessionControls,
        directMediaSubject = LocalConversationSubject.current,
        workflowMode = workflowMode,
        permissionMode = permissionMode,
        enabled = !isStreaming,
        popupAnchorTopPx = popupAnchorY,
        popupMaxHeight = thinkingPopupMaxHeight,
        onWorkflowModeChange = onWorkflowModeChange,
        onPermissionModeChange = { mode ->
            settingsScope.launch { AgentPermissionPolicy.setMode(mode) }
        },
        onDismiss = { showSessionControls = false },
        onDirectMedia = onDirectMedia?.let { submit -> { action ->
            val submitted = draftEditor.snapshot()
            if (submit(textFieldState.text.toString(), action)) {
                if (action !is Action.Status) draftEditor.clearSubmitted(submitted)
                showSessionControls = false
            }
        } },
        canQueryDirectMedia = draftReady && !isEditingMessage && !isCompacting && !isStreaming,
        canDirectGenerate = draftReady && !isEditingMessage && !isCompacting && !isStreaming &&
            pendingImages.isEmpty() && pendingFileReferences.isEmpty() && textFieldState.text.isNotBlank(),
    )
}

@Composable
private fun AgentNewConversationFloatingButton(
    onClick: () -> Unit,
    gestureState: ComposerVoiceGestureState,
    availableRisePx: Int,
    onStart: () -> Boolean,
    onRelease: (ComposerVoiceDestination, Offset) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MiuixTheme.colorScheme
    val label = stringResource(R.string.action_new_conversation_pill)
    val density = LocalDensity.current
    val target = with(density) {
        ComposerVoiceDropTarget((availableRisePx - 46.dp.toPx()).coerceIn(76.dp.toPx(), 150.dp.toPx()),
            radius = 53.dp.toPx(), flickSpeed = 720.dp.toPx())
    }
    var pressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = when {
            gestureState.capture != null -> 1.05f
            gestureState.throwFrom != null -> 0.94f
            pressed -> 0.90f
            else -> 1f
        },
        animationSpec = if (pressed) NexoMotion.downPressSpring() else NexoMotion.jellyBounceSpring(),
        label = "conversation-pill-press",
    )
    val translateY by animateFloatAsState(
        targetValue = if (pressed) 1.5f else 0f,
        animationSpec = if (pressed) NexoMotion.downPressSpring() else NexoMotion.releaseBounceSpring(),
        label = "conversation-pill-y",
    )
    val haptics = LocalHapticFeedback.current
    Box(modifier) {
        Row(
            modifier = Modifier
                .widthIn(min = 108.dp, max = 152.dp)
                .height(34.dp)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationY = translateY * density.density
                }
                .nexoControlSurface(
                    cornerRadius = 17.dp,
                    accent = colors.primary,
                    elevated = true,
                    selected = gestureState.capture != null,
                    pressed = pressed,
                    shadowElevation = 1.5.dp,
                )
                .semantics(mergeDescendants = true) {
                    contentDescription = label
                    role = Role.Button
                    onClick { onClick(); true }
                }
                .onKeyEvent { event ->
                    if (event.key != Key.Enter && event.key != Key.Spacebar && event.key != Key.DirectionCenter) false
                    else { if (event.type == KeyEventType.KeyUp) onClick(); true }
                }
                .focusable()
                .composerVoiceGesture(target, onClick, { pressed = it }, onStart,
                    onMove = { point ->
                        if (target.contains(point) && !target.contains(gestureState.pointer.value)) {
                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        }
                        gestureState.pointer.value = point
                    }, onRelease = onRelease, onCancel = onCancel)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            NexoSculptedIcon(ConversationActionIcons.NewChat, null, size = 16.dp, tint = colors.primary)
            Spacer(modifier = Modifier.width(6.dp))
            Text(label, style = MiuixTheme.textStyles.footnote1, color = colors.onSurface,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        ComposerVoiceDropOverlay(gestureState, target) { gestureState.throwFrom = null }
    }
}

@Composable
private fun SessionControlsPopup(
    show: Boolean,
    workflowMode: WorkflowMode,
    permissionMode: AgentPermissionMode,
    enabled: Boolean,
    popupAnchorTopPx: Int,
    popupMaxHeight: Dp,
    onWorkflowModeChange: (WorkflowMode) -> Unit,
    onPermissionModeChange: (AgentPermissionMode) -> Unit,
    onDismiss: () -> Unit,
    canDirectGenerate: Boolean,
    canQueryDirectMedia: Boolean,
    onDirectMedia: ((Action) -> Unit)?,
    directMediaSubject: ConversationSubject?,
) {
    ComposerPopup(
        show = show,
        anchorTopPx = popupAnchorTopPx,
        onDismiss = onDismiss,
        maxHeight = popupMaxHeight,
        opaqueSurface = false,
    ) {
        Column(
            modifier = Modifier
                .width(ChatInputPopupWidth)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 34.dp)
                    .padding(start = 6.dp, end = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "运行与审批",
                    style = MiuixTheme.textStyles.headline2,
                    color = MiuixTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                NexoGlassIconButton(
                    onClick = onDismiss,
                    size = 28.dp,
                    elevated = false,
                ) {
                    NexoSculptedIcon(
                        icon = Icons.Rounded.Close,
                        contentDescription = "关闭会话设置",
                        size = 15.dp,
                        tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
            }
            SessionPopupSectionLabel("运行模式", workflowMode.accent)
            listOf(WorkflowMode.CHAT, WorkflowMode.PLAN, WorkflowMode.GOAL).forEach { option ->
                SessionPopupOption(
                    initial = option.badgeGlyph,
                    title = option.title,
                    summary = option.popupSummary,
                    selected = workflowMode == option,
                    accent = option.accent,
                    enabled = enabled,
                    onClick = {
                        val next = if (option == WorkflowMode.GOAL && workflowMode == WorkflowMode.GOAL) {
                            WorkflowMode.CHAT
                        } else {
                            option
                        }
                        onWorkflowModeChange(next)
                    },
                )
            }
            SessionPopupSectionLabel("审批权限", permissionMode.accent)
            AgentPermissionMode.entries.forEach { option ->
                SessionPopupOption(
                    initial = option.badgeGlyph,
                    title = option.settingsLabel,
                    summary = option.popupSummary,
                    selected = permissionMode == option,
                    accent = option.accent,
                    enabled = enabled,
                    onClick = { onPermissionModeChange(option) },
                )
            }
        }
    }
}

private enum class ComposerMediaAction { Generate, Edit, TextVideo, ImageVideo, Music, Speech, Status }

/** Shared direct choices inside chat and meeting composer menus. No model role is modified. */
@Composable
internal fun DirectMediaOptions(subject: ConversationSubject?, canGenerate: Boolean, canQuery: Boolean,
    onSubmit: (Action) -> Unit) {
    var option by remember(subject) { mutableStateOf<ComposerMediaAction?>(null) }
    val persistedSubject = subject?.takeUnless { it.kind == ConversationSubject.Kind.NEW_CHAT }
    val settings by remember { CloudToolsSettingsRepository.settingsFlow() }.collectAsState(initial = null)
    val accent = WorkflowMode.CHAT.accent
    val videoEnabled = settings?.let { it.enabled && it.routes[RuntimeDirectMediaActions.VIDEO]?.enabled != false } == true
    val videoProviders by remember { ProviderRepository.providersFlow() }.collectAsState(initial = emptyList())
    val textVideo = remember(videoProviders) { OnlineVideoGeneration.candidates(videoProviders, false) }
    val imageVideo = remember(videoProviders) { OnlineVideoGeneration.candidates(videoProviders, true) }
    val context = LocalContext.current
    val legacyVideo by produceState<Pair<String?, String?>?>(null, context, settings, videoProviders) {
        value = null
        if (!videoEnabled) return@produceState
        value = withContext(Dispatchers.IO) {
            try {
                val config = CloudToolsSettingsRepository.resolveRuntimeConfig(context)
                val endpoint = config.bailianBaseUrl().toHttpUrlOrNull()
                if (!OnlineVideoGeneration.validKey(config.credentials.bailianApiKey) || endpoint == null ||
                    !endpoint.isHttps || endpoint.username.isNotEmpty() || endpoint.password.isNotEmpty() ||
                    endpoint.query != null || endpoint.fragment != null) return@withContext null
                config.settings.bailian.let { legacy ->
                    (legacy.videoGenerationModel.trim().takeIf { config.settings.defaultVideoGeneration == null && RuntimeDirectMediaActions.supportsVideoModel(it, false) }) to
                        (legacy.imageToVideoModel.trim().takeIf { config.settings.defaultImageToVideo == null && RuntimeDirectMediaActions.supportsVideoModel(it, true) })
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { null }
        }
    }
    val textVideoSupported = videoEnabled && (textVideo.isNotEmpty() || legacyVideo?.first != null)
    val imageVideoSupported = videoEnabled && (imageVideo.isNotEmpty() || legacyVideo?.second != null)
    val musicSelection = settings?.takeIf { it.enabled && it.routes[RuntimeDirectMediaActions.MUSIC]?.enabled != false }
        ?.defaultMusicGeneration
    val speechSettings by remember { SpeechSettingsRepository.settingsFlow() }.collectAsState(initial = null)
    val speechProvider by produceState<io.github.mangi.nexo.data.model.TtsProvider?>(null, context, speechSettings) {
        value = null
        val snapshot = speechSettings ?: return@produceState
        value = AgentVoiceRoute.load(context, settingsProvider = { snapshot })?.settings?.tts
    }
    val generateHint = "请先输入描述，且不要附加文件"
    val choose: (ComposerMediaAction) -> Unit = { value -> option = value.takeUnless { it == option } }
    SessionPopupOption("图", "本次生图", if (canGenerate) "使用当前描述，不切换会话模型" else generateHint,
        option == ComposerMediaAction.Generate, accent, canGenerate) { choose(ComposerMediaAction.Generate) }
    if (persistedSubject != null) {
        SessionPopupOption("改", "本次改图", "使用会话文件中已导入的图片或作品",
            option == ComposerMediaAction.Edit, accent, canGenerate) { choose(ComposerMediaAction.Edit) }
    }
    SessionPopupOption("视", "本次文生视频", if (textVideoSupported) "选择本次使用的视频模型" else "请接入视频模型并开启云端视频生成",
        option == ComposerMediaAction.TextVideo, accent, canGenerate && textVideoSupported) { choose(ComposerMediaAction.TextVideo) }
    if (persistedSubject != null) {
        SessionPopupOption("视", "本次图生视频", if (imageVideoSupported) "选择已导入图片和模型" else "请接入视频模型并开启云端视频生成",
            option == ComposerMediaAction.ImageVideo, accent, canGenerate && imageVideoSupported) { choose(ComposerMediaAction.ImageVideo) }
        SessionPopupOption("查", "查询媒体任务", "查询当前会话的原任务，不重新提交生成",
            option == ComposerMediaAction.Status, accent, canQuery) { choose(ComposerMediaAction.Status) }
    }
    SessionPopupOption("音", "本次生成音乐", if (musicSelection == null) "请设置默认音乐模型并启用音乐生成" else "使用当前描述，生成约 30 秒的 MP3",
        option == ComposerMediaAction.Music, accent, canGenerate && musicSelection != null) { choose(ComposerMediaAction.Music) }
    SessionPopupOption("声", "本次配音", if (speechProvider == null) "请先配置语音合成服务" else "把当前文字直接生成 WAV",
        option == ComposerMediaAction.Speech, accent, canGenerate && speechProvider != null) { choose(ComposerMediaAction.Speech) }
    if (option == ComposerMediaAction.Status && canQuery && persistedSubject != null) {
        SessionMediaTaskChoices(persistedSubject, onSubmit)
        var taskId by remember(subject) { mutableStateOf("") }
        NexoTextField(value = taskId, onValueChange = { taskId = it.take(128) }, label = "原任务 ID", singleLine = true,
            modifier = Modifier.fillMaxWidth())
        val valid = RuntimeDirectMediaActions.validTaskId(taskId.trim())
        SessionPopupOption("图", "查询图片任务", null, false, accent, valid) { onSubmit(Action.Status(false, taskId.trim())) }
        SessionPopupOption("视", "查询视频任务", null, false, accent, valid) { onSubmit(Action.Status(true, taskId.trim())) }
    } else if (canGenerate) when (option) {
        ComposerMediaAction.Generate -> DirectImageModelChoices(edit = false) { onSubmit(Action.Image(it)) }
        ComposerMediaAction.Edit -> persistedSubject?.let { selected ->
            DirectMediaImageChoices(selected) { id -> DirectImageModelChoices(edit = true) { onSubmit(Action.Image(it, id)) } }
        }
        ComposerMediaAction.TextVideo -> if (textVideoSupported) {
            DirectVideoModelChoices(textVideo, settings?.defaultVideoGeneration, legacyVideo?.first, null, onSubmit)
        }
        ComposerMediaAction.ImageVideo -> if (imageVideoSupported && persistedSubject != null) {
            DirectMediaImageChoices(persistedSubject) { id ->
                DirectVideoModelChoices(imageVideo, settings?.defaultImageToVideo, legacyVideo?.second, id, onSubmit)
            }
        }
        ComposerMediaAction.Music -> musicSelection?.let { selection ->
            SessionPopupOption("音", "生成音乐", "可按描述包含人声", false, accent, true) { onSubmit(Action.Music(selection)) }
            SessionPopupOption("音", "生成纯配乐", "不含人声", false, accent, true) { onSubmit(Action.Music(selection, instrumental = true)) }
        }
        ComposerMediaAction.Speech -> speechProvider?.let { provider ->
            SessionPopupOption("声", "生成配音", provider.name, false, accent, true) { onSubmit(Action.Speech(provider)) }
        }
        ComposerMediaAction.Status, null -> Unit
    }
}

@Composable
private fun SessionMediaTaskChoices(subject: ConversationSubject, onSubmit: (Action) -> Unit) {
    val context = LocalContext.current
    val tasks by produceState<List<SubjectMediaTasksRepository.Entry>?>(null, context, subject) {
        value = SubjectMediaTasksRepository.recent(context, subject)
    }
    val accent = WorkflowMode.CHAT.accent
    val recent = tasks
    if (recent == null) SessionPopupSectionLabel("正在读取本会话的媒体任务", accent)
    else if (recent.isNotEmpty()) {
        SessionPopupSectionLabel("本会话的最近媒体任务", accent)
        recent.forEach { task ->
            val label = when (task.status) {
                SubjectMediaTasksRepository.Entry.Status.PENDING -> "待处理"
                SubjectMediaTasksRepository.Entry.Status.RUNNING -> "生成中"
                SubjectMediaTasksRepository.Entry.Status.READY -> "待保存"
                SubjectMediaTasksRepository.Entry.Status.SAVED -> "已保存"
                SubjectMediaTasksRepository.Entry.Status.FAILED -> "失败"
                SubjectMediaTasksRepository.Entry.Status.CANCELED -> "已取消"
                SubjectMediaTasksRepository.Entry.Status.EXPIRED -> "已过期"
                SubjectMediaTasksRepository.Entry.Status.UNKNOWN -> "未确认"
            }
            SessionPopupOption(if (task.video) "视" else "图", "${if (task.video) "视频" else "图片"} · $label",
                task.id, false, accent, task.canQuery) { onSubmit(Action.Status(task.video, task.id)) }
        }
    }
}

@Composable
private fun DirectMediaImageChoices(subject: ConversationSubject, onSelected: @Composable (String) -> Unit) {
    val context = LocalContext.current
    val images by produceState<Result<List<Pair<String, String>>>?>(null, context, subject) {
        value = try {
            Result.success(SubjectFilesRepository.files(context, if (subject.kind == ConversationSubject.Kind.MEETING) "meeting" else "conversation", subject.id)
                .asSequence().filter { it.readable && !it.directory && it.artifact.mediaType?.startsWith("image/") == true }
                .sortedByDescending { it.artifact.createdAt }
                .map { it.artifact.id to it.artifact.label }.distinctBy { it.first }.take(24).toList())
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            Result.failure(failure)
        }
    }
    var selected by remember(subject) { mutableStateOf<String?>(null) }
    val accent = WorkflowMode.CHAT.accent
    val choices = images?.getOrNull()
    when {
        images == null -> SessionPopupSectionLabel("正在读取会话图片", accent)
        choices == null -> SessionPopupSectionLabel("未能读取会话图片，请关闭菜单后重试", accent)
        choices.isEmpty() -> SessionPopupSectionLabel("请先将原图导入会话文件，或生成一张图片", accent)
        else -> {
            SessionPopupSectionLabel("选择要编辑的原图（最近 24 张）", accent)
            choices.forEach { (id, label) ->
                SessionPopupOption("图", label, "", selected == id, accent, true) {
                    selected = id.takeUnless { it == selected }
                }
            }
            selected?.takeIf { id -> choices.any { it.first == id } }?.let { id ->
                onSelected(id)
            }
        }
    }
}

@Composable
private fun DirectVideoModelChoices(
    models: List<io.github.mangi.nexo.data.model.ProviderModel>,
    default: VideoModelBinding?,
    legacyModel: String?,
    artifactId: String?,
    onSubmit: (Action) -> Unit,
) {
    val accent = WorkflowMode.CHAT.accent
    SessionPopupSectionLabel("选择模型并提交", accent)
    models.sortedByDescending { VideoModelBinding(it.provider.id, it.model.id) == default }.forEach { (provider, model) ->
        val binding = VideoModelBinding(provider.id, model.id)
        val isDefault = binding == default
        SessionPopupOption("视", model.displayName, if (isDefault) "${provider.name} · 默认" else provider.name,
            isDefault, accent, true) { onSubmit(Action.Video(model.modelId, artifactId, binding)) }
    }
    legacyModel?.let { model ->
        SessionPopupOption("视", model, "原有百炼云端连接", false, accent, true) { onSubmit(Action.Video(model, artifactId)) }
    }
}

@Composable
private fun DirectImageModelChoices(edit: Boolean, onSubmit: (ImageModelBinding) -> Unit) {
    val providers by remember { ProviderRepository.providersFlow() }.collectAsState(initial = emptyList())
    val settings by remember { CloudToolsSettingsRepository.settingsFlow() }.collectAsState(initial = null)
    val models = remember(providers, edit) {
        OnlineImageGeneration.candidates(providers, edit).filter(OnlineImageGeneration::candidateValid)
    }
    val policy = settings
    val accent = WorkflowMode.CHAT.accent
    when {
        policy == null -> SessionPopupSectionLabel("正在读取图片配置", accent)
        !policy.enabled || policy.routes[if (edit) "image_edit" else "image_generate"]?.enabled == false ->
            SessionPopupSectionLabel("请先在系统与工具中开启对应的云端媒体能力", accent)
        models.isEmpty() -> SessionPopupSectionLabel("请先在模型服务中配置可用的图片模型", accent)
        else -> {
            SessionPopupSectionLabel(if (edit) "选择模型并改图" else "选择模型并生成", accent)
            models.forEach { (provider, model) ->
                val binding = ImageModelBinding(provider.id, model.id)
                val default = binding == if (edit) policy.defaultImageEditing else policy.defaultImageGeneration
                SessionPopupOption(
                    initial = "图",
                    title = model.displayName.ifBlank { model.modelId },
                    summary = if (default) "${provider.name} · 默认${if (edit) "改图" else "生图"}" else provider.name,
                    selected = default,
                    accent = accent,
                    enabled = true,
                    onClick = { onSubmit(binding) },
                )
            }
        }
    }
}

@Composable
private fun SessionPopupSectionLabel(
    text: String,
    accent: Color,
) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 7.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Box(Modifier.size(5.dp).background(accent, CircleShape))
        Text(
            text = text,
            style = MiuixTheme.textStyles.footnote2,
            color = accent,
        )
    }
}

@Composable
private fun SessionPopupOption(
    initial: String,
    title: String,
    summary: String? = null,
    selected: Boolean,
    accent: Color,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 42.dp)
            .nexoPressScale(interaction, enabled = enabled, pressedScale = 0.96f, label = "session-opt-$title")
            .nexoControlSurface(
                cornerRadius = 13.dp,
                accent = accent,
                elevated = false,
                selected = selected,
                pressed = pressed && enabled,
                shadowElevation = 0.dp,
            )
            .clickable(interactionSource = interaction, indication = null, enabled = enabled, onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Box(
            modifier = Modifier
                .size(26.dp)
                .then(
                    if (selected) {
                        Modifier
                            .clip(smoothShape(9.dp))
                            .background(accent.copy(alpha = 0.92f), smoothShape(9.dp))
                    } else {
                        Modifier.nexoControlSurface(
                            cornerRadius = 9.dp,
                            accent = accent,
                            elevated = false,
                            selected = true,
                            shadowElevation = 0.dp,
                        )
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = initial,
                style = MiuixTheme.textStyles.footnote2,
                color = if (selected) Color.White else accent,
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MiuixTheme.textStyles.footnote1,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!summary.isNullOrBlank()) {
                Text(
                    text = summary,
                    style = MiuixTheme.textStyles.footnote2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (selected) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = "已选择",
                modifier = Modifier.size(16.dp),
                tint = accent,
            )
        }
    }
}

/** 思考强度选择：精绘双轨星核图标，激活态带档位专属色彩光晕与 Q 弹轨道微转。 */
@Composable
private fun ThinkingEffortChip(
    effort: ReasoningEffort,
    options: List<ReasoningEffort>,
    enabled: Boolean,
    popupAnchorTopPx: Int,
    popupMaxHeight: Dp,
    onEffortChange: (ReasoningEffort) -> Unit,
    modifier: Modifier = Modifier,
) {
    var showPopup by remember { mutableStateOf(false) }
    val active = effort != ReasoningEffort.OFF
    val menuEnabled = enabled && options.size > 1
    LaunchedEffect(menuEnabled) {
        if (!menuEnabled) showPopup = false
    }
    val contentColor by animateColorAsState(
        targetValue = if (active) {
            effort.thinkingAccent
        } else {
            MiuixTheme.colorScheme.onSurfaceVariantSummary
        },
        animationSpec = tween(durationMillis = 180),
        label = "thinking_content",
    )
    val orbitRotation by animateFloatAsState(
        targetValue = (if (showPopup) 30f else 0f) + effort.ordinal * 18f,
        animationSpec = NexoMotion.jellyBounceSpring(),
        label = "thinking_orbit_rot",
    )
    val coreScale by animateFloatAsState(
        targetValue = if (active) 1f else 0.72f,
        animationSpec = NexoMotion.jellyBounceSpring(),
        label = "thinking_core_scale",
    )
    val desc = stringResource(R.string.chat_reasoning_effort, effort.displayName)
    Box(modifier = modifier.padding(end = 4.dp)) {
        NexoGlassIconButton(
            onClick = { showPopup = !showPopup },
            enabled = menuEnabled,
            size = 36.dp,
            accent = if (active) effort.thinkingAccent else MiuixTheme.colorScheme.primary,
            selected = active || (showPopup && menuEnabled),
            elevated = active,
            shadowElevation = if (active) 1.dp else 0.dp,
        ) {
            ComposerThinkingGlyph(
                tint = contentColor,
                active = active,
                orbitRotationDeg = orbitRotation,
                coreScale = coreScale,
                contentDescription = desc,
            )
        }
        ComposerPopup(
            show = showPopup && menuEnabled,
            anchorTopPx = popupAnchorTopPx,
            onDismiss = { showPopup = false },
            maxHeight = popupMaxHeight,
        ) {
            Column(
                modifier = Modifier
                    .width(ChatInputPopupWidth)
                    .verticalScroll(rememberScrollState())
                    .padding(7.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(start = 7.dp, top = 2.dp, bottom = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "思考强度",
                        style = MiuixTheme.textStyles.body2,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = effort.thinkingLabel,
                        style = MiuixTheme.textStyles.footnote2,
                        color = effort.thinkingAccent,
                    )
                }
                options.forEach { option ->
                    SessionPopupOption(
                        initial = option.thinkingInitial,
                        title = option.thinkingLabel,
                        summary = option.thinkingPopupSummary,
                        selected = option == effort,
                        accent = option.thinkingAccent,
                        enabled = true,
                        onClick = {
                            onEffortChange(option)
                            showPopup = false
                        },
                    )
                }
            }
        }
    }
}

private val ReasoningEffort.thinkingInitial: String
    get() = when (this) {
        ReasoningEffort.OFF -> "关"
        ReasoningEffort.DEFAULT -> "标"
        ReasoningEffort.MINIMAL -> "极"
        ReasoningEffort.LOW -> "轻"
        ReasoningEffort.MEDIUM -> "衡"
        ReasoningEffort.HIGH -> "深"
        ReasoningEffort.XHIGH -> "超"
        ReasoningEffort.MAX -> "巅"
    }

private val ReasoningEffort.thinkingLabel: String
    get() = when (this) {
        ReasoningEffort.OFF -> "关闭"
        ReasoningEffort.DEFAULT -> "标准"
        ReasoningEffort.MINIMAL -> "极简"
        ReasoningEffort.LOW -> "轻量"
        ReasoningEffort.MEDIUM -> "平衡"
        ReasoningEffort.HIGH -> "深入"
        ReasoningEffort.XHIGH -> "深入+"
        ReasoningEffort.MAX -> "最大"
    }

private val ReasoningEffort.thinkingPopupSummary: String
    get() = when (this) {
        ReasoningEffort.OFF -> "不启用额外推理"
        ReasoningEffort.DEFAULT -> "由模型决定推理深度"
        ReasoningEffort.MINIMAL -> "优先速度，只做必要推理"
        ReasoningEffort.LOW -> "适合日常问答与快速处理"
        ReasoningEffort.MEDIUM -> "速度与推理质量平衡"
        ReasoningEffort.HIGH -> "适合复杂分析与规划"
        ReasoningEffort.XHIGH -> "用于高难任务与长链路推理"
        ReasoningEffort.MAX -> "消耗更多时间与上下文"
    }

private val ReasoningEffort.thinkingAccent: Color
    get() = when (this) {
        ReasoningEffort.OFF -> Color(0xFF8D939E)
        ReasoningEffort.DEFAULT -> Color(0xFF38A9B7)
        ReasoningEffort.MINIMAL -> Color(0xFF4F86FF)
        ReasoningEffort.LOW -> Color(0xFF6C76E8)
        ReasoningEffort.MEDIUM -> Color(0xFF9471E8)
        ReasoningEffort.HIGH -> Color(0xFFC46ED2)
        ReasoningEffort.XHIGH -> Color(0xFFE2649C)
        ReasoningEffort.MAX -> Color(0xFFF06C5B)
    }

/**
 * 横向跟随 Chip，竖向则避开整个输入面板；默认下拉定位只会避开 Chip 自身。
 */
@Composable
internal fun PendingImageStrip(
    images: List<PendingImageUi>,
    onRemoveImage: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    var previousCount by remember { mutableIntStateOf(images.size) }
    LaunchedEffect(images.size) {
        if (images.size > previousCount && images.isNotEmpty()) {
            listState.animateScrollToItem(images.lastIndex)
        }
        previousCount = images.size
    }
    LazyRow(
        state = listState,
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items(
            items = images,
            key = { it.id },
        ) { image ->
            Box(
                modifier = Modifier
                    .animateItem(
                        fadeInSpec = null,
                        placementSpec = spring(
                            dampingRatio = Spring.DampingRatioNoBouncy,
                            stiffness = Spring.StiffnessMediumLow,
                        ),
                        fadeOutSpec = tween(durationMillis = 120),
                    )
                    .attachmentItemEntrance()
                    .size(60.dp)
                    .clip(smoothShape(12.dp))
                    .background(MiuixTheme.colorScheme.surfaceContainer),
            ) {
                rememberDataUrlBitmap(image.dataUrl)?.let { bitmap ->
                    Image(
                        bitmap = bitmap,
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                    )
                }
                // 可见圆点保持小巧，触控区放大到右上角 32dp，避免误触缩略图。
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .size(32.dp)
                        .clickable(interactionSource = null, indication = null) { onRemoveImage(image.id) },
                    contentAlignment = Alignment.TopEnd,
                ) {
                    Box(
                        modifier = Modifier
                            .padding(4.dp)
                            .size(18.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.58f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.ui_remove_image_089db3),
                            modifier = Modifier.size(11.dp),
                            tint = Color.White,
                        )
                    }
                }
            }
        }
    }
}

/**
 * 双轨对称精密控制推子画布：展开会话设置时上下滑珠反向 Q 弹滑动。
 */
@Composable
private fun ComposerAnimatedControlsGlyph(
    progress: Float,
    tint: Color,
) {
    androidx.compose.foundation.Canvas(
        modifier = Modifier
            .size(20.dp)
            .semantics { contentDescription = "会话控制" },
    ) {
        val w = size.width
        val h = size.height
        val sw = 1.75.dp.toPx()
        val knobR = 2.4.dp.toPx()
        val gap = knobR + 1.6.dp.toPx()
        val leftX = w * 0.16f
        val rightX = w * 0.84f
        val topY = h * 0.33f
        val botY = h * 0.67f

        val topKnobX = w * (0.37f + 0.28f * progress)
        val botKnobX = w * (0.63f - 0.28f * progress)

        // 上轨两段
        if (topKnobX - gap > leftX) {
            drawLine(tint, Offset(leftX, topY), Offset(topKnobX - gap, topY), sw, androidx.compose.ui.graphics.StrokeCap.Round)
        }
        if (rightX > topKnobX + gap) {
            drawLine(tint, Offset(topKnobX + gap, topY), Offset(rightX, topY), sw, androidx.compose.ui.graphics.StrokeCap.Round)
        }
        drawCircle(tint, radius = knobR, center = Offset(topKnobX, topY), style = androidx.compose.ui.graphics.drawscope.Stroke(width = sw))

        // 下轨两段
        if (botKnobX - gap > leftX) {
            drawLine(tint, Offset(leftX, botY), Offset(botKnobX - gap, botY), sw, androidx.compose.ui.graphics.StrokeCap.Round)
        }
        if (rightX > botKnobX + gap) {
            drawLine(tint, Offset(botKnobX + gap, botY), Offset(rightX, botY), sw, androidx.compose.ui.graphics.StrokeCap.Round)
        }
        drawCircle(tint, radius = knobR, center = Offset(botKnobX, botY), style = androidx.compose.ui.graphics.drawscope.Stroke(width = sw))
    }
}

/**
 * 思考强度专属双椭圆轨道星核画布：切换档位或展开菜单时轨道旋转、中心星核 Q 弹点亮。
 */
@Composable
private fun ComposerThinkingGlyph(
    tint: Color,
    active: Boolean,
    orbitRotationDeg: Float,
    coreScale: Float,
    contentDescription: String,
) {
    androidx.compose.foundation.Canvas(
        modifier = Modifier
            .size(21.dp)
            .semantics { this.contentDescription = contentDescription },
    ) {
        val sw = 1.6.dp.toPx()
        val rx = size.width * 0.43f
        val ry = size.height * 0.19f
        val ovalTopLeft = Offset(center.x - rx, center.y - ry)
        val ovalSize = androidx.compose.ui.geometry.Size(rx * 2f, ry * 2f)

        with(drawContext.canvas) {
            save()
            translate(center.x, center.y)
            rotate(32f + orbitRotationDeg)
            translate(-center.x, -center.y)
            drawOval(
                color = tint.copy(alpha = if (active) 0.92f else 0.78f),
                topLeft = ovalTopLeft,
                size = ovalSize,
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = sw),
            )
            restore()

            save()
            translate(center.x, center.y)
            rotate(-32f + orbitRotationDeg)
            translate(-center.x, -center.y)
            drawOval(
                color = tint.copy(alpha = if (active) 0.92f else 0.78f),
                topLeft = ovalTopLeft,
                size = ovalSize,
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = sw),
            )
            restore()
        }

        val coreR = (2.4.dp.toPx() * coreScale).coerceAtLeast(1.2f)
        if (active) {
            drawCircle(
                color = tint.copy(alpha = 0.25f),
                radius = coreR * 1.85f,
                center = center,
            )
        }
        drawCircle(
            color = tint,
            radius = coreR,
            center = center,
        )
    }
}
