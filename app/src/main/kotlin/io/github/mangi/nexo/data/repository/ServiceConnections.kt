package io.github.mangi.nexo.data.repository

import android.content.Context
import io.github.mangi.nexo.data.model.SpeechCredentialField as Field
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Non-secret connection metadata. Secrets stay with the existing encrypted storage owners. */
internal enum class ServiceConnection(val title: String, val category: String, vararg val labels: String) {
    WEB_DEEPSEEK("DeepSeek · 独立网页连接", "网页", "API Key"),
    WEB_SEARCH("自定义搜索", "网页", "API Key"),
    WEB_FETCH("自定义读取", "网页", "API Key"),
    CLOUD_DEEPSEEK("DeepSeek · 独立云连接", "云能力", "API Key"),
    CLOUD_BAILIAN("阿里百炼 · 独立云连接", "云能力", "API Key"),
    CLOUD_BAIDU("百度智能云", "云能力", "API Key", "Secret Key"),
    CLOUD_TENCENT("腾讯云", "云能力", "Secret ID", "Secret Key"),
    QWEN_ASR("千问 · 识别", "语音", "API Key"),
    QWEN_TTS("千问 · 朗读", "语音", "API Key"),
    DEEPSEEK_ASR("DeepSeek · 识别", "语音", "API Key"),
    DEEPSEEK_TTS("DeepSeek · 朗读", "语音", "API Key"),
    MIMO_ASR("小米 MiMo · 识别", "语音", "API Key"),
    MIMO_TTS("小米 MiMo · 朗读", "语音", "API Key"),
    DOUBAO_ASR("豆包 · 识别", "语音", "API Key / Access Token"),
    DOUBAO_TTS("豆包 · 朗读", "语音", "API Key / Access Token"),
    GEMINI_TTS("Gemini · 朗读", "语音", "API Key"),
    MINIMAX_TTS("MiniMax · 朗读", "语音", "API Key"),
    AZURE_ASR("Azure · 识别", "语音", "订阅密钥"),
    AZURE_TTS("Azure · 朗读", "语音", "订阅密钥"),
    BAIDU_ASR("百度 · 识别", "语音", "API Key", "Secret Key"),
    BAIDU_TTS("百度 · 朗读", "语音", "API Key", "Secret Key"),
    IFLYTEK_ASR("讯飞 · 识别", "语音", "API Key", "API Secret"),
    IFLYTEK_TTS("讯飞 · 朗读", "语音", "API Key", "API Secret"),
    TENCENT_ASR("腾讯 · 识别", "语音", "Secret ID", "Secret Key"),
    TENCENT_TTS("腾讯 · 朗读", "语音", "Secret ID", "Secret Key"),
    OSS("阿里 OSS · 录音中转", "语音", "AccessKey ID", "AccessKey Secret");

    internal val speech: List<Field> get() = when (this) {
        QWEN_ASR -> listOf(Field.QWEN_ASR)
        QWEN_TTS -> listOf(Field.QWEN_TTS)
        DEEPSEEK_ASR -> listOf(Field.DEEPSEEK_ASR)
        DEEPSEEK_TTS -> listOf(Field.DEEPSEEK_TTS)
        MIMO_ASR -> listOf(Field.XIAOMI_ASR)
        MIMO_TTS -> listOf(Field.XIAOMI_TTS)
        DOUBAO_ASR -> listOf(Field.DOUBAO_ASR)
        DOUBAO_TTS -> listOf(Field.DOUBAO_TTS)
        GEMINI_TTS -> listOf(Field.GEMINI_TTS)
        MINIMAX_TTS -> listOf(Field.MINIMAX_TTS)
        AZURE_ASR -> listOf(Field.AZURE_ASR)
        AZURE_TTS -> listOf(Field.AZURE_TTS)
        BAIDU_ASR -> listOf(Field.BAIDU_ASR_API_KEY, Field.BAIDU_ASR_SECRET_KEY)
        BAIDU_TTS -> listOf(Field.BAIDU_TTS_API_KEY, Field.BAIDU_TTS_SECRET_KEY)
        IFLYTEK_ASR -> listOf(Field.IFLYTEK_ASR_API_KEY, Field.IFLYTEK_ASR_API_SECRET)
        IFLYTEK_TTS -> listOf(Field.IFLYTEK_TTS_API_KEY, Field.IFLYTEK_TTS_API_SECRET)
        TENCENT_ASR -> listOf(Field.TENCENT_ASR_SECRET_ID, Field.TENCENT_ASR_SECRET_KEY)
        TENCENT_TTS -> listOf(Field.TENCENT_TTS_SECRET_ID, Field.TENCENT_TTS_SECRET_KEY)
        OSS -> listOf(Field.OSS_KEY_ID, Field.OSS_KEY_SECRET)
        else -> emptyList()
    }
}

internal object ServiceConnectionsRepository {
    private val mutex = Mutex()
    private val revision = MutableStateFlow(0L)
    val changes = revision.asStateFlow()
    fun changed() { revision.update { it + 1 } }

    suspend fun values(context: Context, connection: ServiceConnection): List<String> = with(connection) {
        when (category) {
            "语音" -> SpeechSettingsRepository.credentials(context).let { stored -> speech.map(stored::value) }
            "网页" -> WebToolsSettingsRepository.credentials(context).let { when (connection) {
                ServiceConnection.WEB_DEEPSEEK -> listOf(it.deepSeekApiKey)
                ServiceConnection.WEB_SEARCH -> listOf(it.customSearchApiKey)
                else -> listOf(it.customFetchApiKey)
            } }
            else -> CloudToolsSettingsRepository.credentials(context).let { when (connection) {
                ServiceConnection.CLOUD_DEEPSEEK -> listOf(it.deepSeekApiKey)
                ServiceConnection.CLOUD_BAILIAN -> listOf(it.bailianApiKey)
                ServiceConnection.CLOUD_BAIDU -> listOf(it.baiduApiKey, it.baiduSecretKey)
                else -> listOf(it.tencentSecretId, it.tencentSecretKey)
            } }
        }
    }

    suspend fun save(context: Context, connection: ServiceConnection, draft: List<String>, expected: List<String>) = mutex.withLock {
        val values = draft.map(String::trim)
        require(values.size == connection.labels.size && values.all { it.length <= 8192 && it.none(Char::isISOControl) })
        require(values.all(String::isBlank) || values.none(String::isBlank))
        check(values(context, connection) == expected)
        when (connection.category) {
            "语音" -> SpeechSettingsRepository.updateCredentials(context, connection.speech.zip(values).toMap())
            "网页" -> {
                val old = WebToolsSettingsRepository.credentials(context)
                val updated = when (connection) {
                    ServiceConnection.WEB_DEEPSEEK -> old.copy(deepSeekApiKey = values[0])
                    ServiceConnection.WEB_SEARCH -> old.copy(customSearchApiKey = values[0])
                    else -> old.copy(customFetchApiKey = values[0])
                }
                WebToolsSettingsRepository.saveCredentials(context, updated)
            }
            else -> {
                val old = CloudToolsSettingsRepository.credentials(context)
                val updated = when (connection) {
                    ServiceConnection.CLOUD_DEEPSEEK -> old.copy(deepSeekApiKey = values[0])
                    ServiceConnection.CLOUD_BAILIAN -> old.copy(bailianApiKey = values[0])
                    ServiceConnection.CLOUD_BAIDU -> old.copy(baiduApiKey = values[0], baiduSecretKey = values[1])
                    else -> old.copy(tencentSecretId = values[0], tencentSecretKey = values[1])
                }
                CloudToolsSettingsRepository.saveCredentials(context, updated)
            }
        }
        changed()
    }
}
