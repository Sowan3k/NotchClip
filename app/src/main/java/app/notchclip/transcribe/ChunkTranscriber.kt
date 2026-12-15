package app.notchclip.transcribe

import app.notchclip.audio.PcmMath
import app.notchclip.audio.SpeechChunker

/**
 * Transcribes one chunk (already level-normalised as a whole) and recovers quiet passages
 * the voice detector skipped.
 *
 * Every pass uses the voice detector. A pass without it once recovered muffled speech, but
 * on music it made Whisper invent text and run for minutes on a phone. Empty stretches are
 * instead raised to their own level and checked again with a lower detector threshold, which
 * accepts speech played through a phone speaker while still rejecting most music.
 *
 * A chunk can mix loud speech (you, close to the mic) with quiet speech (a video playing
 * from the speaker). With one gain for the whole chunk, the quiet part can fall under the
 * detector's threshold. After the first pass, every stretch of at least [minGapMs] with no
 * text, but with clear sound activity, is raised to its own level and transcribed alone.
 * Results are merged in time order; words that repeat across a seam are removed once.
 */
class ChunkTranscriber(
    private val call: (pcm: FloatArray, prompt: String?, vadPath: String?, vadThreshold: Float) -> Array<NativeSegment>?,
    private val minGapMs: Long = 1500,
    private val recoveryThreshold: Float = RECOVERY_VAD_THRESHOLD,
) {
    private val sr = SpeechChunker.SAMPLE_RATE

    fun run(pcm: FloatArray, prompt: String?, vadPath: String?): List<NativeSegment>? {
        val first = call(pcm, prompt, vadPath, VAD_THRESHOLD) ?: return null
        val segs = first.filter { it.text.isNotBlank() }.sortedBy { it.startMs }.toMutableList()
        if (vadPath == null) return segs
        val totalMs = pcm.size * 1000L / sr
        val added = ArrayList<NativeSegment>()
        for ((a, b) in uncovered(segs, totalMs)) {
            val from = ((a + if (a > 0) MARGIN_MS else 0) * sr / 1000).toInt().coerceIn(0, pcm.size)
            val to = ((b - if (b < totalMs) MARGIN_MS else 0) * sr / 1000).toInt().coerceIn(from, pcm.size)
            if (to - from < sr) continue
            val region = pcm.copyOfRange(from, to)
            if (!PcmMath.hasSoundActivity(region)) continue
            val norm = PcmMath.normalizeFloat(region)
            val before = segs.filter { it.endMs <= a }.joinToString(" ") { it.text.trim() }
            val regionPrompt = ((prompt ?: "") + " " + before).trim().takeLast(220).ifBlank { null }
            val out = call(norm, regionPrompt, vadPath, recoveryThreshold) ?: continue
            // The lower threshold lets some music through, and Whisper then guesses a few
            // words ("The", "I'm not a a") with low confidence (0.06 to 0.31 in testing).
            // Recovered speech came back as full sentences at about 0.77.
            if (!looksLikeSpeech(out)) continue
            val offset = from * 1000L / sr
            out.filter { it.text.isNotBlank() }.forEach { added += NativeSegment(it.startMs + offset, it.endMs + offset, it.text, it.noSpeechProb) }
        }
        if (added.isEmpty()) return segs
        val merged = (segs + added).sortedBy { it.startMs }
        return removeSeamRepeats(merged)
    }

    /** Time ranges (ms) of at least [minGapMs] not covered by any segment. */
    fun uncovered(segs: List<NativeSegment>, totalMs: Long): List<Pair<Long, Long>> {
        val gaps = ArrayList<Pair<Long, Long>>()
        var cursor = 0L
        for (s in segs) {
            val start = effectiveStart(s)
            if (start - cursor >= minGapMs) gaps += cursor to start
            cursor = maxOf(cursor, s.endMs)
        }
        if (totalMs - cursor >= minGapMs) gaps += cursor to totalMs
        return gaps
    }

    /**
     * With the voice detector on, a segment's start can stretch back over audio the detector
     * removed. A segment far longer than its words need (under one word per second) is
     * treated as covering only the end of its span, where its words are.
     */
    fun effectiveStart(s: NativeSegment): Long {
        val dur = s.endMs - s.startMs
        val words = s.text.trim().split(Regex("\\s+")).count { it.any(Char::isLetterOrDigit) }
        if (dur <= 3000 || words * 1000L >= dur) return s.startMs
        return maxOf(s.startMs, s.endMs - (words * 450L + 900L))
    }

    companion object {
        private const val MARGIN_MS = 150L
        const val VAD_THRESHOLD = 0.45f
        const val RECOVERY_VAD_THRESHOLD = 0.1f
        private const val MIN_RECOVERED_WORDS = 2
        private const val MIN_RECOVERED_PROB = 0.5f

        /** At least two words, with a word-weighted mean confidence of at least 0.5. */
        fun looksLikeSpeech(out: Array<NativeSegment>): Boolean {
            var words = 0
            var weighted = 0f
            for (s in out) {
                val n = wordCount(s.text)
                words += n
                weighted += n * s.avgProb
            }
            return words >= MIN_RECOVERED_WORDS && weighted / words >= MIN_RECOVERED_PROB
        }

        fun wordCount(text: String): Int = text.trim().split(Regex("\\s+")).count { w -> w.any(Char::isLetter) }

        /** Drops up to 6 words at the start of a segment that repeat the end of the previous one. */
        fun removeSeamRepeats(segs: List<NativeSegment>): List<NativeSegment> {
            val out = ArrayList<NativeSegment>()
            for (s in segs) {
                val prev = out.lastOrNull()
                if (prev == null) { out += s; continue }
                val pw = words(prev.text)
                val sw = s.text.trim().split(Regex("\\s+"))
                var cut = 0
                for (k in minOf(6, pw.size, sw.size) downTo 2) {
                    if (pw.takeLast(k) == sw.take(k).map { norm(it) }) { cut = k; break }
                }
                val text = if (cut > 0) sw.drop(cut).joinToString(" ") else s.text
                if (text.isNotBlank()) out += NativeSegment(s.startMs, s.endMs, if (cut > 0) " $text" else text, s.noSpeechProb)
            }
            return out
        }

        private fun norm(w: String) = w.lowercase().filter { it.isLetterOrDigit() || it == '\'' }
        private fun words(t: String) = t.trim().split(Regex("\\s+")).map { norm(it) }
    }
}

