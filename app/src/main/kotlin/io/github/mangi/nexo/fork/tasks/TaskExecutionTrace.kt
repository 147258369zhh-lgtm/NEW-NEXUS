package io.github.mangi.nexo.fork.tasks

import android.content.Context
import androidx.room.withTransaction
import io.github.mangi.nexo.data.db.ConversationEntity
import io.github.mangi.nexo.data.db.ConversationStateEntity
import io.github.mangi.nexo.data.db.NexoDatabase
import io.github.mangi.nexo.data.model.ConversationSubject
import io.github.mangi.nexo.data.repository.ConversationDraft
import io.github.mangi.nexo.data.repository.ConversationDraftRepository
import io.github.zhh_lgtm.nexo.kernel.api.JobWakeupTier
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

internal data class TaskTraceStep(
    val stepId: String,
    val title: String,
    val kind: String,
    val deterministic: Boolean,
    val tokensUsed: Int,
    val elapsedMs: Long,
    val success: Boolean,
    val code: String = "",
    val policyTag: String = "",
) {
    fun toJson(): JSONObject = JSONObject()
        .put("stepId", stepId)
        .put("title", title)
        .put("kind", kind)
        .put("deterministic", deterministic)
        .put("tokensUsed", tokensUsed)
        .put("elapsedMs", elapsedMs)
        .put("success", success)
        .put("code", code)
        .put("policyTag", policyTag)
}

internal data class TaskExecutionTraceReport(
    val runId: String,
    val definitionId: String,
    val title: String,
    val state: String,
    val pureDeterministic: Boolean,
    val zeroTokenRun: Boolean,
    val totalTokensUsed: Int,
    val conditionEvaluated: Boolean,
    val conditionMatched: Boolean,
    val conditionElapsedMs: Long,
    val conditionReason: String,
    val wakeupTier: JobWakeupTier,
    val steps: List<TaskTraceStep>,
    val outputPreview: String,
    val errorCode: String?,
    val errorMessage: String?,
    val createdAtMs: Long,
    val finishedAtMs: Long?,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("runId", runId)
        .put("definitionId", definitionId)
        .put("title", title)
        .put("state", state)
        .put("pureDeterministic", pureDeterministic)
        .put("zeroTokenRun", zeroTokenRun)
        .put("totalTokensUsed", totalTokensUsed)
        .put("condition", JSONObject()
            .put("evaluated", conditionEvaluated)
            .put("matched", conditionMatched)
            .put("elapsedMs", conditionElapsedMs)
            .put("reason", conditionReason))
        .put("wakeupTier", wakeupTier.wireValue)
        .put("steps", JSONArray(steps.map { it.toJson() }))
        .put("outputPreview", outputPreview)
        .put("errorCode", errorCode ?: JSONObject.NULL)
        .put("errorMessage", errorMessage ?: JSONObject.NULL)
        .put("createdAtMs", createdAtMs)
        .put("finishedAtMs", finishedAtMs ?: JSONObject.NULL)
}

internal data class ContinueInChatDraft(
    val runId: String,
    val definitionId: String,
    val title: String,
    val prompt: String,
    val zeroTokenRun: Boolean,
    val wakeupTier: JobWakeupTier,
)

internal data class ContinueInChatResult(
    val conversationId: String,
    val draft: ContinueInChatDraft,
)

/**
 * Structured execution trace projection (0-token badge, condition latency, active wakeup tier,
 * per-step trace) and one-tap continue-in-chat handoff builder.
 */
internal object TaskExecutionTrace {
    suspend fun build(
        context: Context,
        runId: String,
    ): TaskExecutionTraceReport? = withContext(Dispatchers.IO) {
        val db = AgentTaskDatabase.get(context.applicationContext)
        val dao = db.agentTaskDao()
        val run = dao.run(runId) ?: return@withContext null
        val definition = dao.definition(run.definitionId)
        val events = dao.events(runId)
        val savedOutput = AutomationRepository(db).savedOutput(context.applicationContext, runId)
        val wakeupPlan = TaskWakeupLadder.lastPlan() ?: TaskWakeupLadder.resolve(context.applicationContext)
        buildFromEntities(run, definition, events, savedOutput, wakeupPlan)
    }

    fun buildFromEntities(
        run: AgentTaskRunEntity,
        definition: AgentTaskDefinitionEntity?,
        events: List<AgentTaskEventEntity>,
        savedOutput: String? = null,
        wakeupPlan: TaskWakeupPlan? = null,
    ): TaskExecutionTraceReport {
        val spec = definition?.let { runCatching { AutomationSpec.parse(it.policyJson) }.getOrNull() }
        val pureDeterministic = spec?.isPureDeterministic() == true

        var condEvaluated = false
        var condMatched = true
        var condElapsedMs = 0L
        var condReason = ""
        val steps = mutableListOf<TaskTraceStep>()
        var tokensUsed = 0

        events.forEach { event ->
            val payload = runCatching { JSONObject(event.payloadJson) }.getOrNull() ?: return@forEach
            when (event.eventType) {
                "CONDITION_EVALUATED" -> {
                    condEvaluated = true
                    condMatched = payload.optBoolean("matched", true)
                    condElapsedMs = payload.optLong("elapsedMs", 0L)
                    condReason = payload.optString("reason", "")
                }
                "STEP_FINISHED" -> {
                    val stepTokens = payload.optInt("tokensUsed", 0).coerceAtLeast(0)
                    tokensUsed += stepTokens
                    steps += TaskTraceStep(
                        stepId = payload.optString("step"),
                        title = payload.optString("title"),
                        kind = payload.optString("kind", "AGENT"),
                        deterministic = payload.optBoolean("deterministic", false),
                        tokensUsed = stepTokens,
                        elapsedMs = payload.optLong("elapsedMs", 0L),
                        success = payload.optBoolean("success", false),
                        code = payload.optString("code", ""),
                        policyTag = payload.optString("policyTag", ""),
                    )
                }
            }
        }

        val zeroTokenRun = tokensUsed == 0 && (
            pureDeterministic ||
                (condEvaluated && !condMatched) ||
                (steps.isNotEmpty() && steps.all { it.deterministic })
            )
        val outputPreview = savedOutput.orEmpty()
            .ifBlank { run.errorMessage.orEmpty() }
            .take(1_200)

        return TaskExecutionTraceReport(
            runId = run.id,
            definitionId = run.definitionId,
            title = definition?.title ?: run.definitionId,
            state = run.state.name,
            pureDeterministic = pureDeterministic,
            zeroTokenRun = zeroTokenRun,
            totalTokensUsed = tokensUsed,
            conditionEvaluated = condEvaluated,
            conditionMatched = condMatched,
            conditionElapsedMs = condElapsedMs,
            conditionReason = condReason,
            wakeupTier = wakeupPlan?.tier ?: JobWakeupTier.TIER_4_WORKMANAGER_FALLBACK,
            steps = steps,
            outputPreview = outputPreview,
            errorCode = run.errorCode,
            errorMessage = run.errorMessage,
            createdAtMs = run.createdAt,
            finishedAtMs = run.finishedAt,
        )
    }

    suspend fun buildContinueInChatDraft(
        context: Context,
        runId: String,
    ): ContinueInChatDraft? {
        val trace = build(context, runId) ?: return null
        val prompt = buildString {
            append("继续跟进定时任务「").append(trace.title).append("」的执行结果（runId=").append(trace.runId).append("）：\n")
            append("- 状态：").append(trace.state).append('\n')
            append("- 模式：").append(if (trace.zeroTokenRun) "确定性 0 Token 执行" else "混合/AI 执行（tokens=${trace.totalTokensUsed}）").append('\n')
            append("- 唤醒等级：").append(trace.wakeupTier.wireValue).append('\n')
            if (trace.conditionEvaluated) {
                append("- 条件检查：").append(if (trace.conditionMatched) "满足" else "未满足（${trace.conditionReason}）")
                    .append("，耗时 ").append(trace.conditionElapsedMs).append("ms\n")
            }
            if (trace.steps.isNotEmpty()) {
                append("- 步骤轨迹：\n")
                trace.steps.forEach { step ->
                    append("  - [").append(step.kind).append("] ").append(step.title)
                        .append(" -> ").append(if (step.success) "成功" else "失败(${step.code})")
                        .append("（").append(step.elapsedMs).append("ms, tokens=").append(step.tokensUsed).append("）\n")
                }
            }
            if (trace.outputPreview.isNotBlank()) {
                append("\n输出摘要：\n").append(trace.outputPreview).append('\n')
            }
            append("\n请帮我检查以上执行结果并告诉我下一步建议。")
        }
        return ContinueInChatDraft(
            runId = trace.runId,
            definitionId = trace.definitionId,
            title = "跟进任务：${trace.title}".take(80),
            prompt = prompt,
            zeroTokenRun = trace.zeroTokenRun,
            wakeupTier = trace.wakeupTier,
        )
    }

    /**
     * Creates a new conversation seeded with a draft for the given scheduled task run so the user
     * can review and continue the task interactively in chat.
     */
    suspend fun continueInChat(
        context: Context,
        runId: String,
        nowMs: Long = System.currentTimeMillis(),
    ): ContinueInChatResult? = withContext(Dispatchers.IO) {
        val app = context.applicationContext
        val draft = buildContinueInChatDraft(app, runId) ?: return@withContext null
        val conversationId = "task-followup-${UUID.randomUUID()}"
        val db = NexoDatabase.get(app)
        db.withTransaction {
            val dao = db.conversationDao()
            dao.insertConversations(
                listOf(
                    ConversationEntity(
                        id = conversationId,
                        title = draft.title,
                        thinkingEnabled = false,
                        createdAt = nowMs,
                        updatedAt = nowMs,
                    ),
                ),
            )
            dao.insertState(ConversationStateEntity(selectedConversationId = conversationId))
        }
        val draftRepo = ConversationDraftRepository.get(app)
        val lease = draftRepo.open(ConversationSubject.chat(conversationId))
        draftRepo.save(lease, ConversationDraft(draft.prompt)).await()
        ContinueInChatResult(conversationId = conversationId, draft = draft)
    }
}
