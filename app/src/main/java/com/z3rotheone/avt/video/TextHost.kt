package com.z3rotheone.avt.video

/** What the text tool needs. The video editor and the photo editor each provide one. */
interface TextHost {
    val captions: List<Caption>

    /** The words being worked on, if any. */
    val caption: Caption?

    /** Whether these words can be seen right now. */
    fun isShowing(c: Caption): Boolean

    /** Adds an empty text box and picks it, ready for typing. */
    fun addCaption()
    fun selectCaption(id: Long)
    fun changeCaption(key: String?, change: (Caption) -> Caption)
    fun removeCaption()

    /** Typing is over: takes away any box that was left empty. */
    fun dropBlanks()
}

/** A height for new words that isn't on top of the ones already there. */
fun List<Caption>.freeHeight(first: Float): Float {
    val spots = listOf(first, first - 0.14f, first - 0.28f, first + 0.14f, first - 0.42f, first + 0.28f, first - 0.56f)
        .filter { it in 0.08f..0.92f }
    return spots.firstOrNull { y -> none { kotlin.math.abs(it.y - y) < 0.1f && kotlin.math.abs(it.x - 0.5f) < 0.3f } } ?: first
}
