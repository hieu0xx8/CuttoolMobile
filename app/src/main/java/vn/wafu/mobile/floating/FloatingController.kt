package vn.wafu.mobile.floating

import android.app.*
import android.content.*
import android.content.res.Configuration
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.os.IBinder
import android.provider.Settings
import android.view.*
import android.widget.*
import vn.wafu.mobile.MobileApp
import vn.wafu.mobile.R
import vn.wafu.mobile.combo.ComboManager
import vn.wafu.mobile.data.Profile
import vn.wafu.mobile.macro.Mavuika
import vn.wafu.mobile.macro.Skirk
import vn.wafu.mobile.ui.Field

class FloatingController : Service() {
    companion object {
        const val RECORD_PREFS = "coloros_recording"
        const val RECORD_ENABLED = "enabled"
    }

    private val recordPrefs by lazy { getSharedPreferences(RECORD_PREFS, MODE_PRIVATE) }
    private lateinit var quickKey: TextView
    private val quickPrefs by lazy { getSharedPreferences(ComboManager.PREFS, MODE_PRIVATE) }
    private val quickListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (shown && key == ComboManager.SETTING) refreshQuick(Profile.load(this))
    }

    private var countdown: Runnable? = null
    private var recordingPass = false
    private val recordListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == RECORD_ENABLED && !recordPrefs.getBoolean(RECORD_ENABLED, false)) {
            if (countdown != null || recordingPass) halt()
            if (menu != null) closeMenu()
        }
    }

    private val app
        get() = application as MobileApp

    private val wc by lazy {
        createWindowContext(
            getSystemService(DisplayManager::class.java).getDisplay(0),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            null,
        )
    }
    private val wm
        get() = wc.getSystemService(WindowManager::class.java)

    private lateinit var panel: LinearLayout
    private lateinit var row: LinearLayout
    private lateinit var menuKey: TextView
    private var menu: ScrollView? = null
    private var compactX = 0
    private var compactY = 0
    private lateinit var play: TextView
    private lateinit var lp: WindowManager.LayoutParams
    private var shown = false
    private var busy = false
    private var generation = 0
    private val off =
        object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                halt()
                stopSelf()
            }
        }

    override fun onBind(i: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        recordPrefs.registerOnSharedPreferenceChangeListener(recordListener)
        quickPrefs.registerOnSharedPreferenceChangeListener(quickListener)
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(
                NotificationChannel("macro", "Điều khiển nổi", NotificationManager.IMPORTANCE_LOW)
            )
        val stop =
            PendingIntent.getService(
                this,
                0,
                Intent(this, FloatingController::class.java).setAction("off"),
                PendingIntent.FLAG_IMMUTABLE,
            )
        startForeground(
            1,
            Notification.Builder(this, "macro")
                .setSmallIcon(R.drawable.ic_cut)
                .setContentTitle("CUTTOOL Mobile")
                .setContentText("Nút nổi đang bật")
                .setOngoing(true)
                .addAction(Notification.Action.Builder(null, "Tắt nút nổi", stop).build())
                .build(),
        )
        registerReceiver(off, IntentFilter(Intent.ACTION_SCREEN_OFF), RECEIVER_NOT_EXPORTED)
    }

    override fun onStartCommand(i: Intent?, flags: Int, id: Int): Int {
        if (i?.action == "off" || !Settings.canDrawOverlays(this)) {
            halt()
            stopSelf()
            return START_NOT_STICKY
        }
        halt()
        if (shown) {
            wm.removeView(panel)
            shown = false
        }
        menu = null
        val cfg = Profile.load(this)
        val dp = wc.resources.displayMetrics.density
        val side = (cfg.size * dp).toInt()
        panel =
            LinearLayout(wc).apply {
                orientation = LinearLayout.VERTICAL
                background =
                    GradientDrawable().apply {
                        setColor(0xff183c40.toInt())
                        cornerRadius = 12 * dp
                    }
                alpha = cfg.opacity / 100f
            }
        row = LinearLayout(wc)
        panel.addView(row)
        panel.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, oright, ob ->
            if (r - l != oright - ol || b - t != ob - ot) panel.post { place() }
        }
        fun key(s: String, label: String) =
            TextView(wc).apply {
                text = s
                textSize = 19f
                gravity = Gravity.CENTER
                setTextColor(-1)
                contentDescription = label
                row.addView(this, side, side)
            }
        menuKey = key("☰", "Đổi combo hoặc kéo để di chuyển")
        play = key("▶", "Chạy combo")
        quickKey = key("⇄", "Đổi nhanh combo").apply {
            textSize = 16f
            setOnClickListener {
                val current = Profile.load(this@FloatingController)
                val pair = ComboManager.load(this@FloatingController, current)
                // Safe switch: stop the running combo first, never overlap A/B.
                halt()
                val selected = current.copy(name = pair.next(current.name))
                Profile.save(this@FloatingController, selected)
                refreshQuick(selected)
                app.onControlsChanged?.invoke()
            }
        }
        refreshQuick(cfg)
        menuKey.setOnClickListener { if (menu == null) openMenu() else closeMenu() }
        val prefs = getSharedPreferences("position", 0)
        lp =
            WindowManager.LayoutParams(
                    -2,
                    -2,
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                        WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                        (if (cfg.hiddenInRecording) WindowManager.LayoutParams.FLAG_SECURE else 0),
                    PixelFormat.TRANSLUCENT,
                )
                .apply {
                    gravity = Gravity.LEFT or Gravity.TOP
                    x = prefs.getInt("x", 0)
                    y = prefs.getInt("y", (36 * dp).toInt())
                }
        var sx = 0f
        var sy = 0f
        var ox = 0
        var oy = 0
        val slop = ViewConfiguration.get(wc).scaledTouchSlop
        var dragging = false
        menuKey.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    if (busy || countdown != null) halt()
                    sx = e.rawX
                    sy = e.rawY
                    ox = lp.x
                    oy = lp.y
                    dragging = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - sx
                    val dy = e.rawY - sy
                    if (kotlin.math.hypot(dx, dy) > slop) dragging = true
                    if (dragging && menu == null) {
                        lp.x = ox + dx.toInt()
                        lp.y = oy + dy.toInt()
                        place()
                    }
                }
                MotionEvent.ACTION_UP -> {
                    if (!dragging) v.performClick()
                    else if (menu == null) prefs.edit().putInt("x", lp.x).putInt("y", lp.y).apply()
                }
            }
            true
        }
        if (cfg.hold)
            play.setOnTouchListener { _, e ->
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> if (countdown != null || recordingPass) halt() else start(Profile.load(this))
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> halt()
                }
                true
            }
        else play.setOnClickListener { if (busy || countdown != null) halt() else start(Profile.load(this)) }
        try {
            wm.addView(panel, lp)
            shown = true
            app.overlayShown = true
            app.onControlsChanged?.invoke()
            panel.post { updateOrientation(); place() }
        } catch (e: RuntimeException) {
            tell(e.toString())
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun refreshQuick(profile: Profile) {
        val pair = ComboManager.load(this, profile)
        if (quickKey.parent == null) row.addView(quickKey, play.layoutParams.width, play.layoutParams.height)
        quickKey.visibility = if (menu == null) View.VISIBLE else View.GONE
        quickKey.text = pair.slot(profile.name) + "⇄"
        quickKey.contentDescription = "Đổi sang " + Skirk.caption(pair.next(profile.name))
    }

    private fun openMenu() {
        if (!shown || menu != null) return
        if (busy || countdown != null) halt()
        compactX = lp.x
        compactY = lp.y
        val profile = Profile.load(this)
        val density = wc.resources.displayMetrics.density
        val list = LinearLayout(wc).apply { orientation = LinearLayout.VERTICAL }
        fun item(label: String, click: () -> Unit) {
            list.addView(TextView(wc).apply {
                text = label
                textSize = 15f
                setTextColor(-1)
                gravity = Gravity.CENTER_VERTICAL
                val pad = (12 * density).toInt()
                setPadding(pad, pad / 2, pad, pad / 2)
                minHeight = (44 * density).toInt()
                setOnClickListener { click() }
            }, -1, -2)
        }
        fun select(value: Profile) {
            Profile.save(this, value)
            closeMenu()
            app.onControlsChanged?.invoke()
        }
        if (recordPrefs.getBoolean(RECORD_ENABLED, false))
            item("Ghi ColorOS · Phát 1 lượt sau 8 giây") {
                closeMenu()
                scheduleRecording(profile)
            }
        if (profile.canToggleQ())
            item("Q trong combo: " + if (profile.name in profile.mutedQ) "Tắt" else "Bật") {
                select(profile.toggleQ())
            }
        item("Nhân vật: " + if (profile.isMavuika()) "Mavuika → Skirk" else "Skirk → Mavuika") {
            select(profile.selectCharacter(!profile.isMavuika()))
        }
        profile.characterChoices(profile.isMavuika()).forEach { name ->
            val prefix = if (name == profile.name) "✓  " else ""
            item(prefix + Skirk.caption(name)) { select(profile.copy(name = name)) }
        }
        val scroll = ScrollView(wc).apply { addView(list) }
        menu = scroll
        play.visibility = View.GONE
        quickKey.visibility = View.GONE
        menuKey.text = "×"
        menuKey.contentDescription = "Đóng danh sách combo"
        val bounds = wm.currentWindowMetrics.bounds
        lp.width = minOf((252 * density).toInt(), bounds.width())
        val height = minOf((250 * density).toInt(), (bounds.height() - row.height).coerceAtLeast(1))
        panel.addView(scroll, -1, height)
        lp.x = lp.x.coerceIn(0, (bounds.width() - lp.width).coerceAtLeast(0))
        lp.y = lp.y.coerceIn(0, (bounds.height() - height - row.height).coerceAtLeast(0))
        wm.updateViewLayout(panel, lp)
    }

    private fun closeMenu() {
        val scroll = menu ?: return
        panel.removeView(scroll)
        menu = null
        menuKey.text = "☰"
        menuKey.contentDescription = "Đổi combo hoặc kéo để di chuyển"
        play.visibility = View.VISIBLE
        refreshQuick(Profile.load(this))
        lp.width = WindowManager.LayoutParams.WRAP_CONTENT
        lp.x = compactX
        lp.y = compactY
        wm.updateViewLayout(panel, lp)
    }

    private fun scheduleRecording(profile: Profile) {
        if (!shown || !recordPrefs.getBoolean(RECORD_ENABLED, false)) return
        halt()
        val practice = Field.practice
        val deadline = android.os.SystemClock.uptimeMillis() + 8000
        val tick = object : Runnable {
            override fun run() {
                if (!shown || countdown !== this) return
                if (!recordPrefs.getBoolean(RECORD_ENABLED, false) || Field.practice != practice) {
                    halt()
                    return
                }
                val remaining = deadline - android.os.SystemClock.uptimeMillis()
                if (remaining > 0) {
                    val seconds = (remaining + 999) / 1000
                    play.text = seconds.toString()
                    play.contentDescription = "Còn $seconds giây. Chạm để hủy"
                    app.ui.postDelayed(this, minOf(1000L, remaining))
                } else {
                    countdown = null
                    playbackIcon(false)
                    recordingPass = true
                    start(profile.copy(hold = false, repeat = false))
                    if (!busy) recordingPass = false
                }
            }
        }
        countdown = tick
        tick.run()
    }

    private fun playbackIcon(active: Boolean) {
        if (!::play.isInitialized) return
        play.text = if (active) "■" else "▶"
        play.contentDescription = if (active) "Dừng combo" else "Chạy combo"
    }

    private fun place() {
        if (!shown) return
        val b = wm.currentWindowMetrics.bounds
        lp.x = lp.x.coerceIn(0, maxOf(0, b.width() - panel.width))
        lp.y = lp.y.coerceIn(0, maxOf(0, b.height() - panel.height))
        wm.updateViewLayout(panel, lp)
    }

    private fun tell(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    private fun start(p: Profile) {
        if (busy) return
        try {
            val b = wm.maximumWindowMetrics.bounds
            val recorded = p.isRecorded()
            require(b.width() > b.height()) { "Hãy xoay ngang máy trước khi chạy macro." }
            require(recorded || (p.w == b.width() && p.h == b.height())) {
                "Hãy hiệu chỉnh theo kích thước màn hình hiện tại."
            }
            val pts = p.points.mapValues { (_, v) -> PointF(v.x * (p.w - 1), v.y * (p.h - 1)) }
            val xy = IntArray(2)
            row.getLocationOnScreen(xy)
            val area = Rect(xy[0], xy[1], xy[0] + row.width, xy[1] + row.height)
            require(recorded || pts.values.none { area.contains(it.x.toInt(), it.y.toInt()) }) {
                "Kéo nút nổi ra khỏi sáu điểm chạm"
            }
            val uid =
                if (Field.practice) applicationInfo.uid
                else packageManager.getApplicationInfo(p.game, 0).uid
            val ticket = ++generation
            busy =
                app.play(
                    uid,
                    pts,
                    b.width(),
                    b.height(),
                    { clock ->
                        val engine = Skirk(clock, p.fps, p.linux)
                        val steps = p.steps()
                        Mavuika.validate(steps)
                        do {
                            for (step in steps) {
                                if (Mavuika.isRaw(step)) Mavuika.run(step, clock) else engine.run(step)
                                if (!p.isMavuika() && p.gap > 0) clock.until(clock.now() + p.gap / 1000.0)
                            }
                        } while ((p.hold || p.repeat) && !Thread.currentThread().isInterrupted)
                    },
                ) { msg ->
                    if (shown && ticket == generation) {
                        busy = false
                        recordingPass = false
                        playbackIcon(false)
                        if (!p.hiddenInRecording || msg != "Hoàn tất") tell(msg)
                    }
                }
            if (busy) playbackIcon(true) else tell("Đang kết thúc lượt trước")
        } catch (_: android.content.pm.PackageManager.NameNotFoundException) {
            tell("Không tìm thấy bản game đã chọn")
        } catch (e: Exception) {
            tell(e.message ?: e.toString())
        }
    }

    private fun halt() {
        countdown?.let { app.ui.removeCallbacks(it) }
        countdown = null
        recordingPass = false
        generation++
        if (busy) app.stop()
        busy = false
        playbackIcon(false)
    }

    private fun updateOrientation() {
        if (!shown) return
        val bounds = wm.currentWindowMetrics.bounds
        val hide = Profile.load(this).hidePortrait && bounds.height() > bounds.width()
        panel.visibility = if (hide) View.INVISIBLE else View.VISIBLE
        val flag = WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        lp.flags = if (hide) lp.flags or flag else lp.flags and flag.inv()
        wm.updateViewLayout(panel, lp)
    }

    override fun onConfigurationChanged(c: Configuration) {
        super.onConfigurationChanged(c)
        halt()
        if (shown) {
            closeMenu()
            panel.post { updateOrientation(); place() }
        }
    }

    override fun onDestroy() {
        halt()
        if (shown) {
            shown = false
            wm.removeView(panel)
        }
        app.overlayShown = false
        app.onControlsChanged?.invoke()
        quickPrefs.unregisterOnSharedPreferenceChangeListener(quickListener)
        recordPrefs.unregisterOnSharedPreferenceChangeListener(recordListener)
        unregisterReceiver(off)
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }
}
