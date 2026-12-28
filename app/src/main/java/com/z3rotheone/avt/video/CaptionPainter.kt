package com.z3rotheone.avt.video

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.graphics.ColorUtils
import kotlin.math.max
import kotlin.math.min

/** Draws captions. The preview and the saved video share this, so they always match. */
object CaptionPainter {

    fun draw(canvas: Canvas, c: Caption, w: Float, h: Float) {
        if (c.text.isBlank()) return
        val paint = paint(c, w, h)
        val layout = layout(c, paint, w)
        val px = paint.textSize
        val dark = ColorUtils.calculateLuminance(c.color) < 0.35
        canvas.save()
        if (c.style == CaptionStyle.BOX) {
            val back = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = if (dark) 0xE6FFFFFF.toInt() else 0xB8000000.toInt()
            }
            canvas.drawRoundRect(bounds(c, w, h), px * 0.28f, px * 0.28f, back)
        }
        canvas.translate(c.x * w - layout.width / 2f, c.y * h - layout.height / 2f)
        when (c.style) {
            CaptionStyle.OUTLINE -> {
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = px * 0.16f
                paint.strokeJoin = Paint.Join.ROUND
                paint.color = if (dark) Color.WHITE else Color.BLACK
                layout.draw(canvas)
                paint.style = Paint.Style.FILL
                paint.color = c.color
            }
            CaptionStyle.SHADOW -> paint.setShadowLayer(px * 0.14f, 0f, px * 0.05f, if (dark) Color.WHITE else Color.BLACK)
            else -> Unit
        }
        layout.draw(canvas)
        canvas.restore()
    }

    /** The space the words take up, with a little room around them. */
    fun bounds(c: Caption, w: Float, h: Float): RectF {
        val paint = paint(c, w, h)
        val layout = layout(c, paint, w)
        var wide = 0f
        for (i in 0 until layout.lineCount) wide = max(wide, layout.getLineWidth(i))
        val padX = paint.textSize * 0.38f
        val padY = paint.textSize * 0.16f
        val cx = c.x * w
        val cy = c.y * h
        return RectF(
            cx - wide / 2 - padX, cy - layout.height / 2f - padY,
            cx + wide / 2 + padX, cy + layout.height / 2f + padY
        )
    }

    private fun paint(c: Caption, w: Float, h: Float) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = max(1f, c.size * min(w, h))
        color = c.color
        typeface = Typeface.create(c.font.family, if (c.font.bold) Typeface.BOLD else Typeface.NORMAL)
    }

    private fun layout(c: Caption, p: TextPaint, w: Float): StaticLayout =
        StaticLayout.Builder.obtain(c.text, 0, c.text.length, p, max(1, (w * 0.94f).toInt()))
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setIncludePad(false)
            .build()
}
