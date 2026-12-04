package io.github.mangi.nexo.ui.screens.mcp

import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.mangi.nexo.data.model.McpServerSetting
import io.github.mangi.nexo.data.repository.McpServerRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.flow

internal sealed interface McpServersLoadState {
    data object Loading : McpServersLoadState
    data class Loaded(val servers: List<io.github.mangi.nexo.data.model.McpServerSetting>) : McpServersLoadState
    data object Failed : McpServersLoadState
}

internal fun mcpExpiryTimes(
    deadlines: List<Long>,
    clock: () -> Long = System::currentTimeMillis,
    wait: suspend (Long) -> Unit = { delay(it) },
) = flow {
    var now = clock()
    emit(now)
    for (deadline in deadlines.sorted()) {
        if (deadline <= now) continue
        do {
            val remaining = deadline - clock()
            if (remaining > 0) wait(remaining)
            now = clock()
        } while (now < deadline)
        emit(now)
    }
}

@Composable
internal fun rememberMcpExpiryTime(servers: List<McpServerSetting>): Long {
    val deadlines = remember(servers) { servers.mapNotNull { it.toolsExpireAt } }
    val times = remember(deadlines) { mcpExpiryTimes(deadlines) }
    val now by times.collectAsStateWithLifecycle(initialValue = remember(deadlines) { System.currentTimeMillis() })
    return now
}

@Composable
internal fun rememberMcpServersLoadState(refreshKey: Int): McpServersLoadState {
    val state by produceState<McpServersLoadState>(McpServersLoadState.Loading, refreshKey) {
        value = McpServersLoadState.Loading
        try {
            McpServerRepository.serversFlow().collect { servers ->
                value = McpServersLoadState.Loaded(servers)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            value = McpServersLoadState.Failed
        }
    }
    return state
}
