package vn.wafu.mobile

import org.junit.Assert.*
import org.junit.Test
import vn.wafu.mobile.macro.Mavuika
import vn.wafu.mobile.macro.Skirk
import vn.wafu.mobile.recorder.MacroRecorder
import vn.wafu.mobile.timing.TimingStats

class EngineTest {
    @Test fun skirkABIndependent() {
        val a = Skirk.presets.getValue(Skirk.eqa120)
        val b = Skirk.presets.getValue(Skirk.ea120)
        assertTrue("A must contain Q step", a.any { it == "N2Q" || it == "Q" })
        assertFalse("B must not contain Q step", b.any { it == "N2Q" || it == "Q" })
        assertNotEquals(a, b)
    }

    @Test fun mavuikaPresetsValid() {
        for ((name, steps) in Mavuika.presets) {
            Mavuika.validate(steps)
            assertTrue(name, steps.isNotEmpty())
        }
        assertNotEquals(Mavuika.presets[Mavuika.overload], Mavuika.presets[Mavuika.melt])
    }

    @Test fun recorderProducesBalancedRawSteps() {
        val r = MacroRecorder()
        r.start(1000)
        r.record(0, 0, 0.8f, 0.7f, 1100)
        r.record(0, 1, 0.2f, 0.8f, 1150)
        r.record(2, 1, 0.25f, 0.75f, 1200)
        r.record(1, 0, 0.8f, 0.7f, 1300)
        // pointer 1 left held: finish must close it
        val steps = r.finish(1400)
        Mavuika.validate(steps)
        assertEquals("WAIT 100", steps.first())
        assertTrue(steps.last().startsWith("RAW UP 1 "))
    }

    @Test fun recordedStepsCannotMixWithComboBlocks() {
        try {
            Mavuika.validate(listOf("RAW DOWN 0 0.5000 0.5000", "N2D", "RAW UP 0 0.5000 0.5000"))
            fail("mixing RAW with combo blocks must be rejected")
        } catch (_: IllegalArgumentException) {
        }
    }

    @Test fun timingStatsPercentiles() {
        val stats = TimingStats.from((1..100).map { it.toDouble() }, 105)
        assertEquals(100, stats.success)
        assertEquals(5, stats.missed)
        assertEquals(50.0, stats.p50!!, 0.0)
        assertEquals(95.0, stats.p95!!, 0.0)
        assertEquals(99.0, stats.p99!!, 0.0)
        assertEquals(100.0, stats.maxDeviationMs!!, 0.0)
    }
}
