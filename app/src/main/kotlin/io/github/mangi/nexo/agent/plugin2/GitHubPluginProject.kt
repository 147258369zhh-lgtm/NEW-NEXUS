package io.github.mangi.nexo.agent.plugin2

import android.content.Context
import io.github.mangi.nexo.agent.skill.GitHubPluginManifest
import io.github.mangi.nexo.agent.skill.GitHubSkillRepository
import io.github.mangi.nexo.agent.skill.PublicGitHubSkillSource
import java.io.Closeable
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import java.util.UUID
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl
import org.json.JSONObject

internal class GitHubPluginProject(
    val token: String,
    val sourceUrl: String,
    val directory: File,
    val manifest: Plugin2Manifest,
    val digest: ByteArray,
) : Closeable {
    override fun close() {
        if (Files.notExists(directory.toPath())) return
        Files.walk(directory.toPath()).use { paths ->
            paths.sorted(Comparator.reverseOrder()).forEach(Files::deleteIfExists)
        }
    }

    companion object {
        fun prepare(context: Context, source: PublicGitHubSkillSource, repository: GitHubSkillRepository,
            commit: String, candidate: GitHubPluginManifest, expected: Plugin2Manifest): GitHubPluginProject {
            val staging = Files.createTempDirectory(context.cacheDir.toPath(), "github-plugin-").toFile()
            try {
                source.downloadArchive(repository.copy(ref = commit)).use { archive ->
                    GitHubPluginArchive.extract(archive.file, repository.repository, commit, candidate.directory, staging, candidate.blobSha)
                }
                val report = Plugin2Validator.validateDirectory(staging)
                require(report.ok && report.manifest == expected) { "插件项目未通过完整目录校验" }
                val url = HttpUrl.Builder().scheme("https").host("github.com").addPathSegment(repository.owner)
                    .addPathSegment(repository.repository).addPathSegment("tree").addPathSegment(commit)
                if (candidate.directory != ".") candidate.directory.split('/').forEach(url::addPathSegment)
                return GitHubPluginProject(UUID.randomUUID().toString(), url.build().toString(), staging, expected, digest(staging))
            } catch (failure: Throwable) {
                staging.deleteRecursively()
                throw failure
            }
        }

        fun digest(directory: File): ByteArray {
            val sum = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            val files = directory.walkTopDown().onEach { require(!Files.isSymbolicLink(it.toPath())) }
                .filter { it.isFile }.sortedBy { it.relativeTo(directory).invariantSeparatorsPath }
            for (file in files) {
                sum.update(file.relativeTo(directory).invariantSeparatorsPath.toByteArray(Charsets.UTF_8))
                sum.update(0.toByte())
                val content = MessageDigest.getInstance("SHA-256")
                file.inputStream().use { input ->
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        content.update(buffer, 0, count)
                    }
                }
                sum.update(content.digest())
            }
            return sum.digest()
        }

    }
}

internal fun verifyGitHubPluginSample(directory: File, manifest: Plugin2Manifest, sample: JSONObject?,
    invoke: (String, String, JSONObject) -> JSONObject): String {
    val runtime = manifest.runtime ?: return "declarative_files_validated"
    require(runtime.type == Plugin2RuntimeTypes.QUICKJS) { "此插件需要先验证对应 Linux 运行环境和依赖" }
    require(sample != null && sample.has("expected")) { "QuickJS 插件需要工具样例及预期结果" }
    val tool = manifest.contributes.tools.singleOrNull { it.id == sample.getString("tool") }
    require(tool != null) { "样例未选择已声明的插件工具" }
    val entry = File(directory, runtime.entry).canonicalFile
    require(entry.toPath().startsWith(directory.canonicalFile.toPath()) && entry.isFile)
    val reply = invoke(entry.readText(Charsets.UTF_8), tool.handler, sample.getJSONObject("arguments"))
    require(reply.optBoolean("ok") && reply.has("result")) { "插件样例运行失败" }
    fun jsonValue(value: Any) = Json.parseToJsonElement(org.json.JSONArray().put(value).toString())
    require(jsonValue(reply.get("result")) == jsonValue(sample.get("expected"))) { "插件样例结果与预期不一致" }
    return "quickjs_sample_passed"
}
