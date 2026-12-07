package io.github.mangi.nexo.agent.runtime

import android.content.Context
import android.view.View
import androidx.savedstate.SavedStateRegistryOwner
import io.github.mangi.nexo.agent.overlay.AgentOverlayState
import io.github.mangi.nexo.agent.virtualdisplay.VirtualDisplayGestureTarget
import io.github.mangi.nexo.agent.virtualdisplay.VirtualDisplayPreviewSource
import io.github.mangi.nexo.agent.virtualdisplay.VirtualDisplaySnapshot
import kotlinx.coroutines.flow.StateFlow

/** Creates presentation views. The service retains window ownership and performs all run operations. */
internal interface RuntimeOverlayViewFactory {
    fun createGlow(context: Context, owner: SavedStateRegistryOwner, content: () -> Glow): View
    fun createCapsule(context: Context, owner: SavedStateRegistryOwner, bindings: CapsuleBindings): View
    fun createResultCard(context: Context, owner: SavedStateRegistryOwner, content: () -> ResultCard): View

    data class Glow(
        val state: AgentOverlayState,
        val corners: ScreenCornerRadii,
        val virtualDisplay: VirtualDisplaySnapshot,
    )

    class CapsuleBindings(
        val guiState: StateFlow<GuiControlCoordinator.State>,
        val shownRunId: () -> String?,
        val virtualDisplay: () -> VirtualDisplaySnapshot,
        val previewSource: (String) -> VirtualDisplayPreviewSource?,
        val displaySessions: (String) -> List<VirtualDisplaySnapshot>,
        val pendingTakeoverRunId: () -> String?,
        val fullPreview: () -> Boolean,
        val compactState: () -> CompactState,
        val onToggleExpanded: () -> Unit,
        val onCollapsedSettled: () -> Unit,
        val onPause: (String?) -> Unit,
        val onResumeFullPreview: (Boolean, VirtualDisplaySnapshot) -> Unit,
        val onResumeCapsule: (String?, VirtualDisplaySnapshot) -> Unit,
        val onStop: (String?) -> Unit,
        val onSupplementModeChange: (Boolean) -> Unit,
        val onSupplement: (String?, String) -> Unit,
        val onSelectSession: (String?, String) -> Unit,
        val onTakeOver: (String?, VirtualDisplaySnapshot) -> Unit,
        val onResumeAuto: (String?, VirtualDisplaySnapshot) -> Unit,
        val onPreview: (Boolean) -> Unit,
        val onMove: (String?, VirtualDisplaySnapshot) -> Unit,
        val onRetry: (String?, VirtualDisplaySnapshot) -> Unit,
        val onGesture: (VirtualDisplayGestureTarget, Float, Float, Float, Float, Int?, Boolean) -> Unit,
        val onReturnToBackground: (String?, VirtualDisplaySnapshot) -> Unit = { _, _ -> },
        val onCompleteIntervention: (String?, VirtualDisplaySnapshot) -> Unit = { _, _ -> },
        val onDragBy: (Float, Float) -> Unit = { _, _ -> },
        val onDragEnd: () -> Unit = {},
    )

    data class CompactState(val state: AgentOverlayState, val expanded: Boolean, val yielded: Boolean)

    data class ResultCard(
        val state: AgentOverlayState,
        val hasVirtualDisplayApp: Boolean,
        val onClose: () -> Unit,
        val onOpenNexo: () -> Unit,
        val onOpenVirtualApp: () -> Unit,
    )

    companion object {
        @Volatile
        var installed: RuntimeOverlayViewFactory? = null
            private set

        fun install(factory: RuntimeOverlayViewFactory) {
            installed = factory
        }
    }
}
