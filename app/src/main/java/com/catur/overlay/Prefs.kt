package com.catur.overlay

import android.content.Context
import android.content.SharedPreferences

/** Pengaturan sederhana yang disimpan di perangkat. */
class Prefs(ctx: Context) {
    private val sp: SharedPreferences = ctx.getSharedPreferences("catur", Context.MODE_PRIVATE)

    var boardLeft: Float
        get() = sp.getFloat("bl", 0f)
        set(v) { sp.edit().putFloat("bl", v).apply() }

    var boardTop: Float
        get() = sp.getFloat("bt", 0f)
        set(v) { sp.edit().putFloat("bt", v).apply() }

    var boardSize: Float
        get() = sp.getFloat("bs", 0f)
        set(v) { sp.edit().putFloat("bs", v).apply() }

    /** true bila pengguna bermain hitam (papan di layar terbalik). */
    var playBlack: Boolean
        get() = sp.getBoolean("black", false)
        set(v) { sp.edit().putBoolean("black", v).apply() }

    var showArrow: Boolean
        get() = sp.getBoolean("arrow", true)
        set(v) { sp.edit().putBoolean("arrow", v).apply() }

    /** Waktu analisis per posisi dalam milidetik. */
    var thinkMs: Long
        get() = sp.getLong("think", 2000L)
        set(v) { sp.edit().putLong("think", v).apply() }

    val hasBoard: Boolean
        get() = boardSize > 100f
}
