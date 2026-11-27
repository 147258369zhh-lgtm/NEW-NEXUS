package io.github.mangi.nexo.agent.memory

import io.github.zhh_lgtm.nexo.memory.MemoryAutomationPolicy
import io.github.zhh_lgtm.nexo.memory.SubjectMemory
import io.github.zhh_lgtm.nexo.memory.LayeredMemoryRouting
import android.content.Context
import android.os.PowerManager
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.room.withTransaction
import io.github.mangi.nexo.agent.runtime.AgentRunController
import io.github.mangi.nexo.data.repository.AgentMemoryRepository
import io.github.zhh_lgtm.nexo.memory.AgentMemoryScope
import io.github.mangi.nexo.data.repository.NexoBackupOperations
import io.github.mangi.nexo.data.repository.RuntimeConfigRepository
import io.github.mangi.nexo.data.model.ModelRolePurpose
import io.github.mangi.nexo.fork.learning.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicInteger

internal object MemoryAutomationCapture {
    val activeRuns = AtomicInteger(0)
    data class ExplicitReceipt(val message: String)
    private const val RECEIPT_PREFIX = "显式记忆 · "
    suspend fun capture(context: Context, runId: String, source: String, text: String, scopes: List<AgentMemoryScope>,
        allowExplicitNote: Boolean = true, confirmedConclusion: String? = null, humanTurn: String = text): ExplicitReceipt? {
        val s = MemoryAutomationSettingsStore.read(context)
        val memoryEnabled = AgentMemoryRepository.isEnabled()
        val allowsAutomatic = s.extractMemory && memoryEnabled
        val db by lazy { LearningDatabase.get(context) }
        val now = System.currentTimeMillis()
        val safeSource = source.take(256)
        val encodedScopes = scopes.distinctBy { it.key }.joinToString("\n") { it.key }
        // Commands from the human turn do not depend on an extraction model or idle conditions.
        // A durable, content-free receipt makes replay idempotent, even after a later forget.
        val direct = SubjectMemory.isCommand(humanTurn)
        val preference = if (!direct && allowExplicitNote && allowsAutomatic)
            LayeredMemoryRouting.preference(humanTurn, scopes) else null
        val working = if (!direct && allowExplicitNote && allowsAutomatic)
            LayeredMemoryRouting.workingNote(humanTurn, scopes) else null
        val command = if (allowExplicitNote && direct) SubjectMemory.command(humanTurn, scopes) else preference ?: working
        if (command != null || direct && !memoryEnabled) {
            if (!allowExplicitNote) return null
            if (!memoryEnabled) return ExplicitReceipt("记忆已关闭，未修改任何记忆。")
            return NexoBackupOperations.exclusive {
                db.withTransaction {
                    val dao = db.memoryDao()
                    dao.job(runId)?.let { prior ->
                        return@withTransaction ExplicitReceipt(if (prior.detail.startsWith(RECEIPT_PREFIX))
                            prior.detail.removePrefix(RECEIPT_PREFIX) + "（原请求回执，未重复写入）"
                        else "此请求已处理，未重复写入。")
                    }
                    val repository = MemoryReviewRepository(db)
                    val detail = when (command) {
                        is SubjectMemory.Command.Write -> {
                            val saved = repository.writeActive(command.scope, command.layer, command.topic, command.content,
                                humanTurn.trim(), safeSource, MemoryWriteOrigin.USER,
                                if (command.scope.type.path in setOf("global", "project") || command.scope == AgentMemoryScope.GLOBAL) null
                                else MemoryAutomationPolicy.layerExpiry(command.layer, command.scope, s.retentionDays, now))
                            if (saved != null) if (command.correction) "已更正并生效" else "已记入${if (command.scope == AgentMemoryScope.GLOBAL) "个人" else if (command.scope.type.path == "project") "项目" else "当前会话"}记忆"
                            else "未保存：内容不符合写入规则"
                        }
                        is SubjectMemory.Command.Forget -> {
                            val forgotten = repository.forget(command.scope, command.target)
                            if (forgotten > 0) "已忘记 $forgotten 条同名记忆" else "当前范围没有精确匹配的记忆"
                        }
                        null -> "未保存：范围、格式或敏感内容不符合要求"
                    }
                    dao.insertJob(MemoryJob(runId, safeSource, encodedScopes, "", now, status = "done", detail = RECEIPT_PREFIX + detail))
                    ExplicitReceipt(detail)
                }
            }
        }
        if (!MemoryAutomationPolicy.allowed(text)) return null
        val conclusion = confirmedConclusion?.takeIf { memoryEnabled && allowExplicitNote &&
            it.length in 7..1200 && MemoryAutomationPolicy.allowed(it) && !MemoryAutomationPolicy.sensitive(it) &&
            confirmation.matches(humanTurn.trim()) }
        val owner = scopes.lastOrNull { it != AgentMemoryScope.GLOBAL }
        if (conclusion != null && owner != null) {
            NexoBackupOperations.exclusive {
                db.withTransaction {
                    val dao = db.memoryDao()
                    if (dao.job(runId) != null) return@withTransaction
                    val saved = MemoryReviewRepository(db).writeActive(owner, "long_term", "已确认结论",
                        conclusion, humanTurn.trim(), safeSource, MemoryWriteOrigin.USER,
                        MemoryAutomationPolicy.layerExpiry("long_term", owner, s.retentionDays, now))
                    val detail = when (saved?.status) {
                        "active" -> "用户确认的结论已生效"
                        null -> "确认的结论未通过写入规则"
                        else -> "已收到确认，结论与已有记忆冲突"
                    }
                    dao.insertJob(MemoryJob(runId, safeSource, encodedScopes, "", now, status = "done", detail = detail))
                }
            }
            return null
        }
        return null
    }

    private val confirmation = Regex("^(?:确认结论|确认决议|就按这个方案定了|按这个方案定了)[。！!！]?$")

}

internal class MemoryMaintenanceWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result = try {
        gate.withLock { withContext(Dispatchers.IO) {
        val context = applicationContext
        val settings = MemoryAutomationSettingsStore.read(context)
        val manual = inputData.getBoolean("manual", false)
        fun status(text: String) = MemoryAutomationSettingsStore.status(context, text)
        if (!manual && !settings.idleEnabled) return@withContext Result.success()
        if (MemoryAutomationCapture.activeRuns.get() > 0) { status("等待 Agent 任务完成"); return@withContext Result.retry() }
        if (!manual && settings.screenOffOnly && context.getSystemService(PowerManager::class.java).isInteractive) {
            status("等待熄屏"); return@withContext Result.retry()
        }
        val now = System.currentTimeMillis()
        if (!manual && now - MemoryAutomationSettingsStore.lastActivity(context) < settings.quietMinutes * 60_000L) {
            status("等待空闲 ${settings.quietMinutes} 分钟"); return@withContext Result.retry()
        }
        val db = LearningDatabase.get(context); val dao = db.memoryDao()
        val memoryEnabled = settings.extractMemory && AgentMemoryRepository.isEnabled()
        if (!memoryEnabled) { status("自动提取已关闭"); return@withContext Result.success() }
        NexoBackupOperations.exclusive {
            dao.recoverJobs()
            dao.pruneJobs(now - 30L * 86_400_000)
        }
        suspend fun replaceIfCurrent(expected: MemoryJob, replacement: MemoryJob): Boolean = db.withTransaction {
            if (dao.job(expected.id) != expected) return@withTransaction false
            dao.updateJob(replacement)
            true
        }
        suspend fun learningBudgetExhausted() = dao.attemptsSince(now - 86_400_000L) >= settings.dailyLimit
        var processed = 0
        repeat(settings.batchSize) {
            ensureActive()
            if (MemoryAutomationCapture.activeRuns.get() > 0) return@repeat
            if (learningBudgetExhausted()) { status("今日学习额度已用完（每日 ${settings.dailyLimit} 次）"); return@withContext Result.success() }
            val job = dao.nextJob() ?: return@repeat
            if (now - job.createdAt > 7L * 86_400_000) { NexoBackupOperations.exclusive { replaceIfCurrent(job, job.copy(text = "", status = "expired", detail = "来源超过 7 天", updatedAt = now)) }; return@repeat }
            val config = RuntimeConfigRepository.currentRuntimeConfig()?.let { primary ->
                RuntimeConfigRepository.modelRoleRuntimeConfig(ModelRolePurpose.MEMORY, primary)
            } ?: run { status("等待配置可用模型"); return@withContext Result.success() }
            MaintenanceEligibility.reason(context, settings, config, manual, learningBudgetExhausted())?.let { reason -> status(reason); return@withContext Result.retry() }
            val working = job.copy(status = "running", attempts = job.attempts + 1, updatedAt = System.currentTimeMillis())
            if (!NexoBackupOperations.exclusive { replaceIfCurrent(job, working) }) return@repeat
            val controller = AgentRunController()
            val requestStarted = System.nanoTime()
            val watchdog = launch {
                while (isActive) {
                    delay(500)
                    if (System.nanoTime() - requestStarted > 90_000_000_000L ||
                        MemoryAutomationCapture.activeRuns.get() > 0 ||
                        MaintenanceEligibility.reason(context, MemoryAutomationSettingsStore.read(context), config, manual) != null) controller.cancel()
                }
            }
            status("正在整理第 ${processed + 1} 个来源")
            try {
                val keys = job.scopes.lines().filter { it.isNotBlank() }
                val entries = withTimeout(90_000) { runInterruptible { MemoryAutomaticExtractor.extract(context, config, job.text, keys, controller, job.id) } }
                NexoBackupOperations.exclusive { db.withTransaction {
                    // A logical restore discards old sources, including an extraction already in flight.
                    if (dao.job(working.id) != working) return@withTransaction
                    val repo = MemoryReviewRepository(db)
                    var proposals = 0
                    for (item in entries) {
                        val alias = MemoryAutomaticExtractor.resolveAutomaticScope(item.scope, keys, item.evidence) ?: continue
                        val kind = LearningKind.fromWire(item.kind) ?: continue
                        if (kind == LearningKind.PREFERENCE && !settings.capturePreferences) continue
                        if (kind == LearningKind.FACT && !settings.captureDecisions) continue
                        // Reusable procedures come from verified Skill runs, not free-form extraction.
                        if (!MemoryAutomaticExtractor.isExperience(kind) && item.target == "memory") {
                            val scope = MemoryAutomationPolicy.parseScope(alias)
                            // Extracted interpretations can propose a correction, not silently replace a fact.
                            // Base renewal on when the user spoke, not when a deferred worker ran.
                            val expiry = MemoryAutomationPolicy.layerExpiry(item.layer, scope, settings.retentionDays, job.createdAt)
                            repo.propose(scope, item.layer, item.topic, item.content, item.evidence, job.source,
                                expiry, reaffirmedAt = job.createdAt.takeUnless { item.correction })?.let { proposals++ }
                        }
                    }
                    dao.updateJob(working.copy(text = "", status = "done",
                        detail = if (proposals == 0) "已检查，未产生可保留的候选" else "已整理，处理候选 $proposals 条（含去重）", updatedAt = System.currentTimeMillis()))
                    processed++
                } }
            } catch (busy: io.github.mangi.nexo.data.repository.NexoBackupBusyException) {
                // A restore or save may be committing. The next worker reconciles the running row.
                return@withContext Result.retry()
            } catch (timeout: TimeoutCancellationException) {
                replaceIfCurrent(working, working.copy(status = if (working.attempts >= 3) "failed" else "queued",
                    text = if (working.attempts >= 3) "" else working.text, detail = "整理超时", updatedAt = System.currentTimeMillis()))
                status("整理超时，稍后重试")
                return@withContext Result.success()
            } catch (cancelled: CancellationException) {
                controller.cancel()
                withContext(NonCancellable) { replaceIfCurrent(working, working.copy(status = "queued", detail = "等待下次空闲", updatedAt = System.currentTimeMillis())) }
                throw cancelled
            } catch (failure: Exception) {
                val modelFailure = failure as? io.github.mangi.nexo.agent.model.AgentModelFailure
                val budgetDenied = modelFailure != null && MaintenanceEligibility.isBudgetDenial(modelFailure.code)
                val yields = budgetDenied || modelFailure != null &&
                    modelFailure.code in setOf("RESOURCE_YIELD", "BACKUP_IN_PROGRESS", "DATA_RESTORE_PENDING")
                if (controller.isCancelled || yields) {
                    replaceIfCurrent(working, working.copy(status = "queued", attempts = job.attempts,
                        detail = if (budgetDenied) "预算不足，等待下次空闲" else "等待下次空闲",
                        updatedAt = System.currentTimeMillis()))
                    status(if (budgetDenied) "预算不足，等待下次空闲" else "等待下次空闲")
                    return@withContext Result.success()
                }
                replaceIfCurrent(working, working.copy(status = if (working.attempts >= 3) "failed" else "queued",
                    text = if (working.attempts >= 3) "" else working.text, detail = "整理未完成：${failure.javaClass.simpleName}", updatedAt = System.currentTimeMillis()))
                status("整理未完成，稍后重试")
                return@withContext Result.success()
            } finally { controller.cancel(); watchdog.cancel() }
        }
        status(if (processed > 0) "本次已整理 $processed 个来源" else "暂无待整理来源")
        Result.success()
        } }
    } catch (_: io.github.mangi.nexo.data.repository.NexoBackupBusyException) { Result.retry() }
    companion object { private val gate = Mutex() }
}
