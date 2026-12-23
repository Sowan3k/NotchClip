package app.notchclip.ui.components

import android.graphics.Paint
import android.graphics.Typeface
import android.provider.Settings
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.sp
import androidx.core.content.res.ResourcesCompat
import app.notchclip.R
import app.notchclip.ui.theme.Nc
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sqrt

/** What the field behind the record button is doing. */
enum class AsciiMode { Idle, Recording, Working, Off }

/**
 * Where the record button and nearby text sit, so the field can centre its rings on the button
 * and keep text readable. Positions are read at draw time, so updating them never recomposes.
 */
class AsciiAnchors {
    internal var root: LayoutCoordinates? = null
    internal var knob: LayoutCoordinates? = null
    internal val quiet = HashMap<String, LayoutCoordinates>()

    internal fun knobCenter(): Offset? {
        val r = root ?: return null
        val k = knob ?: return null
        if (!r.isAttached || !k.isAttached) return null
        return r.localBoundingBoxOf(k).center
    }

    internal fun quietRects(): List<Rect> {
        val r = root ?: return emptyList()
        if (!r.isAttached) return emptyList()
        return quiet.values.filter { it.isAttached }.map { r.localBoundingBoxOf(it) }
    }
}

@Composable
fun rememberAsciiAnchors() = remember { AsciiAnchors() }

/** Marks the control the rings radiate from. */
fun Modifier.asciiKnob(a: AsciiAnchors): Modifier = onGloballyPositioned { a.knob = it }

/** Marks text the field fades out behind. */
fun Modifier.asciiQuiet(a: AsciiAnchors, key: String): Modifier = onGloballyPositioned { a.quiet[key] = it }

private const val RAMP = " .:-=+*#%"
private const val TAU = 6.2831855f
private const val RAD_TO_DEG = 57.29578f

private class FieldClock {
    var t = 0L        // ms since the field appeared
    var phase = 0f    // ring position, in ring spacings
    var sweep = 0f    // beam angle while transcribing, degrees
    var level = 0f    // smoothed mic level
}

/**
 * A field of monospace characters behind the record button.
 *
 * On appear the characters decode outward from the button. Idle: slow rings drift outward.
 * Recording: the rings speed up, warm to the accent colour and swell with your voice.
 * Transcribing: a beam sweeps around the button. Off: a still, dimmer field.
 * It draws about 25 to 30 frames a second, only while on screen, and stays still when Android's
 * "Remove animations" setting is on.
 */
@Composable
fun AsciiField(mode: AsciiMode, anchors: AsciiAnchors, level: () -> Float, modifier: Modifier = Modifier) {
    val c = Nc.colors
    val ctx = LocalContext.current
    val still = remember {
        runCatching { Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) }.getOrDefault(1f) == 0f
    }
    val paint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = runCatching { ResourcesCompat.getFont(ctx, R.font.geist_mono_medium) }.getOrNull() ?: Typeface.MONOSPACE
            textAlign = Paint.Align.CENTER
        }
    }
    val chars = remember { RAMP.toCharArray() }
    val rec by animateFloatAsState(if (mode == AsciiMode.Recording) 1f else 0f, tween(600), label = "rec")
    val work by animateFloatAsState(if (mode == AsciiMode.Working) 1f else 0f, tween(500), label = "work")
    val dim by animateFloatAsState(if (mode == AsciiMode.Off) 0.5f else 1f, tween(500), label = "dim")
    val clock = remember { FieldClock() }
    var tick by remember { mutableIntStateOf(0) }

    LaunchedEffect(mode, still) {
        if (still) { clock.t = 60_000L; tick++; return@LaunchedEffect }
        val startedAt = clock.t
        var last = -1L
        while (true) {
            val now = withFrameMillis { it }
            if (last < 0) { last = now; continue }
            val dt = now - last
            if (dt < if (mode == AsciiMode.Idle) 40 else 33) continue
            last = now
            clock.t += dt.coerceAtMost(100)
            val speed = 1f / 3400f + (1f / 1000f - 1f / 3400f) * rec
            clock.phase = (clock.phase + dt * speed) % 1000f
            clock.sweep = (clock.sweep + dt * 0.26f) % 360f
            clock.level += (level().coerceIn(0f, 1f) - clock.level) * 0.45f
            tick++
            // A disabled button needs no motion once the field has settled.
            if (mode == AsciiMode.Off && clock.t > 1600 && clock.t - startedAt > 700) break
        }
    }

    Canvas(modifier.onGloballyPositioned { anchors.root = it }) {
        @Suppress("UNUSED_EXPRESSION") tick
        val dp = density
        val cellW = 7.5f * dp
        val cellH = 11.5f * dp
        paint.textSize = 10.sp.toPx()
        val cols = max(1, (size.width / cellW).toInt())
        val rows = max(1, (size.height / cellH).toInt())
        val x0 = (size.width - (cols - 1) * cellW) / 2f
        val y0 = (size.height - (rows - 1) * cellH) / 2f
        val baseline = -(paint.ascent() + paint.descent()) / 2f
        val center = anchors.knobCenter() ?: Offset(size.width / 2f, size.height / 2f)
        val quiet = anchors.quietRects()
        val t = clock.t
        val phase = clock.phase
        val sweep = clock.sweep
        val lv = clock.level
        val recV = rec; val workV = work; val dimV = dim
        val maxA = (if (c.isDark) 0.5f else 0.42f) * (1f - 0.15f * recV)
        val outer = 260f + 40f * lv * recV
        val slot = t / 140
        val ink = c.ink.toArgb()
        val accent = c.accent.toArgb()
        val hDp = size.height / dp

        drawIntoCanvas { cv ->
            val nc = cv.nativeCanvas
            for (r in 0 until rows) {
                val y = y0 + r * cellH
                val yDp = y / dp
                val edge = smooth(0f, 24f, yDp) * smooth(0f, 40f, hDp - yDp)
                if (edge <= 0f) continue
                for (col in 0 until cols) {
                    val x = x0 + col * cellW
                    val dx = (x - center.x) / dp
                    val dy = (y - center.y) / dp
                    val d = sqrt(dx * dx + dy * dy)
                    var e = edge * smooth(56f, 76f, d) * (1f - smooth(outer * 0.42f, outer, d))
                    if (e < 0.03f) continue
                    for (q in quiet) e *= quietFade(q, x, y, dp)
                    if (e < 0.03f) continue
                    // Appear: each character decodes a moment after the ones nearer the button.
                    val reveal = 60f + d * 2.6f
                    if (t < reveal) continue
                    val h = hash(col, r, slot)
                    var v = if (t < reveal + 240f) {
                        0.3f + 0.65f * h
                    } else {
                        // Rings 40 dp apart drifting outward, sharpened so the gaps between them stay calm.
                        val w = 0.5f + 0.5f * cos(TAU * (d / 40f - phase))
                        val w2 = w * w
                        val amp = 0.66f + recV * (0.06f + 0.34f * lv)
                        var i = 0.07f + w2 * w2 * amp + (h - 0.5f) * 0.08f
                        if (workV > 0f) {
                            var diff = abs(atan2(dy, dx) * RAD_TO_DEG + 180f - sweep) % 360f
                            if (diff > 180f) diff = 360f - diff
                            val beam = max(0f, 1f - diff / 55f)
                            i += (0.08f + beam * beam * 0.95f + (h - 0.5f) * 0.1f - i) * workV
                        }
                        i
                    }
                    v = (v * (0.35f + 0.65f * e)).coerceIn(0f, 1f)
                    val idx = (v * (RAMP.length - 1) + 0.5f).toInt()
                    if (idx <= 0) continue
                    val alpha = maxA * dimV * e * (0.35f + 0.65f * v)
                    val warm = recV * (1f - smooth(60f, 170f, d)) * 0.9f
                    paint.color = mix(ink, accent, warm, alpha)
                    nc.drawText(chars, idx, 1, x, y + baseline, paint)
                }
            }
        }
    }
}

private fun smooth(e0: Float, e1: Float, x: Float): Float {
    val k = ((x - e0) / (e1 - e0)).coerceIn(0f, 1f)
    return k * k * (3f - 2f * k)
}

/** 0 inside a text box, rising to 1 about 16 dp away from it. */
private fun quietFade(r: Rect, x: Float, y: Float, dp: Float): Float {
    val ox = max(max(r.left - x, x - r.right), 0f) / dp
    val oy = max(max(r.top - y, y - r.bottom), 0f) / dp
    return smooth(2f, 16f, sqrt(ox * ox + oy * oy))
}

private fun hash(a: Int, b: Int, c: Long): Float {
    var h = a * 374761393 + b * 668265263 + c.toInt() * 1274126177
    h = (h xor (h ushr 13)) * 1274126177
    return ((h xor (h ushr 16)) and 0xFFFF) / 65535f
}

private fun mix(a: Int, b: Int, k: Float, alpha: Float): Int {
    fun ch(x: Int, s: Int) = (x shr s) and 0xFF
    val r = ch(a, 16) + ((ch(b, 16) - ch(a, 16)) * k).toInt()
    val g = ch(a, 8) + ((ch(b, 8) - ch(a, 8)) * k).toInt()
    val bl = ch(a, 0) + ((ch(b, 0) - ch(a, 0)) * k).toInt()
    val al = (alpha.coerceIn(0f, 1f) * 255).toInt()
    return (al shl 24) or (r shl 16) or (g shl 8) or bl
}
