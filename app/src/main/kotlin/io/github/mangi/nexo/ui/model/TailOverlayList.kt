package io.github.mangi.nexo.ui.model

/** A read-only prefix shared between successive updates to the same tail. Never chain overlays. */
internal open class TailOverlayList<E>(val prefix: List<E>, val tail: E) : AbstractList<E>(), RandomAccess {
    override val size: Int get() = prefix.size + 1
    override fun get(index: Int): E = if (index == prefix.size) tail else prefix[index]

    override fun hashCode(): Int = super.hashCode()

    override fun equals(other: Any?): Boolean = when {
        this === other -> true
        other is TailOverlayList<*> && prefix === other.prefix -> tail == other.tail
        else -> super.equals(other)
    }
}
