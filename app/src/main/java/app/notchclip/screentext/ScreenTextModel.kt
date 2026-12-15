package app.notchclip.screentext

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/** An axis-aligned box in screenshot pixels. Plain Kotlin so selection logic is unit-testable. */
data class Box(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width get() = right - left
    val height get() = bottom - top
    val centerX get() = (left + right) / 2f
    val centerY get() = (top + bottom) / 2f

    fun contains(x: Float, y: Float, slop: Float = 0f) =
        x >= left - slop && x <= right + slop && y >= top - slop && y <= bottom + slop

    /** Distance from a point to the nearest edge of the box (0 inside). */
    fun distanceTo(x: Float, y: Float): Float {
        val dx = max(max(left - x, 0f), x - right)
        val dy = max(max(top - y, 0f), y - bottom)
        return hypot(dx, dy)
    }

    fun union(o: Box) = Box(min(left, o.left), min(top, o.top), max(right, o.right), max(bottom, o.bottom))

    companion object {
        fun union(boxes: List<Box>): Box = boxes.reduce { a, b -> a.union(b) }
    }
}

/** One recognised word. [index] is its position in reading order across the whole screen. */
class OcrWord(val text: String, val box: Box, val index: Int, val lineIndex: Int, val blockId: Int)

class OcrLine(val words: List<OcrWord>, val box: Box, val index: Int) {
    val text: String get() = words.joinToString(" ") { it.text }
}

class OcrBlock(val id: Int, val lines: List<OcrLine>, val box: Box) {
    /** Wrapped lines of one paragraph read as one sentence, so pasted text flows. */
    val text: String get() = joinLines(lines.map { it.text })
    val wordRange: IntRange get() = lines.first().words.first().index..lines.last().words.last().index

    /** Typical line height, used to size translated text like the original. */
    val lineHeight: Int get() = lines.map { it.box.height }.sorted()[lines.size / 2]

    /** True when the lines look centred rather than left-aligned (titles, buttons, captions). */
    val looksCentered: Boolean
        get() {
            if (lines.size < 2) return false
            val lefts = lines.map { it.box.left }
            val centers = lines.map { it.box.centerX }
            val leftSpread = lefts.max() - lefts.min()
            val centerSpread = centers.max() - centers.min()
            return centerSpread < lineHeight * 0.6f && leftSpread > lineHeight * 1.2f
        }
}

/** Joins wrapped lines with spaces, mending words a line break split with a hyphen. */
internal fun joinLines(lines: List<String>): String {
    val sb = StringBuilder()
    for (l in lines) {
        val t = l.trim()
        if (t.isEmpty()) continue
        if (sb.isEmpty()) { sb.append(t); continue }
        val prev = sb.last()
        if (prev == '-' && sb.length >= 2 && sb[sb.length - 2].isLetter() && t.first().isLowerCase()) {
            sb.setLength(sb.length - 1)
            sb.append(t)
        } else {
            sb.append(' ').append(t)
        }
    }
    return sb.toString()
}

/** Everything OCR found on one screenshot, in reading order. */
class ScreenText(val blocks: List<OcrBlock>, val width: Int, val height: Int) {
    val words: List<OcrWord> = blocks.flatMap { b -> b.lines.flatMap { it.words } }
    private val lines: List<OcrLine> = blocks.flatMap { it.lines }
    val isEmpty: Boolean get() = words.isEmpty()

    fun allText(): String = blocks.joinToString("\n") { it.text }

    fun blockAt(x: Float, y: Float, slop: Float): OcrBlock? =
        blocks.filter { it.box.contains(x, y, slop) }.minByOrNull { it.box.width.toLong() * it.box.height }

    /** The word under a point, allowing [slop] pixels around each word. */
    fun wordAt(x: Float, y: Float, slop: Float): OcrWord? =
        words.filter { it.box.contains(x, y, slop) }.minByOrNull { it.box.distanceTo(x, y) + abs(it.box.centerY - y) * 0.01f }

    /**
     * The word a dragging finger most likely means. Prefers the line the finger is on, so a
     * finger between two words or past the end of a line still selects along that line.
     */
    fun nearestWord(x: Float, y: Float, maxDistance: Float): OcrWord? {
        wordAt(x, y, 0f)?.let { return it }
        // On a line's height, that line wins however far left or right the finger is, so dragging
        // past the end of a short line keeps selecting it.
        val line = lines.filter { y >= it.box.top && y <= it.box.bottom }.minByOrNull { it.box.distanceTo(x, y) }
        if (line != null) return line.words.minByOrNull { it.box.distanceTo(x, y) }
        return words.minByOrNull { it.box.distanceTo(x, y) }?.takeIf { it.box.distanceTo(x, y) <= maxDistance }
    }

    /**
     * Text for a range of word indices. Words on one line join with spaces, wrapped lines of a
     * paragraph join with spaces, and separate blocks go on separate lines.
     */
    fun textOf(range: IntRange): String {
        if (range.isEmpty() || words.isEmpty()) return ""
        val from = range.first.coerceIn(0, words.lastIndex)
        val to = range.last.coerceIn(0, words.lastIndex)
        val sb = StringBuilder()
        val blockLines = ArrayList<String>()
        var lineWords = ArrayList<String>()
        var curLine = -1
        var curBlock = -1
        fun flushLine() { if (lineWords.isNotEmpty()) blockLines.add(lineWords.joinToString(" ")); lineWords = ArrayList() }
        fun flushBlock() {
            flushLine()
            if (blockLines.isNotEmpty()) {
                if (sb.isNotEmpty()) sb.append('\n')
                sb.append(joinLines(blockLines))
            }
            blockLines.clear()
        }
        for (i in from..to) {
            val w = words[i]
            if (w.blockId != curBlock) { flushBlock(); curBlock = w.blockId; curLine = w.lineIndex }
            else if (w.lineIndex != curLine) { flushLine(); curLine = w.lineIndex }
            lineWords.add(w.text)
        }
        flushBlock()
        return sb.toString()
    }

    /** Selection highlight boxes: one per line, from the first to the last selected word on it. */
    fun selectionBoxes(range: IntRange): List<Box> {
        if (range.isEmpty() || words.isEmpty()) return emptyList()
        val sel = words.subList(range.first.coerceIn(0, words.lastIndex), range.last.coerceIn(0, words.lastIndex) + 1)
        return sel.groupBy { it.lineIndex }.values.map { ws ->
            val u = Box.union(ws.map { it.box })
            u
        }
    }

    companion object {
        /** Builds the model from plain nested lists: blocks → lines → (text, box) words. */
        fun build(raw: List<List<List<Pair<String, Box>>>>, width: Int, height: Int): ScreenText {
            var wordIndex = 0
            var lineIndex = 0
            val blocks = ArrayList<OcrBlock>()
            for (rawBlock in raw) {
                val blockId = blocks.size
                val lines = ArrayList<OcrLine>()
                for (rawLine in rawBlock) {
                    val ws = rawLine.filter { it.first.isNotBlank() }.map { (t, b) -> OcrWord(t, b, wordIndex++, lineIndex, blockId) }
                    if (ws.isEmpty()) continue
                    lines.add(OcrLine(ws, Box.union(ws.map { it.box }), lineIndex++))
                }
                if (lines.isEmpty()) continue
                blocks.add(OcrBlock(blockId, lines, Box.union(lines.map { it.box })))
            }
            return ScreenText(blocks, width, height)
        }
    }
}
