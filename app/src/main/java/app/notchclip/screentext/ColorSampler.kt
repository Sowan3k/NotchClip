package app.notchclip.screentext

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Picks colours for translated text from the screenshot itself: the background just around a
 * text block, and the colour of the original letters. Works on a plain ARGB IntArray so it can
 * be tested without Android.
 */
object ColorSampler {

    /** Median colour of a thin ring just outside [box]. Medians ignore icons and stray pixels. */
    fun background(px: IntArray, w: Int, h: Int, box: Box): Int {
        val rs = ArrayList<Int>(256); val gs = ArrayList<Int>(256); val bs = ArrayList<Int>(256)
        for (pad in intArrayOf(3, 6)) {
            val l = (box.left - pad).coerceIn(0, w - 1)
            val r = (box.right + pad).coerceIn(0, w - 1)
            val t = (box.top - pad).coerceIn(0, h - 1)
            val b = (box.bottom + pad).coerceIn(0, h - 1)
            val stepX = max(1, (r - l) / 40)
            val stepY = max(1, (b - t) / 12)
            var x = l
            while (x <= r) { add(px[t * w + x], rs, gs, bs); add(px[b * w + x], rs, gs, bs); x += stepX }
            var y = t
            while (y <= b) { add(px[y * w + l], rs, gs, bs); add(px[y * w + r], rs, gs, bs); y += stepY }
        }
        if (rs.isEmpty()) return 0xFFFFFFFF.toInt()
        return argb(median(rs), median(gs), median(bs))
    }

    /**
     * Colour of the original letters: inside the box, the pixels that differ most from the
     * background are the glyphs. Returns null when nothing stands out (very faint text).
     */
    fun foreground(px: IntArray, w: Int, h: Int, box: Box, bg: Int): Int? {
        val l = box.left.coerceIn(0, w - 1); val r = box.right.coerceIn(0, w - 1)
        val t = box.top.coerceIn(0, h - 1); val b = box.bottom.coerceIn(0, h - 1)
        if (r <= l || b <= t) return null
        val stepX = max(1, (r - l) / 90)
        val stepY = max(1, (b - t) / 24)
        val samples = ArrayList<Pair<Float, Int>>()
        var y = t
        while (y <= b) {
            var x = l
            while (x <= r) { val c = px[y * w + x]; samples.add(distance(c, bg) to c); x += stepX }
            y += stepY
        }
        if (samples.isEmpty()) return null
        samples.sortByDescending { it.first }
        val top = samples.take(max(1, samples.size / 10))
        if (top.first().first < 60f) return null
        var r0 = 0; var g0 = 0; var b0 = 0
        for ((_, c) in top) { r0 += red(c); g0 += green(c); b0 += blue(c) }
        return argb(r0 / top.size, g0 / top.size, b0 / top.size)
    }

    /**
     * Share of the block covered by letter strokes, relative to its line height. Bold text
     * covers clearly more of its box than regular text at the same size.
     */
    fun inkRatio(px: IntArray, w: Int, h: Int, box: Box, bg: Int, fg: Int): Float {
        val l = box.left.coerceIn(0, w - 1); val r = box.right.coerceIn(0, w - 1)
        val t = box.top.coerceIn(0, h - 1); val b = box.bottom.coerceIn(0, h - 1)
        if (r <= l || b <= t) return 0f
        val span = distance(fg, bg)
        if (span < 40f) return 0f
        var ink = 0; var n = 0
        for (y in t..b) {
            var x = l
            while (x <= r) { if (distance(px[y * w + x], bg) > span * 0.5f) ink++; n++; x++ }
        }
        return if (n == 0) 0f else ink.toFloat() / n
    }

    /** Keeps the original letter colour when it reads well on [bg], else black or white. */
    fun readableText(bg: Int, fg: Int?): Int {
        if (fg != null && contrast(fg, bg) >= 3.0) return fg
        return if (contrast(0xFF111111.toInt(), bg) >= contrast(0xFFFFFFFF.toInt(), bg)) 0xFF111111.toInt() else 0xFFFFFFFF.toInt()
    }

    /** Background, readable text colour and weight for drawing a translation over [box]. */
    class Style(val background: Int, val text: Int, val bold: Boolean)

    fun style(px: IntArray, w: Int, h: Int, box: Box): Style {
        val bg = background(px, w, h, box)
        val raw = foreground(px, w, h, box, bg)
        val bold = raw != null && inkRatio(px, w, h, box, bg, raw) > BOLD_INK
        return Style(bg, readableText(bg, raw), bold)
    }

    /** Regular body text measures about 0.12 and bold about 0.22–0.28 on test renders. */
    private const val BOLD_INK = 0.18f

    /** True when the middle of the screen is (almost) pure black, as Android draws protected windows. */
    fun looksBlank(px: IntArray, w: Int, h: Int): Boolean {
        if (w <= 0 || h <= 0) return true
        var black = 0; var n = 0
        val y0 = (h * 0.12f).toInt(); val y1 = (h * 0.88f).toInt()
        val sx = max(1, w / 48); val sy = max(1, (y1 - y0) / 96)
        var y = y0
        while (y < y1) {
            var x = 0
            while (x < w) { val c = px[y * w + x]; if (red(c) < 10 && green(c) < 10 && blue(c) < 10) black++; n++; x += sx }
            y += sy
        }
        return n > 0 && black >= n * 0.985f
    }

    fun luminance(c: Int): Double {
        fun ch(v: Int): Double { val s = v / 255.0; return if (s <= 0.03928) s / 12.92 else ((s + 0.055) / 1.055).pow(2.4) }
        return 0.2126 * ch(red(c)) + 0.7152 * ch(green(c)) + 0.0722 * ch(blue(c))
    }

    fun contrast(a: Int, b: Int): Double {
        val la = luminance(a); val lb = luminance(b)
        return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
    }

    private fun distance(a: Int, b: Int): Float {
        val dr = (red(a) - red(b)).toFloat(); val dg = (green(a) - green(b)).toFloat(); val db = (blue(a) - blue(b)).toFloat()
        return sqrt(dr * dr + dg * dg + db * db)
    }

    private fun add(c: Int, rs: MutableList<Int>, gs: MutableList<Int>, bs: MutableList<Int>) { rs.add(red(c)); gs.add(green(c)); bs.add(blue(c)) }
    private fun median(v: MutableList<Int>): Int { v.sort(); return v[v.size / 2] }
    private fun red(c: Int) = (c shr 16) and 0xFF
    private fun green(c: Int) = (c shr 8) and 0xFF
    private fun blue(c: Int) = c and 0xFF
    fun argb(r: Int, g: Int, b: Int): Int = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
}
