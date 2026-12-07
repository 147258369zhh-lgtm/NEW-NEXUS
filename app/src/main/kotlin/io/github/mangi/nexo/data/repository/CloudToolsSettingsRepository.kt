package io.github.mangi.nexo.data.repository

import android.content.Context
import io.github.mangi.nexo.data.datastore.SettingsDataStore
import io.github.mangi.nexo.data.model.CloudToolsCredentials
import io.github.mangi.nexo.data.model.CloudToolsRuntimeConfig
import io.github.mangi.nexo.data.model.CloudToolsSettings
import io.github.mangi.nexo.data.model.ProviderSetting
import io.github.mangi.nexo.data.model.ImageModelBinding
import io.github.mangi.nexo.data.model.ModelCandidateBinding
import io.github.mangi.nexo.agent.cloud.OnlineImageGeneration
import io.github.mangi.nexo.agent.cloud.OnlineMusicGeneration
import io.github.mangi.nexo.agent.cloud.OnlineVideoGeneration
import io.github.mangi.nexo.data.model.VideoModelBinding
import io.github.mangi.nexo.data.provider.SharedProviderCredentials
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

/** Non-secret settings follow normal app storage; only an explicit cloud credential profile is used. */
internal object CloudToolsSettingsRepository {
    private const val CREDENTIAL_PROFILE = "nexo-cloud-tools-v1"
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val cacheGenerationCounter = java.util.concurrent.atomic.AtomicLong(0L)

    internal fun cacheGeneration(): Long = cacheGenerationCounter.get()

    internal fun bumpCacheGeneration(): Long = cacheGenerationCounter.incrementAndGet()

    fun settingsFlow(): Flow<CloudToolsSettings> = SettingsDataStore.cloudToolsSettingsFlow()

    suspend fun settings(): CloudToolsSettings = SettingsDataStore.cloudToolsSettings()

    suspend fun save(settings: CloudToolsSettings) {
        require(settings.routes.values.all { it.timeoutSeconds in 1..600 && it.maxFileMiB in 1..100 }) {
            "云能力超时或文件限制无效"
        }
        SettingsDataStore.updateCloudToolsSettings { current -> settings.copy(
            onlineImage = current.onlineImage,
            defaultImageGeneration = current.defaultImageGeneration,
            defaultImageEditing = current.defaultImageEditing,
            defaultMusicGeneration = current.defaultMusicGeneration,
            defaultVideoGeneration = current.defaultVideoGeneration,
            defaultImageToVideo = current.defaultImageToVideo,
        ) }
        bumpCacheGeneration()
    }

    suspend fun disableOnlineImage(expected: io.github.mangi.nexo.data.model.OnlineImageGenerationConfig) {
        SettingsDataStore.updateCloudToolsSettings { current ->
            check(current.onlineImage == expected) { "图片接口设置已变更，请重新打开" }
            current.copy(onlineImage = current.onlineImage.copy(enabled = false))
        }
        bumpCacheGeneration()
    }

    suspend fun setDefaultImageModel(edit: Boolean, binding: ImageModelBinding?) {
        if (binding != null) {
            check(OnlineImageGeneration.boundCandidate(ProviderRepository.allProviders(), edit, binding) != null) {
                "图片模型已不可用，请重新选择"
            }
        }
        SettingsDataStore.updateCloudToolsSettings { current ->
            if (edit) current.copy(defaultImageEditing = binding) else current.copy(defaultImageGeneration = binding)
        }
        bumpCacheGeneration()
    }

    suspend fun setDefaultMusicModel(binding: ImageModelBinding?) {
        if (binding != null) check(OnlineMusicGeneration.bound(ProviderRepository.allProviders(), binding) != null) {
            "音乐模型已不可用，请重新选择"
        }
        SettingsDataStore.updateCloudToolsSettings { current ->
            current.copy(
                enabled = if (binding != null) true else current.enabled,
                defaultMusicGeneration = binding,
            )
        }
        bumpCacheGeneration()
    }

    suspend fun setDefaultVideoModel(fromImage: Boolean, binding: VideoModelBinding?) {
        if (binding != null) check(OnlineVideoGeneration.bound(ProviderRepository.allProviders(), fromImage, binding) != null) {
            "视频模型已不可用，请重新选择"
        }
        SettingsDataStore.updateCloudToolsSettings { current ->
            val enabled = if (binding != null) true else current.enabled
            if (fromImage) current.copy(enabled = enabled, defaultImageToVideo = binding)
            else current.copy(enabled = enabled, defaultVideoGeneration = binding)
        }
        bumpCacheGeneration()
    }

    suspend fun credentials(context: Context): CloudToolsCredentials = withContext(Dispatchers.IO) {
        val raw = McpSecretStore(context).bearerToken(CREDENTIAL_PROFILE)
            ?: return@withContext CloudToolsCredentials()
        try {
            json.decodeFromString<CloudToolsCredentials>(raw)
        } catch (_: Exception) {
            throw McpCredentialsUnavailable("云能力凭据无法解密或读取，请重新保存凭据")
        }
    }

    suspend fun saveCredentials(context: Context, credentials: CloudToolsCredentials) = withContext(Dispatchers.IO) {
        McpSecretStore(context).setBearerToken(CREDENTIAL_PROFILE, json.encodeToString(credentials))
        bumpCacheGeneration()
    }

    /** Availability and execution both see this same effective credential snapshot. */
    suspend fun resolveRuntimeConfig(context: Context): CloudToolsRuntimeConfig =
        resolveCloudProviderCredentials(settings(), credentials(context), ProviderRepository.allProviders(),
            RuntimeConfigRepository.modelCandidateSettings().candidates)
}

internal fun resolveCloudProviderCredentials(
    settings: CloudToolsSettings,
    stored: CloudToolsCredentials,
    providers: List<ProviderSetting>,
    order: List<ModelCandidateBinding> = emptyList(),
): CloudToolsRuntimeConfig {
    if (!settings.enabled) return CloudToolsRuntimeConfig(settings, stored, providers, order)
    fun key(dedicated: String, accountId: String?, lookup: (List<ProviderSetting>) -> String?): String =
        if (accountId == null && dedicated.isNotBlank()) dedicated
        else lookup(SharedProviderCredentials.accountScope(providers, accountId)).orEmpty()
    val effective = stored.copy(
        deepSeekApiKey = key(stored.deepSeekApiKey, settings.deepSeekAccountId) {
            SharedProviderCredentials.deepSeek(settings.deepSeek.baseUrl, it)
        },
        bailianApiKey = key(stored.bailianApiKey, settings.bailianAccountId) {
            // The account must match the public host; never infer Workspace credentials.
            SharedProviderCredentials.bailianCloud(settings.bailian.baseUrl, it)
        },
    )
    return CloudToolsRuntimeConfig(settings, effective, providers, order)
}
