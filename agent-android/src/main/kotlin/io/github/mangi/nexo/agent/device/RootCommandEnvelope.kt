package io.github.mangi.nexo.agent.device

import java.util.UUID

/** 在固定命令执行前确认 Root，避免把命令自身的非零退出误判为授权撤销。 */
class RootCommandEnvelope(command: String, token: String = UUID.randomUUID().toString()) {
    private val marker = "NEXO_ROOT_GRANTED_$token\n"
    val markerBytes: Int get() = marker.length
    val script: String = "[ \"\$(id -u)\" = 0 ] || exit 77; " +
        "printf '%s\\n' ${quote(marker.trimEnd())} >&2; " +
        "exec /system/bin/sh -c ${quote(command)}"

    fun inspect(stderr: String): Output {
        val index = stderr.indexOf(marker)
        return if (index < 0) Output(granted = false, stderr = stderr) else {
            Output(granted = true, stderr = stderr.removeRange(index, index + marker.length))
        }
    }

    data class Output(val granted: Boolean, val stderr: String) {
        fun denied(completed: Boolean): Boolean = completed && !granted

        fun confirmsDenial(exitCode: Int): Boolean = !granted && (
            exitCode == 77 || stderr.lineSequence().any { line ->
                val reason = line.trim()
                reason.equals("Permission denied", ignoreCase = true) ||
                    reason.equals("su: Permission denied", ignoreCase = true) ||
                    reason.equals("Root access denied", ignoreCase = true) ||
                    reason.equals("su: Root access denied", ignoreCase = true)
            }
        )
    }

    private fun quote(value: String): String = "'" + value.replace("'", "'\\''") + "'"
}
