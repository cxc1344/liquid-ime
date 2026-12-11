package io.liquidime.android.keyboard

/**
 * WeType-inspired 26-key QWERTY layout (1000329865.jpg):
 * Bottom row: [123] [☺] [，/。] [Space] [中/英] [Enter]
 * - Tapping [，/。] inserts `，` (or `,` in English); long-pressing inserts `。` (or `.`).
 */
class QwertyLayout {

    val rows: List<List<KeyItem>> = listOf(
        "qwertyuiop".map { KeyItem(KeyCode.CHAR, it, it.toString()) },
        "asdfghjkl".map { KeyItem(KeyCode.CHAR, it, it.toString()) },
        buildList {
            add(KeyItem(KeyCode.SHIFT, label = "⇧", weight = 1.45f, isFunctional = true))
            "zxcvbnm".forEach { add(KeyItem(KeyCode.CHAR, it, it.toString())) }
            add(KeyItem(KeyCode.BACKSPACE, label = "⌫", weight = 1.45f, isFunctional = true))
        },
        listOf(
            KeyItem(KeyCode.SYMBOLS, label = "123", weight = 1.15f, isFunctional = true),
            KeyItem(KeyCode.EMOJI, label = "☺", weight = 0.95f, isFunctional = true),
            KeyItem(KeyCode.COMMA, label = "，", weight = 0.90f, isFunctional = false),
            KeyItem(KeyCode.SPACE, primaryChar = ' ', label = "中文 · 拼音", weight = 3.65f, isFunctional = false),
            KeyItem(KeyCode.LANGUAGE, label = "中/英", weight = 1.05f, isFunctional = true),
            KeyItem(KeyCode.ENTER, label = "换行", weight = 1.60f, isFunctional = true)
        )
    )

    val allKeys: List<KeyItem> = rows.flatten()
}
