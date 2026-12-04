package io.github.mangi.nexo.agent.memory

import android.content.Context
import io.github.mangi.nexo.data.repository.AgentMemoryRepository
import io.github.mangi.nexo.data.repository.NexoBackupOperations
import io.github.zhh_lgtm.nexo.memory.AgentMemoryScope
import io.github.zhh_lgtm.nexo.memory.AgentMemoryScopeType
import io.github.zhh_lgtm.nexo.memory.MemoryAutomationPolicy
import org.json.JSONArray
import org.json.JSONObject

/** Tools read and write only the authorized effective SQLite scopes. */
internal class StructuredMemoryTools(private val context: Context) {
    private val repository get() = MemoryReviewRepository.open(context)

    suspend fun read(scope: AgentMemoryScope, args: JSONObject): JSONObject {
        if (!AgentMemoryRepository.isEnabled()) return failure("MEMORY_DISABLED", "记忆已关闭")
        val query = args.optString("query").trim().take(500)
        val rows = if (query.isEmpty()) repository.active(listOf(scope)) else repository.search(listOf(scope), query, 30)
        val offset = (args.optInt("start_line", 1).coerceAtLeast(1) - 1).coerceAtMost(rows.size)
        val budget = args.optInt("max_chars", 8_000).coerceIn(1_300, 16_000)
        val selected = JSONArray()
        var chars = 0
        for (i in offset until minOf(rows.size, offset + 30)) {
            val entry = rows[i]
            val item = JSONObject().put("id", entry.id).put("topic", entry.topic).put("content", entry.content)
                .put("layer", entry.layer).put("tier", entry.resolvedTier().wire).put("domain", entry.resolvedDomain().wire)
                .put("importance", entry.importance).put("access_count", entry.accessCount)
                .put("source_ref", entry.effectiveSourceRef()).put("updated_at", entry.updatedAt)
            val size = item.toString().length
            if (chars + size > budget && selected.length() > 0) break
            selected.put(item)
            chars += size
        }
        return JSONObject().put("ok", true).put("scope", scope.key).put("entries", selected)
            .put("has_more", offset + selected.length() < rows.size).put("next_start_line", offset + selected.length() + 1)
    }

    suspend fun write(scope: AgentMemoryScope, args: JSONObject, source: String, humanTurn: String): JSONObject {
        if (!AgentMemoryRepository.isEnabled()) return failure("MEMORY_DISABLED", "记忆已关闭")
        if (args.optString("mode", "append") != "append") return failure("MEMORY_ENTRY_ONLY", "只支持按条写入，不支持修改整个文档")
        val settings = MemoryAutomationSettingsStore.read(context)
        val quote = args.optString("evidence").trim()
        val requested = args.optString("kind") == "requested"
        if (quote.isEmpty() || !matchesHumanEvidence(quote, humanTurn) || !MemoryAutomationPolicy.allowed(humanTurn) ||
            MemoryAutomationPolicy.sensitive(humanTurn) || MemoryAutomationPolicy.attemptsContextOverride(humanTurn)) {
            return failure("MEMORY_EVIDENCE_INVALID", "只接受当前用户原话作为依据")
        }
        if (requested && !memoryRequest.containsMatchIn(quote)) {
            return failure("MEMORY_EVIDENCE_INVALID", "明确记忆请求需要引用用户提出记忆或更新的原话")
        }
        if (!requested && !settings.extractMemory) return failure("AUTO_MEMORY_DISABLED", "主动记忆已关闭")
        val origin = when {
            requested || args.optString("kind") == "stated" -> MemoryWriteOrigin.USER
            else -> MemoryWriteOrigin.INFERRED
        }
        val topic = args.optString("topic").trim()
        val content = args.optString("content").trim()
        if (topic.length !in 1..100 || content.length !in 1..1200 || humanTurn.isBlank()) {
            return failure("MEMORY_ENTRY_INVALID", "需要当前用户消息、主题和完整事实")
        }
        val requestedLayer = args.optString("layer").trim()
        val layer = when (scope.type) {
            AgentMemoryScopeType.GLOBAL -> when (requestedLayer) {
                "core" -> "core"
                "", "long_term" -> "long_term"
                else -> null
            }
            AgentMemoryScopeType.PROJECT -> if (requestedLayer in setOf("", "project", "long_term", "core")) "project" else null
            else -> when (requestedLayer) {
                "", "working" -> "working"
                "task", "long_term", "core" -> requestedLayer
                else -> null
            }
        } ?: return failure("MEMORY_LAYER_INVALID", "记忆层与所选范围不匹配；经验来自已验证结果")
        val result = NexoBackupOperations.exclusive {
            repository.writeActive(scope, layer, topic, content, quote, source, origin,
                if (scope.type in setOf(AgentMemoryScopeType.GLOBAL, AgentMemoryScopeType.PROJECT)) null
                else MemoryAutomationPolicy.layerExpiry(layer, scope, settings.retentionDays, System.currentTimeMillis()),
                args.optString("replaces_id").trim().takeIf(String::isNotEmpty),
                preserveExistingRetention = origin == MemoryWriteOrigin.USER && requestedLayer.isEmpty())
        } ?: return failure("MEMORY_NOT_SAVED", "未写入：依据不足、版本已变、或内容不符合写入规则")
        return JSONObject().put("ok", true).put("id", result.id).put("scope", result.scope)
            .put("layer", result.layer).put("status", result.status).put("active", true)
            .put("message", "已写入并生效")
    }

    private val memoryRequest = Regex("记住|记下来|记一下|帮我记|记到|保存|留着|更正|改成|更新|以后|今后|下次|remember|save|record|correct|from now on|next time|update", RegexOption.IGNORE_CASE)

    private fun matchesHumanEvidence(quote: String, humanTurn: String): Boolean {
        if (humanTurn.contains(quote)) return true
        val normQuote = normalizeEvidence(quote)
        if (normQuote.length < 2) return false
        return normalizeEvidence(humanTurn).contains(normQuote)
    }

    private fun normalizeEvidence(text: String): String = buildString(text.length) {
        for (ch in text) {
            if (ch.isLetterOrDigit() || Character.UnicodeScript.of(ch.code) == Character.UnicodeScript.HAN) {
                append(ch.lowercaseChar())
            }
        }
    }

    private fun failure(code: String, message: String) = JSONObject().put("ok", false).put("code", code).put("message", message)
}
