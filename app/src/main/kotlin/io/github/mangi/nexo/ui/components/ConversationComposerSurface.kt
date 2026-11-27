package io.github.mangi.nexo.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import io.github.mangi.nexo.data.model.AppearancePerformanceMode
import io.github.mangi.nexo.ui.app.LocalAppearanceSettings
import io.github.mangi.nexo.ui.app.LocalNexoDesignTokens
import io.github.mangi.nexo.ui.screens.plugin2.LocalPlugin2UiStyle
import io.github.mangi.nexo.ui.screens.plugin2.parsePlugin2Color
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 主会话与会议室共用的焦点输入底座：
 * 玻璃皮肤下启用真实背景采样与物理曲面折射，经典皮肤下采用微雕瓷面，
 * 投影、圆角曲率与透度均响应全局主题精调参数。
 */
@Composable
internal fun ConversationComposerSurface(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val tokens = LocalNexoDesignTokens.current
    val p2Style = LocalPlugin2UiStyle.current
    val appearance = LocalAppearanceSettings.current.normalized()
    val glass = tokens.skin.isGlass
    val dark = MiuixTheme.colorScheme.surface.luminance() < 0.42f
    val baseRadius = p2Style?.chatInputRadius?.dp ?: 26.dp
    val scaledRadius = baseRadius.scaledNexoCorner(tokens.cornerRadiusScale)
    val containerShape = remember(scaledRadius) { smoothShape(scaledRadius) }
    val showShadow = (p2Style?.chatInputShadow != null) ||
        (tokens.surfaceShadowEnabled && appearance.performanceMode != AppearancePerformanceMode.ULTRA_SMOOTH)
    val customSurfaceBg = parsePlugin2Color(
        p2Style?.chatInputColor,
        MiuixTheme.colorScheme.primary,
        MiuixTheme.colorScheme.surface,
        MiuixTheme.colorScheme.onSurface,
    )
    val minHeightDp = p2Style?.chatInputMinHeight?.dp ?: 0.dp
    Box(
        modifier
            .fillMaxWidth()
            .then(if (minHeightDp > 0.dp) Modifier.defaultMinSize(minHeight = minHeightDp) else Modifier)
            .then(
                if (showShadow) {
                    Modifier.shadow(
                        elevation = p2Style?.chatInputShadow?.dp ?: if (glass) 3.5.dp else 2.5.dp,
                        shape = containerShape,
                        clip = false,
                        ambientColor = Color.Black.copy(alpha = if (dark) 0.24f else 0.036f),
                        spotColor = Color.Black.copy(alpha = if (dark) 0.30f else 0.050f),
                    )
                } else {
                    Modifier
                },
            )
            .clip(containerShape),
    ) {
        if (customSurfaceBg != null) {
            Box(Modifier.matchParentSize().background(customSurfaceBg, containerShape))
        } else if (glass) {
            NexoGlassBackdrop(
                modifier = Modifier.matchParentSize(),
                cornerRadius = baseRadius,
                refract = true,
            )
        } else {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .nexoGlassSurface(
                        cornerRadius = baseRadius,
                        elevated = true,
                        shadowElevation = 0.dp,
                    ),
            )
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(containerShape)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            content = content,
        )
    }
}
