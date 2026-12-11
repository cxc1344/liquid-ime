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
 * Offline Cursor & Text Edit Pad (WeType-inspired quick text editing):
 * Directional arrows (← ↑ ↓ →) + Select All / Copy / Paste / Cut / Clear + Back to keyboard.
 */
class LiquidEditPanelView(context: Context) : LinearLayout(context) {

    enum class EditAction {
        LEFT, RIGHT, UP, DOWN,
        SELECT_ALL, COPY, PASTE, CUT,
        BACKSPACE, CLOSE
    }

    interface Listener {
        fun onEditAction(action: EditAction)
    }

    var listener: Listener? = null

    private val density = resources.displayMetrics.density

    private val isDarkTheme: Boolean
        get() = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER
        setPadding((14 * density).toInt(), (8 * density).toInt(), (14 * density).toInt(), (10 * density).toInt())
        refreshGlassPreferences()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val h = (LiquidGlassPrefs.getKeyboardHeightDp(context) * density).toInt()
        super.onMeasure(
            widthMeasureSpec,
            MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY)
        )
    }

    fun refreshGlassPreferences() {
        val tint = LiquidGlassPrefs.getTint(context)
        val bgColor = if (isDarkTheme) {
            Color.argb((46 + tint * 124).roundToInt().coerceIn(40, 185), 14, 18, 28)
        } else {
            Color.argb((64 + tint * 130).roundToInt().coerceIn(55, 205), 232, 238, 248)
        }
        setBackgroundColor(bgColor)
        rebuildButtons()
    }

    private fun rebuildButtons() {
        removeAllViews()
        val textPrimary = if (isDarkTheme) Color.argb(245, 244, 248, 255) else Color.argb(240, 20, 26, 38)
        val cardFill = if (isDarkTheme) Color.argb(68, 255, 255, 255) else Color.argb(170, 255, 255, 255)
        val accentFill = if (isDarkTheme) Color.argb(195, 38, 124, 255) else Color.argb(215, 28, 114, 245)
        val stroke = if (isDarkTheme) Color.argb(72, 255, 255, 255) else Color.argb(150, 255, 255, 255)

        fun makeBtn(label: String, action: EditAction, accent: Boolean = false): TextView {
            return TextView(context).apply {
                text = label
                textSize = 15f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                gravity = Gravity.CENTER
                setTextColor(if (accent) Color.WHITE else textPrimary)
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = 12f * density
                    setColor(if (accent) accentFill else cardFill)
                    setStroke((0.85f * density).toInt().coerceAtLeast(1), stroke)
                }
                setOnClickListener { listener?.onEditAction(action) }
            }
        }

        val rows = listOf(
            listOf(
                Triple("全选", EditAction.SELECT_ALL, false),
                Triple("↑", EditAction.UP, false),
                Triple("复制", EditAction.COPY, false),
                Triple("粘贴", EditAction.PASTE, false)
            ),
            listOf(
                Triple("←", EditAction.LEFT, false),
                Triple("↓", EditAction.DOWN, false),
                Triple("→", EditAction.RIGHT, false),
                Triple("剪切", EditAction.CUT, false)
            ),
            listOf(
                Triple("返回键盘", EditAction.CLOSE, true),
                Triple("⌫ 删除", EditAction.BACKSPACE, false)
            )
        )

        rows.forEachIndexed { rIdx, items ->
            val row = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER
            }
            items.forEachIndexed { cIdx, (label, action, accent) ->
                val btn = makeBtn(label, action, accent)
                val lp = LayoutParams(0, (58 * density).toInt(), 1f).apply {
                    if (cIdx > 0) marginStart = (8 * density).toInt()
                }
                row.addView(btn, lp)
            }
            val rLp = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                if (rIdx > 0) topMargin = (9 * density).toInt()
            }
            addView(row, rLp)
        }
    }
}
