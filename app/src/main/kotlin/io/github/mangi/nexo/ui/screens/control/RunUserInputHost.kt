package io.github.mangi.nexo.ui.screens.control

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import io.github.mangi.nexo.ui.components.DecisionFooter
import io.github.mangi.nexo.ui.components.DecisionOption
import io.github.mangi.nexo.ui.components.NexoTextField
import io.github.mangi.nexo.ui.components.NexoWindowBottomSheet
import io.github.zhh_lgtm.nexo.kernel.api.RunSource
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.mangi.nexo.agent.control.NexoAppControlConfirmation
import io.github.mangi.nexo.R
import io.github.mangi.nexo.agent.runtime.RunInputPhase
import io.github.mangi.nexo.agent.runtime.RunInputRequest
import io.github.mangi.nexo.agent.runtime.RunUserInput
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Text
import io.github.mangi.nexo.ui.components.NexoTextButton as TextButton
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
    val dock = LocalRunInputDock.current ?: return
    val pending by RunUserInput.pending.collectAsState()
    val request = pending.firstOrNull { it.matches(subjectId, meeting) && dock.minimized[it.part.requestId] == true } ?: return
    val question = request.part.question.replace(Regex("\\s+"), " ").take(42)
    TextButton(text = "等你决定 · $question", onClick = { dock.minimized.remove(request.part.requestId) },
        modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp), cornerRadius = 20.dp)
}

@Composable
internal fun RunUserInputHost(
    onRecoveredAnswer: suspend (RunInputRequest, String) -> Boolean = { _, _ -> false },
    conversationId: String? = null,
    meetingRoomId: String? = null,
) {
    val context = LocalContext.current
    val pending by RunUserInput.pending.collectAsState()
    val approval by NexoAppControlConfirmation.pending.collectAsState()
    val dock = LocalRunInputDock.current ?: return
    val fields = rememberSaveableStateHolder()
    LaunchedEffect(pending) {
        val live = pending.mapTo(hashSetOf()) { it.part.requestId }
        dock.minimized.keys.filterNot(live::contains).forEach { id ->
            dock.minimized.remove(id)
            fields.removeState(id)
        }
    }
    val request = pending.firstOrNull { it.matches(meetingRoomId ?: conversationId, meetingRoomId != null) } ?: return
    val scope = rememberCoroutineScope()
    var busy by remember(request.part.requestId) { mutableStateOf(false) }
    var error by remember(request.part.requestId) { mutableStateOf<String?>(null) }
    val requestId = request.part.requestId
    val minimized = dock.minimized[requestId] == true
    val later = { if (!busy) dock.minimized[requestId] = true }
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
            } catch (cancelled: CancellationException) { throw cancelled
            } catch (_: Exception) { error = "回答未提交，请核对任务状态"
            } finally { busy = false }
        }
    }
    NexoWindowBottomSheet(show = approval == null && !minimized, title = "需要你决定", onDismissRequest = later,
        allowDismiss = !busy, sheetMaxWidth = 460.dp, opaqueSurface = true,
        outsideMargin = androidx.compose.ui.unit.DpSize(16.dp, 10.dp)) {
        Column(Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (request.recovered) {
                Text(
                    text = stringResource(R.string.run_input_recovered_notice),
                    style = MiuixTheme.textStyles.footnote1,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
            error?.let { Text(it, style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.error) }
            fields.SaveableStateProvider(requestId) {
                if (request.part.questions.isNotEmpty()) io.github.mangi.nexo.ui.components.StructuredUserInputCard(
                    request.part, onSubmit = { resolve(it) }, enabled = !busy, onLater = later)
                else {
                    Text(request.part.question, style = MiuixTheme.textStyles.body1)
                    var picked by rememberSaveable { mutableStateOf(-1) }
                    var text by rememberSaveable { mutableStateOf("") }
                    val options = request.part.options
                    val custom = request.part.allowFreeText && (options.isEmpty() || picked == options.size)
                    options.forEachIndexed { i, option ->
                        DecisionOption(option, selected = picked == i, enabled = !busy) { picked = i }
                    }
                    if (request.part.allowFreeText && options.isNotEmpty()) {
                        DecisionOption("我自己填写", selected = custom, enabled = !busy) { picked = options.size }
                    }
                    if (custom) NexoTextField(text, { text = it.take(4_000) }, Modifier.fillMaxWidth(),
                        label = "填写你的决定", enabled = !busy, maxLines = 4)
                    val answer = if (custom) text.trim() else options.getOrNull(picked).orEmpty()
                    DecisionFooter(onLater = later, enableSubmit = !busy && answer.isNotBlank(),
                        enabled = !busy, onSubmit = { resolve(answer) })
                }
            }
        }
    }
}
