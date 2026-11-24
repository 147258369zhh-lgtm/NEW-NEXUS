package io.github.mangi.nexo.agent.runtime

/** Presentation only: never changes task admission, approvals, execution or the foreground lease. */
internal object RunProgressPresentation {
    data class GuiAction(val runId: String, val resume: Boolean)
    data class NotificationKey(val text: String, val shortText: String, val promoted: Boolean, val guiAction: GuiAction?)

    fun <T> visibleRun(runs: List<T>, ownerId: String?, id: (T) -> String, quiet: (T) -> Boolean): T? =
        runs.firstOrNull { id(it) == ownerId && !quiet(it) } ?: runs.firstOrNull { !quiet(it) }

    fun hideAmbientOverlay(quiet: Boolean, needsUserControl: Boolean): Boolean = quiet && !needsUserControl
}
