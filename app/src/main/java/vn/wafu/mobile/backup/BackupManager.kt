package vn.wafu.mobile.backup

import org.json.JSONArray
import org.json.JSONObject
import java.io.InputStream
import vn.wafu.mobile.combo.ComboManager
import vn.wafu.mobile.data.Profile
import vn.wafu.mobile.macro.Mavuika

data class BackupManager(val name: String, val steps: List<String>, val muted: Boolean) {
    fun json(): String = JSONObject()
        .put("format", "macro-monile-macro")
        .put("version", if (steps.any(Mavuika::isRaw)) 2 else 1)
        .put("name", name)
        .put("steps", JSONArray(steps))
        .put("mutedQ", muted)
        .toString(2)

    fun restoreTo(profile: Profile): Profile {
        require(profile.custom.size < 80) { "Đã đủ 80 macro tự tạo" }
        val used = profile.choices().toSet()
        var target = name
        var number = 1
        while (target in used) {
            val suffix = " ($number)"
            target = name.take(48 - suffix.length) + suffix
            number++
        }
        return profile.copy(
            name = target,
            custom = profile.custom + (target to steps),
            mutedQ = if (muted) profile.mutedQ + target else profile.mutedQ,
        )
    }

    companion object {
        fun from(profile: Profile): BackupManager {
            val steps = profile.originalSteps()
            return BackupManager(profile.name, steps, profile.name in profile.mutedQ)
        }

        fun read(input: InputStream): BackupManager {
            val limit = 64 * 1024
            val bytes = input.readNBytes(limit + 1)
            require(bytes.size <= limit) { "Tệp backup macro vượt 64 KiB" }
            val data = JSONObject(bytes.toString(Charsets.UTF_8))
            require(data.optString("format") in setOf("wafu-mobile-macro", "cuttool-mobile-macro", "macro-mobile-macro", "macro-monile-macro") && data.getInt("version") in 1..2) {
                "Chọn tệp backup của một macro. Tệp cấu hình dùng mục Nhập cấu hình JSON."
            }
            val name = data.get("name") as? String ?: error("Thiếu tên macro")
            require(name.isNotBlank() && name.length <= 48) { "Tên macro không hợp lệ" }
            return BackupManager(name, Profile.parseSteps(data.getJSONArray("steps")), data.getBoolean("mutedQ"))
        }
    }
}

/**
 * Full backup: profile (macros, WAIT, coordinates, settings) + A/B pair +
 * floating-button position. Stored outside the APK, so updating the app
 * never loses it. Old plain profile JSON files still import.
 */
object FullBackup {
    fun export(ctx: android.content.Context, profile: Profile): String {
        val pair = ComboManager.load(ctx, profile)
        val pos = ctx.getSharedPreferences("position", 0)
        return JSONObject()
            .put("format", "macro-monile-backup")
            .put("version", 1)
            .put("profile", JSONObject(profile.json()))
            .put("quickPair", JSONArray(listOf(pair.a, pair.b)))
            .put("overlay", JSONObject().put("x", pos.getInt("x", 0)).put("y", pos.getInt("y", 0)))
            .toString(2)
    }

    /** Returns the profile; applies A/B pair and overlay position as a side effect. */
    fun import(ctx: android.content.Context, text: String): Profile {
        val root = JSONObject(text)
        if (root.optString("format") !in setOf("cuttool-mobile-backup", "macro-mobile-backup", "macro-monile-backup")) return Profile.parse(text)
        require(root.getInt("version") == 1) { "Phiên bản backup chưa được hỗ trợ" }
        val profile = Profile.parse(root.getJSONObject("profile").toString())
        val pair = root.optJSONArray("quickPair")
        if (pair != null && pair.length() == 2) {
            val a = pair.getString(0); val b = pair.getString(1)
            if (a != b && a in profile.choices() && b in profile.choices())
                ComboManager.save(ctx, ComboManager(a, b))
        }
        val overlay = root.optJSONObject("overlay")
        if (overlay != null) ctx.getSharedPreferences("position", 0).edit()
            .putInt("x", overlay.optInt("x", 0)).putInt("y", overlay.optInt("y", 0)).apply()
        return profile
    }

    /** Snapshot current data inside app storage before an import overwrites it. */
    fun snapshot(ctx: android.content.Context, profile: Profile): java.io.File {
        val dir = java.io.File(ctx.filesDir, "backups").apply { mkdirs() }
        val file = java.io.File(dir, "pre-import-${System.currentTimeMillis()}.json")
        file.writeText(export(ctx, profile))
        return file
    }
}
