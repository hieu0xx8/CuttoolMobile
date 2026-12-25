package vn.wafu.mobile.macro

import android.graphics.PointF
import android.os.Handler
import vn.wafu.mobile.input.InputEngine
import vn.wafu.mobile.shizuku.ShizukuManager
import vn.wafu.mobile.timing.TimingEngine

/**
 * Runs exactly one macro at a time on a dedicated timing thread.
 * A second start while one is running is refused, never overlapped.
 * Stopping interrupts the thread; the finally block always releases
 * every held pointer through the input service.
 */
class MacroEngine(
    private val shizuku: ShizukuManager,
    private val ui: Handler,
) {
    @Volatile private var worker: Thread? = null
    val running: Boolean get() = worker != null

    @Synchronized
    fun stop() {
        worker?.interrupt()
    }

    @Synchronized
    fun play(
        uid: Int,
        points: Map<String, PointF>,
        width: Int,
        height: Int,
        job: (Timeline) -> Unit,
        done: (String) -> Unit,
    ): Boolean {
        val port = shizuku.port ?: error("Hãy kết nối Shizuku")
        if (worker != null) return false
        worker = Thread(
            {
                var result = "Hoàn tất"
                val input = InputEngine(port)
                try {
                    input.begin(uid)
                    val clock = TimingEngine(
                        touchHandler = { key, down -> input.sendKey(key, down, points) },
                        rawHandler = { op, id, x, y -> input.sendRaw(op, id, x, y, width, height) },
                    )
                    job(clock)
                } catch (_: InterruptedException) {
                    result = "Đã dừng"
                } catch (e: Exception) {
                    result = "Lỗi cảm ứng · " + (e.message ?: e.toString())
                } finally {
                    Thread.interrupted()
                    runCatching { input.finish() }
                        .onFailure { result += " · Không xác nhận được giải phóng chạm" }
                    synchronized(this) { worker = null }
                    ui.post { done(result) }
                }
            },
            "MacroMonileTiming",
        ).also { it.start() }
        return true
    }
}
