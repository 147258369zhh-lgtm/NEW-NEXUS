package io.github.mangi.nexo.ui.screens.subagent

import io.github.mangi.nexo.data.model.SubagentProfileBinding
import io.github.mangi.nexo.data.model.SubagentSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SubagentProfileBindingPolicyTest {
    @Test
    fun renameMovesOnlyThatProfilesBindingAndUpdatesMatchingDefault() {
        val moved = SubagentProfileBinding(modelId = "model-a", tools = listOf("tool-a"))
        val untouched = SubagentProfileBinding(modelId = "model-b", tools = listOf("tool-b"))
        val settings = SubagentSettings(
            profiles = mapOf("alpha" to moved, "beta" to untouched),
            defaultMeetingHostProfile = "alpha",
        )

        val renamed = SubagentProfileBindingPolicy.rename(settings, "alpha", "gamma")

        assertNull(renamed.profiles["alpha"])
        assertEquals(moved, renamed.profiles["gamma"])
        assertEquals(untouched, renamed.profiles["beta"])
        assertEquals("gamma", renamed.defaultMeetingHostProfile)
    }

    @Test
    fun deleteRemovesOnlyDeletedRoleAndResetsItsDefaultReference() {
        val kept = SubagentProfileBinding(modelId = "model-kept", tools = listOf("tool-kept"))
        val deleted = SubagentProfileBinding(modelId = "model-deleted", tools = listOf("tool-deleted"))
        val settings = SubagentSettings(
            profiles = mapOf("kept" to kept, "removed" to deleted),
            defaultMeetingHostProfile = "removed",
        )

        val result = SubagentProfileBindingPolicy.delete(settings, "removed")

        assertNull(result.profiles["removed"])
        assertEquals(kept, result.profiles["kept"])
        assertEquals("meeting-host", result.defaultMeetingHostProfile)
    }

    @Test
    fun editingProfileUpdatesItsRequestedBindingsAndRetainsOtherBindingFields() {
        val original = SubagentProfileBinding(
            providerId = "old-provider",
            modelId = "old-model",
            reasoningEffort = "low",
            candidateRoutingEnabled = true,
            tools = listOf("old-tool"),
            disallowedTools = listOf("blocked-tool"),
            contextWindow = 16_000,
            maxToolCalls = 8,
        )
        val unrelated = SubagentProfileBinding(modelId = "other-model", tools = listOf("other-tool"))
        val settings = SubagentSettings(profiles = mapOf("alpha" to original, "beta" to unrelated))

        val result = SubagentProfileBindingPolicy.edit(
            settings = settings,
            originalName = "alpha",
            savedName = "alpha",
            edit = SubagentProfileBindingEdit(
                providerId = "new-provider",
                modelId = "new-model",
                reasoningEffort = "high",
                tools = listOf("new-tool"),
                contextWindow = 32_000,
            ),
        )

        assertEquals(
            original.copy(
                providerId = "new-provider",
                modelId = "new-model",
                reasoningEffort = "high",
                tools = listOf("new-tool"),
                contextWindow = 32_000,
            ),
            result.profiles["alpha"],
        )
        assertEquals(unrelated, result.profiles["beta"])
    }

    @Test
    fun renameAndEditDoesNotLeaveOldKeyOrUseUnrelatedRoleBinding() {
        val renamedBinding = SubagentProfileBinding(modelId = "alpha-model", tools = listOf("alpha-tool"))
        val targetRoleBinding = SubagentProfileBinding(modelId = "target-model", tools = listOf("target-tool"))
        val settings = SubagentSettings(profiles = mapOf("alpha" to renamedBinding, "target" to targetRoleBinding))

        val result = SubagentProfileBindingPolicy.edit(
            settings = settings,
            originalName = "alpha",
            savedName = "renamed",
            edit = SubagentProfileBindingEdit(
                providerId = "provider-new",
                modelId = "alpha-model-new",
                reasoningEffort = null,
                tools = listOf("alpha-tool-new"),
                contextWindow = null,
            ),
        )

        assertNull(result.profiles["alpha"])
        assertEquals("alpha-model-new", result.profiles["renamed"]?.modelId)
        assertEquals(listOf("alpha-tool-new"), result.profiles["renamed"]?.tools)
        assertEquals(targetRoleBinding, result.profiles["target"])
    }
}
