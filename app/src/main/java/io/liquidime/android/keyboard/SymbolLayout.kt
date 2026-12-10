package io.liquidime.android.keyboard

import kotlin.math.hypot

enum class KeyboardMode {
    ALPHA,
    SYMBOLS_1,
    SYMBOLS_2
}

/**
 * Day 2: Numbers & Symbols keyboard layouts (page 1 & page 2).
 * Automatically adapts Chinese full-width punctuation vs English half-width punctuation.
 */
class SymbolLayout(private val secondary: Boolean) {

    fun buildRows(isChineseMode: Boolean): List<List<KeyItem>> {
        return if (!secondary) {
            val p1 = if (isChineseMode) listOf("，", "。", "？", "！", "、", "：", "；", "“", "”")
            else listOf(",", ".", "?", "!", "'", ":", ";", "\"", "/")

            listOf(
                "1234567890".map { KeyItem(KeyCode.CHAR, it, it.toString()) },
                p1.map { KeyItem(KeyCode.CHAR, it[0], it) },
                buildList {
                    add(KeyItem(KeyCode.SYMBOLS_MORE, label = "#+=", weight = 1.45f, isFunctional = true))
                    val mid = if (isChineseMode) listOf("（", "）", "—", "…", "《", "》", "@")
                    else listOf("(", ")", "-", "_", "@", "#", "$")
                    mid.forEach { add(KeyItem(KeyCode.CHAR, it[0], it)) }
                    add(KeyItem(KeyCode.BACKSPACE, label = "⌫", weight = 1.45f, isFunctional = true))
                },
                listOf(
                    KeyItem(KeyCode.SYMBOLS, label = "ABC", weight = 1.35f, isFunctional = true),
                    KeyItem(KeyCode.LANGUAGE, label = "中", weight = 1.15f, isFunctional = true),
                    KeyItem(KeyCode.SPACE, primaryChar = ' ', label = "空格", weight = 4.9f, isFunctional = false),
                    KeyItem(KeyCode.ENTER, label = "↵", weight = 1.9f, isFunctional = true)
                )
            )
        } else {
            listOf(
                listOf("[", "]", "{", "}", "#", "%", "^", "*", "+", "=").map { KeyItem(KeyCode.CHAR, it[0], it) },
                listOf("_", "\\", "|", "~", "<", ">", "€", "£", "¥").map { KeyItem(KeyCode.CHAR, it[0], it) },
                buildList {
                    add(KeyItem(KeyCode.SYMBOLS_MORE, label = "123", weight = 1.45f, isFunctional = true))
                    listOf("•", "°", "±", "×", "÷", "&", "`").forEach { add(KeyItem(KeyCode.CHAR, it[0], it)) }
                    add(KeyItem(KeyCode.BACKSPACE, label = "⌫", weight = 1.45f, isFunctional = true))
                },
                listOf(
                    KeyItem(KeyCode.SYMBOLS, label = "ABC", weight = 1.35f, isFunctional = true),
                    KeyItem(KeyCode.LANGUAGE, label = "中", weight = 1.15f, isFunctional = true),
                    KeyItem(KeyCode.SPACE, primaryChar = ' ', label = "空格", weight = 4.9f, isFunctional = false),
                    KeyItem(KeyCode.ENTER, label = "↵", weight = 1.9f, isFunctional = true)
                )
            )
        }
    }

    companion object {
        fun layoutRows(
            rows: List<List<KeyItem>>,
            width: Float,
            height: Float,
            topPadding: Float,
            bottomPadding: Float,
            sidePadding: Float,
            hGap: Float,
            vGap: Float,
            insetRow1: Boolean
        ) {
            val usableHeight = (height - topPadding - bottomPadding).coerceAtLeast(1f)
            val rowCount = rows.size
            val rowHeight = (usableHeight - vGap * (rowCount - 1)) / rowCount

            rows.forEachIndexed { rowIndex, row ->
                val totalWeight = row.sumOf { it.weight.toDouble() }.toFloat()
                val rowTop = topPadding + rowIndex * (rowHeight + vGap)
                val rowBottom = rowTop + rowHeight

                val rowExtraInset = if (insetRow1 && rowIndex == 1) (width - sidePadding * 2f) * 0.048f else 0f
                val rowUsableWidth = (width - (sidePadding + rowExtraInset) * 2f - hGap * (row.size - 1))
                    .coerceAtLeast(1f)

                var cursorX = sidePadding + rowExtraInset
                for (key in row) {
                    val keyW = rowUsableWidth * (key.weight / totalWeight)
                    key.bounds.set(cursorX, rowTop, cursorX + keyW, rowBottom)
                    key.centerX = key.bounds.centerX()
                    key.centerY = key.bounds.centerY()
                    cursorX += keyW + hGap
                }
            }
        }

        fun resolveNearest(
            allKeys: List<KeyItem>,
            x: Float,
            y: Float,
            currentKey: KeyItem?,
            hysteresisPx: Float
        ): KeyItem? {
            for (i in allKeys.indices) {
                val k = allKeys[i]
                if (k.bounds.contains(x, y)) return k
            }
            var bestKey: KeyItem? = null
            var bestDist = Float.MAX_VALUE
            for (i in allKeys.indices) {
                val k = allKeys[i]
                val cx = x.coerceIn(k.bounds.left, k.bounds.right)
                val cy = y.coerceIn(k.bounds.top, k.bounds.bottom)
                var dist = hypot(x - cx, y - cy)
                if (k === currentKey) dist = (dist - hysteresisPx).coerceAtLeast(0f)
                if (dist < bestDist) {
                    bestDist = dist
                    bestKey = k
                }
            }
            return bestKey
        }
    }
}
