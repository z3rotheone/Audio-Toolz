package com.z3rotheone.audiotoolz.media

/** Bridge to the LAME MP3 encoder (src/main/cpp). */
internal object LameNative {
    init {
        System.loadLibrary("mp3")
    }

    @JvmStatic external fun open(rate: Int, channels: Int, kbps: Int): Long
    @JvmStatic external fun encode(handle: Long, pcm: FloatArray, frames: Int, out: ByteArray): Int
    @JvmStatic external fun flush(handle: Long, out: ByteArray): Int
    @JvmStatic external fun infoFrame(handle: Long, out: ByteArray): Int
    @JvmStatic external fun close(handle: Long)
}
