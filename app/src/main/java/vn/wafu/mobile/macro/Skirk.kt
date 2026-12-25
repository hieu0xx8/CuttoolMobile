package vn.wafu.mobile.macro

import kotlin.math.max

interface Timeline {
    fun now(): Double

    fun until(seconds: Double)

    fun touch(key: String, down: Boolean)

    /** Recorded raw touch: op 0=DOWN 1=UP 2=MOVE, normalized coords. */
    fun raw(op: Int, pointerId: Int, x: Float, y: Float) {}
}

class Skirk(val clock: Timeline, val fps: Int, val linux: Boolean) {
    init {
        require(fps in 30..240)
    }

    val frame = 1.0 / fps
    private val ctrl = if (linux) max(frame, .015) else frame

    private fun wait(t: Double) = clock.until(clock.now() + t)

    private fun tap(k: String, d: Double) {
        clock.touch(k, true)
        if (d > 0) wait(d)
        clock.touch(k, false)
    }

    private fun lookup(x: List<Int>, v: List<Double>): Double {
        if (fps <= x.first()) return v.first()
        val hi = x.indexOfFirst { it >= fps }
        if (hi < 0) return v.last()
        val lo = hi - 1
        return v[lo] + (v[hi] - v[lo]) * ((fps - x[lo]).toDouble() / (x[hi] - x[lo]))
    }

    private fun table(a: Double, b: Double, c: Double) =
        lookup(listOf(60, 120, 220), listOf(a, b, c))

    fun run(step: String) {
        if (step.startsWith("WAIT ")) {
            wait(step.substring(5).toInt().also { require(it in 0..60000) } / 1000.0)
            return
        }
        require(step in blocks)
        val start = clock.now()
        fun at(t: Double) = clock.until(start + t)
        fun spam(count: Double, limit: Double, three: Boolean = false) {
            val hold = if (linux) max(frame, .012) else if (three) frame else 0.0
            repeat((count * fps).toInt()) {
                if (clock.now() - start > limit) return
                tap("A", hold)
                wait(if (linux) frame else 2 * frame)
            }
        }
        fun dashWalk() {
            tap("D", ctrl)
            wait(frame)
            tap("W", ctrl)
        }
        when (step) {
            "Q" -> tap("Q", ctrl)
            "C" -> tap("A", chargedHoldSeconds)
            "N3", "N3W" -> {
                // N3 comes from older CUTTOOL Mobile macros (e.g. skirk2):
                // same N3 timing as N3W, without the closing W push.
                spam(.6, .6)
                at(lookup(listOf(30, 60, 100, 120, 220), listOf(1.5, 1.366, 1.34, 1.32, 1.285)))
                if (step == "N3W") tap("W", ctrl)
            }
            "N3D" -> {
                spam(.6, .6, true)
                wait(lookup(listOf(60, 120, 144, 240), listOf(18.0, 20.0, 22.0, 24.0)) * frame)
                tap("D", if (linux) ctrl else 0.0)
            }
            "N2",
            "N2D",
            "N2Q" -> {
                spam(.26, .32)
                if (step == "N2Q") {
                    at(table(.44, .39, .37))
                    tap("Q", ctrl)
                    wait(frame)
                    at(table(1.17, 1.09, 1.07))
                } else {
                    at(table(.44, .40, .37))
                    if (step == "N2D") {
                        dashWalk()
                        at(table(.63, .57, .56))
                    }
                }
            }
            "N2C",
            "N2CD",
            "N2CD_SLOW" -> {
                val slow = step == "N2CD_SLOW" && fps >= 105
                val first = table(.24, .22, .20)
                spam(.2, if (slow) .26 else first)
                at(if (slow) .28 else first + 2 * frame)
                tap("A", chargedHoldSeconds)
                if (step == "N2C") at(table(1.16, 1.12, 1.09))
                else {
                    wait(frame)
                    if (slow) at(.725)
                    dashWalk()
                    wait(frame)
                    at(if (slow) .87 else table(.90, .86, .82))
                }
            }
            "N5",
            "N5D" -> {
                spam(2.0, 2.1)
                at(table(2.22, 2.14, 2.12) + 2 * frame)
                if (step == "N5D") {
                    tap("D", ctrl)
                    wait(frame)
                    at(table(2.41, 2.28, 2.24) + 2 * frame)
                }
            }
            "E" -> {
                for (i in 0 until (.1 * fps).toInt()) {
                    if (clock.now() - start > .1) break
                    tap("E", ctrl)
                    wait(frame)
                }
                wait(.19)
            }
        }
    }

    companion object {
        private const val chargedHoldSeconds = .44

        // Wafu built-in combos (core/runtime.py COMBO_MAP). Step mapping:
        // N2D=skk2as, N2=skk2a, N3W=skk3aw, N3D=skk3as, N2C=skk2az,
        // N2CD=skk2azs, N2CD_SLOW=skk2azs_slow, N2Q=skk2aq, N5D=skk5as,
        // N5=skk5a, E=skke. Timings/interpolation from core/macros.py +
        // core/fps_utils.py; only touch-hold minimums are Android-adapted.
        const val eqa120 = "C0:  Combo Skirk C0 EQA 120fps"
        const val ea120 = "C0:  Combo Skirk C0 EA 120fps"
        const val eqa60 = "C0:  Combo Skirk C0 EQA 60fps"
        const val skirk1 = "skirk1"
        const val skirk2 = "skirk2"

        val blocks = "N3 N3W N3D N2D N2 N2C N2CD N2CD_SLOW N2Q N5D N5 E Q C".split(" ")
        val presets =
            linkedMapOf(
                eqa120 to
                    "E N2D N2D N2Q N2D N2D N3W N2D N2D N3W N2D N2CD_SLOW N2D N3W N2D N2D N3W"
                        .split(" "),
                ea120 to
                    "E N2D N2D N2C N2D N2D N3W N2D N2D N3W N2D N2CD_SLOW N2D N3W N2D N2D N3W"
                        .split(" "),
                eqa60 to
                    "E N2D N2D N2Q N2D N2D N3W N2D N2D N3W N2D N2D N2C N2D N2D N5D".split(" "),
                // User's own macros from an older build, shipped built-in.
                skirk1 to listOf(
                    "E", "N2D", "N2D", "N2Q", "N2D", "N2D", "N3W", "N2D",
                    "N2D", "N3W", "N2D", "N2CD", "N2D", "N3W", "N2D", "N3",
                ),
                skirk2 to listOf(
                    "Q", "WAIT 1700", "E", "N2D", "N2D", "N2C", "N2D", "N2D",
                    "N3W", "N2D", "N2D", "N3W", "N2D", "N2CD", "N2D", "N3W",
                    "N2D", "N3",
                ),
            )

        fun caption(key: String): String =
            when (key) {
                "Q" -> "Q · Nộ riêng"
                "C" -> "C · Trọng kích"
                "N2C" -> "N2C · Đánh 2 → trọng kích"
                "N2CD" -> "N2CD · Đánh 2 → trọng kích → lướt"
                "N2CD_SLOW" -> "N2CD_SLOW · Trọng kích → lướt chậm"
                in presets -> key
                else -> key
            }
    }
}
