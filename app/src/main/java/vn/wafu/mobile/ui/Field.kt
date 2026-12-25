package vn.wafu.mobile.ui

import android.graphics.*
import android.os.*
import android.view.*
import android.widget.EditText
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.util.Locale
import kotlin.math.*
import vn.wafu.mobile.MobileApp
import vn.wafu.mobile.data.Profile
import vn.wafu.mobile.data.keys
import vn.wafu.mobile.floating.FloatingController
import vn.wafu.mobile.recorder.MacroRecorder
import vn.wafu.mobile.timing.TimingStats

class Field : AppCompatActivity() {
    companion object {
        @Volatile
        var practice = false
            private set

        @Volatile
        var lastReport = ""
            private set
    }

    val mode
        get() = intent.getStringExtra("mode") ?: "practice"

    private val app
        get() = application as MobileApp

    private lateinit var board: Board
    private lateinit var profile: Profile
    private var photo: Bitmap? = null
    private val picks = linkedMapOf<String, PointF>()
    private val targets = linkedMapOf<String, PointF>()
    private val errors = mutableMapOf<Int, Double>()
    private val lag = mutableMapOf<Int, Double>()
    private val deadlines = LongArray(30)
    private var extra = 0
    private var runId = 0
    private var running = false
    private var finished = false
    private var count = 0
    private var lastChargedMs: Long? = null
    private var peakFingers = 0
    private val activeFingers = linkedMapOf<Int, PointF>()
    private val fingerStarts = mutableMapOf<Int, Long>()
    private var cancelled = 0
    private var last: PointF? = null
    private var note = "Chuẩn bị đo…"
    private val recorder = MacroRecorder()
    private var recordNote = "Chạm để ghi • nút nổi đã ẩn"

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        profile = Profile.load(this)
        window.attributes =
            window.attributes.apply {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            }
        window.setDecorFitsSystemWindows(false)
        if (mode == "cal" && intent.data != null)
            try {
                photo =
                    ImageDecoder.decodeBitmap(
                        ImageDecoder.createSource(contentResolver, intent.data!!)
                    ) { dec, info, _ ->
                        require(info.size.width > info.size.height) {
                            "Chọn ảnh chụp ngang nguyên màn hình"
                        }
                        val scale = min(1.0, 2048.0 / info.size.width)
                        dec.setTargetSize(
                            (info.size.width * scale).roundToInt(),
                            (info.size.height * scale).roundToInt(),
                        )
                    }
            } catch (e: Exception) {
                Toast.makeText(this, e.message, Toast.LENGTH_LONG).show()
                finish()
                return
            }
        board = Board()
        setContentView(board)
        if (mode == "lab") lastReport = ""
    }

    override fun onResume() {
        super.onResume()
        practice = mode == "practice"
    }

    override fun onPause() {
        practice = false
        runId++
        running = false
        app.stop()
        super.onPause()
    }

    override fun onWindowFocusChanged(f: Boolean) {
        super.onWindowFocusChanged(f)
        if (!f || !::board.isInitialized) return
        board.windowInsetsController?.apply {
            systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsets.Type.systemBars())
        }
        if (mode == "lab" && !finished && !running)
            board.postDelayed({ if (hasWindowFocus() && !running && !finished) measure() }, 500)
    }

    override fun onDestroy() {
        photo?.recycle()
        super.onDestroy()
    }

    private fun measure() {
        val w = board.width
        val h = board.height
        if (w <= h || h == 0) {
            note = "Xoay máy ngang rồi chạm để đo."
            board.invalidate()
            return
        }
        val xy = IntArray(2)
        board.getLocationOnScreen(xy)
        targets.clear()
        lag.clear()
        errors.clear()
        extra = 0
        for (i in 0..9) targets["T$i"] =
            PointF(xy[0] + w * (.14f + .18f * (i % 5)), xy[1] + h * (.46f + .28f * (i / 5)))
        val id = ++runId
        running = true
        finished = false
        note = "Benchmark 30 chạm • để tay khỏi màn hình"
        board.invalidate()
        try {
            check(
                app.play(
                    applicationInfo.uid,
                    targets.toMap(),
                    w,
                    h,
                    { clock ->
                        val base = SystemClock.elapsedRealtimeNanos()
                        val t = clock.now()
                        synchronized(deadlines) {
                            for (i in 0..29) deadlines[i] = base + 500000000L + 180000000L * i
                        }
                        for (i in 0..29) {
                            clock.until(t + .5 + .18 * i)
                            clock.touch("T${i % 10}", true)
                            clock.until(t + .52 + .18 * i)
                            clock.touch("T${i % 10}", false)
                        }
                    },
                ) { msg ->
                    board.postDelayed(
                        { if (!isDestroyed && runId == id && running) report(msg) },
                        350,
                    )
                }
            ) {
                "Đang chạy combo khác"
            }
        } catch (e: Exception) {
            report(e.message ?: e.toString())
        }
    }

    private fun report(msg: String) {
        running = false
        finished = true
        fun fmt(v: Double?) = if (v == null) "—" else String.format(Locale.US, "%.1f", v)
        val stats = TimingStats.from(lag.values, 30)
        note =
            "Thành công ${stats.success}/30 • bỏ lỡ ${stats.missed} • dư $extra • P50 ${fmt(stats.p50)} ms • P95 ${fmt(stats.p95)} ms • P99 ${fmt(stats.p99)} ms • lệch lớn nhất ${fmt(stats.maxDeviationMs)} ms / ${fmt(errors.values.maxOrNull())} px"
        lastReport = "$note\n$msg"
        android.util.Log.i("MacroMonileLab", lastReport)
        board.invalidate()
        MaterialAlertDialogBuilder(this)
            .setTitle("Benchmark timing")
            .setMessage(lastReport)
            .setNeutralButton("Sao chép") { _, _ ->
                val details = "${android.os.Build.MODEL} · Android ${android.os.Build.VERSION.RELEASE} · ${android.os.Build.DISPLAY}\n$lastReport"
                getSystemService(android.content.ClipboardManager::class.java)
                    .setPrimaryClip(android.content.ClipData.newPlainText("Macro Monile", details))
                finish()
            }
            .setPositiveButton("Đo lại") { _, _ -> measure() }
            .setNegativeButton("Quay lại") { _, _ -> finish() }
            .show()
    }

    private fun saveRecording() {
        val steps = recorder.finish(android.os.SystemClock.uptimeMillis())
        if (steps.isEmpty()) {
            Toast.makeText(this, "Chưa ghi thao tác nào", Toast.LENGTH_LONG).show()
            return
        }
        val input = EditText(this).apply {
            hint = "Tên macro ghi tay"
            setText("Bản ghi ${steps.size} bước")
            setSingleLine()
        }
        MaterialAlertDialogBuilder(this)
            .setTitle("Lưu bản ghi thành macro?")
            .setMessage("${steps.size} bước (RAW + WAIT). Sửa WAIT/xóa bước trong mục Sửa macro.")
            .setView(input)
            .setPositiveButton("Lưu", null)
            .setNegativeButton("Ghi tiếp", null)
            .show()
            .getButton(-1)
            .setOnClickListener {
                try {
                    val current = Profile.load(this)
                    require(current.custom.size < 80) { "Đã đủ 80 macro tự tạo" }
                    var name = input.text.toString().trim()
                    require(name.isNotEmpty() && name.length <= 48) { "Tên macro tối đa 48 ký tự" }
                    var n = 2
                    val base = name
                    while (name in current.choices()) name = "$base ${n++}"
                    Profile.save(this, current.copy(
                        name = name,
                        custom = current.custom + (name to steps),
                    ))
                    Toast.makeText(this, "Đã lưu macro $name", Toast.LENGTH_LONG).show()
                    finish()
                } catch (ex: Exception) {
                    Toast.makeText(this, ex.message ?: ex.toString(), Toast.LENGTH_LONG).show()
                }
            }
    }

    private inner class Board : View(this@Field) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        fun dp(v: Int) = resources.displayMetrics.density * v

        override fun onDraw(c: Canvas) {
            c.drawColor(0xff102a30.toInt())
            paint.color = -1
            photo?.let { c.drawBitmap(it, null, Rect(0, 0, width, height), paint) }
            fun mark(x: Float, y: Float, s: String) {
                paint.color = 0xff87e6cc.toInt()
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = dp(2)
                c.drawCircle(x, y, dp(12), paint)
                paint.style = Paint.Style.FILL
                paint.textSize = dp(15)
                c.drawText(s, x + dp(14), y, paint)
            }
            val label =
                when (mode) {
                    "record" -> {
                        activeFingers.forEach { (id, p) -> mark(p.x, p.y, "#$id") }
                        "■ Lưu          $recordNote • ${recorder.stepCount} bước          Hủy"
                    }
                    "cal" -> {
                        picks.forEach { (k, p) -> mark(p.x, p.y, k) }
                        if (picks.size < 6)
                            "${picks.size+1}/6  Chạm " + keys.values.elementAt(picks.size)
                        else "Đã đặt đủ điểm"
                    }
                    "lab" -> {
                        val xy = IntArray(2)
                        getLocationOnScreen(xy)
                        targets.forEach { (k, p) -> mark(p.x - xy[0], p.y - xy[1], k.substring(1)) }
                        note
                    }
                    else -> {
                        profile.points.forEach { (k, p) ->
                            mark(p.x * (width - 1), p.y * (height - 1), k)
                        }
                        activeFingers.forEach { (id, p) -> mark(p.x, p.y, "#$id") }
                        "Sân thử • $count lần nhấn • đang giữ ${activeFingers.size} • đỉnh $peakFingers • hủy $cancelled" +
                            (lastChargedMs?.let { "  •  Giữ nút đánh: $it ms" } ?: "  •  Chạy bằng nút nổi")
                    }
                }
            paint.textSize = dp(15)
            paint.color = 0xe0173b40.toInt()
            c.drawRoundRect(
                dp(6),
                dp(4),
                min(width.toFloat(), dp(27) + paint.measureText(label)),
                dp(38),
                dp(9),
                dp(9),
                paint,
            )
            paint.color = -1
            c.drawText(label, dp(13), dp(27), paint)
        }

        override fun onTouchEvent(e: MotionEvent): Boolean {
            if (mode == "record") {
                val topBar = dp(56)
                val i = e.actionIndex
                val id = e.getPointerId(i)
                if (e.getY(i) < topBar && e.actionMasked == MotionEvent.ACTION_UP) {
                    when {
                        e.getX(i) < width * .18f -> saveRecording()
                        e.getX(i) > width * .82f -> { recorder.cancel(); finish() }
                    }
                    return true
                }
                if (e.getY(i) < topBar && e.actionMasked == MotionEvent.ACTION_DOWN) return true
                if (!recorder.isRecording && e.actionMasked == MotionEvent.ACTION_DOWN)
                    recorder.start(e.eventTime)
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                        recorder.record(0, id, e.getX(i) / (width - 1), e.getY(i) / (height - 1), e.eventTime)
                        activeFingers[id] = PointF(e.getX(i), e.getY(i))
                    }
                    MotionEvent.ACTION_MOVE -> for (j in 0 until e.pointerCount) {
                        val pid = e.getPointerId(j)
                        recorder.record(2, pid, e.getX(j) / (width - 1), e.getY(j) / (height - 1), e.eventTime)
                        activeFingers[pid] = PointF(e.getX(j), e.getY(j))
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                        recorder.record(1, id, e.getX(i) / (width - 1), e.getY(i) / (height - 1), e.eventTime)
                        activeFingers.remove(id)
                    }
                    MotionEvent.ACTION_CANCEL -> activeFingers.clear()
                }
                invalidate()
                return true
            }
            if (mode == "practice") {
                val i = e.actionIndex
                val id = e.getPointerId(i)
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                        if (e.actionMasked == MotionEvent.ACTION_DOWN) { activeFingers.clear(); fingerStarts.clear() }
                        activeFingers[id] = PointF(e.getX(i), e.getY(i))
                        fingerStarts[id] = e.eventTime
                        count++
                        peakFingers = max(peakFingers, e.pointerCount)
                    }
                    MotionEvent.ACTION_MOVE -> for (j in 0 until e.pointerCount) {
                        activeFingers[e.getPointerId(j)] = PointF(e.getX(j), e.getY(j))
                    }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                        val attack = profile.points["A"]
                        val held = e.eventTime - (fingerStarts.remove(id) ?: e.eventTime)
                        if (attack != null && hypot(e.getX(i) - attack.x * (width - 1),
                            e.getY(i) - attack.y * (height - 1)) <= dp(12)) lastChargedMs = held
                        activeFingers.remove(id)
                        if (e.actionMasked == MotionEvent.ACTION_UP) { activeFingers.clear(); fingerStarts.clear() }
                    }
                    MotionEvent.ACTION_CANCEL -> { activeFingers.clear(); fingerStarts.clear(); cancelled++ }
                }
                invalidate()
                return true
            }
            if (e.actionMasked != MotionEvent.ACTION_DOWN) return true
            val received = SystemClock.elapsedRealtimeNanos()
            when (mode) {
                "cal" -> {
                    if (picks.size >= 6) return true
                    val img = photo
                    if (
                        img != null &&
                            abs(
                                (img.width.toDouble() / img.height) / (width.toDouble() / height) -
                                    1
                            ) > .003
                    ) {
                        Toast.makeText(
                                context,
                                "Tỉ lệ ảnh khác màn hình. Chọn ảnh gốc chưa cắt.",
                                Toast.LENGTH_LONG,
                            )
                            .show()
                        finish()
                        return true
                    }
                    picks[keys.keys.elementAt(picks.size)] = PointF(e.x, e.y)
                    if (picks.size == 6)
                        MaterialAlertDialogBuilder(this@Field)
                            .setTitle("Lưu 6 điểm chạm?")
                            .setMessage("$width × $height px")
                            .setCancelable(false)
                            .setPositiveButton("Lưu") { _, _ ->
                                Profile.save(
                                    context,
                                    profile.copy(
                                        w = width,
                                        h = height,
                                        points =
                                            picks.mapValues { (_, v) ->
                                                PointF(
                                                    (v.x / (width - 1)).coerceIn(0f, 1f),
                                                    (v.y / (height - 1)).coerceIn(0f, 1f),
                                                )
                                            },
                                    ),
                                )
                                stopService(android.content.Intent(context, FloatingController::class.java))
                                finish()
                            }
                            .setNegativeButton("Đặt lại") { _, _ ->
                                picks.clear()
                                invalidate()
                            }
                            .show()
                }
                "lab" ->
                    if (running && targets.size == 10) {
                        fun dist(i: Int): Double {
                            val p = targets.getValue("T${i % 10}")
                            return hypot((e.rawX - p.x).toDouble(), (e.rawY - p.y).toDouble())
                        }
                        val i = (0..29).filter { idx ->
                            idx !in lag && synchronized(deadlines) { deadlines[idx] } in 1..(received + 2000000L) &&
                                dist(idx) < width * .08
                        }.maxByOrNull { synchronized(deadlines) { deadlines[it] } }
                        if (i != null) {
                            lag[i] = (received - synchronized(deadlines) { deadlines[i] }) / 1e6
                            errors[i] = dist(i)
                        } else extra++
                    } else if (!finished) measure()
                else -> {
                    count++
                    last = PointF(e.x, e.y)
                }
            }
            invalidate()
            return true
        }
    }
}
