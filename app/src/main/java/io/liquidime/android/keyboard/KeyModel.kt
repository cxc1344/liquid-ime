package io.liquidime.android.keyboard

import android.graphics.RectF

enum class KeyCode {
    CHAR,
    SHIFT,
    BACKSPACE,
    SYMBOLS,
    SYMBOLS_MORE,
    EMOJI,
    LANGUAGE,
    COMMA,
    PERIOD,
    SPACE,
    ENTER
}

enum class ShiftState {
    OFF,
    SINGLE,
    CAPS_LOCK
}

/**
 * Immutable key definition with pre-computed layout bounds (zero allocation during draw/touch).
 */
class KeyItem(
    val code: KeyCode,
    val primaryChar: Char = '\u0000',
    val label: String,
    val weight: Float = 1f,
    val isFunctional: Boolean = false
) {
    val bounds = RectF()
    var centerX: Float = 0f
    var centerY: Float = 0f

    fun displayLabel(shiftState: ShiftState, isChineseMode: Boolean): String {
        return when (code) {
            KeyCode.CHAR -> {
                if (primaryChar in 'a'..'z' && shiftState != ShiftState.OFF) label.uppercase() else label
            }
            KeyCode.EMOJI -> "☺"
            KeyCode.LANGUAGE -> if (isChineseMode) "中/英" else "En/中"
            KeyCode.COMMA -> if (isChineseMode) "，" else ","
            KeyCode.PERIOD -> if (isChineseMode) "。" else "."
            KeyCode.SPACE -> if (isChineseMode) "中文 · 拼音" else "English"
            KeyCode.SHIFT -> when (shiftState) {
                ShiftState.OFF -> "⇧"
                ShiftState.SINGLE -> "⬆"
                ShiftState.CAPS_LOCK -> "⇪"
            }
            else -> label
        }
    }
}
