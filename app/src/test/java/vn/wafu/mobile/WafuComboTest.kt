package vn.wafu.mobile

import vn.wafu.mobile.macro.Mavuika
import vn.wafu.mobile.macro.Skirk
import vn.wafu.mobile.macro.Timeline

import org.junit.Assert.*
import org.junit.Test

class WafuComboTest {
    private fun play(steps: List<String>): Pair<Double, List<Triple<Double, String, Boolean>>> {
        var t = 0.0
        val trace = mutableListOf<Triple<Double, String, Boolean>>()
        val clock = object : Timeline {
            override fun now() = t
            override fun until(seconds: Double) { t = maxOf(t, seconds) }
            override fun touch(key: String, down: Boolean) { trace += Triple(t, key, down) }
        }
        val engine = Skirk(clock, 120, true)
        for (step in steps) if (Mavuika.isRaw(step)) Mavuika.run(step, clock) else engine.run(step)
        return t to trace
    }

    @Test fun wafuBuiltInsPresent() {
        assertEquals(
            setOf(Skirk.eqa120, Skirk.ea120, Skirk.eqa60, Skirk.skirk1, Skirk.skirk2),
            Skirk.presets.keys,
        )
        assertEquals(setOf(Mavuika.full, Mavuika.overload, Mavuika.melt, Mavuika.arlecchino), Mavuika.presets.keys)
        assertEquals("E N2D N2D N2Q N2D N2D N3W N2D N2D N3W N2D N2CD_SLOW N2D N3W N2D N2D N3W",
            Skirk.presets.getValue(Skirk.eqa120).joinToString(" "))
        assertEquals("E N2D N2D N2C N2D N2D N3W N2D N2D N3W N2D N2CD_SLOW N2D N3W N2D N2D N3W",
            Skirk.presets.getValue(Skirk.ea120).joinToString(" "))
        assertEquals("E N2D N2D N2Q N2D N2D N3W N2D N2D N3W N2D N2D N2C N2D N2D N5D",
            Skirk.presets.getValue(Skirk.eqa60).joinToString(" "))
    }

    @Test fun mavuikaEventTablesExact() {
        val (dur, trace) = play(Mavuika.presets.getValue(Mavuika.full))
        assertEquals(2.160, dur, 1e-9)
        assertEquals(
            listOf(0, 200, 250, 320, 370, 570, 620, 1640),
            trace.map { (it.first * 1000).toInt() },
        )
        assertEquals(listOf("A", "D", "D", "A", "A", "D", "D", "A"), trace.map { it.second })
        val (dur2, trace2) = play(Mavuika.presets.getValue(Mavuika.arlecchino))
        assertEquals(0.960, dur2, 1e-9)
        assertEquals(14, trace2.size)
        assertEquals(listOf("W", "W", "W", "W"), trace2.takeLast(4).map { it.second })
        assertEquals(listOf(840, 880, 920, 960), trace2.takeLast(4).map { (it.first * 1000).toInt() })
    }

    @Test fun beatsValidAndBalanced() {
        for ((name, steps) in Mavuika.beats) {
            Mavuika.validate(listOf(name))
            val (_, trace) = play(listOf(name))
            val held = mutableSetOf<String>()
            for ((_, key, down) in trace) assertTrue("$name $key", if (down) held.add(key) else held.remove(key))
            assertTrue(name, held.isEmpty())
            assertTrue(steps.isNotEmpty())
        }
    }
}
