package io.liquidime.android.keyboard

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Typeface
import android.view.Choreographer
import android.view.MotionEvent
import android.view.View
import io.liquidime.android.engine.PinyinCandidate
import io.liquidime.android.physics.UnboundedSpring1D
import io.liquidime.android.physics.UnboundedSpring2D
import io.liquidime.android.shader.LiquidGlassPrefs
import io.liquidime.android.shader.LiquidLensShader
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Translucent iOS 27 Floating Glass Sheet Candidate Bar + WeType Quick Toolbar (v1.4):
 * - Rounded top corners (18dp) with continuous top specular catchlight rim.
 * - Idle mode: 6-icon WeType-inspired Liquid Glass toolbar (工具 / 表情 / 剪贴板 / 编辑 / 单手 / 收起).
 * - Composing / Prediction mode: scrollable candidates + `✕` dismiss + `⌄`/`⌃` expand.
 */
class CandidateBarView(context: Context) : View(context), Choreographer.FrameCallback {

    enum class ToolbarAction {
        TOOLS,
        EMOJI,
        CLIPBOARD,
        EDIT_PAD,
        ONE_HAND,
        HIDE_KEYBOARD
    }

    interface OnCandidateListener {
        fun onCandidateSelected(candidate: PinyinCandidate)
        fun onCandidateHoverHaptic()
        fun onToggleExpandCandidates()
        fun onClearComposingRequested()
        fun onToolbarAction(action: ToolbarAction)
    }

    var listener: OnCandidateListener? = null

    private val density = resources.displayMetrics.density
    private var composingDisplay: String = ""
    private var candidates: List<PinyinCandidate> = emptyList()
    private var isExpanded = false
    private var activeToolbarSlot = -1

    private val itemLefts = FloatArray(64)
    private val itemRights = FloatArray(64)
    private var totalContentWidth = 0f

    private var scrollXOffset = 0f
    private var maxScroll = 0f
    private var downX = 0f
    private var lastMoveX = 0f
    private var isDraggingScroll = false
    private var hoveredIndex = -1
    private var touchX = 0f
    private var touchY = 0f

    private val expandBtnWidth = 42f * density
    private val clearBtnWidth = 36f * density

    private val lensPos = UnboundedSpring2D(stiffness = 620f, dampingRatio = 0.68f)
    private val lensHalfW = UnboundedSpring1D(stiffness = 520f, dampingRatio = 0.74f, initialValue = 28f * density)
    private val lensAlpha = UnboundedSpring1D(stiffness = 520f, dampingRatio = 0.78f, initialValue = 0f)
    private val pressGlow = UnboundedSpring1D(stiffness = 460f, dampingRatio = 0.80f, initialValue = 0f)

    private val lensShader: RuntimeShader = LiquidLensShader.create()
    private var shaderActive = false

    private var frameLoopRunning = false
    private var lastFrameNanos = 0L

    private val sheetPath = Path()
    private val sheetRadii = floatArrayOf(
        18f * density, 18f * density,
        18f * density, 18f * density,
        0f, 0f,
        0f, 0f
    )
    private val sheetRect = RectF()
    private val pillRect = RectF()

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val topRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.0f * density
    }
    private val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 0.8f * density }
    private val actionBgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val toolbarPillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val toolbarActivePillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val toolbarPillStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 0.75f * density
    }
    private val toolbarIconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        textSize = 17.5f * density
        textAlign = Paint.Align.CENTER
    }
    private val actionIconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        textSize = 17f * density
        textAlign = Paint.Align.CENTER
    }
    private val pinyinPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        textSize = 11.5f * density
    }
    private val candPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        textSize = 18.5f * density
        textAlign = Paint.Align.CENTER
    }
    private val topCandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        textSize = 19f * density
        textAlign = Paint.Align.CENTER
    }

    private val isDarkTheme: Boolean
        get() = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

    init {
        setWillNotDraw(false)
        applyThemeColors()
    }

    fun setActiveToolbarSlot(slot: Int) {
        if (activeToolbarSlot != slot) {
            activeToolbarSlot = slot
            invalidate()
        }
    }

    fun refreshGlassPreferences() {
        applyThemeColors()
        invalidate()
    }

    private fun applyThemeColors() {
        val tint = LiquidGlassPrefs.getTint(context)
        if (isDarkTheme) {
            val bgAlpha = (46 + tint * 124).roundToInt().coerceIn(40, 185)
            bgPaint.color = Color.argb(bgAlpha, 14, 18, 28)
            actionBgPaint.color = Color.argb((bgAlpha + 22).coerceAtMost(210), 20, 25, 38)
            topRimPaint.color = Color.argb(128, 255, 255, 255)
            dividerPaint.color = Color.argb(46, 255, 255, 255)
            toolbarPillPaint.color = Color.argb(56, 255, 255, 255)
            toolbarActivePillPaint.color = Color.argb(168, 38, 124, 255)
            toolbarPillStrokePaint.color = Color.argb(66, 255, 255, 255)
            toolbarIconPaint.color = Color.argb(235, 232, 240, 252)
            actionIconPaint.color = Color.argb(232, 214, 224, 242)
            pinyinPaint.color = Color.argb(225, 125, 200, 255)
            candPaint.color = Color.argb(242, 242, 246, 252)
            topCandPaint.color = Color.WHITE
        } else {
            val bgAlpha = (64 + tint * 130).roundToInt().coerceIn(55, 205)
            bgPaint.color = Color.argb(bgAlpha, 232, 238, 248)
            actionBgPaint.color = Color.argb((bgAlpha + 18).coerceAtMost(220), 224, 232, 244)
            topRimPaint.color = Color.argb(220, 255, 255, 255)
            dividerPaint.color = Color.argb(35, 15, 23, 42)
            toolbarPillPaint.color = Color.argb(135, 255, 255, 255)
            toolbarActivePillPaint.color = Color.argb(190, 28, 114, 245)
            toolbarPillStrokePaint.color = Color.argb(150, 255, 255, 255)
            toolbarIconPaint.color = Color.argb(232, 26, 34, 52)
            actionIconPaint.color = Color.argb(225, 36, 46, 66)
            pinyinPaint.color = Color.argb(235, 20, 96, 210)
            candPaint.color = Color.argb(240, 22, 28, 40)
            topCandPaint.color = Color.argb(252, 8, 12, 22)
        }
    }

    fun setExpandedState(expanded: Boolean) {
        if (isExpanded != expanded) {
            isExpanded = expanded
            invalidate()
        }
    }

    fun setState(composing: String, list: List<PinyinCandidate>) {
        composingDisplay = composing
        candidates = if (list.size > 64) list.subList(0, 64) else list
        scrollXOffset = 0f
        hoveredIndex = -1
        measureCandidates()
        invalidate()
    }

    private fun isIdleToolbarMode(): Boolean = composingDisplay.isEmpty() && candidates.isEmpty()

    private fun actionZoneWidth(): Float {
        if (candidates.isEmpty()) return 0f
        return expandBtnWidth + clearBtnWidth
    }

    private fun measureCandidates() {
        var cursor = 14f * density
        val padH = 14f * density
        for (i in candidates.indices) {
            val paint = if (i == 0) topCandPaint else candPaint
            val w = max(paint.measureText(candidates[i].text) + padH * 2f, 44f * density)
            itemLefts[i] = cursor
            itemRights[i] = cursor + w
            cursor += w + 4f * density
        }
        totalContentWidth = cursor + 12f * density
        val usableWidth = (width - actionZoneWidth()).coerceAtLeast(1f)
        maxScroll = max(0f, totalContentWidth - usableWidth)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), (48f * density).toInt())
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        sheetRect.set(0f, 0f, w.toFloat(), h.toFloat())
        sheetPath.reset()
        sheetPath.addRoundRect(sheetRect, sheetRadii, Path.Direction.CW)
        measureCandidates()
    }

    override fun onConfigurationChanged(newConfig: Configuration?) {
        super.onConfigurationChanged(newConfig)
        applyThemeColors()
        invalidate()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        frameLoopRunning = false
        Choreographer.getInstance().removeFrameCallback(this)
    }

    override fun onDraw(canvas: Canvas) {
        if (width <= 0 || height <= 0) return

        canvas.save()
        canvas.clipPath(sheetPath)
        canvas.drawPath(sheetPath, bgPaint)

        if (isIdleToolbarMode()) {
            drawIdleToolbar(canvas)
        } else {
            val actionW = actionZoneWidth()
            val clipRight = (width - actionW).coerceAtLeast(0f)

            canvas.save()
            canvas.clipRect(0f, 0f, clipRight, height.toFloat())
            if (composingDisplay.isNotEmpty()) {
                canvas.drawText(composingDisplay, 16f * density, 14f * density, pinyinPaint)
            }
            val rowCenterY = if (composingDisplay.isNotEmpty()) height * 0.68f else height * 0.52f
            for (i in candidates.indices) {
                val left = itemLefts[i] - scrollXOffset
                val right = itemRights[i] - scrollXOffset
                if (right < 0f || left > clipRight) continue
                val paint = if (i == 0) topCandPaint else candPaint
                val fm = paint.fontMetrics
                val baseline = rowCenterY - (fm.ascent + fm.descent) * 0.5f
                canvas.drawText(candidates[i].text, (left + right) * 0.5f, baseline, paint)
            }
            canvas.restore()

            if (actionW > 0f) {
                canvas.drawRect(clipRight, 0f, width.toFloat(), height.toFloat(), actionBgPaint)
                canvas.drawLine(clipRight, 10f * density, clipRight, height - 10f * density, dividerPaint)

                val fm = actionIconPaint.fontMetrics
                val cy = height * 0.5f - (fm.ascent + fm.descent) * 0.5f
                val clearCx = clipRight + clearBtnWidth * 0.5f
                canvas.drawText("✕", clearCx, cy, actionIconPaint)

                val expandCx = width - expandBtnWidth * 0.5f
                canvas.drawText(if (isExpanded) "⌃" else "⌄", expandCx, cy, actionIconPaint)
            }
        }
        canvas.restore()

        // Crisp rounded top glass rim catchlight
        canvas.drawPath(sheetPath, topRimPaint)

        val alpha = lensAlpha.value.coerceIn(0f, 1f)
        if (alpha > 0.002f) {
            updateShaderUniforms(alpha)
            setRenderEffect(RenderEffect.createRuntimeShaderEffect(lensShader, "backdrop"))
            shaderActive = true
        } else if (shaderActive) {
            setRenderEffect(null)
            shaderActive = false
        }
    }

    private fun drawIdleToolbar(canvas: Canvas) {
        val count = TOOLBAR_ICONS.size
        val sidePad = 10f * density
        val usableW = (width - sidePad * 2f).coerceAtLeast(1f)
        val slotW = usableW / count
        val pillRadius = 15f * density
        val pillHalfH = 15f * density
        val cy = height * 0.52f
        val fm = toolbarIconPaint.fontMetrics
        val textY = cy - (fm.ascent + fm.descent) * 0.5f
        val savedColor = toolbarIconPaint.color

        for (i in 0 until count) {
            val cx = sidePad + slotW * (i + 0.5f)
            val pillHalfW = minOf(slotW * 0.40f, 22f * density)
            pillRect.set(cx - pillHalfW, cy - pillHalfH, cx + pillHalfW, cy + pillHalfH)
            val isActive = i == activeToolbarSlot
            canvas.drawRoundRect(
                pillRect,
                pillRadius,
                pillRadius,
                if (isActive) toolbarActivePillPaint else toolbarPillPaint
            )
            canvas.drawRoundRect(pillRect, pillRadius, pillRadius, toolbarPillStrokePaint)
            toolbarIconPaint.color = if (isActive) Color.WHITE else savedColor
            canvas.drawText(TOOLBAR_ICONS[i], cx, textY, toolbarIconPaint)
        }
        toolbarIconPaint.color = savedColor
    }

    private fun updateShaderUniforms(alpha: Float) {
        val cy = if (composingDisplay.isNotEmpty()) height * 0.66f else height * 0.52f
        lensShader.setFloatUniform("uResolution", width.toFloat(), height.toFloat())
        lensShader.setFloatUniform("uLensCenter", lensPos.x.value, cy)
        lensShader.setFloatUniform("uLensHalfSize", lensHalfW.value, 16.5f * density)
        lensShader.setFloatUniform("uSquircleExp", 4.0f)
        lensShader.setFloatUniform("uBevelWidth", 12f * density)
        lensShader.setFloatUniform("uLensAlpha", alpha)
        lensShader.setFloatUniform("uStretchAxis", lensPos.axisX, lensPos.axisY)
        lensShader.setFloatUniform("uStretch", lensPos.stretch)
        if (candidates.isNotEmpty()) {
            val topCenter = ((itemLefts[0] + itemRights[0]) * 0.5f) - scrollXOffset
            val topHalfW = (itemRights[0] - itemLefts[0]) * 0.42f
            lensShader.setFloatUniform("uMergeCenter", topCenter, cy)
            lensShader.setFloatUniform("uMergeHalfSize", topHalfW, 14f * density)
            lensShader.setFloatUniform("uMergeSmoothK", 16f * density)
        } else {
            lensShader.setFloatUniform("uMergeCenter", 0f, 0f)
            lensShader.setFloatUniform("uMergeHalfSize", 0f, 0f)
            lensShader.setFloatUniform("uMergeSmoothK", 0f)
        }
        lensShader.setFloatUniform("uTouchPos", touchX, touchY)
        lensShader.setFloatUniform("uPressIntensity", pressGlow.value.coerceIn(0f, 1f))
        lensShader.setFloatUniform("uRefractionPx", 14f * density)
        lensShader.setFloatUniform("uDispersion", 0.22f)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (isIdleToolbarMode()) {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> return true
                MotionEvent.ACTION_UP -> {
                    val sidePad = 10f * density
                    val usableW = (width - sidePad * 2f).coerceAtLeast(1f)
                    val slot = (((event.x - sidePad) / usableW) * TOOLBAR_ACTIONS.size)
                        .toInt()
                        .coerceIn(0, TOOLBAR_ACTIONS.lastIndex)
                    listener?.onToolbarAction(TOOLBAR_ACTIONS[slot])
                    return true
                }
            }
            return true
        }

        if (candidates.isEmpty()) return false
        val actionW = actionZoneWidth()
        val actionLeft = width - actionW

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = event.x
                lastMoveX = event.x
                touchX = event.x
                touchY = event.y
                isDraggingScroll = false
                if (event.x >= actionLeft) {
                    hoveredIndex = -1
                    return true
                }
                val idx = findCandidateAt(event.x)
                hoveredIndex = idx
                if (idx >= 0) {
                    val cx = ((itemLefts[idx] + itemRights[idx]) * 0.5f) - scrollXOffset
                    val hw = (itemRights[idx] - itemLefts[idx]) * 0.48f
                    lensPos.snapTo(cx, height * 0.66f)
                    lensHalfW.snapTo(hw)
                    lensAlpha.target = 1f
                    pressGlow.snapTo(1f)
                    pressGlow.target = 0.35f
                    startLoop()
                }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (downX >= actionLeft) return true
                val dx = event.x - lastMoveX
                lastMoveX = event.x
                touchX = event.x
                touchY = event.y
                if (!isDraggingScroll && abs(event.x - downX) > 10f * density && maxScroll > 0f) {
                    isDraggingScroll = true
                }
                if (isDraggingScroll) {
                    scrollXOffset = (scrollXOffset - dx).coerceIn(0f, maxScroll)
                    invalidate()
                } else if (event.x < actionLeft) {
                    val idx = findCandidateAt(event.x)
                    if (idx >= 0 && idx != hoveredIndex) {
                        hoveredIndex = idx
                        listener?.onCandidateHoverHaptic()
                    }
                    if (idx >= 0) {
                        val cx = ((itemLefts[idx] + itemRights[idx]) * 0.5f) - scrollXOffset
                        lensPos.setTarget(cx, height * 0.66f)
                        lensHalfW.target = (itemRights[idx] - itemLefts[idx]) * 0.48f
                        startLoop()
                    }
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (downX >= actionLeft && event.x >= actionLeft) {
                    if (event.x >= width - expandBtnWidth) {
                        listener?.onToggleExpandCandidates()
                    } else {
                        listener?.onClearComposingRequested()
                    }
                    return true
                }
                if (!isDraggingScroll && event.x < actionLeft) {
                    val idx = findCandidateAt(event.x)
                    if (idx in candidates.indices) {
                        listener?.onCandidateSelected(candidates[idx])
                    }
                }
                hoveredIndex = -1
                lensAlpha.target = 0f
                pressGlow.target = 0f
                startLoop()
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                hoveredIndex = -1
                lensAlpha.target = 0f
                pressGlow.target = 0f
                startLoop()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun findCandidateAt(x: Float): Int {
        val contentX = x + scrollXOffset
        for (i in candidates.indices) {
            if (contentX >= itemLefts[i] && contentX <= itemRights[i]) return i
        }
        return -1
    }

    private fun startLoop() {
        if (!frameLoopRunning) {
            frameLoopRunning = true
            lastFrameNanos = System.nanoTime()
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (!frameLoopRunning) return
        val dt = ((frameTimeNanos - lastFrameNanos) * 1e-9f).coerceIn(0.001f, 0.033f)
        lastFrameNanos = frameTimeNanos

        val m1 = lensPos.step(dt)
        val m2 = lensHalfW.step(dt)
        val m3 = lensAlpha.step(dt)
        val m4 = pressGlow.step(dt)
        invalidate()

        if (m1 || m2 || m3 || m4) {
            Choreographer.getInstance().postFrameCallback(this)
        } else {
            frameLoopRunning = false
        }
    }

    companion object {
        private val TOOLBAR_ICONS = arrayOf("❖", "☺", "⎘", "⇄", "◧", "⌄")
        private val TOOLBAR_ACTIONS = arrayOf(
            ToolbarAction.TOOLS,
            ToolbarAction.EMOJI,
            ToolbarAction.CLIPBOARD,
            ToolbarAction.EDIT_PAD,
            ToolbarAction.ONE_HAND,
            ToolbarAction.HIDE_KEYBOARD
        )
    }
}
