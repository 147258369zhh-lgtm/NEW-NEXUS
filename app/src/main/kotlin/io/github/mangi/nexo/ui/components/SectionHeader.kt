package io.github.mangi.nexo.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

@Composable
fun SectionHeader(
    text: String,
    modifier: Modifier = Modifier,
) {
    NexoSettingsSmallTitle(
        text = text,
        modifier = modifier,
    )
}
