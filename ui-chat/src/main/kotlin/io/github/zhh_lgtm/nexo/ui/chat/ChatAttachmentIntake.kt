package io.github.zhh_lgtm.nexo.ui.chat

/** Confined to the chat UI dispatcher. A draft may acquire a persistent ID without changing owners. */
class ChatAttachmentIntake {
    class Owner internal constructor()
    private var current = Owner()

    fun capture(): Owner = current
    fun invalidate() { current = Owner() }
    fun isCurrent(owner: Owner): Boolean = owner === current

    enum class Notice { NONE, SINGLE_FAILURE, PARTIAL_FAILURE, ALREADY_ADDED }
    enum class Source { PICKER, SHARE }
    data class Additions<T>(val files: List<T>, val addedCount: Int, val notice: Notice)

    /** Picker errors count resolved paths, while a share's errors count items actually added. */
    fun <T> additions(source: Source, existingPaths: Set<String>, resolved: List<T>, imageCount: Int,
        failureCount: Int, path: (T) -> String): Additions<T> {
        val seen = existingPaths.toMutableSet()
        val files = resolved.filter { seen.add(path(it)) }
        val count = imageCount + files.size
        val noSuccess = if (source == Source.PICKER) resolved.isEmpty() else count == 0
        val notice = when {
            failureCount == 1 && noSuccess -> Notice.SINGLE_FAILURE
            failureCount > 0 -> Notice.PARTIAL_FAILURE
            count == 0 && (source == Source.PICKER || resolved.isNotEmpty()) -> Notice.ALREADY_ADDED
            else -> Notice.NONE
        }
        return Additions(files, count, notice)
    }
}
