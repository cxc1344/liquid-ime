package io.liquidime.android.keyboard

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import io.liquidime.android.shader.LiquidGlassPrefs
import kotlin.math.roundToInt

/**
 * WeType-inspired 4x2 Offline Quick Tool Grid (1000329871.jpg / 1000329873.jpg / 1000329875.jpg).
 * Strictly offline features only (0 network permissions):
 * 1. 表情   2. 剪贴板   3. 常用语   4. 快捷编辑
 * 5. 单手模式 6. 键盘高度 7. 容错纠错 8. 液态设置
 */
class ToolPanelView(context: Context) : LinearLayout(context) {

    enum class ToolAction {
        OPEN_EMOJI,
        OPEN_CLIPBOARD,
        OPEN_PHRASES,
        OPEN_EDIT_PAD,
        CYCLE_ONE_HAND,
        CYCLE_HEIGHT,
        TOGGLE_FUZZY_TYPO,
        OPEN_SETTINGS,
        CLOSE_PANEL
    }

    interface Listener {
        fun onToolAction(action: ToolAction)
    }

    var listener: Listener? = null

    private val density = resources.displayMetrics.density
    private val gridHost = LinearLayout(context).apply {
        orientation = VERTICAL
        gravity = Gravity.CENTER
        setPadding((14 * density).toInt(), (4 * density).toInt(), (14 * density).toInt(), (12 * density).toInt())
    }
    private val backBtn = TextView(context)
    private val statusBadge = TextView(context)

    private val isDarkTheme: Boolean
        get() = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

    init {
        orientation = VERTICAL
        buildHeader()
        addView(gridHost, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        refreshGlassPreferences()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val h = (LiquidGlassPrefs.getKeyboardHeightDp(context) * density).toInt()
        super.onMeasure(
            widthMeasureSpec,
            MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY)
        )
    }

    private fun buildHeader() {
        val header = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding((14 * density).toInt(), (6 * density).toInt(), (14 * density).toInt(), (4 * density).toInt())
        }
        backBtn.apply {
            text = "⌃"
            textSize = 17f
            gravity = Gravity.CENTER
            setOnClickListener { listener?.onToolAction(ToolAction.CLOSE_PANEL) }
        }
        header.addView(backBtn, LayoutParams((34 * density).toInt(), (30 * density).toInt()))

        statusBadge.apply {
            text = "LiquidIME 离线工具箱"
            textSize = 12.5f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.END or Gravity.CENTER_VERTICAL
        }
        header.addView(statusBadge, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        addView(header, LayoutParams(LayoutParams.MATCH_PARENT, (40 * density).toInt()))
    }

    fun refreshGlassPreferences() {
        val tint = LiquidGlassPrefs.getTint(context)
        val bgColor = if (isDarkTheme) {
            Color.argb((46 + tint * 124).roundToInt().coerceIn(40, 185), 14, 18, 28)
        } else {
            Color.argb((64 + tint * 130).roundToInt().coerceIn(55, 205), 232, 238, 248)
        }
        setBackgroundColor(bgColor)
        rebuildGrid()
    }

    fun rebuildGrid() {
        val textPrimary = if (isDarkTheme) Color.argb(245, 244, 248, 255) else Color.argb(240, 20, 26, 38)
        val textMuted = if (isDarkTheme) Color.argb(175, 198, 210, 230) else Color.argb(175, 65, 78, 102)
        val cardFill = if (isDarkTheme) Color.argb(66, 255, 255, 255) else Color.argb(165, 255, 255, 255)
        val activeFill = if (isDarkTheme) Color.argb(110, 38, 124, 255) else Color.argb(55, 28, 114, 245)
        val cardStroke = if (isDarkTheme) Color.argb(72, 255, 255, 255) else Color.argb(150, 255, 255, 255)

        backBtn.setTextColor(textPrimary)
        backBtn.background = makeGlassTile(cardFill, cardStroke, 15f * density)
        statusBadge.setTextColor(textMuted)

        val oneHandLabel = when (LiquidGlassPrefs.getOneHandMode(context)) {
            LiquidGlassPrefs.ONE_HAND_RIGHT -> "右手单手"
            LiquidGlassPrefs.ONE_HAND_LEFT -> "左手单手"
            else -> "单手模式"
        }
        val heightLabel = when (LiquidGlassPrefs.getHeightPreset(context)) {
            LiquidGlassPrefs.HEIGHT_COMPACT -> "高度·紧凑"
            LiquidGlassPrefs.HEIGHT_COMFORT -> "高度·舒适"
            else -> "高度·标准"
        }
        val fuzzyOn = LiquidGlassPrefs.isFuzzyCorrectionEnabled(context)
        val fuzzyLabel = if (fuzzyOn) "容错·开启" else "容错·关闭"

        data class Tile(val icon: String, val label: String, val action: ToolAction, val highlighted: Boolean = false)

        val row1 = listOf(
            Tile("☺", "表情", ToolAction.OPEN_EMOJI),
            Tile("⎘", "剪贴板", ToolAction.OPEN_CLIPBOARD),
            Tile("❝", "常用语", ToolAction.OPEN_PHRASES),
            Tile("⇄", "快捷编辑", ToolAction.OPEN_EDIT_PAD)
        )
        val row2 = listOf(
            Tile("◧", oneHandLabel, ToolAction.CYCLE_ONE_HAND, LiquidGlassPrefs.getOneHandMode(context) != LiquidGlassPrefs.ONE_HAND_OFF),
            Tile("↕", heightLabel, ToolAction.CYCLE_HEIGHT),
            Tile("✦", fuzzyLabel, ToolAction.TOGGLE_FUZZY_TYPO, fuzzyOn),
            Tile("⚙", "液态设置", ToolAction.OPEN_SETTINGS)
        )

        gridHost.removeAllViews()
        listOf(row1, row2).forEachIndexed { rowIdx, tiles ->
            val rowLayout = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER
            }
            tiles.forEachIndexed { colIdx, tile ->
                val card = LinearLayout(context).apply {
                    orientation = VERTICAL
                    gravity = Gravity.CENTER
                    background = makeGlassTile(
                        if (tile.highlighted) activeFill else cardFill,
                        cardStroke,
                        14f * density
                    )
                    setOnClickListener { listener?.onToolAction(tile.action) }
                }
                val iconTv = TextView(context).apply {
                    text = tile.icon
                    textSize = 21f
                    gravity = Gravity.CENTER
                    setTextColor(textPrimary)
                }
                val labelTv = TextView(context).apply {
                    text = tile.label
                    textSize = 11.5f
                    typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                    gravity = Gravity.CENTER
                    setTextColor(if (tile.highlighted) textPrimary else textMuted)
                    setPadding(0, (4 * density).toInt(), 0, 0)
                }
                card.addView(iconTv)
                card.addView(labelTv)

                val lp = LayoutParams(0, (76 * density).toInt(), 1f).apply {
                    if (colIdx > 0) marginStart = (9 * density).toInt()
                }
                rowLayout.addView(card, lp)
            }
            val rowLp = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                if (rowIdx > 0) topMargin = (10 * density).toInt()
            }
            gridHost.addView(rowLayout, rowLp)
        }
    }

    private fun makeGlassTile(fill: Int, stroke: Int, radiusPx: Float): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusPx
            setColor(fill)
            setStroke((0.85f * density).toInt().coerceAtLeast(1), stroke)
        }
    }
}
