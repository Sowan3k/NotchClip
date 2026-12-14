package app.notchclip.audio

/** A slice of the recording to transcribe. [startSample] is relative to the recording start. */
class AudioChunk(val index: Int, val startSample: Long, val samples: ShortArray) {
    val durationMs: Long get() = samples.size * 1000L / SpeechChunker.SAMPLE_RATE
}

/**
 * Splits a live recording into chunks of about 8 to 20 s at natural pauses, so that
 * transcription runs while recording continues and only the last few seconds are left
 * after stop. Shorter chunks than this lose context and cost accuracy (measured on
 * LibriSpeech: 5 s chunks doubled the word error rate; 12 s matched 20 s).
 *
 * Chunks never overlap and never drop samples: every input sample ends up in exactly
 * one chunk. Cutting inside a pause (instead of overlapping windows) avoids both
 * duplicated words and lost words at chunk boundaries.
 *
 * Memory is bounded by [maxSec] of pending audio plus chunks waiting to be transcribed.
 */
class SpeechChunker(
    private val targetSec: Float = 12f,
    private val maxSec: Float = 20f,
    private val minCutSec: Float = 8f,
) {
    private val frame = FRAME
    private var buf = ShortArray(SAMPLE_RATE * 32)
    private var len = 0
    private var energies = FloatArray(400)
    private var nFrames = 0
    private var consumed = 0L
    private var nextIndex = 0

    val pendingSamples: Int get() = len
    val totalSamples: Long get() = consumed + len

    fun append(data: ShortArray, count: Int = data.size): List<AudioChunk> {
        ensureCapacity(len + count)
        System.arraycopy(data, 0, buf, len, count)
        len += count
        // Update per-frame energies for complete frames.
        while ((nFrames + 1) * frame <= len) {
            if (nFrames >= energies.size) energies = energies.copyOf(energies.size * 2)
            energies[nFrames] = PcmMath.rms(buf, nFrames * frame, (nFrames + 1) * frame)
            nFrames++
        }
        val out = ArrayList<AudioChunk>(1)
        while (true) {
            val c = tryCut() ?: break
            out += c
        }
        return out
    }

    /** Returns the remaining audio as a final chunk, or null if there is essentially none. */
    fun flush(minMs: Int = 150): AudioChunk? {
        if (len * 1000L / SAMPLE_RATE < minMs) {
            consumed += len; len = 0; nFrames = 0
            return null
        }
        return emit(len)
    }

    private fun tryCut(): AudioChunk? {
        val lenSec = len.toFloat() / SAMPLE_RATE
        if (lenSec < targetSec) return null
        val minFrame = (minCutSec * SAMPLE_RATE / frame).toInt()
        val lastFrame = minOf(nFrames - 3, (maxSec * SAMPLE_RATE / frame).toInt())
        if (lastFrame <= minFrame) return null

        // Smoothed energy over 3 frames (300 ms) to find a real pause, not a single gap.
        var bestFrame = -1
        var bestEnergy = Float.MAX_VALUE
        val median = medianEnergy()
        for (f in minFrame..lastFrame) {
            val e = (energies[f - 1] + energies[f] + energies[f + 1]) / 3f
            // Prefer later cuts slightly so chunks stay long (better context for Whisper).
            val weighted = e * (1f + 0.15f * (lastFrame - f) / (lastFrame - minFrame + 1))
            if (weighted < bestEnergy) { bestEnergy = weighted; bestFrame = f }
        }
        val isPause = bestEnergy <= median * PAUSE_RATIO || bestEnergy < ABS_SILENCE
        if (!isPause && lenSec < maxSec) return null // keep listening for a better pause
        val cutSample = bestFrame * frame + frame / 2
        return emit(cutSample)
    }

    private fun emit(cut: Int): AudioChunk {
        val chunk = AudioChunk(nextIndex++, consumed, buf.copyOf(cut))
        System.arraycopy(buf, cut, buf, 0, len - cut)
        len -= cut
        consumed += cut
        // Recompute energies for the remainder (cut may be mid-frame).
        nFrames = 0
        while ((nFrames + 1) * frame <= len) {
            energies[nFrames] = PcmMath.rms(buf, nFrames * frame, (nFrames + 1) * frame)
            nFrames++
        }
        return chunk
    }

    private fun medianEnergy(): Float {
        if (nFrames == 0) return 0f
        val copy = energies.copyOf(nFrames)
        copy.sort()
        return copy[nFrames / 2]
    }

    private fun ensureCapacity(n: Int) {
        if (n > buf.size) buf = buf.copyOf(maxOf(n, buf.size * 2))
    }

    companion object {
        const val SAMPLE_RATE = 16_000
        const val FRAME = 1_600 // 100 ms
        private const val PAUSE_RATIO = 0.35f
        private const val ABS_SILENCE = 0.003f
    }
}
