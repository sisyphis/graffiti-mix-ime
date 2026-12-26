package com.graffitiime.ime

import android.content.Context
import android.content.SharedPreferences

object ImePrefs {
    const val PREFS_NAME = "graffiti_mix_prefs"
    const val KEY_BOPOMOFO_TIMEOUT = "bopomofo_timeout_ms"
    const val KEY_UNISTROKE_ONLY = "bopomofo_unistroke_only"
    const val KEY_HAPTIC_ENABLED = "haptic_enabled"

    fun get(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun bopomofoTimeoutMs(context: Context): Long =
        get(context).getInt(KEY_BOPOMOFO_TIMEOUT, 380).toLong().coerceIn(180L, 800L)

    fun unistrokeOnly(context: Context): Boolean =
        get(context).getBoolean(KEY_UNISTROKE_ONLY, false)

    fun hapticEnabled(context: Context): Boolean =
        get(context).getBoolean(KEY_HAPTIC_ENABLED, true)
}
