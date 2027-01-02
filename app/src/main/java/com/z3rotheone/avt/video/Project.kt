package com.z3rotheone.avt.video

import android.net.Uri
import com.z3rotheone.avt.dsp.PcmClip
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** One piece of video, or a photo, on the timeline. Times are in seconds of the source file. */
data class Clip(
    val id: Long,
    val uri: Uri,
    val name: String,
    val photo: Boolean,
    /** Size as it is shown, after the file's own rotation. */
    val width: Int,
    val height: Int,
    val fps: Float,
    val bps: Int,
    /** How long the whole source is. A photo has no end, so this is its limit. */
    val length: Double,
    val sound: Boolean,
    val start: Double,
    val end: Double,
    val speed: Float = 1f,
    val mute: Boolean = false,
    /** Quarter turns clockwise. */
    val turns: Int = 0,
    val flip: Boolean = false,
    /** The part that is kept, measured on the picture as it is in the file, before any turning. */
    val crop: Crop = Crop(),
    val zoom: Float = 1f,
    /** How far the picture is moved, as a part of the frame's width and height. */
    val panX: Float = 0f,
    val panY: Float = 0f
) {
    /** Time it takes up in the finished video. */
    val seconds: Double get() = (end - start) / speed

    /** How much was cut off ahead of the start and after the end, in the same time. A photo has nothing to cut. */
    val before: Double get() = if (photo) 0.0 else start / speed
    val after: Double get() = if (photo) 0.0 else (length - end).coerceAtLeast(0.0) / speed

    /** Size of the part that is kept. */
    val keptWidth: Float get() = width * crop.width
    val keptHeight: Float get() = height * crop.height

    /** The same, the way round it is showing. */
    val turnedWidth: Float get() = if (turns % 2 == 0) keptWidth else keptHeight
    val turnedHeight: Float get() = if (turns % 2 == 0) keptHeight else keptWidth

    /** True when [next] simply carries on where this one stops, as after a split. */
    fun runsInto(next: Clip): Boolean =
        !photo && !next.photo && uri == next.uri && end == next.start && speed == next.speed && mute == next.mute

    companion object {
        const val PHOTO_SECONDS = 4.0
        const val PHOTO_LIMIT = 60.0
        const val SHORTEST = 0.1
    }
}

enum class Shape(val label: String, val ratio: Double?) {
    ORIGINAL("Original", null),
    WIDE("16:9", 16.0 / 9),
    TALL("9:16", 9.0 / 16),
    SQUARE("1:1", 1.0),
    PORTRAIT("4:5", 4.0 / 5),
    CLASSIC("4:3", 4.0 / 3)
}

enum class CaptionFont(val label: String, val family: String, val bold: Boolean) {
    BOLD("Bold", "sans-serif", true),
    THIN("Light", "sans-serif-light", false),
    NARROW("Narrow", "sans-serif-condensed", true),
    SERIF("Serif", "serif", true),
    TYPED("Typewriter", "monospace", true),
    HAND("Handwritten", "cursive", true)
}

enum class CaptionStyle(val label: String) { OUTLINE("Outline"), SHADOW("Shadow"), BOX("Box"), PLAIN("Plain") }

/** Words on the picture. */
data class Caption(
    val id: Long,
    val text: String,
    /** Centre of the text, as a part of the frame's width and height. */
    val x: Float = 0.5f,
    val y: Float = 0.82f,
    /** Letter height as a part of the frame's short side. */
    val size: Float = 0.09f,
    /** Degrees clockwise, around the middle of the text. */
    val angle: Float = 0f,
    val color: Int = 0xFFFFFFFF.toInt(),
    val font: CaptionFont = CaptionFont.BOLD,
    val style: CaptionStyle = CaptionStyle.OUTLINE,
    val from: Double = 0.0,
    /** Null means until the end. */
    val to: Double? = null
) {
    fun shownAt(sec: Double): Boolean = sec >= from - 1e-6 && (to == null || sec < to)
}

/** Attached audio. */
data class Song(
    val name: String,
    val pcm: PcmClip,
    val volume: Float = 1f,
    val offset: Double = 0.0,
    val loop: Boolean = true,
    val fadeOut: Boolean = true
)

/** The whole edit. It never changes in place, which is what makes undo simple. */
data class Project(
    val clips: List<Clip> = emptyList(),
    val shape: Shape = Shape.ORIGINAL,
    /** Crop to fill the frame instead of showing everything with bars. */
    val fill: Boolean = false,
    val look: Look = Look(),
    val fadeIn: Boolean = false,
    val fadeOut: Boolean = false,
    /** Dip to black for a moment at every cut, instead of jumping straight to the next clip. */
    val fadeCuts: Boolean = false,
    val captions: List<Caption> = emptyList(),
    val mute: Boolean = false,
    val volume: Float = 1f,
    val song: Song? = null
) {
    val seconds: Double = clips.sumOf { it.seconds }

    /** When each clip begins in the finished video. */
    val starts: List<Double> = clips.runningFold(0.0) { t, c -> t + c.seconds }.dropLast(1)

    val aspect: Double
        get() = shape.ratio ?: clips.firstOrNull()?.let { (it.turnedWidth / it.turnedHeight).toDouble() } ?: (16.0 / 9)

    /** Which clip is showing at [sec]. */
    fun indexAt(sec: Double): Int = starts.indexOfLast { it <= sec + 1e-6 }.coerceAtLeast(0)

    /** How loud this clip's own sound plays. */
    fun gainOf(c: Clip): Float = if (mute || c.mute || !c.sound) 0f else volume

    val hasSound: Boolean
        get() = clips.any { gainOf(it) > 0f } || song.let { it != null && it.volume > 0f }

    val fades: Boolean get() = fadeIn || fadeOut || fadeCuts

    /** How dark the fades make the picture at [sec]: 0 is clear, 1 is black. */
    fun blackAt(sec: Double): Float {
        val len = min(FADE, seconds / 3)
        if (len <= 0) return 0f
        var clear = 1.0
        if (fadeIn && sec < len) clear = min(clear, sec / len)
        if (fadeOut && sec > seconds - len) clear = min(clear, (seconds - sec) / len)
        if (fadeCuts) for (cut in starts.drop(1)) {
            val away = abs(sec - cut)
            if (away < DIP) clear = min(clear, away / DIP)
        }
        return (1 - clear.coerceIn(0.0, 1.0)).toFloat()
    }

    fun facts(): SourceFacts {
        val films = clips.filter { !it.photo }
        val side = (films.ifEmpty { clips }).maxOfOrNull { c ->
            // Cropping in close shouldn't leave a tiny video, so stop shrinking at 360p.
            max(min(c.keptWidth, c.keptHeight).toInt(), min(360, min(c.width, c.height)))
        } ?: 1080
        val shortSide = if (films.isEmpty()) min(side, 1080) else side
        return SourceFacts(
            seconds = max(seconds, 0.1),
            shortSide = shortSide.coerceAtLeast(16),
            fps = films.maxOfOrNull { it.fps }?.roundToInt()?.coerceIn(1, 240) ?: 30,
            aspect = aspect,
            sound = hasSound,
            bps = films.maxOfOrNull { (it.bps * (it.crop.width * it.crop.height).pow(0.75f)).toInt() } ?: 0
        )
    }

    companion object {
        private const val FADE = 1.0

        /** Seconds either side of a cut that a fade between clips takes. */
        const val DIP = 0.3
    }
}
