package vn.wafu.mobile.ui

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.Gravity
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import vn.wafu.mobile.MobileApp
import vn.wafu.mobile.backup.BackupManager
import vn.wafu.mobile.backup.FullBackup
import vn.wafu.mobile.combo.ComboManager
import vn.wafu.mobile.data.Profile
import vn.wafu.mobile.data.games
import vn.wafu.mobile.floating.FloatingController
import vn.wafu.mobile.macro.Mavuika
import vn.wafu.mobile.macro.Skirk

class Main : AppCompatActivity() {
    private val app
        get() = application as MobileApp

    private var p = Profile()
    private lateinit var body: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var state: TextView

    private fun dp(v: Int) = (resources.displayMetrics.density * v + .5f).toInt()

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    private val photo =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) {
            it?.let { u -> field("cal", u) }
        }
    private val export =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { u ->
            if (u != null)
                try {
                    contentResolver.openOutputStream(u, "wt")!!.bufferedWriter().use {
                        it.write(FullBackup.export(this, Profile.load(this)))
                    }
                    toast("Đã xuất backup đầy đủ")
                } catch (e: Exception) {
                    toast(e.toString())
                }
        }
    private val import =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { u ->
            if (u != null)
                try {
                    val text = requireNotNull(contentResolver.openInputStream(u)) {
                        "Không mở được tệp backup"
                    }.bufferedReader().use { it.readText() }
                    require(text.length <= 1024 * 1024) { "Tệp backup vượt 1 MiB" }
                    val value = FullBackup.import(this, text)
                    MaterialAlertDialogBuilder(this)
                        .setTitle("Khôi phục backup?")
                        .setMessage(
                            "${value.name} · ${value.fps} FPS · ${value.custom.size} chuỗi tự tạo"
                        )
                        .setPositiveButton("Khôi phục") { _, _ -> FullBackup.snapshot(this, Profile.load(this)); save(value) }
                        .setNegativeButton("Huỷ", null)
                        .show()
                } catch (e: Exception) {
                    toast("Không khôi phục được: " + e.message)
                }
        }

    private var pendingMacro: String? = null
    private val exportMacro =
        registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
            val contents = pendingMacro
            pendingMacro = null
            if (uri != null) {
                try {
                    checkNotNull(contents) { "Hãy chọn lại macro cần xuất" }
                    requireNotNull(contentResolver.openOutputStream(uri, "wt")).bufferedWriter().use {
                        it.write(contents)
                    }
                    toast("Đã lưu tệp backup macro")
                } catch (e: Exception) {
                    toast("Xuất macro thất bại: ${e.message}")
                }
            }
        }
    private val importMacro =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                try {
                    val backup = requireNotNull(contentResolver.openInputStream(uri)).use(BackupManager::read)
                    val target = backup.restoreTo(Profile.load(this)).name
                    MaterialAlertDialogBuilder(this)
                        .setTitle("Khôi phục macro?")
                        .setMessage("Thêm “$target” · ${backup.steps.size} bước")
                        .setPositiveButton("Khôi phục") { _, _ ->
                            try {
                                save(backup.restoreTo(Profile.load(this)))
                            } catch (e: Exception) {
                                toast(e.message ?: e.toString())
                            }
                        }
                        .setNegativeButton("Huỷ", null)
                        .show()
                } catch (e: Exception) {
                    toast("Không nhập được macro: ${e.message}")
                }
            }
        }

    override fun onSaveInstanceState(out: Bundle) {
        out.putString("pendingMacro", pendingMacro)
        super.onSaveInstanceState(out)
    }

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        pendingMacro = b?.getString("pendingMacro")
    }

    override fun onResume() {
        super.onResume()
        render()
        app.listener = { refreshConnection() }
        app.onControlsChanged = { render() }
    }

    override fun onPause() {
        app.listener = null
        app.onControlsChanged = null
        super.onPause()
    }

    private fun field(mode: String, u: Uri? = null) {
        startActivity(Intent(this, Field::class.java).putExtra("mode", mode).setData(u))
    }

    private fun save(value: Profile, renamedFrom: String? = null) {
        try {
            val pair = ComboManager.load(this, Profile.load(this))
            Profile.save(this, value)
            val a = if (pair.a == renamedFrom) value.name else pair.a
            val b = if (pair.b == renamedFrom) value.name else pair.b
            val choices = value.choices()
            if (a !in choices || b !in choices || a == b)
                ComboManager.save(this, ComboManager.defaultPair)
            else if (a != pair.a || b != pair.b) ComboManager.save(this, ComboManager(a, b))
            stopService(Intent(this, FloatingController::class.java))
            render()
        } catch (e: Exception) {
            toast(e.message ?: e.toString())
        }
    }

    fun col() = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

    fun label(box: LinearLayout, s: String, sp: Int, bold: Boolean = false) =
        TextView(this).apply {
            text = s
            textSize = sp.toFloat()
            if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(0, dp(4), 0, dp(4))
            box.addView(this)
        }

    fun button(box: LinearLayout, s: String, solid: Boolean = false, fn: () -> Unit): MaterialButton {
        val style =
            if (solid) com.google.android.material.R.attr.materialButtonStyle
            else com.google.android.material.R.attr.materialButtonOutlinedStyle
        return MaterialButton(this, null, style).apply {
            text = s
            isAllCaps = false
            gravity = Gravity.CENTER
            setOnClickListener { fn() }
            box.addView(this, -1, -2)
        }
    }

    fun group(title: String, fn: (LinearLayout) -> Unit) {
        val card = MaterialCardView(this)
        card.radius = dp(20).toFloat()
        card.cardElevation = 0f
        body.addView(card, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(14) })
        val c = col().apply { setPadding(dp(17), dp(12), dp(17), dp(12)) }
        card.addView(c)
        label(c, title, 18, true)
        fn(c)
    }

    private fun choose(title: String, items: List<String>, current: String, caption: (String) -> String = { it }, fn: (String) -> Unit) {
        MaterialAlertDialogBuilder(this)
            .setTitle(title)
            .setSingleChoiceItems(items.map(caption).toTypedArray(), items.indexOf(current)) { d, i ->
                d.dismiss()
                fn(items[i])
            }
            .setNegativeButton("Huỷ", null)
            .show()
    }

    private fun render() {
        p = Profile.load(this)
        val old = if (::scroll.isInitialized) scroll.scrollY else 0
        scroll = ScrollView(this)
        body = col().apply { setPadding(dp(16), dp(20), dp(16), dp(14)) }
        scroll.addView(body)
        setContentView(scroll)
        label(body, "CUTTOOL Mobile 1.0.0", 26, true).setPadding(0, 0, 0, dp(12))
        group("Kết nối") { c ->
            state = label(c, "", 15)
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            c.addView(row)
            fun half(s: String, fn: () -> Unit) {
                row.addView(MaterialButton(this).apply {
                    text = s
                    isAllCaps = false
                    gravity = Gravity.CENTER
                    setOnClickListener { fn() }
                }, LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(6) })
            }
            half("Kết nối Shizuku") { app.connect(true) }
            half("Wireless Debugging") { wirelessDebugging() }
            label(c, "Shizuku phải đang chạy (khởi động qua Wireless Debugging) và cấp quyền cho CUTTOOL Mobile. Không dùng trợ năng, không root. Mất Shizuku không mất cấu hình.", 14)
            refreshConnection()
        }
        group("Macro chính") { c ->
            val pair = ComboManager.load(this, p)
            label(c, Skirk.caption(p.name), 22, true)
            label(c, "A · ${Skirk.caption(pair.a)}\nB · ${Skirk.caption(pair.b)}\nChạm nút ${pair.slot(p.name)}⇄ trên nút nổi để đổi A/B ngay trong game.", 14)
            button(
                c,
                if (app.overlayShown) "Tắt macro (nút nổi)" else if (Settings.canDrawOverlays(this)) "Bật macro (nút nổi)" else "Cấp quyền hiển thị nổi",
                true,
            ) {
                when {
                    app.overlayShown -> {
                        app.stop()
                        stopService(Intent(this, FloatingController::class.java))
                    }
                    !Settings.canDrawOverlays(this) ->
                        startActivity(
                            Intent(
                                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                Uri.parse("package:$packageName"),
                            )
                        )
                    !app.connected -> toast("Hãy kết nối Shizuku trước")
                    p.points.isEmpty() && !p.isRecorded() -> toast("Hiệu chỉnh đủ 6 điểm trước")
                    else -> startForegroundService(Intent(this, FloatingController::class.java))
                }
            }
        }
        group("Combo đang chọn") { c ->
            val character = if (p.isRecorded()) "Bản ghi" else if (p.isMavuika()) "Mavuika" else "Skirk"
            button(c, "Nhân vật · $character", true) {
                choose("Chọn nhân vật", listOf("Skirk", "Mavuika"), character) { save(p.selectCharacter(it == "Mavuika")) }
            }
            if (p.name in Mavuika.hints) label(c, Mavuika.hints.getValue(p.name), 15)
            else if (p.name in Skirk.presets || p.name in Mavuika.presets || p.name in p.custom)
                label(c, p.steps().joinToString(" → "), 14)
            if (p.isMavuika()) {
                label(c, "WAIT tính bằng mili giây. Nếu hụt nhịp, chọn Sao chép combo đang chọn rồi chỉnh WAIT theo máy.", 14)
                button(c, "Tùy chọn E / Q trước combo") { mavuikaPrefix() }
            }
            if (p.name in Skirk.presets)
                label(c, "Combo Skirk của Wafu: tự bấm E ở đầu, timing theo FPS trong mục Timing.", 14)
            label(
                c,
                "${p.fps} FPS  ·  ${if(p.linux) "Linux" else "Windows"}  ·  ${if(p.hold) "Giữ để lặp" else if(p.repeat) "Bấm để lặp" else "Chạy một lần"}",
                14,
            )
            button(c, "Chọn combo", true) {
                choose("Chọn combo", p.characterChoices(p.isMavuika()), p.name, Skirk::caption) { save(p.copy(name = it)) }
            }
            if (p.canToggleQ()) {
                val toggle = MaterialSwitch(this).apply {
                    text = "Dùng Q trong combo này"
                    isChecked = p.name !in p.mutedQ
                    setOnCheckedChangeListener { _, _ -> save(p.toggleQ()) }
                }
                c.addView(toggle)
            }
            button(c, "Đổi nhanh A/B (Skirk có Q / không Q)") { quickSettings() }
            button(c, "Tạo macro mới") { editor(newMacro = true) }
            button(c, "Sửa macro / chỉnh WAIT") { editor() }
            button(c, "Sao chép rồi chỉnh WAIT") { editor(true) }
            button(c, "Nhân bản macro đang chọn") { duplicate() }
            if (p.name in p.custom) button(c, "Đổi tên macro") { rename() }
            button(c, "Timing và nút nổi") { timing() }
        }
        group("Điểm chạm") { c ->
            label(
                c,
                if (p.points.isEmpty()) "Chưa đặt tọa độ" else "Đã đặt 6 điểm · ${p.w} × ${p.h}",
                14,
            )
            button(c, "Hiệu chỉnh từ ảnh màn hình") { photo.launch(arrayOf("image/*")) }
            button(c, "Hiệu chỉnh trên nền trống") { field("cal") }
        }
        group("Kiểm tra và chạy") { c ->
            val recordPrefs = getSharedPreferences(FloatingController.RECORD_PREFS, MODE_PRIVATE)
            c.addView(MaterialSwitch(this).apply {
                text = "Hỗ trợ ghi macro ColorOS (thử nghiệm)"
                isChecked = recordPrefs.getBoolean(FloatingController.RECORD_ENABLED, false)
                setOnCheckedChangeListener { _, enabled ->
                    recordPrefs.edit().putBoolean(FloatingController.RECORD_ENABLED, enabled).apply()
                    if (enabled) toast("Mở ☰ trên nút nổi, chọn phát sau 8 giây rồi bật Ghi trong ColorOS.")
                }
            })
            button(c, "Ghi macro cảm ứng") {
                app.stop()
                stopService(Intent(this, FloatingController::class.java))
                field("record")
            }
            button(c, "Benchmark timing (30 chạm)") { field("lab") }
            button(c, "Mở sân thử combo") { field("practice") }

        }
        group("Quản lý macro") { c ->
            label(c, Skirk.caption(p.name), 16, true)
            button(c, "Xuất macro đang chọn") {
                val backup = BackupManager.from(p)
                pendingMacro = backup.json()
                val stem = backup.name.map { if (it.isLetterOrDigit() || it in "-_ ") it else '_' }.joinToString("")
                exportMacro.launch("$stem.macro.json")
            }
            button(c, "Khôi phục macro từ tệp") {
                importMacro.launch(arrayOf("application/json", "text/*", "application/octet-stream"))
            }
            if (p.name in p.custom) button(c, "Xóa macro đang chọn") {
                val target = p.name
                MaterialAlertDialogBuilder(this)
                    .setTitle("Xóa macro “$target”?")
                    .setMessage("Bạn có thể khôi phục macro này từ tệp backup đã xuất.")
                    .setPositiveButton("Xóa") { _, _ ->
                        val current = Profile.load(this)
                        if (target in current.custom) save(current.copy(
                            name = if (current.name == target) (if (current.isMavuika()) Mavuika.full else "N2D") else current.name,
                            custom = current.custom - target,
                            mutedQ = current.mutedQ - target,
                        ))
                    }
                    .setNegativeButton("Huỷ", null)
                    .show()
            }
        }
        group("Cấu hình") { c ->
            val game = games.entries.first { it.value == p.game }.key
            button(c, "Bản game · $game") {
                choose("Chọn bản game", games.keys.toList(), game) {
                    save(p.copy(game = games.getValue(it)))
                }
            }
            button(c, "Xuất backup đầy đủ (macro + A/B + nút nổi)") { export.launch("cuttool-mobile-backup.json") }
            button(c, "Khôi phục backup đầy đủ") {
                import.launch(arrayOf("application/json", "text/*", "application/octet-stream"))
            }
            button(c, "Bản quyền CUTTOOL") {
                MaterialAlertDialogBuilder(this)
                    .setTitle("CUTTOOL · MIT")
                    .setMessage(
                        assets.open("CUTTOOL-LICENSE.txt").bufferedReader().use { it.readText() }
                    )
                    .setPositiveButton("Đóng", null)
                    .show()
            }
        }
        scroll.post { scroll.scrollTo(0, old) }
    }

    private fun wirelessDebugging() {
        val intents = listOf(
            Intent("android.settings.WIRELESS_DEBUGGING_SETTINGS"),
            Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS),
            Intent(Settings.ACTION_SETTINGS),
        )
        for (intent in intents) {
            try {
                startActivity(intent)
                toast("Bật Gỡ lỗi không dây, mở Shizuku chọn Khởi động qua gỡ lỗi không dây, rồi quay lại chạm Kết nối Shizuku")
                return
            } catch (_: Exception) {
            }
        }
        toast("Không mở được cài đặt Wireless Debugging")
    }

    private fun duplicate() {
        val profile = Profile.load(this)
        if (profile.custom.size >= 80) { toast("Đã đủ 80 macro tự tạo"); return }
        var target = profile.name.take(40) + " · Bản sao"
        var n = 2
        while (target in profile.choices()) target = profile.name.take(36) + " · Bản sao ${n++}"
        save(profile.copy(
            name = target,
            custom = profile.custom + (target to profile.originalSteps()),
            mutedQ = if (profile.name in profile.mutedQ) profile.mutedQ + target else profile.mutedQ,
        ))
        toast("Đã nhân bản thành $target")
    }

    private fun rename() {
        val profile = Profile.load(this)
        val box = columns()
        val input = edit(box, "Tên mới", profile.name)
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle("Đổi tên macro").setView(box)
            .setPositiveButton("Lưu", null).setNegativeButton("Huỷ", null).show()
        dialog.getButton(-1).setOnClickListener {
            val k = input.text.toString().trim()
            if (k.isEmpty() || k.length > 48 || (k != profile.name && k in profile.choices())) {
                input.error = "Tên trống, trùng hoặc quá dài"
                return@setOnClickListener
            }
            val custom = profile.custom.toMutableMap()
            val steps = custom.remove(profile.name) ?: return@setOnClickListener
            custom[k] = steps
            val muted = profile.mutedQ.toMutableSet()
            if (muted.remove(profile.name)) muted.add(k)
            save(profile.copy(name = k, custom = custom, mutedQ = muted), profile.name)
            dialog.dismiss()
        }
    }

    private fun quickSettings() {
        val profile = Profile.load(this)
        val previous = ComboManager.load(this, profile)
        var a = previous.a
        var b: String? = previous.b
        val choices = profile.choices()
        val box = columns()
        label(box, "A mặc định Skirk EQA (có Q), B mặc định Skirk EA (không Q). Hai combo độc lập, đổi bằng nút nổi.", 15)
        lateinit var first: MaterialButton
        lateinit var second: MaterialButton
        fun labels() {
            first.text = "A · " + Skirk.caption(a)
            second.text = "B · " + (b?.let(Skirk::caption) ?: "Chọn combo")
        }
        first = button(box, "") {
            choose("Chọn combo A", choices, a, Skirk::caption) {
                a = it
                if (b == a) b = null
                labels()
            }
        }
        second = button(box, "") {
            choose("Chọn combo B", choices.filter { it != a }, b.orEmpty(), Skirk::caption) {
                b = it
                labels()
            }
        }
        labels()
        val builder = MaterialAlertDialogBuilder(this).setTitle("Đổi nhanh A/B").setView(box)
            .setPositiveButton("Lưu", null).setNegativeButton("Huỷ", null)
        val dialog = builder.show()
        dialog.getButton(-1).setOnClickListener {
            val target = b
            if (target == null || target == a) toast("Chọn hai combo khác nhau")
            else {
                ComboManager.save(this, ComboManager(a, target))
                dialog.dismiss()
            }
        }
    }

    private fun refreshConnection() {
        if (::state.isInitialized) state.text = app.status
    }

    private fun columns() = col().apply { setPadding(dp(20), dp(5), dp(20), 0) }

    private fun edit(c: LinearLayout, title: String, v: String, number: Boolean = false): EditText {
        label(c, title, 14)
        return EditText(this).apply {
            setSingleLine()
            inputType = if (number) InputType.TYPE_CLASS_NUMBER else InputType.TYPE_CLASS_TEXT
            setText(v)
            c.addView(this)
        }
    }

    private fun timing() {
        val c = columns()
        val fps = edit(c, "FPS thực của game (30–240)", p.fps.toString(), true)
        val gap = edit(c, "Chờ sau mỗi khối (0–2000 ms)", p.gap.toString(), true)
        val size = edit(c, "Cỡ mỗi nút (36–76 dp)", p.size.toString(), true)
        val opacity = edit(c, "Độ đậm (30–100%)", p.opacity.toString(), true)
        fun toggle(s: String, v: Boolean) =
            MaterialSwitch(this).apply {
                text = s
                isChecked = v
                c.addView(this)
            }
        val linux = toggle("Timing Linux · tắt để dùng Windows", p.linux)
        val hold = toggle("Giữ nút để lặp combo", p.hold)
        val repeat = toggle("Bấm để lặp liên tục (ưu tiên chế độ giữ nếu bật)", p.repeat)
        val portrait = toggle("Ẩn nút nổi khi màn hình dọc", p.hidePortrait)
        val hide = toggle("Ẩn nút nổi khi quay màn hình", p.hiddenInRecording)
        val d =
            MaterialAlertDialogBuilder(this)
                .setTitle("Timing và nút nổi")
                .setView(ScrollView(this).apply { addView(c) })
                .setPositiveButton("Lưu", null)
                .setNegativeButton("Huỷ", null)
                .show()
        d.getButton(-1).setOnClickListener {
            fun num(e: EditText, r: IntRange): Int? {
                val v = e.text.toString().toIntOrNull()
                if (v == null || v !in r) {
                    e.error = "Nhập ${r.first}–${r.last}"
                    return null
                }
                return v
            }
            val f = num(fps, 30..240) ?: return@setOnClickListener
            val g = num(gap, 0..2000) ?: return@setOnClickListener
            val z = num(size, 36..76) ?: return@setOnClickListener
            val a = num(opacity, 30..100) ?: return@setOnClickListener
            save(
                p.copy(
                    fps = f,
                    gap = g,
                    size = z,
                    opacity = a,
                    linux = linux.isChecked,
                    hold = hold.isChecked,
                    repeat = repeat.isChecked && !hold.isChecked,
                    hidePortrait = portrait.isChecked,
                    hiddenInRecording = hide.isChecked,
                )
            )
            d.dismiss()
        }
    }

    private fun editWait(initial: String, changing: Boolean, apply: (String) -> Unit) {
        val box = columns()
        val input = edit(box, "Thời gian chờ (0–60000 ms)", initial, true)
        input.setSelectAllOnFocus(true)
        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(if (changing) "Sửa khoảng chờ" else "Thêm khoảng chờ")
            .setView(box)
            .setPositiveButton(if (changing) "Áp dụng" else "Thêm", null)
            .setNegativeButton("Huỷ", null)
            .show()
        input.requestFocus()
        input.selectAll()
        dialog.getButton(-1).setOnClickListener {
            val ms = input.text.toString().toIntOrNull()
            if (ms == null || ms !in 0..60000) {
                input.error = "Nhập từ 0 đến 60000 ms"
            } else {
                apply("WAIT $ms")
                dialog.dismiss()
            }
        }
    }

    private fun mavuikaPrefix() {
        val c = columns()
        label(c, "E/Q cần thời gian giữ và thời gian chờ do bạn đo trên máy. Không có delay mở đầu đã xác minh. E giữ đủ lâu để lên xe nếu chưa ở trạng thái xe; Q cần chờ hoạt ảnh kết thúc.", 14)
        val source = p.originalSteps()
        fun prefix(key: String) = source.firstOrNull { it.startsWith("PRE $key ") }?.split(' ')
        val eOld = prefix("E"); val qOld = prefix("Q")
        fun toggle(text: String, enabled: Boolean) = MaterialSwitch(this).apply {
            this.text = text; isChecked = enabled; c.addView(this)
        }
        val e = toggle("Dùng E trước combo", eOld != null)
        val eHold = edit(c, "Giữ E (ms)", eOld?.get(2).orEmpty(), true)
        val eWait = edit(c, "Chờ sau E (ms)", eOld?.get(3).orEmpty(), true)
        val q = toggle("Dùng Q trước combo", qOld != null && p.name !in p.mutedQ)
        val qHold = edit(c, "Giữ Q (ms)", qOld?.get(2).orEmpty(), true)
        val qWait = edit(c, "Chờ sau Q (ms)", qOld?.get(3).orEmpty(), true)
        val title = edit(c, "Tên bản macro", if (p.name in p.custom) p.name else (p.name.take(37) + " · E/Q"))
        val dialog = MaterialAlertDialogBuilder(this).setTitle("E / Q mở đầu")
            .setView(ScrollView(this).apply { addView(c) }).setPositiveButton("Lưu", null)
            .setNegativeButton("Huỷ", null).show()
        dialog.getButton(-1).setOnClickListener {
            try {
                val name = title.text.toString().trim()
                require(name.isNotEmpty() && name.length <= 48) { "Tên macro tối đa 48 ký tự" }
                require(name !in p.choices() || (name == p.name && name in p.custom)) { "Tên đã tồn tại" }
                require(name in p.custom || p.custom.size < 80) { "Đã đủ 80 macro tự tạo" }
                val steps = mutableListOf<String>()
                fun add(key: String, enabled: Boolean, h: EditText, w: EditText) {
                    if (!enabled) return
                    val hold = h.text.toString().toIntOrNull() ?: error("Nhập thời gian giữ $key")
                    val wait = w.text.toString().toIntOrNull() ?: error("Nhập thời gian chờ $key")
                    val step = "PRE $key $hold $wait"
                    Mavuika.validatePrefix(step)
                    steps.add(step)
                }
                add("E", e.isChecked, eHold, eWait)
                add("Q", q.isChecked, qHold, qWait)
                steps.addAll(source.filterNot(Mavuika::isPrefix))
                require(steps.size <= 512) { "Quá 512 bước" }
                Mavuika.validate(steps)
                save(p.copy(name = name, custom = p.custom + (name to steps), mutedQ = p.mutedQ - name))
                dialog.dismiss()
            } catch (ex: Exception) { toast(ex.message ?: ex.toString()) }
        }
    }

    private fun editor(copy: Boolean = false, newMacro: Boolean = false) {
        val c = columns()
        val orig = p.name.takeIf { !copy && !newMacro && it in p.custom }
        val mav = p.isMavuika()
        val blocks = if (mav) Mavuika.blocks + Mavuika.actions else Skirk.blocks
        val name = edit(c, "Tên combo", orig ?: if (newMacro) "" else if (mav || copy) p.name.take(37) + " · Bản sao" else "")
        val steps = mutableListOf<String>()
        val hint = label(c, "", 14)
        val group = ChipGroup(this).apply {
            isSingleLine = false
            chipSpacingHorizontal = dp(4)
            chipSpacingVertical = 0
        }
        c.addView(group)
        fun updateHint() {
            hint.text = if (steps.isEmpty()) "Chưa có bước"
                else "Chạm một bước để sửa. Nhấn giữ để chèn trước hoặc xóa bước đó."
        }
        fun replace(i: Int, step: String) {
            steps[i] = step
            (group.getChildAt(i) as Chip).text = step
        }
        fun remove(i: Int) {
            steps.removeAt(i)
            group.removeViewAt(i)
            updateHint()
        }
        fun insert(i: Int, step: String) {
            if (steps.size >= 512) {
                toast("Tối đa 512 bước")
                return
            }
            steps.add(i, step)
            val chip = Chip(this).apply {
                text = step
                isCheckable = false
                setEnsureMinTouchTargetSize(true)
                setOnClickListener {
                    val index = group.indexOfChild(this)
                    val current = steps[index]
                    if (Mavuika.isRecorded(current)) {
                        toast("Bước ghi tay: nhấn giữ để chèn WAIT hoặc xóa")
                    } else if (current.startsWith("WAIT ")) {
                        editWait(current.removePrefix("WAIT "), true) { replace(index, it) }
                    } else if (Mavuika.isPrefix(current)) {
                        toast("Sửa E/Q ở mục Tùy chọn E / Q trước combo")
                    } else {
                        choose("Đổi bước ${index + 1}", blocks, current, Mavuika::caption) {
                            replace(index, it)
                        }
                    }
                }
                setOnLongClickListener {
                    val index = group.indexOfChild(this)
                    MaterialAlertDialogBuilder(this@Main)
                        .setTitle("Bước ${index + 1} · ${steps[index]}")
                        .setItems(arrayOf("Chèn thao tác trước bước này", "Chèn khoảng chờ trước bước này", "Xóa bước này")) { _, action ->
                            when (action) {
                                0 -> choose("Chèn khối", blocks, "", Mavuika::caption) { insert(index, it) }
                                1 -> editWait("50", false) { insert(index, it) }
                                2 -> remove(index)
                            }
                        }
                        .setNegativeButton("Huỷ", null)
                        .show()
                    true
                }
            }
            group.addView(chip, i)
            updateHint()
        }
        (if (!newMacro && (mav || copy || p.name in p.custom || p.name in Skirk.presets)) p.originalSteps() else emptyList()).forEach { insert(steps.size, it) }
        updateHint()
        button(c, if (mav) "Thêm nhịp Mavuika / giữ / nhả nút" else "Thêm khối Skirk") {
            choose("Thêm khối", blocks, "", Mavuika::caption) { insert(steps.size, it) }
        }
        button(c, "Thêm khoảng chờ (ms)") { editWait("50", false) { insert(steps.size, it) } }
        button(c, "Xóa khối cuối") {
            if (steps.isNotEmpty()) remove(steps.lastIndex)
        }
        val d =
            MaterialAlertDialogBuilder(this)
                .setTitle("Chuỗi tùy chỉnh")
                .setView(ScrollView(this).apply { addView(c) })
                .setPositiveButton("Lưu", null)
                .setNegativeButton("Huỷ", null)
                .show()
        d.getButton(-1).setOnClickListener {
            val k = name.text.toString().trim()
            if (k.isEmpty() || k.length > 48 || (k != orig && k in p.choices())) {
                name.error = "Tên trống, trùng hoặc quá dài"
                return@setOnClickListener
            }
            if (steps.isEmpty() || (orig == null && p.custom.size >= 80)) {
                toast("Cần ít nhất một khối, tối đa 80 combo")
                return@setOnClickListener
            }
            try { Mavuika.validate(steps) } catch (ex: Exception) {
                toast(ex.message ?: ex.toString()); return@setOnClickListener
            }
            val m = p.custom.toMutableMap()
            orig?.let { m.remove(it) }
            m[k] = steps.toList()
            val muted = p.mutedQ.toMutableSet()
            if (orig != null && muted.remove(orig)) muted.add(k)
            if (orig == null && p.name in p.mutedQ) muted.add(k)
            save(p.copy(name = k, custom = m, mutedQ = muted), orig)
            d.dismiss()
        }
    }
}
