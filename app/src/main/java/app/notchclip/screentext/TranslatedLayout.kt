package app.notchclip.screentext

import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import kotlin.math.max
import kotlin.math.min

/**
 * Lays out translated text inside the original block: same position, same width, and the
 * largest font size (never larger than the original) that fits the block's height.
 */
object TranslatedLayout {

    fun build(
        block: OcrBlock,
        translated: String,
        background: Int,
        textColor: Int,
        typeface: Typeface,
        frameWidth: Int,
        frameHeight: Int,
        density: Float,
    ): RenderedBlock {
        val box = block.box
        val width = max(box.width, (32 * density).toInt())
        val height = max(box.height, block.lineHeight)
        // Text size is about three quarters of an OCR line box (which includes ascenders and descenders).
        val start = (block.lineHeight * 0.78f).coerceIn(9f * density, 56f * density)
        val minSize = min(start, 8.5f * density)
        val align = if (block.looksCentered) Layout.Alignment.ALIGN_CENTER else Layout.Alignment.ALIGN_NORMAL
        val paint = TextPaint(TextPaint.ANTI_ALIAS_FLAG or TextPaint.SUBPIXEL_TEXT_FLAG).apply {
            this.typeface = typeface
            color = textColor
        }

        fun layoutAt(size: Float): StaticLayout {
            paint.textSize = size
            return StaticLayout.Builder.obtain(translated, 0, translated.length, TextPaint(paint), width)
                .setAlignment(align)
                .setIncludePad(false)
                .setLineSpacing(0f, 1f)
                .setBreakStrategy(Layout.BREAK_STRATEGY_HIGH_QUALITY)
                .setHyphenationFrequency(Layout.HYPHENATION_FREQUENCY_NORMAL)
                .build()
        }

        // Allow a little overflow: translations often run longer than the original.
        val allowed = height * 1.12f
        var best = layoutAt(minSize)
        if (best.height <= allowed) {
            var lo = minSize; var hi = start
            repeat(9) {
                val mid = (lo + hi) / 2
                val l = layoutAt(mid)
                if (l.height <= allowed) { best = l; lo = mid } else hi = mid
            }
            val top = layoutAt(start)
            if (top.height <= allowed) best = top
        }

        val pad = 3f * density
        val textTop = box.top + max(0f, (height - best.height) / 2f).let { if (block.lines.size > 1) 0f else it }
        val mask = RectF(
            (box.left - pad).coerceAtLeast(0f),
            (box.top - pad).coerceAtLeast(0f),
            (box.left + width + pad).coerceAtMost(frameWidth.toFloat()),
            max(box.bottom.toFloat(), textTop + best.height).plus(pad).coerceAtMost(frameHeight.toFloat()),
        )
        return RenderedBlock(block.id, mask, background, textColor, best, box.left.toFloat(), textTop, translated)
    }
}
