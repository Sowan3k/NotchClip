package app.notchclip.ui.components

import android.graphics.Paint
import android.graphics.Typeface
import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.res.ResourcesCompat
import app.notchclip.R
import app.notchclip.ui.theme.Nc
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sin

/*
 * Shared ASCII art pieces, in the same style as the field behind the record button:
 * Geist Mono characters, quiet ink colours, a short decode when they appear, slow motion after,
 * and no motion at all when Android's "Remove animations" setting is on. Decorative only:
 * they carry no meaning, so screen readers skip them.
 */

private const val GLYPHS = ".:-=+*#%"

@Composable
private fun rememberMonoPaint(): Paint {
    val ctx = LocalContext.current
    return remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = runCatching { ResourcesCompat.getFont(ctx, R.font.geist_mono_medium) }.getOrNull() ?: Typeface.MONOSPACE
            textAlign = Paint.Align.CENTER
        }
    }
}

@Composable
private fun rememberStill(): Boolean {
    val ctx = LocalContext.current
    return remember {
        runCatching { Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) }.getOrDefault(1f) == 0f
    }
}

/** Milliseconds since first shown, ticking at [fps] while on screen (or a fixed late time when still). */
@Composable
private fun rememberClock(still: Boolean, fps: Int, runFor: Long = Long.MAX_VALUE): () -> Long {
    var t by remember { mutableLongStateOf(if (still) 60_000L else 0L) }
    LaunchedEffect(still) {
        if (still) return@LaunchedEffect
        var start = -1L
        var last = -1L
        val frame = 1000L / fps
        while (true) {
            val now = withFrameMillis { it }
            if (start < 0) { start = now; last = now }
            if (now - last < frame) continue
            last = now
            t = now - start
            if (t > runFor) break
        }
    }
    return { t }
}

private fun hash(a: Int, b: Int, c: Long): Float {
    var h = a * 374761393 + b * 668265263 + c.toInt() * 1274126177
    h = (h xor (h ushr 13)) * 1274126177
    return ((h xor (h ushr 16)) and 0xFFFF) / 65535f
}

private fun withAlpha(c: Color, a: Float): Int = c.copy(alpha = (c.alpha * a).coerceIn(0f, 1f)).toArgb()

/**
 * A fixed piece of ASCII art (lines of text, spaces are empty). It decodes from random characters
 * into the art when it appears, then a soft light passes across it now and then.
 *
 * @param art the picture, one string per line; lines may differ in length.
 * @param accent characters drawn in the accent colour (for example the record dot), or none.
 */
@Composable
fun AsciiArt(
    art: List<String>,
    modifier: Modifier = Modifier,
    fontSize: TextUnit = 11.sp,
    lineHeight: Dp = 13.dp,
    color: Color = Nc.colors.inkTertiary,
    accent: Set<Char> = emptySet(),
    shimmer: Boolean = true,
) {
    val paint = rememberMonoPaint()
    val still = rememberStill()
    val clock = rememberClock(still, fps = if (shimmer) 20 else 30, runFor = if (shimmer) Long.MAX_VALUE else 1_200L)
    val accentColor = Nc.colors.accent
    val rows = art.size
    val cols = art.maxOfOrNull { it.length } ?: 0
    val h = with(LocalDensity.current) { (lineHeight * rows).coerceAtLeast(1.dp) }
    Canvas(modifier.fillMaxWidth().height(h)) {
        val t = clock()
        paint.textSize = fontSize.toPx()
        val cellW = paint.measureText("M")
        val cellH = lineHeight.toPx()
        val x0 = (size.width - cols * cellW) / 2f + cellW / 2f
        val baseline = -(paint.ascent() + paint.descent()) / 2f
        // A light band crosses the art every 6 s, left to right.
        val sweep = ((t % 6_000L) / 6_000f) * (cols + 24) - 12
        drawIntoCanvas { cv ->
            val nc = cv.nativeCanvas
            val one = CharArray(1)
            for (r in 0 until rows) {
                val line = art[r]
                val y = cellH * (r + 0.5f) + baseline
                for (c in line.indices) {
                    val ch = line[c]
                    if (ch == ' ') continue
                    // Decode: each character settles a little after the one to its left.
                    val settle = 120L + c * 14L + r * 22L
                    val shown = if (t < settle) {
                        if (t < settle - 260) continue
                        GLYPHS[(hash(c, r, t / 60) * GLYPHS.length).toInt().coerceIn(0, GLYPHS.length - 1)]
                    } else ch
                    val glow = if (shimmer) max(0f, 1f - abs(c - sweep + r * 0.6f) / 6f) else 0f
                    val base = if (ch in accent) accentColor else color
                    paint.color = withAlpha(base, 0.75f + 0.25f * glow + (if (t < settle) -0.3f else 0f))
                    one[0] = shown
                    nc.drawText(one, 0, 1, x0 + c * cellW, y, paint)
                }
            }
        }
    }
}

/**
 * A band of characters drawing a slow sound wave that drifts across, the app's "voice" motif.
 * Denser glyphs sit on the crest; the edges fade out.
 */
@Composable
fun AsciiWave(
    modifier: Modifier = Modifier,
    height: Dp = 64.dp,
    color: Color = Nc.colors.inkTertiary,
    fontSize: TextUnit = 10.sp,
) {
    val paint = rememberMonoPaint()
    val still = rememberStill()
    val clock = rememberClock(still, fps = 20)
    Canvas(modifier.fillMaxWidth().height(height)) {
        val t = clock() / 1000f
        paint.textSize = fontSize.toPx()
        val cellW = 7.5.dp.toPx()
        val cellH = 11.dp.toPx()
        val cols = max(1, (size.width / cellW).toInt())
        val rows = max(1, (size.height / cellH).toInt())
        val x0 = (size.width - (cols - 1) * cellW) / 2f
        val y0 = (size.height - (rows - 1) * cellH) / 2f
        val baseline = -(paint.ascent() + paint.descent()) / 2f
        val mid = (rows - 1) / 2f
        drawIntoCanvas { cv ->
            val nc = cv.nativeCanvas
            val one = CharArray(1)
            for (c in 0 until cols) {
                val u = c / cols.toFloat()
                val edge = (1f - abs(u - 0.5f) * 2f).coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }
                // Two waves of speech-like loudness, moving at different speeds.
                val amp = (0.55f + 0.45f * sin(u * 9f - t * 1.3f)) * (0.6f + 0.4f * sin(u * 23f + t * 2.1f)) * edge
                val reach = amp * (mid + 0.5f)
                for (r in 0 until rows) {
                    val dist = abs(r - mid)
                    if (dist > reach + 0.5f) continue
                    // Loud columns are dense at the centre; quiet ones fade to dots or nothing.
                    val v = (amp * 1.15f * (1f - dist / (reach + 0.8f))).coerceIn(0f, 1f)
                    if (v < 0.1f) continue
                    val idx = (v * (GLYPHS.length - 1)).toInt().coerceIn(0, GLYPHS.length - 1)
                    paint.color = withAlpha(color, (0.25f + 0.75f * v) * edge)
                    one[0] = GLYPHS[idx]
                    nc.drawText(one, 0, 1, x0 + c * cellW, y0 + r * cellH + baseline, paint)
                }
            }
        }
    }
}
