package vn.wafu.mobile.recorder

import kotlin.math.hypot

/**
 * Turns live multi-touch into editable macro steps:
 *   RAW DOWN <pointerId> <x 0..1> <y 0..1>
 *   RAW MOVE <pointerId> <x> <y>
 *   RAW UP   <pointerId> <x> <y>
 *   WAIT <ms>
 * Coordinates are normalized so a recording survives resolution changes
 * with the same aspect ratio. The floating button is hidden by the UI
 * before recording starts, so it can never be recorded by accident.
 */
class MacroRecorder {
    private data class Event(val atMs: Long, val step: String)

    private val events = mutableListOf<Event>()
    private val held = linkedSetOf<Int>()
    private val lastMove = mutableMapOf<Int, Triple<Long, Float, Float>>()
    private var startedAt: Long? = null

    val stepCount: Int get() = events.size
    val isRecording: Boolean get() = startedAt != null

    fun start(nowMs: Long) {
        events.clear()
        held.clear()
        lastMove.clear()
        startedAt = nowMs
    }

    /** op: 0=DOWN, 1=UP, 2=MOVE (same wire codes as the input engine). */
    fun record(op: Int, pointerId: Int, nx: Float, ny: Float, nowMs: Long) {
        val start = startedAt ?: return
        require(pointerId in 0..9)
        val x = nx.coerceIn(0f, 1f)
        val y = ny.coerceIn(0f, 1f)
        when (op) {
            0 -> if (!held.add(pointerId)) return
            1 -> if (!held.remove(pointerId)) return
            2 -> {
                if (pointerId !in held) return
                val last = lastMove[pointerId]
                if (last != null && nowMs - last.first < 12 &&
                    hypot(x - last.second, y - last.third) < 0.01f
                ) return
                lastMove[pointerId] = Triple(nowMs, x, y)
            }
            else -> return
        }
        val name = when (op) { 0 -> "DOWN"; 1 -> "UP"; else -> "MOVE" }
        events += Event(nowMs - start, "RAW $name $pointerId ${fmt(x)} ${fmt(y)}")
    }

    /** Final steps; pointers still held get a closing UP so playback is balanced. */
    fun finish(nowMs: Long): List<String> {
        val start = startedAt ?: return emptyList()
        for (id in held.toList()) {
            val last = events.lastOrNull { it.step.startsWith("RAW ") && it.step.split(' ')[2].toIntOrNull() == id }
            val xy = last?.step?.split(' ')?.takeLast(2)?.joinToString(" ") ?: "0.5000 0.5000"
            events += Event(nowMs - start, "RAW UP $id $xy")
        }
        held.clear()
        startedAt = null
        val steps = mutableListOf<String>()
        var at = 0L
        for (e in events) {
            val delta = (e.atMs - at).coerceIn(0, 60000)
            if (delta > 0) steps += "WAIT $delta"
            at = e.atMs
            steps += e.step
        }
        return steps
    }

    fun cancel() {
        startedAt = null
        events.clear()
        held.clear()
    }

    private fun fmt(v: Float) = String.format(java.util.Locale.US, "%.4f", v)
}
