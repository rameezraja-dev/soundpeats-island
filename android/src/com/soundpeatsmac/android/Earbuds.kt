package com.soundpeatsmac.android

/** SOUNDPEATS Air5 state, following Soundpeats Mac (web/core/soundpeats-device.js). */
class Earbuds(
    private val scheduler: Scheduler,
    private val send: (ByteArray) -> Unit,
    private val changed: () -> Unit,
) {
    private val parser = Protocol.Parser()
    private val answered = mutableSetOf<Int>()
    private val timers = mutableSetOf<Any>()
    private var poll: Any? = null
    private var watching = false

    var connected = false
        private set
    var firmware: String? = null
        private set

    /** Left, right and case; null when unknown or away. */
    val battery = arrayOfNulls<Int>(3)

    val anc = setting<Boolean>(Protocol.NOISE_MODE)
    val level = setting<Int>(Protocol.ANC_LEVEL) // reported even while noise cancellation is off
    val gameMode = setting<Boolean>(Protocol.GAME_MODE)
    val touchLock = setting<Boolean>(Protocol.TOUCH_LOCK)
    val dual = setting<Boolean>(Protocol.DUAL)

    val noisePending get() = anc.pending || level.pending

    /** The lowest earbud level, or null. */
    val lowest get() = listOfNotNull(battery[0], battery[1]).minOrNull()

    private fun <T : Any> setting(command: Int) = Setting<T>(command, scheduler, { ask(command) }, changed)

    fun onConnected() {
        reset()
        connected = true
        changed()
        read(BATTERY, SETTLE_MS)
        read(SETTINGS, SETTLE_MS + BATTERY.size * GAP_MS)
        // Replies are occasionally dropped: ask once more for whatever is missing.
        later(REREAD_MS) { read((BATTERY + SETTINGS).filter { it !in answered }) }
        schedulePoll()
    }

    fun onDisconnected() {
        if (!connected) return
        reset()
        changed()
    }

    fun onData(chunk: ByteArray) {
        if (!connected) return
        for (reply in parser.push(chunk)) {
            answered += reply.command
            when (reply.command) {
                in BATTERY -> { battery[BATTERY.indexOf(reply.command)] = reply.battery; changed() }
                Protocol.FIRMWARE -> { firmware = reply.text; changed() }
                Protocol.NOISE_MODE -> anc.report(reply.onOff)
                Protocol.ANC_LEVEL -> level.report(reply.ancLevel)
                Protocol.GAME_MODE -> gameMode.report(reply.onOff)
                Protocol.TOUCH_LOCK -> touchLock.report(reply.onOff)
                Protocol.DUAL -> dual.report(reply.onOff)
            }
        }
    }

    /** Someone started or stopped looking at the values. */
    fun watch(on: Boolean) {
        if (watching == on) return
        watching = on
        if (!connected) return
        if (on) read(BATTERY + SETTINGS)
        schedulePoll()
    }

    // These return whether a change was sent.

    fun setAnc(on: Boolean) = !noisePending && change(anc, on, on.toInt())

    fun setLevel(value: Int) = anc.value == true && !noisePending && change(level, value, value)

    fun toggle(setting: Setting<Boolean>): Boolean {
        val on = !(setting.value ?: return false)
        return change(setting, on, on.toInt())
    }

    private fun <T : Any> change(setting: Setting<T>, value: T, code: Int): Boolean {
        if (!connected || setting.pending || value == setting.value) return false
        send(Protocol.write(setting.command, code))
        setting.begin(value)
        return true
    }

    private fun Boolean.toInt() = if (this) 1 else 0

    private fun ask(command: Int) { if (connected) send(Protocol.read(command)) }

    // Staggered so the earbuds aren't flooded.
    private fun read(commands: List<Int>, delay: Long = 0) =
        commands.forEachIndexed { i, command -> later(delay + i * GAP_MS) { ask(command) } }

    // Looks again soon while a level is missing or someone is looking.
    private fun schedulePoll() {
        scheduler.cancel(poll)
        val soon = watching || battery[0] == null || battery[1] == null
        poll = scheduler.after(if (soon) POLL_MS else IDLE_POLL_MS) { read(BATTERY); schedulePoll() }
    }

    private fun later(ms: Long, task: () -> Unit) {
        var timer: Any? = null
        timer = scheduler.after(ms) { timers.remove(timer); task() }
        timers += timer
    }

    private fun reset() {
        connected = false
        firmware = null
        battery.fill(null)
        timers.forEach(scheduler::cancel)
        timers.clear()
        scheduler.cancel(poll)
        parser.reset()
        answered.clear()
        listOf(anc, level, gameMode, touchLock, dual).forEach { it.reset() }
    }

    private companion object {
        const val SETTLE_MS = 600L // requests sent right after the channel opens go unanswered
        const val GAP_MS = 150L
        const val REREAD_MS = 3500L
        const val POLL_MS = 15_000L
        const val IDLE_POLL_MS = 60_000L
        val BATTERY = listOf(Protocol.BATTERY_LEFT, Protocol.BATTERY_RIGHT, Protocol.BATTERY_CASE)
        val SETTINGS = listOf(
            Protocol.NOISE_MODE, Protocol.ANC_LEVEL, Protocol.GAME_MODE, Protocol.TOUCH_LOCK, Protocol.DUAL,
            Protocol.FIRMWARE,
        )
    }
}
