package vn.wafu.mobile.timing

import android.os.SystemClock
import java.util.concurrent.locks.LockSupport
import kotlin.math.ceil
import vn.wafu.mobile.macro.Timeline

/**
 * Monotonic deadline clock. Every wait targets an absolute deadline
 * (start + offset), so a late step never pushes later steps later:
 * timing error does not accumulate across a combo.
 */
class TimingEngine(
    private val touchHandler: (key: String, down: Boolean) -> Unit,
    private val rawHandler: (op: Int, pointerId: Int, x: Float, y: Float) -> Unit,
) : Timeline {
    private val zero = SystemClock.elapsedRealtimeNanos()

    override fun now(): Double = (SystemClock.elapsedRealtimeNanos() - zero) / 1e9

    fun checkActive() {
        if (Thread.currentThread().isInterrupted) throw InterruptedException()
    }

    override fun until(seconds: Double) {
        while (true) {
            checkActive()
            val left = ((seconds - now()) * 1e9).toLong()
            if (left <= 0) return
            // Park for the bulk, spin the last ~180us for a tight deadline.
            if (left > 400_000) LockSupport.parkNanos(left - 180_000)
        }
    }

    override fun touch(key: String, down: Boolean) {
        checkActive()
        touchHandler(key, down)
    }

    override fun raw(op: Int, pointerId: Int, x: Float, y: Float) {
        checkActive()
        rawHandler(op, pointerId, x, y)
    }
}

/** Latency statistics for the timing benchmark. Values are milliseconds. */
data class TimingStats(
    val success: Int,
    val missed: Int,
    val p50: Double?,
    val p95: Double?,
    val p99: Double?,
    val maxDeviationMs: Double?,
) {
    companion object {
        fun percentile(sorted: List<Double>, p: Double): Double? {
            if (sorted.isEmpty()) return null
            val idx = (ceil(sorted.size * p).toInt() - 1).coerceIn(0, sorted.lastIndex)
            return sorted[idx]
        }

        fun from(latenciesMs: Collection<Double>, expected: Int): TimingStats {
            val sorted = latenciesMs.sorted()
            return TimingStats(
                success = sorted.size,
                missed = (expected - sorted.size).coerceAtLeast(0),
                p50 = percentile(sorted, 0.50),
                p95 = percentile(sorted, 0.95),
                p99 = percentile(sorted, 0.99),
                maxDeviationMs = sorted.maxOrNull(),
            )
        }
    }
}
