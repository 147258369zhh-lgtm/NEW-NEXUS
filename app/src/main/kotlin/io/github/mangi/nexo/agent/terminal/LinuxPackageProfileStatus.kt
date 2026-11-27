package io.github.mangi.nexo.agent.terminal

import java.io.File

internal data class LinuxPackageCheck(val command: String, val versionCommand: String)
internal data class LinuxPackageProfileStatus(val ready: Boolean, val installedVersion: String?, val checkedAt: Long) {
    companion object {
        fun read(marker: File, revision: Int): LinuxPackageProfileStatus = runCatching {
            val fields = marker.readLines().mapNotNull { line -> line.indexOf('=').takeIf { it > 0 }?.let { line.take(it) to line.substring(it + 1) } }.toMap()
            val ready = fields["schema"] == "2" && fields["profile"] == revision.toString() && fields["ready"] == "true" && !fields["version"].isNullOrBlank()
            LinuxPackageProfileStatus(ready, fields["version"], fields["checkedAt"]?.toLongOrNull() ?: 0)
        }.getOrDefault(LinuxPackageProfileStatus(false, null, 0))
        fun fromProbe(exitCode: Int, output: String): LinuxPackageProfileStatus {
            val version = output.lineSequence().filter { it.startsWith("NEXO_VERSION=") || it.startsWith("NEXA_VERSION=") }.map { it.removePrefix("NEXO_VERSION=").removePrefix("NEXA_VERSION=") }.joinToString("; ").takeIf(String::isNotBlank)
            return LinuxPackageProfileStatus(exitCode == 0 && version != null, version, System.currentTimeMillis())
        }
    }
}

internal fun linuxProfileChecks(profile: LinuxPackageProfile, distribution: LinuxDistribution): List<LinuxPackageCheck> {
    val declared = profile.spec(distribution).checks
    if (declared.isNotEmpty()) return declared
    return when (profile.id) {
        "python" -> listOf(LinuxPackageCheck("uv", "uv --version"), LinuxPackageCheck("python3", "python3 --version"))
        "node" -> listOf(LinuxPackageCheck("node", "node --version"), LinuxPackageCheck("npm", "npm --version"))
        "ssh" -> listOf(LinuxPackageCheck("ssh", "ssh -V"), LinuxPackageCheck("sshd", "sshd -V"))
        "kimi" -> listOf(LinuxPackageCheck("kimi", "kimi --version"), LinuxPackageCheck("kimi", "kimi web --help"))
        else -> emptyList()
    }
}

/** Skip warnings before a dotted version; commands without versions retain their first nonblank evidence. */
internal fun linuxProfileVersionEvidenceScript(): String =
    "awk 'first == \"\" && /[^[:space:]]/ { first = ${'$'}0 } " +
        "/[0-9]+[.][0-9]+/ { print; found = 1; exit } " +
        "END { if (!found && first != \"\") print first }'"

/** Each required command and its version/import probe must succeed before writing a marker. */
internal fun linuxProfileProbeScript(
    profile: LinuxPackageProfile,
    distribution: LinuxDistribution,
    writeMarker: Boolean = false,
    markerPath: String = "/${profile.markerName}",
): String = buildString {
    append("set -e\nexport LC_ALL=C\n")
    val checks = linuxProfileChecks(profile, distribution)
    if (checks.isEmpty()) { append("exit 64\n"); return@buildString }
    append("nexo_versions=\n")
    checks.forEachIndexed { index, check ->
        append("command -v ").append(shellQuote(check.command)).append(" >/dev/null || { printf 'NEXO_ERROR=Missing command: %s\\n' ").append(shellQuote(check.command)).append("; exit 72; }\n")
        append("nexo_version=$( ").append(check.versionCommand).append(" 2>&1 ) || { printf 'NEXO_ERROR=Probe failed: %s\\n%s\\n' ").append(shellQuote(check.command)).append(" \"${'$'}nexo_version\"; exit 73; }\n")
        append("[ -n \"${'$'}nexo_version\" ] || exit 73\n")
        append("nexo_version=$(printf '%s\\n' \"${'$'}nexo_version\" | ").append(linuxProfileVersionEvidenceScript()).append(" | tr '\\r\\n' '  ' | cut -c1-240)\n")
        append("[ -n \"${'$'}nexo_version\" ] || exit 73\n")
        append("printf 'NEXO_VERSION=%s: %s\\n' ").append(shellQuote(check.command)).append(" \"${'$'}nexo_version\"\n")
        if (index > 0) append("nexo_versions=\"${'$'}nexo_versions; \"\n")
        append("nexo_versions=\"${'$'}{nexo_versions}").append(check.command).append(": ${'$'}nexo_version\"\n")
    }
    if (writeMarker) {
        append("nexo_marker_tmp=$(mktemp /tmp/nexo-profile.XXXXXX)\n")
        append("trap 'rm -f \"${'$'}nexo_marker_tmp\"' EXIT\n")
        append("printf 'schema=2\\nprofile=${profile.revision}\\nready=true\\ncheckedAt=%s000\\nversion=%s\\n' \"$(date +%s)\" \"${'$'}nexo_versions\" > \"${'$'}nexo_marker_tmp\"\n")
        append("chmod 0644 \"${'$'}nexo_marker_tmp\"\nmv \"${'$'}nexo_marker_tmp\" ").append(shellQuote(markerPath)).append('\n')
    }
}

/** A version command alone does not establish that formats, Chinese macros and fonts work. */
internal fun linuxTexSmokeProbe(): String = """
    (
      nexo_tex_dir=${'$'}(mktemp -d /tmp/nexo-tex.XXXXXX) || exit 74
      trap 'rm -rf "${'$'}nexo_tex_dir"' EXIT
      printf '%s\n' '\documentclass{article}' '\usepackage{fontspec}' '\usepackage{xeCJK}' '\setCJKmainfont{Noto Sans CJK SC}' '\begin{document}Nexo 中文\end{document}' > "${'$'}nexo_tex_dir/probe.tex"
      if xelatex -no-shell-escape -interaction=nonstopmode -halt-on-error -output-directory "${'$'}nexo_tex_dir" "${'$'}nexo_tex_dir/probe.tex" > "${'$'}nexo_tex_dir/output.log" 2>&1; then
        [ -s "${'$'}nexo_tex_dir/probe.pdf" ] || exit 75
        printf 'Chinese XeLaTeX PDF verified\n'
      else
        tail -n 16 "${'$'}nexo_tex_dir/output.log"
        exit 75
      fi
    )
""".trimIndent()
