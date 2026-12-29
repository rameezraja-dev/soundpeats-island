package com.soundpeatsmac.android

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.os.PowerManager
import android.view.Gravity
import android.view.WindowManager
import android.view.WindowManager.LayoutParams
import android.view.accessibility.AccessibilityEvent

/**
 * Shows the island while the Air5 are connected to this phone. It is an
 * accessibility service only because that is the one kind of window Android
 * draws above the status bar and lets receive taps there.
 */
class IslandService : AccessibilityService() {
    private val refresh = Runnable { refresh() }
    private val windows by lazy { getSystemService(WindowManager::class.java) }
    private val buds by lazy { Buds.get(this) }
    private var island: IslandView? = null

    private val screen = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = place()
    }

    override fun onServiceConnected() {
        if (running === this) return
        running = this
        val filter = IntentFilter(Intent.ACTION_SCREEN_OFF).apply { addAction(Intent.ACTION_SCREEN_ON) }
        registerReceiver(screen, filter, Context.RECEIVER_NOT_EXPORTED)
        update()
        buds.changed()
    }

    override fun onUnbind(intent: Intent?): Boolean {
        if (running === this) {
            running = null
            unregisterReceiver(screen)
            buds.leave(refresh)
            remove()
            buds.changed()
        }
        return super.onUnbind(intent)
    }

    /** The island was enabled or disabled in the app. */
    fun update() {
        if (buds.islandEnabled) buds.use(refresh) else buds.leave(refresh)
        place()
    }

    override fun onConfigurationChanged(config: Configuration) {
        super.onConfigurationChanged(config)
        remove()
        place()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    // Also on the lock screen, so the earbuds can be controlled without unlocking.
    // Hidden while the screen is off, and in landscape, where the camera is at the side.
    private fun place() {
        val show = running === this && buds.islandEnabled && buds.present
            && getSystemService(PowerManager::class.java).isInteractive
            && resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT
        if (!show) return remove()
        if (island != null) return
        val view = IslandView(this, windows.maximumWindowMetrics, buds, ::resize)
        island = view
        windows.addView(view, params(view.closedWidth, view.closedHeight))
    }

    private fun remove() {
        val view = island ?: return
        island = null
        windows.removeViewImmediate(view)
        buds.watch(this, false)
    }

    private fun refresh() {
        place()
        island?.refresh()
    }

    // The window is only as big as the island, so everything around it still gets touches.
    private fun resize(width: Int, height: Int) {
        island?.let { windows.updateViewLayout(it, params(width, height)) }
    }

    private fun params(width: Int, height: Int) = LayoutParams(
        width, height, LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        LayoutParams.FLAG_NOT_FOCUSABLE or LayoutParams.FLAG_NOT_TOUCH_MODAL or
            LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        layoutInDisplayCutoutMode = LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        fitInsetsTypes = 0
        // The view animates itself; otherwise Android also slides the window when its size changes.
        setCanPlayMoveAnimation(false)
        title = "SoundpeatsIsland"
        // Resizing replaces the flags, so carry over what the view asked for.
        if (island?.keepScreenOn == true) flags = flags or LayoutParams.FLAG_KEEP_SCREEN_ON
    }

    companion object {
        var running: IslandService? = null
            private set
    }
}
