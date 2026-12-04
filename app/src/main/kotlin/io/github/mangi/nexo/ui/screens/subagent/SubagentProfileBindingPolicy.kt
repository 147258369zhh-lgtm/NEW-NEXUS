package io.github.mangi.nexo.ui.screens.subagent

import io.github.mangi.nexo.data.model.SubagentProfileBinding
import io.github.mangi.nexo.data.model.SubagentSettings

internal data class SubagentProfileBindingEdit(
    val providerId: String?,
    val modelId: String?,
    val reasoningEffort: String?,
    val tools: List<String>?,
    val contextWindow: Int?,
)

/** Pure profile-binding transformations; persistence remains owned by the screen/repository. */
internal object SubagentProfileBindingPolicy {
    fun withBinding(
        settings: SubagentSettings,
        profileName: String,
        binding: SubagentProfileBinding?,
    ): SubagentSettings {
        val key = profileName.trim().lowercase()
        val normalized = binding?.copy(
            providerId = binding.providerId?.trim()?.takeIf(String::isNotEmpty),
            modelId = binding.modelId?.trim()?.takeIf(String::isNotEmpty),
            reasoningEffort = binding.reasoningEffort?.trim()?.takeIf(String::isNotEmpty),
            tools = binding.tools
                ?.map(String::trim)
                ?.filter(String::isNotEmpty)
                ?.distinct(),
            disallowedTools = binding.disallowedTools
                .map(String::trim)
                .filter(String::isNotEmpty)
                .distinct(),
            contextWindow = binding.contextWindow?.takeIf { it > 0 },
            maxToolCalls = binding.maxToolCalls?.takeIf { it > 0 },
        )?.takeUnless {
            it.providerId == null &&
                it.modelId == null &&
                it.reasoningEffort == null &&
                it.candidateRoutingEnabled == null &&
                it.tools == null &&
                it.disallowedTools.isEmpty() &&
                it.contextWindow == null &&
                it.maxToolCalls == null
        }
        val updated = settings.profiles.toMutableMap()
        if (normalized == null) updated.remove(key) else updated[key] = normalized
        return settings.copy(profiles = updated)
    }

    fun rename(
        settings: SubagentSettings,
        oldName: String,
        newName: String,
    ): SubagentSettings {
        val oldKey = oldName.trim().lowercase()
        val newKey = newName.trim().lowercase()
        val binding = settings.profiles[oldKey]
        val updated = settings.profiles.toMutableMap()
        updated.remove(oldKey)
        if (binding != null) updated[newKey] = binding
        return settings.copy(
            profiles = updated,
            defaultMeetingHostProfile = if (settings.defaultMeetingHostProfile == oldKey) {
                newKey
            } else {
                settings.defaultMeetingHostProfile
            },
        )
    }

    fun delete(settings: SubagentSettings, profileName: String): SubagentSettings {
        val key = profileName.lowercase()
        return settings.copy(
            profiles = settings.profiles - key,
            defaultMeetingHostProfile = if (settings.defaultMeetingHostProfile == profileName) {
                "meeting-host"
            } else {
                settings.defaultMeetingHostProfile
            },
        )
    }

    fun edit(
        settings: SubagentSettings,
        originalName: String?,
        savedName: String,
        edit: SubagentProfileBindingEdit,
    ): SubagentSettings {
        val renamed = if (originalName != null && originalName.trim().lowercase() != savedName.trim().lowercase()) {
            rename(settings, originalName, savedName)
        } else {
            settings
        }
        val updatedBinding = (renamed.bindingFor(savedName) ?: SubagentProfileBinding()).copy(
            providerId = edit.providerId,
            modelId = edit.modelId,
            reasoningEffort = edit.reasoningEffort,
            tools = edit.tools,
            contextWindow = edit.contextWindow,
        )
        return withBinding(renamed, savedName, updatedBinding)
    }
}
