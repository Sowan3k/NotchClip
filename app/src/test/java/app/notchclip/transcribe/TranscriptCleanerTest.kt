package app.notchclip.transcribe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TranscriptCleanerTest {
    private fun seg(t: String, s: Long = 0, e: Long = 1000, ns: Float = 0f) = TimedSegment(s, e, t, ns)

    @Test fun keepsWordsExactly() {
        val out = TranscriptCleaner.clean(listOf(seg(" And so my fellow Americans,"), seg(" ask not what your country can do for you.", 1000, 3000)))
        assertEquals("And so my fellow Americans, ask not what your country can do for you.", out)
    }

    @Test fun removesAnnotations() {
        val out = TranscriptCleaner.clean(listOf(seg("[Music]"), seg(" Hello there. (applause)", 1000, 2000), seg("♪ ♪", 2000, 3000)))
        assertEquals("Hello there.", out)
    }

    @Test fun removesSilenceHallucinationOnlyWhenLikelySilence() {
        val silent = TranscriptCleaner.clean(listOf(seg("We start now.", 0, 2000), seg(" Thank you.", 2000, 3000, ns = 0.7f)))
        assertEquals("We start now.", silent)
        val spoken = TranscriptCleaner.clean(listOf(seg("We start now.", 0, 2000), seg(" Thank you.", 2000, 3000, ns = 0.01f)))
        assertEquals("We start now. Thank you.", spoken)
    }

    @Test fun collapsesRepetitionLoops() {
        val segs = listOf(seg("Okay let's go."), seg("I will be there.", 1000, 2000), seg("I will be there.", 2000, 3000), seg("I will be there.", 3000, 4000), seg("I will be there.", 4000, 5000))
        val out = TranscriptCleaner.clean(segs)
        assertEquals(1, Regex("I will be there").findAll(out).count())
        assertTrue(out.startsWith("Okay let's go."))
    }

    @Test fun keepsDeliberateDoubleRepeat() {
        val out = TranscriptCleaner.clean(listOf(seg("No."), seg("No.", 1000, 2000)))
        assertEquals("No. No.", out)
    }

    @Test fun fillersRemovedOnlyWhenAsked() {
        val segs = listOf(seg("Um, I think, uh, it works."))
        assertTrue(TranscriptCleaner.clean(segs).contains("Um"))
        val clean = TranscriptCleaner.clean(segs, CleanOptions(removeFillers = true))
        assertFalse(clean.contains("Um", ignoreCase = false))
        assertFalse(clean.contains(" uh"))
        assertTrue(clean.contains("I think"))
        assertTrue(clean.contains("it works."))
    }

    @Test fun emptyInputGivesEmptyText() {
        assertEquals("", TranscriptCleaner.clean(listOf(seg("[BLANK_AUDIO]"))))
    }
}
