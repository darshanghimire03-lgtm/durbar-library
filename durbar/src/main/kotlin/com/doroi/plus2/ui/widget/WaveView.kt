package com.doroi.plus2.ui.widget

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.View

class WaveView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val width = width.toFloat()
        val height = height.toFloat()

        val path = Path().apply {
            moveTo(0f, height * 0.35f)
            cubicTo(
                width * 0.25f, height * 0.95f,
                width * 0.75f, -height * 0.25f,
                width, height * 0.5f
            )
            lineTo(width, height)
            lineTo(0f, height)
            close()
        }

        canvas.drawPath(path, paint)
    }
}