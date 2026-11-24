package io.github.mangi.nexo.agent.model

import io.github.mangi.nexo.data.model.GeminiEndpointMode
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Standard project/location are encoded in the canonical URL so Room and existing backups retain both. */
internal object VertexEndpoint {
    const val EXPRESS_BASE = "https://aiplatform.googleapis.com/v1"
    const val DEFAULT_LOCATION = "global"
    private val projectId = Regex("[a-z][a-z0-9-]{4,28}[a-z0-9]|[0-9]{1,20}")
    private val locationId = Regex("[a-z][a-z0-9-]{0,39}")
    private val modelId = Regex("gemini-[a-z0-9][a-z0-9.-]{0,120}")
    private val projectPath = Regex("/v1/projects/([^/]+)/locations/([^/]+)")

    fun standardBase(project: String, location: String): String {
        val p = project.trim()
        val loc = location.trim().lowercase().ifBlank { DEFAULT_LOCATION }
        require(projectId.matches(p) && locationId.matches(loc)) { "Vertex AI 项目 ID 或地区无效" }
        val host = when (loc) {
            "global" -> "aiplatform.googleapis.com"
            "us", "eu" -> "aiplatform.$loc.rep.googleapis.com"
            else -> "$loc-aiplatform.googleapis.com"
        }
        return "https://$host/v1/projects/$p/locations/$loc"
    }

    fun projectAndLocation(base: String): Pair<String, String>? = base.toHttpUrlOrNull()?.encodedPath
        ?.trimEnd('/')?.let(projectPath::matchEntire)?.destructured?.let { (project, location) -> project to location }

    fun url(mode: String, base: String, model: String, stream: Boolean): String {
        val expected = when (mode) {
            GeminiEndpointMode.VERTEX_EXPRESS -> EXPRESS_BASE
            GeminiEndpointMode.VERTEX_STANDARD -> {
                val (project, location) = requireNotNull(projectAndLocation(base)) { "Vertex AI 需要 Google Cloud 项目和地区" }
                standardBase(project, location)
            }
            else -> throw IllegalArgumentException("无效的 Vertex AI 接入模式")
        }
        // No redirects, arbitrary hosts, URL credentials, or query-supplied keys.
        require(base.trim().trimEnd('/') == expected) { "Vertex AI 只允许对应地区的 Google 官方地址" }
        val modelName = model.trim().removePrefix("models/")
        require(modelId.matches(modelName)) { "请输入 Vertex AI 支持的 Gemini 模型 ID" }
        return "$expected/publishers/google/models/$modelName" +
            if (stream) ":streamGenerateContent?alt=sse" else ":generateContent"
    }
}
