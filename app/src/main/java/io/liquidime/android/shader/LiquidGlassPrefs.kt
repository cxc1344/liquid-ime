package io.liquidime.android.shader

import android.content.Context

/**
 * Persisted iOS 27 Liquid Glass & WeType-inspired UX preferences (v1.4).
 * Shared between MainActivity & LiquidImeService (100% local SharedPreferences, zero network).
 */
object LiquidGlassPrefs {
    private const val PREF_NAME = "liquid_ime_glass_prefs"
    private const val KEY_TINT = "glass_tint"
    private const val KEY_PROFILE = "optical_profile_idx"
    private const val KEY_FUZZY_CORRECTION = "fuzzy_typo_correction"
    private const val KEY_ONE_HAND_MODE = "one_hand_mode"
    private const val KEY_HEIGHT_PRESET = "height_preset"

    const val ONE_HAND_OFF = 0
    const val ONE_HAND_RIGHT = 1
    const val ONE_HAND_LEFT = 2

    const val HEIGHT_COMPACT = 0   // 226dp
    const val HEIGHT_STANDARD = 1  // 244dp
    const val HEIGHT_COMFORT = 2   // 264dp

    fun getTint(context: Context): Float {
        return context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getFloat(KEY_TINT, 0.35f)
            .coerceIn(0f, 1f)
    }

    fun setTint(context: Context, tint: Float) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putFloat(KEY_TINT, tint.coerceIn(0f, 1f))
            .apply()
    }

    fun getProfileIndex(context: Context): Int {
        return context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_PROFILE, 0)
            .coerceIn(0, OpticalProfile.ALL.lastIndex)
    }

    fun setProfileIndex(context: Context, idx: Int) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_PROFILE, idx.coerceIn(0, OpticalProfile.ALL.lastIndex))
            .apply()
    }

    fun isFuzzyCorrectionEnabled(context: Context): Boolean {
        return context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_FUZZY_CORRECTION, true)
    }

    fun setFuzzyCorrectionEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_FUZZY_CORRECTION, enabled)
            .apply()
    }

    fun getOneHandMode(context: Context): Int {
        return context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_ONE_HAND_MODE, ONE_HAND_OFF)
            .coerceIn(ONE_HAND_OFF, ONE_HAND_LEFT)
    }

    fun setOneHandMode(context: Context, mode: Int) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_ONE_HAND_MODE, mode.coerceIn(ONE_HAND_OFF, ONE_HAND_LEFT))
            .apply()
    }

    fun getHeightPreset(context: Context): Int {
        return context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .getInt(KEY_HEIGHT_PRESET, HEIGHT_STANDARD)
            .coerceIn(HEIGHT_COMPACT, HEIGHT_COMFORT)
    }

    fun setHeightPreset(context: Context, preset: Int) {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_HEIGHT_PRESET, preset.coerceIn(HEIGHT_COMPACT, HEIGHT_COMFORT))
            .apply()
    }

    fun getKeyboardHeightDp(context: Context): Float = when (getHeightPreset(context)) {
        HEIGHT_COMPACT -> 226f
        HEIGHT_COMFORT -> 264f
        else -> 244f
    }
}
