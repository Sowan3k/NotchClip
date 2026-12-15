package app.notchclip.screentext

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenTextModelTest {
    /** Lays words out left to right, 20 px tall lines, 10 px gaps. */
    private fun line(y: Int, x0: Int, vararg ws: String): List<Pair<String, Box>> {
        var x = x0
        return ws.map { w -> val b = Box(x, y, x + w.length * 10, y + 20); x += w.length * 10 + 10; w to b }
    }

    private val screen = ScreenText.build(
        listOf(
            listOf(line(100, 20, "Breaking", "news"), line(124, 20, "today")),
            listOf(line(300, 20, "The", "quick", "fox"), line(324, 20, "jumps", "over"), line(348, 20, "the", "lazy", "dog.")),
            listOf(line(600, 200, "OK")),
        ),
        1080, 2400,
    )

    @Test fun wordsAreIndexedInReadingOrder() {
        assertEquals(listOf("Breaking", "news", "today", "The", "quick", "fox", "jumps", "over", "the", "lazy", "dog.", "OK"), screen.words.map { it.text })
        assertEquals((0..11).toList(), screen.words.map { it.index })
    }

    @Test fun blockTextJoinsWrappedLinesWithSpaces() {
        assertEquals("The quick fox jumps over the lazy dog.", screen.blocks[1].text)
        assertEquals("Breaking news today\nThe quick fox jumps over the lazy dog.\nOK", screen.allText())
    }

    @Test fun rangeAcrossBlocksKeepsBlocksOnSeparateLines() {
        assertEquals("today\nThe quick", screen.textOf(2..4))
        assertEquals("fox jumps", screen.textOf(5..6))
        assertEquals("", screen.textOf(IntRange.EMPTY))
    }

    @Test fun hyphenatedLineBreakIsMended() {
        assertEquals("information about it", joinLines(listOf("infor-", "mation about it")))
        assertEquals("well- Known", joinLines(listOf("well-", "Known")))
    }

    @Test fun hitTesting() {
        val w = screen.wordAt(25f, 110f, 4f)
        assertEquals("Breaking", w?.text)
        assertNull(screen.wordAt(900f, 900f, 4f))
        assertEquals(1, screen.blockAt(60f, 330f, 6f)?.id)
        assertNull(screen.blockAt(900f, 900f, 6f))
    }

    @Test fun nearestWordFollowsTheFingerAlongALine() {
        // Past the end of "fox" on the same line: still that line's last word.
        assertEquals("fox", screen.nearestWord(400f, 310f, 120f)?.text)
        // Far from everything: nothing.
        assertNull(screen.nearestWord(1000f, 2000f, 60f))
    }

    @Test fun selectionBoxesArePerLine() {
        val boxes = screen.selectionBoxes(4..7)
        assertEquals(2, boxes.size)
        assertEquals(300, boxes[0].top)
        assertEquals(324, boxes[1].top)
    }

    @Test fun centeredBlockIsDetected() {
        val c = ScreenText.build(listOf(listOf(line(0, 100, "A", "centred", "title"), line(24, 160, "here"))), 1080, 2400)
        assertTrue(c.blocks[0].looksCentered)
        assertFalse(screen.blocks[1].looksCentered)
    }

    @Test fun emptyScreen() {
        val e = ScreenText.build(emptyList(), 100, 100)
        assertTrue(e.isEmpty)
        assertEquals("", e.allText())
    }
}
