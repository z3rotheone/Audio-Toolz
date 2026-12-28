package com.z3rotheone.avt.video

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** The three quick save buttons. */
enum class SizeCap(val label: String, val bytes: Long?) {
    MB10("10 MB", 10_000_000L),
    MB100("100 MB", 100_000_000L),
    NONE("Unlimited", null)
}

enum class VideoQuality(val label: String, val factor: Double) {
    BEST("Best", 4.0), GOOD("Good", 2.0), SMALL("Small file", 1.0)
}

/** What the finished video will be. [shortSide] is the number in "1080p". */
data class VideoSpec(
    val shortSide: Int,
    val width: Int,
    val height: Int,
    val fps: Int,
    val videoBps: Int,
    /** 0 when the video has no sound. */
    val audioBps: Int,
    /** More than this would only make the file bigger, not better. */
    val ceilingBps: Int
) {
    fun bytes(seconds: Double): Long = ((videoBps + audioBps + Plan.overheadBps(fps)) * seconds / 8).toLong()
}

/** Everything about the source that the choices depend on. */
data class SourceFacts(
    val seconds: Double,
    val shortSide: Int,
    val fps: Int,
    /** Width divided by height. */
    val aspect: Double,
    val sound: Boolean,
    /** Bit rate of the source for a picture of [shortSide], or 0 if unknown. */
    val bps: Int = 0
)

/** Works out resolution, frame rate and bit rate, by hand or to fit a file size. */
object Plan {
    private val SIDES = listOf(2160, 1440, 1080, 720, 480, 360, 240)
    private val RATES = listOf(120, 60, 30, 24)

    /** Resolutions on offer: never bigger than the source, because that adds size and no detail. */
    fun sides(f: SourceFacts): List<Int> {
        val top = min(f.shortSide, 2160)
        val list = SIDES.filter { it <= top }.toMutableList()
        // An odd-sized source keeps its own size as the first choice.
        if (list.isEmpty() || (top - list.first()).toDouble() / top > 0.03) list.add(0, top / 2 * 2)
        return list
    }

    /** Frame rates on offer: the source's own, and the common ones below it. */
    fun rates(f: SourceFacts): List<Int> {
        val own = f.fps.coerceIn(1, 120)
        val list = RATES.filter { it < own - 1 }.toMutableList()
        // Phones record 29.8 or 60.1 and call it 30 or 60.
        val near = listOf(120, 60, 30).firstOrNull { abs(it - own) <= 1 }
        list.add(0, near ?: own)
        return list
    }

    fun name(side: Int): String = if (side == 2160) "4K" else "${side}p"

    /**
     * Bits per second that look clean from a phone's H.264 encoder: about 3.7 Mbps for 1080p
     * at 30, in step with the pixel count, plus a little that even small pictures need. Extra
     * frames are cheap because each one changes less.
     */
    fun cleanBps(width: Int, height: Int, fps: Int): Double =
        (width.toDouble() * height * 30 * 0.06 + 80_000) * (fps / 30.0).pow(0.6)

    /** Past this the file only gets bigger: the source has no more detail to keep. */
    private fun ceiling(f: SourceFacts, w: Int, h: Int, fps: Int): Double {
        val clean = cleanBps(w, h, fps)
        val most = clean * VideoQuality.BEST.factor
        if (f.bps <= 0) return most
        val scale = min(w, h).toDouble() / f.shortSide
        return min(most, max(clean * 1.3, f.bps * 1.8 * scale.pow(1.5)))
    }

    fun size(side: Int, aspect: Double): Pair<Int, Int> {
        val s = side / 2 * 2
        return if (aspect >= 1.0) even(s * aspect) to s else s to even(s / aspect)
    }

    private fun even(v: Double) = max(2, (v / 2).roundToInt() * 2)

    /** What the MP4 wrapper itself costs: a few bytes of index for every frame and sound packet. */
    fun overheadBps(fps: Int): Int = (fps + 47) * 14 * 8

    /** Chosen settings at a chosen quality, with no size limit. */
    fun spec(f: SourceFacts, side: Int, fps: Int, q: VideoQuality): VideoSpec {
        val (w, h) = size(side, f.aspect)
        val top = ceiling(f, w, h, fps)
        val audio = when {
            !f.sound -> 0
            q == VideoQuality.SMALL -> 128_000
            else -> 192_000
        }
        val video = min(cleanBps(w, h, fps) * q.factor, top)
        return VideoSpec(side, w, h, fps, video.toInt(), audio, top.toInt())
    }

    /**
     * Chosen settings made to fit [cap] bytes, or null if the video is simply too long for that
     * at any quality worth watching.
     */
    fun fit(f: SourceFacts, side: Int, fps: Int, cap: Long): VideoSpec? {
        val (w, h) = size(side, f.aspect)
        val room = cap * 8 * AIM / f.seconds - overheadBps(fps)
        val audio = when {
            !f.sound -> 0
            room > 3_000_000 -> 192_000
            room > 1_200_000 -> 128_000
            room > 500_000 -> 96_000
            room > 250_000 -> 64_000
            else -> 48_000
        }
        val video = room - audio
        if (video < LOWEST) return null
        val top = ceiling(f, w, h, fps)
        return VideoSpec(side, w, h, fps, min(video, top).toInt(), audio, top.toInt())
    }

    /**
     * The best-looking settings that fit in [cap] bytes: the biggest picture that still gets
     * enough bits to look clean, keeping a high frame rate only when there is room for it.
     * [allowed] says whether this phone can make a given width, height and frame rate.
     */
    fun best(f: SourceFacts, cap: Long, allowed: (Int, Int, Int) -> Boolean = { _, _, _ -> true }): VideoSpec? {
        fun works(side: Int, fps: Int) = size(side, f.aspect).let { allowed(it.first, it.second, fps) }
        val all = sides(f)
        val sides = all.filter { works(it, 24) }.ifEmpty { all }
        val rates = rates(f)
        val smooth = rates.first { it <= 60 || it == rates.last() }
        val normal = rates.first { it <= 30 || it == rates.last() }
        for (side in sides) for (fps in listOf(smooth, normal).distinct()) {
            if (fps == smooth && smooth != normal && !works(side, fps)) continue
            val s = fit(f, side, fps, cap) ?: continue
            // A sharp 30 beats a mushy 60, so the high rate has to fit with room to spare.
            val need = if (fps > normal) 1.25 else 1.0
            if (s.videoBps >= cleanBps(s.width, s.height, fps) * need) return s
        }
        // Too long to look clean at any size. 360p gone soft still beats a tiny sharp picture;
        // below that go smaller, then slow the frames down.
        for (side in sides.filter { it <= 360 }.ifEmpty { sides.takeLast(1) }) {
            for (fps in listOf(normal, 24, 15).filter { it <= normal }.distinct()) {
                val s = fit(f, side, fps, cap) ?: continue
                if (s.videoBps >= cleanBps(s.width, s.height, fps) * 0.65) return s
            }
        }
        return fit(f, sides.last(), min(15, normal), cap)
    }

    /** The longest video, in seconds, that [cap] can hold at all. */
    fun longest(cap: Long): Double = cap * 8 * AIM / (LOWEST + 48_000 + overheadBps(15))

    /** Plain words for how [s] will look. */
    fun looks(s: VideoSpec): String {
        val r = s.videoBps / cleanBps(s.width, s.height, s.fps)
        return when {
            r >= 1.9 -> "Looks excellent"
            r >= 0.95 -> "Looks good"
            r >= 0.6 -> "A little soft when things move fast"
            r >= 0.35 -> "Soft and blocky in places"
            else -> "Rough. Trim it shorter for a better picture"
        }
    }

    /**
     * The next bit rate to try after a pass came out at [got] bytes instead of [cap]. Encoders
     * only roughly follow orders, so this corrects by how far off the last one was.
     */
    fun correct(s: VideoSpec, got: Long, cap: Long, seconds: Double, aim: Double): Int {
        val fixed = s.audioBps + overheadBps(s.fps)
        val actual = max(got * 8 / seconds - fixed, 1_000.0)
        val wanted = max(cap * aim * 8 / seconds - fixed, LOWEST.toDouble() / 2)
        return (s.videoBps * wanted / actual).coerceIn(LOWEST / 2.0, s.ceilingBps.toDouble()).toInt()
    }

    private const val AIM = 0.96
    private const val LOWEST = 60_000
}
