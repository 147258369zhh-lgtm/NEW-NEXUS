package io.github.mangi.nexo.ui.screens.localmodel

import io.github.mangi.nexo.agent.model.NpuModelTargeting
import io.github.mangi.nexo.data.repository.LocalModelPreset
import io.github.mangi.nexo.data.repository.LocalModelRecord
import io.github.zhh_lgtm.nexo.ui.providers.LocalCatalogKind as LocalModelTypeFilter
import io.github.zhh_lgtm.nexo.ui.providers.LocalCatalogTier

internal fun localPresetType(preset: LocalModelPreset): LocalModelTypeFilter =
    primaryCatalogType(preset.inputModalities, preset.outputModalities)

internal fun localModelType(record: LocalModelRecord): LocalModelTypeFilter =
    primaryCatalogType(record.inputModalities, record.outputModalities)

private fun primaryCatalogType(input: List<String>, output: List<String>): LocalModelTypeFilter = when {
    "audio" in output -> LocalModelTypeFilter.TTS
    "audio" in input -> LocalModelTypeFilter.ASR
    "embedding" in output -> LocalModelTypeFilter.EMBEDDING
    "image" in input -> LocalModelTypeFilter.VISION
    else -> LocalModelTypeFilter.TEXT
}

internal fun isPresetRecommendedForDevice(
    preset: LocalModelPreset,
    ramBytes: Long,
    deviceSoc: String?,
): Boolean {
    val gib = 1024L * 1024 * 1024
    val npuTarget = NpuModelTargeting.targetOf(preset.url)
    if (npuTarget != null && NpuModelTargeting.matches(npuTarget, deviceSoc)) return true
    if (ramBytes <= 0L) return false
    val size = preset.expectedSizeBytes ?: return false
    return when {
        ramBytes >= 14L * gib -> preset.id in setOf(
            LocalModelPreset.Gemma4E4B.id,
            LocalModelPreset.Qwen3FourB.id,
            LocalModelPreset.Gemma4E2B.id,
        )
        ramBytes >= 10L * gib -> preset.id in setOf(
            LocalModelPreset.Gemma4E2B.id,
            LocalModelPreset.Qwen3OnePointSevenB.id,
            LocalModelPreset.Qwen25ThreeB.id,
        )
        ramBytes >= 7L * gib -> size <= 1_400L * 1024 * 1024 && preset.id in setOf(
            LocalModelPreset.Gemma3OneBInt4.id,
            LocalModelPreset.Qwen3OnePointSevenB.id,
            LocalModelPreset.Qwen25OnePointFiveB.id,
        )
        else -> size <= 600L * 1024 * 1024
    }
}

internal fun localCatalogTier(preset: LocalModelPreset): LocalCatalogTier = when (preset.id) {
    LocalModelPreset.Qwen3DynamicInt4.id,
    LocalModelPreset.Qwen25Small.id,
    -> LocalCatalogTier.LIGHT

    LocalModelPreset.Qwen3OnePointSevenB.id,
    LocalModelPreset.Qwen25OnePointFiveB.id,
    LocalModelPreset.Gemma3OneBInt4.id,
    -> LocalCatalogTier.BALANCED

    LocalModelPreset.Qwen25ThreeB.id,
    LocalModelPreset.Gemma4E2B.id,
    -> LocalCatalogTier.HIGH

    LocalModelPreset.Qwen3FourB.id -> LocalCatalogTier.LARGE
    else -> when {
        (preset.expectedSizeBytes ?: 0L) < 800L * 1024 * 1024 -> LocalCatalogTier.LIGHT
        (preset.expectedSizeBytes ?: 0L) < 1_500L * 1024 * 1024 -> LocalCatalogTier.BALANCED
        (preset.expectedSizeBytes ?: 0L) < 2_500L * 1024 * 1024 -> LocalCatalogTier.HIGH
        else -> LocalCatalogTier.LARGE
    }
}

internal fun localModelMatchesType(
    record: LocalModelRecord,
    type: LocalModelTypeFilter,
): Boolean {
    val input = record.inputModalities.map(String::lowercase).toSet()
    val output = record.outputModalities.map(String::lowercase).toSet()
    return when (type) {
        LocalModelTypeFilter.TEXT -> "text" in input && "text" in output
        LocalModelTypeFilter.TTS -> "text" in input && "audio" in output
        LocalModelTypeFilter.ASR -> "audio" in input && output.any { it in setOf("text", "keyword", "speaker_embedding") }
        LocalModelTypeFilter.VISION -> "image" in input
        LocalModelTypeFilter.EMBEDDING -> "embedding" in output
    }
}
