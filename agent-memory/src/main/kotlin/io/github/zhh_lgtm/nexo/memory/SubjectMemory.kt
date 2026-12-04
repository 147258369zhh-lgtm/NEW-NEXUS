package io.github.zhh_lgtm.nexo.memory


/** Memory ownership follows the user-visible subject, never a workspace or folder. */
object SubjectMemory {
    data class Access(val subject: AgentMemoryScope?, val task: AgentMemoryScope?, val project: AgentMemoryScope? = null) {
        val owner: AgentMemoryScope get() = subject ?: task ?: AgentMemoryScope.GLOBAL
        val readable: List<AgentMemoryScope> get() = listOfNotNull(AgentMemoryScope.GLOBAL, project, task, subject)
    }

    fun access(conversationId: String? = null, meetingId: String? = null, taskId: String? = null, projectId: String? = null): Access {
        fun scope(type: AgentMemoryScopeType, id: String?) = id?.let { AgentMemoryScope.fromPath(type.path, it) }
        return Access(
            // A malformed meeting identifier must not attach a conversation as a fallback.
            if (meetingId != null) scope(AgentMemoryScopeType.MEETING, meetingId)
            else scope(AgentMemoryScopeType.CONVERSATION, conversationId),
            scope(AgentMemoryScopeType.TASK, taskId),
            scope(AgentMemoryScopeType.PROJECT, projectId),
        )
    }

    data class ExplicitNote(val scope: AgentMemoryScope, val text: String, val layer: String = "core")

    sealed interface Command {
        val scope: AgentMemoryScope
        data class Write(override val scope: AgentMemoryScope, val topic: String, val content: String,
            val layer: String, val correction: Boolean, val preserveExistingRetention: Boolean = false) : Command
        data class Forget(override val scope: AgentMemoryScope, val target: String) : Command
    }

    // Anchor authorization to the actual human turn, never a quote, tool result or supplement.
    private val rememberPattern = Regex("""^(?:请\s*)?(全局\s*|在所有(?:会话|对话)中\s*)?(?:请\s*)?(?:帮我\s*|替我\s*)?(?:记住|记一下|记下来|记录决议|记录结论)(?:[（(](核心|长期|任务|临时|其他)[）)])?(?:\s*[:：，,]\s*|\s+|(?=我|以后|今后|下次|默认|优先|每次|会议|项目|本次|这个|这次|我们))(.+)$""")
    private val englishRemember = Regex("""^(?:please\s+)?(?:(globally)\s+)?remember(?:\s*[:,]\s*|\s+(?:that\s+)?)(.+)$""", RegexOption.IGNORE_CASE)
    private val nonStatement = Regex("""[?？]|^(?:(?:这[个件一点]?|这个内容|这条|刚才的(?:话|内容)|上面的(?:话|内容)|了|了吗|了么)[。.!！吗吧嘛]?|怎么.*|如何.*|是否.*|什么.*|(?:what|how|whether)\b.*|(?:this|that|it)(?:\s+(?:please|for me))?[.!]?)$""", RegexOption.IGNORE_CASE)
    private val personalPrefix = Regex("^(?:全局|个人(?:记忆)?)[ \t]*")
    private val projectPrefix = Regex("^项目(?:(?:记忆|中|里)[ \t]*|[ \t]+|(?=记住|记一下|记下来|更正记忆|忘记))")

    private val revisePattern = Regex("^(全局)?(?:请)?(?:更正记忆|纠正记忆|更新记忆)[ \t]*[:：][ \t]*([^=＝:：]{2,80})[=＝:：](.+)$")
    private val forgetPattern = Regex("^(全局)?(?:请)?(?:忘记|忘掉|删除记忆)[ \t]*[:：][ \t]*(.+)$")
    private val namedTopic = Regex("^([^=＝:：]{2,80})[=＝](.+)$")

    private fun splitScope(text: String): Pair<AgentMemoryScopeType?, String> {
        val value = text.trim().removePrefix("请").trimStart()
        personalPrefix.find(value)?.let { return AgentMemoryScopeType.GLOBAL to value.substring(it.range.last + 1) }
        projectPrefix.find(value)?.let { return AgentMemoryScopeType.PROJECT to value.substring(it.range.last + 1) }
        return null to text.trim()
    }

    fun isCommand(text: String): Boolean = listOf(rememberPattern, englishRemember, revisePattern, forgetPattern)
        .any { it.matches(splitScope(text).second) }

    private fun commandScope(global: String, scopes: List<AgentMemoryScope>, explicitScope: AgentMemoryScopeType?): AgentMemoryScope? = when {
        explicitScope != null -> scopes.lastOrNull { it.type == explicitScope }
        global.isNotBlank() -> AgentMemoryScope.GLOBAL.takeIf { it in scopes }
        else -> scopes.lastOrNull { it.type in setOf(AgentMemoryScopeType.CONVERSATION, AgentMemoryScopeType.MEETING, AgentMemoryScopeType.TASK) }
    }

    private fun safeBody(body: String, min: Int = 4) = body.length in min..600 && MemoryAutomationPolicy.allowed(body) && !MemoryAutomationPolicy.sensitive(body) &&
        !MemoryAutomationPolicy.attemptsContextOverride(body) &&
        body.none { it.isISOControl() || it in '\u202A'..'\u202E' || it in '\u2066'..'\u2069' }

    fun command(text: String, scopes: List<AgentMemoryScope>): Command? {
        val (explicitScope, input) = splitScope(text)
        forgetPattern.matchEntire(input)?.let { match ->
            val target = match.groupValues[2].trim()
            return commandScope(match.groupValues[1], scopes, explicitScope)?.takeIf { target.length in 2..600 && !MemoryAutomationPolicy.sensitive(target) }
                ?.let { Command.Forget(it, target) }
        }
        revisePattern.matchEntire(input)?.let { match ->
            val topic = match.groupValues[2].trim()
            val content = match.groupValues[3].trim()
            return commandScope(match.groupValues[1], scopes, explicitScope)?.takeIf { topic.length >= 2 && safeBody(content, min = 1) && safeBody("$topic $content", min = 1) }
                ?.let { Command.Write(it, topic, content, "core", correction = true, preserveExistingRetention = true) }
        }
        val chinese = rememberPattern.matchEntire(input)
        val english = if (chinese == null) englishRemember.matchEntire(input) else null
        val match = chinese ?: english ?: return null
        val body = match.groupValues.last().trim()
        val preference = if (explicitScope != AgentMemoryScopeType.PROJECT && chinese?.groupValues?.get(2) !in setOf("临时", "任务"))
            LayeredMemoryRouting.preference(body, scopes) else null
        if (preference != null) return preference
        val scope = commandScope(match.groupValues[1], scopes, explicitScope) ?: return null
        if (!safeBody(body) || nonStatement.containsMatchIn(body) ||
            body.startsWith('（') || body.startsWith('(') || body.startsWith('“') || body.startsWith('"')) return null
        val layer = when (chinese?.groupValues?.get(2)) {
            "长期" -> "long_term"
            "任务" -> "task"
            "临时" -> "working"
            "其他" -> "other"
            else -> when (scope.type) {
                AgentMemoryScopeType.PROJECT -> "project"
                else -> "core"
            }
        }
        val named = namedTopic.matchEntire(body)
        val content = named?.groupValues?.get(2)?.trim() ?: body
        if (!safeBody(content, min = if (named == null) 4 else 1) || nonStatement.containsMatchIn(content)) return null
        return Command.Write(scope, named?.groupValues?.get(1)?.trim() ?: body.take(80), content, layer, correction = false)
    }

    fun explicitNote(text: String, scopes: List<AgentMemoryScope>): ExplicitNote? =
        (command(text, scopes) as? Command.Write)?.takeUnless { it.correction }?.let { ExplicitNote(it.scope, it.content, it.layer) }
}
