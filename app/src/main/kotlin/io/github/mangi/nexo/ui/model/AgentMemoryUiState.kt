package io.github.mangi.nexo.ui.model

import androidx.compose.runtime.Immutable
import io.github.mangi.nexo.data.repository.AgentMemoryStore
import io.github.zhh_lgtm.nexo.memory.AgentMemoryScope

@Immutable
data class AgentMemoryUiState(
    val enabled: Boolean = true,
    val isLoading: Boolean = true,
    val isSaving: Boolean = false,
    val draft: String = "",
    val savedContent: String = "",
    val savedRevision: String = "",
    val draftBytes: Int = 0,
    val maxBytes: Int = AgentMemoryStore.MAX_FILE_BYTES,
    val coreBudgetChars: Int = io.github.zhh_lgtm.nexo.memory.TaskMemorySelector.coreBudget(null),
    val totalBudgetChars: Int = io.github.zhh_lgtm.nexo.memory.TaskMemorySelector.budget(null),
    val scopes: List<AgentMemoryScope> = listOf(AgentMemoryScope.GLOBAL),
    val selectedScope: AgentMemoryScope = AgentMemoryScope.GLOBAL,
    val scopeNames: Map<String, String> = emptyMap(),
    val characters: Map<String, String> = emptyMap(),
    val notice: String? = null,
) {
    val hasUnsavedChanges: Boolean get() = draft != savedContent
    val canSave: Boolean
        get() = !isLoading && !isSaving && hasUnsavedChanges &&
            draftBytes <= maxBytes
}
