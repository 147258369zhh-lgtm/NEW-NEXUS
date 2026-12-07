package io.github.mangi.nexo.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.mangi.nexo.ui.app.LocalNexoThemeTokens

/** Settings category navigation stays above the page's scrolling content. */
@Composable
internal fun NexoSettingsTabs(
    tabs: List<String>,
    selectedTab: Int,
    onTabSelected: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val spacing = LocalNexoThemeTokens.current.spacing
    NexoFluidSegmentedTabs(
        tabs = tabs,
        selectedTabIndex = selectedTab,
        onTabSelected = onTabSelected,
        modifier = modifier.padding(horizontal = spacing.pageHorizontal, vertical = 6.dp),
    )
}

@Composable
internal fun NexoSettingsGroup(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val spacing = LocalNexoThemeTokens.current.spacing
    NexoSettingsSurface(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = spacing.pageHorizontal)
            .padding(bottom = spacing.groupGap),
        content = content,
    )
}

@Composable
internal fun NexoSettingsSurface(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val themeTokens = LocalNexoThemeTokens.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .nexoSettingsSurfaceFill(cornerRadius = themeTokens.radius.card),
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
