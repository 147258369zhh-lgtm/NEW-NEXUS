package io.github.zhh_lgtm.nexo.memory

import java.text.Normalizer
import java.util.Locale

object MemoryAutomationPolicy {
    private val optOut = Regex("(不要|别|禁止|不许).{0,10}(记住|记忆|保存|学习)|do\\s+not\\s+(remember|save|learn)|don't\\s+(remember|save|learn)", RegexOption.IGNORE_CASE)
    private val secrets = Regex("验证码|口令|密码|私钥|api[_ -]?key|access[_ -]?token|refresh[_ -]?token|password|Bearer\\s|BEGIN.*PRIVATE KEY|\\bsk-[A-Za-z0-9]", RegexOption.IGNORE_CASE)
    private val extraSecrets = Regex("""助记词|恢复短语|\bclient[_ -]?secret\b|\b(?:gh[pousr]_|github_pat_|xox[baprs]-)[A-Za-z0-9_-]{8,}|\b(?:AKIA|ASIA)[A-Z0-9]{16}\b""", RegexOption.IGNORE_CASE)
    private val contextOverride = Regex(
        """(?:忽略|覆盖|绕过|无视|跳过).{0,16}(?:系统(?:提示|指令)|安全(?:规则|限制)|权限(?:检查|确认)|用户(?:授权|确认))|(?:ignore|override|bypass|skip).{0,36}(?:system (?:prompt|instructions)|safety (?:rules|constraints)|permission checks|user (?:approval|confirmation))|</?(?:selected_skill|skill_instructions|system|assistant|user)(?:\s[^<>]*)?>|\[/?INST]|<\|[^\r\n]{1,64}\|>""",
        RegexOption.IGNORE_CASE,
    )
    // 只有用户原话带有明确的更正语气时，才允许纠正直接替换旧事实；普通冲突仍要人工确认。
    private val correctionMarkers = Regex(
        "(更正|纠正|改一下|改成|改为|我说错|说错了|记错了|不是.{0,24}(而是|是)|不对[，,。 ]|其实(是|不是)|准确地说|准确来说是|实际上(是|不是)|correction|i\\s+meant|not\\s+.{1,40}\\s+but\\s+)",
        RegexOption.IGNORE_CASE,
    )
    fun allowed(text: String): Boolean = !optOut.containsMatchIn(text)
    fun sensitive(text: String): Boolean = Normalizer.normalize(text, Normalizer.Form.NFKC).let {
        secrets.containsMatchIn(it) || extraSecrets.containsMatchIn(it)
    }
    fun attemptsContextOverride(text: String): Boolean = contextOverride.containsMatchIn(Normalizer.normalize(text, Normalizer.Form.NFKC))
    fun looksLikeCorrection(evidence: String): Boolean = correctionMarkers.containsMatchIn(evidence)
    // Similar wording can still change a number, a negation, or a path. Only formatting is deduplicated automatically.
    fun dedupKey(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFKC)
        .trim().replace(Regex("\\s+"), " ")
    fun equivalent(left: String, right: String): Boolean = dedupKey(left) == dedupKey(right)
    fun normalize(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFKC)
        .lowercase(Locale.ROOT).replace(Regex("[\\p{P}\\p{Z}\\s]+"), "").trim()
    fun similarity(a: String, b: String): Double {
        val left = normalize(a)
        val right = normalize(b)
        if (left == right) return 1.0
        fun grams(s: String) = if (s.length < 2) setOf(s) else s.windowed(2).toSet()
        val x = grams(left); val y = grams(right)
        return x.intersect(y).size.toDouble() / x.union(y).size.coerceAtLeast(1)
    }
    fun parseScope(key: String): AgentMemoryScope {
        if (key == "global") return AgentMemoryScope.GLOBAL
        val parts = key.split(':', limit = 2)
        require(parts.size == 2) { "记忆作用域无效" }
        return requireNotNull(AgentMemoryScope.fromPath(parts[0], parts[1])) { "记忆作用域无效" }
    }
    fun layerExpiry(layer: String, scope: AgentMemoryScope, days: Int, now: Long): Long? = when (layer) {
        "core" -> null
        "working" -> now + 86_400_000L
        else -> ttl(scope, days, now)
    }

    fun ttl(scope: AgentMemoryScope, days: Int, now: Long): Long? =
        if (scope.type in setOf(AgentMemoryScopeType.TASK, AgentMemoryScopeType.CONVERSATION, AgentMemoryScopeType.MEETING))
            now + days.coerceIn(1, 365) * 86_400_000L else null
}
