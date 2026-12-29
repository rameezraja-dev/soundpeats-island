package com.soundpeatsmac.android

import android.annotation.SuppressLint
import android.app.KeyguardManager
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.view.DisplayCutout
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowMetrics
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** The black shape: a pill around the camera, the battery view, then every control. */
@SuppressLint("ViewConstructor")
class IslandView(
    context: Context,
    metrics: WindowMetrics,
    private val buds: Buds,
    private val resizeWindow: (Int, Int) -> Unit,
) : View(context) {
    private enum class Mode { CLOSED, GLANCE, FULL }

    private val earbuds = buds.earbuds
    private val dp = resources.displayMetrics.density
    private val hole = holeHalfWidth(metrics.windowInsets.displayCutout) // where the camera meets the icons
    private val header = max(
        metrics.windowInsets.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars()).top.toFloat(), 28 * dp)
    private val closedW = 2 * (hole + 30 * dp)
    private val openW = min(metrics.bounds.width() - 44 * dp, 420 * dp)
    private val slack = 10 * dp // the open spring overshoots a little

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val regular = Typeface.create("sans-serif", Typeface.NORMAL)
    private val bold = Typeface.create("sans-serif", Typeface.BOLD)
    private val shape = Path()
    private val box = RectF()

    val closedWidth = (closedW + 2 * flare(0f)).roundToInt()
    val closedHeight = header.roundToInt()

    private var mode = Mode.CLOSED
    private var w = closedW
    private var h = header
    private var wSpeed = 0f
    private var hSpeed = 0f
    private var windowW = closedWidth
    private var windowH = closedHeight
    private var last = 0L

    private val locked get() = context.getSystemService(KeyguardManager::class.java).isKeyguardLocked
    private val idle = Runnable {
        keepScreenOn = false
        if (locked) go(Mode.CLOSED)
    }

    init { describe() }

    fun refresh() {
        if (mode == Mode.FULL && !earbuds.connected) mode = Mode.GLANCE
        describe()
        settle()
    }

    // A waterdrop is wide only at the very top edge, so measure its lower half.
    private fun holeHalfWidth(cutout: DisplayCutout?): Float {
        if (cutout == null || cutout.boundingRectTop.isEmpty) return 12 * dp
        val bounds = RectF(cutout.boundingRectTop)
        val path = cutout.cutoutPath
        if (path != null && !path.isEmpty) {
            val band = Path().apply { addRect(bounds.left, bounds.centerY(), bounds.right, bounds.bottom, Path.Direction.CW) }
            if (band.op(path, Path.Op.INTERSECT) && !band.isEmpty) band.computeBounds(bounds, true)
        }
        return bounds.width() / 2
    }

    // ---- Layout: one source for drawing and for taps ----

    private val left get() = width / 2f - openW / 2 + 16 * dp
    private val right get() = width / 2f + openW / 2 - 16 * dp
    private val showsLevels get() = earbuds.anc.value == true
    private val glanceBottom get() = header + 80 * dp
    private val tilesTop get() = glanceBottom + (if (showsLevels) 100 else 56) * dp
    private val tiles = listOf("Game mode" to earbuds.gameMode, "Touch lock" to earbuds.touchLock, "Dual connection" to earbuds.dual)

    // Reuses `box`, so read it before asking for another.
    private fun cell(top: Float, height: Float, count: Int, i: Int, gap: Float = 0f): RectF {
        val cellW = (right - left - gap * (count - 1)) / count
        val x = left + i * (cellW + gap)
        box.set(x, top, x + cellW, top + height)
        return box
    }
    private fun noise(i: Int) = cell(glanceBottom, 44 * dp, 2, i)
    private fun level(i: Int) = cell(glanceBottom + 52 * dp, 38 * dp, 5, i)
    private fun tile(i: Int) = cell(tilesTop, 58 * dp, 3, i, 8 * dp)

    private val targetW get() = if (mode == Mode.CLOSED) closedW else openW
    private val targetH get() = when (mode) {
        Mode.CLOSED -> header
        Mode.GLANCE -> glanceBottom
        Mode.FULL -> tilesTop + 74 * dp
    }
    private fun flare(open: Float) = (5 + 7 * open) * dp

    // ---- Touch ----

    @SuppressLint("ClickableViewAccessibility") // performClick() covers screen readers
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_OUTSIDE -> go(Mode.CLOSED)
            MotionEvent.ACTION_UP -> { tap(event.x, event.y); stayAwake() }
        }
        return true
    }

    private fun tap(x: Float, y: Float) {
        when (mode) {
            Mode.CLOSED -> go(Mode.GLANCE)
            Mode.GLANCE -> if (earbuds.connected) go(Mode.FULL) else buds.watch(context, true)
            Mode.FULL -> if (y < glanceBottom - 6 * dp) go(Mode.CLOSED) else if (change(x, y)) {
                performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
            }
        }
    }

    private fun change(x: Float, y: Float): Boolean {
        for (i in 0..1) if (noise(i).contains(x, y)) return earbuds.setAnc(i == 0)
        if (showsLevels) for (i in 0..4) if (level(i).contains(x, y)) return earbuds.setLevel(i + 1)
        for (i in tiles.indices) if (tile(i).contains(x, y)) return earbuds.toggle(tiles[i].second)
        return false
    }

    // Screen readers activate the view as a whole.
    override fun performClick(): Boolean {
        super.performClick()
        go(when {
            mode == Mode.CLOSED -> Mode.GLANCE
            mode == Mode.GLANCE && earbuds.connected -> Mode.FULL
            else -> Mode.CLOSED
        })
        return true
    }

    private fun go(next: Mode) {
        if (mode == next) return
        mode = next
        buds.watch(context, mode != Mode.CLOSED)
        stayAwake()
        settle()
    }

    // The lock screen turns off after a few seconds even while the island is
    // being used, so hold it on until the island closes or is left alone.
    private fun stayAwake() {
        removeCallbacks(idle)
        keepScreenOn = mode != Mode.CLOSED && locked
        if (keepScreenOn) postDelayed(idle, LOCKED_IDLE_MS)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        removeCallbacks(idle)
    }

    // ---- Animation: the Mac app's springs ----

    // The window takes its final size before growing and after shrinking.
    private fun settle() {
        val closed = mode == Mode.CLOSED
        val wide = if (closed) closedWidth else (openW + 2 * flare(1f) + slack).roundToInt()
        val tall = if (closed) closedHeight else (targetH + slack).roundToInt()
        window(max(wide, windowW), max(tall, windowH))
        postInvalidateOnAnimation()
    }

    private fun shrink() {
        if (mode == Mode.CLOSED) window(closedWidth, closedHeight)
        else window(windowW, (targetH + slack).roundToInt())
    }

    private fun window(width: Int, height: Int) {
        if (width == windowW && height == windowH) return
        windowW = width
        windowH = height
        resizeWindow(width, height)
    }

    /** Moves the springs on; false once they are at rest. */
    private fun step(): Boolean {
        val tw = targetW
        val th = targetH
        if (w == tw && h == th) { last = 0; return false }
        val now = System.nanoTime()
        val dt = if (last == 0L) 1 / 60f else min((now - last) / 1e9f, .05f)
        last = now
        val closing = mode == Mode.CLOSED
        val damping = if (closing) 1f else .82f
        val omega = (2 * PI / if (closing) .45 else .42).toFloat()
        val slice = dt / 8
        repeat(8) {
            wSpeed += (omega * omega * (tw - w) - 2 * damping * omega * wSpeed) * slice
            hSpeed += (omega * omega * (th - h) - 2 * damping * omega * hSpeed) * slice
            w += wSpeed * slice
            h += hSpeed * slice
        }
        if (abs(w - tw) < .5f && abs(h - th) < .5f && abs(wSpeed) < 5 && abs(hSpeed) < 5) {
            w = tw
            h = th
            wSpeed = 0f
            hSpeed = 0f
            post(::shrink)
        }
        return true
    }

    // ---- Drawing ----

    private fun fade(p: Float, from: Float, to: Float) = ((p - from) / (to - from)).coerceIn(0f, 1f)

    override fun onDraw(canvas: Canvas) {
        val moving = step()
        val open = fade(w, closedW, openW)
        outline(max(w, closedW), max(h, header), flare(open), (12 + 18 * open) * dp)
        paint(BLACK, 1f)
        canvas.drawPath(shape, fill)
        canvas.save()
        canvas.clipPath(shape)
        val pill = 1 - fade(open, 0f, .35f)
        val panel = fade(open, .35f, .9f)
        if (pill > 0) drawPill(canvas, pill)
        if (panel > 0) {
            drawBattery(canvas, panel)
            drawControls(canvas, panel)
        }
        canvas.restore()
        if (moving) postInvalidateOnAnimation()
    }

    private fun outline(w: Float, h: Float, flare: Float, corner: Float) {
        val l = width / 2f - w / 2
        val r = width / 2f + w / 2
        with(shape) {
            rewind()
            moveTo(l - flare, 0f)
            quadTo(l, 0f, l, flare)
            lineTo(l, h - corner)
            quadTo(l, h, l + corner, h)
            lineTo(r - corner, h)
            quadTo(r, h, r, h - corner)
            lineTo(r, flare)
            quadTo(r, 0f, r + flare, 0f)
            close()
        }
    }

    private fun drawPill(canvas: Canvas, a: Float) {
        val side = hole + 14 * dp
        val lowest = earbuds.lowest
        drawBuds(canvas, width / 2f - side, header / 2, 13 * dp, if (earbuds.connected) a else a * .45f)
        drawRing(canvas, width / 2f + side, header / 2, 6 * dp, 2.4f * dp, lowest, GREEN, a)
    }

    private fun drawBattery(canvas: Canvas, a: Float) {
        val mid = header + 36 * dp
        val textLeft = left + 52 * dp
        val room = right - 111 * dp - textLeft
        paint(CARD, a)
        canvas.drawRoundRect(left, mid - 21 * dp, left + 42 * dp, mid + 21 * dp, 12 * dp, 12 * dp, fill)
        drawBuds(canvas, left + 21 * dp, mid, 20 * dp, a)
        drawText(canvas, "SOUNDPEATS Air5", textLeft, mid - 2 * dp, 14.5f, room, WHITE, a, bold, Paint.Align.LEFT)
        drawText(canvas, buds.status, textLeft, mid + 15 * dp, 12f, room, GREY, a, regular, Paint.Align.LEFT)
        for ((i, name) in listOf("L", "R", "C").withIndex()) {
            val level = earbuds.battery[i]
            val x = right - (15 + 36 * (2 - i)) * dp
            drawRing(canvas, x, mid - 8 * dp, 13 * dp, 2.8f * dp, level, WHITE, a)
            drawText(canvas, name, x, mid - 4 * dp, 11f, 99 * dp, WHITE, a, bold)
            drawText(canvas, level?.let { "$it%" } ?: "–", x, mid + 25 * dp, 11f, 99 * dp, WHITE, a, bold)
        }
    }

    private fun drawControls(canvas: Canvas, a: Float) {
        val ink = if (earbuds.noisePending) a * .5f else a
        drawTrack(canvas, noise(0), a)
        for (i in 0..1) {
            val on = earbuds.anc.value == (i == 0)
            drawSegment(canvas, noise(i), if (i == 0) "Noise cancellation" else "Off", on, WHITE, BLACK, a, ink)
        }
        if (showsLevels) {
            drawTrack(canvas, level(0), a)
            for (i in 0..4) drawSegment(canvas, level(i), "${i + 1}", earbuds.level.value == i + 1, RAISED, WHITE, a, ink)
        }
        for ((i, tile) in tiles.withIndex()) {
            val (name, setting) = tile
            val on = setting.value == true
            val b = tile(i)
            val room = b.width() - 14 * dp
            val alpha = if (setting.pending) a * .5f else a
            paint(if (on) WHITE else CARD, a)
            canvas.drawRoundRect(b, 16 * dp, 16 * dp, fill)
            val state = when (setting.value) { true -> "On"; false -> "Off"; null -> "–" }
            drawText(canvas, name, b.centerX(), b.top + 25 * dp, 12.5f, room, if (on) BLACK else WHITE, alpha, bold)
            drawText(canvas, state, b.centerX(), b.top + 42 * dp, 11.5f, room, if (on) 0xFF55555A.toInt() else GREY, alpha)
        }
    }

    private fun drawTrack(canvas: Canvas, row: RectF, a: Float) {
        paint(CARD, a)
        canvas.drawRoundRect(left, row.top, right, row.bottom, row.height() / 2, row.height() / 2, fill)
    }

    private fun drawSegment(canvas: Canvas, b: RectF, name: String, on: Boolean, pill: Int, pillInk: Int, a: Float, inkAlpha: Float) {
        if (on) {
            val gap = 3 * dp
            paint(pill, a)
            canvas.drawRoundRect(b.left + gap, b.top + gap, b.right - gap, b.bottom - gap, b.height() / 2, b.height() / 2, fill)
        }
        drawText(canvas, name, b.centerX(), b.centerY() + 4.7f * dp, 13f, b.width() - 16 * dp,
            if (on) pillInk else GREY, inkAlpha, if (on) bold else regular)
    }

    private fun paint(color: Int, a: Float) {
        fill.color = color
        fill.alpha = (255 * a).roundToInt()
    }

    // Shrinks the text if it is wider than `room`.
    private fun drawText(
        canvas: Canvas, s: String, x: Float, y: Float, size: Float, room: Float, color: Int, a: Float,
        face: Typeface = regular, align: Paint.Align = Paint.Align.CENTER,
    ) {
        text.typeface = face
        text.textSize = size * dp
        val wide = text.measureText(s)
        if (wide > room) text.textSize = size * dp * room / wide
        text.textAlign = align
        text.color = color
        text.alpha = (255 * a).roundToInt()
        canvas.drawText(s, x, y, text)
    }

    private fun drawRing(canvas: Canvas, x: Float, y: Float, r: Float, thickness: Float, level: Int?, color: Int, a: Float) {
        stroke.strokeWidth = thickness
        stroke.color = RAISED
        stroke.alpha = (255 * a).roundToInt()
        canvas.drawCircle(x, y, r, stroke)
        if (level == null) return
        stroke.color = if (level <= LOW_BATTERY) RED else color
        stroke.alpha = (255 * a).roundToInt()
        canvas.drawArc(x - r, y - r, x + r, y + r, -90f, 3.6f * level, false, stroke)
    }

    private fun drawBuds(canvas: Canvas, x: Float, y: Float, size: Float, a: Float) {
        paint(WHITE, a)
        val u = size / 14
        for (side in intArrayOf(-1, 1)) {
            canvas.drawCircle(x + side * 4.2f * u, y - 3 * u, 3 * u, fill)
            val stem = x + side * 2.6f * u
            canvas.drawRoundRect(stem - 1.2f * u, y - 4 * u, stem + 1.2f * u, y + 7 * u, 1.2f * u, 1.2f * u, fill)
        }
    }

    private fun describe() {
        val levels = listOf("left", "right", "case").zip(earbuds.battery).mapNotNull { (name, level) -> level?.let { "$name $it%" } }
        val description = (listOf("SOUNDPEATS Air5") + levels).joinToString(", ")
        if (contentDescription != description) contentDescription = description
    }

    private companion object {
        const val LOCKED_IDLE_MS = 10_000L
    }
}
