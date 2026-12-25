package vn.wafu.mobile.data

import android.content.Context
import android.graphics.PointF
import org.json.*
import vn.wafu.mobile.combo.ComboManager
import vn.wafu.mobile.macro.Mavuika
import vn.wafu.mobile.macro.Skirk

val keys =
    linkedMapOf(
        "A" to "Đánh thường",
        "D" to "Lướt",
        "E" to "Kỹ năng E",
        "Q" to "Nộ Q",
        "J" to "Tâm cần di chuyển",
        "W" to "Điểm đẩy cần về trước",
    )
val games =
    linkedMapOf(
        "Việt Nam · Funtap" to "com.miHoYo.GenshinImpact.vn",
        "Quốc tế" to "com.miHoYo.GenshinImpact",
        "Trung Quốc" to "com.miHoYo.Yuanshen",
        "Bilibili" to "com.miHoYo.ys.bilibili",
    )

data class Profile(
    val fps: Int = 60,
    val linux: Boolean = true,
    val gap: Int = 0,
    val size: Int = 48,
    val opacity: Int = 85,
    val hold: Boolean = false,
    val name: String = "N2D",
    val game: String = games.values.first(),
    val w: Int = 0,
    val h: Int = 0,
    val points: Map<String, PointF> = emptyMap(),
    val custom: Map<String, List<String>> = emptyMap(),
    val hiddenInRecording: Boolean = true,
    val mutedQ: Set<String> = emptySet(),
    val repeat: Boolean = true,
    val hidePortrait: Boolean = true,
) {
    fun choices() = Skirk.presets.keys.toList() + Skirk.blocks + Mavuika.presets.keys + custom.keys

    fun originalSteps(combo: String = name) = custom[combo] ?: Skirk.presets[combo] ?: Mavuika.presets[combo] ?: listOf(combo)
    fun isMavuika(combo: String = name) = originalSteps(combo).any(Mavuika::isRaw)
    fun isRecorded(combo: String = name) = originalSteps(combo).any(Mavuika::isRecorded)
    fun characterChoices(mavuika: Boolean) =
        choices().filter { isRecorded(it) || isMavuika(it) == mavuika }
    fun selectCharacter(mavuika: Boolean) = if (isMavuika() == mavuika) this else copy(name = if (mavuika) Mavuika.full else "N2D")

    fun canToggleQ(): Boolean {
        val steps = originalSteps()
        return steps.any { it == "N2Q" || it == "Q" || it.startsWith("PRE Q ") } &&
            steps.any { it != "Q" && !it.startsWith("PRE Q ") && !it.startsWith("WAIT ") }
    }

    fun steps(): List<String> {
        val steps = originalSteps()
        if (name !in mutedQ || !canToggleQ()) return steps
        return steps.filterNot { it == "Q" || it.startsWith("PRE Q ") }.map { if (it == "N2Q") "N2" else it }
    }

    fun toggleQ() = copy(mutedQ = if (name in mutedQ) mutedQ - name else mutedQ + name)


    fun json(): String {
        val pts = JSONObject()
        points.forEach { (k, p) -> pts.put(k, JSONArray(listOf(p.x.toDouble(), p.y.toDouble()))) }
        val combos = JSONObject()
        custom.forEach { (k, v) -> combos.put(k, JSONArray(v)) }
        return JSONObject()
            .put("version", 7)
            .put("repeat", repeat)
            .put("hidePortrait", hidePortrait)
            .put("hiddenInRecording", hiddenInRecording)
            .put("mutedQ", JSONArray(mutedQ.toList()))
            .put("fps", fps)
            .put("linux", linux)
            .put("gap", gap)
            .put("size", size)
            .put("opacity", opacity)
            .put("hold", hold)
            .put("combo", name)
            .put("game", game)
            .put("width", w)
            .put("height", h)
            .put("points", pts)
            .put("custom", combos)
            .toString(2)
    }

    companion object {
        private const val MAX_IMPORT_BYTES = 1024 * 1024

        fun readImport(input: java.io.InputStream): Profile {
            val bytes = input.readNBytes(MAX_IMPORT_BYTES + 1)
            require(bytes.size <= MAX_IMPORT_BYTES) { "Tệp cấu hình vượt 1 MiB" }
            return parse(bytes.toString(Charsets.UTF_8))
        }

        fun parseSteps(array: JSONArray): List<String> {
            require(array.length() in 1..512) { "Macro cần từ 1 đến 512 bước" }
            val steps = List(array.length()) { i ->
                val step = array.get(i) as? String ?: error("Bước không hợp lệ")
                if (step in Skirk.blocks || step in Mavuika.actions || step in Mavuika.blocks) step else if (Mavuika.isRecorded(step)) {
                    Mavuika.validateRecorded(step)
                    step
                } else if (Mavuika.isPrefix(step)) {
                    Mavuika.validatePrefix(step)
                    step
                } else {
                    require(step.startsWith("WAIT ")) { "Khối không hợp lệ: $step" }
                    val ms = step.substring(5).toIntOrNull()
                    require(ms != null && ms in 0..60000) { "Khoảng chờ không hợp lệ" }
                    "WAIT $ms"
                }
            }
            Mavuika.validate(steps)
            return steps
        }

        fun parse(s: String): Profile = parse(s, mutableMapOf())

        private fun parse(s: String, renamed: MutableMap<String, String>): Profile {
            val j = JSONObject(s)
            val version = j.getInt("version")
            require(version in 1..7) { "Phiên bản cấu hình chưa được hỗ trợ" }
            fun n(k: String, r: IntRange) =
                j.getInt(k).also { require(it in r) { "Giá trị sai: $k" } }
            val pts = j.getJSONObject("points")
            val combos = j.getJSONObject("custom")
            require(combos.length() <= 80)
            val reserved = Skirk.blocks.toSet() + Skirk.presets.keys + Mavuika.presets.keys
            val occupied = combos.keys().asSequence().toMutableSet()
            val c =
                combos.keys().asSequence().associate { k ->
                    require(k.isNotBlank() && k.length <= 48)
                    val collision = k in reserved
                    val name = if (collision) {
                        var index = 1
                        var candidate: String
                        do {
                            val suffix = " (tự tạo ${index++})"
                            candidate = k.take(48 - suffix.length) + suffix
                        } while (candidate in occupied)
                        occupied.add(candidate)
                        renamed[k] = candidate
                        candidate
                    } else {
                        require(k !in reserved)
                        k
                    }
                    name to parseSteps(combos.getJSONArray(k))
                }
            val p =
                pts.keys().asSequence().associateWith { k ->
                    require(k in keys)
                    val a = pts.getJSONArray(k)
                    require(a.length() == 2)
                    PointF(a.getDouble(0).toFloat(), a.getDouble(1).toFloat()).also {
                        require(it.x in 0f..1f && it.y in 0f..1f)
                    }
                }
            val presetRenames = mapOf(
                "C0 EQA 120" to Skirk.eqa120, "C0 EA 120" to Skirk.ea120, "C0 EQA 60" to Skirk.eqa60,
            )
            fun renamedName(k: String) = presetRenames[k] ?: renamed[k] ?: k
            val r =
                Profile(
                    n("fps", 30..240),
                    j.getBoolean("linux"),
                    n("gap", 0..2000),
                    n("size", 36..76),
                    n("opacity", 30..100),
                    j.getBoolean("hold"),
                    renamedName(j.getString("combo")),
                    j.getString("game"),
                    n("width", 0..16384),
                    n("height", 0..16384),
                    p,
                    c,
                    if (version < 3) true else j.getBoolean("hiddenInRecording"),
                    if (version < 3) emptySet() else j.getJSONArray("mutedQ").let { a ->
                        require(a.length() <= 120)
                        (0 until a.length()).map { renamedName(a.getString(it)) }.toSet()
                    },
                    if (version < 6) true else j.optBoolean("repeat", true),
                    j.optBoolean("hidePortrait", true),
                )
            
            require(r.name in r.choices() && r.game in games.values)
            require(
                (p.isEmpty() && r.w == 0 && r.h == 0) ||
                    (p.keys == keys.keys && r.w > r.h && r.h > 0)
            )
            return r
        }

        fun load(ctx: Context): Profile {
            val settings = ctx.getSharedPreferences("settings", 0)
            val json = settings.getString("profile", null) ?: return Profile()
            val renamed = mutableMapOf<String, String>()
            val profile = parse(json, renamed)
            if (renamed.isNotEmpty()) {
                settings.edit().putString("profile", profile.json()).apply()
                val quick = ctx.getSharedPreferences(ComboManager.PREFS, Context.MODE_PRIVATE)
                quick.getString(ComboManager.SETTING, null)?.let { raw ->
                    val pair = runCatching { JSONArray(raw) }.getOrNull()
                    if (pair != null && pair.length() == 2) {
                        val a = pair.optString(0)
                        val b = pair.optString(1)
                        ComboManager.save(ctx, ComboManager(renamed[a] ?: a, renamed[b] ?: b))
                    }
                }
            }
            return profile
        }

        fun save(ctx: Context, p: Profile) {
            val s = p.json()
            parse(s)
            ctx.getSharedPreferences("settings", 0).edit().putString("profile", s).apply()
        }
    }
}
