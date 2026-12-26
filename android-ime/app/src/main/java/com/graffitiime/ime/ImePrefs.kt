package com.graffitiime.ime

import android.content.Context
import android.content.SharedPreferences

object ImePrefs {
    const val PREFS_NAME = "graffiti_mix_prefs"
    const val KEY_BOPOMOFO_TIMEOUT = "bopomofo_timeout_ms"
    const val KEY_UNISTROKE_ONLY = "bopomofo_unistroke_only"
    const val KEY_HAPTIC_ENABLED = "haptic_enabled"
    const val KEY_MODE_ORDER = "input_mode_order"
    const val KEY_ENABLED_MODES = "enabled_input_modes"
    const val KEY_REMEMBER_LAST_MODE = "remember_last_mode"
    const val KEY_LAST_MODE = "last_used_mode"
    const val KEY_BOSHIAMY_CONTINUOUS = "boshiamy_continuous_mode"

    val DEFAULT_MODE_ORDER: List<InputMode> = listOf(
        InputMode.ENGLISH,
        InputMode.NUMBER,
        InputMode.BOSHIAMY,
        InputMode.BOPOMOFO,
        InputMode.PINYIN,
        InputMode.SYMBOL
    )

    fun get(context: Context): SharedPreferences =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun bopomofoTimeoutMs(context: Context): Long =
        get(context).getInt(KEY_BOPOMOFO_TIMEOUT, 380).toLong().coerceIn(180L, 800L)

    fun unistrokeOnly(context: Context): Boolean =
        get(context).getBoolean(KEY_UNISTROKE_ONLY, false)

    fun hapticEnabled(context: Context): Boolean =
        get(context).getBoolean(KEY_HAPTIC_ENABLED, true)

    fun boshiamyContinuous(context: Context): Boolean =
        get(context).getBoolean(KEY_BOSHIAMY_CONTINUOUS, true)

    fun setBoshiamyContinuous(context: Context, enabled: Boolean) {
        get(context).edit().putBoolean(KEY_BOSHIAMY_CONTINUOUS, enabled).apply()
    }

    fun rememberLastMode(context: Context): Boolean =
        get(context).getBoolean(KEY_REMEMBER_LAST_MODE, false)

    fun setRememberLastMode(context: Context, remember: Boolean) {
        get(context).edit().putBoolean(KEY_REMEMBER_LAST_MODE, remember).apply()
    }

    fun modeOrder(context: Context): List<InputMode> {
        val raw = get(context).getString(KEY_MODE_ORDER, null) ?: return DEFAULT_MODE_ORDER
        val parsed = raw.split(",")
            .mapNotNull { name -> InputMode.entries.firstOrNull { it.name == name.trim() } }
            .distinct()
            .toMutableList()
        for (m in DEFAULT_MODE_ORDER) {
            if (m !in parsed) parsed.add(m)
        }
        return parsed
    }

    fun setModeOrder(context: Context, order: List<InputMode>) {
        val normalized = ArrayList<InputMode>()
        for (m in order) {
            if (m !in normalized) normalized.add(m)
        }
        for (m in DEFAULT_MODE_ORDER) {
            if (m !in normalized) normalized.add(m)
        }
        get(context).edit().putString(KEY_MODE_ORDER, normalized.joinToString(",") { it.name }).apply()
    }

    fun enabledModes(context: Context): Set<InputMode> {
        val raw = get(context).getString(KEY_ENABLED_MODES, null) ?: return DEFAULT_MODE_ORDER.toSet()
        val parsed = raw.split(",")
            .mapNotNull { name -> InputMode.entries.firstOrNull { it.name == name.trim() } }
            .toMutableSet()
        if (parsed.none { it != InputMode.SYMBOL }) {
            parsed.add(InputMode.ENGLISH)
        }
        return parsed
    }

    fun setEnabledModes(context: Context, enabled: Set<InputMode>) {
        val safe = enabled.toMutableSet()
        if (safe.none { it != InputMode.SYMBOL }) {
            safe.add(InputMode.ENGLISH)
        }
        get(context).edit().putString(KEY_ENABLED_MODES, safe.joinToString(",") { it.name }).apply()
    }

    fun activeOrderedModes(context: Context): List<InputMode> {
        val enabled = enabledModes(context)
        val list = modeOrder(context).filter { it in enabled }
        return if (list.isNotEmpty()) list else listOf(InputMode.ENGLISH)
    }

    fun lastMode(context: Context): InputMode? {
        val raw = get(context).getString(KEY_LAST_MODE, null) ?: return null
        return InputMode.entries.firstOrNull { it.name == raw }
    }

    fun setLastMode(context: Context, mode: InputMode) {
        if (mode != InputMode.SYMBOL) {
            get(context).edit().putString(KEY_LAST_MODE, mode.name).apply()
        }
    }

    fun initialMode(context: Context): InputMode {
        val ordered = activeOrderedModes(context)
        if (rememberLastMode(context)) {
            val last = lastMode(context)
            if (last != null && last in ordered && last != InputMode.SYMBOL) {
                return last
            }
        }
        return ordered.firstOrNull { it != InputMode.SYMBOL } ?: ordered.first()
    }
}
