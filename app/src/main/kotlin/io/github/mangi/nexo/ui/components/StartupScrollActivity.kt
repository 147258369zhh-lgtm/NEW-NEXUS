package io.github.mangi.nexo.ui.components

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import io.github.mangi.nexo.core.StartupFirstFrame

/** Cover the fling after a finger is lifted without adding a per-frame recomposition or listener. */
@Composable
internal fun ObserveStartupScrollActivity(list: LazyListState) {
    LaunchedEffect(list) {
        val owner = Any()
        try {
            snapshotFlow { list.isScrollInProgress }.collect { StartupFirstFrame.hold(owner, it) }
        } finally { StartupFirstFrame.hold(owner, false) }
    }
}
