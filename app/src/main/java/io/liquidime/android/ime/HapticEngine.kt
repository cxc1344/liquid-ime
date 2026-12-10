package io.liquidime.android.ime

import android.content.Context
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager

/**
 * Zero-allocation haptic feedback controller tuned for API 33+ linear resonant actuators (LRA)
 * and vivo OriginOS (uses VibrationAttributes.USAGE_TOUCH so key haptics are never suppressed
 * by silent/DND notification rules).
 */
class HapticEngine(context: Context) {

    private val vibrator: Vibrator? =
        context.getSystemService(VibratorManager::class.java)?.defaultVibrator

    private val touchAttributes: VibrationAttributes = VibrationAttributes.Builder()
        .setUsage(VibrationAttributes.USAGE_TOUCH)
        .build()

    private val keyTickEffect: VibrationEffect
    private val modifierClickEffect: VibrationEffect
    private val edgeBounceEffect: VibrationEffect

    init {
        val v = vibrator
        val supported = v?.arePrimitivesSupported(
            VibrationEffect.Composition.PRIMITIVE_LOW_TICK,
            VibrationEffect.Composition.PRIMITIVE_CLICK,
            VibrationEffect.Composition.PRIMITIVE_THUD
        ) ?: booleanArrayOf(false, false, false)

        keyTickEffect = if (supported.getOrElse(0) { false }) {
            VibrationEffect.startComposition()
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, 0.45f)
                .compose()
        } else {
            VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK)
        }

        modifierClickEffect = if (supported.getOrElse(1) { false }) {
            VibrationEffect.startComposition()
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.65f)
                .compose()
        } else {
            VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK)
        }

        edgeBounceEffect = if (supported.getOrElse(2) { false }) {
            VibrationEffect.startComposition()
                .addPrimitive(VibrationEffect.Composition.PRIMITIVE_THUD, 0.35f)
                .compose()
        } else {
            VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK)
        }
    }

    fun performKeyTap() {
        vibrator?.takeIf { it.hasVibrator() }?.vibrate(keyTickEffect, touchAttributes)
    }

    fun performModifierTap() {
        vibrator?.takeIf { it.hasVibrator() }?.vibrate(modifierClickEffect, touchAttributes)
    }

    fun performEdgeBounce() {
        vibrator?.takeIf { it.hasVibrator() }?.vibrate(edgeBounceEffect, touchAttributes)
    }
}
