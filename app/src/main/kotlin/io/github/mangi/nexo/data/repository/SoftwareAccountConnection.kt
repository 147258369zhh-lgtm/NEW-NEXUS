package io.github.mangi.nexo.data.repository

import io.github.mangi.nexo.NexoApp
import io.github.mangi.nexo.agent.runtime.AgentRunController
import io.github.mangi.nexo.agent.runtime.AgentRunCancelledException
import io.github.mangi.nexo.data.datastore.SettingsDataStore
import io.github.mangi.nexo.data.model.Model
import io.github.mangi.nexo.data.model.OpenAiCompatibleProviderSetting
import io.github.mangi.nexo.data.model.ProviderAccountSummary
import io.github.mangi.nexo.data.model.ProviderAuthException
import io.github.mangi.nexo.data.model.ProviderCredentialBinding
import io.github.mangi.nexo.data.model.ProviderLoginPrompt
import io.github.mangi.nexo.data.model.ProviderSetting
import io.github.mangi.nexo.data.model.catalogAcceptsChat
import io.github.mangi.nexo.data.provider.ProviderConnectionProfile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Dedicated software sign-in never repurposes an API Key account or publishes a placeholder. */
internal object SoftwareAccountConnection {
    private val publicationLocks = Array(32) { Mutex() }

    data class Result(val account: ProviderAccountSummary, val modelCount: Int, val verifiedModelId: String)
    data class TestCandidate(val id: String, val name: String)

    fun draft(profile: ProviderConnectionProfile, label: String, id: String = ProviderRepository.newId()) =
        OpenAiCompatibleProviderSetting(
            id = id, name = label, baseUrl = profile.baseUrl, sourceType = profile.sourceType,
            endpointMode = profile.endpointMode, authMode = profile.authMode,
        )

    suspend fun connect(
        provider: ProviderSetting,
        controller: AgentRunController,
        onPrompt: (ProviderLoginPrompt) -> Unit,
        chooseTestModel: suspend (List<TestCandidate>) -> String,
    ): Result = connectVerified(
        provider = provider,
        controller = controller,
        onPrompt = onPrompt,
        load = ProviderRepository::providerById,
        authorize = ProviderCredentialRepository::login,
        fetch = { RemoteModelFetcher.fetchCatalog(it).getOrThrow() },
        chooseTestModel = chooseTestModel,
        probe = { testedProvider, model ->
            ProviderConnectionProbe.testDraft(testedProvider.copy(models = listOf(model))).getOrThrow()
        },
        bindingCurrent = ProviderCredentialRepository::isCurrent,
        publish = { ProviderSettingsService(SettingsDataStore.applicationContext()).save(it) },
        forget = ProviderCredentialRepository::forget,
        recordVerification = { providerId, model, binding ->
            ProviderRepository.mutationMutex.withLock {
                val saved = ProviderRepository.providerById(providerId)
                if (saved?.authMode == binding.authMode && saved.models.any { it.id == model.id && it.modelId == model.modelId && it.isEnabled } &&
                    ProviderCredentialRepository.isCurrent(binding)) {
                    val context = SettingsDataStore.applicationContext()
                    ProviderConnectionHealthStore.recordCatalogSuccess(context, providerId)
                    ProviderConnectionHealthStore.recordModel(context, providerId, model, true, "文本试跑已通过")
                }
            }
        },
    ).also {
        try { RuntimeConfigRepository.syncToRemotePreferences(NexoApp.serviceInstance) }
        catch (cancelled: CancellationException) { throw cancelled }
        // Already committed; the next runtime settings refresh can retry sync.
        catch (_: Exception) { }
    }

    internal suspend fun connectVerified(
        provider: ProviderSetting,
        controller: AgentRunController,
        onPrompt: (ProviderLoginPrompt) -> Unit,
        load: suspend (String) -> ProviderSetting?,
        authorize: (String, String, AgentRunController, (ProviderLoginPrompt) -> Unit) -> ProviderAccountSummary,
        fetch: suspend (ProviderSetting) -> RemoteModelCatalog,
        chooseTestModel: suspend (List<TestCandidate>) -> String,
        probe: suspend (OpenAiCompatibleProviderSetting, Model) -> Unit,
        bindingCurrent: (ProviderCredentialBinding) -> Boolean,
        publish: suspend (ProviderSetting) -> Unit,
        forget: (String) -> Unit,
        recordVerification: suspend (String, Model, ProviderCredentialBinding) -> Unit = { _, _, _ -> },
        profile: ProviderConnectionProfile? = ProviderConnectionProfile.forAuthMode(provider.authMode),
    ): Result = publicationLocks[provider.id.hashCode() and (publicationLocks.size - 1)].withLock {
        controller.throwIfCancelled()
        require(provider is OpenAiCompatibleProviderSetting && profile != null && provider.isEnabled && !provider.isBuiltIn &&
            provider.id.isNotBlank() && provider.authMode == profile.authMode && provider.baseUrl == profile.baseUrl && provider.endpointMode == profile.endpointMode &&
            provider.sourceType == profile.sourceType && provider.apiKey.isEmpty() && provider.models.isEmpty() &&
            provider.customHeaders.isEmpty() && provider.customBody.isEmpty()) { "软件账号连接参数无效" }
        check(load(provider.id) == null) { "账号已存在，请在对应账号中管理" }
        try {
            val account = authorize(provider.id, provider.authMode, controller, onPrompt)
            controller.throwIfCancelled()
            if (account.needsReauthentication || !account.planEnabled) {
                throw ProviderAuthException("software_account_no_scope", "授权未授予模型调用权限，未添加账号")
            }
            val catalog = try { fetch(provider) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (cancelled: AgentRunCancelledException) { throw cancelled }
            catch (_: Exception) {
                throw ProviderAuthException("software_catalog_unavailable", "授权已返回，但未能读取该账号的模型目录，未添加账号")
            }
            val binding = catalog.accountBinding
            if (!catalog.matches(provider) || binding == null || binding.providerId != provider.id ||
                binding.authMode != provider.authMode || !bindingCurrent(binding)) {
                throw ProviderAuthException("software_session_changed", "授权已失效或更换，请重新接入")
            }
            val models = reconcileRemoteModels(emptyList(), catalog.models, catalog.models.mapTo(mutableSetOf()) { it.modelId },
                provider.authMode).models
            val candidates = models.filter { it.isEnabled && it.catalogAcceptsChat() }
            if (candidates.isEmpty()) {
                throw ProviderAuthException("software_catalog_empty", "该账号没有返回可用的对话模型，未添加账号")
            }
            val selectedId = withTimeoutOrNull(120_000L) {
                chooseTestModel(candidates.map { TestCandidate(it.id, it.displayName.ifBlank { it.modelId }) })
            } ?: throw ProviderAuthException("software_confirmation_expired", "试跑确认已超时，未添加账号")
            val tested = candidates.singleOrNull { it.id == selectedId }
                ?: throw ProviderAuthException("software_invalid_test_model", "选择的模型不在当前账号目录中，未添加账号")
            controller.throwIfCancelled()
            currentCoroutineContext().ensureActive()
            if (!bindingCurrent(binding)) {
                throw ProviderAuthException("software_session_changed", "授权已失效或更换，请重新接入")
            }
            try {
                probe(provider, tested)
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (cancelled: AgentRunCancelledException) { throw cancelled }
            catch (_: Exception) {
                throw ProviderAuthException("software_inference_unverified", "目录已同步，但模型试跑未通过，未添加账号")
            }
            controller.throwIfCancelled()
            currentCoroutineContext().ensureActive()
            if (!bindingCurrent(binding)) {
                throw ProviderAuthException("software_session_changed", "授权已失效或更换，请重新接入")
            }
            // Preserve the catalog, but do not expose untested models to global selectors by default.
            publish(provider.copy(models = models.map { it.copy(isEnabled = it.id == tested.id) }))
            try { recordVerification(provider.id, tested, binding) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { /* Evidence is advisory; the verified provider is already saved. */ }
            Result(account, models.size, tested.id)
        } catch (failure: Exception) {
            // Cancellation can occur after a durable publish; never remove credentials from a saved row.
            withContext(NonCancellable) {
                runCatching { if (load(provider.id) == null) forget(provider.id) }
            }
            throw failure
        }
    }
}
