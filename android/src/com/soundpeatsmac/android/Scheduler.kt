package com.soundpeatsmac.android

/** Delayed work on the main thread; a fake one drives the tests. */
interface Scheduler {
    fun after(ms: Long, task: () -> Unit): Any
    fun cancel(timer: Any?)
}
