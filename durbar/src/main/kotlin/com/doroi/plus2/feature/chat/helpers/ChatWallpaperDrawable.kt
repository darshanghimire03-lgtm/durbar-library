package com.doroi.plus2.feature.chat.helpers

import android.content.Context
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.drawable.Drawable

class ChatWallpaperDrawable(context: Context) : Drawable() {

    private val density = context.resources.displayMetrics.density
    private val cell = 68f * density
    private val size = 9f * density
    private val path = Path()
    private val rect = RectF()

    private val bgPaint = Paint().apply {
        color = 0xFFEFEAE2.toInt()
    }

    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFE0D9CC.toInt()
        style = Paint.Style.STROKE
        strokeWidth = 1.6f * density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        canvas.drawRect(b, bgPaint)

        val rows = (b.height() / cell).toInt() + 2
        val cols = (b.width() / cell).toInt() + 2

        for (r in 0 until rows) {
            val offset = if (r % 2 == 0) 0f else cell / 2f
            for (c in 0 until cols) {
                val cx = b.left + c * cell + offset
                val cy = b.top + r * cell + cell / 2f
                val angle = ((r * 7 + c * 3) % 4) * 15f

                canvas.save()
                canvas.rotate(angle, cx, cy)
                when ((r * 3 + c) % 5) {
                    0 -> canvas.drawCircle(cx, cy, size, linePaint)
                    1 -> {
                        canvas.drawLine(cx - size, cy, cx + size, cy, linePaint)
                        canvas.drawLine(cx, cy - size, cx, cy + size, linePaint)
                    }
                    2 -> {
                        rect.set(cx - size, cy - size, cx + size, cy + size)
                        canvas.drawRoundRect(rect, size / 3f, size / 3f, linePaint)
                    }
                    3 -> {
                        path.reset()
                        path.moveTo(cx, cy - size)
                        path.lineTo(cx + size, cy)
                        path.lineTo(cx, cy + size)
                        path.lineTo(cx - size, cy)
                        path.close()
                        canvas.drawPath(path, linePaint)
                    }
                    else -> {
                        path.reset()
                        path.moveTo(cx, cy - size)
                        path.lineTo(cx + size, cy + size)
                        path.lineTo(cx - size, cy + size)
                        path.close()
                        canvas.drawPath(path, linePaint)
                    }
                }
                canvas.restore()
            }
        }
    }

    override fun setAlpha(alpha: Int) {
        linePaint.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        linePaint.colorFilter = colorFilter
        invalidateSelf()
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.OPAQUE
}