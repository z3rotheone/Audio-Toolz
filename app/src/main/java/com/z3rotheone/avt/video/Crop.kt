package com.z3rotheone.avt.video

import kotlin.math.max
import kotlin.math.min

/** The part of a picture that is kept: its edges, from 0 to 1 across and down. */
data class Crop(val left: Float = 0f, val top: Float = 0f, val right: Float = 1f, val bottom: Float = 1f) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val centerX: Float get() = (left + right) / 2
    val centerY: Float get() = (top + bottom) / 2

    /** True when nothing worth mentioning is cut off. */
    val isFull: Boolean get() = left < HAIR && top < HAIR && right > 1 - HAIR && bottom > 1 - HAIR

    /** Where this part shows once the picture has been flipped and then turned clockwise. */
    fun seen(turns: Int, flip: Boolean): Crop {
        var c = if (flip) mirrored() else this
        repeat(turns.mod(4)) { c = c.turned() }
        return c
    }

    /** The way back: from a part of what is showing to the same part of the picture in the file. */
    fun stored(turns: Int, flip: Boolean): Crop {
        var c = this
        repeat((4 - turns.mod(4)) % 4) { c = c.turned() }
        return if (flip) c.mirrored() else c
    }

    private fun mirrored() = Crop(1 - right, top, 1 - left, bottom)
    private fun turned() = Crop(1 - bottom, left, 1 - top, right)

    /**
     * This crop after a finger dragged [grip] by [dx] and [dy]. [ratio] is width over height,
     * both as parts of the picture, and null leaves the shape free.
     */
    fun dragged(grip: Grip, dx: Float, dy: Float, ratio: Float?): Crop {
        if (grip == Grip.INSIDE) {
            val x = dx.coerceIn(min(0f, -left), max(0f, 1 - right))
            val y = dy.coerceIn(min(0f, -top), max(0f, 1 - bottom))
            return Crop(left + x, top + y, right + x, bottom + y)
        }
        if (ratio == null) {
            return Crop(
                if (grip.x < 0) (left + dx).coerceIn(0f, right - LEAST) else left,
                if (grip.y < 0) (top + dy).coerceIn(0f, bottom - LEAST) else top,
                if (grip.x > 0) (right + dx).coerceIn(left + LEAST, 1f) else right,
                if (grip.y > 0) (bottom + dy).coerceIn(top + LEAST, 1f) else bottom
            )
        }
        // The edges that aren't being dragged stay put, and the size follows the finger.
        val byWidth = width + dx * grip.x
        val byHeight = (height + dy * grip.y) * ratio
        val wanted = if (grip.y == 0) byWidth else if (grip.x == 0) byHeight else (byWidth + byHeight) / 2
        val roomX = if (grip.x > 0) 1 - left else if (grip.x < 0) right else 1f
        val roomY = if (grip.y > 0) 1 - top else if (grip.y < 0) bottom else 1f
        val most = min(roomX, roomY * ratio)
        val w = wanted.coerceIn(min(most, max(LEAST, LEAST * ratio)), most)
        val h = w / ratio
        val l = if (grip.x > 0) left else if (grip.x < 0) right - w else (centerX - w / 2).coerceIn(0f, max(0f, 1 - w))
        val t = if (grip.y > 0) top else if (grip.y < 0) bottom - h else (centerY - h / 2).coerceIn(0f, max(0f, 1 - h))
        return Crop(l, t, min(1f, l + w), min(1f, t + h))
    }

    /** The biggest crop of this shape, kept as close as it can be to the middle of this one. */
    fun shaped(ratio: Float): Crop {
        val w = min(1f, ratio)
        val h = min(1f, 1 / ratio)
        val l = (centerX - w / 2).coerceIn(0f, max(0f, 1 - w))
        val t = (centerY - h / 2).coerceIn(0f, max(0f, 1 - h))
        return Crop(l, t, min(1f, l + w), min(1f, t + h))
    }

    companion object {
        private const val HAIR = 0.0015f

        /** The smallest a crop can get, as a part of the picture. */
        const val LEAST = 0.06f
    }
}

/** A part of the crop box you can take hold of, and which edges move with it. */
enum class Grip(val x: Int, val y: Int) {
    INSIDE(0, 0), LEFT(-1, 0), RIGHT(1, 0), TOP(0, -1), BOTTOM(0, 1),
    TOP_LEFT(-1, -1), TOP_RIGHT(1, -1), BOTTOM_LEFT(-1, 1), BOTTOM_RIGHT(1, 1)
}

/** Ready-made crop shapes, as the width over the height you see. */
enum class CropShape(val label: String, val ratio: Float?) {
    FREE("Free", null), ORIGINAL("Original", null), SQUARE("1:1", 1f), PORTRAIT("4:5", 4f / 5), TALL("9:16", 9f / 16),
    WIDE("16:9", 16f / 9), UPRIGHT("3:4", 3f / 4), CLASSIC("4:3", 4f / 3)
}
