package com.z3rotheone.avt.video

/** One-tap colour styles. */
enum class Style(val label: String) {
    NONE("None"), VIVID("Vivid"), WARM("Warm"), COOL("Cool"), FADED("Faded"), SEPIA("Sepia"),
    MONO("Black and white"), NOIR("Noir")
}

/** Colour settings for the whole video. Sliders run from -1 to 1, with 0 as shot. */
data class Look(
    val style: Style = Style.NONE,
    val brightness: Float = 0f,
    val contrast: Float = 0f,
    val color: Float = 0f,
    val warmth: Float = 0f
) {
    val isPlain: Boolean get() = this == Look()

    /**
     * All of it as one 3x4 table: each row gives red, green or blue out of (r, g, b, 1), with
     * colours from 0 to 1. The preview and the saved video both use this same table.
     */
    fun table(): FloatArray {
        var m = IDENTITY
        when (style) {
            Style.NONE -> Unit
            Style.VIVID -> m = contrast(saturation(1.35f) after m, 1.10f)
            Style.WARM -> m = tint(1.08f, 1.0f, 0.86f) after m
            Style.COOL -> m = tint(0.90f, 1.0f, 1.10f) after m
            Style.FADED -> m = shift(0.07f) after contrast(saturation(0.75f) after m, 0.82f)
            Style.SEPIA -> m = floatArrayOf(
                .393f, .769f, .189f, 0f,
                .349f, .686f, .168f, 0f,
                .272f, .534f, .131f, 0f
            ) after m
            Style.MONO -> m = saturation(0f) after m
            Style.NOIR -> m = shift(-0.03f) after contrast(saturation(0f) after m, 1.45f)
        }
        if (color != 0f) m = saturation(1f + color) after m
        if (warmth != 0f) m = tint(1f + 0.18f * warmth, 1f, 1f - 0.18f * warmth) after m
        if (contrast != 0f) m = contrast(m, if (contrast > 0) 1f + contrast * 0.8f else 1f + contrast * 0.6f)
        if (brightness != 0f) m = shift(brightness * 0.35f) after m
        return m
    }

    /** For Android's own drawing: 4 rows of 5, offsets on a 0 to 255 scale. */
    fun forCanvas(): FloatArray {
        val t = table()
        val o = FloatArray(20)
        for (r in 0..2) {
            for (c in 0..2) o[r * 5 + c] = t[r * 4 + c]
            o[r * 5 + 4] = t[r * 4 + 3] * 255f
        }
        o[18] = 1f
        return o
    }

    /** For the video encoder's graphics: a 4x4 matrix stored column by column. */
    fun forGl(): FloatArray {
        val t = table()
        val o = FloatArray(16)
        for (r in 0..2) for (c in 0..3) o[c * 4 + r] = t[r * 4 + c]
        o[15] = 1f
        return o
    }

    private companion object {
        val IDENTITY = floatArrayOf(1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f)

        /** Applies [first] and then the receiver. */
        infix fun FloatArray.after(first: FloatArray): FloatArray {
            val o = FloatArray(12)
            for (r in 0..2) for (c in 0..3) {
                var s = 0f
                for (k in 0..2) s += this[r * 4 + k] * first[k * 4 + c]
                if (c == 3) s += this[r * 4 + 3]
                o[r * 4 + c] = s
            }
            return o
        }

        fun saturation(s: Float): FloatArray {
            val r = 0.2126f * (1 - s)
            val g = 0.7152f * (1 - s)
            val b = 0.0722f * (1 - s)
            return floatArrayOf(r + s, g, b, 0f, r, g + s, b, 0f, r, g, b + s, 0f)
        }

        fun tint(r: Float, g: Float, b: Float) = floatArrayOf(r, 0f, 0f, 0f, 0f, g, 0f, 0f, 0f, 0f, b, 0f)

        fun shift(v: Float) = floatArrayOf(1f, 0f, 0f, v, 0f, 1f, 0f, v, 0f, 0f, 1f, v)

        fun contrast(m: FloatArray, k: Float): FloatArray {
            val o = 0.5f - 0.5f * k
            return floatArrayOf(k, 0f, 0f, o, 0f, k, 0f, o, 0f, 0f, k, o) after m
        }
    }
}
