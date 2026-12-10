package io.liquidime.android.keyboard

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.view.View
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.LinearLayout
import io.liquidime.android.engine.PinyinCandidate
import io.liquidime.android.shader.LiquidGlassPrefs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Unified input container combining [CandidateBarView] + ([LiquidKeyboardView] / [CandidateGridView])
 * + dedicated translucent glass bottom chin clearing OriginOS's system IME bar (🌐 / ⌄).
 */
class LiquidInputContainerView(context: Context) : LinearLayout(context) {

    val candidateBar = CandidateBarView(context)
    val keyboardView = LiquidKeyboardView(context)
    val candidateGrid = CandidateGridView(context).apply { visibility = View.GONE }

    private val density = resources.displayMetrics.density
    private val bottomChin = View(context)

    private val bodySlot = object : FrameLayout(context) {
        private val glyphPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            textSize = 28f * density
        }

        override fun dispatchDraw(canvas: Canvas) {
            super.dispatchDraw(canvas)
            if (keyboardView.visibility == View.VISIBLE) {
                val overlay = keyboardView.getActiveOverlayGlyph()
                if (overlay != null) {
                    val (glyph, coords) = overlay
                    val isDark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
                        Configuration.UI_MODE_NIGHT_YES
                    glyphPaint.color = if (isDark) Color.WHITE else Color.argb(245, 16, 20, 28)
                    glyphPaint.alpha = (coords[2] * 255f).toInt().coerceIn(0, 255)
                    val fm = glyphPaint.fontMetrics
                    val cy = coords[1] - (fm.ascent + fm.descent) * 0.5f
                    canvas.drawText(glyph, coords[0], cy, glyphPaint)
                }
            }
        }
    }

    var isGridExpanded: Boolean = false
        private set

    init {
        orientation = VERTICAL
        setBackgroundColor(Color.TRANSPARENT)
        addView(candidateBar, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        bodySlot.addView(keyboardView, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        bodySlot.addView(candidateGrid, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(bodySlot, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        // Dedicated bottom chin so OriginOS's 🌐 / ⌄ IME nav buttons never overlap bottom-row keys
        val minChinPx = (42f * density).toInt()
        addView(bottomChin, LayoutParams(LayoutParams.MATCH_PARENT, minChinPx))
        updateBottomChinColor()

        keyboardView.onLensOverlayChanged = { bodySlot.invalidate() }

        setOnApplyWindowInsetsListener { _, insets ->
            val navBottom = insets.getInsets(WindowInsets.Type.navigationBars()).bottom
            val targetH = max(minChinPx, navBottom)
            if (bottomChin.layoutParams.height != targetH) {
                bottomChin.layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, targetH)
            }
            insets
        }
    }

    private fun updateBottomChinColor() {
        val isDark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        val tint = LiquidGlassPrefs.getTint(context)
        val color = if (isDark) {
            Color.argb((46 + tint * 124).roundToInt().coerceIn(40, 185), 14, 18, 28)
        } else {
            Color.argb((64 + tint * 130).roundToInt().coerceIn(55, 205), 232, 238, 248)
        }
        bottomChin.setBackgroundColor(color)
    }

    fun refreshGlassPreferences() {
        updateBottomChinColor()
        candidateBar.refreshGlassPreferences()
        keyboardView.refreshGlassPreferences()
        candidateGrid.refreshGlassPreferences()
    }

    fun setCandidatesState(composing: String, candidates: List<PinyinCandidate>) {
        candidateBar.setState(composing, candidates)
        candidateGrid.setCandidates(candidates)
        if (candidates.isEmpty() && isGridExpanded) {
            setGridExpanded(false)
        }
    }

    fun setGridExpanded(expanded: Boolean) {
        isGridExpanded = expanded
        candidateBar.setExpandedState(expanded)
        keyboardView.visibility = if (expanded) View.GONE else View.VISIBLE
        candidateGrid.visibility = if (expanded) View.VISIBLE else View.GONE
    }
}
