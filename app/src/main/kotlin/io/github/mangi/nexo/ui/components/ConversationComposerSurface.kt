package io.github.mangi.nexo.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import io.github.mangi.nexo.ui.app.LocalNexoDesignTokens
import top.yukonga.miuix.kmp.theme.MiuixTheme

private val ComposerContainerShape = smoothShape(26.dp)

/**
 * 主会话与会议室共用的焦点输入底座：
 * 玻璃皮肤下启用真实背景采样与 iOS 27 物理曲面折射（refract = true），
 * 投影与裁剪均使用同一 [CornerBasedShape] 连续曲率，消除外框内圆重影。
 */
@Composable
internal fun ConversationComposerSurface(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    val tokens = LocalNexoDesignTokens.current
    val glass = tokens.skin.isGlass
    val dark = MiuixTheme.colorScheme.surface.luminance() < 0.42f
    Box(
        modifier
            .fillMaxWidth()
            .shadow(
                elevation = if (glass) 4.dp else 2.dp,
                shape = ComposerContainerShape,
                clip = false,
                ambientColor = Color.Black.copy(alpha = if (dark) 0.28f else 0.045f),
                spotColor = Color.Black.copy(alpha = if (dark) 0.34f else 0.06f),
            )
            .clip(ComposerContainerShape),
    ) {
        if (glass) {
            NexoGlassBackdrop(
                modifier = Modifier.matchParentSize(),
                cornerRadius = 26.dp,
                refract = true,
            )
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(ComposerContainerShape)
                .then(
                    if (glass) {
                        Modifier
                    } else {
                        Modifier
                            .background(MiuixTheme.colorScheme.surface.copy(alpha = 0.94f), ComposerContainerShape)
                            .border(0.5.dp, MiuixTheme.colorScheme.outline.copy(alpha = 0.42f), ComposerContainerShape)
                    },
                )
                .padding(horizontal = 10.dp, vertical = 8.dp),
            content = content,
        )
    }
}
