package io.github.mangi.nexo.agent.tool

import android.content.Context
import io.github.mangi.nexo.agent.browser.BrowserLocalPreviewFile
import io.github.mangi.nexo.agent.browser.BrowserLocalPreviewPolicy
import io.github.mangi.nexo.agent.browser.BrowserLocalPreviewResolver
import io.github.mangi.nexo.agent.browser.BrowserToolResult
import io.github.mangi.nexo.agent.model.AgentModelClient
import io.github.mangi.nexo.agent.plugin2.Plugin2PageAssetServer
import org.json.JSONObject
import java.io.File
import java.nio.file.Files

internal object WorkspaceLocalPreviewResolver {
    private const val MAX_PREVIEW_BYTES = 8 * 1024 * 1024L

    fun resolve(
        requestedPath: String,
        androidWorkspaceRoot: File,
        linuxWorkspacePath: String,
        linuxHostWorkspacePath: String,
        projectHostPath: String?,
    ): BrowserLocalPreviewFile? {
        val raw = requestedPath.trim()
        if (raw.isEmpty() || BrowserLocalPreviewPolicy.splitBaseAndEntry(raw) == null) return null
        val allowedRoots = buildList {
            add(androidWorkspaceRoot.canonicalFile)
            linuxHostWorkspacePath.takeIf(String::isNotBlank)?.let { add(File(it).canonicalFile) }
            projectHostPath?.takeIf(String::isNotBlank)?.let { add(File(it).canonicalFile) }
        }.distinct()

        val candidates = buildList {
            val cleanLinuxRoot = linuxWorkspacePath.trimEnd('/')
            if (cleanLinuxRoot.isNotEmpty() && linuxHostWorkspacePath.isNotBlank()) {
                when {
                    raw == cleanLinuxRoot -> add(File(linuxHostWorkspacePath))
                    raw.startsWith("$cleanLinuxRoot/") -> add(
                        File(linuxHostWorkspacePath, raw.removePrefix("$cleanLinuxRoot/")),
                    )
                }
            }
            val direct = File(raw)
            if (direct.isAbsolute) {
                add(direct)
            } else {
                add(File(androidWorkspaceRoot, raw))
                projectHostPath?.takeIf(String::isNotBlank)?.let { add(File(it, raw)) }
                linuxHostWorkspacePath.takeIf(String::isNotBlank)?.let { add(File(it, raw)) }
            }
        }

        for (candidate in candidates) {
            val canonical = runCatching { candidate.canonicalFile }.getOrNull() ?: continue
            val inAllowedRoot = allowedRoots.any { root ->
                canonical != root && canonical.toPath().startsWith(root.toPath())
            }
            if (!inAllowedRoot) continue
            if (!canonical.isFile || Files.isSymbolicLink(canonical.toPath())) continue
            val length = canonical.length()
            if (length <= 0L || length > MAX_PREVIEW_BYTES) continue
            val bytes = runCatching { canonical.readBytes() }.getOrNull() ?: continue
            return BrowserLocalPreviewFile(
                mimeType = Plugin2PageAssetServer.mimeTypeForName(canonical.name),
                bytes = bytes,
            )
        }
        return null
    }
}

/** Executes the browser session and adapts its content/images to the model tool result. */
internal class AgentBrowserToolHandler(
    private val context: Context,
    private val enabled: () -> Boolean,
    private val executeBrowser: (Context, JSONObject, String, String, () -> Unit, BrowserLocalPreviewResolver?) -> BrowserToolResult,
    private val runId: String,
    private val checkCancellation: () -> Unit,
    private val localPreviewResolver: BrowserLocalPreviewResolver? = null,
) {
    constructor(
        context: Context,
        enabled: () -> Boolean,
        executeBrowser: (Context, JSONObject, String, String, () -> Unit) -> BrowserToolResult,
        runId: String,
        checkCancellation: () -> Unit,
    ) : this(
        context = context,
        enabled = enabled,
        executeBrowser = { ctx, args, rId, tcId, cancel, _ -> executeBrowser(ctx, args, rId, tcId, cancel) },
        runId = runId,
        checkCancellation = checkCancellation,
        localPreviewResolver = null,
    )
    fun execute(args: JSONObject, toolCallId: String): AgentModelClient.ToolResult {
        if (!enabled()) {
            return AgentModelClient.ToolResult(
                JSONObject().put("ok", false).put("code", "BROWSER_TOOLS_DISABLED")
                    .put("message", "请先启用网页浏览工具").toString(),
            )
        }
        val result = executeBrowser(context, args, runId, toolCallId, checkCancellation, localPreviewResolver)
        return AgentModelClient.ToolResult(
            content = result.content,
            images = result.images.map { image ->
                AgentModelClient.ModelImage(
                    reference = image.dataUrl,
                    mimeType = image.mimeType,
                    bytes = image.bytes,
                    width = image.width,
                    height = image.height,
                    source = "agent_browser",
                    preserveOriginal = true,
                )
            },
        )
    }
}
