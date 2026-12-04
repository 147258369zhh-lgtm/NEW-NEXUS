package io.github.mangi.nexo.ui.screens.tasks

import io.github.mangi.nexo.fork.tasks.AutomationTrigger
import io.github.mangi.nexo.fork.tasks.AutomationTriggerEntity
import io.github.mangi.nexo.fork.tasks.LocationAutomationConfig
import io.github.mangi.nexo.fork.tasks.TaskDependencyConfig

/** Pure snapshot/switch/merge logic for the editor's multi-event trigger draft. */
internal object AutomationTriggerEditorDraft {
    data class Draft(
        val trigger: AutomationTrigger,
        val group: AutomationTriggerGroup,
        val source: String = "",
        val extension: String = "xlsx",
        val cooldown: Int = 900,
        val dependencySourceIds: List<String> = emptyList(),
        val dependencyMode: TaskDependencyConfig.Mode = TaskDependencyConfig.Mode.ALL,
        val batteryThreshold: Int = 20,
        val locationLatitude: String = "",
        val locationLongitude: String = "",
        val locationRadius: Int = 300,
    )

    data class SwitchResult(val selected: Map<AutomationTrigger, AutomationTriggerEntity>, val draft: Draft)

    fun restore(trigger: AutomationTrigger, event: AutomationTriggerEntity?): Draft {
        var draft = Draft(
            trigger = trigger,
            group = automationTriggerGroup(trigger),
            source = event?.source.orEmpty(),
            extension = event?.extension ?: "xlsx",
            cooldown = event?.cooldownSeconds ?: 900,
            batteryThreshold = event?.source?.toIntOrNull()?.coerceIn(1, 100) ?: 20,
        )
        if (event != null && trigger in setOf(AutomationTrigger.LOCATION_ENTER, AutomationTrigger.LOCATION_EXIT)) {
            runCatching { LocationAutomationConfig.parse(event.source) }.getOrNull()?.let { area ->
                draft = draft.copy(
                    locationLatitude = area.latitude.toString(),
                    locationLongitude = area.longitude.toString(),
                    locationRadius = area.radiusMeters,
                )
            }
        }
        if (event != null && trigger in setOf(AutomationTrigger.TASK_SUCCEEDED, AutomationTrigger.TASK_FAILED)) {
            runCatching {
                if (TaskDependencyConfig.isConfig(event.source)) TaskDependencyConfig.parse(event.source)
                else TaskDependencyConfig(listOf(event.source), TaskDependencyConfig.Mode.ALL)
            }.getOrNull()?.let { dependency ->
                draft = draft.copy(dependencySourceIds = dependency.taskIds, dependencyMode = dependency.mode)
            }
        }
        return draft
    }

    /** The caller validates/builds the visible event before this changes the selected snapshot. */
    fun switch(
        current: Draft,
        next: AutomationTrigger,
        selected: Map<AutomationTrigger, AutomationTriggerEntity>,
        buildCurrent: () -> AutomationTriggerEntity,
    ): Result<SwitchResult> = runCatching {
        if (next == current.trigger) return@runCatching SwitchResult(selected, current)
        val saved = if (current.trigger in selected) selected + (current.trigger to buildCurrent()) else selected
        SwitchResult(saved, restore(next, saved[next]))
    }

    fun setSelected(
        draft: Draft,
        selected: Map<AutomationTrigger, AutomationTriggerEntity>,
        enabled: Boolean,
        buildCurrent: () -> AutomationTriggerEntity,
    ): Result<Map<AutomationTrigger, AutomationTriggerEntity>> = runCatching {
        when {
            !enabled -> selected - draft.trigger
            draft.trigger in selected -> selected + (draft.trigger to buildCurrent())
            else -> selected + (draft.trigger to buildCurrent())
        }
    }

    /** Keeps the original map order and replaces the currently edited event only if already selected. */
    fun mergeForSave(
        draft: Draft,
        selected: Map<AutomationTrigger, AutomationTriggerEntity>,
        buildCurrent: () -> AutomationTriggerEntity,
    ): List<AutomationTriggerEntity> =
        (if (draft.trigger in selected) selected + (draft.trigger to buildCurrent()) else selected).values.toList()
}
