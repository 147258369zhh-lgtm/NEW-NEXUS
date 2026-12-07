package io.github.mangi.nexo.agent.skill

import android.content.Context
import androidx.room.withTransaction
import io.github.mangi.nexo.fork.learning.LearningDatabase
import io.github.zhh_lgtm.nexo.kernel.api.SkillEvolutionDiffDraft
import io.github.zhh_lgtm.nexo.kernel.api.SkillEvolutionEvidence
import io.github.zhh_lgtm.nexo.kernel.api.SkillEvolutionTriggerKind
import io.github.zhh_lgtm.nexo.memory.MemoryAutomationPolicy
import org.json.JSONObject

/**
 * Bridge extending evidence-gated Skill evolution to user-imported and GitHub-installed Skills
 * (non-`auto-*` IDs) while strictly preserving draft-review safety (never auto-overwriting disk).
 */
internal object SkillEvolutionInstalledBridge {
    const val INSTALLED_USER_STATE = "installed_user"
    const val DIGEST_TARGET_KEY = "installed_evolution_target"
    const val DIGEST_REVISION_KEY = "installed_evolution_revision"
    const val DIGEST_USER_CORRECTION_KEY = "installed_user_correction"

    private val envelopePattern = Regex(
        """(?i)</?(?:selected_skill|skill_instructions)(?:\s[^<>]*)?>|\[/?INST]|<\|[^\r\n]{1,64}\|>""",
    )
    private val singleUseScenario = Regex(
        """(?:仅限|[仅只]适用于)本次(?:任务|请求|运行)|不适用于(?:长期)?重复(?:任务|使用)|\bonly for (?:this|the current) (?:run|request|task)\b|\bnot (?:intended|suitable) for (?:repeated|recurring) use\b""",
        RegexOption.IGNORE_CASE,
    )

    internal data class InstalledSkillRef(
        val id: String,
        val name: String,
        val description: String,
        val body: String,
        val revision: String,
        val allowedTools: List<String>,
    )

    suspend fun resolveWritableInstalled(
        context: Context,
        skillId: String,
        dao: SkillEvolutionDao,
    ): InstalledSkillRef? {
        val cleanId = skillId.trim()
        if (cleanId.isEmpty()) return null
        if (dao.recipe(cleanId)?.let { it.version > 0 } == true) return null
        val index = SkillRuntime.createIndexService(context)
        val entry = runCatching {
            index.listSkillsForManagement().firstOrNull {
                it.id == cleanId && it.installed && it.enabled && it.source == USER_SKILL_SOURCE
            }
        }.getOrNull() ?: return null
        val body = runCatching {
            SkillRuntime.createLoader(context).load(entry, "skill-evolution-bridge")?.bodyMarkdown.orEmpty()
        }.getOrDefault("")
        val revision = runCatching { index.installedSkillRevision(entry).orEmpty() }.getOrDefault("")
        return InstalledSkillRef(
            id = entry.id,
            name = entry.name.ifBlank { entry.id },
            description = entry.description,
            body = body,
            revision = revision,
            allowedTools = entry.declaration.allowedTools,
        )
    }

    suspend fun resolveCaptureTarget(
        context: Context,
        readSkills: List<String>,
        triggerKind: SkillEvolutionTriggerKind,
        dao: SkillEvolutionDao,
    ): InstalledSkillRef? {
        if (!triggerKind.allowsEvolution) return null
        val distinct = readSkills.asSequence().map(String::trim).filter(String::isNotEmpty).distinct().toList()
        if (distinct.isEmpty()) return null
        return if (triggerKind == SkillEvolutionTriggerKind.EXPLICIT_USER_CORRECTION) {
            distinct.singleOrNull()?.let { resolveWritableInstalled(context, it, dao) }
        } else {
            distinct.firstNotNullOfOrNull { resolveWritableInstalled(context, it, dao) }
        }
    }

    suspend fun recordInstalledUse(
        installedEntries: List<SkillIndexEntry>,
        index: SkillIndexService,
        dao: SkillEvolutionDao,
        runId: String,
        skillId: String,
        successful: Boolean?,
        onlySkill: Boolean,
        startedAt: Long?,
    ) {
        val entry = installedEntries.firstOrNull {
            it.id == skillId && it.installed && it.source == USER_SKILL_SOURCE
        } ?: return
        val revision = runCatching { index.installedSkillRevision(entry).orEmpty() }.getOrDefault("")
        val attributed = successful.takeIf { onlySkill && startedAt != null && entry.enabled && revision.isNotBlank() }
        dao.insert(
            SkillExperience(
                runId = "usage:$runId:$skillId",
                scope = "global",
                digest = "installed",
                tools = revision,
                createdAt = System.currentTimeMillis(),
                state = when (attributed) {
                    true -> "used_success"
                    false -> "used_failure"
                    null -> "used_unconfirmed"
                },
                recipeId = skillId,
                detail = when (attributed) {
                    true -> "使用已安装技能后运行完成"
                    false -> "已安装技能流程失败，可结合恢复证据生成修订草稿"
                    null -> "运行、版本或结果未确认"
                },
            ),
        )
    }

    fun installedCatalogEntries(
        context: Context,
        readSkillIds: Set<String>,
        existingRecipeIds: Set<String>,
        scope: String,
    ): List<SkillRecipe> {
        val candidates = readSkillIds.asSequence()
            .map(String::trim)
            .filter { it.isNotEmpty() && it !in existingRecipeIds }
            .distinct()
            .take(6)
            .toList()
        if (candidates.isEmpty()) return emptyList()
        val index = SkillRuntime.createIndexService(context)
        val installed = runCatching {
            index.listSkillsForManagement().filter { it.installed && it.enabled && it.source == USER_SKILL_SOURCE }
        }.getOrDefault(emptyList()).associateBy { it.id }
        val loader = SkillRuntime.createLoader(context)
        return candidates.mapNotNull { id ->
            val entry = installed[id] ?: return@mapNotNull null
            val body = runCatching { loader.load(entry, "skill-evolution-catalog")?.bodyMarkdown.orEmpty() }
                .getOrDefault("")
            val revision = runCatching { index.installedSkillRevision(entry).orEmpty() }.getOrDefault("")
            SkillRecipe(
                id = entry.id,
                scope = scope,
                title = entry.name.ifBlank { entry.id },
                description = entry.description,
                body = body,
                tools = entry.declaration.allowedTools.joinToString("\n"),
                state = INSTALLED_USER_STATE,
                version = 1,
                revision = revision,
                updatedAt = 0L,
            )
        }
    }

    fun parseInstalledPatch(
        raw: String,
        existing: SkillRecipe,
        source: SkillExperience,
    ): SkillRecipe? {
        val cleaned = raw.trim().removePrefix("```json").removePrefix("```").removeSuffix("```").trim()
        val j = JSONObject(cleaned)
        if (!j.optBoolean("reusable", false)) return null
        val title = j.optString("title").trim().ifBlank { existing.title }
        val description = j.optString("scenario").trim().ifBlank { existing.description }
        require(title.length in 2..80 && description.length in 4..600) { "已安装 Skill 补丁标题或场景无效" }
        val triggers = j.optString("triggers").trim()
        if (triggers.isNotEmpty()) {
            require(!singleUseScenario.containsMatchIn(description) && !singleUseScenario.containsMatchIn(triggers)) {
                "Skill 需要适用于后续同类任务"
            }
        }
        val allowedTools = SkillEvolutionPatch.tools(source.tools) + SkillEvolutionPatch.tools(existing.tools)
        val usedTools = linkedSetOf<String>()
        val directBody = j.optString("body").trim()
        val body = if (directBody.length in 20..24_000) {
            directBody
        } else {
            val steps = j.getJSONArray("steps")
            require(steps.length() in 1..16)
            buildString {
                append("# ").append(title).append("\n\n## 适用场景\n").append(description)
                for ((field, label) in listOf("triggers" to "触发条件", "inputs" to "输入与前置条件")) {
                    val value = j.optString(field).trim()
                    if (value.isNotEmpty()) {
                        require(value.length in 2..1200)
                        append("\n\n## ").append(label).append('\n').append(value)
                    }
                }
                append("\n\n## 执行步骤\n")
                for (i in 0 until steps.length()) {
                    val step = steps.getJSONObject(i)
                    val names = step.optJSONArray("tools")
                    if (names != null) {
                        for (t in 0 until names.length()) {
                            val tool = names.getString(t)
                            if (allowedTools.isNotEmpty()) require(tool in allowedTools) { "未验证的工具" }
                            usedTools.add(tool)
                        }
                    }
                    append(i + 1).append(". ")
                        .append(step.getString("instruction").also { require(it.length in 4..1000) })
                        .append('\n')
                }
                for ((field, label) in listOf("outputs" to "输出", "verification" to "成功检查", "cautions" to "注意与适用边界")) {
                    val value = j.optString(field).trim()
                    if (value.isNotEmpty()) {
                        require(value.length in 2..1600)
                        append("\n## ").append(label).append('\n').append(value).append('\n')
                    }
                }
            }.trim()
        }
        val combined = "$title\n$description\n$body"
        require(body.length in 20..24_000) { "已安装 Skill 补丁正文长度无效" }
        require(
            combined.none { (it.isISOControl() && it !in "\t\r\n") || it in '\u202A'..'\u202E' || it in '\u2066'..'\u2069' } &&
                !envelopePattern.containsMatchIn(combined) &&
                !MemoryAutomationPolicy.sensitive(combined),
        ) { "Skill 补丁包含不安全字符、上下文标记或敏感资料" }
        return existing.copy(
            title = title,
            description = description,
            body = body,
            tools = usedTools.ifEmpty { SkillEvolutionPatch.tools(existing.tools) }.joinToString("\n"),
            state = INSTALLED_USER_STATE,
        )
    }

    fun resolveTrigger(metadata: JSONObject, correctionTarget: String): SkillEvolutionTriggerKind {
        val explicit = SkillEvolutionTriggerKind.fromWireValue(metadata.optString("evolution_trigger"))
        if (explicit.allowsEvolution) return explicit
        if (correctionTarget.isNotBlank() || metadata.optBoolean(DIGEST_USER_CORRECTION_KEY, false)) {
            return SkillEvolutionTriggerKind.EXPLICIT_USER_CORRECTION
        }
        return SkillEvolutionTriggerKind.NONE
    }

    suspend fun acceptInstalledProposal(
        context: Context,
        db: LearningDatabase,
        source: SkillExperience,
        proposal: SkillRecipe,
    ) {
        require(proposal.scope == source.scope)
        val dao = db.skillEvolutionDao()
        val metadata = runCatching { JSONObject(source.digest) }.getOrElse { JSONObject() }
        val trigger = resolveTrigger(metadata, metadata.optString("user_workflow_correction_target"))
        val eligible = canProposeInstalledDiff(context, metadata, proposal.id, proposal.body, trigger)
        val accepted = db.withTransaction {
            if (dao.experience(source.runId) != source || !source.awaitingReview) return@withTransaction false
            dao.update(
                if (eligible) source.copy(state = "accepted", recipeId = proposal.id, detail = "已生成用户/GitHub 技能变更草稿，等待审阅采纳")
                else source.copy(digest = "", state = "ignored", detail = "未满足已安装技能演化条件或内容无变更"),
            )
            eligible
        }
        if (accepted) {
            proposeDiffDraftForInstalled(context, source, metadata, proposal.id, proposal.title, proposal.body, trigger)
        }
    }

    fun canProposeInstalledDiff(
        context: Context,
        metadata: JSONObject,
        targetSkillId: String,
        proposedBody: String,
        trigger: SkillEvolutionTriggerKind,
    ): Boolean {
        if (!trigger.allowsEvolution || targetSkillId.isBlank()) return false
        val index = SkillRuntime.createIndexService(context)
        val installed = runCatching {
            index.listSkillsForManagement(forceRefresh = true).firstOrNull {
                it.id == targetSkillId && it.installed && it.source == USER_SKILL_SOURCE
            }
        }.getOrNull() ?: return false
        val expectedRevision = metadata.optString(DIGEST_REVISION_KEY).trim()
        if (expectedRevision.isNotEmpty() && metadata.optString(DIGEST_TARGET_KEY) == targetSkillId) {
            val currentRevision = runCatching { index.installedSkillRevision(installed).orEmpty() }.getOrDefault("")
            if (currentRevision.isNotEmpty() && currentRevision != expectedRevision) return false
        }
        val oldBody = runCatching {
            SkillRuntime.createLoader(context).load(installed, "skill-evolution-diff")?.bodyMarkdown.orEmpty()
        }.getOrDefault("")
        return SkillDiffEngine.diff(oldBody.trim(), proposedBody.trim()) != null
    }

    /**
     * Generates an evidence-gated [SkillEvolutionDiffDraft] for a writable user-imported or
     * GitHub-installed Skill without mutating the installed skill on disk until user adoption.
     * MUST be called outside Room transactions (reads [SkillRuntime] registry).
     */
    fun proposeDiffDraftForInstalled(
        context: Context,
        source: SkillExperience,
        metadata: JSONObject,
        targetSkillId: String,
        proposedTitle: String,
        proposedBody: String,
        trigger: SkillEvolutionTriggerKind,
    ): SkillEvolutionDiffDraft? {
        if (!trigger.allowsEvolution || targetSkillId.isBlank()) return null
        val index = SkillRuntime.createIndexService(context)
        val installed = runCatching {
            index.listSkillsForManagement(forceRefresh = true).firstOrNull {
                it.id == targetSkillId && it.installed && it.source == USER_SKILL_SOURCE
            }
        }.getOrNull() ?: return null
        val expectedRevision = metadata.optString(DIGEST_REVISION_KEY).trim()
        if (expectedRevision.isNotEmpty() && metadata.optString(DIGEST_TARGET_KEY) == targetSkillId) {
            val currentRevision = runCatching { index.installedSkillRevision(installed).orEmpty() }.getOrDefault("")
            if (currentRevision.isNotEmpty() && currentRevision != expectedRevision) return null
        }
        val oldBody = runCatching {
            SkillRuntime.createLoader(context).load(installed, "skill-evolution-diff")?.bodyMarkdown.orEmpty()
        }.getOrDefault("")
        return runCatching {
            SkillEvolutionEngine.proposeDiffDraft(
                context = context,
                skillId = installed.id,
                title = proposedTitle.trim().ifBlank { installed.name.ifBlank { installed.id } },
                oldBody = oldBody,
                proposedBody = proposedBody,
                evidence = buildEvidence(source, metadata, installed.id, trigger),
            )
        }.getOrNull()
    }

    suspend fun proposeEvolutionDrafts(
        context: Context,
        dao: SkillEvolutionDao,
        source: SkillExperience,
        metadata: JSONObject,
        existing: SkillRecipe?,
        publishedBody: String?,
        candidate: SkillRecipe,
        correctionTarget: String,
    ) {
        val trigger = resolveTrigger(metadata, correctionTarget)
        if (!trigger.allowsEvolution) return
        if (existing != null && existing.version > 0) {
            val baseBody = publishedBody ?: existing.body
            runCatching {
                SkillEvolutionEngine.proposeDiffDraft(
                    context = context,
                    skillId = candidate.id,
                    title = candidate.title,
                    oldBody = baseBody,
                    proposedBody = candidate.body,
                    evidence = buildEvidence(source, metadata, candidate.id, trigger),
                    baseVersion = existing.version,
                )
            }
        }
        val installedTargets = linkedSetOf<String>()
        metadata.optString(DIGEST_TARGET_KEY).trim().takeIf(String::isNotEmpty)?.let(installedTargets::add)
        metadata.optJSONArray("read_skills")?.let { arr ->
            for (i in 0 until arr.length()) {
                val id = arr.optString(i).trim()
                if (id.isNotEmpty() && id != candidate.id && dao.recipe(id)?.let { it.version > 0 } != true) {
                    installedTargets += id
                }
            }
        }
        for (targetId in installedTargets) {
            proposeDiffDraftForInstalled(
                context = context,
                source = source,
                metadata = metadata,
                targetSkillId = targetId,
                proposedTitle = candidate.title,
                proposedBody = candidate.body,
                trigger = trigger,
            )
        }
    }

    private fun buildEvidence(
        source: SkillExperience,
        metadata: JSONObject,
        skillId: String,
        trigger: SkillEvolutionTriggerKind,
    ): SkillEvolutionEvidence {
        val errorCodes = metadata.optJSONArray("evolution_error_codes")?.let { arr ->
            (0 until arr.length()).mapNotNull { arr.optString(it).takeIf(String::isNotBlank) }
        }.orEmpty().ifEmpty {
            if (trigger == SkillEvolutionTriggerKind.RECOVERED_AFTER_ERROR) listOf("RECOVERED_ERROR") else emptyList()
        }
        val excerpt = metadata.optString("evolution_correction_excerpt")
            .ifBlank { metadata.optString("task").take(200) }
            .ifBlank { if (trigger == SkillEvolutionTriggerKind.EXPLICIT_USER_CORRECTION) "用户纠正技能流程" else "" }
        return SkillEvolutionEvidence(
            runId = source.runId,
            skillId = skillId,
            triggerKind = trigger,
            errorCodes = errorCodes,
            correctionExcerpt = excerpt,
            verifiedTools = SkillEvolutionPatch.tools(source.tools).sorted(),
            timestampMs = source.createdAt.coerceAtLeast(0L),
        )
    }
}
