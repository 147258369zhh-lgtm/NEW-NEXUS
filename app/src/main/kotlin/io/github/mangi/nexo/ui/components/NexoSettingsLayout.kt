package io.github.mangi.nexo.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Settings category navigation stays above the page's scrolling content. */
@Composable
internal fun NexoSettingsTabs(
    tabs: List<String>,
    selectedTab: Int,
    onTabSelected: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    NexoFluidSegmentedTabs(
        tabs = tabs,
        selectedTabIndex = selectedTab,
        onTabSelected = onTabSelected,
        modifier = modifier.padding(horizontal = 16.dp, vertical = 6.dp),
    )
}

@Composable
internal fun NexoSettingsGroup(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    NexoSettingsSurface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(bottom = 10.dp),
        content = content,
    )
}

@Composable
internal fun NexoSettingsSurface(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .nexoGlassSurface(cornerRadius = 18.dp, shadowElevation = 4.dp),
    ) {
        if (LocalNexoSettingsVisuals.current) {
            NexoSettingsCardContent(content)
        } else {
            content()
        }
    }
}

@Composable
internal fun NexoSettingsSectionTitle(title: String) {
    if (LocalNexoSettingsVisuals.current) NexoSettingsSmallTitle(title)
    else NexoSettingsSmallTitle(title, modifier = Modifier.padding(horizontal = 4.dp))
}
