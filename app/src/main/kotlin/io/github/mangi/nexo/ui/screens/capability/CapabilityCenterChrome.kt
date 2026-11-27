package io.github.mangi.nexo.ui.screens.capability

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.mangi.nexo.ui.app.LocalAppearanceSettings
import io.github.mangi.nexo.ui.app.LocalNexoDesignTokens
import io.github.mangi.nexo.ui.components.NexoInteractiveRow
import io.github.mangi.nexo.ui.components.NexoSettingsCard
import io.github.mangi.nexo.ui.components.NexoSettingsTabs
import io.github.mangi.nexo.ui.components.NexoTypography
import io.github.mangi.nexo.ui.components.nexoRippleIndication
import io.github.mangi.nexo.ui.components.rememberNexoInteractionSource
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun CapabilityCenterTabs(tabs: List<String>, selectedTab: Int, onTabSelected: (Int) -> Unit) {
    NexoSettingsTabs(tabs, selectedTab, onTabSelected)
}

@Composable
internal fun CapabilityGroup(content: @Composable () -> Unit) {
    NexoSettingsCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(bottom = 8.dp),
        insideMargin = PaddingValues(0.dp),
    ) {
        content()
    }
}

@Composable
internal fun CapabilityDivider() {
    val dividerScale = LocalAppearanceSettings.current.dividerAlphaScale.coerceIn(0f, 1.8f)
    if (dividerScale <= 0.02f) return
    val glass = LocalNexoDesignTokens.current.skin.isGlass
    val dark = MiuixTheme.colorScheme.background.luminance() < 0.5f
    val baseAlpha = when {
        glass && dark -> 0.08f
        glass -> 0.06f
        dark -> 0.10f
        else -> 0.07f
    }
    val lineColor = (if (dark) Color.White else if (glass) Color(0xFF0F172A) else Color.Black)
        .copy(alpha = (baseAlpha * dividerScale).coerceIn(0f, 0.35f))
    Box(
        Modifier
            .fillMaxWidth()
            .padding(start = 58.dp, end = 16.dp)
            .height(0.5.dp)
            .background(lineColor),
    )
}

@Composable
internal fun CapabilityDisclosure(title: String, summary: String, expanded: Boolean, onClick: () -> Unit) {
    val interaction = rememberNexoInteractionSource()
    val colors = MiuixTheme.colorScheme
    NexoInteractiveRow(
        interactionSource = interaction,
        enabled = true,
        modifier = Modifier.fillMaxWidth()
            .semantics { stateDescription = if (expanded) "已展开" else "已收起" }
            .clickable(
                interactionSource = interaction,
                indication = nexoRippleIndication(),
                role = Role.Button,
                onClickLabel = if (expanded) "收起" else "展开",
                onClick = onClick,
            )
            .heightIn(min = 48.dp)
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MiuixTheme.textStyles.body2.copy(
                    fontSize = NexoTypography.rowTitleSize, lineHeight = NexoTypography.rowTitleLineHeight,
                ),
                fontWeight = FontWeight.Medium,
            )
            Text(summary, style = MiuixTheme.textStyles.footnote1, color = colors.onSurfaceVariantSummary)
        }
        Icon(
            if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = colors.onSurfaceVariantSummary,
        )
    }
}
