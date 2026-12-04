package io.github.zhh_lgtm.nexo.application.api

/** 控制台可发送的非文本按键；文本输入由独立通道传递。 */
enum class TerminalKey {
    ENTER, TAB, BACKSPACE, ESCAPE,
    UP, DOWN, LEFT, RIGHT,
    HOME, END, PAGE_UP, PAGE_DOWN, INSERT, DELETE,
    F1, F2, F3, F4, F5, F6, F7, F8, F9, F10, F11, F12,
}

data class TerminalModifiers(
    val ctrl: Boolean = false,
    val alt: Boolean = false,
    val shift: Boolean = false,
) {
    val isEmpty: Boolean get() = !ctrl && !alt && !shift

    companion object {
        val NONE = TerminalModifiers()
    }
}

/**
 * 终端单元格样式的中性表示：颜色为 0xAARRGGBB 的 Long，不依赖 Compose。
 * 块式输出渲染（ui 层）与控制台屏幕缓冲区共用同一份 SGR 解释，避免两套调色板漂移。
 */
data class TerminalCellStyle(
    val fg: Long? = null,
    val bg: Long? = null,
    val bold: Boolean = false,
    val dim: Boolean = false,
    val italic: Boolean = false,
    val underline: Boolean = false,
    /** 反显：前景与背景互换，TUI 用它标记列表选中项与光标所在条目。 */
    val inverse: Boolean = false,
    val strikethrough: Boolean = false,
) {
    val isPlain: Boolean
        get() = fg == null && bg == null && !bold && !dim && !italic && !underline && !inverse && !strikethrough

    companion object {
        val PLAIN = TerminalCellStyle()
    }
}

data class TerminalCell(
    val text: String = " ",
    val style: TerminalCellStyle = TerminalCellStyle.PLAIN,
    /** A wide glyph occupies the preceding cell and this continuation cell. */
    val continuation: Boolean = false,
)

/** Published row snapshot. The producer must never mutate [cells] after publication. */
class TerminalRenderLine(val id: Long, val version: Long, val cells: List<TerminalCell>) {
    override fun equals(other: Any?): Boolean =
        other is TerminalRenderLine && other.id == id && other.version == version

    override fun hashCode(): Int = 31 * id.hashCode() + version.hashCode()
}

/** A published frame. Session identity is kept separate from buffer-local row IDs. */
data class TerminalFrame(
    val lines: List<TerminalRenderLine> = emptyList(),
    val screenRows: Int = 0,
    val cursorRow: Int = 0,
    val cursorCol: Int = 0,
    val cursorVisible: Boolean = true,
    val sessionId: String? = null,
)
