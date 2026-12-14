package app.notchclip.audio

import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.sqrt

object PcmMath {
    fun rms(buf: ShortArray, from: Int = 0, to: Int = buf.size): Float {
        if (to <= from) return 0f
        var sum = 0.0
        for (i in from until to) {
            val v = buf[i] / 32768.0
            sum += v * v
        }
        return sqrt(sum / (to - from)).toFloat()
    }

    /** Maps RMS (0..1) to a 0..1 display level using a -55..-10 dBFS range. */
    fun level(rms: Float): Float {
        if (rms <= 1e-6f) return 0f
        val db = 20f * log10(rms)
        return ((db + 55f) / 45f).coerceIn(0f, 1f)
    }

    /**
     * Converts 16-bit PCM to float for Whisper: removes the DC offset, then raises quiet
     * recordings to a steady speech loudness. Speech played from another phone's
     * loudspeaker and picked up by the mic is often 20 to 30 dB quieter than speech into
     * the mic, and the voice detector and Whisper both work far better at normal levels.
     * Loudness is measured on the loudest 30% of 30 ms frames (the speech), not the peak,
     * so a single click can't block the boost. Peaks above 0.9 are softly limited.
     * No filtering is applied, so no speech content is removed.
     */
    fun toWhisperFloat(pcm: ShortArray, maxGain: Float = 40f, targetRms: Float = 0.08f, windowFrames: Int = Int.MAX_VALUE): FloatArray {
        val n = pcm.size
        val out = FloatArray(n)
        if (n == 0) return out
        var mean = 0.0
        for (v in pcm) mean += v
        mean /= n
        for (i in 0 until n) out[i] = ((pcm[i] - mean) / 32768.0).toFloat()
        if (activeRms(out) < 3e-4f) return out // digital silence or near it: leave untouched

        // Slow automatic gain: each 30 ms frame takes its gain from the loudest frame within
        // +-1.5 s, so a quiet passage next to a loud one is still raised, while gain never
        // changes inside a word. Gains are smoothed and interpolated per sample.
        val r = frameRms(out)
        val frames = r.size
        val win = windowFrames.coerceAtMost(maxOf(1, r.size))
        val globalMax = r.maxOrNull() ?: 0f
        val g = FloatArray(frames) { f ->
            var local = 0f
            if (win >= frames) local = globalMax
            else for (k in maxOf(0, f - win)..minOf(frames - 1, f + win)) if (r[k] > local) local = r[k]
            if (local < 3e-4f) 1f else (targetRms / (local * 0.7f)).coerceIn(1f, maxGain)
        }
        // Smooth (5-frame moving average, applied twice).
        repeat(2) {
            val c = g.copyOf()
            for (f in 0 until frames) {
                var sum = 0f; var cnt = 0
                for (k in maxOf(0, f - 2)..minOf(frames - 1, f + 2)) { sum += c[k]; cnt++ }
                g[f] = sum / cnt
            }
        }
        val half = FRAME30 / 2f
        for (i in 0 until n) {
            val pos = ((i - half) / FRAME30).coerceIn(0f, (frames - 1).toFloat())
            val f0 = pos.toInt()
            val f1 = minOf(f0 + 1, frames - 1)
            val t = pos - f0
            val gain = if (frames == 0) 1f else g[f0] + (g[f1] - g[f0]) * t
            out[i] = softLimit(out[i] * gain)
        }
        return out
    }

    /** Raises an already converted float region to the target speech loudness. */
    fun normalizeFloat(x: FloatArray, maxGain: Float = 40f, targetRms: Float = 0.08f): FloatArray {
        // Same rule as toWhisperFloat: gain from the loudest 30 ms frame.
        val loudest = frameRms(x).maxOrNull() ?: 0f
        if (loudest < 3e-4f) return x.copyOf()
        val gain = (targetRms / (loudest * 0.7f)).coerceIn(0.25f, maxGain)
        return FloatArray(x.size) { softLimit(x[it] * gain) }
    }

    private fun softLimit(x: Float): Float {
        val a = abs(x)
        if (a <= 0.9f) return x
        val y = 0.9f + 0.1f * kotlin.math.tanh((a - 0.9f) / 0.1f)
        return if (x < 0) -y else y
    }

    private const val FRAME30 = 480 // 30 ms at 16 kHz

    private fun frameRms(x: FloatArray): FloatArray {
        val frames = x.size / FRAME30
        if (frames == 0) {
            var s = 0.0; for (v in x) s += v * v
            return floatArrayOf(sqrt(s / x.size.coerceAtLeast(1)).toFloat())
        }
        return FloatArray(frames) { f ->
            var s = 0.0
            val o = f * FRAME30
            for (i in o until o + FRAME30) s += x[i] * x[i]
            sqrt(s / FRAME30).toFloat()
        }
    }

    /** RMS of the loudest 30% of 30 ms frames: a robust estimate of speech loudness. */
    fun activeRms(x: FloatArray): Float {
        val r = frameRms(x).sortedArray()
        val from = (r.size * 0.7f).toInt().coerceAtMost(r.size - 1)
        var s = 0.0
        for (i in from until r.size) s += r[i] * r[i]
        return sqrt(s / (r.size - from)).toFloat()
    }

    /**
     * True when the audio clearly contains sound events above its own background: the
     * loud frames are at least ~9 dB above the quiet ones. Used to decide whether an
     * empty result from the voice detector deserves a second pass without it.
     */
    fun hasSoundActivity(x: FloatArray): Boolean {
        val r = frameRms(x).sortedArray()
        if (r.size < 10) return false
        val quiet = r[(r.size * 0.2f).toInt()]
        val loud = r[(r.size * 0.9f).toInt().coerceAtMost(r.size - 1)]
        return loud > 1e-3f && loud > quiet * 2.8f
    }
}

/**
 * Converts 48 kHz (or 32/44.1 kHz integer multiples handled approximately) audio to 16 kHz
 * when a device refuses to record at 16 kHz directly. Uses a windowed-sinc low-pass FIR
 * followed by decimation by 3 (48k -> 16k).
 */
class Decimator3 {
    private val taps: FloatArray = run {
        val n = 63
        val fc = 7200f / 48000f // cutoff just below the 8 kHz Nyquist of the output
        FloatArray(n) { i ->
            val m = i - (n - 1) / 2f
            val sinc = if (m == 0f) 2f * fc else (kotlin.math.sin(2.0 * Math.PI * fc * m) / (Math.PI * m)).toFloat()
            val w = (0.42 - 0.5 * kotlin.math.cos(2 * Math.PI * i / (n - 1)) + 0.08 * kotlin.math.cos(4 * Math.PI * i / (n - 1))).toFloat()
            sinc * w
        }.let { t -> val s = t.sum(); FloatArray(t.size) { t[it] / s } }
    }
    private val history = FloatArray(taps.size)
    private var phase = 0

    /** Processes [input] (48 kHz) and returns the 16 kHz samples produced. */
    fun process(input: ShortArray, count: Int): ShortArray {
        val out = ShortArray(count / 3 + 2)
        var o = 0
        for (i in 0 until count) {
            System.arraycopy(history, 1, history, 0, history.size - 1)
            history[history.size - 1] = input[i].toFloat()
            phase++
            if (phase == 3) {
                phase = 0
                var acc = 0f
                for (k in taps.indices) acc += taps[k] * history[k]
                out[o++] = acc.coerceIn(-32768f, 32767f).toInt().toShort()
            }
        }
        return out.copyOf(o)
    }
}
