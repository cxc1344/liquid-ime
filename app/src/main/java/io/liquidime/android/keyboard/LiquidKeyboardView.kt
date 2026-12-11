package io.liquidime.android.keyboard

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.view.Choreographer
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.inputmethod.EditorInfo
import io.liquidime.android.physics.UnboundedSpring1D
import io.liquidime.android.physics.UnboundedSpring2D
import io.liquidime.android.shader.LiquidGlassPrefs
import io.liquidime.android.shader.LiquidLensShader
import io.liquidime.android.shader.OpticalProfile
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * High-performance 120Hz True Transparent Liquid Glass keyboard view (v1.3).
 *
 * Upgrades:
 * - Uniform per-key glass inner rim + crisp top-edge specular catchlight on every keycap.
 * - Dynamic Enter key label ("发送" / "搜索" / "完成" / "前往" / "下一项" / "↵").
 * - Subtle top-row digit hints (`1..0` on `q..p`) with 280ms long-press direct digit input.
 * - Active keycap luminous boost underneath the floating AGSL Liquid Lens.
 */
class LiquidKeyboardView(context: Context) : View(context), Choreographer.FrameCallback {

    interface OnKeyActionListener {
        fun onKeyPressFeedback(isModifier: Boolean)
        fun onEdgeBounceFeedback()
        fun onCommitKey(key: KeyItem, shiftState: ShiftState, isChineseMode: Boolean)
        fun onCommitDigit(digit: Char)
        fun onBackspaceRepeat()
        fun onClearComposingGesture()
        fun onCursorMove(deltaSteps: Int)
        fun onLanguageModeChanged(isChineseMode: Boolean)
        fun onEmojiKeyPressed()
    }

    var listener: OnKeyActionListener? = null
    var onLensOverlayChanged: (() -> Unit)? = null

    private val density = resources.displayMetrics.density
    private val qwertyLayout = QwertyLayout()
    private val symbolLayout1 = SymbolLayout(secondary = false)
    private val symbolLayout2 = SymbolLayout(secondary = true)

    private var keyboardMode = KeyboardMode.ALPHA
    private var shiftState = ShiftState.OFF
    private var isChineseMode = true
    private var imeActionLabel = "换行"
    private var lastShiftTapMs = 0L

    private var activeRows: List<List<KeyItem>> = qwertyLayout.rows
    private var activeKeys: List<KeyItem> = qwertyLayout.allKeys

    private var activePointerId = MotionEvent.INVALID_POINTER_ID
    private var activeKey: KeyItem? = null
    private var touchX = 0f
    private var touchY = 0f
    private var spaceGlideActive = false
    private var spaceDownX = 0f
    private var spaceLastStepX = 0f
    private var backspaceDownX = 0f
    private var backspaceSwipeCleared = false
    private var longPressDigitCommitted = false
    private var edgeBounced = false
    private var velocityTracker: VelocityTracker? = null

    private val mainHandler = Handler(Looper.getMainLooper())
    private var isRepeatingBackspace = false
    private val backspaceRepeatRunnable = object : Runnable {
        override fun run() {
            if (isRepeatingBackspace && activeKey?.code == KeyCode.BACKSPACE && !backspaceSwipeCleared) {
                listener?.onBackspaceRepeat()
                mainHandler.postDelayed(this, 55L)
            }
        }
    }
    private val longPressDigitRunnable = Runnable {
        val k = activeKey
        if (keyboardMode == KeyboardMode.ALPHA && k != null) {
            if (k.code == KeyCode.CHAR) {
                val digit = TOP_ROW_DIGITS[k.primaryChar]
                if (digit != null) {
                    longPressDigitCommitted = true
                    listener?.onKeyPressFeedback(isModifier = true)
                    listener?.onCommitDigit(digit)
                }
            } else if (k.code == KeyCode.COMMA) {
                longPressDigitCommitted = true
                listener?.onKeyPressFeedback(isModifier = true)
                listener?.onCommitDigit(if (isChineseMode) '。' else '.')
            }
        }
    }

    private val lensPos = UnboundedSpring2D(stiffness = 680f, dampingRatio = 0.68f)
    private val lensAlpha = UnboundedSpring1D(stiffness = 560f, dampingRatio = 0.78f, initialValue = 0f)
    private val lensHalfW = UnboundedSpring1D(stiffness = 520f, dampingRatio = 0.72f, initialValue = 32f * density)
    private val lensHalfH = UnboundedSpring1D(stiffness = 520f, dampingRatio = 0.72f, initialValue = 36f * density)
    private val pressGlow = UnboundedSpring1D(stiffness = 460f, dampingRatio = 0.80f, initialValue = 0f)

    private val lensShader: RuntimeShader = LiquidLensShader.create()
    private var shaderActive = false

    private var frameLoopRunning = false
    private var lastFrameNanos = 0L

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val keyFillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val keyPressedFillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val funcKeyFillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val enterKeyFillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val keyOuterRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 0.6f * density
    }
    private val keyInnerRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 0.85f * density
    }
    private val keyTopCatchlightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = 1.15f * density
        strokeCap = Paint.Cap.ROUND
    }
    private val keyTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    }
    private val subDigitPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        textSize = 9.5f * density
    }
    private val funcTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private val enterTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
    }
    private val insetRect = RectF()

    private val isDarkTheme: Boolean
        get() = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

    init {
        isFocusable = false
        isClickable = true
        setWillNotDraw(false)
        applyThemeColors()
    }

    fun setImeAction(action: Int) {
        val next = when (action) {
            EditorInfo.IME_ACTION_SEND -> "发送"
            EditorInfo.IME_ACTION_SEARCH -> "搜索"
            EditorInfo.IME_ACTION_GO -> "前往"
            EditorInfo.IME_ACTION_DONE -> "完成"
            EditorInfo.IME_ACTION_NEXT -> "下一项"
            else -> "换行"
        }
        if (imeActionLabel != next) {
            imeActionLabel = next
            invalidate()
        }
    }

    fun refreshGlassPreferences() {
        applyThemeColors()
        requestLayout()
        invalidate()
    }

    private fun applyThemeColors() {
        val tint = LiquidGlassPrefs.getTint(context)
        if (isDarkTheme) {
            val bgAlpha = (46 + tint * 124).roundToInt().coerceIn(40, 185)
            val keyAlpha = (60 + tint * 78).roundToInt().coerceIn(50, 150)
            val funcAlpha = (44 + tint * 68).roundToInt().coerceIn(36, 126)
            bgPaint.color = Color.argb(bgAlpha, 14, 18, 28)
            keyFillPaint.color = Color.argb(keyAlpha, 255, 255, 255)
            keyPressedFillPaint.color = Color.argb((keyAlpha + 48).coerceAtMost(215), 255, 255, 255)
            funcKeyFillPaint.color = Color.argb(funcAlpha, 160, 178, 210)
            enterKeyFillPaint.color = Color.argb(188, 38, 124, 255)
            keyOuterRimPaint.color = Color.argb(52, 0, 0, 0)
            keyInnerRimPaint.color = Color.argb(76, 255, 255, 255)
            keyTopCatchlightPaint.color = Color.argb(150, 255, 255, 255)
            keyTextPaint.color = Color.argb(248, 248, 250, 255)
            subDigitPaint.color = Color.argb(128, 210, 222, 240)
            funcTextPaint.color = Color.argb(232, 224, 232, 246)
            enterTextPaint.color = Color.WHITE
        } else {
            val bgAlpha = (64 + tint * 130).roundToInt().coerceIn(55, 205)
            val keyAlpha = (128 + tint * 95).roundToInt().coerceIn(115, 230)
            val funcAlpha = (92 + tint * 85).roundToInt().coerceIn(80, 190)
            bgPaint.color = Color.argb(bgAlpha, 232, 238, 248)
            keyFillPaint.color = Color.argb(keyAlpha, 255, 255, 255)
            keyPressedFillPaint.color = Color.argb(245, 255, 255, 255)
            funcKeyFillPaint.color = Color.argb(funcAlpha, 205, 214, 230)
            enterKeyFillPaint.color = Color.argb(210, 28, 114, 245)
            keyOuterRimPaint.color = Color.argb(34, 15, 23, 42)
            keyInnerRimPaint.color = Color.argb(175, 255, 255, 255)
            keyTopCatchlightPaint.color = Color.argb(240, 255, 255, 255)
            keyTextPaint.color = Color.argb(242, 16, 20, 30)
            subDigitPaint.color = Color.argb(125, 55, 68, 90)
            funcTextPaint.color = Color.argb(225, 36, 44, 60)
            enterTextPaint.color = Color.WHITE
        }
        keyTextPaint.textSize = 21f * density
        funcTextPaint.textSize = 14.5f * density
        enterTextPaint.textSize = 14.5f * density
    }

    private fun rebuildActiveLayout() {
        activeRows = when (keyboardMode) {
            KeyboardMode.ALPHA -> qwertyLayout.rows
            KeyboardMode.SYMBOLS_1 -> symbolLayout1.buildRows(isChineseMode)
            KeyboardMode.SYMBOLS_2 -> symbolLayout2.buildRows(isChineseMode)
        }
        activeKeys = activeRows.flatten()
        if (width > 0 && height > 0) {
            SymbolLayout.layoutRows(
                rows = activeRows,
                width = width.toFloat(),
                height = height.toFloat(),
                topPadding = 6f * density,
                bottomPadding = 10f * density,
                sidePadding = 5f * density,
                hGap = 5.5f * density,
                vGap = 9f * density,
                insetRow1 = keyboardMode == KeyboardMode.ALPHA
            )
        }
        invalidate()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val h = (LiquidGlassPrefs.getKeyboardHeightDp(context) * density).toInt()
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), h)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        rebuildActiveLayout()
    }

    override fun onConfigurationChanged(newConfig: Configuration?) {
        super.onConfigurationChanged(newConfig)
        applyThemeColors()
        invalidate()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        stopFrameLoop()
        stopBackspaceRepeat()
        mainHandler.removeCallbacks(longPressDigitRunnable)
        velocityTracker?.recycle()
        velocityTracker = null
    }

    override fun onDraw(canvas: Canvas) {
        if (width <= 0 || height <= 0) return

        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)

        val cornerR = 11f * density
        val textCenterOffset = -(keyTextPaint.fontMetrics.ascent + keyTextPaint.fontMetrics.descent) * 0.5f
        val funcCenterOffset = -(funcTextPaint.fontMetrics.ascent + funcTextPaint.fontMetrics.descent) * 0.5f
        val enterCenterOffset = -(enterTextPaint.fontMetrics.ascent + enterTextPaint.fontMetrics.descent) * 0.5f
        val isAlpha = keyboardMode == KeyboardMode.ALPHA

        for (i in activeKeys.indices) {
            val key = activeKeys[i]
            val isPressed = key === activeKey && lensAlpha.value > 0.1f
            val fillPaint = when {
                key.code == KeyCode.ENTER -> enterKeyFillPaint
                isPressed -> keyPressedFillPaint
                key.isFunctional -> funcKeyFillPaint
                else -> keyFillPaint
            }

            // 1. Glass body + outer dark contrast hairline + uniform inner rim
            canvas.drawRoundRect(key.bounds, cornerR, cornerR, fillPaint)
            canvas.drawRoundRect(key.bounds, cornerR, cornerR, keyOuterRimPaint)
            insetRect.set(
                key.bounds.left + 0.8f * density,
                key.bounds.top + 0.8f * density,
                key.bounds.right - 0.8f * density,
                key.bounds.bottom - 0.8f * density
            )
            canvas.drawRoundRect(insetRect, cornerR - 0.8f * density, cornerR - 0.8f * density, keyInnerRimPaint)

            // 2. Per-key crisp top-edge specular catchlight (uniform across all keys)
            val padX = cornerR * 0.72f
            canvas.drawLine(
                key.bounds.left + padX,
                key.bounds.top + 1.2f * density,
                key.bounds.right - padX,
                key.bounds.top + 1.2f * density,
                keyTopCatchlightPaint
            )

            // 3. WeType-style centered micro-hints: 1..0 above q..p and 。/. above ，
            if (isAlpha && key.code == KeyCode.CHAR) {
                val sub = TOP_ROW_DIGITS[key.primaryChar]
                if (sub != null) {
                    canvas.drawText(
                        sub.toString(),
                        key.centerX,
                        key.bounds.top + 11.5f * density,
                        subDigitPaint
                    )
                }
            } else if (isAlpha && key.code == KeyCode.COMMA) {
                canvas.drawText(
                    if (isChineseMode) "。" else ".",
                    key.centerX,
                    key.bounds.top + 12.5f * density,
                    subDigitPaint
                )
            }

            val label = if (key.code == KeyCode.ENTER) imeActionLabel else key.displayLabel(shiftState, isChineseMode)
            val (paint, yOffset) = when {
                key.code == KeyCode.ENTER -> enterTextPaint to enterCenterOffset
                key.isFunctional || key.code == KeyCode.SPACE -> funcTextPaint to funcCenterOffset
                else -> keyTextPaint to textCenterOffset
            }
            canvas.drawText(label, key.centerX, key.centerY + yOffset, paint)
        }

        val alpha = lensAlpha.value.coerceIn(0f, 1f)
        if (alpha > 0.002f) {
            updateLensShaderUniforms(alpha)
            setRenderEffect(RenderEffect.createRuntimeShaderEffect(lensShader, "backdrop"))
            shaderActive = true
        } else if (shaderActive) {
            setRenderEffect(null)
            shaderActive = false
        }
    }

    fun getActiveOverlayGlyph(): Pair<String, FloatArray>? {
        val alpha = lensAlpha.value.coerceIn(0f, 1f)
        val k = activeKey
        if (alpha <= 0.05f || k == null) return null
        val glyph = when {
            spaceGlideActive -> "⇄"
            longPressDigitCommitted && k.code == KeyCode.CHAR -> TOP_ROW_DIGITS[k.primaryChar]?.toString()
            longPressDigitCommitted && k.code == KeyCode.COMMA -> if (isChineseMode) "。" else "."
            k.code == KeyCode.CHAR || k.code == KeyCode.COMMA || k.code == KeyCode.PERIOD ->
                k.displayLabel(shiftState, isChineseMode)
            else -> null
        } ?: return null
        return glyph to floatArrayOf(lensPos.x.value, lensPos.y.value, alpha)
    }

    private fun updateLensShaderUniforms(alpha: Float) {
        val profile = OpticalProfile.ALL[LiquidGlassPrefs.getProfileIndex(context)]
        lensShader.setFloatUniform("uResolution", width.toFloat(), height.toFloat())
        lensShader.setFloatUniform("uLensCenter", lensPos.x.value, lensPos.y.value)
        lensShader.setFloatUniform("uLensHalfSize", lensHalfW.value, lensHalfH.value)
        lensShader.setFloatUniform("uSquircleExp", profile.squircleExp)
        lensShader.setFloatUniform("uBevelWidth", profile.bevelDp * density)
        lensShader.setFloatUniform("uLensAlpha", alpha)
        lensShader.setFloatUniform("uStretchAxis", lensPos.axisX, lensPos.axisY)
        lensShader.setFloatUniform("uStretch", lensPos.stretch)
        lensShader.setFloatUniform("uMergeCenter", 0f, 0f)
        lensShader.setFloatUniform("uMergeHalfSize", 0f, 0f)
        lensShader.setFloatUniform("uMergeSmoothK", 0f)
        lensShader.setFloatUniform("uTouchPos", touchX, touchY)
        lensShader.setFloatUniform("uPressIntensity", pressGlow.value.coerceIn(0f, 1f))
        lensShader.setFloatUniform("uRefractionPx", profile.refractionDp * density)
        lensShader.setFloatUniform("uDispersion", profile.dispersion)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val actionIndex = event.actionIndex
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                activePointerId = event.getPointerId(0)
                velocityTracker?.recycle()
                velocityTracker = VelocityTracker.obtain().apply { addMovement(event) }
                handlePointerDown(event.x, event.y, isRollover = false)
                return true
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                val prevKey = activeKey
                if (prevKey != null && prevKey.code != KeyCode.BACKSPACE && !spaceGlideActive && !longPressDigitCommitted) {
                    commitKeyInternal(prevKey)
                }
                stopBackspaceRepeat()
                mainHandler.removeCallbacks(longPressDigitRunnable)
                spaceGlideActive = false
                longPressDigitCommitted = false
                activePointerId = event.getPointerId(actionIndex)
                velocityTracker?.clear()
                velocityTracker?.addMovement(event)
                handlePointerDown(event.getX(actionIndex), event.getY(actionIndex), isRollover = true)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                val idx = event.findPointerIndex(activePointerId)
                if (idx >= 0) {
                    velocityTracker?.addMovement(event)
                    handlePointerMove(event.getX(idx), event.getY(idx))
                }
                return true
            }
            MotionEvent.ACTION_POINTER_UP -> {
                if (event.getPointerId(actionIndex) == activePointerId) {
                    finishActiveTouch(commit = true)
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                finishActiveTouch(commit = true)
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                finishActiveTouch(commit = false)
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun handlePointerDown(x: Float, y: Float, isRollover: Boolean) {
        touchX = x
        touchY = y
        edgeBounced = false
        spaceGlideActive = false
        backspaceSwipeCleared = false
        longPressDigitCommitted = false
        mainHandler.removeCallbacks(longPressDigitRunnable)

        val hit = SymbolLayout.resolveNearest(activeKeys, x, y, currentKey = null, hysteresisPx = 6f * density) ?: return
        activeKey = hit
        listener?.onKeyPressFeedback(hit.isFunctional)

        if (hit.code == KeyCode.SPACE) {
            spaceDownX = x
            spaceLastStepX = x
        } else if (hit.code == KeyCode.BACKSPACE) {
            backspaceDownX = x
        } else if (keyboardMode == KeyboardMode.ALPHA &&
            ((hit.code == KeyCode.CHAR && TOP_ROW_DIGITS.containsKey(hit.primaryChar)) || hit.code == KeyCode.COMMA)
        ) {
            mainHandler.postDelayed(longPressDigitRunnable, 280L)
        }

        val targetY = computeLensCenterY(hit)
        val targetHalfW = max(hit.bounds.width() * 0.66f, 26f * density).coerceAtMost(72f * density)
        val targetHalfH = max(hit.bounds.height() * 0.68f, 30f * density)

        if (isRollover && lensAlpha.value > 0.2f) {
            lensPos.setTarget(hit.centerX, targetY)
            lensPos.injectVelocity((hit.centerX - lensPos.x.value) * 6f, (targetY - lensPos.y.value) * 6f)
        } else {
            lensPos.snapTo(hit.centerX, hit.centerY)
            lensPos.setTarget(hit.centerX, targetY)
            lensPos.injectVelocity(0f, -260f * density)
        }

        lensHalfW.target = targetHalfW
        lensHalfH.target = targetHalfH
        lensAlpha.target = 1f
        pressGlow.snapTo(1f)
        pressGlow.target = 0.35f

        if (hit.code == KeyCode.BACKSPACE) {
            listener?.onCommitKey(hit, shiftState, isChineseMode)
            startBackspaceRepeat()
        }
        startFrameLoop()
    }

    private fun handlePointerMove(rawX: Float, rawY: Float) {
        val pad = 12f * density
        val clampedX = when {
            rawX < pad -> pad + UnboundedSpring2D.rubberBand(rawX - pad, 48f * density)
            rawX > width - pad -> (width - pad) + UnboundedSpring2D.rubberBand(rawX - (width - pad), 48f * density)
            else -> rawX
        }
        val clampedY = when {
            rawY < pad -> pad + UnboundedSpring2D.rubberBand(rawY - pad, 48f * density)
            rawY > height - pad -> (height - pad) + UnboundedSpring2D.rubberBand(rawY - (height - pad), 48f * density)
            else -> rawY
        }

        val outOfBounds = rawX < 0f || rawX > width || rawY < 0f || rawY > height
        if (outOfBounds && !edgeBounced) {
            edgeBounced = true
            listener?.onEdgeBounceFeedback()
        } else if (!outOfBounds) {
            edgeBounced = false
        }

        touchX = clampedX
        touchY = clampedY

        if (activeKey?.code == KeyCode.BACKSPACE) {
            if (!backspaceSwipeCleared && (backspaceDownX - rawX) > 42f * density) {
                backspaceSwipeCleared = true
                stopBackspaceRepeat()
                listener?.onClearComposingGesture()
                listener?.onKeyPressFeedback(isModifier = true)
            }
            lensPos.setTarget(clampedX, activeKey!!.centerY)
            startFrameLoop()
            return
        }

        if (activeKey?.code == KeyCode.SPACE) {
            val totalDx = rawX - spaceDownX
            if (!spaceGlideActive && abs(totalDx) > 16f * density) {
                spaceGlideActive = true
                spaceLastStepX = rawX
                lensHalfW.target = 34f * density
                lensHalfH.target = 26f * density
            }
            if (spaceGlideActive) {
                val stepPx = 14f * density
                val delta = rawX - spaceLastStepX
                val steps = (delta / stepPx).toInt()
                if (steps != 0) {
                    spaceLastStepX += steps * stepPx
                    listener?.onCursorMove(steps)
                    listener?.onKeyPressFeedback(isModifier = false)
                }
                lensPos.setTarget(clampedX, activeKey!!.centerY - 12f * density)
                startFrameLoop()
                return
            }
        }

        val hit = SymbolLayout.resolveNearest(activeKeys, clampedX, clampedY, currentKey = activeKey, hysteresisPx = 7f * density)
        if (hit != null && hit !== activeKey) {
            mainHandler.removeCallbacks(longPressDigitRunnable)
            longPressDigitCommitted = false
            if (activeKey?.code == KeyCode.BACKSPACE) stopBackspaceRepeat()
            activeKey = hit
            listener?.onKeyPressFeedback(hit.isFunctional)
            lensHalfW.target = max(hit.bounds.width() * 0.66f, 26f * density).coerceAtMost(72f * density)
            lensHalfH.target = max(hit.bounds.height() * 0.68f, 30f * density)
        }

        val targetKey = activeKey
        if (targetKey != null) {
            val tx = targetKey.centerX * 0.55f + clampedX * 0.45f
            val ty = computeLensCenterY(targetKey) * 0.65f + (clampedY - 22f * density) * 0.35f
            lensPos.setTarget(tx, ty)
        }
        startFrameLoop()
    }

    private fun finishActiveTouch(commit: Boolean) {
        stopBackspaceRepeat()
        mainHandler.removeCallbacks(longPressDigitRunnable)
        val key = activeKey
        if (commit && key != null && key.code != KeyCode.BACKSPACE && !spaceGlideActive && !longPressDigitCommitted) {
            commitKeyInternal(key)
        }
        spaceGlideActive = false
        backspaceSwipeCleared = false
        longPressDigitCommitted = false

        velocityTracker?.let { vt ->
            vt.computeCurrentVelocity(1000, 4500f * density)
            lensPos.injectVelocity(vt.xVelocity * 0.12f, vt.yVelocity * 0.12f)
            vt.recycle()
        }
        velocityTracker = null
        activePointerId = MotionEvent.INVALID_POINTER_ID

        lensAlpha.target = 0f
        pressGlow.target = 0f
        startFrameLoop()
    }

    private fun commitKeyInternal(key: KeyItem) {
        when (key.code) {
            KeyCode.SHIFT -> {
                val now = System.currentTimeMillis()
                shiftState = when (shiftState) {
                    ShiftState.OFF -> ShiftState.SINGLE
                    ShiftState.SINGLE -> if (now - lastShiftTapMs < 320L) ShiftState.CAPS_LOCK else ShiftState.OFF
                    ShiftState.CAPS_LOCK -> ShiftState.OFF
                }
                lastShiftTapMs = now
                invalidate()
            }
            KeyCode.EMOJI -> {
                listener?.onEmojiKeyPressed()
            }
            KeyCode.LANGUAGE -> {
                isChineseMode = !isChineseMode
                listener?.onLanguageModeChanged(isChineseMode)
                rebuildActiveLayout()
            }
            KeyCode.SYMBOLS -> {
                keyboardMode = if (keyboardMode == KeyboardMode.ALPHA) KeyboardMode.SYMBOLS_1 else KeyboardMode.ALPHA
                rebuildActiveLayout()
            }
            KeyCode.SYMBOLS_MORE -> {
                keyboardMode = if (keyboardMode == KeyboardMode.SYMBOLS_1) KeyboardMode.SYMBOLS_2 else KeyboardMode.SYMBOLS_1
                rebuildActiveLayout()
            }
            else -> {
                listener?.onCommitKey(key, shiftState, isChineseMode)
                if (key.code == KeyCode.CHAR && keyboardMode == KeyboardMode.ALPHA && shiftState == ShiftState.SINGLE) {
                    shiftState = ShiftState.OFF
                }
            }
        }
    }

    private fun computeLensCenterY(key: KeyItem): Float {
        val liftOffset = if (key.code == KeyCode.CHAR || key.code == KeyCode.COMMA || key.code == KeyCode.PERIOD) 26f * density else 6f * density
        return max(34f * density, key.centerY - liftOffset)
    }

    private fun startBackspaceRepeat() {
        isRepeatingBackspace = true
        mainHandler.removeCallbacks(backspaceRepeatRunnable)
        mainHandler.postDelayed(backspaceRepeatRunnable, 340L)
    }

    private fun stopBackspaceRepeat() {
        isRepeatingBackspace = false
        mainHandler.removeCallbacks(backspaceRepeatRunnable)
    }

    private fun startFrameLoop() {
        if (!frameLoopRunning) {
            frameLoopRunning = true
            lastFrameNanos = System.nanoTime()
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    private fun stopFrameLoop() {
        if (frameLoopRunning) {
            frameLoopRunning = false
            Choreographer.getInstance().removeFrameCallback(this)
        }
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (!frameLoopRunning) return
        val dt = ((frameTimeNanos - lastFrameNanos) * 1e-9f).coerceIn(0.001f, 0.033f)
        lastFrameNanos = frameTimeNanos

        val m1 = lensPos.step(dt)
        val m2 = lensAlpha.step(dt)
        val m3 = lensHalfW.step(dt)
        val m4 = lensHalfH.step(dt)
        val m5 = pressGlow.step(dt)
        invalidate()
        onLensOverlayChanged?.invoke()

        if (m1 || m2 || m3 || m4 || m5) {
            Choreographer.getInstance().postFrameCallback(this)
        } else {
            frameLoopRunning = false
            if (lensAlpha.value <= 0.002f) {
                activeKey = null
                onLensOverlayChanged?.invoke()
            }
        }
    }

    companion object {
        private val TOP_ROW_DIGITS = mapOf(
            'q' to '1', 'w' to '2', 'e' to '3', 'r' to '4', 't' to '5',
            'y' to '6', 'u' to '7', 'i' to '8', 'o' to '9', 'p' to '0'
        )
    }
}
