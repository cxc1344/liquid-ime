package io.liquidime.android.keyboard

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import io.liquidime.android.engine.ClipboardStore
import io.liquidime.android.engine.PinyinCandidate
import io.liquidime.android.shader.LiquidGlassPrefs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Unified v1.4 Input Container combining:
 * - [CandidateBarView] (with WeType-style 6-icon idle Liquid Glass toolbar)
 * - Switchable body panels: [LiquidKeyboardView], [CandidateGridView], [EmojiPanelView],
 *   [ClipboardPanelView], [ToolPanelView], and [LiquidEditPanelView]
 * - One-handed mode docking (Full / Right / Left) with quick side-swap & expand rail
 * - Dedicated >=42dp translucent glass bottom chin clearing OriginOS's system IME bar (🌐 / ⌄).
 */
class LiquidInputContainerView(
    context: Context,
    clipboardStore: ClipboardStore
) : LinearLayout(context) {

    enum class ActivePanel {
        KEYBOARD,
        CANDIDATE_GRID,
        EMOJI,
        CLIPBOARD,
        TOOLS,
        EDIT_PAD
    }

    val candidateBar = CandidateBarView(context)
    val keyboardView = LiquidKeyboardView(context)
    val candidateGrid = CandidateGridView(context).apply { visibility = View.GONE }
    val emojiPanel = EmojiPanelView(context).apply { visibility = View.GONE }
    val clipboardPanel = ClipboardPanelView(context, clipboardStore).apply { visibility = View.GONE }
    val toolPanel = ToolPanelView(context).apply { visibility = View.GONE }
    val editPanel = LiquidEditPanelView(context).apply { visibility = View.GONE }

    var onOneHandModeChanged: (() -> Unit)? = null

    private val density = resources.displayMetrics.density
    private val bottomChin = View(context)

    private val bodyRow = LinearLayout(context).apply {
        orientation = HORIZONTAL
        setBackgroundColor(Color.TRANSPARENT)
    }

    private val oneHandRail = LinearLayout(context).apply {
        orientation = VERTICAL
        gravity = Gravity.CENTER
        visibility = View.GONE
        setPadding((6 * density).toInt(), (16 * density).toInt(), (6 * density).toInt(), (16 * density).toInt())
    }
    private val railSwapBtn = TextView(context)
    private val railExpandBtn = TextView(context)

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

    var activePanel: ActivePanel = ActivePanel.KEYBOARD
        private set

    val isGridExpanded: Boolean
        get() = activePanel == ActivePanel.CANDIDATE_GRID

    init {
        orientation = VERTICAL
        setBackgroundColor(Color.TRANSPARENT)
        addView(candidateBar, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        bodySlot.addView(keyboardView, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        bodySlot.addView(candidateGrid, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        bodySlot.addView(emojiPanel, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        bodySlot.addView(clipboardPanel, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        bodySlot.addView(toolPanel, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        bodySlot.addView(editPanel, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        buildOneHandRail()
        bodyRow.addView(bodySlot, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))
        addView(bodyRow, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))

        // Dedicated bottom chin so OriginOS's 🌐 / ⌄ IME nav buttons never overlap bottom-row keys
        val minChinPx = (42f * density).toInt()
        addView(bottomChin, LayoutParams(LayoutParams.MATCH_PARENT, minChinPx))
        refreshGlassPreferences()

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

    private fun buildOneHandRail() {
        railSwapBtn.apply {
            text = "⇄"
            textSize = 18f
            gravity = Gravity.CENTER
            setOnClickListener {
                val cur = LiquidGlassPrefs.getOneHandMode(context)
                val next = if (cur == LiquidGlassPrefs.ONE_HAND_RIGHT) {
                    LiquidGlassPrefs.ONE_HAND_LEFT
                } else {
                    LiquidGlassPrefs.ONE_HAND_RIGHT
                }
                LiquidGlassPrefs.setOneHandMode(context, next)
                applyOneHandLayout()
                onOneHandModeChanged?.invoke()
            }
        }
        railExpandBtn.apply {
            text = "⤢"
            textSize = 18f
            gravity = Gravity.CENTER
            setOnClickListener {
                LiquidGlassPrefs.setOneHandMode(context, LiquidGlassPrefs.ONE_HAND_OFF)
                applyOneHandLayout()
                onOneHandModeChanged?.invoke()
            }
        }
        val btnSize = (42 * density).toInt()
        oneHandRail.addView(railSwapBtn, LayoutParams(btnSize, btnSize).apply {
            bottomMargin = (16 * density).toInt()
        })
        oneHandRail.addView(railExpandBtn, LayoutParams(btnSize, btnSize))
    }

    fun applyOneHandLayout() {
        val mode = LiquidGlassPrefs.getOneHandMode(context)
        bodyRow.removeAllViews()
        when (mode) {
            LiquidGlassPrefs.ONE_HAND_RIGHT -> {
                oneHandRail.visibility = View.VISIBLE
                bodyRow.addView(oneHandRail, LayoutParams(0, LayoutParams.MATCH_PARENT, 0.18f))
                bodyRow.addView(bodySlot, LayoutParams(0, LayoutParams.WRAP_CONTENT, 0.82f))
            }
            LiquidGlassPrefs.ONE_HAND_LEFT -> {
                oneHandRail.visibility = View.VISIBLE
                bodyRow.addView(bodySlot, LayoutParams(0, LayoutParams.WRAP_CONTENT, 0.82f))
                bodyRow.addView(oneHandRail, LayoutParams(0, LayoutParams.MATCH_PARENT, 0.18f))
            }
            else -> {
                oneHandRail.visibility = View.GONE
                bodyRow.addView(bodySlot, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            }
        }
        bodyRow.requestLayout()
    }

    private fun updateBackdropColors() {
        val isDark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        val tint = LiquidGlassPrefs.getTint(context)
        val color = if (isDark) {
            Color.argb((46 + tint * 124).roundToInt().coerceIn(40, 185), 14, 18, 28)
        } else {
            Color.argb((64 + tint * 130).roundToInt().coerceIn(55, 205), 232, 238, 248)
        }
        bottomChin.setBackgroundColor(color)
        oneHandRail.setBackgroundColor(color)

        val pillFill = if (isDark) Color.argb(66, 255, 255, 255) else Color.argb(165, 255, 255, 255)
        val pillStroke = if (isDark) Color.argb(72, 255, 255, 255) else Color.argb(150, 255, 255, 255)
        val textCol = if (isDark) Color.WHITE else Color.argb(235, 22, 28, 42)
        listOf(railSwapBtn, railExpandBtn).forEach { btn ->
            btn.setTextColor(textCol)
            btn.background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(pillFill)
                setStroke((0.8f * density).toInt().coerceAtLeast(1), pillStroke)
            }
        }
    }

    fun refreshGlassPreferences() {
        updateBackdropColors()
        applyOneHandLayout()
        candidateBar.refreshGlassPreferences()
        keyboardView.refreshGlassPreferences()
        candidateGrid.refreshGlassPreferences()
        emojiPanel.refreshGlassPreferences()
        clipboardPanel.refreshGlassPreferences()
        toolPanel.refreshGlassPreferences()
        editPanel.refreshGlassPreferences()
    }

    fun setCandidatesState(composing: String, candidates: List<PinyinCandidate>) {
        candidateBar.setState(composing, candidates)
        candidateGrid.setCandidates(candidates)
        if (candidates.isEmpty() && activePanel == ActivePanel.CANDIDATE_GRID) {
            setActivePanel(ActivePanel.KEYBOARD)
        }
    }

    fun setGridExpanded(expanded: Boolean) {
        setActivePanel(if (expanded) ActivePanel.CANDIDATE_GRID else ActivePanel.KEYBOARD)
    }

    fun setActivePanel(panel: ActivePanel) {
        activePanel = panel
        keyboardView.visibility = if (panel == ActivePanel.KEYBOARD) View.VISIBLE else View.GONE
        candidateGrid.visibility = if (panel == ActivePanel.CANDIDATE_GRID) View.VISIBLE else View.GONE
        emojiPanel.visibility = if (panel == ActivePanel.EMOJI) View.VISIBLE else View.GONE
        clipboardPanel.visibility = if (panel == ActivePanel.CLIPBOARD) View.VISIBLE else View.GONE
        toolPanel.visibility = if (panel == ActivePanel.TOOLS) View.VISIBLE else View.GONE
        editPanel.visibility = if (panel == ActivePanel.EDIT_PAD) View.VISIBLE else View.GONE

        candidateBar.setExpandedState(panel == ActivePanel.CANDIDATE_GRID)
        val activeSlot = when (panel) {
            ActivePanel.TOOLS -> 0
            ActivePanel.EMOJI -> 1
            ActivePanel.CLIPBOARD -> 2
            ActivePanel.EDIT_PAD -> 3
            else -> if (LiquidGlassPrefs.getOneHandMode(context) != LiquidGlassPrefs.ONE_HAND_OFF) 4 else -1
        }
        candidateBar.setActiveToolbarSlot(activeSlot)
        if (panel == ActivePanel.CLIPBOARD) clipboardPanel.refreshContent()
        if (panel == ActivePanel.TOOLS) toolPanel.rebuildGrid()
    }
}
