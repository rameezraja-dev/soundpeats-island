package com.soundpeatsmac.android

import android.Manifest
import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.max
import kotlin.math.roundToInt

/** Battery, every earbud setting and the island switch, in the island's style. */
class MainActivity : Activity() {
    private val refresh = Runnable { refresh() }
    private val buds by lazy { Buds.get(this) }
    private val earbuds get() = buds.earbuds
    private val dp by lazy { resources.displayMetrics.density }
    private var asked = false

    private lateinit var status: TextView
    private lateinit var setup: View
    private lateinit var setupText: TextView
    private lateinit var setupButton: TextView
    private lateinit var controls: View
    private lateinit var rings: List<RingView>
    private lateinit var noise: List<TextView>
    private lateinit var intensity: View
    private lateinit var levels: List<TextView>
    private lateinit var gameMode: SwitchRow
    private lateinit var touchLock: SwitchRow
    private lateinit var dual: SwitchRow
    private lateinit var firmware: TextView
    private lateinit var island: SwitchRow

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        status = text("", 15, GREY)
        setup = setupCard()
        controls = controls()
        island = SwitchRow(this, "Enable island", ::toggleIsland)

        val page = column().apply {
            addView(text("SOUNDPEATS Air5", 28, WHITE, bold = true))
            addView(status, below(2))
            addView(setup, below(20))
            addView(controls, below(20))
            addView(heading("Island"), below(24))
            addView(rows(island), below(10))
        }
        window.setDecorFitsSystemWindows(false)
        setContentView(ScrollView(this).apply {
            clipToPadding = false
            isVerticalScrollBarEnabled = false
            addView(page)
            setOnApplyWindowInsetsListener { v, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                // Centred and no wider than a phone on large screens.
                val side = max(px(20), (windowManager.currentWindowMetrics.bounds.width() - px(560)) / 2)
                v.setPadding(max(side, bars.left), bars.top + px(28), max(side, bars.right), bars.bottom + px(28))
                WindowInsets.CONSUMED
            }
        })
    }

    override fun onStart() {
        super.onStart()
        buds.use(refresh)
        buds.watch(this, true)
        refresh()
    }

    override fun onStop() {
        super.onStop()
        buds.watch(this, false)
        buds.leave(refresh)
    }

    // Also covers permissions changed in Settings.
    override fun onWindowFocusChanged(focused: Boolean) {
        super.onWindowFocusChanged(focused)
        if (focused) { buds.connect(); refresh() }
    }

    override fun onRequestPermissionsResult(code: Int, names: Array<out String>, results: IntArray) {
        buds.connect()
        refresh()
    }

    // ---- Content ----

    private fun setupCard(): View {
        setupText = text("", 15, WHITE)
        setupButton = button("", ::setUp).also { select(it, true, WHITE) }
        return card().apply {
            addView(setupText)
            addView(setupButton, below(14, px(48)))
        }
    }

    private fun controls(): View {
        rings = listOf("Left", "Right", "Case").map { RingView(this, it) }
        val battery = card().apply {
            orientation = LinearLayout.HORIZONTAL
            rings.forEach { addView(it, LinearLayout.LayoutParams(0, px(116), 1f)) }
        }

        noise = listOf(
            button("Noise cancellation") { tapped(earbuds.setAnc(true)) },
            button("Off") { tapped(earbuds.setAnc(false)) },
        )
        levels = (1..5).map { level ->
            button("$level") { tapped(earbuds.setLevel(level)) }.apply { contentDescription = "Intensity $level" }
        }
        intensity = column().apply {
            addView(text("Intensity", 13, GREY))
            addView(segments(levels), below(8))
        }
        val noiseControl = card().apply {
            addView(segments(noise, 1.5f))
            addView(intensity, below(16))
        }

        gameMode = SwitchRow(this, "Game mode") { tapped(earbuds.toggle(earbuds.gameMode)) }
        touchLock = SwitchRow(this, "Touch lock") { tapped(earbuds.toggle(earbuds.touchLock)) }
        dual = SwitchRow(this, "Dual connection") { tapped(earbuds.toggle(earbuds.dual)) }
        dual.detail = "Turning this off can disconnect the earbuds."
        firmware = text("", 13, GREY)
        val version = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(px(18), px(8), px(18), px(8))
            minimumHeight = px(56)
            addView(text("Firmware", 16, WHITE), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
            addView(firmware)
        }

        return column().apply {
            addView(battery)
            addView(heading("Noise control"), below(24))
            addView(noiseControl, below(10))
            addView(heading("Settings"), below(24))
            addView(rows(gameMode, touchLock, dual, version), below(10))
        }
    }

    // ---- State ----

    private fun refresh() {
        val allowed = EarbudLink.allowed(this)
        val connected = allowed && earbuds.connected
        status.text = if (allowed) buds.status else "Bluetooth isn't allowed yet"
        controls.show(connected)
        setup.show(!allowed || !buds.present)
        setupText.text = if (allowed) "Connect your SOUNDPEATS Air5 to this phone to get started."
            else "Allow Bluetooth so the app can read the battery and change settings on your earbuds."
        setupButton.text = if (allowed) "Open Bluetooth settings" else "Allow Bluetooth"

        rings.forEachIndexed { i, ring -> ring.level = earbuds.battery[i] }
        val anc = earbuds.anc.value
        noise.forEachIndexed { i, segment -> select(segment, anc == (i == 0), WHITE) }
        levels.forEachIndexed { i, segment -> select(segment, earbuds.level.value == i + 1, RAISED) }
        (noise + levels).forEach { it.alpha = if (earbuds.noisePending) .5f else 1f }
        intensity.show(anc == true)
        gameMode.set(earbuds.gameMode)
        touchLock.set(earbuds.touchLock)
        dual.set(earbuds.dual)
        firmware.text = earbuds.firmware ?: "–"

        val permitted = islandPermitted()
        island.set(permitted && buds.islandEnabled)
        island.detail = if (permitted) "Shows battery and controls around the camera while the earbuds are connected."
            else "Shows battery and controls around the camera. Turn on Soundpeats Island in Accessibility to allow it. It can't read your screen."
    }

    private fun islandPermitted(): Boolean {
        if (IslandService.running != null) return true
        val service = ComponentName(this, IslandService::class.java)
        val enabled = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
        return enabled.orEmpty().split(':').any { ComponentName.unflattenFromString(it) == service }
    }

    private fun toggleIsland() {
        if (islandPermitted()) { buds.islandEnabled = !buds.islandEnabled; return }
        buds.islandEnabled = true // shows as soon as it is allowed
        startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
    }

    private fun setUp() {
        val permission = Manifest.permission.BLUETOOTH_CONNECT
        when {
            EarbudLink.allowed(this) -> startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
            // After two refusals Android stops asking, so go to the app's own page.
            asked && !shouldShowRequestPermissionRationale(permission) -> startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
            else -> {
                asked = true
                requestPermissions(arrayOf(permission), 1)
            }
        }
    }

    private fun tapped(changed: Boolean) {
        if (changed) window.decorView.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
    }

    // ---- Building blocks ----

    private fun px(value: Int) = (value * dp).roundToInt()

    private fun View.show(on: Boolean) { visibility = if (on) View.VISIBLE else View.GONE }

    private fun column() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

    private fun card() = column().apply {
        background = round(CARD, 24)
        clipToOutline = true
        setPadding(px(16), px(16), px(16), px(16))
    }

    private fun rows(vararg rows: View) = card().apply {
        setPadding(0, px(6), 0, px(6))
        rows.forEach(::addView)
    }

    private fun round(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = radius * dp
    }

    private fun text(s: String, size: Int, color: Int, bold: Boolean = false) = TextView(this).apply {
        text = s
        textSize = size.toFloat()
        setTextColor(color)
        typeface = Typeface.create("sans-serif", if (bold) Typeface.BOLD else Typeface.NORMAL)
    }

    private fun heading(s: String) = text(s, 14, GREY, bold = true).apply {
        setPadding(px(4), 0, 0, 0)
        isAccessibilityHeading = true
    }

    private fun below(gap: Int, height: Int = WRAP_CONTENT) =
        LinearLayout.LayoutParams(MATCH_PARENT, height).apply { topMargin = px(gap) }

    private fun button(s: String, action: () -> Unit) = text(s, 15, WHITE, bold = true).apply {
        gravity = Gravity.CENTER
        maxLines = 1
        setOnClickListener { action() }
    }

    private fun segments(items: List<View>, firstWeight: Float = 1f) = LinearLayout(this).apply {
        background = round(BACKGROUND, 28)
        setPadding(px(4), px(4), px(4), px(4))
        items.forEachIndexed { i, item -> addView(item, LinearLayout.LayoutParams(0, px(48), if (i == 0) firstWeight else 1f)) }
    }

    private fun select(segment: TextView, on: Boolean, color: Int) {
        segment.background = if (on) round(color, 24) else null
        segment.setTextColor(if (!on) GREY else if (color == WHITE) BLACK else WHITE)
        segment.isSelected = on
    }
}
