package io.github.zhh_lgtm.nexo.kernel.api

/**
 * Controlled subprocess execution request targeting Nexo's primary Ubuntu 24.04 LTS runtime.
 *
 * Used by both built-in host utilities and Stage 5B dual-engine plugin backends (Python/Node)
 * without coupling callers to Chroot/PRoot shell construction details.
 */
data class UbuntuSubprocessRequest(
    val command: List<String>,
    val workDir: String = DEFAULT_WORK_DIR,
    val env: Map<String, String> = emptyMap(),
    val timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    val maxOutputBytes: Int = DEFAULT_MAX_OUTPUT_BYTES,
    val requireRootless: Boolean = false,
    val extraReadOnlyMounts: Map<String, String> = emptyMap(),
    val extraWritableMounts: Map<String, String> = emptyMap(),
    val isolateFromHostStorage: Boolean = false,
    val restrictDirectNetwork: Boolean = false,
) {
    init {
        require(command.isNotEmpty()) { "UbuntuSubprocessRequest command must not be empty" }
        require(command.first().isNotBlank()) { "UbuntuSubprocessRequest executable must not be blank" }
        require(command.none { it.contains('\u0000') }) { "UbuntuSubprocessRequest command must not contain NUL bytes" }
        require(workDir.startsWith("/") && !workDir.contains('\u0000')) {
            "UbuntuSubprocessRequest workDir must be an absolute POSIX path: $workDir"
        }
        require(!hasTraversalSegment(workDir)) {
            "UbuntuSubprocessRequest workDir must not contain '..' segments: $workDir"
        }
        require(timeoutMs in MIN_TIMEOUT_MS..MAX_TIMEOUT_MS) {
            "UbuntuSubprocessRequest timeoutMs must be in $MIN_TIMEOUT_MS..$MAX_TIMEOUT_MS: $timeoutMs"
        }
        require(maxOutputBytes in MIN_OUTPUT_BYTES..MAX_OUTPUT_BYTES) {
            "UbuntuSubprocessRequest maxOutputBytes must be in $MIN_OUTPUT_BYTES..$MAX_OUTPUT_BYTES: $maxOutputBytes"
        }
        env.forEach { (key, value) ->
            require(key.matches(ENV_KEY_PATTERN)) {
                "UbuntuSubprocessRequest invalid env key: $key"
            }
            require(!value.contains('\u0000')) {
                "UbuntuSubprocessRequest env value for $key must not contain NUL bytes"
            }
        }
        extraReadOnlyMounts.forEach { (hostPath, guestPath) ->
            require(hostPath.isNotBlank() && !hostPath.contains('\u0000')) {
                "UbuntuSubprocessRequest host mount path must be non-blank without NUL bytes"
            }
            require(guestPath.startsWith("/") && !guestPath.contains('\u0000') && !hasTraversalSegment(guestPath)) {
                "UbuntuSubprocessRequest guest mount path must be a normalized absolute POSIX path: $guestPath"
            }
        }
        extraWritableMounts.forEach { (hostPath, guestPath) ->
            require(hostPath.isNotBlank() && !hostPath.contains('\u0000')) {
                "UbuntuSubprocessRequest writable host mount path must be non-blank without NUL bytes"
            }
            require(guestPath.startsWith("/") && !guestPath.contains('\u0000') && !hasTraversalSegment(guestPath)) {
                "UbuntuSubprocessRequest writable guest mount path must be a normalized absolute POSIX path: $guestPath"
            }
        }
    }

    companion object {
        const val DEFAULT_WORK_DIR: String = "/workspace"
        const val DEFAULT_TIMEOUT_MS: Long = 30_000L
        const val MIN_TIMEOUT_MS: Long = 500L
        const val MAX_TIMEOUT_MS: Long = 600_000L
        const val DEFAULT_MAX_OUTPUT_BYTES: Int = 256 * 1024
        const val MIN_OUTPUT_BYTES: Int = 1024
        const val MAX_OUTPUT_BYTES: Int = 8 * 1024 * 1024

        private val ENV_KEY_PATTERN: Regex = Regex("^[A-Za-z_][A-Za-z0-9_]*$")

        private fun hasTraversalSegment(path: String): Boolean =
            path.split('/').any { it == ".." }
    }
}

/**
 * Bounded output returned by [UbuntuSubprocessRunner.run].
 */
data class UbuntuSubprocessResult(
    val exitCode: Int,
    val stdout: String = "",
    val stderr: String = "",
    val timedOut: Boolean = false,
    val truncated: Boolean = false,
    val durationMs: Long = 0L,
) {
    init {
        require(durationMs >= 0L) { "UbuntuSubprocessResult durationMs must be non-negative" }
    }

    val ok: Boolean
        get() = exitCode == 0 && !timedOut
}

/**
 * Pure-Kotlin seam for executing bounded subprocesses inside Nexo's Ubuntu runtime.
 */
interface UbuntuSubprocessRunner {
    fun isAvailable(requireRootless: Boolean = false): Boolean

    suspend fun run(request: UbuntuSubprocessRequest): UbuntuSubprocessResult
}
