package com.soundpeatsmac.android

/** Soundpeats Mac's Air5 tests, with replies as captured from an Air5. Run by build.sh. */
private const val OFF = "ff 03 00 02 00 0a 83 10 00 00"
private const val ON = "ff 03 00 02 00 0a 83 10 00 01"
private const val LEVEL_1 = "ff 03 00 0b 00 0a 83 24 00 01 01 02 00 03 00 04 00 05 00"
private const val LEVEL_3 = "ff 03 00 0b 00 0a 83 24 00 01 00 02 00 03 01 04 00 05 00"

private class Clock : Scheduler {
    private class Timer(val at: Long, val task: () -> Unit)
    private val timers = mutableListOf<Timer>()
    private var now = 0L
    val idle get() = timers.isEmpty()

    override fun after(ms: Long, task: () -> Unit): Any = Timer(now + ms, task).also { timers += it }
    override fun cancel(timer: Any?) { timers.removeAll { it === timer } }

    fun tick(ms: Long) {
        val end = now + ms
        while (true) {
            val next = timers.filter { it.at <= end }.minByOrNull { it.at } ?: break
            timers -= next
            now = next.at
            next.task()
        }
        now = end
    }
}

private class Fixture {
    val clock = Clock()
    val writes = mutableListOf<String>()
    val buds = Earbuds(clock, { writes += hex(it) }, {}).apply { onConnected() }
    fun reply(vararg frames: String) = frames.forEach { buds.onData(bytes(it)) }
}

private fun bytes(hex: String) = hex.split(' ').map { it.toInt(16).toByte() }.toByteArray()
private fun hex(data: ByteArray) = data.joinToString(" ") { "%02x".format(it) }
private fun eq(actual: Any?, expected: Any?) { if (actual != expected) throw AssertionError("expected $expected, got $actual") }

private val tests = mapOf<String, () -> Unit>(
    "replies are framed, even split or after noise" to {
        val parser = Protocol.Parser()
        eq(parser.push(bytes("12 ff ff 03 00 02 00")).size, 0)
        val replies = parser.push(bytes("0a 83 06 00 5a $ON"))
        eq(replies.map { it.command }, listOf(0x0306, 0x0310))
        eq(replies[0].battery, 90)
        eq(hex(Protocol.write(Protocol.NOISE_MODE, 1)), "ff 04 00 01 00 0a 03 11 01")
    },
    "everything is read after connecting, and what is missing again" to {
        with(Fixture()) {
            clock.tick(500); eq(writes.size, 0)
            clock.tick(2000); eq(writes.size, 9)
            eq(writes[0], "ff 04 00 00 00 0a 03 06")
            reply("ff 03 00 02 00 0a 83 06 00 5a", "ff 03 00 02 00 0a 83 07 00 5a", "ff 03 00 02 00 0a 83 23 00 48",
                "ff 03 00 1c 00 0a 83 09 00 51 43 43 33 30 39 31 41 49 52 35 5f 32 30 32 34 31 32 30 35 5f 56 30 2e 33 2e 32",
                "ff 03 00 03 00 0a 83 14 00 00 01")
            eq(buds.battery.toList(), listOf(90, 90, 72)); eq(buds.lowest, 90)
            eq(buds.firmware, "QCC3091AIR5_20241205_V0.3.2"); eq(buds.dual.value, true)
            writes.clear(); clock.tick(3000); eq(writes.size, 4)
        }
    },
    "a bud that reads empty is checked again soon" to {
        with(Fixture()) {
            reply("ff 03 00 02 00 0a 83 07 00 00"); eq(buds.battery[1], null)
            clock.tick(5000); writes.clear(); clock.tick(11000)
            eq(writes.count { it == "ff 04 00 00 00 0a 03 07" }, 1)
            reply("ff 03 00 02 00 0a 83 07 00 64"); eq(buds.battery[1], 100); eq(buds.lowest, 100)
        }
    },
    "noise changes are sent once and wait for the earbuds" to {
        with(Fixture()) {
            reply(OFF, LEVEL_1); eq(buds.setLevel(3), false)
            eq(buds.setAnc(true), true); eq(buds.setAnc(false), false)
            reply(OFF); eq(buds.anc.pending, true); eq(buds.anc.value, true)
            clock.tick(1500); reply(ON); eq(buds.anc.pending, false)
            eq(writes.count { it == "ff 04 00 01 00 0a 03 11 01" }, 1)
            eq(buds.setLevel(3), true); eq(writes.last(), "ff 04 00 01 00 0a 03 25 03")
            reply(LEVEL_3); eq(buds.level.value, 3); eq(buds.noisePending, false)
        }
    },
    "an unconfirmed change goes back" to {
        with(Fixture()) {
            reply(OFF, LEVEL_1); buds.setAnc(true)
            clock.tick(8000); eq(buds.anc.pending, true) // the earbuds can be slow
            clock.tick(2000)
            eq(buds.anc.value, false); eq(buds.anc.pending, false)
            eq(writes.count { it == "ff 04 00 01 00 0a 03 11 01" }, 1)
        }
    },
    "game mode, touch lock and dual connection" to {
        with(Fixture()) {
            eq(buds.toggle(buds.gameMode), false) // not reported yet
            reply("ff 03 00 02 00 0a 83 0e 00 00", "ff 03 00 02 00 0a 83 12 00 00", "ff 03 00 03 00 0a 83 14 00 00 01")
            buds.toggle(buds.gameMode); eq(writes.last(), "ff 04 00 01 00 0a 03 0f 01"); eq(buds.gameMode.pending, true)
            reply("ff 03 00 02 00 0a 83 0e 00 01"); eq(buds.gameMode.pending, false); eq(buds.gameMode.value, true)
            buds.toggle(buds.touchLock); eq(writes.last(), "ff 04 00 01 00 0a 03 13 01")
            buds.toggle(buds.dual); eq(writes.last(), "ff 04 00 01 00 0a 03 15 00")
        }
    },
    "a reconnect starts afresh" to {
        with(Fixture()) {
            reply("ff 03 00 02 00 0a 83 06 00 5a", ON); buds.toggle(buds.anc)
            buds.onDisconnected(); eq(buds.battery[0], null); eq(buds.anc.value, null)
            writes.clear(); clock.tick(120_000); eq(writes.size, 0); eq(clock.idle, true)
            buds.onConnected(); clock.tick(2000); eq(writes.size, 9)
            reply("ff 03 00 02 00 0a 83 06 00 50"); eq(buds.battery[0], 80)
        }
    },
)

fun main() {
    for ((name, test) in tests) try { test() } catch (e: Throwable) { throw AssertionError("Failed: $name", e) }
    println("${tests.size} tests passed")
}
