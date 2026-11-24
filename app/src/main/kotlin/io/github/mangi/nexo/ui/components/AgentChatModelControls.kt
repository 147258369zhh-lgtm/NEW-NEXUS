package io.github.mangi.nexo.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.mangi.nexo.R
import io.github.mangi.nexo.ui.model.AgentContextUsageUi
import io.github.mangi.nexo.ui.model.formatContextUsage
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun AgentContextUsageButton(
    usage: AgentContextUsageUi,
    popupAnchorTopPx: Int,
    popupMaxHeight: Dp,
    isCompacting: Boolean = false,
    onCompact: () -> Unit = {},
    onConfigure: () -> Unit = {},
    canCompact: Boolean = false,
    modifier: Modifier = Modifier,
) {
    var showPopup by remember { mutableStateOf(false) }
    val colors = MiuixTheme.colorScheme
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val locale = LocalConfiguration.current.locales[0]
    val noUsage = stringResource(R.string.context_no_previous_usage)
    val noLimit = stringResource(R.string.context_no_model_limit)
    val summary = remember(usage, locale, noUsage, noLimit) {
        formatContextUsage(usage, noUsage, noLimit, locale)
    }
    Box(modifier.padding(horizontal = 2.dp)) {
        Box(
            modifier = Modifier.size(36.dp)
                .nexoPressScale(interaction, enabled = true, pressedScale = 0.91f, label = "context-usage")
                .nexoEmbeddedIconSurface(18.dp, selected = showPopup, pressed = pressed)
                .combinedClickable(
                    interactionSource = interaction,
                    indication = null,
                    role = Role.Button,
                    onClick = { showPopup = true },
                    onLongClick = onConfigure,
                ),
            contentAlignment = Alignment.Center,
        ) {
            NexoSculptedIcon(
                icon = ConversationActionIcons.CompactContext,
                contentDescription = stringResource(R.string.context_usage_description, summary.replace('\n', ' ')),
                size = ChatInputActionIconSize,
                tint = if (showPopup || isCompacting) colors.primary else colors.onSurface,
            )
        }
        ComposerPopup(
            show = showPopup,
            anchorTopPx = popupAnchorTopPx,
            maxHeight = popupMaxHeight,
            onDismiss = { showPopup = false },
        ) {
            Column(
                modifier = Modifier.width(ChatInputPopupWidth).verticalScroll(rememberScrollState()).padding(7.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    stringResource(R.string.context_compaction),
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 7.dp, vertical = 6.dp),
                    style = MiuixTheme.textStyles.body2,
                )
                Text(
                    text = when {
                        usage.contextWindow == null -> summary
                        usage.contextTokens == null -> stringResource(R.string.context_usage_after_response)
                        else -> stringResource(R.string.context_usage_previous_response, summary)
                    },
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
                    style = MiuixTheme.textStyles.footnote2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
                if (canCompact && !isCompacting) {
                    AttachmentPopupOption(
                        title = stringResource(R.string.context_compact_action),
                        icon = ConversationActionIcons.CompactContext,
                        accent = MiuixTheme.colorScheme.primary,
                    ) {
                        showPopup = false
                        onCompact()
                    }
                }
            }
        }
    }
}
