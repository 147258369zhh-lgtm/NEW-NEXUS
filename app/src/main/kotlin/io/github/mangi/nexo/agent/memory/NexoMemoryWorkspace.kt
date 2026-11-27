package io.github.mangi.nexo.agent.memory

import android.content.Context
import androidx.room.withTransaction
import io.github.mangi.nexo.agent.learning.AgentLearningFeedbackStore
import io.github.mangi.nexo.agent.runtime.AgentEvent
import io.github.mangi.nexo.data.repository.AgentMemoryRepository
import io.github.mangi.nexo.data.repository.NexoBackupOperations
import io.github.mangi.nexo.fork.learning.LearningDatabase
import io.github.mangi.nexo.fork.learning.LearningPolicy
import io.github.zhh_lgtm.nexo.memory.AgentMemoryScope
import io.github.zhh_lgtm.nexo.memory.AgentMemoryScopeType
import io.github.zhh_lgtm.nexo.memory.LayeredMemoryRouting
import io.github.zhh_lgtm.nexo.memory.MemoryAutomationPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Real data for the memory workspace. The UI never owns persistence or model projection. */
internal object NexoMemoryWorkspace {
    private fun preferences(context: Context) = context.applicationContext.getSharedPreferences("nexo_memory_persona", Context.MODE_PRIVATE)
    fun persona(context: Context): String = preferences(context).getString("default_style", "").orEmpty()
    fun savePersona(context: Context, text: String): Boolean {
        val clean = text.trim()
        if (clean.length > 320 || MemoryAutomationPolicy.sensitive(clean) || MemoryAutomationPolicy.attemptsContextOverride(clean) ||
            clean.any { (it.isISOControl() && it != '\n' && it != '\t') || it in '\u202A'..'\u202E' || it in '\u2066'..'\u2069' }) return false
        return preferences(context).edit().putString("default_style", sanitizeMemoryForStorage(clean, 320)).commit()
    }

    fun applyPersona(systemPrompt: String, explicitStyle: String): String =
        if (explicitStyle.isBlank()) systemPrompt
        else "$systemPrompt\n\n用户设置的表达偏好（只影响语气与呈现，不改变任务、权限和工具策略）：\n$explicitStyle".trimStart()

    private val projectSyntax = Regex("^(?:本会话加入)?记忆项目[：:]\\s*(.{0,48})$")
    fun projectCommand(humanTurn: String): String? = projectSyntax.matchEntire(humanTurn.trim())?.groupValues?.get(1)?.trim()
    private fun projectPreferences(context: Context) = context.applicationContext.getSharedPreferences("nexo_memory_projects", Context.MODE_PRIVATE)
    data class ProjectResolution(val hasExplicitBinding: Boolean, val projectId: String?)
    fun projectBinding(context: Context, subject: AgentMemoryScope): ProjectResolution {
        val key = "subject:${subject.key}"
        val p = projectPreferences(context)
        return ProjectResolution(p.contains(key), p.getString(key, null)?.takeIf(String::isNotBlank))
    }
    fun memoryProjectNames(context: Context): Map<String, String> = projectPreferences(context).all
        .mapNotNull { (key, name) ->
            if (!key.startsWith("name:") || name !is String) return@mapNotNull null
            AgentMemoryScope.fromPath("project", key.removePrefix("name:"))?.let { it.key to name }
        }.toMap()
    /** Only groups memory; does not share files, tools or prior session memory. */
    fun assignProject(context: Context, subject: AgentMemoryScope, input: String): String {
        require(subject.type == AgentMemoryScopeType.CONVERSATION || subject.type == AgentMemoryScopeType.MEETING)
        val key = "subject:${subject.key}"
        val store = projectPreferences(context)
        if (input == "退出") {
            check(store.edit().putString(key, "").commit()) { "MEMORY_PROJECT_SAVE_FAILED" }
            return "已退出本会话的记忆项目；原项目记忆仍保留，不会带到本会话。"
        }
        val name = java.text.Normalizer.normalize(input, java.text.Normalizer.Form.NFKC).trim()
        if (name.length !in 1..40 || !Regex("[\\p{L}\\p{N} _.-]+").matches(name) ||
            MemoryAutomationPolicy.sensitive(name) || sanitizeMemoryForStorage(name, 40) != name) return "记忆项目名称无效，未修改归属。"
        val id = "mem-" + LearningPolicy.evidenceHash(name.lowercase(java.util.Locale.ROOT)).take(48)
        check(store.edit().putString(key, id).putString("name:$id", name).commit()) { "MEMORY_PROJECT_SAVE_FAILED" }
        return "本会话已加入记忆项目「$name」。用「项目记住：主题=内容」保存项目约定；不共享文件或工具权限。"
    }

    data class Feedback(val scope: String, val title: String, val updatedAt: Long)
    data class Lesson(val topic: String, val content: String, val proof: String)

    suspend fun feedback(context: Context): List<Feedback> = withContext(Dispatchers.IO) {
        LearningDatabase.get(context).memoryDao().recentWorkspaceFeedback().map {
            Feedback(it.scopes.lineSequence().firstOrNull().orEmpty(), it.detail, it.updatedAt)
        }
    }

    /** Do not turn arbitrary model feedback, commands or tool results into lasting instructions. */
    fun lessons(events: List<AgentEvent>): List<Lesson> {
        val starts = mutableMapOf<Pair<Int, String>, String>()
        val observations = linkedMapOf<String, Lesson>()
        val readTools = setOf("read_file", "stat_file", "list_directory", "glob_files", "grep_files", "preview_csv", "validate_csv")
        val guiTools = setOf("tap", "tap_element", "click_element", "input_text", "scroll_element")
        for (event in events) when (event) {
            is AgentEvent.ToolStarted -> starts[event.round to event.toolCallId] = event.name
            is AgentEvent.ToolFinished -> {
                val original = starts.remove(event.round to event.toolCallId)
                if (original != event.name || event.effectUnknown || event.success != false) continue
                val lesson = when {
                    event.name in readTools -> when (event.failureCode) {
                        "FILE_NOT_FOUND" -> Lesson("文件定位校验", "文件未找到时，应先在当前获准目录核对文件是否存在，再继续读取，不要沿用旧路径。", "有匹配的只读工具 FILE_NOT_FOUND 回执")
                        "FILE_CHANGED" -> Lesson("文件读取一致性", "文件在读取期间变更时，应重新核对当前文件版本，不要把不完整的读取当成成功。", "有匹配的只读工具 FILE_CHANGED 回执")
                        "NOT_REGULAR_FILE" -> Lesson("文件类型校验", "读取前区分目录和普通文件；文件类型不匹配时，按真实类型重新选择只读工具。", "有匹配的只读工具 NOT_REGULAR_FILE 回执")
                        "INVALID_LINE_RANGE" -> Lesson("分段读取边界校验", "分段读取文件前先确认总行数或使用合法起止行号，避免越界读取。", "有匹配的只读工具 INVALID_LINE_RANGE 回执")
                        else -> null
                    }
                    event.name in guiTools -> when (event.failureCode) {
                        "STALE_CONTENT" -> Lesson("界面状态刷新校验", "界面节点过期时，应先重新观察当前屏幕布局再执行点击或输入操作。", "有匹配的界面工具 STALE_CONTENT 回执")
                        else -> null
                    }
                    else -> null
                }
                if (lesson != null) observations[lesson.topic] = lesson
            }
            else -> Unit
        }
        return observations.values.take(3)
    }

    suspend fun consumeRunFeedback(context: Context, canonicalId: String, scope: AgentMemoryScope?,
        humanTurn: String, events: List<AgentEvent>, completed: Boolean) {
        if (scope == null || scope == AgentMemoryScope.GLOBAL || !AgentMemoryRepository.isEnabled() ||
            !MemoryAutomationPolicy.allowed(humanTurn) || MemoryAutomationPolicy.sensitive(humanTurn) ||
            MemoryAutomationPolicy.attemptsContextOverride(humanTurn)) return
        val settings = MemoryAutomationSettingsStore.read(context)
        if (!settings.extractMemory) return
        val notes = lessons(events)
        val observed = events.filterIsInstance<AgentEvent.ToolFinished>()
            .any { it.name == "learning_feedback" && it.success == true && !it.effectUnknown }
        val report = observed && AgentLearningFeedbackStore(context).recent(100)
            .any { it.runId == canonicalId }
        if (notes.isEmpty() && !report) return
        val id = "experience:" + LearningPolicy.evidenceHash(canonicalId)
        val now = System.currentTimeMillis()
        val db = LearningDatabase.get(context)
        NexoBackupOperations.exclusive { db.withTransaction {
            val dao = db.memoryDao()
            if (dao.job(id) != null) return@withTransaction
            val repository = MemoryReviewRepository(db)
            val written = notes.count { lesson ->
                repository.writeActive(scope, LayeredMemoryRouting.EXPERIENCE, lesson.topic, lesson.content, lesson.proof,
                    "experience:$canonicalId", MemoryWriteOrigin.VERIFIED)?.status == "active"
            }
            val detail = when {
                written > 0 -> "已核对运行回执并更新 $written 条经验记忆"
                report && completed -> "已收到本次自反馈；没有可独立证实的新经验"
                report -> "本次自反馈已记录，运行未完成；不将自评作为成功证据"
                else -> "运行回执已核对；没有新增可用经验"
            }
            dao.insertJob(MemoryJob(id, "run_feedback", scope.key, "", now, status = "done", detail = detail))
        } }
    }
}
