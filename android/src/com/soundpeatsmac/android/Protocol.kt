package com.soundpeatsmac.android

/**
 * SOUNDPEATS packet framing, as in Soundpeats Mac (web/core/soundpeats-protocol.js).
 *
 * [0] 0xFF, [1] version (4 sending, 3 in replies), [2] flags, [3] payload length,
 * [4..5] vendor 00 0A, [6..7] command (replies set the top bit), [8..] payload.
 */
object Protocol {
    const val BATTERY_LEFT = 0x0306
    const val BATTERY_RIGHT = 0x0307
    const val BATTERY_CASE = 0x0323
    const val FIRMWARE = 0x0309
    const val NOISE_MODE = 0x0310
    const val ANC_LEVEL = 0x0324
    const val GAME_MODE = 0x030e
    const val TOUCH_LOCK = 0x0312
    const val DUAL = 0x0314

    private const val HEADER = 8
    private const val REPLY_BIT = 0x8000

    fun read(command: Int) = frame(command)

    /** Each setting is written with the command after the one that reads it. */
    fun write(command: Int, value: Int) = frame(command + 1, value)

    private fun frame(command: Int, vararg payload: Int): ByteArray =
        intArrayOf(0xff, 4, 0, payload.size, 0, 0x0a, command shr 8, command and 0xff, *payload)
            .map(Int::toByte).toByteArray()

    class Reply(val command: Int, val payload: List<Int>) {
        /** Single values sit in the last byte. */
        private val value get() = payload.lastOrNull()

        /** A bud that is away reads as 0 or out of range. */
        val battery get() = value?.takeIf { it in 1..100 }

        val onOff get() = when (value) { 0 -> false; 1 -> true; else -> null }

        /** One header byte, then text; null when empty. */
        val text get() = payload.drop(1).filter { it != 0 }.map(Int::toChar).joinToString("").trim().ifEmpty { null }

        /** One header byte, then [level, active] pairs. */
        val ancLevel get() = payload.drop(1).chunked(2).firstOrNull { it.size == 2 && it[1] == 1 }?.first()
    }

    /** Turns a byte stream into replies, skipping anything that isn't one. */
    class Parser {
        private val buffer = ArrayList<Int>()

        fun reset() = buffer.clear()

        fun push(chunk: ByteArray): List<Reply> {
            chunk.mapTo(buffer) { it.toInt() and 0xff }
            val replies = mutableListOf<Reply>()
            while (true) {
                val start = buffer.indexOf(0xff)
                if (start < 0) { buffer.clear(); break }
                drop(start)
                if (buffer.size < HEADER) break
                if (buffer[1] !in 3..4 || buffer[4] != 0 || buffer[5] != 0x0a) {
                    drop(1) // not a frame start: resynchronise
                    continue
                }
                val end = HEADER + buffer[3]
                if (buffer.size < end) break
                val command = (buffer[6] shl 8) or buffer[7]
                val payload = buffer.subList(HEADER, end).toList()
                drop(end)
                if (command and REPLY_BIT != 0) replies += Reply(command and REPLY_BIT.inv(), payload)
            }
            return replies
        }

        private fun drop(count: Int) = buffer.subList(0, count).clear()
    }
}
