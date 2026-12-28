package com.z3rotheone.avt

import com.z3rotheone.avt.dsp.FloatBuf
import com.z3rotheone.avt.dsp.MixPart
import com.z3rotheone.avt.dsp.MusicTrack
import com.z3rotheone.avt.dsp.PcmClip
import com.z3rotheone.avt.dsp.PcmWriter
import com.z3rotheone.avt.dsp.VideoMix
import com.z3rotheone.avt.video.Look
import com.z3rotheone.avt.video.Plan
import com.z3rotheone.avt.video.SourceFacts
import com.z3rotheone.avt.video.Style
import com.z3rotheone.avt.video.VideoQuality
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class PlanTest {
    private val wide = 16 / 9.0

    @Test
    fun everyPlanIsUnderItsLimit() {
        for (cap in listOf(10_000_000L, 100_000_000L)) for (side in listOf(240, 720, 1080, 1216, 2160, 4320))
            for (fps in listOf(12, 24, 30, 60, 120)) for (sec in listOf(1.0, 7.5, 60.0, 400.0, 3000.0)) {
                val f = SourceFacts(sec, side, fps, wide, true)
                val s = Plan.best(f, cap) ?: continue
                assertTrue("$f $cap -> $s", s.bytes(sec) <= cap)
                assertTrue(s.shortSide <= side && s.fps <= fps)
                assertTrue(s.width % 2 == 0 && s.height % 2 == 0)
            }
    }

    @Test
    fun shorterVideosNeverGetWorsePictures() {
        var last = Int.MAX_VALUE
        for (sec in listOf(3.0, 10.0, 20.0, 45.0, 90.0, 200.0, 500.0)) {
            val s = Plan.best(SourceFacts(sec, 2160, 60, wide, true), 10_000_000)!!
            assertTrue("$sec s: $s", s.shortSide <= last)
            last = s.shortSide
        }
    }

    @Test
    fun saysNoWhenItCannotFit() {
        assertNull(Plan.best(SourceFacts(7200.0, 1080, 30, wide, true), 10_000_000))
    }

    @Test
    fun choicesNeverGoAboveTheSource() {
        val f = SourceFacts(10.0, 1080, 30, 9 / 16.0, true)
        assertEquals(listOf(1080, 720, 480, 360, 240), Plan.sides(f))
        assertEquals(listOf(30, 24), Plan.rates(f))
        assertEquals(1080 to 1920, Plan.size(1080, f.aspect))
        assertEquals(listOf(25), Plan.rates(f.copy(fps = 25)).filter { it > 24 })
        assertEquals(1216, Plan.sides(f.copy(shortSide = 1216)).first())
    }

    @Test
    fun correctionMovesTowardTheLimit() {
        val f = SourceFacts(60.0, 1080, 30, wide, true)
        val s = Plan.spec(f, 720, 30, VideoQuality.GOOD).copy(videoBps = 1_200_000)
        assertTrue(Plan.correct(s, 12_000_000, 10_000_000, 60.0, 0.95) < s.videoBps)
        assertTrue(Plan.correct(s, 5_000_000, 10_000_000, 60.0, 0.95) > s.videoBps)
    }

    @Test
    fun plainLookChangesNothing() {
        assertTrue(Look().isPlain)
        assertFalse(Look(Style.WARM).isPlain)
        val gl = Look().forGl()
        for (i in 0 until 16) assertEquals(if (i % 5 == 0) 1f else 0f, gl[i], 1e-6f)
        val black = Look(Style.MONO).forCanvas()
        for (r in 0..2) assertEquals(1f, black[r * 5] + black[r * 5 + 1] + black[r * 5 + 2], 1e-3f)
    }

    private fun tone(sec: Double): PcmClip {
        val b = FloatBuf()
        for (i in 0 until (sec * VideoMix.RATE).toInt()) {
            val v = (0.3 * sin(2 * PI * 440 * i / VideoMix.RATE)).toFloat()
            b.add(v, v)
        }
        val f = File.createTempFile("tone", ".pcm").apply { deleteOnExit() }
        return PcmWriter(f, VideoMix.RATE, false).run { write(b); finish() }
    }

    @Test
    fun soundtrackIsExactlyAsLongAsThePicture() {
        val c = tone(3.0)
        val parts = listOf(
            MixPart(c, 0.2, 1.7, 1f, 1f), MixPart(null, 0.0, 0.7, 1f, 1f), MixPart(c, 0.0, 3.0, 2f, 1f)
        )
        val out = FloatBuf()
        VideoMix.render(parts, MusicTrack(c, 0.5, 0.5f), { out.append(it) })
        assertEquals(VideoMix.frames(parts), out.frames.toLong())
        assertTrue((0 until out.size).all { abs(out.data[it]) <= 0.98f })
        val quiet = FloatBuf()
        VideoMix.render(parts, null, { quiet.append(it) })
        val from = (1.6 * VideoMix.RATE).toInt() * 2
        assertTrue((from until from + 20_000).all { abs(quiet.data[it]) < 1e-6f })
    }
}
