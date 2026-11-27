package io.github.mangi.nexo.agent.capability

import io.github.mangi.nexo.application.capability.ConfiguredCapabilities
import io.github.mangi.nexo.data.model.*
import io.github.mangi.nexo.data.repository.resolveCloudProviderCredentials
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class ConfiguredCapabilitiesTest {
    private val deepSeek = OpenAiCompatibleProviderSetting("ds", "DeepSeek", "https://api.deepseek.com/v1", apiKey = "test-ds")
    private val second = deepSeek.copy(id = "other-ds", name = "Other account", apiKey = "test-other")
    private val bailian = OpenAiCompatibleProviderSetting("bl", "百炼", "https://dashscope.aliyuncs.com/compatible-mode/v1", apiKey = "test-bl")

    @Test fun onlyEligibleConfiguredAccountsAppearInCapabilitySelections() {
        val disabled = deepSeek.copy(id = "disabled", isEnabled = false)
        val empty = deepSeek.copy(id = "no-key", apiKey = "")
        val relay = deepSeek.copy(id = "relay", baseUrl = "https://other.example/v1")
        assertEquals(listOf("ds", "other-ds"), ConfiguredCapabilities.webAccounts(WebToolsSettings(),
            listOf(deepSeek, second, bailian, disabled, empty, relay)).map { it.id })
        assertTrue(ConfiguredCapabilities.webAccounts(WebToolsSettings(deepSeek = DeepSeekWebConfig("https://other.example/v1")),
            listOf(deepSeek)).isEmpty())
    }

    @Test fun cloudUsesExactAccountAndRetainsExistingBindingWhenAccountDisappears() {
        val ocr = CloudCapabilities.definitions.single { it.operation == "ocr" }
        val providers = listOf(deepSeek, second, bailian)
        val config = CloudToolsSettings(enabled = true)
        val choices = ConfiguredCapabilities.cloudChoices(ocr, config, CloudToolsCredentials(), providers)
        assertEquals(listOf("ds", "other-ds"), choices.map { it.accountId })
        val saved = ConfiguredCapabilities.selectCloudAccount(config, choices.last())
        assertEquals("test-other", resolveCloudProviderCredentials(saved, CloudToolsCredentials(), providers).credentials.deepSeekApiKey)
        assertEquals("", resolveCloudProviderCredentials(saved, CloudToolsCredentials(deepSeekApiKey = "dedicated"),
            listOf(deepSeek)).credentials.deepSeekApiKey)
        assertEquals("other-ds", saved.deepSeekAccountId)
        assertEquals(config.routes, saved.routes)
    }

    @Test fun publicBailianCanBeConfiguredWithoutSharingItsKeyWithAnUnrelatedWorkspace() {
        val op = CloudCapabilities.definitions.single { it.operation == "embedding" }
        val config = CloudToolsSettings(enabled = true)
        val choice = ConfiguredCapabilities.cloudChoices(op, config, CloudToolsCredentials(), listOf(bailian)).single()
        val saved = ConfiguredCapabilities.selectCloudAccount(config, choice)
        assertEquals("https://dashscope.aliyuncs.com", saved.bailian.baseUrl)
        assertEquals("test-bl", resolveCloudProviderCredentials(saved, CloudToolsCredentials(), listOf(bailian)).credentials.bailianApiKey)
        val workspace = config.copy(bailian = config.bailian.copy(workspaceId = "team-workspace"))
        assertTrue(ConfiguredCapabilities.cloudChoices(op, workspace, CloudToolsCredentials(), listOf(bailian)).isEmpty())
    }

    @Test fun speechCanPickBetweenTwoAccountsWithoutOfferingUnconfiguredVendors() = runBlocking {
        val before = SpeechSettings(tts = TtsProvider.NONE)
        val speech = SpeechCredentials()
        val choices = ConfiguredCapabilities.speechChoices(before, speech, listOf(deepSeek, second), null, true, false)
        assertEquals(TtsProvider.NONE, choices.first().tts)
        assertEquals(listOf("ds", "other-ds"), choices.drop(1).map { it.accountId })
        assertTrue(choices.drop(1).all { it.tts == TtsProvider.DEEPSEEK })
        val after = ConfiguredCapabilities.selectSpeech(before, choices.last())
        assertEquals(TtsProvider.DEEPSEEK, after.tts)
        assertEquals("other-ds", after.ttsAccountId)
        assertEquals(before.asr, after.asr)
        val missing = ConfiguredCapabilities.speechChoices(after, speech, listOf(deepSeek), null, true, false)
        assertEquals("other-ds", missing.first().accountId)
        assertFalse(missing.first().ready)
    }

    @Test fun anIndependentSpeechKeyWithMissingParametersCanBeFinishedInDetailsOnly() = runBlocking {
        val before = SpeechSettings(tts = TtsProvider.NONE)
        val stored = SpeechCredentials(iflytekTtsApiKey = "test-key", iflytekTtsApiSecret = "test-secret")
        val main = ConfiguredCapabilities.speechChoices(before, stored, emptyList(), null, true, false)
        val details = ConfiguredCapabilities.speechChoices(before, stored, emptyList(), null, true, false, includeSetup = true)
        assertTrue(main.none { it.tts == TtsProvider.IFLYTEK })
        val pending = details.single { it.tts == TtsProvider.IFLYTEK }
        assertFalse(pending.ready)
        assertEquals(TtsProvider.IFLYTEK, ConfiguredCapabilities.selectSpeech(before, pending).tts)
        assertTrue(details.none { it.tts == TtsProvider.DOUBAO })
    }

    @Test fun overviewDoesNotPromoteCatalogOnlyMediaOrDisabledCredentials() {
        val media = OpenAiCompatibleProviderSetting(id = "ark", name = "豆包", baseUrl = "https://ark.cn-beijing.volces.com/api/v3",
            apiKey = "test-ark", models = listOf(
                Model("image", "doubao-seedream-fixture", "生图", outputModalities = listOf("image")),
                Model("video", "doubao-seedance-fixture", "视频", outputModalities = listOf("video")),
            ))
        val rows = ConfiguredCapabilities.accountOverview(listOf(media, bailian.copy(isEnabled = false), deepSeek.copy(apiKey = "")),
            CloudToolsSettings(), WebToolsSettings(), emptyList(), emptyList()) { it.apiKey.isNotBlank() }
        assertEquals(listOf("ark"), rows.map { it.id })
        assertTrue(rows.single().capabilities.single { it.label == "生图" }.selectable)
        assertFalse(rows.single().capabilities.single { it.label == "文生视频" }.selectable)
        assertFalse(rows.single().capabilities.any { it.label == "网页搜索" })
    }

    @Test fun customWebEntryNeedsAValidEndpointAndCurrentSharedOrigin() {
        val config = WebToolsSettings(customSearch = CustomWebSearchConfig(url = "https://search.example/api"),
            customFetch = CustomWebFetchConfig(url = "https://reader.example/api"),
            customFetchSearchAccountOrigin = "https://search.example")
        assertFalse(ConfiguredCapabilities.customWebReady(WebToolsSettings(), WebToolsCredentials(), true))
        assertTrue(ConfiguredCapabilities.customWebReady(config, WebToolsCredentials(), true))
        assertFalse(ConfiguredCapabilities.customWebReady(config, WebToolsCredentials(customSearchApiKey = "test-search"), false))
        assertTrue(ConfiguredCapabilities.customWebReady(config.copy(customFetchSearchAccountOrigin = null), WebToolsCredentials(), false))
    }
}
