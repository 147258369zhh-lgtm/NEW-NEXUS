package io.github.mangi.nexo.agent.packages

import android.content.Context
import android.net.Uri
import io.github.mangi.nexo.agent.plugin2.Plugin2ManifestParser
import java.io.File
import java.io.FilterInputStream
import java.io.InputStream
import java.util.zip.GZIPInputStream
import java.util.zip.ZipInputStream
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.json.JSONArray
import org.json.JSONObject

/** Static, bounded intake. Never extracts files, evaluates source, or records the selected URI. */
internal object PackageSourceAnalysis {
    fun analyzeSelected(context: Context, uri: Uri): JSONObject {
        val report = requireNotNull(context.contentResolver.openInputStream(uri)) { "无法读取所选文件" }.use(::analyze)
        val destination = reportFile(context)
        val temporary = File.createTempFile("plugin-analysis-", ".json", destination.parentFile)
        try {
            temporary.writeText(report.toString())
            java.nio.file.Files.move(temporary.toPath(), destination.toPath(), java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                java.nio.file.StandardCopyOption.REPLACE_EXISTING)
        } finally { temporary.delete() }
        return report
    }

    fun latest(context: Context): JSONObject = reportFile(context).takeIf { it.isFile && it.length() <= 16 * 1024 }
        ?.let { JSONObject(it.readText()) } ?: JSONObject().put("analysis_level", "none").put("summary", "请在插件页选择要分析的包。")

    private fun reportFile(context: Context) = File(context.cacheDir, "plugin-source-analysis.json")

    fun analyze(input: InputStream): JSONObject {
        val raw = limited(input, 24 * 1024 * 1024).buffered()
        raw.mark(4); val magic = raw.readNBytes(4); raw.reset()
        val isZip = magic.size >= 2 && magic[0] == 0x50.toByte() && magic[1] == 0x4b.toByte()
        val facts = Facts()
        var count = 0
        var partial = false
        fun inspectEntry(name: String, source: InputStream) {
            val path = name.replace('\\', '/').removePrefix("./")
            val segments = path.split('/')
            if (':' in path || segments.any { it.isEmpty() || it == "." || it == ".." }) { partial = true; return }
            if (segments.dropLast(1).any { it.equals("node_modules", ignoreCase = true) || it == ".git" }) {
                facts.skippedBundledEntries++
                return
            }
            val basename = segments.last().lowercase()
            if (basename == PLUGIN2_FILE && (!isZip || segments.last() != PLUGIN2_FILE)) return
            if (basename == "binding.gyp" || basename.endsWith(".node")) facts.observeNativeArtifact()
            if (basename in metadataFiles || basename.substringAfterLast('.', "") in sourceExtensions) {
                val bytes = source.readNBytes(192 * 1024 + 1)
                if (bytes.size > 192 * 1024) { partial = true; return }
                facts.observe(basename, bytes.toString(Charsets.UTF_8), segments.dropLast(1))
            }
        }
        try {
            when {
                isZip -> ZipInputStream(raw).use { zip ->
                    val decoded = limited(zip, 12 * 1024 * 1024)
                    while (count < 192) {
                        val entry = zip.nextEntry ?: break
                        count++
                        if (!entry.isDirectory) inspectEntry(entry.name, decoded)
                        while (decoded.read(SKIP_BUFFER.get()) != -1) { /* drain within budget */ } // Count skipped decompressed bytes too.
                        zip.closeEntry()
                    }
                }
                magic.size >= 2 && magic[0] == 0x1f.toByte() && magic[1] == 0x8b.toByte() ->
                    TarArchiveInputStream(limited(GZIPInputStream(raw), 12 * 1024 * 1024)).use { tar ->
                        while (count < 192) {
                            val entry = tar.nextEntry ?: break
                            count++
                            if (entry.isFile && !entry.isSparse) inspectEntry(entry.name, tar)
                        }
                    }
                else -> {
                    val bytes = raw.readNBytes(192 * 1024 + 1)
                    partial = bytes.size > 192 * 1024
                    if ('\u0000'.code.toByte() !in bytes && !partial) {
                        val text = bytes.toString(Charsets.UTF_8)
                        facts.observe(if (text.trimStart().startsWith('{')) STANDALONE_JSON else "source.js", text, emptyList())
                        count = 1
                    }
                }
            }
        } catch (_: IntakeLimit) { partial = true }
        return facts.report(count, partial || count >= 192)
    }

    private class Facts {
        private var manifestRoot: List<String>? = null
        private var ambiguousRoot = false
        private val manifests = linkedMapOf<String, JSONObject>()
        private val manifestFiles = linkedSetOf<String>()
        private val plugin2FileCounts = mutableMapOf<List<String>, Int>()
        private var plugin2RequiresApproval = false
        private val mitRoots = mutableSetOf<List<String>>()
        private val signals = linkedSetOf<String>()
        private val declarations = linkedSetOf<String>()
        private val blockers = linkedSetOf<String>()
        private var sourceSamples = 0
        private var manifestReadFailures = 0
        var skippedBundledEntries = 0

        fun observeNativeArtifact() { blockers += "native_node_artifact" }

        fun observe(basename: String, text: String, root: List<String>) {
            if (basename in manifestNames || basename == STANDALONE_JSON) {
                val readable = basename != "manifest.hjson" && PackageWorkshopRecipe.safeJsonDepth(text, 32)
                // An unrelated plugin.json must not claim the root of a different package.
                val plugin2 = if (basename == PLUGIN2_FILE) {
                    plugin2FileCounts[root] = (plugin2FileCounts[root] ?: 0) + 1
                    if (!readable) return
                    try { Plugin2ManifestParser.parse(text) } catch (_: Exception) { return }
                } else null
                val previous = manifestRoot
                if (previous == null || root.size < previous.size) {
                    manifestRoot = root
                    ambiguousRoot = false
                    manifests.clear()
                    manifestFiles.clear()
                    manifestReadFailures = 0
                }
                if (root.size != manifestRoot?.size) return
                if (manifestRoot != root || !manifestFiles.add(basename)) { ambiguousRoot = true; return }
                // HJSON is recognized as a manifest, but is not interpreted as JSON here.
                if (plugin2 != null) plugin2RequiresApproval = plugin2.requiresApprovalForUiOrPrivileged()
                val parsed = if (readable) {
                    runCatching { JSONObject(text) }.getOrNull()
                } else null
                if (parsed == null) manifestReadFailures++ else manifests[basename] = parsed
                return
            }
            if (basename in licenseNames) {
                if (text.contains("Permission is hereby granted, free of charge")) mitRoots += root
                return
            }
            sourceSamples++
            if (text.contains("sha256", ignoreCase = true)) signals += SHA256_SIGNAL
            if (nodeApi.containsMatchIn(text)) {
                signals += "Node.js 宿主接口引用"
                blockers += "node_runtime_api"
            }
            if (text.contains("ctx.tools") || text.contains("dshGo")) {
                signals += "DSH 宿主接口引用"
                blockers += "dsh_host_api"
            }
            if (browserApi.containsMatchIn(text)) blockers += "browser_extension_api"
            if (networkApi.containsMatchIn(text) || text.contains("Tools.Net")) {
                signals += NETWORK_SIGNAL
                blockers += "remote_service_context_unverified"
            }
            exportName.findAll(text).take(24).forEach { if (declarations.size < 24) declarations += it.groupValues[1] }
        }

        fun report(entries: Int, partial: Boolean): JSONObject {
            if (PLUGIN2_FILE in manifestFiles && (plugin2FileCounts[manifestRoot.orEmpty()] ?: 0) > 1) ambiguousRoot = true
            val trustedScope = if (ambiguousRoot) emptyMap() else manifests
            val hostCandidates = trustedScope.values.flatMap(::declaredHosts).toSortedSet()
            if (PLUGIN2_FILE in trustedScope) {
                hostCandidates += PLUGIN2_HOST
                if (plugin2RequiresApproval) blockers += "declared_permissions_unverified"
            }
            val host = hostCandidates.singleOrNull() ?: "未识别"
            if (hostCandidates.any { it != "Nexo 流程插件" && it != PLUGIN2_HOST }) blockers += "foreign_host_manifest"
            if (ambiguousRoot || hostCandidates.size > 1) blockers += "ambiguous_manifest_scope"
            if (!ambiguousRoot && manifestReadFailures > 0) blockers += "unread_manifest"
            val packageManifest = trustedScope["package.json"]
            val metadata = packageManifest ?: trustedScope["manifest.json"] ?: trustedScope[STANDALONE_JSON]
                ?: trustedScope[PLUGIN2_FILE] ?: JSONObject()
            val name = (metadata.opt("name") as? String)?.takeIf { it.length <= 100 && packageName.matches(it) }
            val license = (metadata.opt("license") as? String)?.takeIf { it in setOf("MIT", "Apache-2.0", "GPL-3.0-only", "AGPL-3.0-only", "BSD-3-Clause", "ISC") }
            val dependencyEvidence = JSONObject()
            val permissionEvidence = JSONObject()
            for ((filename, manifest) in trustedScope.toSortedMap()) {
                val scopes = JSONObject()
                for (scope in dependencyScopes) {
                    if (!manifest.has(scope)) continue
                    val declarations = manifest.optJSONObject(scope)
                    if (declarations == null) {
                        scopes.put(scope, JSONObject().put("status", "unrecognized_structure"))
                        if (scope != "devDependencies") blockers += "unclassified_dependency_metadata"
                        continue
                    }
                    val kinds = declarations.keys().asSequence().groupingBy { dependencyKind(declarations.opt(it)) }.eachCount()
                    scopes.put(scope, JSONObject().put("declared_count", declarations.length()).put("spec_kinds", JSONObject(kinds.toSortedMap())))
                    if (declarations.length() > 0 && scope != "devDependencies") blockers += "declared_dependencies_unresolved"
                }
                if (scopes.length() > 0) dependencyEvidence.put(filename, scopes)
                val permissions = JSONObject()
                for (field in permissionFields) {
                    if (!manifest.has(field)) continue
                    permissions.put(field, manifest.optJSONArray(field)?.length() ?: JSONObject.NULL)
                    blockers += "declared_permissions_unverified"
                }
                if (permissions.length() > 0) permissionEvidence.put(filename, permissions)
            }
            val scripts = (packageManifest ?: trustedScope[STANDALONE_JSON])?.optJSONObject("scripts")
            if (scripts != null && installLifecycleHooks.any(scripts::has)) blockers += "install_scripts_not_run"

            val candidates = JSONArray()
            val advice = buildList {
                if (SHA256_SIGNAL in signals) {
                    candidates.put(candidate("hash_file", SHA256_SIGNAL, listOf("authorized_user_file", "file_sha256")))
                    add("可尝试用 hash_file 离线计算显式传入的已授权文件的 SHA-256；不迁移原宿主选择器或面板。")
                }
                if (NETWORK_SIGNAL in signals) {
                    candidates.put(candidate("fetch_public", NETWORK_SIGNAL, listOf("public_http_page", "fetch_url")))
                    add("仅公开网页正文可尝试用 fetch_public 重做；不继承原站账号或专用 API。")
                }
                add("原宿主注册、界面、设备接口及未核实依赖均未迁移。只在核对许可后复用原代码。")
            }
            return JSONObject().put("analysis_level", "static_indicators_only").put("host", host).put("scanned_entries", entries)
                .put("partial", partial).put("external_code_executed", false).put("installed", false)
                .put("summary", "仅静态识别线索，不代表行为、权限或移植结果已验证。")
                .put("signals", JSONArray(signals.toList())).put("possible_exports", JSONArray(declarations.toList()))
                .put("manifest_dependency_count", metadata.optJSONObject("dependencies")?.length() ?: 0)
                .put("license_declaration", license ?: JSONObject.NULL)
                .put("mit_text_indicator", !ambiguousRoot && (manifestRoot ?: emptyList<String>()) in mitRoots)
                .put("manifest_evidence", JSONObject()
                    .put("status", when {
                        ambiguousRoot -> "ambiguous"
                        hostCandidates.size > 1 -> "conflicting_host_markers"
                        manifestRoot == null -> "not_seen"
                        manifestReadFailures > 0 -> "incomplete"
                        else -> "observed"
                    })
                    .put("host_candidates", JSONArray(hostCandidates.toList()))
                    .put("source_samples", sourceSamples).put("skipped_bundled_entries", skippedBundledEntries)
                    .put("dependency_sections", dependencyEvidence).put("permission_declaration_counts", permissionEvidence))
                .put("portability", JSONObject().put("status", "unverified").put("whole_package_verified", false)
                    .put("review_indicators", JSONArray(blockers.sorted())).put("reimplementation_candidates", candidates))
                .put("suggestions", JSONArray(advice)).apply { name?.let { put("package_name", it) } }
        }
    }

    private fun declaredHosts(metadata: JSONObject): List<String> = buildList {
        if (metadata.has("dshGo")) add("DSH Go") else if (metadata.has("dsh")) add("DSH")
        if (metadata.optJSONObject("engines")?.has("vscode") == true) add("VS Code")
        if (metadata.has("manifest_version")) add("浏览器扩展")
        if (metadata.optString("format") == PackageWorkshopRecipe.FORMAT) add("Nexo 流程插件")
        if (metadata.has("toolpkg_id")) add("ToolPkg")
    }

    // Treat specs as untrusted; neither names nor versions, file paths, URLs or script values enter the new evidence.
    private fun dependencyKind(value: Any?): String {
        val spec = (value as? String)?.trim() ?: return "unclassified"
        return when {
            spec.startsWith("workspace:") -> "workspace"
            spec.startsWith("file:") || spec.startsWith("link:") || spec.startsWith("./") || spec.startsWith("../") ||
                spec.startsWith("/") || spec.startsWith("~/") || spec.startsWith('\\') || windowsDrive.containsMatchIn(spec) -> "local_reference"
            spec.startsWith("git:") || spec.startsWith("git+") || spec.startsWith("git@") || spec.startsWith("github:") ||
                spec.startsWith("gitlab:") || spec.startsWith("bitbucket:") -> "git_reference"
            spec.startsWith("http://") || spec.startsWith("https://") -> "url_reference"
            spec.startsWith("npm:") -> "registry_alias"
            registryLike.matches(spec) -> "registry_like"
            else -> "unclassified"
        }
    }

    private fun candidate(operation: String, signal: String, requirements: List<String>) = JSONObject()
        .put("recipe_operation", operation).put("source_indicator", signal)
        .put("nexo_requirements", JSONArray(requirements)).put("behavior_verified", false)

    private class IntakeLimit : java.io.IOException("PLUGIN_ANALYSIS_SCAN_LIMIT")
    private fun limited(input: InputStream, limit: Int): InputStream = object : FilterInputStream(input) {
        private var remaining = limit
        override fun read(): Int {
            if (remaining <= 0) throw IntakeLimit()
            return super.read().also { if (it >= 0) remaining-- }
        }
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (len == 0) return 0
            if (remaining <= 0) throw IntakeLimit()
            return super.read(b, off, minOf(len, remaining)).also { if (it > 0) remaining -= it }
        }
        override fun skip(n: Long): Long {
            if (remaining <= 0) throw IntakeLimit()
            return super.skip(minOf(n, remaining.toLong())).also { remaining -= it.toInt() }
        }
    }
    private const val STANDALONE_JSON = "standalone_json"
    private const val PLUGIN2_FILE = "plugin.json"
    private const val PLUGIN2_HOST = "Nexo Plugin2"
    private const val SHA256_SIGNAL = "SHA-256 引用"
    private const val NETWORK_SIGNAL = "网络请求引用（目的地与权限未确认）"
    private val manifestNames = setOf("package.json", "manifest.json", "manifest.hjson", PLUGIN2_FILE)
    private val licenseNames = setOf("license", "license.txt")
    private val metadataFiles = manifestNames + licenseNames
    private val sourceExtensions = setOf("js", "ts", "mjs", "cjs", "jsx", "tsx", "mts", "cts")
    private val dependencyScopes = listOf("dependencies", "optionalDependencies", "peerDependencies", "devDependencies")
    private val permissionFields = listOf("permissions", "host_permissions", "optional_permissions", "optional_host_permissions")
    private val installLifecycleHooks = setOf("preinstall", "install", "postinstall", "prepare")
    private val packageName = Regex("(?:@[A-Za-z0-9_.-]+/)?[A-Za-z0-9][A-Za-z0-9_.-]{0,99}")
    private val windowsDrive = Regex("^[A-Za-z]:")
    private val registryLike = Regex("[0-9A-Za-z.*^~<>=|+ -]{1,128}")
    private val nodeApi = Regex("""(?:['"]node:[A-Za-z]|(?:\brequire\s*\(\s*|\bfrom\s+|\bimport\s*(?:\(\s*)?)['"](?:fs|crypto|child_process|worker_threads)(?:/[^'"]*)?['"])""")
    private val browserApi = Regex("""\b(?:chrome|browser)\.(?:runtime|tabs|storage|scripting)\b""")
    private val networkApi = Regex("""\bfetch\s*\(""")
    private val exportName = Regex("exports\\.([A-Za-z_][A-Za-z0-9_]{0,31})\\s*=")
    private val SKIP_BUFFER = ThreadLocal.withInitial { ByteArray(16 * 1024) }
}
