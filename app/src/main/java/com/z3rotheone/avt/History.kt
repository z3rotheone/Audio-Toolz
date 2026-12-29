package com.z3rotheone.avt

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Undo and redo for something that is replaced whole on every change. */
class History<T>(first: T) {
    var now by mutableStateOf(first)
        private set
    var canUndo by mutableStateOf(false)
        private set
    var canRedo by mutableStateOf(false)
        private set

    private val past = ArrayDeque<T>()
    private val future = ArrayDeque<T>()
    private var lastKey: String? = null

    /**
     * Makes a change, and says whether it changed anything. Changes with the same [key] in a
     * row, like one drag of a slider, undo as a single step.
     */
    fun edit(key: String?, change: (T) -> T): Boolean {
        val after = change(now)
        if (after == now) return false
        if (key == null || key != lastKey) {
            past.addLast(now)
            if (past.size > MOST) past.removeFirst()
        }
        lastKey = key
        future.clear()
        now = after
        look()
        return true
    }

    fun undo(): Boolean {
        val p = past.removeLastOrNull() ?: return false
        future.addLast(now)
        lastKey = null
        now = p
        look()
        return true
    }

    fun redo(): Boolean {
        val p = future.removeLastOrNull() ?: return false
        past.addLast(now)
        lastKey = null
        now = p
        look()
        return true
    }

    /** Forgets the last step if it ended up changing nothing. */
    fun settle() {
        if (past.lastOrNull() == now) past.removeLast()
        lastKey = null
        look()
    }

    /** Makes what is here now the starting point. */
    fun startHere() {
        past.clear()
        future.clear()
        lastKey = null
        look()
    }

    private fun look() {
        canUndo = past.isNotEmpty()
        canRedo = future.isNotEmpty()
    }

    private companion object {
        const val MOST = 100
    }
}
