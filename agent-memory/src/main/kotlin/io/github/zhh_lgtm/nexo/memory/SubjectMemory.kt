package io.github.zhh_lgtm.nexo.memory


/** Memory ownership follows the user-visible subject, never a workspace or folder. */
object SubjectMemory {
    data class Access(val subject: AgentMemoryScope?, val task: AgentMemoryScope?) {
        val owner: AgentMemoryScope get() = subject ?: task ?: AgentMemoryScope.GLOBAL
        val readable: List<AgentMemoryScope> get() = listOfNotNull(AgentMemoryScope.GLOBAL, task, subject)
    }

    fun access(conversationId: String? = null, meetingId: String? = null, taskId: String? = null): Access {
        fun scope(type: AgentMemoryScopeType, id: String?) = id?.let { AgentMemoryScope.fromPath(type.path, it) }
        return Access(
            // A malformed meeting identifier must not attach a conversation as a fallback.
            if (meetingId != null) scope(AgentMemoryScopeType.MEETING, meetingId)
            else scope(AgentMemoryScopeType.CONVERSATION, conversationId),
            scope(AgentMemoryScopeType.TASK, taskId),
        )
    }

    data class ExplicitNote(val scope: AgentMemoryScope, val text: String, val layer: String = "core")

    sealed interface Command {
        val scope: AgentMemoryScope
        data class Write(override val scope: AgentMemoryScope, val topic: String, val content: String,
            val layer: String, val correction: Boolean) : Command
        data class Forget(override val scope: AgentMemoryScope, val target: String) : Command
    }

    private val rememberPattern = Regex("^(全局)?(?:请)?(?:帮我)?(?:记住|记一下|记下来|记录决议|记录结论)(?:[（(](核心|长期|任务|临时|其他)[）)])?(?:[ \t]*[:：][ \t]*|[ \t]+)(.+)$")
    private val revisePattern = Regex("^(全局)?(?:请)?(?:更正记忆|纠正记忆|更新记忆)[ \t]*[:：][ \t]*([^=＝:：]{2,80})[=＝:：](.+)$")
    private val forgetPattern = Regex("^(全局)?(?:请)?(?:忘记|忘掉|删除记忆)[ \t]*[:：][ \t]*(.+)$")
    private val namedTopic = Regex("^([^=＝:：]{2,80})[=＝](.+)$")

    fun isCommand(text: String): Boolean = listOf(rememberPattern, revisePattern, forgetPattern).any { it.matches(text.trim()) }

    private fun commandScope(global: String, scopes: List<AgentMemoryScope>): AgentMemoryScope? =
        if (global.isNotEmpty()) AgentMemoryScope.GLOBAL.takeIf { it in scopes }
        else scopes.lastOrNull { it.type in setOf(AgentMemoryScopeType.CONVERSATION, AgentMemoryScopeType.MEETING, AgentMemoryScopeType.TASK) }

    private fun safeBody(body: String, min: Int = 4) = body.length in min..600 && MemoryAutomationPolicy.allowed(body) && !MemoryAutomationPolicy.sensitive(body)

    fun command(text: String, scopes: List<AgentMemoryScope>): Command? {
        val input = text.trim()
        forgetPattern.matchEntire(input)?.let { match ->
            val target = match.groupValues[2].trim()
            return commandScope(match.groupValues[1], scopes)?.takeIf { target.length in 2..600 && !MemoryAutomationPolicy.sensitive(target) }
                ?.let { Command.Forget(it, target) }
        }
        revisePattern.matchEntire(input)?.let { match ->
            val topic = match.groupValues[2].trim()
            val content = match.groupValues[3].trim()
            return commandScope(match.groupValues[1], scopes)?.takeIf { topic.length >= 2 && safeBody(content, min = 1) && safeBody("$topic $content", min = 1) }
                ?.let { Command.Write(it, topic, content, "core", correction = true) }
        }
        val match = rememberPattern.matchEntire(input) ?: return null
        val scope = commandScope(match.groupValues[1], scopes) ?: return null
        val body = match.groupValues[3].trim()
        if (!safeBody(body)) return null
        val layer = when (match.groupValues[2]) {
            "长期" -> "long_term"
            "任务" -> "task"
            "临时" -> "working"
            "其他" -> "other"
            else -> "core"
        }
        val named = namedTopic.matchEntire(body)
        val content = named?.groupValues?.get(2)?.trim() ?: body
        if (!safeBody(content, min = if (named == null) 4 else 1)) return null
        return Command.Write(scope, named?.groupValues?.get(1)?.trim() ?: body.take(80), content, layer, correction = false)
    }

    fun explicitNote(text: String, scopes: List<AgentMemoryScope>): ExplicitNote? =
        (command(text, scopes) as? Command.Write)?.takeUnless { it.correction }?.let { ExplicitNote(it.scope, it.content, it.layer) }
}
