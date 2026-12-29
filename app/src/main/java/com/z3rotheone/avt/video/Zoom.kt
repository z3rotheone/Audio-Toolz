package com.z3rotheone.avt.video

import kotlin.math.floor
import kotlin.math.log2
import kotlin.math.pow

/** How much of the video the timeline shows. A scale is dp of screen for one second of video. */
object Zoom {
    /** Close enough to land on a single frame of a 60 FPS video. */
    const val MOST = 900f

    /** Where to start: a short video fills the screen, a long one is a few swipes from end to end. */
    fun start(seconds: Double, screen: Float): Float =
        (screen / seconds.coerceAtLeast(0.1)).toFloat().coerceIn(16f, 90f)

    /** As far out as it goes: the whole video in about half the screen. */
    fun least(seconds: Double, screen: Float): Float =
        (screen * 0.55 / seconds.coerceAtLeast(0.1)).toFloat().coerceAtMost(16f)

    private val STEPS = doubleArrayOf(0.1, 0.2, 0.5, 1.0, 2.0, 5.0, 10.0, 15.0, 30.0, 60.0, 120.0, 300.0, 600.0)

    /** Seconds between numbers on the ruler, so that they never run into each other. */
    fun step(scale: Float): Double = STEPS.firstOrNull { it * scale >= 64 } ?: STEPS.last()

    /**
     * Pictures in the strip are kept at steps that halve: 64 s, 32 s, down to 1/32 s. This picks
     * the coarsest one that still gives each picture [apart] seconds from the next its own frame.
     */
    fun level(apart: Double): Int = floor(log2(apart.coerceAtLeast(1e-4))).toInt().coerceIn(FINEST, COARSEST)

    fun seconds(level: Int): Double = 2.0.pow(level)

    const val FINEST = -5
    const val COARSEST = 6
}
