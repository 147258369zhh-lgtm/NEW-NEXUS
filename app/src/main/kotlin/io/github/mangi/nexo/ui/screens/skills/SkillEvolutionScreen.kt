package io.github.mangi.nexo.ui.screens.skills

import io.github.mangi.nexo.ui.navigation.EntryBackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import io.github.mangi.nexo.agent.skill.*
import io.github.mangi.nexo.fork.learning.LearningDatabase
import io.github.mangi.nexo.ui.components.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.*
import io.github.mangi.nexo.ui.components.NexoSettingsSmallTitle as SmallTitle
import io.github.mangi.nexo.ui.components.NexoTextButton as TextButton
import io.github.mangi.nexo.ui.components.NexoIconButton as IconButton
import io.github.mangi.nexo.ui.components.NexoTextField as TextField
import io.github.mangi.nexo.ui.components.NexoSettingsSwitchPreference as SwitchPreference
import io.github.mangi.nexo.ui.components.NexoSettingsDropdownPreference as OverlayDropdownPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun SkillEvolutionScreen(onClose: () -> Unit) = LegacySkillEvolutionScreen(onClose)

internal enum class SkillEvolutionPresentation { Memory, Legacy }

/** Memory already calls with named `onBack`; the Skills route uses a trailing lambda.
 * Keep these call shapes separate so this UI change cannot alter the Capability Center path.
 */
@Composable
internal fun SkillEvolutionScreen(
    onBack: () -> Unit,
    presentation: SkillEvolutionPresentation = SkillEvolutionPresentation.Memory,
) {
    when (presentation) {
        SkillEvolutionPresentation.Memory -> MemorySkillEvolutionScreen(onBack)
        SkillEvolutionPresentation.Legacy -> LegacySkillEvolutionScreen(onBack)
    }
}

@Composable
private fun LegacySkillEvolutionScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val dao = remember { LearningDatabase.get(context).skillEvolutionDao() }
    val recipes by dao.observe().collectAsState(emptyList())
    var enabled by remember { mutableStateOf(SkillEvolution.enabled(context)) }
    var autoPublish by remember { mutableStateOf(SkillEvolution.autoPublish(context)) }
    var notice by remember { mutableStateOf(SkillEvolution.notice(context)) }
    var selected by remember { mutableStateOf<SkillRecipe?>(null) }
    var message by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    fun changeSettings(nextEnabled: Boolean = enabled, nextAutoPublish: Boolean = autoPublish) {
        if (saving) return
        saving = true
        scope.launch {
            try {
                val after = withContext(Dispatchers.IO) {
                    io.github.mangi.nexo.agent.control.NexoSettingsControlPlane.get(context).applyJson(
                        "settings.skill.evolution", org.json.JSONObject().put("value", org.json.JSONObject()
                            .put("enabled", nextEnabled).put("autoPublish", nextAutoPublish)),
                        io.github.zhh_lgtm.nexo.application.api.SettingsActorKind.LOCAL_USER, "skill_evolution")
                }
                enabled = after.getBoolean("enabled")
                autoPublish = after.getBoolean("autoPublish")
            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled
            } catch (_: Exception) { message = "设置未保存，请重试"
            } finally { saving = false }
        }
    }
    val target = selected
    if (target != null) {
        EntryBackHandler { selected = null }
        SkillRecipeDetail(target, onBack = { selected = null })
        return
    }
    LaunchedEffect(recipes) { notice = SkillEvolution.notice(context) }
    MiuixScaffoldPage("Skill 进化", onBack, actions = {
        IconButton(onClick = { SkillEvolution.enqueue(context, immediate = true); message = "已加入整理队列" }) { Icon(Icons.Rounded.Refresh, "整理 Skill 证据") }
    }) {
        item {
            SwitchPreference(title = "从任务结果学习", checked = enabled, enabled = !saving,
                onCheckedChange = { changeSettings(nextEnabled = it) })
        }
        item {
            SwitchPreference(title = "自动启用已验证的 Skill", checked = autoPublish, enabled = !saving,
                onCheckedChange = { changeSettings(nextAutoPublish = it) })
        }
        if (message.isNotBlank()) item { Text(message, modifier = Modifier.padding(horizontal = 16.dp), style = MiuixTheme.textStyles.footnote1) }
        notice?.let { current -> item { BasicComponent(
            title = "技能自学习",
            summary = current,
            endActions = { IconButton(onClick = {
                SkillEvolution.dismissNotice(context)
                notice = null
            }) { Icon(Icons.Rounded.Close, "关闭通知") } },
        ) } }
        item { SmallTitle("能力候选 · ${recipes.size}") }
        if (recipes.isEmpty()) item { ListEmptyState(title = "暂无能力候选", summary = "从任务结果提炼，或在会话输入「生成 Skill：用途和做法」", icon = Icons.Rounded.AutoAwesome) }
        recipes.forEach { recipe -> item(key = recipe.id) {
            var evidence by remember(recipe.updatedAt) { mutableIntStateOf(0) }
            LaunchedEffect(recipe.updatedAt) { evidence = withContext(Dispatchers.IO) { SkillEvolution.evidenceForDraft(context, recipe).size } }
            DetailListRow(recipe.title, "${skillRecipeState(recipe.state)} · $evidence / ${SkillEvolution.evidenceRequired(recipe)} 个来源 · ${skillScopeLabel(recipe.scope)}",
                Icons.Rounded.AutoAwesome, preview = recipe.description,
                value = if (recipe.version > 0) "v${recipe.version}${if (recipe.state == "update_butler_approved") " · 待更新" else ""}" else null,
                onClick = { selected = recipe })
        } }
    }
}

internal fun skillRecipeState(state: String) = when (state) {
    "user_draft" -> "文字草稿 · 未启用"
    "review" -> "待软件管家复核"
    "butler_approved" -> "已验证，等待确认发布"
    "update_collecting" -> "更新积累中"
    "update_butler_approved" -> "更新已验证，等待确认发布"
    "update_rejected" -> "更新未通过"
    "active" -> "已启用"
    "locked" -> "已锁定 · 保留当前版本"
    "rejected" -> "未通过，已拒绝"
    "paused" -> "已暂停"
    "merged" -> "已合并"
    "conflict" -> "文件版本冲突，已停用"
    else -> "积累中"
}

internal fun skillScopeLabel(scope: String): String = when {
    scope == "global" -> "全局"
    scope.startsWith("project:") -> "旧归档"
    scope.startsWith("meeting:") -> "会议室记忆"
    scope.startsWith("conversation:") -> "当前会话"
    scope.startsWith("task:") -> "任务记忆"
    else -> "当前范围"
}

@Composable
internal fun SkillRecipeDetail(initial: SkillRecipe, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val dao = remember { LearningDatabase.get(context).skillEvolutionDao() }
    var recipe by remember(initial.id) { mutableStateOf(initial) }
    var body by remember(initial.id) { mutableStateOf(initial.body) }
    var evidence by remember { mutableStateOf(emptyList<SkillExperience>()) }
    var versions by remember { mutableStateOf(emptyList<SkillRecipeVersion>()) }
    var eligibleEvidence by remember { mutableIntStateOf(0) }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var restoreTarget by remember { mutableStateOf<SkillRecipeVersion?>(null) }
    var mergeTargets by remember { mutableStateOf(emptyList<SkillRecipe>()) }
    LaunchedEffect(recipe.updatedAt) {
        val loaded = withContext(Dispatchers.IO) { Triple(dao.evidence(recipe.id), dao.versions(recipe.id), dao.recipes()) }
        eligibleEvidence = withContext(Dispatchers.IO) { SkillEvolution.evidenceForDraft(context, recipe).size }
        evidence = loaded.first; versions = loaded.second
        mergeTargets = loaded.third.filter { it.id != recipe.id && it.scope == recipe.scope && it.tools.lines().toSet() == recipe.tools.lines().toSet() && it.state !in setOf("rejected", "merged", "conflict", "locked", "user_draft") }
    }
    fun action(block: suspend () -> String) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                message = withContext(Dispatchers.IO) { block() }
                recipe = withContext(Dispatchers.IO) { dao.recipe(recipe.id) ?: recipe }
                body = recipe.body
            }
            catch (failure: Exception) { message = failure.message ?: "操作失败" }
            finally { busy = false }
        }
    }
    MiuixScaffoldPage(recipe.title, onBack, actions = {
        IconButton(
            enabled = !busy && recipe.state !in setOf("rejected", "merged", "conflict", "locked") &&
                eligibleEvidence >= SkillEvolution.evidenceRequired(recipe),
            onClick = { action { SkillEvolution.publish(context, recipe.id, recipe.updatedAt, body) } },
        ) { Icon(Icons.Rounded.Check, if (recipe.version > 0) "确认更新" else "确认启用") }
    }) {
        item { SmallTitle("${skillRecipeState(recipe.state)} · ${skillScopeLabel(recipe.scope)} · $eligibleEvidence / ${SkillEvolution.evidenceRequired(recipe)}") }
        if (message.isNotBlank()) item { Text(message, modifier = Modifier.padding(20.dp), style = MiuixTheme.textStyles.body2) }
        item { TextField(value = body, onValueChange = { body = it }, label = "技能正文", minLines = 12, maxLines = 40,
            enabled = !busy && recipe.state != "locked", modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) }
        item { SmallTitle(if (recipe.tools.isBlank()) "文字指引 · 无已验证工具，不授予权限" else "已验证工具") }
        recipe.tools.lines().filter(String::isNotBlank).forEach { name -> item(key = "tool:$name") {
            DetailListRow(io.github.mangi.nexo.agent.overlay.toolDisplayName(name), name, iconForTool(name))
        } }
        item { SmallTitle("来源 · ${evidence.size}") }
        evidence.take(20).forEach { source -> item(key = source.runId) {
            val proof = runCatching { org.json.JSONObject(source.digest) }.getOrNull()
            val task = proof?.optString("task").orEmpty()
            val sourceRun = proof?.optString("context_run").orEmpty()
            val label = when (source.state) { "accepted" -> when {
                sourceRun.isNotBlank() -> "上一轮已完成 · 有工具回执"
                SkillEvolution.isUserDraft(source) -> "用户要求生成"
                else -> "成功执行证据"
            }; "used_success" -> "调用后完成"; "used_failure" -> "调用后未完成"; else -> "来源记录" }
            DetailListRow(label, sourceRun.ifBlank { source.runId }, Icons.Rounded.ReceiptLong, preview = task.ifBlank { source.detail })
            proof?.optJSONArray("context_tools")?.let { tools ->
                val names = (0 until tools.length()).map { tools.optString(it) }.filter(String::isNotBlank)
                BasicComponent(title = "已核验工具回执", summary = names.joinToString("、") + "\n只证明原任务的工具返回成功，不证明拟稿已试跑，也不增加任何权限。")
            }
        } }
        item { SmallTitle("版本记录") }
        versions.forEach { version -> item(key = "version:${version.version}") {
            val canRestore = version.version < recipe.version && recipe.state !in setOf("conflict", "paused", "merged", "rejected")
            DetailListRow("v${version.version}", if (canRestore) "恢复为新版本" else "已发布记录", Icons.Rounded.History,
                onClick = { if (!busy && canRestore) restoreTarget = version })
        } }
        restoreTarget?.let { version -> item {
            BasicComponent(title = "恢复 v${version.version}？", summary = "恢复当时的正文和工具范围，另存为新版本，不删除历史。")
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TextButton("取消", modifier = Modifier.weight(1f), onClick = { restoreTarget = null })
                TextButton("确认恢复", enabled = !busy, modifier = Modifier.weight(1f), onClick = {
                    restoreTarget = null
                    action { SkillEvolution.restoreVersion(context, recipe.id, recipe.updatedAt, version.version) }
                })
            }
        } }
        if (recipe.version > 0 && recipe.state in setOf("active", "locked")) item {
            val locked = recipe.state == "locked"
            BasicComponent(title = if (locked) "解锁版本" else "锁定当前版本",
                summary = if (locked) "允许未来的执行证据生成更新草稿" else "继续使用当前版本，不再接受自动更新",
                onClick = { action { SkillEvolution.setLocked(context, recipe.id, recipe.updatedAt, !locked) } })
        }
        if (recipe.version == 0 && recipe.state !in setOf("merged", "user_draft") && mergeTargets.isNotEmpty()) item {
            OverlayDropdownPreference(title = "合并重复候选", items = listOf("选择目标技能") + mergeTargets.map { it.title }, selectedIndex = 0,
                onSelectedIndexChange = { index -> mergeTargets.getOrNull(index - 1)?.let { target -> action { SkillEvolution.merge(context, recipe.id, target.id, recipe.updatedAt); "来源证据已合并到 ${target.title}" } } })
        }
        item {
            Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                TextButton("暂停", enabled = !busy, modifier = Modifier.weight(1f), onClick = { action {
                    SkillEvolution.pause(context, recipe.id, recipe.updatedAt); "已暂停"
                } })
                TextButton("拒绝候选", enabled = !busy && recipe.version == 0, modifier = Modifier.weight(1f), onClick = { action {
                    SkillEvolution.reject(context, recipe.id, recipe.updatedAt); "已拒绝，后续同类经验不再自动提炼"
                } })
            }
        }
    }
}
