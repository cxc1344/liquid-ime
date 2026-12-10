package io.liquidime.android.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.graphics.Typeface
import android.view.Choreographer
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import io.liquidime.android.physics.UnboundedSpring1D
import io.liquidime.android.physics.UnboundedSpring2D
import io.liquidime.android.shader.LiquidLensShader
import io.liquidime.android.shader.OpticalProfile
import java.util.Locale

/**
 * Interactive AGSL Liquid Glass Prototype Playground with real-time 120Hz FPS HUD
 * and live [OpticalProfile] preset switching.
 */
class LiquidLensPlaygroundView(context: Context) : View(context), Choreographer.FrameCallback {

    private val density = resources.displayMetrics.density
    private val backdropNode = RenderNode("PlaygroundBackdrop")
    private val lensShader: RuntimeShader = LiquidLensShader.create()

    private val lensPos = UnboundedSpring2D(stiffness = 420f, dampingRatio = 0.62f)
    private val pressGlow = UnboundedSpring1D(stiffness = 380f, dampingRatio = 0.72f, initialValue = 0f)

    private var profileIndex = 0
    private var profile: OpticalProfile = OpticalProfile.IOS26_CLEAR
    private var darkBackdrop = true
    private var backdropDirty = true
    private var touchX = 0f
    private var touchY = 0f
    private var velocityTracker: VelocityTracker? = null

    private var lastFrameNanos = 0L
    private var loopRunning = false
    private var smoothedFps = 120f
    private var smoothedFrameMs = 8.3f

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 1f * density }
    private val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
        textSize = 24f * density
    }
    private val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.MONOSPACE
        textSize = 12.5f * density
    }
    private val hudPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.MONOSPACE
        textSize = 11.5f * density
        textAlign = Paint.Align.RIGHT
    }

    fun toggleBackdropMode() {
        darkBackdrop = !darkBackdrop
        backdropDirty = true
        invalidate()
    }

    fun cycleOpticalProfile(): String {
        profileIndex = (profileIndex + 1) % OpticalProfile.ALL.size
        profile = OpticalProfile.ALL[profileIndex]
        invalidate()
        return profile.name
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        backdropNode.setPosition(0, 0, w, h)
        lensPos.snapTo(w * 0.35f, h * 0.52f)
        touchX = w * 0.35f
        touchY = h * 0.52f
        backdropDirty = true
        startLoop()
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        loopRunning = false
        Choreographer.getInstance().removeFrameCallback(this)
        velocityTracker?.recycle()
        velocityTracker = null
    }

    private fun recordBackdrop() {
        val c = backdropNode.beginRecording(width, height)
        try {
            bgPaint.shader = LinearGradient(
                0f, 0f, width.toFloat(), height.toFloat(),
                if (darkBackdrop) intArrayOf(0xFF0B0F1A.toInt(), 0xFF1A1530.toInt(), 0xFF0E2233.toInt())
                else intArrayOf(0xFFF3F6FC.toInt(), 0xFFE2ECF9.toInt(), 0xFFF7EEF6.toInt()),
                floatArrayOf(0f, 0.52f, 1f),
                Shader.TileMode.CLAMP
            )
            c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)

            accentPaint.color = if (darkBackdrop) 0xCCFF4D79.toInt() else 0xBBFF5A7E.toInt()
            c.drawCircle(width * 0.24f, height * 0.32f, 44f * density, accentPaint)
            accentPaint.color = if (darkBackdrop) 0xCC2BE3B8.toInt() else 0xBB00BFA5.toInt()
            c.drawCircle(width * 0.72f, height * 0.66f, 52f * density, accentPaint)
            accentPaint.color = if (darkBackdrop) 0xCC4D8CFF.toInt() else 0xBB3B82F6.toInt()
            c.drawCircle(width * 0.64f, height * 0.28f, 36f * density, accentPaint)

            gridPaint.color = if (darkBackdrop) Color.argb(46, 255, 255, 255) else Color.argb(38, 15, 23, 42)
            val step = 22f * density
            var x = 0f
            while (x <= width) {
                c.drawLine(x, 0f, x, height.toFloat(), gridPaint)
                x += step
            }
            var y = 0f
            while (y <= height) {
                c.drawLine(0f, y, width.toFloat(), y, gridPaint)
                y += step
            }

            titlePaint.color = if (darkBackdrop) 0xFFF4F7FF.toInt() else 0xFF111827.toInt()
            subPaint.color = if (darkBackdrop) 0xB8CBD5E1.toInt() else 0xB8334155.toInt()
            c.drawText("Liquid Glass AGSL v1.0", 18f * density, 42f * density, titlePaint)
            c.drawText("Drag to bend grid • Approach right pill to fuse (smin)", 18f * density, 64f * density, subPaint)
            c.drawText("Snell Refraction • RGB Dispersion • Unbounded Spring", 18f * density, height - 18f * density, subPaint)
        } finally {
            backdropNode.endRecording()
        }
        backdropDirty = false
    }

    override fun onDraw(canvas: Canvas) {
        if (width <= 0 || height <= 0) return
        if (backdropDirty) recordBackdrop()

        lensShader.setFloatUniform("uResolution", width.toFloat(), height.toFloat())
        lensShader.setFloatUniform("uLensCenter", lensPos.x.value, lensPos.y.value)
        lensShader.setFloatUniform("uLensHalfSize", 54f * density, 40f * density)
        lensShader.setFloatUniform("uSquircleExp", profile.squircleExp)
        lensShader.setFloatUniform("uBevelWidth", profile.bevelDp * density)
        lensShader.setFloatUniform("uLensAlpha", 1f)
        lensShader.setFloatUniform("uStretchAxis", lensPos.axisX, lensPos.axisY)
        lensShader.setFloatUniform("uStretch", lensPos.stretch)
        lensShader.setFloatUniform("uMergeCenter", width * 0.76f, height * 0.52f)
        lensShader.setFloatUniform("uMergeHalfSize", 38f * density, 26f * density)
        lensShader.setFloatUniform("uMergeSmoothK", 28f * density)
        lensShader.setFloatUniform("uTouchPos", touchX, touchY)
        lensShader.setFloatUniform("uPressIntensity", pressGlow.value.coerceIn(0f, 1f))
        lensShader.setFloatUniform("uRefractionPx", profile.refractionDp * density)
        lensShader.setFloatUniform("uDispersion", profile.dispersion)

        backdropNode.setRenderEffect(RenderEffect.createRuntimeShaderEffect(lensShader, "backdrop"))
        canvas.drawRenderNode(backdropNode)

        // Real-time 120Hz frame pacing HUD
        hudPaint.color = if (darkBackdrop) 0xCC7DD3FC.toInt() else 0xCC0F172A.toInt()
        val hud = String.format(Locale.US, "%.0f FPS · %.1fms · %s", smoothedFps, smoothedFrameMs, profile.name)
        canvas.drawText(hud, width - 14f * density, 22f * density, hudPaint)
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
