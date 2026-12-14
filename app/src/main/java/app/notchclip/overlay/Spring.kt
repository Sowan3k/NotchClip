package app.notchclip.overlay

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sqrt

/** Small critically/under-damped spring integrated per frame. Frame-rate independent (60/90/120 Hz). */
class Spring(var value: Float, stiffness: Float = 520f, dampingRatio: Float = 0.78f) {
    var target: Float = value
    var velocity = 0f
    private val k = stiffness
    private val c = 2f * dampingRatio * sqrt(stiffness)

    fun snap(v: Float) { value = v; target = v; velocity = 0f }

    /** Advances by [dt] seconds. Returns true while still moving. */
    fun step(dt: Float): Boolean {
        var remaining = dt
        while (remaining > 0f) {
            val h = minOf(remaining, 1f / 240f)
            val force = -k * (value - target) - c * velocity
            velocity += force * h
            value += velocity * h
            remaining -= h
        }
        val moving = abs(value - target) > 0.05f || abs(velocity) > 0.5f
        if (!moving) { value = target; velocity = 0f }
        return moving
    }
}

/** Exponential approach, used for opacity cross-fades. */
fun approach(current: Float, target: Float, rate: Float, dt: Float): Float {
    val t = 1f - exp(-rate * dt)
    val v = current + (target - current) * t
    return if (abs(v - target) < 0.002f) target else v
}
