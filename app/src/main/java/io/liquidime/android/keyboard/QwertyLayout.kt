package io.liquidime.android.keyboard

/**
 * 26-key QWERTY layout with bottom-row quick punctuation (， / 。 in Chinese, , / . in English)
 * and Voronoi nearest-key anti-mistouch resolver.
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
            KeyItem(KeyCode.LANGUAGE, label = "中", weight = 1.0f, isFunctional = true),
            KeyItem(KeyCode.COMMA, label = "，", weight = 0.85f, isFunctional = false),
            KeyItem(KeyCode.SPACE, primaryChar = ' ', label = "中文 · 拼音", weight = 3.85f, isFunctional = false),
            KeyItem(KeyCode.PERIOD, label = "。", weight = 0.85f, isFunctional = false),
            KeyItem(KeyCode.ENTER, label = "↵", weight = 1.60f, isFunctional = true)
        )
    )

    val allKeys: List<KeyItem> = rows.flatten()
}
