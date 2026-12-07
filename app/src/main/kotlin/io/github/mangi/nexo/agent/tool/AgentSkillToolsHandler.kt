package io.github.mangi.nexo.agent.tool

import android.content.Context
import io.github.mangi.nexo.agent.plugin2.GitHubPluginProject
import io.github.mangi.nexo.agent.plugin2.Plugin2ManifestParser
import io.github.mangi.nexo.agent.runtime.AgentRunCancelledException
import io.github.mangi.nexo.agent.skill.GitHubSkillInspection
import io.github.mangi.nexo.agent.skill.GitHubSkillRepository
import io.github.mangi.nexo.agent.skill.GitHubSkillRepositoryParser
import io.github.mangi.nexo.agent.skill.GitHubSkillSourceException
import io.github.mangi.nexo.agent.skill.PublicGitHubSkillSource
import io.github.mangi.nexo.agent.skill.SkillCompatibilityChecker
import io.github.mangi.nexo.agent.skill.SkillDiffEngine
import io.github.mangi.nexo.agent.skill.SkillEvolutionEngine
import io.github.mangi.nexo.agent.skill.SkillIndexService
import io.github.zhh_lgtm.nexo.kernel.api.SkillEvolutionDraftStatus
import io.github.mangi.nexo.agent.skill.SkillInstallErrorCode
import io.github.mangi.nexo.agent.skill.SkillInstallResult
import io.github.mangi.nexo.agent.skill.SkillLoader
import io.github.mangi.nexo.agent.skill.SkillPackageInstaller
import io.github.mangi.nexo.agent.skill.SkillParser
import io.github.mangi.nexo.agent.skill.SkillResourceReadResult
import io.github.mangi.nexo.agent.skill.SkillResourceReader
import io.github.mangi.nexo.agent.skill.SkillTextPage
import io.github.mangi.nexo.agent.terminal.TerminalExecutionContext
import io.github.mangi.nexo.agent.terminal.TerminalRuntime
import io.github.zhh_lgtm.nexo.toolpermissions.AgentToolPolicy
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** Handles `skills_*` local agent tool calls extracted from [AgentLocalTools]. */
internal class AgentSkillToolsHandler(
    private val context: Context,
    private val skillIndexService: SkillIndexService?,
    private val skillLoader: SkillLoader?,
    private val skillResourceReader: SkillResourceReader?,
    private val githubSkillSource: PublicGitHubSkillSource?,
    private val skillPackageInstaller: SkillPackageInstaller?,
    runAvailableSkillIds: Set<String>,
    pendingSkillConflict: PendingSkillConflictCapability?,
    private val preparedGitHubPlugins: ConcurrentHashMap<String, GitHubPluginProject>,
    private val terminalExecutionContext: TerminalExecutionContext,
    private val prepareWorkspace: () -> Unit,
    private val isClosed: () -> Boolean,
) {
    private val runAvailableSkillIds = runAvailableSkillIds
        .mapTo(mutableSetOf(), SkillParser::normalizeSkillLookup)
    private val mutatedSkillIds = ConcurrentHashMap.newKeySet<String>()
    private val skillTreeMutationUncertain = AtomicBoolean(false)
    private val pendingSkillConflict = AtomicReference(pendingSkillConflict)
    private val inspectedGitHubSnapshots =
        ConcurrentHashMap<String, GitHubInspectionSnapshot>()

    fun close() {
        githubSkillSource?.close()
        inspectedGitHubSnapshots.clear()
    }

    fun skillsList(args: JSONObject): String {
        if (skillTreeMutationUncertain.get()) return nextTurnRequired("Skill 树")
        val indexService = skillIndexService
            ?: return errorResult("SKILLS_UNAVAILABLE", "技能服务未初始化")
        val query = args.optString("query").trim().lowercase()
        val limit = args.optInt("limit", 50).coerceIn(1, 200)
        val entries = indexService.listInstalledSkills()
            .filter { entry -> SkillCompatibilityChecker.evaluate(entry).available }
            .filter { entry -> isVisibleInCurrentRun(entry.id) }
            .filter { entry ->
                if (query.isBlank()) true
                else listOf(entry.id, entry.name, entry.description, entry.skillFilePath, entry.rootPath)
                    .any { it.lowercase().contains(query) }
            }
            .take(limit)
        val items = JSONArray()
        entries.forEach { entry ->
            val capabilities = JSONArray()
            if (entry.hasScripts) capabilities.put("scripts")
            if (entry.hasReferences) capabilities.put("references")
            if (entry.hasAssets) capabilities.put("assets")
            if (entry.hasEvals) capabilities.put("evals")
            items.put(
                JSONObject()
                    .put("id", entry.id)
                    .put("name", entry.name)
                    .put("description", entry.description)
                    .put("enabled", entry.enabled)
                    .put("source", entry.source)
                    .put("version", entry.provenance?.version ?: entry.declaration.version ?: JSONObject.NULL)
                    .put("priority", entry.declaration.priority)
                    .put("declaredTools", JSONArray(entry.declaration.allowedTools))
                    .put("rootPath", entry.rootPath)
                    .put("skillFilePath", entry.skillFilePath)
                    .put("capabilities", capabilities)
            )
        }
        return JSONObject()
            .put("ok", true)
            .put("query", query)
            .put("count", entries.size)
            .put("items", items)
            .toString()
    }

    fun skillsRead(args: JSONObject): String {
        if (skillTreeMutationUncertain.get()) return nextTurnRequired("Skill 树")
        val indexService = skillIndexService
            ?: return errorResult("SKILLS_UNAVAILABLE", "技能服务未初始化")
        val loader = skillLoader
            ?: return errorResult("SKILLS_UNAVAILABLE", "技能加载器未初始化")
        val skillId = args.optString("skillId").trim()
        if (skillId.isBlank()) return errorResult("MISSING_PARAM", "缺少 skillId")
        val maxChars = args.optInt("maxChars", 16_000).coerceIn(512, 64_000)
        val entry = indexService.findInstalledSkill(skillId)
            ?: return errorResult("NOT_FOUND", "未找到 skill：$skillId")
        if (!isVisibleInCurrentRun(entry.id)) return nextTurnRequired(entry.id)
        val compat = SkillCompatibilityChecker.evaluate(entry)
        if (!compat.available) return errorResult("INCOMPATIBLE", compat.reason ?: "当前环境不可用")
        val resolved = loader.load(entry, "agent 主动读取 skill")
            ?: return errorResult("READ_FAILED", "读取 SKILL.md 失败：${entry.skillFilePath}")
        val page = try { SkillTextPage.read(resolved.bodyMarkdown, skillTextOffset(args), maxChars) }
            catch (error: IllegalArgumentException) { return errorResult("INVALID_OFFSET", error.message ?: "offset 无效") }
        val references = JSONArray()
        resolved.loadedReferences.forEach { references.put(it) }
        val frontmatter = JSONObject()
        resolved.frontmatter.forEach { (k, v) -> frontmatter.put(k, v) }
        val pendingDraftCount = SkillEvolutionEngine.listPendingDrafts(context, entry.id).size
        val immutableVersionCount = SkillEvolutionEngine.listVersionsBlocking(context, entry.id).size
        return JSONObject()
            .put("ok", true)
            .put("id", entry.id)
            .put("name", entry.name)
            .put("description", entry.description)
            .put("source", entry.source)
            .put("version", entry.provenance?.version ?: entry.declaration.version ?: JSONObject.NULL)
            .put("priority", entry.declaration.priority)
            .put("declaredTools", JSONArray(entry.declaration.allowedTools))
            .put("rootPath", entry.rootPath)
            .put("skillFilePath", entry.skillFilePath)
            .put("scriptsDir", resolved.scriptsDir ?: JSONObject.NULL)
            .put("runtimePreparationTool", "skills_prepare_runtime")
            .put("runtimePreparationRequired", entry.hasScripts || entry.hasAssets)
            .put("assetsDir", resolved.assetsDir ?: JSONObject.NULL)
            .put("references", references)
            .put("frontmatter", frontmatter)
            .put("bodyMarkdown", page.text)
            .put("offset", page.offset).put("next_offset", page.nextOffset ?: JSONObject.NULL)
            .put("offsetUnit", "utf16-code-unit").put("totalChars", page.totalChars).put("truncated", page.truncated)
            .put("pendingEvolutionDraftCount", pendingDraftCount)
            .put("immutableVersionCount", immutableVersionCount)
            .toString()
    }

    /** Read-only inspection of evidence-gated Skill evolution Diff drafts. */
    fun skillsListEvolutionDrafts(args: JSONObject): String {
        if (skillTreeMutationUncertain.get()) return nextTurnRequired("Skill 树")
        val skillId = args.optString("skillId").trim().takeIf(String::isNotBlank)
        if (skillId != null && runAvailableSkillIds.isNotEmpty() && !isVisibleInCurrentRun(skillId)) {
            return nextTurnRequired(skillId)
        }
        val statusArg = args.optString("status").trim().lowercase()
        val statusFilter = when (statusArg) {
            "", "pending" -> SkillEvolutionDraftStatus.PENDING
            "all" -> null
            else -> SkillEvolutionDraftStatus.fromWireValue(statusArg)
        }
        val limit = args.optInt("limit", 20).coerceIn(1, 100)
        val drafts = SkillEvolutionEngine.listDrafts(context, skillId = skillId, status = statusFilter)
            .filter { runAvailableSkillIds.isEmpty() || isVisibleInCurrentRun(it.skillId) }
            .take(limit)
        val items = JSONArray()
        drafts.forEach { draft ->
            items.put(
                JSONObject()
                    .put("draftId", draft.draftId)
                    .put("skillId", draft.skillId)
                    .put("baseVersion", draft.baseVersion)
                    .put("title", draft.title)
                    .put("status", draft.status.wireValue)
                    .put("triggerKind", draft.evidence.triggerKind.wireValue)
                    .put("evidenceRunId", draft.evidence.runId)
                    .put("errorCodes", JSONArray(draft.evidence.errorCodes))
                    .put("correctionExcerpt", draft.evidence.correctionExcerpt)
                    .put("addedLines", draft.addedLines)
                    .put("removedLines", draft.removedLines)
                    .put("summary", draft.summary)
                    .put("unifiedDiff", SkillDiffEngine.formatUnifiedDiff(draft.hunks))
                    .put("createdAtMs", draft.createdAtMs),
            )
        }
        return JSONObject()
            .put("ok", true)
            .put("count", drafts.size)
            .put("drafts", items)
            .toString()
    }

    /** Read-only inspection of SHA-256 verified immutable Skill versions. */
    fun skillsListVersions(args: JSONObject): String {
        if (skillTreeMutationUncertain.get()) return nextTurnRequired("Skill 树")
        val skillId = args.optString("skillId").trim()
        if (skillId.isBlank()) return errorResult("MISSING_PARAM", "缺少 skillId")
        if (runAvailableSkillIds.isNotEmpty() && !isVisibleInCurrentRun(skillId)) {
            return nextTurnRequired(skillId)
        }
        val limit = args.optInt("limit", 30).coerceIn(1, 200)
        val versions = SkillEvolutionEngine.listVersionsBlocking(context, skillId).take(limit)
        val items = JSONArray()
        versions.forEach { version ->
            items.put(
                JSONObject()
                    .put("version", version.version)
                    .put("title", version.title)
                    .put("description", version.description)
                    .put("contentSha256", version.contentSha256)
                    .put("parentVersion", version.parentVersion ?: JSONObject.NULL)
                    .put("triggerKind", version.triggerKind.wireValue)
                    .put("evidenceRunId", version.evidenceRunId ?: JSONObject.NULL)
                    .put("createdAtMs", version.createdAtMs),
            )
        }
        return JSONObject()
            .put("ok", true)
            .put("skillId", skillId)
            .put("count", versions.size)
            .put("versions", items)
            .toString()
    }

    fun skillsReadResource(args: JSONObject): String {
        if (skillTreeMutationUncertain.get()) return nextTurnRequired("Skill 树")
        val indexService = skillIndexService
            ?: return errorResult("SKILLS_UNAVAILABLE", "技能服务未初始化")
        val reader = skillResourceReader
            ?: return errorResult("SKILLS_UNAVAILABLE", "Skill 资源读取器未初始化")
        val skillId = args.getString("skillId").trim()
        val relativePath = args.getString("relativePath").trim()
        val maxChars = args.optInt("maxChars", 16_000).coerceIn(512, 64_000)
        val entry = indexService.findInstalledSkill(skillId)
            ?: return errorResult("NOT_FOUND", "未找到已启用 Skill：$skillId")
        if (!isVisibleInCurrentRun(entry.id)) return nextTurnRequired(entry.id)
        val compatibility = SkillCompatibilityChecker.evaluate(entry)
        if (!compatibility.available) {
            return errorResult(
                "INCOMPATIBLE",
                compatibility.reason ?: "当前环境不可用",
            )
        }
        return when (val result = reader.readText(entry, relativePath)) {
            is SkillResourceReadResult.Success -> {
                val page = try { SkillTextPage.read(result.text, skillTextOffset(args), maxChars) }
                    catch (error: IllegalArgumentException) { return errorResult("INVALID_OFFSET", error.message ?: "offset 无效") }
                JSONObject()
                    .put("ok", true)
                    .put("skillId", entry.id)
                    .put("relativePath", result.relativePath)
                    .put("text", page.text)
                    .put("truncated", page.truncated)
                    .put("totalChars", page.totalChars)
                    .put("offset", page.offset).put("next_offset", page.nextOffset ?: JSONObject.NULL)
                    .put("offsetUnit", "utf16-code-unit")
                    .toString()
            }
            is SkillResourceReadResult.Failure -> errorResult(
                code = result.error.code.name,
                message = result.error.message,
            )
        }
    }

    fun skillsPrepareRuntime(args: JSONObject): String {
        if (skillTreeMutationUncertain.get()) return nextTurnRequired("Skill 树")
        val index = skillIndexService ?: return errorResult("SKILLS_UNAVAILABLE", "技能服务未初始化")
        val skillId = args.optString("skillId").trim()
        if (skillId.isBlank()) return errorResult("MISSING_PARAM", "缺少 skillId")
        val selected = index.findInstalledSkill(skillId) ?: return errorResult("NOT_FOUND", "未找到已启用 Skill")
        if (!isVisibleInCurrentRun(selected.id)) return nextTurnRequired(selected.id)
        return try {
            index.withMutationLock {
                val entry = index.listSkillsForManagement(forceRefresh = true)
                    .firstOrNull { it.id == selected.id && it.installed && it.enabled }
                    ?: return@withMutationLock errorResult("NOT_FOUND", "Skill 已移除或停用")
                val compatibility = SkillCompatibilityChecker.evaluate(entry)
                if (!compatibility.available) return@withMutationLock errorResult("INCOMPATIBLE", compatibility.reason ?: "Skill 当前不可用")
                if (entry.declaration.allowedTools.isNotEmpty() && !AgentToolPolicy(
                        entry.declaration.allowedTools
                    ).isAllowed("skills_prepare_runtime")
                ) {
                    return@withMutationLock errorResult("SKILL_TOOL_NOT_ALLOWED", "该 Skill 未声明文件写入或终端权限")
                }
                prepareWorkspace()
                val workspace = File(terminalExecutionContext.userWorkspacePath)
                val linuxWorkspace = if (terminalExecutionContext.linuxHostWorkspacePath == workspace.absolutePath) {
                    terminalExecutionContext.linuxWorkspacePath
                } else {
                    TerminalRuntime.LINUX_INPUTS_PATH
                }
                val result = index.prepareRuntime(entry, workspace, linuxWorkspace)
                JSONObject().put("ok", true).put("skillId", entry.id)
                    .put("androidPath", result.androidPath).put("linuxPath", result.linuxPath)
                    .put("contentSha256", result.contentSha256).put("version", result.version ?: JSONObject.NULL)
                    .put("fileCount", result.files).put("totalBytes", result.bytes)
                    .put("linuxEnvironmentReady", terminalExecutionContext.linuxReady)
                    .put("scriptsExecuted", false).put("dependenciesInstalled", false)
                    .put("note", "仅准备静态文件；执行时使用已授权的终端与解释器，依赖和厂商占位符须另行处理。")
                    .toString()
            }
        } catch (error: Exception) {
            errorResult("SKILL_RUNTIME_PREPARATION_FAILED", error.message?.take(300) ?: "Skill 运行资源准备失败")
        }
    }

    fun skillsListCurated(): String {
        val source = githubSkillSource
            ?: return errorResult("SKILL_INSTALLER_UNAVAILABLE", "GitHub Skill 服务未初始化")
        return skillSourceResult {
            val inspection = source.listCurated()
            rememberInspection(
                repository = GitHubSkillRepositoryParser.parse(inspection.repository),
                inspection = inspection,
                rememberDefault = true,
            )
            inspectionResult(inspection)
        }
    }

    fun skillsInspectGitHub(args: JSONObject): String {
        val source = githubSkillSource
            ?: return errorResult("SKILL_INSTALLER_UNAVAILABLE", "GitHub Skill 服务未初始化")
        return skillSourceResult {
            val repository = GitHubSkillRepositoryParser.resolve(
                repository = args.getString("repository"),
                explicitRef = args.optString("ref").takeIf { args.has("ref") },
                explicitPath = args.optString("path").takeIf { args.has("path") },
            )
            val inspection = source.inspect(repository, includePluginManifests = true)
            rememberInspection(
                repository = repository,
                inspection = inspection,
                rememberDefault = repository.ref == null,
            )
            val plugins = JSONArray()
            for (candidate in inspection.pluginManifests) {
                val item = JSONObject().put("path", candidate.directory).put("manifest_blob", candidate.blobSha)
                val selected = candidate.directory == (inspection.prefix ?: ".") ||
                    (inspection.pluginManifests.size == 1 && !inspection.pluginManifestsTruncated)
                if (selected) {
                    try {
                        val text = source.readPluginManifest(repository, candidate)
                        require(Plugin2ManifestParser.safeJsonDepth(text, 32))
                        val manifest = Plugin2ManifestParser.parse(text)
                        item.put("status", "nexo_plugin_manifest").put("id", manifest.id).put("version", manifest.version)
                        if (args.optBoolean("preparePlugin") && candidate.directory == (repository.path ?: ".")) {
                            item.put("preparation", "failed")
                            try {
                                val project = GitHubPluginProject.prepare(
                                    context,
                                    source,
                                    repository,
                                    inspection.commitSha,
                                    candidate,
                                    manifest,
                                )
                                preparedGitHubPlugins[project.token] = project
                                if (isClosed()) {
                                    preparedGitHubPlugins.remove(project.token)?.close()
                                    throw AgentRunCancelledException()
                                }
                                item.put("prepared_project", project.token).put("source", project.sourceUrl)
                                    .put("preparation", "validated").put("permissions", JSONArray(manifest.permissionSummaryLines()))
                            } catch (failure: GitHubSkillSourceException) {
                                if (failure.code == "GITHUB_REQUEST_CANCELLED") throw failure
                                item.put("error", failure.code)
                            } catch (_: IllegalArgumentException) {
                                item.put("error", "PLUGIN_PROJECT_VALIDATION_FAILED")
                            } catch (_: java.io.IOException) {
                                item.put("error", "PLUGIN_ARCHIVE_UNAVAILABLE")
                            }
                        }
                    } catch (failure: GitHubSkillSourceException) {
                        if (failure.code == "GITHUB_REQUEST_CANCELLED") throw failure
                        item.put("status", "manifest_unavailable").put("error", failure.code)
                    } catch (_: JSONException) {
                        item.put("status", "unrecognized_manifest")
                    } catch (_: IllegalArgumentException) {
                        item.put("status", "unrecognized_manifest")
                    }
                } else item.put("status", "inspect_path_for_manifest")
                plugins.put(item)
            }
            JSONObject(inspectionResult(inspection)).put("plugin_manifests", plugins)
                .put("plugin_manifests_truncated", inspection.pluginManifestsTruncated).toString()
        }
    }

    fun skillsInstallFromGitHub(args: JSONObject): String {
        val replaceExisting = args.optBoolean("replaceExisting", false)
        return skillSourceResult {
            val requestedRepository = GitHubSkillRepositoryParser.resolve(
                repository = args.getString("repository"),
                explicitRef = args.optString("ref").takeIf { args.has("ref") },
                explicitPath = null,
            )
            val pathsJson = args.getJSONArray("paths")
            val selectedPaths = (0 until pathsJson.length()).map { index ->
                GitHubSkillRepositoryParser.normalizeRelativePath(pathsJson.getString(index))
            }
            if (replaceExisting && selectedPaths.size != 1) {
                return@skillSourceResult errorResult(
                    "SKILL_REPLACE_SCOPE_TOO_BROAD",
                    "一次只能替换一个 Skill 路径；请逐个重试",
                )
            }
            val expectedReplacementId = args.optString("expectedReplacementId").trim()
            val repository = if (replaceExisting) {
                validateReplacementReplay(
                    requestedRepository = requestedRepository,
                    selectedPaths = selectedPaths,
                    expectedReplacementId = expectedReplacementId,
                )?.let { return@skillSourceResult it }
                requestedRepository.copy(ref = pendingSkillConflict.get()!!.commitSha)
            } else {
                val snapshot = inspectedGitHubSnapshots[
                    inspectionKey(requestedRepository.slug, requestedRepository.ref)
                ] ?: return@skillSourceResult errorResult(
                    "SKILL_INSPECTION_REQUIRED",
                    "安装前必须在本轮先检查同一仓库与 ref 的 Skill 候选",
                )
                val invalidSelection = selectedPaths.firstOrNull {
                    it !in snapshot.candidatesByPath
                }
                if (invalidSelection != null) {
                    return@skillSourceResult errorResult(
                        "INVALID_SKILL_SELECTION",
                        "所选路径不在本轮检查返回的候选中：$invalidSelection",
                    )
                }
                val snapshotPrefix = snapshot.prefix
                if (
                    snapshotPrefix != null &&
                    selectedPaths.any {
                        it != snapshotPrefix && !it.startsWith("$snapshotPrefix/")
                    }
                ) {
                    return@skillSourceResult errorResult(
                        "INVALID_SKILL_SELECTION",
                        "所选路径不在本轮检查的目录范围内",
                    )
                }
                requestedRepository.copy(ref = snapshot.commitSha)
            }
            val prefix = requestedRepository.path?.takeUnless { it == "." }
            if (
                prefix != null &&
                selectedPaths.any { it != prefix && !it.startsWith("$prefix/") }
            ) {
                return@skillSourceResult errorResult(
                    "INVALID_SKILL_SELECTION",
                    "所选路径不在 GitHub URL 指定目录内",
                )
            }
            val source = githubSkillSource
                ?: return@skillSourceResult errorResult(
                    "SKILL_INSTALLER_UNAVAILABLE",
                    "GitHub Skill 服务未初始化",
                )
            val installer = skillPackageInstaller
                ?: return@skillSourceResult errorResult(
                    "SKILL_INSTALLER_UNAVAILABLE",
                    "Skill 安装器未初始化",
                )
            source.downloadArchive(repository).use { archive ->
                if (isClosed()) {
                    return@skillSourceResult errorResult(
                        "SKILL_INSTALL_CANCELLED",
                        "Skill 安装已取消，未提交文件",
                    )
                }
                val result = installer.installRepositoryZip(
                    openStream = { archive.file.inputStream() },
                    selectedPaths = selectedPaths,
                    replaceUserSkills = replaceExisting,
                    expectedReplacementIds = if (replaceExisting) {
                        setOf(expectedReplacementId)
                    } else {
                        emptySet()
                    },
                    isCancelled = isClosed,
                )
                installResult(
                    result = result,
                    repository = archive.repository,
                    ref = archive.ref,
                    commitSha = archive.commitSha,
                    selectedPaths = selectedPaths,
                )
            }
        }
    }

    private fun skillTextOffset(args: JSONObject): Int {
        if (!args.has("offset")) return 0
        val raw = args.opt("offset")
        val value = (raw as? Number)?.toString()?.toLongOrNull()
        require(value != null && value in 0L..Int.MAX_VALUE.toLong()) { "offset 必须是文本范围内的非负整数" }
        return value.toInt()
    }

    private fun inspectionResult(inspection: GitHubSkillInspection): String {
        val installedIds = skillIndexService
            ?.listSkillsForManagement()
            .orEmpty()
            .filter { it.installed }
            .mapTo(mutableSetOf()) { SkillParser.normalizeSkillLookup(it.id) }
        val items = JSONArray()
        inspection.candidates.forEach { candidate ->
            items.put(
                JSONObject()
                    .put("name", candidate.name)
                    .put("path", candidate.path)
                    .put(
                        "installed",
                        SkillParser.normalizeSkillLookup(candidate.name) in installedIds,
                    ),
            )
        }
        return JSONObject()
            .put("ok", true)
            .put("repository", inspection.repository)
            .put("ref", inspection.ref)
            .put("commitSha", inspection.commitSha)
            .put("prefix", inspection.prefix ?: JSONObject.NULL)
            .put("count", inspection.candidates.size)
            .put("items", items)
            .toString()
    }

    private fun rememberInspection(
        repository: GitHubSkillRepository,
        inspection: GitHubSkillInspection,
        rememberDefault: Boolean,
    ) {
        val snapshot = GitHubInspectionSnapshot(
            commitSha = inspection.commitSha,
            prefix = inspection.prefix,
            candidatesByPath = inspection.candidates.associate { it.path to it.name },
        )
        inspectedGitHubSnapshots[inspectionKey(repository.slug, repository.ref)] = snapshot
        inspectedGitHubSnapshots[inspectionKey(repository.slug, inspection.ref)] = snapshot
        inspectedGitHubSnapshots[inspectionKey(repository.slug, inspection.commitSha)] = snapshot
        if (rememberDefault) {
            inspectedGitHubSnapshots[inspectionKey(repository.slug, null)] = snapshot
        }
    }

    private fun inspectionKey(repository: String, ref: String?): String =
        "${repository.lowercase(Locale.ROOT)}@${ref.orEmpty()}"

    private fun validateReplacementReplay(
        requestedRepository: GitHubSkillRepository,
        selectedPaths: List<String>,
        expectedReplacementId: String,
    ): String? {
        val pending = pendingSkillConflict.get() ?: return errorResult(
            "SKILL_REPLACE_CAPABILITY_REQUIRED",
            "没有可供精确重放的 Skill 冲突",
        )
        if (
            !requestedRepository.slug.equals(pending.repository, ignoreCase = true) ||
            requestedRepository.ref != pending.commitSha ||
            selectedPaths.singleOrNull() != pending.selectedPath ||
            expectedReplacementId != pending.expectedReplacementId
        ) {
            return errorResult(
                "SKILL_REPLACE_CAPABILITY_MISMATCH",
                "覆盖参数必须精确重放冲突结果中的仓库、commitSha、路径与 Skill ID",
            )
        }
        return null
    }

    private fun isVisibleInCurrentRun(skillId: String): Boolean {
        val normalized = SkillParser.normalizeSkillLookup(skillId)
        return normalized in runAvailableSkillIds && normalized !in mutatedSkillIds
    }

    private fun nextTurnRequired(skillId: String): String = errorResult(
        "NEXT_TURN_REQUIRED",
        "Skill $skillId 在本轮已安装或变更，将从下一轮对话开始可用",
    )

    private fun installResult(
        result: SkillInstallResult,
        repository: String,
        ref: String,
        commitSha: String,
        selectedPaths: List<String>,
    ): String = when (result) {
        is SkillInstallResult.Success -> {
            pendingSkillConflict.set(null)
            val installed = JSONArray()
            result.installed.forEach { skill ->
                mutatedSkillIds += SkillParser.normalizeSkillLookup(skill.id)
                installed.put(
                    JSONObject()
                        .put("id", skill.id)
                        .put("name", skill.name),
                )
            }
            JSONObject()
                .put("ok", true)
                .put("repository", repository)
                .put("ref", ref)
                .put("commitSha", commitSha)
                .put("selectedPaths", JSONArray(selectedPaths))
                .put("installed", installed)
                .put("available", "next_turn")
                .put("scriptsExecuted", false)
                .put("message", "Skill 已安装并启用，将从下一轮对话开始可用；安装过程未执行脚本")
                .toString()
        }
        is SkillInstallResult.Conflict -> {
            val conflicts = JSONArray()
            result.conflicts.forEach { conflict ->
                conflicts.put(
                    JSONObject()
                        .put("id", conflict.id)
                        .put("name", conflict.name)
                        .put("replaceAllowed", conflict.replaceAllowed),
                )
            }
            pendingSkillConflict.set(
                result.conflicts.singleOrNull()
                    ?.takeIf { it.replaceAllowed && selectedPaths.size == 1 }
                    ?.let { conflict ->
                        PendingSkillConflictCapability(
                            repository = repository,
                            commitSha = commitSha,
                            selectedPath = selectedPaths.single(),
                            expectedReplacementId = conflict.id,
                            expectedReplacementName = conflict.name,
                        )
                    },
            )
            JSONObject()
                .put("ok", false)
                .put("code", "SKILL_CONFLICT")
                .put("message", "Skill 已存在；可替换的单个用户 Skill 可按返回参数直接重试，内置 Skill 不可覆盖")
                .put("repository", repository)
                .put("ref", ref)
                .put("commitSha", commitSha)
                .put("selectedPaths", JSONArray(selectedPaths))
                .put("conflicts", conflicts)
                .toString()
        }
        is SkillInstallResult.Failure -> {
            if (result.error.code == SkillInstallErrorCode.COMMIT_FAILED) {
                skillTreeMutationUncertain.set(true)
            }
            errorResult(
                code = result.error.code.name,
                message = result.error.message,
            )
        }
    }

    private inline fun skillSourceResult(block: () -> String): String = try {
        block()
    } catch (failure: GitHubSkillSourceException) {
        errorResult(failure.code, failure.message ?: "GitHub Skill 请求失败")
    }

    private fun errorResult(code: String, message: String): String =
        JSONObject()
            .put("ok", false)
            .put("code", code)
            .put("message", message)
            .toString()

    private data class GitHubInspectionSnapshot(
        val commitSha: String,
        val prefix: String?,
        val candidatesByPath: Map<String, String>,
    )
}
