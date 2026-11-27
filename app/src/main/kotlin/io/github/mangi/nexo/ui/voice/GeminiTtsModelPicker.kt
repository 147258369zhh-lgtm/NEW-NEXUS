package io.github.mangi.nexo.ui.voice

import io.github.mangi.nexo.data.model.GeminiTtsModel
import io.github.mangi.nexo.data.model.ModelSource
import io.github.mangi.nexo.data.model.ProviderSetting
import io.github.mangi.nexo.data.model.SpeechConnectionSource
import io.github.mangi.nexo.data.model.SpeechSettings
import io.github.mangi.nexo.data.model.TtsProvider

/** Null keeps the normal presets. An empty list means an explicit account has no usable imports. */
internal fun geminiCatalogTtsModels(
    settings: SpeechSettings,
    credentialEligibleAccounts: List<ProviderSetting>,
): List<GeminiTtsModel>? {
    if (settings.tts != TtsProvider.GEMINI || settings.ttsConnectionSource != SpeechConnectionSource.DEFAULT) return null
    val boundId = settings.ttsAccountId ?: return null
    val account = credentialEligibleAccounts.singleOrNull { it.id == boundId } ?: return emptyList()
    // Speech consumes only the account key and the adapter's own request shape, not catalog overrides.
    if (account.customHeaders.isNotEmpty() || account.customBody.isNotEmpty()) return emptyList()
    val modelsByApiId = GeminiTtsModel.entries.associateBy { it.apiId }
    val imported = account.models.asSequence()
        .filter { it.isEnabled && it.source == ModelSource.REMOTE && it.customHeaders.isEmpty() && it.customBody.isEmpty() }
        .mapNotNull { modelsByApiId[it.modelId] }
        .toSet()
    return GeminiTtsModel.entries.filter { it in imported }
}

internal class GeminiTtsModelPicker(current: GeminiTtsModel, catalogModels: List<GeminiTtsModel>?) {
    private val selectable = catalogModels ?: GeminiTtsModel.entries
    // Display a saved preset even if no longer offered, without making it a new choice.
    val models = if (current in selectable) selectable else selectable + current
    val selectedIndex = models.indexOf(current)
    val hasAlternative = selectable.any { it != current }

    fun alternativeAt(index: Int): GeminiTtsModel? = selectable.getOrNull(index)?.takeUnless { index == selectedIndex }
}
