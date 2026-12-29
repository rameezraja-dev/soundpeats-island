package com.soundpeatsmac.android

import android.content.Context
import android.os.Handler
import android.os.Looper

/**
 * The one connection to the earbuds, shared by the app and the island. It is
 * open while either needs it, so with the island off and the app closed other
 * earbud apps can use them. Main thread only.
 */
class Buds private constructor(private val context: Context) : EarbudLink.Listener {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val main = Handler(Looper.getMainLooper())
    private val users = mutableSetOf<Runnable>()
    private val watchers = mutableSetOf<Any>()
    private val release = Runnable { release() }
    private var link: EarbudLink? = null

    private val scheduler = object : Scheduler {
        override fun after(ms: Long, task: () -> Unit) = Any().also { main.postDelayed(task, it, ms) }
        override fun cancel(timer: Any?) { if (timer != null) main.removeCallbacksAndMessages(timer) }
    }

    val earbuds = Earbuds(scheduler, { link?.write(it) }, ::changed)

    /** The Air5 are connected to this phone, even if the control channel isn't open yet. */
    var present = false
        private set

    val status get() = when {
        !present -> "Not connected"
        earbuds.connected -> "Connected"
        (link?.failures ?: 0) < 2 -> "Connecting…"
        else -> "Close other earbud apps"
    }

    var islandEnabled: Boolean
        get() = prefs.getBoolean("island", true)
        set(on) {
            prefs.edit().putBoolean("island", on).apply()
            IslandService.running?.update()
            changed()
        }

    /** Keeps the connection open and runs `listener` after every change. */
    fun use(listener: Runnable) {
        main.removeCallbacks(release)
        users += listener
        connect()
    }

    fun leave(listener: Runnable) {
        users -= listener
        if (users.isEmpty()) main.postDelayed(release, RELEASE_MS)
    }

    /** Also called once Bluetooth has been allowed. */
    fun connect() {
        if (link != null || users.isEmpty() || !EarbudLink.allowed(context)) return
        link = EarbudLink(context, this).also { it.start() }
    }

    private fun release() {
        if (users.isNotEmpty()) return
        link?.stop()
        link = null
    }

    /** Battery is checked more often while someone is looking. */
    fun watch(who: Any, on: Boolean) {
        if (on) watchers += who else watchers -= who
        earbuds.watch(watchers.isNotEmpty())
        if (on) link?.retry()
    }

    fun changed() = users.toList().forEach { it.run() }

    override fun onPresent(present: Boolean) { this.present = present; changed() }
    override fun onOpened() = earbuds.onConnected()
    override fun onClosed() = earbuds.onDisconnected()
    override fun onData(data: ByteArray) = earbuds.onData(data)

    companion object {
        private const val RELEASE_MS = 3000L // long enough to hand over between the two
        private var instance: Buds? = null

        fun get(context: Context) = instance ?: Buds(context.applicationContext).also { instance = it }
    }
}
