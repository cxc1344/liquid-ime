package io.liquidime.android.keyboard

import android.content.Context
import android.view.View
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.LinearLayout
import io.liquidime.android.engine.PinyinCandidate

/**
 * Unified input container combining [CandidateBarView] + ([LiquidKeyboardView] / [CandidateGridView])
 * with automatic OriginOS gesture navigation-bar bottom inset padding.
 */
class LiquidInputContainerView(context: Context) : LinearLayout(context) {

    val candidateBar = CandidateBarView(context)
    val keyboardView = LiquidKeyboardView(context)
    val candidateGrid = CandidateGridView(context).apply { visibility = View.GONE }

    private val bodySlot = FrameLayout(context)
    var isGridExpanded: Boolean = false
        private set

    init {
        orientation = VERTICAL
        addView(candidateBar, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        bodySlot.addView(keyboardView, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        bodySlot.addView(candidateGrid, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        addView(bodySlot, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        // Respect vivo OriginOS bottom gesture pill inset so bottom row keys never trigger accidental Home swipe
        setOnApplyWindowInsetsListener { v, insets ->
            val navBottom = insets.getInsets(WindowInsets.Type.navigationBars()).bottom
            v.setPadding(0, 0, 0, navBottom)
            insets
        }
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
