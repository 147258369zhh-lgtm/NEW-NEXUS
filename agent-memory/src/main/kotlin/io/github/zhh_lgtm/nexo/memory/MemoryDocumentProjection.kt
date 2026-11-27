package io.github.zhh_lgtm.nexo.memory

/** Read-only outline; never normalizes the edited Markdown or presumes missing sections exist. */
object MemoryDocumentProjection {
    data class Section(val title: String, val layer: MemoryLayer?, val markdown: String)
    private val heading = Regex("""^ {0,3}# +(.+?)(?: +#+)? *$""")
    private val fence = Regex("""^ {0,3}(`{3,}|~{3,})(.*)$""")

    private fun sectionHeading(line: String): String? = heading.matchEntire(line)?.groupValues?.get(1)?.trim()
        ?.takeIf(String::isNotBlank)

    fun project(document: String): List<Section> = buildList {
        var title: String? = null
        val content = StringBuilder()
        var openFence: String? = null
        fun flush() {
            val heading = title ?: "前言"
            if (title != null || content.isNotBlank()) {
                add(Section(heading, MemoryLayer.entries.firstOrNull { it.heading == heading }, content.toString().trimEnd()))
            }
            content.clear()
        }
        document.lineSequence().forEach { line ->
            val marker = fence.matchEntire(line)
            val open = openFence
            if (open != null) {
                if (marker != null && marker.groupValues[1].let { it.first() == open.first() && it.length >= open.length } &&
                    marker.groupValues[2].isBlank()) openFence = null
                content.appendLine(line)
            } else if (marker != null) {
                openFence = marker.groupValues[1]
                content.appendLine(line)
            } else {
                val next = sectionHeading(line)
                if (next == null) content.appendLine(line) else { flush(); title = next }
            }
        }
        flush()
    }
}
