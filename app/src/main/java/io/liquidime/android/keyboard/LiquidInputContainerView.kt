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

/**
 * Unified input container combining [CandidateBarView] + ([LiquidKeyboardView] / [CandidateGridView]).
 *
 * Also renders the floating magnified lens glyph in [dispatchDraw] ABOVE [LiquidKeyboardView]
 * so foreground ink stays razor-sharp while the glass backdrop underneath refracts via AGSL.
 */
class LiquidInputContainerView(context: Context) : LinearLayout(context) {

    val candidateBar = CandidateBarView(context)
    val keyboardView = LiquidKeyboardView(context)
    val candidateGrid = CandidateGridView(context).apply { visibility = View.GONE }

    private val density = resources.displayMetrics.density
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

        keyboardView.onLensOverlayChanged = { bodySlot.invalidate() }

        setOnApplyWindowInsetsListener { v, insets ->
            val navBottom = insets.getInsets(WindowInsets.Type.navigationBars()).bottom
            v.setPadding(0, 0, 0, navBottom)
            insets
        }
    }

    fun refreshGlassPreferences() {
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
