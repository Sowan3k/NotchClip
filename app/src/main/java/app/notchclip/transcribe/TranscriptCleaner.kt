package app.notchclip.transcribe

/** A decoded segment with times relative to the whole recording. */
data class TimedSegment(val startMs: Long, val endMs: Long, val text: String, val noSpeechProb: Float = 0f)

data class CleanOptions(
    val removeFillers: Boolean = false,
    val paragraphs: Boolean = false,
)

/**
 * Turns raw Whisper segments into clipboard text.
 *
 * It never paraphrases or summarises. It only:
 *  - removes non-speech annotations ([Music], (applause), ♪) and well-known Whisper
 *    hallucinations that appear on silence or music,
 *  - collapses a sentence that Whisper repeated in a loop,
 *  - normalises whitespace and spacing around punctuation,
 *  - optionally removes pure filler words (um, uh) and adds paragraph breaks at long pauses.
 */
object TranscriptCleaner {

    private val annotationOnly = Regex("""^[\s\-–—]*([\[(*♪♫][^\])*♪♫]*[\])*♪♫]?[\s.]*)+$""")
    private val inlineAnnotation = Regex(
        """[\[(]\s*(music|applause|laughter|laughs|laughing|silence|blank_audio|noise|inaudible|background noise|upbeat music|music playing|cheering|sighs|coughs|clears throat|static)[^\])]*[\])]""",
        RegexOption.IGNORE_CASE,
    )
    private val musicNotes = Regex("[♪♫]+")

    /** Always dropped when they form a whole segment: credits that only exist in training data. */
    private val strongHallucinations = listOf(
        Regex("""^(subtitles|captions|transcription|transcript|translated|translation)\s+(by|provided by)\b.*$""", RegexOption.IGNORE_CASE),
        Regex(""".*\bamara\.org\b.*""", RegexOption.IGNORE_CASE),
        Regex("""^www\.[a-z0-9.-]+\.[a-z]{2,}\.?$""", RegexOption.IGNORE_CASE),
    )

    /** Dropped only when Whisper itself thinks the segment is probably not speech. */
    private val weakHallucinations = Regex(
        """^(thank you( so much)?( for watching| for listening)?|thanks for watching|please subscribe|like and subscribe|bye|you|okay|so)[.!]*$""",
        RegexOption.IGNORE_CASE,
    )

    private val fillers = Regex("""(?i)(?<![\w'])(?:um+|uh+|uhm+|umm+|erm+|er|ah+|hmm+|mm+)(?![\w'])[,]?\s*""")

    fun clean(segments: List<TimedSegment>, options: CleanOptions = CleanOptions()): String {
        val kept = ArrayList<TimedSegment>(segments.size)
        for (s in segments) {
            var t = s.text
            t = inlineAnnotation.replace(t, " ")
            t = musicNotes.replace(t, " ")
            t = t.trim()
            if (t.isEmpty()) continue
            if (annotationOnly.matches(t)) continue
            if (strongHallucinations.any { it.matches(t) }) continue
            if (weakHallucinations.matches(t) && s.noSpeechProb >= 0.3f) continue
            if (options.removeFillers) t = fillers.replace(t, "").trim()
            if (t.isEmpty() || t.all { !it.isLetterOrDigit() }) continue
            kept += s.copy(text = t)
        }
        val deduped = collapseLoops(kept)
        if (deduped.isEmpty()) return ""

        val sb = StringBuilder()
        var sentencesInParagraph = 0
        for ((i, s) in deduped.withIndex()) {
            if (i > 0) {
                val gap = s.startMs - deduped[i - 1].endMs
                val paragraphBreak = options.paragraphs &&
                    ((gap >= 1_200 && sentencesInParagraph >= 2) || sentencesInParagraph >= 5) &&
                    endsSentence(sb)
                if (paragraphBreak) {
                    sb.append("\n\n"); sentencesInParagraph = 0
                } else {
                    sb.append(' ')
                }
            }
            sb.append(s.text)
            sentencesInParagraph += countSentences(s.text)
        }
        return normalize(sb.toString(), capitalizeAfterRemoval = options.removeFillers)
    }

    /** Whitespace and punctuation normalisation. Keeps line breaks that separate paragraphs. */
    fun normalize(input: String, capitalizeAfterRemoval: Boolean = false): String {
        var t = input.replace(' ', ' ')
        t = t.replace(Regex("[ \\t]+"), " ")
        t = t.replace(Regex(" *\\n *"), "\n")
        t = t.replace(Regex("\\n{3,}"), "\n\n")
        t = t.replace(Regex(" +([,.!?;:%])"), "$1")
        t = t.replace(Regex("([,;:])(?=[A-Za-z])"), "$1 ")
        t = t.replace(Regex(",{2,}"), ",")
        t = t.replace(Regex("^[,;:\\s]+"), "")
        t = t.trim()
        if (t.isNotEmpty() && t[0].isLowerCase()) t = t[0].uppercaseChar() + t.substring(1)
        if (capitalizeAfterRemoval) {
            t = Regex("([.!?]\\s+)([a-z])").replace(t) { m -> m.groupValues[1] + m.groupValues[2].uppercase() }
        }
        return t
    }

    /** Removes runs where Whisper emitted the same text three or more times in a row (keeps one). */
    private fun collapseLoops(segments: List<TimedSegment>): List<TimedSegment> {
        val out = ArrayList<TimedSegment>(segments.size)
        var i = 0
        while (i < segments.size) {
            var j = i + 1
            while (j < segments.size && key(segments[j].text) == key(segments[i].text)) j++
            val runLength = j - i
            if (runLength >= 3) out += segments[i].copy(endMs = segments[j - 1].endMs)
            else for (k in i until j) out += segments[k]
            i = j
        }
        return out.map { it.copy(text = collapseInnerRepeats(it.text)) }
    }

    /** "a. a. a. a." inside one segment -> "a." when a sentence repeats 3+ times consecutively. */
    private fun collapseInnerRepeats(text: String): String {
        val parts = text.split(Regex("(?<=[.!?])\\s+"))
        if (parts.size < 3) return text
        val out = ArrayList<String>()
        var count = 0
        for (p in parts) {
            if (out.isNotEmpty() && key(out.last()) == key(p)) count++ else count = 0
            out += p
            // Three identical sentences in a row: keep only the first.
            if (count == 2) { out.removeAt(out.size - 1); out.removeAt(out.size - 1) }
            else if (count > 2) out.removeAt(out.size - 1)
        }
        return out.joinToString(" ")
    }

    private fun key(s: String) = s.lowercase().filter { it.isLetterOrDigit() }

    private fun countSentences(s: String) = s.count { it == '.' || it == '!' || it == '?' }.coerceAtLeast(1)

    private fun endsSentence(sb: StringBuilder): Boolean {
        val last = sb.trimEnd().lastOrNull() ?: return false
        return last == '.' || last == '!' || last == '?' || last == '"'
    }
}
