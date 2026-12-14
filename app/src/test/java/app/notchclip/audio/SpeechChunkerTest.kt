package app.notchclip.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sin

class SpeechChunkerTest {
    private val sr = SpeechChunker.SAMPLE_RATE

    /** "Speech": a loud tone for [speechSec], then silence for [pauseSec], repeated. */
    private fun signal(totalSec: Int, speechSec: Float, pauseSec: Float): ShortArray {
        val out = ShortArray(totalSec * sr)
        val period = speechSec + pauseSec
        for (i in out.indices) {
            val t = i / sr.toFloat()
            val inSpeech = (t % period) < speechSec
            out[i] = if (inSpeech) (8000 * sin(2 * Math.PI * 220 * t)).toInt().toShort() else 0
        }
        return out
    }

    private fun chunkAll(data: ShortArray): List<AudioChunk> {
        val c = SpeechChunker()
        val chunks = ArrayList<AudioChunk>()
        var i = 0
        while (i < data.size) {
            val n = minOf(1234, data.size - i)
            chunks += c.append(data.copyOfRange(i, i + n))
            i += n
        }
        c.flush()?.let { chunks += it }
        return chunks
    }

    @Test fun keepsEverySampleInOrder() {
        val data = signal(95, 4f, 0.6f)
        val chunks = chunkAll(data)
        val joined = chunks.flatMap { it.samples.toList() }.toShortArray()
        assertEquals(data.size, joined.size)
        assertTrue(data.contentEquals(joined))
        var pos = 0L
        chunks.forEachIndexed { idx, ch -> assertEquals(idx, ch.index); assertEquals(pos, ch.startSample); pos += ch.samples.size }
    }

    @Test fun chunksStayWithinMaximum() {
        val chunks = chunkAll(signal(120, 100f, 0f)) // no pauses at all
        chunks.forEach { assertTrue(it.samples.size <= 28 * sr) }
    }

    @Test fun cutsInsidePauses() {
        val data = signal(80, 4f, 0.8f)
        val chunks = chunkAll(data)
        assertTrue(chunks.size >= 3)
        chunks.dropLast(1).forEach { ch ->
            val last = ch.samples.takeLast(160) // final 10 ms before the cut
            assertTrue("cut landed in speech", last.all { it.toInt() == 0 })
        }
    }
}
