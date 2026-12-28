package com.z3rotheone.audiotoolz.dsp

/** Growable float buffer. Audio everywhere in the engine is interleaved stereo. */
class FloatBuf(capacity: Int = 16384) {
    var data = FloatArray(capacity)
        private set
    var size = 0
        private set

    val frames: Int get() = size / 2

    fun ensure(extra: Int) {
        val need = size + extra
        if (need > data.size) data = data.copyOf(maxOf(need, data.size * 2))
    }

    fun add(l: Float, r: Float) {
        ensure(2)
        data[size] = l
        data[size + 1] = r
        size += 2
    }

    fun append(src: FloatArray, offset: Int, count: Int) {
        ensure(count)
        System.arraycopy(src, offset, data, size, count)
        size += count
    }

    fun append(src: FloatBuf) = append(src.data, 0, src.size)

    fun appendSilence(count: Int) {
        ensure(count)
        data.fill(0f, size, size + count)
        size += count
    }

    /** Sets the size after writing straight into [data]. */
    fun resize(newSize: Int) {
        if (newSize > size) ensure(newSize - size)
        size = newSize
    }

    fun dropFirst(count: Int) {
        if (count <= 0) return
        if (count >= size) {
            size = 0
            return
        }
        System.arraycopy(data, count, data, 0, size - count)
        size -= count
    }

    fun clear() {
        size = 0
    }
}
