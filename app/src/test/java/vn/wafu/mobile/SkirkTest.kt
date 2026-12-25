package vn.wafu.mobile

import vn.wafu.mobile.macro.Skirk
import vn.wafu.mobile.macro.Timeline

import java.security.MessageDigest
import org.junit.Assert.*
import org.junit.Test

class SkirkTest {
    @Test
    fun comparePcTraces() {
        val rows = javaClass.getResourceAsStream("/reference.tsv")!!.bufferedReader().readLines()
        assertEquals(286, rows.size)
        for (row in rows) {
            val (mode, rate, step, hash) = row.split('\t')
            var t = 0.0
            val trace = StringBuilder()
            fun stamp() = (t * 1e6 + .5).toLong()
            val clock =
                object : Timeline {
                    override fun now() = t

                    override fun until(seconds: Double) {
                        t = maxOf(t, seconds)
                    }

                    override fun touch(key: String, down: Boolean) {
                        trace.append("${stamp()}:$key:${if(down) 1 else 0}\n")
                    }
                }
            Skirk(clock, rate.toInt(), mode == "Linux").run(step)
            trace.append("${stamp()}:END\n")
            val bytes = MessageDigest.getInstance("SHA-256").digest(trace.toString().toByteArray())
            assertEquals("$mode $rate $step", hash, bytes.joinToString("") { "%02x".format(it) })
        }
    }
}
