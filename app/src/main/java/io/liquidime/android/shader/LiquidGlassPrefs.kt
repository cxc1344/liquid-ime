package io.liquidime.android.shader

import android.content.Context

/**
 * Persisted iOS 27 Liquid Glass appearance preferences (shared between MainActivity & LiquidImeService).
 * - `glassTint`: Continuous 0.0 (Clear) <-> 0.5 (Default) <-> 1.0 (Tinted) transparency slider.
 * - `opticalProfileIndex`: Index into [OpticalProfile.ALL].
 */
object LiquidGlassPrefs {
    private const val PREF_NAME = "liquid_ime_glass_prefs"
    private const val KEY_TINT = "glass_tint"
    private const val KEY_PROFILE = "optical_profile_idx"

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
}
