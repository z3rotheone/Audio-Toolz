package com.z3rotheone.audiotoolz

import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.z3rotheone.audiotoolz.dsp.ClipSource
import com.z3rotheone.audiotoolz.dsp.FxParams
import com.z3rotheone.audiotoolz.dsp.NoiseParams
import com.z3rotheone.audiotoolz.dsp.NoiseReducer
import com.z3rotheone.audiotoolz.dsp.PcmClip
import com.z3rotheone.audiotoolz.dsp.ReverbParams
import com.z3rotheone.audiotoolz.media.AudioDecoder
import com.z3rotheone.audiotoolz.media.AudioException
import com.z3rotheone.audiotoolz.media.DecodedAudio
import com.z3rotheone.audiotoolz.media.OutFormat
import com.z3rotheone.audiotoolz.media.Quality
import com.z3rotheone.audiotoolz.media.Renderer
import com.z3rotheone.audiotoolz.media.Storage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.abs
import kotlin.math.sqrt

@RunWith(AndroidJUnit4::class)
class EngineTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val dir = File(context.cacheDir, "enginetest").apply { mkdirs() }
    private val decoder = AudioDecoder(context)
    private var n = 0

    /** Kept so the finished files can be looked at afterwards. */
    private val keep = File(context.getExternalFilesDir(null), "shots/files").apply { mkdirs() }

    private fun decode(uri: Uri, rate: Int? = null): DecodedAudio =
        decoder.decode(uri, File(dir, "d${n++}.pcm"), rate)

    /** How alike two waveforms' outlines are: 1 is identical. */
    private fun likeness(a: PcmClip, b: PcmClip): Float {
        val x = a.peaks.rms
        val y = b.peaks.rms
        val len = minOf(x.size, y.size)
        var best = -1f
        for (shift in -8..8) {
            var ab = 0f; var aa = 0f; var bb = 0f
            for (i in 0 until len) {
                val j = i + shift
                if (j < 0 || j >= len) continue
                ab += x[i] * y[j]; aa += x[i] * x[i]; bb += y[j] * y[j]
            }
            best = maxOf(best, ab / sqrt(aa * bb + 1e-9f))
        }
        return best
    }

    @Test
    fun opensEveryKindOfFile() {
        val want = mapOf(
            "song.mp3" to 20.0, "voice.m4a" to 10.76, "clip.mp4" to 6.0, "low.wav" to 3.0,
            "hires.flac" to 3.0, "chat.ogg" to 3.0, "surround.m4a" to 3.0, "gaps.mp3" to 9.0
        )
        for ((name, sec) in want) {
            val d = decode(asset(name))
            Log.i("AT", "$name rate=${d.clip.sampleRate} sec=${d.clip.seconds} mono=${d.clip.mono} peak=${d.clip.peaks.peak.max()}")
            assertTrue("$name rate", d.clip.sampleRate == 44100 || d.clip.sampleRate == 48000)
            assertEquals("$name length", sec, d.clip.seconds, 0.12)
            assertTrue("$name is silent", d.clip.peaks.peak.max() > 0.1f)
        }
        assertTrue(decode(asset("low.wav")).clip.mono)
        assertTrue(decode(asset("clip.mp4")).canCopy)
        assertEquals(48000, decode(asset("song.mp3"), 48000).clip.sampleRate)
        assertEquals(20.0, decode(asset("song.mp3"), 48000).clip.seconds, 0.12)
    }

    @Test
    fun explainsBadFiles() {
        for ((name, hint) in mapOf("silent.mp4" to "no sound", "broken.mp3" to "")) {
            try {
                decode(asset(name))
                fail("$name should not open")
            } catch (e: AudioException) {
                Log.i("AT", "$name -> ${e.message}")
                assertTrue(e.message!!.contains(hint))
            }
        }
    }

    @Test
    fun savesEveryFormat() {
        for (src in listOf("song.mp3", "low.wav")) {
            val c = decode(asset(src)).clip
            for (f in OutFormat.entries) for (q in if (f.lossy) Quality.entries else listOf(Quality.BEST)) {
                val out = File(dir, "out.${f.ext}")
                val t = System.nanoTime()
                ClipSource(c).use { Renderer.render(it, FxParams(), out, f, q, c.mono) }
                val ms = (System.nanoTime() - t) / 1_000_000
                if (q == Quality.BEST) out.copyTo(File(keep, "$src.${f.ext}"), true)
                val back = decode(Uri.fromFile(out)).clip
                back.file.copyTo(File(keep, "$src.${f.ext}.$q.pcm"), true)
                val meta = MediaMetadataRetriever().run {
                    setDataSource(out.path)
                    extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull().also { release() }
                }
                val like = likeness(c, back)
                Log.i("AT", "$src -> $f $q ${out.length()} bytes ${ms}ms sec=${back.seconds} meta=$meta mono=${back.mono} like=$like mime=${f.mime}")
                assertEquals("$src $f $q length", c.seconds, back.seconds, 0.001)
                assertEquals("$src $f $q channels", c.mono, back.mono)
                assertTrue("$src $f $q sounds different ($like)", like > 0.999f)
                assertEquals("$src $f $q shown length", c.seconds * 1000, (meta ?: 0).toDouble(), 150.0)
                back.file.delete()
            }
        }
    }

    @Test
    fun effectsRunOnThePhone() {
        val song = decode(asset("song.mp3")).clip
        val voice = decode(asset("voice.m4a")).clip
        val clip = decode(asset("clip.mp4")).clip
        val profile = ClipSource(voice).use { NoiseReducer.learnAuto(it) }
        val cases = listOf(
            Triple("pitch", song, FxParams(semitones = 4f)),
            Triple("speed", song, FxParams(speed = 1.5f)),
            Triple("tape", song, FxParams(speed = 0.75f, keepPitch = false)),
            Triple("reverb", clip, FxParams(reverb = ReverbParams())),
            Triple("noise", voice, FxParams(noise = NoiseParams(profile, 0.7f, true)))
        )
        for ((name, c, fx) in cases) {
            val out = File(dir, "$name.wav")
            val t = System.nanoTime()
            ClipSource(c).use { Renderer.render(it, fx, out, OutFormat.WAV, Quality.BEST, false) }
            val ms = (System.nanoTime() - t) / 1_000_000
            val back = decode(Uri.fromFile(out)).clip
            Log.i("AT", "$name ${c.seconds}s -> ${back.seconds}s in ${ms}ms")
            val want = c.seconds / fx.speed
            if (name == "reverb") assertTrue(back.seconds > want + 0.3) else assertEquals(name, want, back.seconds, 0.02)
        }
    }

    @Test
    fun copiesVideoSoundUntouched() {
        val out = File(dir, "copy.m4a")
        val v = asset("clip.mp4")
        decoder.copyAac(v, out, {}, { false })
        assertTrue(likeness(decode(v).clip, decode(Uri.fromFile(out)).clip) > 0.999f)
    }

    @Test
    fun savesToMusicWithoutOverwriting() {
        val s = Storage(context)
        s.useDefaultFolder()
        val f = File(dir, "x.mp3")
        val c = decode(asset("low.wav")).clip
        ClipSource(c).use { Renderer.render(it, FxParams(), f, OutFormat.MP3, Quality.SMALL, true) }
        val one = s.save(f, "Engine test.mp3", OutFormat.MP3.mime, c.seconds)
        val two = s.save(f, "Engine test.mp3", OutFormat.MP3.mime, c.seconds)
        Log.i("AT", "saved ${one.file.name} and ${two.file.name}")
        assertTrue(one.file.name.endsWith(".mp3") && two.file.name.endsWith(".mp3"))
        assertTrue(one.file.name != two.file.name)
        assertEquals(two.file.uri, s.recent().first().uri)
        assertTrue(s.exists(one.file.uri))
        for (x in OutFormat.entries) {
            val r = s.save(f, "Name check.${x.ext}", x.mime, 1.0).file
            Log.i("AT", "name for $x: ${r.name} (${x.mime})")
            assertTrue(r.name.endsWith(".${x.ext}"))
            context.contentResolver.delete(r.uri, null, null)
        }
        for (x in listOf(one, two)) context.contentResolver.delete(x.file.uri, null, null)
        assertTrue(!s.exists(one.file.uri))
    }

    @Test
    fun cleansFileNames() {
        assertEquals("AC DC live", Storage.cleanName(" AC/DC: live? "))
        assertEquals("audio", Storage.cleanName("///"))
        assertTrue(abs(Storage.cleanName("x".repeat(500)).length - 120) == 0)
    }
}
