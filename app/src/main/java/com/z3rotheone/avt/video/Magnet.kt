package com.z3rotheone.avt.video

import kotlin.math.abs

/**
 * Snaps something that is being dragged onto the [spots] it passes close to, and holds it there
 * until it is pulled away. Everything is in seconds of the finished video, and [reach] is how
 * close counts as close.
 *
 * A spot the drag [start]s on doesn't hold on to it. Otherwise it would be impossible to move
 * just a little from there. It wakes up once it has been left well behind.
 */
class Magnet(start: Double, private val spots: List<Double>, private val reach: Double) {
    private val asleep = spots.filterTo(HashSet()) { abs(it - start) <= reach }

    /** The spot it is being held on, if any. */
    var held: Double? = null
        private set

    /** True right after the [pull] that caught a spot, for a small buzz. */
    var caught = false
        private set

    /** Where to put the thing when the finger has it at [at]. */
    fun pull(at: Double): Double {
        asleep.removeAll { abs(it - at) > reach * WAKE }
        val before = held
        held = before?.takeIf { abs(it - at) <= reach * LET_GO }
            ?: spots.filter { it !in asleep && abs(it - at) <= reach }.minByOrNull { abs(it - at) }
        caught = held != null && held != before
        return held ?: at
    }

    companion object {
        /** It lets go a little further out than it catches, so a shaky finger doesn't rattle it. */
        const val LET_GO = 1.3
        const val WAKE = 1.6

        /**
         * Where a swipe that would glide from [start] to [end] should stop instead: on a spot near
         * its end, unless that is more or less where it set off from.
         */
        fun land(start: Double, end: Double, spots: List<Double>, near: Double): Double? = spots
            .filter { abs(it - end) <= near && (it - start) * (end - start) > 0 && abs(it - start) > near / 2 }
            .minByOrNull { abs(it - end) }
    }
}
