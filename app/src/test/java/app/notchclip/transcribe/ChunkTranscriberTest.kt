package app.notchclip.transcribe

import app.notchclip.audio.PcmMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sin

class ChunkTranscriberTest {
    private fun seg(a: Long, b: Long, t: String) = NativeSegment(a, b, t, 0f)

    @Test fun seamRepeatsRemovedOnce() {
        val out = ChunkTranscriber.removeSeamRepeats(listOf(seg(0, 2000, " we went to the store"), seg(2000, 4000, " to the store and bought bread")))
        assertEquals(" and bought bread", out[1].text)
    }

    @Test fun singleRepeatedWordIsKept() {
        val out = ChunkTranscriber.removeSeamRepeats(listOf(seg(0, 1000, " No."), seg(1000, 2000, " No.")))
        assertEquals(2, out.size)
    }

    @Test fun sparseSegmentCoversOnlyItsEnd() {
        val t = ChunkTranscriber({ _, _, _, _ -> emptyArray() })
        assertEquals(12_850L, t.effectiveStart(seg(6000, 16_000, " And so my fellow Americans.")))
        assertEquals(0L, t.effectiveStart(seg(0, 10_000, " one two three four five six seven eight nine ten eleven twelve")))
    }

    @Test fun uncoveredFindsLongGapsOnly() {
        val t = ChunkTranscriber({ _, _, _, _ -> emptyArray() })
        val gaps = t.uncovered(listOf(seg(0, 3000, " a b c d e f"), seg(3500, 6000, " a b c d e f"), seg(9000, 10_000, " hi there")), 14_000)
        assertEquals(listOf(6000L to 9000L, 10_000L to 14_000L), gaps)
    }

    @Test fun silentRegionIsNotRetried() {
        var calls = 0
        val pcm = FloatArray(16000 * 6)
        val t = ChunkTranscriber({ _, _, _, _ -> calls++; emptyArray() })
        t.run(pcm, null, "vad")
        assertEquals(1, calls)
    }

    @Test fun musicIsNeverDecodedWithoutVoiceDetector() {
        // Loud bursts with sound activity, like a Reel's music, where the detector finds no speech.
        val music = FloatArray(16000 * 12) { i -> if ((i / 4000) % 2 == 0) (0.3 * sin(i * 0.05)).toFloat() else 0.001f * sin(i * 1.3f) }
        val vads = ArrayList<String?>()
        val t = ChunkTranscriber({ _, _, v, _ -> vads += v; emptyArray() })
        t.run(music, null, "vad")
        assertTrue("every pass must use the voice detector", vads.all { it != null })
        assertTrue("at most the first pass plus one gap pass", vads.size <= 2)
    }

    @Test fun recoveredLoneWordIsDropped() {
        // First pass finds nothing; the recovery pass on "music" returns a lone word.
        val music = FloatArray(16000 * 6) { i -> if ((i / 4000) % 2 == 0) (0.3 * sin(i * 0.05)).toFloat() else 0.001f * sin(i * 1.3f) }
        var n = 0
        val t = ChunkTranscriber({ _, _, _, _ -> if (n++ == 0) emptyArray() else arrayOf(seg(0, 600, " the")) })
        assertEquals(0, t.run(music, null, "vad")!!.size)
        n = 0
        val t2 = ChunkTranscriber({ _, _, _, _ -> if (n++ == 0) emptyArray() else arrayOf(seg(0, 4000, " ask what you can do")) })
        assertEquals(1, t2.run(music, null, "vad")!!.size)
    }

    @Test fun lowConfidenceRecoveryIsDropped() {
        assertFalse(ChunkTranscriber.looksLikeSpeech(arrayOf(NativeSegment(0, 700, " I'm not a a", 0f, 0.09f))))
        assertFalse(ChunkTranscriber.looksLikeSpeech(arrayOf(NativeSegment(0, 700, " ♪♪♪", 0f, 0.67f))))
        assertTrue(ChunkTranscriber.looksLikeSpeech(arrayOf(NativeSegment(0, 9000, " and so my fellow Americans, ask not", 0f, 0.77f))))
    }

    @Test fun soundActivityDetectsSpeechLikeBursts() {
        val bursts = FloatArray(16000 * 4) { i -> if ((i / 8000) % 2 == 0) (0.05 * sin(i * 0.1)).toFloat() else 0.0005f * sin(i * 1.3f) }
        assertTrue(PcmMath.hasSoundActivity(bursts))
        val steady = FloatArray(16000 * 4) { i -> 0.01f * sin(i * 0.7f) }
        assertFalse(PcmMath.hasSoundActivity(steady))
    }
}
