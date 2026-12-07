package io.github.zhh_lgtm.nexo.memory

/** Scope is access control. Layer is intent/retention, never a way to widen access. */
object LayeredMemoryRouting {
    const val EXPERIENCE = "experience"
    const val EPISODIC = "episodic"
    val storageLayers = setOf("core", "project", "task", "long_term", "working", "other", EXPERIENCE, EPISODIC)

    private val lasting = Regex("^(?:以后|今后|从今以后|以后都|今后都)[，,：:\\s]*")
    private val temporary = Regex("这次|这回|本[次轮]|当前会话|仅限|一次性|本项目|这个项目|下次先")
    private val quoted = Regex("[?？\\r\\n`「」“”\"<>;；|&$\\\\]")
    private val formats = Regex("^(?:我(?:的)?|请)?(?:整理|写|输出|写的|输出的)?(报告|文档|总结|交付说明)[，,\\s]*(?:请|都|默认|优先|尽量)?(?:用|使用|采用|输出为)\\s*(Markdown|纯文本|JSON|表格|简体中文|繁体中文|英文)\\s*(?:格式)?[。！! ]*$", RegexOption.IGNORE_CASE)
    private val language = Regex("^(?:请|都)?(?:用|使用)\\s*(简体中文|繁体中文|中文|英文)\\s*(?:回答|回复)[。！! ]*$", RegexOption.IGNORE_CASE)
    private val style = Regex("^(?:请|都)?(?:先给结论[，,、 ]*再给(?:证据|解释|细节)|(?:回复|回答)简洁(?:一点)?|(?:回复|回答)详细(?:一点)?)[。！! ]*$")
    private val formatTopics = mapOf("报告" to "报告格式", "文档" to "文档格式", "总结" to "总结格式", "交付说明" to "交付说明格式")

    /** Only narrow, human-authored, enduring preferences may auto-activate in personal memory. */
    fun preference(humanTurn: String, scopes: List<AgentMemoryScope>): SubjectMemory.Command.Write? {
        if (AgentMemoryScope.GLOBAL !in scopes) return null
        val text = humanTurn.trim()
        if (text.length !in 6..100 || temporary.containsMatchIn(text) || quoted.containsMatchIn(text) ||
            !MemoryAutomationPolicy.allowed(text) || MemoryAutomationPolicy.sensitive(text)) return null
        val prefix = lasting.find(text) ?: return null
        val body = text.substring(prefix.range.last + 1).trim()
        val topic = formats.matchEntire(body)?.groupValues?.get(1)?.let(formatTopics::get)
            ?: "回复语言".takeIf { language.matches(body) }
            ?: "回复风格".takeIf { style.matches(body) } ?: return null
        return SubjectMemory.Command.Write(AgentMemoryScope.GLOBAL, topic, body.trimEnd('。', '！', '!'), "core", correction = true)
    }

    private val workingNote = Regex("^(?:本会话|本轮)?(进度|待办|下一步|临时约定)[：:]\\s*(.{1,240})$")

    /** Explicit work-state notes expire; their contents are never promoted out of the work subject. */
    fun workingNote(humanTurn: String, scopes: List<AgentMemoryScope>): SubjectMemory.Command.Write? {
        val owner = scopes.lastOrNull { it.type in setOf(AgentMemoryScopeType.CONVERSATION, AgentMemoryScopeType.MEETING, AgentMemoryScopeType.TASK) }
            ?: return null
        val match = workingNote.matchEntire(humanTurn.trim()) ?: return null
        val body = match.groupValues[2].trim()
        if (body.isBlank() || quoted.containsMatchIn(body) || !MemoryAutomationPolicy.allowed(body) ||
            MemoryAutomationPolicy.sensitive(body) || MemoryAutomationPolicy.attemptsContextOverride(body)) return null
        return SubjectMemory.Command.Write(owner, match.groupValues[1], body, "working", correction = true)
    }

    /** Fail closed if no scoped owner; no run observation ever becomes a global personality rule. */
    fun experienceScope(access: SubjectMemory.Access): AgentMemoryScope? = access.project ?: access.subject ?: access.task
}
