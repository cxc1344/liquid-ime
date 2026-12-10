package io.liquidime.android.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Typeface
import android.view.Choreographer
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import io.liquidime.android.physics.UnboundedSpring1D
import io.liquidime.android.physics.UnboundedSpring2D
import io.liquidime.android.shader.LiquidGlassPrefs
import io.liquidime.android.shader.LiquidLensShader
import io.liquidime.android.shader.OpticalProfile
import java.util.Locale

/**
 * Taste-Engine v5.1 / iOS 27 Liquid Glass Hero Set Piece:
 * Crisp architectural linework, posterised colour bands & typography behind a live
 * AGSL Liquid Lens (no cliché blurred blobs), rendered directly to Canvas + View.setRenderEffect.
 */
class LiquidLensPlaygroundView(context: Context) : View(context), Choreographer.FrameCallback {

    private val density = resources.displayMetrics.density
    private val lensShader: RuntimeShader = LiquidLensShader.create()

    private val lensPos = UnboundedSpring2D(stiffness = 420f, dampingRatio = 0.62f)
    private val pressGlow = UnboundedSpring1D(stiffness = 380f, dampingRatio = 0.72f, initialValue = 0f)

    private var profileIndex = LiquidGlassPrefs.getProfileIndex(context)
    private var darkBackdrop = true
    private var touchX = 0f
    private var touchY = 0f
    private var velocityTracker: VelocityTracker? = null

    private var lastFrameNanos = 0L
    private var loopRunning = false
    private var smoothedFps = 120f
    private var smoothedFrameMs = 8.3f

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bandPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 0.9f * density }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f * density
    }
    private val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        textSize = 22f * density
    }
    private val numeralPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
        textSize = 54f * density
    }
    private val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.MONOSPACE
        textSize = 11.5f * density
    }
    private val hudPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.MONOSPACE
        textSize = 11f * density
        textAlign = Paint.Align.RIGHT
    }

    init {
        setWillNotDraw(false)
    }

    fun toggleBackdropMode() {
        darkBackdrop = !darkBackdrop
        invalidate()
    }

    fun cycleOpticalProfile(): String {
        profileIndex = (profileIndex + 1) % OpticalProfile.ALL.size
        LiquidGlassPrefs.setProfileIndex(context, profileIndex)
        invalidate()
        return OpticalProfile.ALL[profileIndex].name
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        lensPos.snapTo(w * 0.36f, h * 0.56f)
        touchX = w * 0.36f
        touchY = h * 0.56f
        startLoop()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        loopRunning = false
        Choreographer.getInstance().removeFrameCallback(this)
        velocityTracker?.recycle()
        velocityTracker = null
    }

    override fun onDraw(canvas: Canvas) {
        if (width <= 0 || height <= 0) return

        // 1. Crisp architectural scene (sharp colour bands + hairline grid + large numerals)
        bgPaint.color = if (darkBackdrop) 0xFF0A0E17.toInt() else 0xFFF4F6FA.toInt()
        canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), 22f * density, 22f * density, bgPaint)

        // Sharp geometric colour bands for unmistakable Snell refraction & RGB dispersion
        bandPaint.color = if (darkBackdrop) 0xFF1D4ED8.toInt() else 0xFF2563EB.toInt()
        canvas.drawRect(width * 0.14f, height * 0.24f, width * 0.42f, height * 0.34f, bandPaint)
        bandPaint.color = if (darkBackdrop) 0xFF059669.toInt() else 0xFF10B981.toInt()
        canvas.drawRect(width * 0.54f, height * 0.62f, width * 0.88f, height * 0.72f, bandPaint)
        bandPaint.color = if (darkBackdrop) 0xFFE11D48.toInt() else 0xFFF43F5E.toInt()
        canvas.drawRect(width * 0.62f, height * 0.26f, width * 0.84f, height * 0.31f, bandPaint)

        gridPaint.color = if (darkBackdrop) Color.argb(42, 255, 255, 255) else Color.argb(32, 15, 23, 42)
        val step = 20f * density
        var x = step
        while (x < width) {
            canvas.drawLine(x, 0f, x, height.toFloat(), gridPaint)
            x += step
        }
        var y = step
        while (y < height) {
            canvas.drawLine(0f, y, width.toFloat(), y, gridPaint)
            y += step
        }

        numeralPaint.color = if (darkBackdrop) 0x26FFFFFF else 0x1E0F172A
        canvas.drawText("120Hz", 16f * density, height - 34f * density, numeralPaint)

        titlePaint.color = if (darkBackdrop) 0xFFF8FAFC.toInt() else 0xFF0F172A.toInt()
        subPaint.color = if (darkBackdrop) 0xB894A3B8.toInt() else 0xB8475569.toInt()
        canvas.drawText("Liquid Glass Optics", 18f * density, 38f * density, titlePaint)
        canvas.drawText("拖拽透镜观察边缘折射、色散与右侧胶囊融合", 18f * density, 58f * density, subPaint)

        val profile = OpticalProfile.ALL[profileIndex]
        hudPaint.color = if (darkBackdrop) 0xCC7DD3FC.toInt() else 0xCC0284C7.toInt()
        val hud = String.format(Locale.US, "%.0f FPS · %.1fms · %s", smoothedFps, smoothedFrameMs, profile.name)
        canvas.drawText(hud, width - 16f * density, height - 14f * density, hudPaint)

        borderPaint.color = if (darkBackdrop) 0x44FFFFFF else 0x330F172A
        canvas.drawRoundRect(0.5f, 0.5f, width - 0.5f, height - 0.5f, 22f * density, 22f * density, borderPaint)

        // 2. Apply AGSL Liquid Lens directly on this View
        lensShader.setFloatUniform("uResolution", width.toFloat(), height.toFloat())
        lensShader.setFloatUniform("uLensCenter", lensPos.x.value, lensPos.y.value)
        lensShader.setFloatUniform("uLensHalfSize", 54f * density, 38f * density)
        lensShader.setFloatUniform("uSquircleExp", profile.squircleExp)
        lensShader.setFloatUniform("uBevelWidth", profile.bevelDp * density)
        lensShader.setFloatUniform("uLensAlpha", 1f)
        lensShader.setFloatUniform("uStretchAxis", lensPos.axisX, lensPos.axisY)
        lensShader.setFloatUniform("uStretch", lensPos.stretch)
        lensShader.setFloatUniform("uMergeCenter", width * 0.76f, height * 0.54f)
        lensShader.setFloatUniform("uMergeHalfSize", 36f * density, 24f * density)
        lensShader.setFloatUniform("uMergeSmoothK", 28f * density)
        lensShader.setFloatUniform("uTouchPos", touchX, touchY)
        lensShader.setFloatUniform("uPressIntensity", pressGlow.value.coerceIn(0f, 1f))
        lensShader.setFloatUniform("uRefractionPx", profile.refractionDp * density)
        lensShader.setFloatUniform("uDispersion", profile.dispersion)

        setRenderEffect(RenderEffect.createRuntimeShaderEffect(lensShader, "backdrop"))
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                velocityTracker?.recycle()
                velocityTracker = VelocityTracker.obtain().apply { addMovement(event) }
                touchX = event.x
                touchY = event.y
                lensPos.setTarget(event.x, event.y)
                pressGlow.target = 1f
                startLoop()
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                velocityTracker?.addMovement(event)
                touchX = event.x
                touchY = event.y
                lensPos.setTarget(event.x, event.y)
                startLoop()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                parent?.requestDisallowInterceptTouchEvent(false)
                velocityTracker?.let { vt ->
                    vt.computeCurrentVelocity(1000, 5000f * density)
                    lensPos.injectVelocity(vt.xVelocity * 0.22f, vt.yVelocity * 0.22f)
                    vt.recycle()
                }
                velocityTracker = null
                pressGlow.target = 0.2f
                startLoop()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    private fun startLoop() {
        if (!loopRunning) {
            loopRunning = true
            lastFrameNanos = System.nanoTime()
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (!loopRunning) return
        val dtSec = ((frameTimeNanos - lastFrameNanos) * 1e-9f).coerceIn(0.001f, 0.033f)
        lastFrameNanos = frameTimeNanos

        val instMs = dtSec * 1000f
        smoothedFrameMs = smoothedFrameMs * 0.85f + instMs * 0.15f
        smoothedFps = (1000f / smoothedFrameMs.coerceAtLeast(1f)).coerceAtMost(240f)

        val m1 = lensPos.step(dtSec)
        val m2 = pressGlow.step(dtSec)
        invalidate()

        if (m1 || m2) {
            Choreographer.getInstance().postFrameCallback(this)
        } else {
            loopRunning = false
        }
    }
}
