package vn.wafu.mobile.macro

/**
 * Wafu Mavuika/Arlecchino combos: absolute-ms event tables from Wafu
 * mavuika.json (mode "loop" for both built-ins; on Android looping is
 * controlled by the overlay hold/repeat toggles, stop button interrupts).
 *
 * Action mapping (Wafu PC -> Android touch point):
 * c_down/c_up = hold/release normal attack (A), d_down/d_up = dash (D,
 * Shift on PC), q_down/q_up = burst (Q), w_down/w_up = push move stick
 * forward (W). Beat steps keep Wafu STEP_MAP names (mav_b_*) for custom
 * combos; mav_c_hold/mav_c_rel are DOWN A / UP A, mav_d/mav_q are the
 * 91 ms dash tap / 202 ms burst tap from core/macros.py.
 */
object Mavuika {
    const val full = "C0:  Combo Mavuika CDCDCF (Full Combo)"
    const val overload = "Mavuika Overload (mẫu chỉnh WAIT)"
    const val melt = "Mavuika Melt (mẫu chỉnh WAIT)"
    const val arlecchino = "C0:  Combo Arlecchino Overload N2W (GI)"

    // Convert an absolute-ms Wafu event table to DOWN/UP/WAIT steps,
    // preserving every timestamp exactly (end = final wait).
    private fun events(vararg table: Pair<Int, String>): List<String> {
        val steps = mutableListOf<String>()
        var at = 0
        for ((ms, action) in table) {
            if (ms > at) steps += "WAIT ${ms - at}"
            at = ms
            when (action) {
                "c_down" -> steps += "DOWN A"
                "c_up" -> steps += "UP A"
                "d_down" -> steps += "DOWN D"
                "d_up" -> steps += "UP D"
                "q_down" -> steps += "DOWN Q"
                "q_up" -> steps += "UP Q"
                "e_down" -> steps += "DOWN E"
                "e_up" -> steps += "UP E"
                "w_down" -> steps += "DOWN W"
                "w_up" -> steps += "UP W"
                "end" -> Unit
                else -> error("Hành động Wafu không hỗ trợ: $action")
            }
        }
        return steps
    }

    private val cdcdcf = events(
        0 to "c_down", 200 to "d_down", 250 to "d_up", 320 to "c_up",
        370 to "c_down", 570 to "d_down", 620 to "d_up", 1640 to "c_up",
        2160 to "end",
    )
    private val overloadN2W = events(
        0 to "c_down", 40 to "c_up", 80 to "c_down", 120 to "c_up",
        160 to "c_down", 200 to "c_up", 240 to "c_down", 280 to "c_up",
        320 to "c_down", 360 to "c_up", 840 to "w_down", 880 to "w_up",
        920 to "w_down", 960 to "w_up", 960 to "end",
    )

    // Overload/Melt start from the verified CDCDCF table with different
    // editable WAIT spacing. Their reaction timing is NOT verified on
    // device: copy the preset in the editor and tune WAIT per team.
    private val overloadSteps = listOf("mav_b_cd", "WAIT 60", "mav_b_cd", "WAIT 60", "mav_b_cdf")
    private val meltSteps = listOf("mav_b_cdf", "WAIT 180", "mav_b_cd", "WAIT 180", "mav_b_cdf")

    val presets = linkedMapOf(
        full to cdcdcf,
        overload to overloadSteps,
        melt to meltSteps,
        arlecchino to overloadN2W,
    )

    val hints = mapOf(
        overload to "Mẫu Overload từ nhịp CDCDCF, WAIT 60 ms giữa các nhịp. Timing phản ứng chưa kiểm chứng trên máy: sao chép combo rồi chỉnh WAIT theo đội hình.",
        melt to "Mẫu Melt từ nhịp CDCDCF, WAIT 180 ms để chờ ấn Cryo. Timing chưa kiểm chứng trên máy: sao chép combo rồi chỉnh WAIT theo đội hình.",
        full to "Wafu CDCDCF, mốc ms tuyệt đối, tổng 2160 ms/lượt. Bật Giữ để lặp hoặc Bấm để lặp để chạy vòng như mode loop của Wafu; bấm ■ để dừng.",
        arlecchino to "Wafu Arlecchino Overload N2W, mốc ms tuyệt đối, tổng 960 ms/lượt (5 chạm đánh thường rồi đẩy cần W 2 lần). Bật lặp để chạy vòng như mode loop của Wafu.",
    )

    // Wafu beat steps (mavuika.json beat_*) + mav_cdcdcf, for custom combos.
    val beats = linkedMapOf(
        "mav_cdcdcf" to cdcdcf,
        "mav_b_q" to events(0 to "q_down", 202 to "q_up", 1757 to "end"),
        "mav_b_c" to events(0 to "c_down", 300 to "c_up", 360 to "end"),
        "mav_b_d" to events(0 to "d_down", 91 to "d_up", 181 to "end"),
        "mav_b_cd" to events(0 to "c_down", 200 to "d_down", 291 to "d_up", 442 to "c_up", 532 to "end"),
        "mav_b_cdf" to events(0 to "c_down", 200 to "d_down", 291 to "d_up", 1291 to "c_up", 2144 to "end"),
        "mav_b_click" to events(0 to "c_down", 64 to "c_up", 124 to "end"),
        "mav_b_click2" to events(0 to "c_down", 64 to "c_up", 164 to "c_down", 228 to "c_up", 288 to "end"),
    )
    val blocks = beats.keys.toList()

    val actions = listOf("A", "D", "E", "Q", "W").flatMap { listOf("DOWN $it", "UP $it") }
    fun isPrefix(s: String) = s.startsWith("PRE ")
    fun isRaw(s: String) = s in actions || s in beats || isPrefix(s) || isRecorded(s)
    fun isRecorded(s: String) = s.startsWith("RAW ")
    fun validateRecorded(s: String) {
        val p = s.split(' ')
        require(p.size == 5 && p[0] == "RAW" && p[1] in listOf("DOWN", "UP", "MOVE") &&
            (p[2].toIntOrNull() ?: -1) in 0..9 &&
            (p[3].toFloatOrNull() ?: -1f) in 0f..1f &&
            (p[4].toFloatOrNull() ?: -1f) in 0f..1f) { "Bước ghi macro không hợp lệ: $s" }
    }
    fun validatePrefix(s: String) {
        val p = s.split(' ')
        require(p.size == 4 && p[0] == "PRE" && p[1] in listOf("E", "Q") &&
            (p[2].toIntOrNull() ?: -1) in 1..60000 && (p[3].toIntOrNull() ?: -1) in 0..60000) { "PRE cần E/Q, giữ 1–60000 ms và chờ 0–60000 ms" }
    }
    fun validate(steps: List<String>) {
        if (steps.any(::isRecorded)) {
            require(steps.all { isRecorded(it) || it.startsWith("WAIT ") }) {
                "Macro ghi tay chỉ gồm bước RAW và WAIT, không trộn khối combo"
            }
            val pointers = mutableSetOf<Int>()
            for (step in steps) {
                if (!isRecorded(step)) continue
                validateRecorded(step)
                val p = step.split(' ')
                val id = p[2].toInt()
                when (p[1]) {
                    "DOWN" -> require(pointers.add(id)) { "Pointer $id nhấn hai lần" }
                    "UP" -> require(pointers.remove(id)) { "Pointer $id nhả khi chưa nhấn" }
                    "MOVE" -> require(id in pointers) { "Pointer $id di chuyển khi chưa nhấn" }
                }
            }
            require(pointers.isEmpty()) { "Bản ghi còn pointer chưa nhả: $pointers" }
            return
        }
        val held = mutableSetOf<String>()
        for (step in steps) {
            when {
                step in actions -> {
                    val key = step.substringAfter(' ')
                    require(if (step.startsWith("DOWN")) held.add(key) else held.remove(key)) { "Nhấn/nhả không cân bằng: $step" }
                }
                step in beats -> require(held.isEmpty()) { "Không chèn nhịp Mavuika giữa các điểm chạm đang giữ" }
                isPrefix(step) -> { validatePrefix(step); require(held.isEmpty()) { "E/Q mở đầu cần đứng ngoài điểm chạm đang giữ" } }
                step.startsWith("WAIT ") -> Unit
                else -> require(held.isEmpty()) { "Không chèn khối Skirk giữa các điểm chạm đang giữ" }
            }
        }
        require(held.isEmpty()) { "Macro còn nút chưa nhả: $held" }
    }
    fun run(step: String, clock: Timeline) {
        when {
            isRecorded(step) -> {
                validateRecorded(step)
                val p = step.split(' ')
                val op = when (p[1]) { "DOWN" -> 0; "UP" -> 1; else -> 2 }
                clock.raw(op, p[2].toInt(), p[3].toFloat(), p[4].toFloat())
            }
            step in actions -> clock.touch(step.substringAfter(' '), step.startsWith("DOWN"))
            step in beats -> for (s in beats.getValue(step)) {
                if (s.startsWith("WAIT ")) clock.until(clock.now() + s.substring(5).toInt() / 1000.0)
                else run(s, clock)
            }
            isPrefix(step) -> {
                validatePrefix(step)
                val p = step.split(' ')
                clock.touch(p[1], true)
                clock.until(clock.now() + p[2].toInt() / 1000.0)
                clock.touch(p[1], false)
                clock.until(clock.now() + p[3].toInt() / 1000.0)
            }
            else -> error("Bước Mavuika không hợp lệ")
        }
    }
    fun caption(step: String) = when {
        isRecorded(step) -> step
        step.startsWith("DOWN ") -> "Giữ " + step.substringAfter(' ')
        step.startsWith("UP ") -> "Nhả " + step.substringAfter(' ')
        else -> Skirk.caption(step)
    }
}
