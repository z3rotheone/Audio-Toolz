package com.z3rotheone.avt.media

import android.webkit.MimeTypeMap
import com.z3rotheone.avt.dsp.FloatBuf
import com.z3rotheone.avt.dsp.FxChain
import com.z3rotheone.avt.dsp.FxParams
import com.z3rotheone.avt.dsp.PcmSource
import java.io.File
import java.util.concurrent.CancellationException

enum class OutFormat(val label: String, val ext: String, private val fallbackMime: String, val lossy: Boolean) {
    MP3("MP3", "mp3", "audio/mpeg", true),
    M4A("M4A", "m4a", "audio/mp4", true),
    WAV("WAV", "wav", "audio/x-wav", false),
    FLAC("FLAC", "flac", "audio/flac", false);

    /** What this phone calls the type. Using its own answer stops it adding a second extension. */
    val mime: String
        get() = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: fallbackMime
}

enum class Quality(val label: String, val mp3: Int, val aac: Int) {
    BEST("Best", 320, 256),
    GOOD("Good", 192, 192),
    SMALL("Small file", 128, 128)
}

object Renderer {
    private const val BLOCK = 4096

    fun sink(file: File, format: OutFormat, quality: Quality, rate: Int, mono: Boolean): AudioSink =
        when (format) {
            OutFormat.MP3 -> Mp3Sink(file, rate, mono, quality.mp3)
            OutFormat.M4A -> AacSink(file, rate, mono, quality.aac)
            OutFormat.WAV -> WavSink(file, rate, mono)
            OutFormat.FLAC -> FlacSink(file, rate, mono)
        }

    /** Runs [src] through the effects and saves it to [file]. Returns its length in seconds. */
    fun render(
        src: PcmSource,
        fx: FxParams,
        file: File,
        format: OutFormat,
        quality: Quality,
        mono: Boolean,
        onProgress: (Float) -> Unit = {},
        cancelled: () -> Boolean = { false }
    ): Double {
        var ok = false
        var frames = 0L
        try {
            sink(file, format, quality, src.sampleRate, mono).use { sink ->
                val chain = if (fx.isIdentity) null else FxChain(src.sampleRate, fx)
                val block = FloatArray(BLOCK * 2)
                val input = FloatBuf(BLOCK * 2)
                src.seek(0)
                while (true) {
                    if (cancelled()) throw CancellationException()
                    val n = src.read(block, BLOCK)
                    if (n <= 0) break
                    input.clear()
                    input.append(block, 0, n * 2)
                    val out = chain?.process(input) ?: input
                    sink.write(out)
                    frames += out.frames
                    onProgress(src.position.toFloat() / src.frames)
                }
                chain?.flush()?.let {
                    sink.write(it)
                    frames += it.frames
                }
                sink.finish()
            }
            ok = true
        } finally {
            if (!ok) file.delete()
        }
        return frames.toDouble() / src.sampleRate
    }
}
