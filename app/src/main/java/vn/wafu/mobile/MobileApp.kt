package vn.wafu.mobile

import android.app.Application
import android.graphics.PointF
import android.os.Handler
import android.os.Looper
import vn.wafu.mobile.macro.MacroEngine
import vn.wafu.mobile.macro.Timeline
import vn.wafu.mobile.shizuku.ShizukuManager

/**
 * Application wiring only: ShizukuManager owns the connection,
 * MacroEngine owns execution. No AccessibilityService, no INTERNET.
 */
class MobileApp : Application() {
    val ui = Handler(Looper.getMainLooper())

    lateinit var shizuku: ShizukuManager
        private set
    private lateinit var engine: MacroEngine

    val status: String get() = shizuku.status
    val connected: Boolean get() = shizuku.connected
    var listener: (() -> Unit)?
        get() = shizuku.listener
        set(value) { shizuku.listener = value }
    var overlayShown = false
    var onControlsChanged: (() -> Unit)? = null

    override fun onCreate() {
        super.onCreate()
        shizuku = ShizukuManager(this, ui) { if (::engine.isInitialized) engine.stop() }
        engine = MacroEngine(shizuku, ui)
        shizuku.start()
    }

    fun connect(ask: Boolean) = shizuku.connect(ask)

    fun stop() = engine.stop()

    val macroRunning: Boolean get() = engine.running

    fun play(
        uid: Int,
        points: Map<String, PointF>,
        width: Int,
        height: Int,
        job: (Timeline) -> Unit,
        done: (String) -> Unit,
    ): Boolean = engine.play(uid, points, width, height, job, done)
}
