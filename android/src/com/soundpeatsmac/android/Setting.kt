package com.soundpeatsmac.android

/**
 * A setting change that isn't final until the earbuds confirm it. They may keep
 * reporting the old value for a moment, so while a change is pending, other
 * values are ignored and the setting is read again. A write is never repeated.
 */
class Setting<T : Any>(
    val command: Int,
    private val scheduler: Scheduler,
    private val read: () -> Unit,
    private val changed: () -> Unit,
) {
    private var confirmed: T? = null
    private var target: T? = null
    private var readTimer: Any? = null
    private var timeoutTimer: Any? = null

    /** What to show: the requested value while pending, null when never reported. */
    val value get() = target ?: confirmed
    val pending get() = target != null

    fun begin(value: T) {
        target = value
        scheduleRead(FIRST_READ_MS)
        scheduler.cancel(timeoutTimer)
        timeoutTimer = scheduler.after(TIMEOUT_MS) {
            stop() // back to what the earbuds last reported
            changed()
            read()
        }
        changed()
    }

    fun report(value: T?) {
        if (value == null) return
        confirmed = value
        if (pending) {
            if (value != target) return scheduleRead(RETRY_MS) // still switching
            stop()
        }
        changed()
    }

    fun reset() {
        stop()
        confirmed = null
    }

    private fun stop() {
        target = null
        scheduler.cancel(readTimer)
        scheduler.cancel(timeoutTimer)
    }

    private fun scheduleRead(delay: Long) {
        scheduler.cancel(readTimer)
        readTimer = scheduler.after(delay, read)
    }

    private companion object {
        const val FIRST_READ_MS = 400L
        const val RETRY_MS = 500L
        const val TIMEOUT_MS = 10_000L // usually 2 s, but an Air5 has taken over 7
    }
}
