package app.notchclip.shake

import kotlin.math.exp
import kotlin.math.sqrt

/**
 * Detects a deliberate back-and-forth shake from raw accelerometer samples.
 *
 * Algorithm:
 *  1. Gravity is tracked with a low-pass filter and subtracted (linear acceleration).
 *  2. A "jolt" starts when |a| crosses the threshold and ends when it falls below
 *     a lower hysteresis level. The peak vector of each jolt is kept.
 *  3. Consecutive jolts must point in roughly opposite directions (a real shake
 *     reverses direction) and follow each other within [maxGapNs].
 *  4. A shake fires after [requiredJolts] alternating jolts, provided the burst started
 *     from relative calm. Walking and running produce continuous motion, so they fail
 *     the calm check; taking the phone out of a pocket or putting it on a table produces
 *     one or two jolts, not four alternating ones.
 *  5. After firing, a cooldown blocks re-triggering, so one shake gesture equals one action.
 *
 * Pure Kotlin so it can be unit tested with synthetic signals.
 */
class ShakeDetector(
    sensitivity: Float = 0.5f,
    private val requiredJolts: Int = 4,
    private val maxGapNs: Long = 380_000_000L,
    private val cooldownNs: Long = 1_200_000_000L,
    private val calmWindowNs: Long = 700_000_000L,
    private val gravityTimeConstantS: Float = 0.25f,
) {
    /** Linear-acceleration threshold in m/s^2 that starts a jolt. */
    var threshold: Float = thresholdFor(sensitivity)
        private set

    fun setSensitivity(value: Float) {
        threshold = thresholdFor(value)
    }

    private val gravity = FloatArray(3)
    private var gravityInit = false
    private var lastTs = 0L

    private var inJolt = false
    private val joltPeak = FloatArray(3)
    private var joltPeakMag = 0f
    private var joltStartTs = 0L

    private val prevPeak = FloatArray(3)
    private var prevJoltEndTs = 0L
    private var alternating = 0
    private var burstStartTs = 0L
    private var burstCalm = true

    private var cooldownUntil = 0L

    // Ring buffer of recent magnitudes for the calm-before-burst check.
    private val histTs = LongArray(HIST)
    private val histMag = FloatArray(HIST)
    private var histPos = 0
    private var histCount = 0

    /** Live magnitude for the "test your shake" meter (m/s^2). */
    var lastMagnitude: Float = 0f
        private set

    fun reset() {
        gravityInit = false
        inJolt = false
        alternating = 0
        histCount = 0
        cooldownUntil = 0L
    }

    /**
     * Feeds one accelerometer sample (m/s^2, device axes) with timestamp in nanoseconds.
     * Returns true exactly once per detected shake gesture.
     */
    fun onSample(x: Float, y: Float, z: Float, timestampNs: Long): Boolean {
        val dt = if (lastTs == 0L) 0.02f else ((timestampNs - lastTs) / 1e9f).coerceIn(0.001f, 0.2f)
        lastTs = timestampNs
        if (!gravityInit) {
            gravity[0] = x; gravity[1] = y; gravity[2] = z
            gravityInit = true
            return false
        }
        val alpha = exp(-dt / gravityTimeConstantS)
        gravity[0] = alpha * gravity[0] + (1 - alpha) * x
        gravity[1] = alpha * gravity[1] + (1 - alpha) * y
        gravity[2] = alpha * gravity[2] + (1 - alpha) * z
        val lx = x - gravity[0]
        val ly = y - gravity[1]
        val lz = z - gravity[2]
        val mag = sqrt(lx * lx + ly * ly + lz * lz)
        lastMagnitude = mag

        histTs[histPos] = timestampNs
        histMag[histPos] = mag
        histPos = (histPos + 1) % HIST
        if (histCount < HIST) histCount++

        if (timestampNs < cooldownUntil) {
            inJolt = false
            alternating = 0
            return false
        }

        if (!inJolt) {
            if (mag >= threshold) {
                inJolt = true
                joltStartTs = timestampNs
                joltPeakMag = mag
                joltPeak[0] = lx; joltPeak[1] = ly; joltPeak[2] = lz
            }
            // A pause that is too long breaks the burst.
            if (alternating > 0 && timestampNs - prevJoltEndTs > maxGapNs) alternating = 0
            return false
        }

        // Inside a jolt: track the peak vector.
        if (mag > joltPeakMag) {
            joltPeakMag = mag
            joltPeak[0] = lx; joltPeak[1] = ly; joltPeak[2] = lz
        }
        if (mag > threshold * HYSTERESIS) return false

        // Jolt ended.
        inJolt = false
        val gap = joltStartTs - prevJoltEndTs
        val opposite = dot(joltPeak, prevPeak) < 0f
        if (alternating == 0 || gap > maxGapNs) {
            alternating = 1
            burstStartTs = joltStartTs
            burstCalm = wasCalmBefore(joltStartTs)
        } else if (opposite) {
            alternating++
        } else if (!opposite) {
            // Same direction twice in a row is a bump, not a shake. Restart from this jolt.
            alternating = 1
            burstStartTs = joltStartTs
            burstCalm = wasCalmBefore(joltStartTs)
        }
        prevPeak[0] = joltPeak[0]; prevPeak[1] = joltPeak[1]; prevPeak[2] = joltPeak[2]
        prevJoltEndTs = timestampNs

        if (alternating >= requiredJolts && burstCalm) {
            alternating = 0
            cooldownUntil = timestampNs + cooldownNs
            return true
        }
        return false
    }

    private fun wasCalmBefore(ts: Long): Boolean {
        var sum = 0f
        var n = 0
        val from = ts - calmWindowNs
        val to = ts - 120_000_000L
        for (i in 0 until histCount) {
            val t = histTs[i]
            if (t in from..to) {
                sum += histMag[i]
                n++
            }
        }
        if (n < 3) return true // Not enough history (just armed): treat as calm.
        return (sum / n) < threshold * CALM_FRACTION
    }

    private fun dot(a: FloatArray, b: FloatArray) = a[0] * b[0] + a[1] * b[1] + a[2] * b[2]

    companion object {
        private const val HIST = 128
        private const val HYSTERESIS = 0.55f
        private const val CALM_FRACTION = 0.4f

        /** Maps the 0..1 sensitivity slider to a threshold: 0 = firm shake needed, 1 = light shake. */
        fun thresholdFor(sensitivity: Float): Float {
            val s = sensitivity.coerceIn(0f, 1f)
            return 20f - s * 11f // 20 m/s^2 .. 9 m/s^2, default 14.5
        }
    }
}
