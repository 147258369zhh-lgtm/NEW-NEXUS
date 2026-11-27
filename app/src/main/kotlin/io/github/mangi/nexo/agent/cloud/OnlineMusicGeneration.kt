package io.github.mangi.nexo.agent.cloud

import io.github.mangi.nexo.data.model.CloudToolsRuntimeConfig
import io.github.mangi.nexo.data.model.ImageModelBinding
import io.github.mangi.nexo.data.model.Model
import io.github.mangi.nexo.data.model.ModelSource
import io.github.mangi.nexo.data.model.ProviderAuthModes
import io.github.mangi.nexo.data.model.ProviderModel
import io.github.mangi.nexo.data.model.ProviderSetting
import io.github.mangi.nexo.data.model.ProviderTypes
import io.github.mangi.nexo.data.model.runtimeProviderType
import io.github.mangi.nexo.data.model.usesEmbeddedMagpie
import io.github.mangi.nexo.data.repository.NexoArtifactMedia
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONObject

/** Public Eleven Music API only. Does not infer music support from speech or chat credentials on other hosts. */
internal object OnlineMusicGeneration {
    const val OPERATION = "music_generate"
    const val PROVIDER = "elevenlabs"
    private val models = linkedMapOf("music_v2_5" to "Eleven Music v2.5", "music_v2" to "Eleven Music v2", "music_v1" to "Eleven Music v1")
    private val hosts = setOf("api.elevenlabs.io", "api.us.elevenlabs.io", "api.eu.residency.elevenlabs.io",
        "api.in.residency.elevenlabs.io", "api.sg.residency.elevenlabs.io")

    private fun base(provider: ProviderSetting): HttpUrl? {
        if (provider.runtimeProviderType != ProviderTypes.OPENAI_COMPATIBLE || provider.authMode != ProviderAuthModes.API_KEY ||
            provider.usesEmbeddedMagpie) return null
        val url = provider.baseUrl.trim().trimEnd('/').toHttpUrlOrNull() ?: return null
        return url.takeIf { it.isHttps && it.port == 443 && it.host in hosts && it.encodedPath in setOf("/", "/v1") &&
            it.username.isEmpty() && it.password.isEmpty() && it.query == null && it.fragment == null }
    }

    /** Published presets, not a claim that a given account can call this API. */
    fun catalog(provider: ProviderSetting): List<Model>? {
        base(provider) ?: return null
        return models.map { (id, title) -> Model(
            id = "${provider.id}:eleven_music:$id", modelId = id, displayName = title,
            ownedBy = PROVIDER, outputModalities = listOf("music"), toolCall = false, source = ModelSource.CATALOG,
        ) }
    }

    fun candidates(providers: List<ProviderSetting>): List<ProviderModel> = providers.flatMap { provider ->
        if (!provider.isEnabled || provider.apiKey.trim().let { it.length !in 1..8192 || it.any { c -> c !in '!'..'~' } } || base(provider) == null) emptyList() else
            provider.models.filter { it.isEnabled && it.modelId in models }.map { ProviderModel(provider, it) }
    }

    fun bound(providers: List<ProviderSetting>, binding: ImageModelBinding?): ProviderModel? = binding?.let { selected ->
        candidates(providers).firstOrNull { it.provider.id == selected.providerId && it.model.id == selected.modelId }
    }

    fun unavailableCode(config: CloudToolsRuntimeConfig, args: JSONObject?): String? {
        if (!config.settings.enabled) return "cloud_tools_disabled"
        if (config.settings.routes[OPERATION]?.enabled == false) return "cloud_operation_disabled"
        val route = runCatching { config.route(OPERATION) }.getOrNull() ?: return "cloud_configuration_invalid"
        if (route.primary != PROVIDER) return "cloud_configuration_invalid"
        val choice = bound(config.imageProviders, config.settings.defaultMusicGeneration) ?: return "music_model_not_configured"
        // A model cannot override the user's selected music account/model or direct the key elsewhere.
        if (args != null && (args.optString("provider_id").let { it.isNotEmpty() && it != choice.provider.id } ||
                    args.optString("model").let { it.isNotEmpty() && it != choice.model.id && it != choice.model.modelId })) {
            return "music_model_not_selected"
        }
        return null
    }

    fun requestBody(model: String, args: JSONObject): JSONObject {
        require(model in models)
        val prompt = args.optString("prompt").trim()
        val duration = args.optInt("music_duration_seconds", 30)
        require(prompt.length in 1..2000 && duration in 3..120) { "音乐描述须为 1–2000 字，时长 3–120 秒" }
        return JSONObject().put("model_id", model).put("prompt", prompt)
            .put("music_length_ms", duration * 1000).put("force_instrumental", args.optBoolean("instrumental", false))
    }

    suspend fun execute(context: CloudToolContext, args: JSONObject, config: CloudToolsRuntimeConfig,
        transport: CloudApiTransport): JSONObject {
        unavailableCode(config, args)?.let { throw CloudApiException(it) }
        val selected = requireNotNull(bound(config.imageProviders, config.settings.defaultMusicGeneration))
        val provider = selected.provider
        val upstream = requireNotNull(base(provider)).newBuilder().encodedPath("/v1/music")
            .addQueryParameter("output_format", "mp3_44100_128").build().toString()
        val requestBody = requestBody(selected.model.modelId, args)
        val route = config.route(OPERATION)
        val fingerprint = CloudRequestLedger.fingerprint(JSONObject().put("request", requestBody)
            .put("endpoint", upstream).put("key", provider.apiKey.trim()))
        val ledger = CloudRequestLedger(context.androidContext, context.scopeKey)
        return ledger.execute(args.optString("request_id"), OPERATION, fingerprint) {
            context.controller.throwIfStopped()
            val bytes = transport.bytes(context.controller, "POST", upstream, requestBody,
                mapOf("xi-api-key" to provider.apiKey.trim(), "Accept" to "audio/mpeg"),
                timeoutSeconds = route.timeoutSeconds, maxResponseBytes = minOf(route.maxFileMiB, 16) * CloudApiTransport.MIB)
            if (bytes.mimeType.substringBefore(';').trim().lowercase() !in setOf("audio/mpeg", "audio/mp3", "application/octet-stream") ||
                NexoArtifactMedia.detectedMimeType(null, "music", header = bytes.bytes.take(16).toByteArray()) != "audio/mpeg") {
                throw CloudApiException("invalid_music_audio", outcomeUnknown = true)
            }
            val artifact = context.saveOutput("music.mp3", "audio/mpeg", bytes.bytes)
            JSONObject().put("ok", true).put("operation", OPERATION).put("provider_id", provider.id)
                .put("model", selected.model.modelId).put("files", org.json.JSONArray().put(artifact)).put("result_count", 1)
        }
    }
}
