package app.notchclip.overlay

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RectF
import android.graphics.Typeface
import android.os.SystemClock
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import androidx.core.content.res.ResourcesCompat
import app.notchclip.R
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.sin

/**
 * The recording capsule that hangs from the camera cutout.
 *
 * Everything is drawn on a Canvas and animated with frame-synced springs
 * (postInvalidateOnAnimation), so motion is smooth on 60, 90 and 120 Hz displays and
 * nothing allocates per frame. When system animations are off (accessibility
 * "Remove animations"), values snap and only short fades remain.
 */
class CapsuleView(context: Context) : View(context) {

    enum class Mode { HIDDEN, RECORDING, PROCESSING, SUCCESS, MESSAGE, MENU }

    interface Listener {
        fun onTap(mode: Mode)
        fun onMenuCancel()
        fun onMenuStop()
        fun onLongPress(mode: Mode)
        fun onHidden()
        fun onRequiredWidthChanged(widthPx: Int)
    }

    var listener: Listener? = null

    private val d = resources.displayMetrics.density
    private fun dp(v: Float) = v * d

    // ---- Design tokens -------------------------------------------------------------
    private val capsuleColor = Color.parseColor("#0B0B0C")
    private val hairlineColor = Color.argb(30, 255, 255, 255)
    private val recordColor = Color.parseColor("#FF5233")
    private val heightNormal = dp(34f)
    private val heightMenu = dp(40f)
    private val barCount = 16
    private val barWidth = dp(2.6f)
    private val barGap = dp(2.2f)
    private val barsWidth = barCount * barWidth + (barCount - 1) * barGap
    private val barMin = dp(3f)
    private val barMax = dp(17f)
    private val dotRadius = dp(4.2f)
    private val padH = dp(14f)
    private val gap = dp(10f)

    private val medium: Typeface = ResourcesCompat.getFont(context, R.font.geist_medium) ?: Typeface.DEFAULT_BOLD
    private val mono: Typeface = ResourcesCompat.getFont(context, R.font.geist_mono_medium) ?: Typeface.MONOSPACE

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = capsuleColor }
    private val hairline = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = max(1f, dp(0.75f)); color = hairlineColor }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = recordColor }
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = dp(13.5f); typeface = medium }
    private val timerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = dp(13f); typeface = mono; letterSpacing = 0.02f }
    private val checkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = dp(2.1f); strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; color = Color.WHITE
    }
    private val dividerPaint = Paint().apply { color = Color.argb(46, 255, 255, 255) }

    // ---- Animated state --------------------------------------------------------------
    private val width = Spring(0f, stiffness = 420f, dampingRatio = 0.74f)
    private val height = Spring(0f, stiffness = 520f, dampingRatio = 0.8f)
    private val drop = Spring(0f, stiffness = 380f, dampingRatio = 0.7f)
    private val barsX = Spring(0f, stiffness = 420f, dampingRatio = 0.85f)
    private var alphaAll = 0f
    private var dotA = 0f
    private var barsA = 0f
    private var timerA = 0f
    private var labelA = 0f
    private var checkA = 0f
    private var checkProgress = 0f
    private var msgA = 0f
    private var menuA = 0f
    private val barHeights = FloatArray(barCount) { barMin }
    private val levels = FloatArray(barCount)
    private var levelHead = 0
    private var lastPushMs = 0L
    private var ripplePhase = 0f
    private var lastFrameNs = 0L

    var mode = Mode.HIDDEN
        private set
    private var message = ""
    private var successText = "Copied"
    private var recordStartMs = 0L
    var showTimer = true
    private var centerX = 0f
    private val rect = RectF()
    private val checkPath = Path()
    private val checkMeasure = PathMeasure()
    private val checkSeg = Path()

    private val reducedMotion: Boolean get() = !ValueAnimator.areAnimatorsEnabled()

    init {
        isClickable = true
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
    }

    /** Horizontal capsule centre inside this view (the window may be clamped at screen edges). */
    fun setCenterX(px: Float) { centerX = px; invalidate() }

    // ---- Public state API -------------------------------------------------------------

    fun showRecording(startedAtElapsed: Long) {
        recordStartMs = startedAtElapsed
        if (mode == Mode.HIDDEN) enter()
        setMode(Mode.RECORDING)
        contentDescription = "Recording. Tap to stop and copy. Long press for more options."
    }

    fun showProcessing() {
        setMode(Mode.PROCESSING)
        contentDescription = "Recording stopped. Transcribing."
    }

    fun showSuccess(text: String = "Copied") {
        successText = text
        checkProgress = 0f
        if (mode == Mode.HIDDEN) enter()
        setMode(Mode.SUCCESS)
        contentDescription = if (text == "Copied") "Copied to clipboard" else text
    }

    fun showMessage(text: String) {
        message = text
        if (mode == Mode.HIDDEN) enter()
        setMode(Mode.MESSAGE)
        contentDescription = text
    }

    fun showMenu() {
        if (mode != Mode.RECORDING) return
        setMode(Mode.MENU)
        contentDescription = "Options. Cancel recording, or stop and copy."
    }

    fun closeMenu() {
        if (mode == Mode.MENU) setMode(Mode.RECORDING)
    }

    fun hide() {
        if (mode == Mode.HIDDEN) return
        mode = Mode.HIDDEN
        width.target = heightNormal * 0.36f
        height.target = heightNormal * 0.36f
        drop.target = -heightNormal * 0.9f
        if (reducedMotion) { width.snap(width.target); height.snap(height.target); drop.snap(drop.target) }
        kick()
    }

    /** Feeds a new microphone level (0..1), about 10 times per second. */
    fun pushLevel(level: Float) {
        if (mode != Mode.RECORDING && mode != Mode.MENU) return
        val now = SystemClock.uptimeMillis()
        if (now - lastPushMs < 60) {
            // Keep the louder of two close samples so peaks are not lost.
            val i = (levelHead - 1 + barCount) % barCount
            levels[i] = max(levels[i], level)
            return
        }
        lastPushMs = now
        levels[levelHead] = level
        levelHead = (levelHead + 1) % barCount
    }

    val requiredWidthPx: Int
        get() = (max(targetWidth(), width.value) + dp(8f)).toInt()

    // ---- Internals ----------------------------------------------------------------------

    private fun enter() {
        val small = heightNormal * 0.36f
        width.snap(small)
        height.snap(small)
        drop.snap(-heightNormal * 0.8f)
        alphaAll = if (reducedMotion) 1f else 0f
        levels.fill(0f)
        barHeights.fill(barMin)
        lastFrameNs = 0L
    }

    private fun setMode(m: Mode) {
        val previousWidth = targetWidth()
        mode = m
        val h = if (m == Mode.MENU) heightMenu else heightNormal
        width.target = targetWidth()
        height.target = h
        drop.target = 0f
        barsX.target = barsTargetX()
        if (reducedMotion) {
            width.snap(width.target); height.snap(height.target); drop.snap(0f); barsX.snap(barsX.target)
        }
        if (targetWidth() > previousWidth || width.value < targetWidth()) listener?.onRequiredWidthChanged(requiredWidthPx)
        kick()
    }

    private var timerSecond = -1L
    private var timerCache = "0:00"
    private fun timerText(): String {
        val s = ((SystemClock.elapsedRealtime() - recordStartMs) / 1000).coerceAtLeast(0)
        if (s != timerSecond) {
            timerSecond = s
            timerCache = "${s / 60}:${(s % 60).toString().padStart(2, '0')}"
        }
        return timerCache
    }

    private fun timerWidth() = timerPaint.measureText("00:00")

    private fun targetWidth(): Float = when (mode) {
        Mode.HIDDEN -> heightNormal * 0.36f
        Mode.RECORDING -> padH + dotRadius * 2 + gap + barsWidth + (if (showTimer) gap + timerWidth() else 0f) + padH
        Mode.PROCESSING -> padH + barsWidth + gap + textPaint.measureText("Transcribing") + padH + dp(2f)
        Mode.SUCCESS -> padH + dp(15f) + dp(8f) + textPaint.measureText(successText) + padH + dp(2f)
        Mode.MESSAGE -> dp(18f) + textPaint.measureText(message) + dp(18f)
        Mode.MENU -> dp(22f) + textPaint.measureText("Cancel") + dp(44f) + textPaint.measureText("Stop & copy") + dp(22f)
    }

    /** Left edge of the waveform relative to capsule centre, per mode. */
    private fun barsTargetX(): Float = when (mode) {
        Mode.RECORDING, Mode.MENU -> {
            val w = targetWidth()
            -w / 2 + padH + dotRadius * 2 + gap
        }
        Mode.PROCESSING -> -targetWidth() / 2 + padH
        else -> barsX.target
    }

    private fun kick() {
        postInvalidateOnAnimation()
    }

    override fun onDraw(canvas: Canvas) {
        val now = System.nanoTime()
        val dt = if (lastFrameNs == 0L) 1f / 60f else ((now - lastFrameNs) / 1e9f).coerceIn(0.001f, 0.05f)
        lastFrameNs = now
        var animating = false

        animating = width.step(dt) or animating
        animating = height.step(dt) or animating
        animating = drop.step(dt) or animating
        animating = barsX.step(dt) or animating

        val visibleTarget = if (mode == Mode.HIDDEN) 0f else 1f
        alphaAll = approach(alphaAll, visibleTarget, if (mode == Mode.HIDDEN) 14f else 18f, dt)
        val rate = 16f
        dotA = approach(dotA, if (mode == Mode.RECORDING) 1f else 0f, rate, dt)
        barsA = approach(barsA, if (mode == Mode.RECORDING || mode == Mode.PROCESSING) 1f else 0f, rate, dt)
        timerA = approach(timerA, if (mode == Mode.RECORDING && showTimer) 1f else 0f, rate, dt)
        labelA = approach(labelA, if (mode == Mode.PROCESSING) 1f else 0f, 12f, dt)
        checkA = approach(checkA, if (mode == Mode.SUCCESS) 1f else 0f, rate, dt)
        msgA = approach(msgA, if (mode == Mode.MESSAGE) 1f else 0f, rate, dt)
        menuA = approach(menuA, if (mode == Mode.MENU) 1f else 0f, 20f, dt)
        if (mode == Mode.SUCCESS) {
            checkProgress = if (reducedMotion) 1f else approach(checkProgress, 1f, 9f, dt)
        }
        animating = animating || alphaAll != visibleTarget || dotA % 1f != 0f || barsA % 1f != 0f ||
            labelA % 1f != 0f || checkA % 1f != 0f || msgA % 1f != 0f || menuA % 1f != 0f ||
            (mode == Mode.SUCCESS && checkProgress < 1f)

        if (mode == Mode.HIDDEN && alphaAll <= 0.01f && !animating) {
            listener?.onHidden()
            return
        }

        val w = width.value
        val h = height.value
        val cx = if (centerX > 0f) centerX else getWidth() / 2f
        val top = (getHeight() - heightMenu) / 2f + (heightMenu - h) / 2f + drop.value
        rect.set(cx - w / 2, top, cx + w / 2, top + h)
        val radius = h / 2

        // An offscreen layer only while fading in or out; fully opaque frames draw directly.
        val save = if (alphaAll < 0.995f) canvas.saveLayerAlpha(0f, 0f, getWidth().toFloat(), getHeight().toFloat(), (alphaAll * 255).toInt())
        else canvas.save()
        canvas.drawRoundRect(rect, radius, radius, fill)
        canvas.drawRoundRect(rect, radius, radius, hairline)
        canvas.clipRect(rect)
        val cy = rect.centerY()

        // Recording dot: slow breathing, never flashing.
        if (dotA > 0.01f) {
            val t = SystemClock.uptimeMillis() / 1000f
            val breathe = if (reducedMotion) 1f else 0.82f + 0.18f * (0.5f + 0.5f * sin(t * 2f * PI.toFloat() / 1.8f))
            dotPaint.alpha = (255 * dotA * breathe).toInt()
            val dx = rect.left + padH + dotRadius
            canvas.drawCircle(dx, cy, dotRadius * (0.9f + 0.1f * breathe), dotPaint)
            animating = true
        }

        // Waveform: real microphone level history while recording; a soft travelling ripple while transcribing.
        if (barsA > 0.01f) {
            ripplePhase += dt * 7f
            val processing = mode == Mode.PROCESSING
            for (i in 0 until barCount) {
                val target = if (processing) {
                    barMin + dp(4.5f) * (0.5f + 0.5f * sin(ripplePhase - i * 0.55f))
                } else {
                    val lv = levels[(levelHead + i) % barCount]
                    barMin + (barMax - barMin) * shape(lv)
                }
                barHeights[i] = approach(barHeights[i], target, if (processing) 10f else 22f, dt)
            }
            barPaint.alpha = (255 * barsA * (if (processing) 0.72f else 0.92f)).toInt()
            val left = cx + barsX.value
            for (i in 0 until barCount) {
                val x = left + i * (barWidth + barGap)
                val bh = barHeights[i]
                canvas.drawRoundRect(x, cy - bh / 2, x + barWidth, cy + bh / 2, barWidth / 2, barWidth / 2, barPaint)
            }
            animating = true
        }

        if (timerA > 0.01f) {
            timerPaint.alpha = (255 * timerA * 0.86f).toInt()
            val tx = rect.right - padH - timerWidth()
            canvas.drawText(timerText(), tx + (timerWidth() - timerPaint.measureText(timerText())), baseline(cy, timerPaint), timerPaint)
            animating = true
        }

        if (labelA > 0.01f) {
            textPaint.alpha = (255 * labelA * 0.78f).toInt()
            val lx = cx + barsX.value + barsWidth + gap
            canvas.drawText("Transcribing", lx, baseline(cy, textPaint), textPaint)
        }

        if (checkA > 0.01f) {
            val size = dp(15f)
            val total = size + dp(8f) + textPaint.measureText(successText)
            val x0 = cx - total / 2
            checkPath.reset()
            checkPath.moveTo(x0 + size * 0.12f, cy + size * 0.02f)
            checkPath.lineTo(x0 + size * 0.42f, cy + size * 0.3f)
            checkPath.lineTo(x0 + size * 0.92f, cy - size * 0.3f)
            checkMeasure.setPath(checkPath, false)
            checkSeg.reset()
            checkMeasure.getSegment(0f, checkMeasure.length * checkProgress, checkSeg, true)
            checkPaint.alpha = (255 * checkA).toInt()
            canvas.drawPath(checkSeg, checkPaint)
            textPaint.alpha = (255 * checkA).toInt()
            canvas.drawText(successText, x0 + size + dp(8f), baseline(cy, textPaint), textPaint)
        }

        if (msgA > 0.01f) {
            textPaint.alpha = (255 * msgA).toInt()
            val tw = textPaint.measureText(message)
            canvas.drawText(message, cx - tw / 2, baseline(cy, textPaint), textPaint)
        }

        if (menuA > 0.01f) {
            textPaint.alpha = (255 * menuA).toInt()
            val leftLabel = "Cancel"
            val rightLabel = "Stop & copy"
            val lw = textPaint.measureText(leftLabel)
            val divX = rect.left + dp(22f) + lw + dp(22f)
            canvas.drawText(leftLabel, rect.left + dp(22f), baseline(cy, textPaint), textPaint)
            dividerPaint.alpha = (46 * menuA).toInt()
            canvas.drawRect(divX - 0.5f, cy - dp(10f), divX + 0.5f, cy + dp(10f), dividerPaint)
            canvas.drawText(rightLabel, divX + dp(22f), baseline(cy, textPaint), textPaint)
        }

        canvas.restoreToCount(save)
        if (animating || mode == Mode.RECORDING || mode == Mode.PROCESSING) postInvalidateOnAnimation()
    }

    /** Perceptual shaping so quiet speech still moves the bars and loud speech does not saturate. */
    private fun shape(level: Float): Float {
        val l = level.coerceIn(0f, 1f)
        return (l * l * (3 - 2 * l)).coerceIn(0f, 1f)
    }

    private fun baseline(cy: Float, p: Paint): Float = cy - (p.descent() + p.ascent()) / 2

    // ---- Touch ------------------------------------------------------------------------

    private val gestures = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onDown(e: MotionEvent) = true
        override fun onSingleTapUp(e: MotionEvent): Boolean {
            if (mode == Mode.MENU) {
                val divX = rect.left + dp(44f) + textPaint.measureText("Cancel")
                if (e.x < divX) listener?.onMenuCancel() else listener?.onMenuStop()
                return true
            }
            listener?.onTap(mode)
            return true
        }
        override fun onLongPress(e: MotionEvent) {
            listener?.onLongPress(mode)
        }
    })

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_OUTSIDE) {
            closeMenu(); return false
        }
        if (mode == Mode.HIDDEN) return false
        return gestures.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        super.performClick()
        listener?.onTap(mode)
        return true
    }
}
