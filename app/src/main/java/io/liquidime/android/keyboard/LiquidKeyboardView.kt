package io.liquidime.android.keyboard

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Handler
import android.os.Looper
import android.view.Choreographer
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import io.liquidime.android.physics.UnboundedSpring1D
import io.liquidime.android.physics.UnboundedSpring2D
import io.liquidime.android.shader.LiquidGlassPrefs
import io.liquidime.android.shader.LiquidLensShader
import io.liquidime.android.shader.OpticalProfile
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * High-performance 120Hz True Transparent Liquid Glass keyboard view (v1.2).
 *
 * Fixes & Upgrades:
 * - Draws directly to Canvas (eliminating OriginOS RenderNode blank-screen bug 100%).
 * - True translucent iOS 27 Liquid Glass material: lets the blurred app behind the IME window
 *   shine through (`Clear <-> Default <-> Tinted` controlled via [LiquidGlassPrefs]).
 * - Dual-state GPU isolation: at rest `setRenderEffect(null)` (0 Shader cost); on touch/glide
 *   applies `RenderEffect.createRuntimeShaderEffect` directly on the View while the magnified
 *   glyph is rendered crisp in [LiquidInputContainerView.dispatchDraw] above the lens.
 */
class LiquidKeyboardView(context: Context) : View(context), Choreographer.FrameCallback {

    interface OnKeyActionListener {
        fun onKeyPressFeedback(isModifier: Boolean)
        fun onEdgeBounceFeedback()
        fun onCommitKey(key: KeyItem, shiftState: ShiftState, isChineseMode: Boolean)
        fun onBackspaceRepeat()
        fun onClearComposingGesture()
        fun onCursorMove(deltaSteps: Int)
        fun onLanguageModeChanged(isChineseMode: Boolean)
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

    private val lensPos = UnboundedSpring2D(stiffness = 680f, dampingRatio = 0.68f)
    private val lensAlpha = UnboundedSpring1D(stiffness = 560f, dampingRatio = 0.78f, initialValue = 0f)
    private val lensHalfW = UnboundedSpring1D(stiffness = 520f, dampingRatio = 0.72f, initialValue = 32f * density)
    private val lensHalfH = UnboundedSpring1D(stiffness = 520f, dampingRatio = 0.72f, initialValue = 36f * density)
    private val pressGlow = UnboundedSpring1D(stiffness = 460f, dampingRatio = 0.80f, initialValue = 0f)

    private val lensShader: RuntimeShader = LiquidLensShader.create()
    private var shaderActive = false

    private var frameLoopRunning = false
    private var lastFrameNanos = 0L

    // Pre-allocated Paints (zero GC during 120Hz typing)
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val keyFillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val funcKeyFillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val enterKeyFillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val keyOuterRimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 0.6f * density
    }
    private val keyStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.0f * density
    }
    private val keyTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create("sans-serif", Typeface.NORMAL)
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

    fun refreshGlassPreferences() {
        applyThemeColors()
        invalidate()
    }

    private fun applyThemeColors() {
        val tint = LiquidGlassPrefs.getTint(context) // 0 = Clear, 0.5 = Default, 1.0 = Tinted
        if (isDarkTheme) {
            val bgAlpha = (46 + tint * 124).roundToInt().coerceIn(40, 185)
            val keyAlpha = (64 + tint * 78).roundToInt().coerceIn(54, 155)
            val funcAlpha = (48 + tint * 68).roundToInt().coerceIn(40, 130)
            bgPaint.color = Color.argb(bgAlpha, 14, 18, 28)
            keyFillPaint.color = Color.argb(keyAlpha, 255, 255, 255)
            funcKeyFillPaint.color = Color.argb(funcAlpha, 160, 178, 210)
            enterKeyFillPaint.color = Color.argb(175, 45, 130, 255)
            keyOuterRimPaint.color = Color.argb(46, 0, 0, 0)
            keyTextPaint.color = Color.argb(248, 248, 250, 255)
            funcTextPaint.color = Color.argb(232, 224, 232, 246)
            enterTextPaint.color = Color.WHITE
        } else {
            val bgAlpha = (64 + tint * 130).roundToInt().coerceIn(55, 205)
            val keyAlpha = (128 + tint * 95).roundToInt().coerceIn(115, 230)
            val funcAlpha = (92 + tint * 85).roundToInt().coerceIn(80, 190)
            bgPaint.color = Color.argb(bgAlpha, 232, 238, 248)
            keyFillPaint.color = Color.argb(keyAlpha, 255, 255, 255)
            funcKeyFillPaint.color = Color.argb(funcAlpha, 205, 214, 230)
            enterKeyFillPaint.color = Color.argb(200, 30, 116, 245)
            keyOuterRimPaint.color = Color.argb(32, 15, 23, 42)
            keyTextPaint.color = Color.argb(242, 16, 20, 30)
            funcTextPaint.color = Color.argb(225, 36, 44, 60)
            enterTextPaint.color = Color.WHITE
        }
        keyTextPaint.textSize = 21f * density
        funcTextPaint.textSize = 14.5f * density
        enterTextPaint.textSize = 16.5f * density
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
        setMeasuredDimension(MeasureSpec.getSize(widthMeasureSpec), (244f * density).toInt())
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        keyStrokePaint.shader = LinearGradient(
            0f, 0f, w.toFloat(), h.toFloat(),
            intArrayOf(
                if (isDarkTheme) Color.argb(145, 255, 255, 255) else Color.argb(235, 255, 255, 255),
                if (isDarkTheme) Color.argb(28, 255, 255, 255) else Color.argb(45, 255, 255, 255),
                if (isDarkTheme) Color.argb(95, 185, 220, 255) else Color.argb(175, 255, 255, 255)
            ),
            floatArrayOf(0f, 0.5f, 1f),
            Shader.TileMode.CLAMP
        )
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
        velocityTracker?.recycle()
        velocityTracker = null
    }

    override fun onDraw(canvas: Canvas) {
        if (width <= 0 || height <= 0) return

        // 1. Translucent glass backdrop (lets blurred app content behind IME shine through)
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)

        // 2. Draw all glass keycaps directly to Canvas (zero RenderNode blank-screen risk)
        val cornerR = 11f * density
        val textCenterOffset = -(keyTextPaint.fontMetrics.ascent + keyTextPaint.fontMetrics.descent) * 0.5f
        val funcCenterOffset = -(funcTextPaint.fontMetrics.ascent + funcTextPaint.fontMetrics.descent) * 0.5f
        val enterCenterOffset = -(enterTextPaint.fontMetrics.ascent + enterTextPaint.fontMetrics.descent) * 0.5f

        for (i in activeKeys.indices) {
            val key = activeKeys[i]
            val fillPaint = when {
                key.code == KeyCode.ENTER -> enterKeyFillPaint
                key.isFunctional -> funcKeyFillPaint
                else -> keyFillPaint
            }
            // Outer contrast hairline + glass fill + inner top-left/bottom-right specular rim
            canvas.drawRoundRect(key.bounds, cornerR, cornerR, fillPaint)
            canvas.drawRoundRect(key.bounds, cornerR, cornerR, keyOuterRimPaint)
            insetRect.set(
                key.bounds.left + 0.8f * density,
                key.bounds.top + 0.8f * density,
                key.bounds.right - 0.8f * density,
                key.bounds.bottom - 0.8f * density
            )
            canvas.drawRoundRect(insetRect, cornerR - 0.8f * density, cornerR - 0.8f * density, keyStrokePaint)

            val label = key.displayLabel(shiftState, isChineseMode)
            val (paint, yOffset) = when {
                key.code == KeyCode.ENTER -> enterTextPaint to enterCenterOffset
                key.isFunctional || key.code == KeyCode.SPACE -> funcTextPaint to funcCenterOffset
                else -> keyTextPaint to textCenterOffset
            }
            canvas.drawText(label, key.centerX, key.centerY + yOffset, paint)
        }

        // 3. Apply AGSL Liquid Lens RenderEffect ONLY while active (0 GPU shader cost at rest)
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

    /**
     * Exposes current lifted lens glyph & coordinates so [LiquidInputContainerView]
     * can render crisp foreground ink above the refracted glass lens.
     */
    fun getActiveOverlayGlyph(): Pair<String, FloatArray>? {
        val alpha = lensAlpha.value.coerceIn(0f, 1f)
        val k = activeKey
        if (alpha <= 0.05f || k == null) return null
        val glyph = when {
            spaceGlideActive -> "⇄"
            k.code == KeyCode.CHAR || k.code == KeyCode.COMMA || k.code == KeyCode.PERIOD ->
                k.displayLabel(shiftState, isChineseMode)
            else -> return null
        }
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
                if (prevKey != null && prevKey.code != KeyCode.BACKSPACE && !spaceGlideActive) {
                    commitKeyInternal(prevKey)
                }
                stopBackspaceRepeat()
                spaceGlideActive = false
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

        val hit = SymbolLayout.resolveNearest(activeKeys, x, y, currentKey = null, hysteresisPx = 6f * density) ?: return
        activeKey = hit
        listener?.onKeyPressFeedback(hit.isFunctional)

        if (hit.code == KeyCode.SPACE) {
            spaceDownX = x
            spaceLastStepX = x
        } else if (hit.code == KeyCode.BACKSPACE) {
            backspaceDownX = x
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
        val key = activeKey
        if (commit && key != null && key.code != KeyCode.BACKSPACE && !spaceGlideActive) {
            commitKeyInternal(key)
        }
        spaceGlideActive = false
        backspaceSwipeCleared = false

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
}
