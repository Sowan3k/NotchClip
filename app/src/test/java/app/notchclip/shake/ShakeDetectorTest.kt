package app.notchclip.shake

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin

class ShakeDetectorTest {
    private val hz = 50
    private val stepNs = 1_000_000_000L / hz

    /** Feeds [seconds] of samples; [motion] returns linear acceleration (x, y, z) at time t. Gravity is added on z. */
    private fun run(d: ShakeDetector, seconds: Float, startNs: Long, motion: (Float) -> Triple<Float, Float, Float>): Pair<Int, Long> {
        var fires = 0
        var ts = startNs
        val n = (seconds * hz).toInt()
        for (i in 0 until n) {
            val (x, y, z) = motion(i / hz.toFloat())
            if (d.onSample(x, y, z + 9.81f, ts)) fires++
            ts += stepNs
        }
        return fires to ts
    }

    private fun rest(d: ShakeDetector, s: Float, start: Long) = run(d, s, start) { Triple(0f, 0f, 0f) }

    @Test fun firmShakeFiresOnce() {
        val d = ShakeDetector(0.5f)
        val (_, t) = rest(d, 2f, 1L)
        val (fires, _) = run(d, 1f, t) { tt -> Triple(25f * sin(2 * PI * 6 * tt).toFloat(), 0f, 0f) }
        assertEquals(1, fires)
    }

    @Test fun walkingDoesNotFire() {
        val d = ShakeDetector(0.5f)
        val (_, t) = rest(d, 1f, 1L)
        val (fires, _) = run(d, 20f, t) { tt -> Triple(1.5f * sin(2 * PI * 1 * tt).toFloat(), 0f, 3f * sin(2 * PI * 2 * tt).toFloat()) }
        assertEquals(0, fires)
    }

    @Test fun runningDoesNotFire() {
        val d = ShakeDetector(0.5f)
        val (_, t) = rest(d, 1f, 1L)
        val (fires, _) = run(d, 20f, t) { tt -> Triple(0f, 3f * sin(2 * PI * 1.4 * tt).toFloat(), 9f * sin(2 * PI * 2.8 * tt).toFloat()) }
        assertEquals(0, fires)
    }

    @Test fun singleBumpDoesNotFire() {
        val d = ShakeDetector(0.5f)
        val (_, t) = rest(d, 2f, 1L)
        val (fires, t2) = run(d, 0.1f, t) { Triple(35f, 0f, 0f) }
        val (more, _) = rest(d, 2f, t2)
        assertEquals(0, fires + more)
    }

    @Test fun phoneSetDownOnTableDoesNotFire() {
        val d = ShakeDetector(0.5f)
        val (_, t) = rest(d, 2f, 1L)
        // A sharp knock followed by a short damped rattle.
        val (fires, _) = run(d, 0.6f, t) { tt -> Triple(0f, 0f, (30f * sin(2 * PI * 15 * tt) * kotlin.math.exp(-tt * 18.0)).toFloat()) }
        assertEquals(0, fires)
    }

    @Test fun lowSensitivityNeedsHarderShake() {
        val d = ShakeDetector(0f)
        val (_, t) = rest(d, 2f, 1L)
        val (fires, _) = run(d, 1f, t) { tt -> Triple(16f * sin(2 * PI * 6 * tt).toFloat(), 0f, 0f) }
        assertEquals(0, fires)
    }

    @Test fun secondShakeAfterCooldownFiresAgain() {
        val d = ShakeDetector(0.5f)
        var (_, t) = rest(d, 2f, 1L)
        val shake = { tt: Float -> Triple(25f * sin(2 * PI * 6 * tt).toFloat(), 0f, 0f) }
        val (a, t1) = run(d, 1f, t, shake)
        val (_, t2) = rest(d, 2f, t1)
        val (b, _) = run(d, 1f, t2, shake)
        assertEquals(1, a); assertEquals(1, b)
    }
}
