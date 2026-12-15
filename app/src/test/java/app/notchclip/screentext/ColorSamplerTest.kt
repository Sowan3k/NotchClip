package app.notchclip.screentext

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ColorSamplerTest {
    private val w = 200
    private val h = 200

    /** A background colour with a block of "glyph" stripes inside [box]. */
    private fun image(bg: Int, fg: Int, box: Box): IntArray {
        val px = IntArray(w * h) { bg }
        for (y in box.top until box.bottom) for (x in box.left until box.right) if ((x / 3) % 2 == 0 && (y / 4) % 2 == 0) px[y * w + x] = fg
        return px
    }

    @Test fun backgroundIsTheColourAroundTheBlock() {
        val bg = ColorSampler.argb(250, 240, 230)
        val box = Box(50, 50, 150, 80)
        val px = image(bg, ColorSampler.argb(20, 20, 20), box)
        assertEquals(bg, ColorSampler.background(px, w, h, box))
    }

    @Test fun foregroundFindsTheLetterColour() {
        val bg = ColorSampler.argb(16, 16, 18)
        val fg = ColorSampler.argb(240, 240, 240)
        val box = Box(50, 50, 150, 80)
        val px = image(bg, fg, box)
        assertEquals(fg, ColorSampler.foreground(px, w, h, box, ColorSampler.background(px, w, h, box)))
    }

    @Test fun lowContrastTextFallsBackToBlackOrWhite() {
        val bg = ColorSampler.argb(240, 240, 240)
        assertEquals(0xFF111111.toInt(), ColorSampler.readableText(bg, ColorSampler.argb(225, 225, 225)))
        assertEquals(0xFFFFFFFF.toInt(), ColorSampler.readableText(ColorSampler.argb(10, 10, 30), null))
        val red = ColorSampler.argb(200, 30, 30)
        assertEquals(red, ColorSampler.readableText(bg, red))
    }

    @Test fun blankDetection() {
        val black = IntArray(w * h) { 0xFF000000.toInt() }
        assertTrue(ColorSampler.looksBlank(black, w, h))
        val page = image(ColorSampler.argb(250, 250, 250), 0xFF000000.toInt(), Box(10, 40, 190, 160))
        assertFalse(ColorSampler.looksBlank(page, w, h))
        // A dark app with visible text is not "blank".
        val dark = image(0xFF000000.toInt(), ColorSampler.argb(230, 230, 230), Box(10, 40, 190, 160))
        assertFalse(ColorSampler.looksBlank(dark, w, h))
    }
}
