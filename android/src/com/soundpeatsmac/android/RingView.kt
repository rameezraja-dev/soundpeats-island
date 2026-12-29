package com.soundpeatsmac.android

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.view.View

/** One battery level as a ring, with its name below. */
@SuppressLint("ViewConstructor")
class RingView(context: Context, private val name: String) : View(context) {
    private val dp = resources.displayMetrics.density
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 6 * dp
    }
    private val number = label(17, WHITE, Typeface.BOLD)
    private val caption = label(13, GREY, Typeface.NORMAL)

    var level: Int? = null
        set(value) {
            field = value
            contentDescription = "$name battery, ${value?.let { "$it%" } ?: "unknown"}"
            invalidate()
        }

    private fun label(size: Int, ink: Int, style: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        textSize = size * dp
        color = ink
        typeface = Typeface.create("sans-serif", style)
    }

    override fun onDraw(canvas: Canvas) {
        val x = width / 2f
        val r = 36 * dp
        val y = r + 5 * dp
        stroke.color = RAISED
        canvas.drawCircle(x, y, r, stroke)
        level?.let {
            stroke.color = if (it <= LOW_BATTERY) RED else WHITE
            canvas.drawArc(x - r, y - r, x + r, y + r, -90f, 3.6f * it, false, stroke)
        }
        canvas.drawText(level?.let { "$it%" } ?: "–", x, y + 6 * dp, number)
        canvas.drawText(name, x, height - 8 * dp, caption)
    }
}
