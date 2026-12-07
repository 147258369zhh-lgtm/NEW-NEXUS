package io.github.mangi.nexo.ui.screens.control

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mangi.nexo.R
import io.github.mangi.nexo.agent.control.NexoAppControlConfirmation
import io.github.mangi.nexo.agent.runtime.RunInputPhase
import io.github.mangi.nexo.agent.runtime.RunInputRequest
import io.github.mangi.nexo.agent.runtime.RunUserInput
import io.github.mangi.nexo.ui.components.DecisionFooter
import io.github.mangi.nexo.ui.components.DecisionOption
import io.github.mangi.nexo.ui.components.NexoGlassPopupSurface
import io.github.mangi.nexo.ui.components.NexoIconTile
import io.github.mangi.nexo.ui.components.NexoIconTone
import io.github.mangi.nexo.ui.components.NexoPetAvatarBadge
import io.github.mangi.nexo.ui.components.NexoPetMood
import io.github.mangi.nexo.ui.components.NexoPetPreferencesBridge
import io.github.mangi.nexo.ui.components.NexoStatusPill
import io.github.mangi.nexo.ui.components.NexoStatusTone
import io.github.mangi.nexo.ui.components.NexoTextField
import io.github.mangi.nexo.ui.components.NexoWindowBottomSheet
import io.github.mangi.nexo.ui.components.StructuredUserInputCard
import io.github.mangi.nexo.ui.components.nexoPressScale
import io.github.mangi.nexo.ui.components.smoothShape
import io.github.zhh_lgtm.nexo.ui.foundation.NexoHairlineDivider
import io.github.zhh_lgtm.nexo.kernel.api.RunSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal class RunInputDockState {
    val minimized = mutableStateMapOf<String, Boolean>()
}

internal val LocalRunInputChatId = staticCompositionLocalOf<String?> { null }
internal val LocalRunInputDock = staticCompositionLocalOf<RunInputDockState?> { null }
private val meetingSources = setOf(RunSource.MEETING_HOST, RunSource.MEETING_PARTICIPANT)

private fun RunInputRequest.matches(id: String?, meeting: Boolean): Boolean = id != null &&
    if (meeting) source in meetingSources && targetId == id else source !in meetingSources && conversationId == id

@Composable
internal fun PendingRunDecisionChip(subjectId: String?, meeting: Boolean = false) {
    PendingApprovalInboxBanner(subjectId = subjectId)
    val dock = LocalRunInputDock.current ?: return
    val pending by RunUserInput.pending.collectAsStateWithLifecycle()
    val request = pending.firstOrNull { it.matches(subjectId, meeting) && dock.minimized[it.part.requestId] == true } ?: return
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val colors = MiuixTheme.colorScheme
    val accent = colors.primary
    val rawQuestion = request.part.question.ifBlank {
        request.part.questions.firstOrNull()?.title.orEmpty()
    }
    val question = rawQuestion.replace(Regex("\\s+"), " ").take(46)
    val interaction = remember { MutableInteractionSource() }

    NexoGlassPopupSurface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp)
            .nexoPressScale(interaction, enabled = true, pressedScale = 0.97f, label = "pending-decision-chip")
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = { dock.minimized.remove(request.part.requestId) },
            ),
        cornerRadius = 20.dp,
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (NexoPetPreferencesBridge.current().showInDialogs) {
                NexoPetAvatarBadge(
                    mood = NexoPetMood.LISTENING,
                    size = 40.dp,
                    contentDescription = null,
                    accentOverride = accent,
                )
            } else {
                NexoIconTile(
                    icon = Icons.Rounded.AutoAwesome,
                    tone = NexoIconTone.AUTOMATION,
                    accentColor = accent,
                    size = 32.dp,
                    glyphSize = 18.dp,
                )
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = "智能体正在等你回答",
                    style = MiuixTheme.textStyles.footnote1.copy(fontWeight = FontWeight.SemiBold),
                    color = accent,
                    maxLines = 1,
                )
                Text(
                    text = question.ifBlank { "点击展开提问卡片并继续执行" },
                    style = MiuixTheme.textStyles.body2,
                    color = colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(accent.copy(alpha = 0.14f))
                    .padding(horizontal = 10.dp, vertical = 5.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Text(
                        text = "展开回答",
                        style = MiuixTheme.textStyles.footnote2.copy(fontWeight = FontWeight.SemiBold),
                        color = accent,
                    )
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowUp,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(colors.onSurface.copy(alpha = 0.08f))
                    .clickable {
                        dock.minimized.remove(request.part.requestId)
                        scope.launch(Dispatchers.IO) {
                            if (request.recovered) {
                                RunUserInput.finishRecovered(
                                    context.applicationContext,
                                    request.part.requestId,
                                    RunInputPhase.CANCELLED,
                                )
                            } else {
                                RunUserInput.cancel(request.part.requestId)
                            }
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = androidx.compose.material.icons.Icons.Rounded.Close,
                    contentDescription = "取消提问",
                    tint = colors.onSurfaceVariantSummary,
                    modifier = Modifier.size(15.dp),
                )
            }
        }
    }
}

@Composable
internal fun RunUserInputHost(
    onRecoveredAnswer: suspend (RunInputRequest, String) -> Boolean = { _, _ -> false },
    conversationId: String? = null,
    meetingRoomId: String? = null,
) {
    val context = LocalContext.current
    val pending by RunUserInput.pending.collectAsStateWithLifecycle()
    val approval by NexoAppControlConfirmation.pending.collectAsStateWithLifecycle()
    val dock = LocalRunInputDock.current ?: return
    val fields = rememberSaveableStateHolder()
    LaunchedEffect(pending) {
        val live = pending.mapTo(hashSetOf()) { it.part.requestId }
        dock.minimized.keys.filterNot(live::contains).forEach { id ->
            dock.minimized.remove(id)
            fields.removeState(id)
        }
    }
    val activeRequest = pending.firstOrNull { it.matches(meetingRoomId ?: conversationId, meetingRoomId != null) }
    var lastRequest by remember { mutableStateOf<RunInputRequest?>(null) }
    if (activeRequest != null) {
        lastRequest = activeRequest
    }
    val request = activeRequest ?: lastRequest ?: return
    val scope = rememberCoroutineScope()
    var busy by remember(request.part.requestId) { mutableStateOf(false) }
    var error by remember(request.part.requestId) { mutableStateOf<String?>(null) }
    val requestId = request.part.requestId
    val minimized = dock.minimized[requestId] == true
    val later = { if (!busy) dock.minimized[requestId] = true }
    val colors = MiuixTheme.colorScheme
    val accent = colors.primary

    fun resolve(answer: String? = null, declined: Boolean = false) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                val accepted = if (request.recovered) {
                    val resumed = if (answer == null) true else onRecoveredAnswer(request, answer)
                    resumed && withContext(Dispatchers.IO) {
                        RunUserInput.finishRecovered(
                            context.applicationContext,
                            request.part.requestId,
                            if (declined) RunInputPhase.DECLINED else if (answer == null) RunInputPhase.CANCELLED else RunInputPhase.ANSWERED,
                        )
                    }
                } else withContext(Dispatchers.IO) {
                    if (declined) RunUserInput.decline(request.part.requestId)
                    else if (answer == null) RunUserInput.cancel(request.part.requestId)
                    else RunUserInput.answer(request.part.requestId, answer)
                }
                if (!accepted) error = "请求已结束或回答无效"
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                error = "回答未提交，请核对任务状态"
            } finally {
                busy = false
            }
        }
    }

    val totalQuestions = request.part.questions.size.coerceAtLeast(1)
    val shouldShowSheet = activeRequest != null && approval == null && !minimized

    NexoWindowBottomSheet(
        show = shouldShowSheet,
        title = null,
        onDismissRequest = later,
        onDismissFinished = {
            if (activeRequest == null) lastRequest = null
        },
        allowDismiss = !busy,
        sheetMaxWidth = 480.dp,
        opaqueSurface = false,
        outsideMargin = DpSize(14.dp, 10.dp),
    ) {
        val dark = colors.surface.luminance() < 0.42f
        val questionBlockShape = remember { smoothShape(16.dp) }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 540.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Refined borderless header inside NexoWindowBottomSheet (eliminates double glass border)
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 2.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (NexoPetPreferencesBridge.current().showInDialogs) {
                        val headerMood = if (request.part.questions.isNotEmpty() || request.part.options.isNotEmpty()) {
                            NexoPetMood.APPROVAL
                        } else {
                            NexoPetMood.LISTENING
                        }
                        NexoPetAvatarBadge(
                            mood = headerMood,
                            size = 46.dp,
                            contentDescription = null,
                            accentOverride = accent,
                        )
                    } else {
                        NexoIconTile(
                            icon = Icons.Rounded.AutoAwesome,
                            tone = NexoIconTone.AUTOMATION,
                            accentColor = accent,
                            size = 40.dp,
                            glyphSize = 21.dp,
                        )
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        Text(
                            text = "智能体向你提问",
                            style = MiuixTheme.textStyles.title4.copy(
                                fontSize = 17.sp,
                                fontWeight = FontWeight.Bold,
                            ),
                            color = colors.onSurface,
                        )
                        Text(
                            text = if (request.recovered) {
                                stringResource(R.string.run_input_recovered_notice)
                            } else {
                                "确认你的偏好或补充说明，回答后将继续推进任务"
                            },
                            style = MiuixTheme.textStyles.footnote2,
                            color = colors.onSurfaceVariantSummary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    NexoStatusPill(
                        text = if (totalQuestions > 1) "共 $totalQuestions 题" else "待确认",
                        tone = NexoStatusTone.Positive,
                    )
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(colors.onSurface.copy(alpha = if (dark) 0.12f else 0.07f))
                            .clickable(enabled = !busy) { resolve(answer = null, declined = true) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = androidx.compose.material.icons.Icons.Rounded.Close,
                            contentDescription = "关闭并取消提问",
                            tint = colors.onSurfaceVariantSummary,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
                NexoHairlineDivider()
            }

            error?.let { errText ->
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(smoothShape(12.dp))
                        .background(colors.error.copy(alpha = if (dark) 0.16f else 0.10f))
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                ) {
                    Text(
                        text = errText,
                        style = MiuixTheme.textStyles.footnote1.copy(fontWeight = FontWeight.Medium),
                        color = colors.error,
                    )
                }
            }

            fields.SaveableStateProvider(requestId) {
                if (request.part.questions.isNotEmpty()) {
                    StructuredUserInputCard(
                        part = request.part,
                        onSubmit = { resolve(it) },
                        enabled = !busy,
                        onLater = later,
                        onCancel = { resolve(answer = null, declined = true) },
                    )
                } else {
                    var picked by rememberSaveable { mutableStateOf(-1) }
                    var text by rememberSaveable { mutableStateOf("") }
                    val options = request.part.options
                    val custom = request.part.allowFreeText && (options.isEmpty() || picked == options.size)

                    // Polished borderless inline fallback group container
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(questionBlockShape)
                            .background(colors.onSurface.copy(alpha = if (dark) 0.055f else 0.036f), questionBlockShape)
                            .padding(horizontal = 14.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .clip(smoothShape(8.dp))
                                    .background(accent.copy(alpha = if (dark) 0.20f else 0.13f))
                                    .padding(horizontal = 8.dp, vertical = 3.dp),
                            ) {
                                Text(
                                    text = "提问",
                                    style = MiuixTheme.textStyles.footnote2.copy(fontWeight = FontWeight.Bold),
                                    color = accent,
                                )
                            }
                            Text(
                                text = if (options.isEmpty()) "自由回答" else "单选决策",
                                style = MiuixTheme.textStyles.footnote2.copy(fontWeight = FontWeight.Medium),
                                color = colors.onSurfaceVariantSummary,
                            )
                        }

                        Text(
                            text = request.part.question,
                            style = MiuixTheme.textStyles.body1.copy(
                                fontSize = 15.5.sp,
                                lineHeight = 22.5.sp,
                                fontWeight = FontWeight.SemiBold,
                            ),
                            color = colors.onSurface,
                        )

                        Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                            options.forEachIndexed { i, option ->
                                DecisionOption(
                                    label = option,
                                    selected = picked == i,
                                    enabled = !busy,
                                    badgeIndex = i,
                                    onSelect = { picked = i },
                                )
                            }
                            if (request.part.allowFreeText && options.isNotEmpty()) {
                                DecisionOption(
                                    label = "我自己填写",
                                    description = "输入自定义要求或补充指示",
                                    selected = custom,
                                    enabled = !busy,
                                    isCustomOption = true,
                                    onSelect = { picked = options.size },
                                )
                            }
                        }

                        AnimatedVisibility(
                            visible = custom,
                            enter = expandVertically(expandFrom = Alignment.Top) + fadeIn(),
                            exit = shrinkVertically(shrinkTowards = Alignment.Top) + fadeOut(),
                        ) {
                            NexoTextField(
                                value = text,
                                onValueChange = { text = it.take(4_000) },
                                modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                                label = "具体要求",
                                supportingText = "输入你的具体要求或回答",
                                enabled = !busy,
                                maxLines = 4,
                            )
                        }
                    }

                    val answer = if (custom) text.trim() else options.getOrNull(picked).orEmpty()
                    DecisionFooter(
                        onLater = later,
                        enableSubmit = !busy && answer.isNotBlank(),
                        enabled = !busy,
                        onSubmit = { resolve(answer) },
                        onCancel = { resolve(answer = null, declined = true) },
                    )
                }
            }
        }
    }
}

