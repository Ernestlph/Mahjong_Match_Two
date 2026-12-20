package com.ernestlph.mahjong

import android.content.Context
import android.content.res.AssetManager
import com.ernestlph.mahjong.core.Layout
import com.ernestlph.mahjong.core.Progression

/** Bundled formations, read lazily from assets/layouts. */
class LayoutRepo(private val assets: AssetManager) {
    private val cache = HashMap<String, Layout>()
    val progression: Progression by lazy {
        Progression.parseIndex(assets.open("layouts/index.txt").bufferedReader().readText())
    }

    fun get(id: String): Layout? = cache[id] ?: runCatching {
        Layout.parse(id, assets.open("layouts/$id.txt").bufferedReader().readText())
    }.getOrNull()?.also { cache[id] = it }
}

/** Settings and the saved game. SharedPreferences writes are atomic (temp file + rename). */
class Store(context: Context) {
    private val prefs = context.getSharedPreferences("mahjong", Context.MODE_PRIVATE)

    var sound: Boolean
        get() = prefs.getBoolean("sound", true)
        set(v) = prefs.edit().putBoolean("sound", v).apply()

    var vibration: Boolean
        get() = prefs.getBoolean("vibration", true)
        set(v) = prefs.edit().putBoolean("vibration", v).apply()

    /** Bumped on Restart so the same level is dealt afresh. */
    var generation: Int
        get() = prefs.getInt("generation", 0)
        set(v) = prefs.edit().putInt("generation", v).apply()

    val snapshot: String? get() = prefs.getString("snapshot", null)

    fun saveSnapshot(s: String) = prefs.edit().putString("snapshot", s).apply()
}
