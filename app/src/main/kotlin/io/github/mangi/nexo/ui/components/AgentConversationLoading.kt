package io.github.mangi.nexo.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.mangi.nexo.R
import io.github.mangi.nexo.ui.app.LocalNexoDesignTokens
import io.github.zhh_lgtm.nexo.ui.chat.ConversationHistoryLoadState
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import io.github.mangi.nexo.ui.components.NexoTextButton as TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun AgentConversationLoadState(
    isLoading: Boolean,
    failed: Boolean,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tokens = LocalNexoDesignTokens.current
    Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            modifier = Modifier.padding(tokens.stateContentPadding),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(tokens.cardContentPadding),
        ) {
            if (isLoading || !failed) {
                CircularProgressIndicator()
                Text(
                    text = stringResource(R.string.conversation_loading),
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            } else {
                NexoStateMessage(title = stringResource(R.string.conversation_load_failed), centered = true) {
                    TextButton(text = stringResource(R.string.action_retry), onClick = onRetry,
                        modifier = Modifier.defaultMinSize(minHeight = tokens.minimumTouchTarget))
                }
            }
        }
    }
}

@Composable
internal fun AgentHistoryLoadStatus(
    state: ConversationHistoryLoadState,
    enabled: Boolean,
    onRetry: () -> Unit,
) {
    val tokens = LocalNexoDesignTokens.current
    Box(
        modifier = Modifier.fillMaxWidth().height(tokens.minimumTouchTarget),
        contentAlignment = Alignment.Center,
    ) {
        when (state) {
            ConversationHistoryLoadState.Loading -> CircularProgressIndicator(size = 20.dp)
            ConversationHistoryLoadState.Failed -> TextButton(
                text = stringResource(R.string.conversation_retry_earlier_messages),
                enabled = enabled,
                onClick = onRetry,
            )
            ConversationHistoryLoadState.Idle -> Unit
        }
    }
}
