package com.z3rotheone.audiotoolz.media

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.util.Locale

/**
 * AAC always starts with a sliver of filler and ends on a block boundary. This writes the
 * standard "iTunSMPB" note into an .m4a saying how much to skip, so players start and stop
 * exactly where the audio does. Without it a trimmed clip opens with 46 ms of silence.
 */
object GaplessTag {
    /** Returns false, leaving the file as it was, if the layout isn't one it knows. */
    fun write(file: File, delay: Int, padding: Int, frames: Long): Boolean {
        val note = udta(delay, padding, frames)
        RandomAccessFile(file, "rw").use { f ->
            var at = 0L
            while (at + 8 <= f.length()) {
                f.seek(at)
                val size32 = f.readInt().toLong() and 0xffffffffL
                val type = f.readInt()
                val size = when (size32) {
                    1L -> f.readLong()
                    0L -> f.length() - at
                    else -> size32
                }
                if (size < 8) return false
                if (type == MOOV) {
                    if (size32 <= 1L) return false
                    val end = at + size
                    if (end < f.length()) {
                        // Audio follows, so the only room is the blank space kept after the index.
                        f.seek(end)
                        val spare = f.readInt().toLong() and 0xffffffffL
                        if (f.readInt() != FREE || spare < note.size + 8) return false
                        f.seek(end + note.size)
                        f.writeInt((spare - note.size).toInt())
                        f.writeInt(FREE)
                    }
                    f.seek(end)
                    f.write(note)
                    f.seek(at)
                    f.writeInt((size + note.size).toInt())
                    return true
                }
                at += size
            }
        }
        return false
    }

    private fun udta(delay: Int, padding: Int, frames: Long): ByteArray {
        val text = String.format(Locale.US, " 00000000 %08X %08X %016X", delay, padding, frames) +
            " 00000000".repeat(8)
        val item = box(
            "----",
            box("mean", ByteArray(4) + "com.apple.iTunes".toByteArray()),
            box("name", ByteArray(4) + "iTunSMPB".toByteArray()),
            box("data", byteArrayOf(0, 0, 0, 1, 0, 0, 0, 0) + text.toByteArray())
        )
        val hdlr = box("hdlr", ByteArray(8) + "mdirappl".toByteArray() + ByteArray(9))
        return box("udta", box("meta", ByteArray(4), hdlr, box("ilst", item)))
    }

    private fun box(type: String, vararg parts: ByteArray): ByteArray {
        val size = 8 + parts.sumOf { it.size }
        val b = ByteBuffer.allocate(size).putInt(size).put(type.toByteArray())
        parts.forEach { b.put(it) }
        return b.array()
    }

    private const val MOOV = 0x6d6f6f76
    private const val FREE = 0x66726565
}
