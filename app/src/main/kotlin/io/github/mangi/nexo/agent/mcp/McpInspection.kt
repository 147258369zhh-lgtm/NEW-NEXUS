package io.github.mangi.nexo.agent.mcp

import io.github.mangi.nexo.data.model.McpServerSetting
import io.github.mangi.nexo.data.model.McpCredential
import io.github.mangi.nexo.data.model.McpAuthorizationType
import io.github.mangi.nexo.data.repository.McpConnectionSnapshot
import io.github.mangi.nexo.data.repository.McpServerRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal suspend fun <T> inspectMcp(
    connection: McpConnectionSnapshot,
    timeoutMillis: Long = 60_000L,
    operation: (McpClient) -> T,
): T = inspectMcpWithCredential(connection.server, connection.token, timeoutMillis, connection.credential, operation)

/** Cancels HTTP/SSE on page disposal or the overall deadline, even with keepalive traffic. */
internal suspend fun <T> inspectMcp(
    server: McpServerSetting,
    bearerToken: String?,
    timeoutMillis: Long = 60_000L,
    operation: (McpClient) -> T,
): T {
    // Keep existing catalog callers working until they move to the snapshot overload.
    if (McpAuthorizationType.requiresProtectedEndpoint(server.authorizationType) ||
        server.authorizationType == McpAuthorizationType.STDIO_ENV) {
        val connection = requireNotNull(McpServerRepository.connectionSnapshot(server.id)) { "MCP 服务器不存在" }
        require(connection.server.sameConnectionAs(server)) { "MCP 连接已变化，请刷新目录" }
        return inspectMcp(connection, timeoutMillis, operation)
    }
    return inspectMcpWithCredential(server, bearerToken, timeoutMillis, null, operation)
}

private suspend fun <T> inspectMcpWithCredential(
    server: McpServerSetting,
    bearerToken: String?,
    timeoutMillis: Long,
    credential: McpCredential?,
    operation: (McpClient) -> T,
): T = withTimeout(timeoutMillis) {
    if (McpAuthorizationType.requiresProtectedEndpoint(server.authorizationType)) validateMcpProtectedEndpoint(server)
    if (server.launchCommand.isNotBlank()) {
        McpProcessManager.ensureReady(McpServerRepository.appContext(), server)
    }
    suspendCancellableCoroutine { continuation ->
        val client = try {
            McpClientFactory.create(server, bearerToken, credential = credential)
        } catch (failure: Exception) {
            continuation.resumeWithException(failure)
            return@suspendCancellableCoroutine
        }
        continuation.invokeOnCancellation { client.close() }
        CoroutineScope(continuation.context).launch(Dispatchers.IO) {
            try {
                val result = client.use(operation)
                continuation.resume(result)
            } catch (failure: Exception) {
                if (continuation.isActive) continuation.resumeWithException(failure)
            }
        }
    }
}
