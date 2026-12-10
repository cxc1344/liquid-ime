package io.liquidime.android.physics

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Unbounded continuous damped harmonic spring (1D).
 *
 * Replaces fixed-duration tween animations with physically continuous momentum:
 * - Supports initial velocity injection (impulse) and momentum stacking on rapid typing.
 * - Uses sub-stepped semi-implicit Euler integration for rock-solid stability at 60/90/120/144Hz.
 */
class UnboundedSpring1D(
    var stiffness: Float = 520f,
    var dampingRatio: Float = 0.68f,
    initialValue: Float = 0f
) {
    var value: Float = initialValue
    var target: Float = initialValue
    var velocity: Float = 0f

    fun snapTo(v: Float) {
        value = v
        target = v
        velocity = 0f
    }

    fun impulse(dv: Float) {
        velocity += dv
    }

    /**
     * Advances the spring by [dtSeconds]. Returns true if still in motion.
     */
    fun step(dtSeconds: Float): Boolean {
        val dt = dtSeconds.coerceIn(0.0005f, 0.033f)
        // Sub-step to guarantee numerical stability even at high stiffness & 60Hz drops
        val subSteps = 2
        val h = dt / subSteps
        val damping = 2f * dampingRatio * sqrt(stiffness)

        for (i in 0 until subSteps) {
            val displacement = value - target
            val acceleration = -stiffness * displacement - damping * velocity
            velocity += acceleration * h
            value += velocity * h
        }

        val settled = abs(value - target) < 0.0005f && abs(velocity) < 0.005f
        if (settled) {
            value = target
            velocity = 0f
        }
        return !settled
    }
}

/**
 * 2D Unbounded Spring driving the Liquid Lens position + velocity/acceleration-driven
 * volume-preserving Squash & Stretch deformation (area = scaleAlong * scalePerp == 1.0).
 */
class UnboundedSpring2D(
    stiffness: Float = 620f,
    dampingRatio: Float = 0.66f
) {
    val x = UnboundedSpring1D(stiffness, dampingRatio)
    val y = UnboundedSpring1D(stiffness, dampingRatio)

    /** Smoothed squash/stretch scalar (>= 1.0 along motion axis; perpendicular = 1 / stretch). */
    val stretchSpring = UnboundedSpring1D(stiffness = 480f, dampingRatio = 0.62f, initialValue = 1f)

    /** Unit direction vector of the current motion axis for anisotropic lens stretch. */
    var axisX: Float = 1f
        private set
    var axisY: Float = 0f
        private set

    private var prevVx = 0f
    private var prevVy = 0f

    fun snapTo(px: Float, py: Float) {
        x.snapTo(px)
        y.snapTo(py)
        stretchSpring.snapTo(1f)
        prevVx = 0f
        prevVy = 0f
    }

    fun setTarget(tx: Float, ty: Float) {
        x.target = tx
        y.target = ty
    }

    fun injectVelocity(vx: Float, vy: Float) {
        x.impulse(vx)
        y.impulse(vy)
    }

    /**
     * Advances 2D position and computes volume-preserving jelly stretch from velocity & acceleration.
     * Returns true if any component is still animating.
     */
    fun step(dtSeconds: Float): Boolean {
        val dt = dtSeconds.coerceIn(0.0005f, 0.033f)
        val movingX = x.step(dt)
        val movingY = y.step(dt)

        val vx = x.velocity
        val vy = y.velocity
        val speed = hypot(vx, vy)

        val ax = (vx - prevVx) / dt
        val ay = (vy - prevVy) / dt
        val accelMag = hypot(ax, ay)
        prevVx = vx
        prevVy = vy

        if (speed > 25f) {
            val inv = 1f / speed
            // Blend direction smoothly to avoid abrupt axis flipping during micro-oscillations
            val targetAx = vx * inv
            val targetAy = vy * inv
            val blend = (dt * 28f).coerceAtMost(1f)
            val nx = axisX + (targetAx - axisX) * blend
            val ny = axisY + (targetAy - axisY) * blend
            val nLen = hypot(nx, ny).coerceAtLeast(0.0001f)
            axisX = nx / nLen
            axisY = ny / nLen
        }

        // Velocity + acceleration driven stretch, clamped to organic jelly bounds [1.0, 1.24]
        val velStretch = (speed / 2800f).coerceAtMost(0.18f)
        val accStretch = (accelMag / 55000f).coerceAtMost(0.08f)
        stretchSpring.target = (1f + velStretch + accStretch).coerceIn(1f, 1.24f)
        val movingStretch = stretchSpring.step(dt)

        return movingX || movingY || movingStretch
    }

    val stretch: Float
        get() = stretchSpring.value.coerceIn(0.88f, 1.26f)

    companion object {
        /**
         * iOS-style rubber-band overscroll damping when finger drags past keyboard bounds.
         * Formula: (1 - 1 / (x * c / d + 1)) * d
         */
        fun rubberBand(offset: Float, dimension: Float, coeff: Float = 0.55f): Float {
            if (dimension <= 0f || offset == 0f) return 0f
            val sign = if (offset < 0f) -1f else 1f
            val absOff = abs(offset)
            val damped = (1f - (1f / ((absOff * coeff / dimension) + 1f))) * dimension
            return sign * damped
        }
    }
}
