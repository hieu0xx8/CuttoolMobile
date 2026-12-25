package vn.wafu.mobile.combo

import android.content.Context
import vn.wafu.mobile.data.Profile
import vn.wafu.mobile.macro.Skirk

/**
 * The two independent combos behind the floating quick-switch button.
 * Default: A = Skirk EQA 120fps (with Q), B = Skirk EA 120fps (no Q).
 * They keep separate step lists and WAIT values; switching never edits
 * either combo, and the floating controller stops any running macro
 * before switching so two combos can never run at once.
 */
data class ComboManager(val a: String, val b: String) {
    fun next(current: String) = if (current == a) b else a
    fun slot(current: String): String = when (current) {
        a -> "A"
        b -> "B"
        else -> "⇄"
    }

    companion object {
        const val PREFS = "overlay_quick_pair"
        const val SETTING = "pair"

        val defaultPair = ComboManager(Skirk.eqa120, Skirk.ea120)

        fun load(ctx: Context, profile: Profile): ComboManager {
            val json = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(SETTING, null) ?: return defaultPair
            val pair = runCatching {
                val names = org.json.JSONArray(json)
                ComboManager(names.getString(0), names.getString(1))
            }.getOrNull() ?: return defaultPair
            val choices = profile.choices()
            return pair.takeIf { it.a != it.b && it.a in choices && it.b in choices }
                ?: defaultPair
        }

        fun save(ctx: Context, pair: ComboManager) {
            ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(SETTING, org.json.JSONArray(listOf(pair.a, pair.b)).toString())
                .apply()
        }
    }
}
