package com.soundpeatsmac.android

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.Gravity
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import kotlin.math.roundToInt

/** A titled row with a switch. It shows what it is told; a tap only asks for a change. */
@SuppressLint("ViewConstructor")
class SwitchRow(context: Context, title: String, tap: () -> Unit) : LinearLayout(context) {
    private val dp = resources.displayMetrics.density
    private val toggle = Toggle(context, dp)
    private val note = TextView(context).apply {
        textSize = 13f
        setTextColor(GREY)
        visibility = GONE
    }
    private var value: Boolean? = null

    var detail: String = ""
        set(text) {
            field = text
            note.text = text
            note.visibility = if (text.isEmpty()) GONE else VISIBLE
        }

    init {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(px(18), px(8), px(18), px(8))
        minimumHeight = px(56)
        setOnClickListener { tap() }
        val words = LinearLayout(context).apply {
            orientation = VERTICAL
            addView(TextView(context).apply {
                text = title
                textSize = 16f
                setTextColor(WHITE)
            })
            addView(note)
        }
        addView(words, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = px(16) })
        addView(toggle, LayoutParams(px(50), px(30)))
    }

    /** `on` is null while the earbuds haven't reported it. */
    fun set(on: Boolean?, pending: Boolean = false) {
        value = on
        isEnabled = on != null
        toggle.alpha = if (on == null) .35f else if (pending) .6f else 1f
        toggle.set(on == true)
    }

    fun set(setting: Setting<Boolean>) = set(setting.value, setting.pending)

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.className = Switch::class.java.name
        info.isCheckable = true
        @Suppress("DEPRECATION") // its replacement needs Android 16
        info.isChecked = value == true
    }

    private fun px(value: Int) = (value * dp).roundToInt()

    private class Toggle(context: Context, private val dp: Float) : View(context) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private var on = false
        private var at = 0f // 0 off, 1 on
        private var slide: ValueAnimator? = null

        fun set(next: Boolean) {
            if (on == next) return
            on = next
            slide?.cancel()
            val end = if (on) 1f else 0f
            if (!isLaidOut) { at = end; return invalidate() }
            slide = ValueAnimator.ofFloat(at, end).apply {
                duration = 180
                addUpdateListener { at = it.animatedValue as Float; invalidate() }
                start()
            }
        }

        override fun onDraw(canvas: Canvas) {
            val w = width.toFloat()
            val h = height.toFloat()
            val r = h / 2
            paint.color = RAISED
            canvas.drawRoundRect(0f, 0f, w, h, r, r, paint)
            paint.color = GREEN
            paint.alpha = (255 * at).roundToInt()
            canvas.drawRoundRect(0f, 0f, w, h, r, r, paint)
            paint.color = WHITE
            canvas.drawCircle(r + (w - h) * at, r, r - 3 * dp, paint)
        }
    }
}
