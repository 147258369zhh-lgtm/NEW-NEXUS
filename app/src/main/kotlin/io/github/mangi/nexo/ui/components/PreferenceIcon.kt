package io.github.mangi.nexo.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector

@Composable
internal fun PreferenceIcon(
    icon: ImageVector,
    tone: NexoIconTone = NexoIconTone.MODEL,
    modifier: Modifier = Modifier,
) {
    NexoIconTile(icon = icon, modifier = modifier, tone = tone)
}
