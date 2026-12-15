package app.notchclip.screentext

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import android.text.StaticLayout
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.DecelerateInterpolator
import kotlin.math.abs
import kotlin.math.sin

enum class ScreenMode { COPY, TRANSLATE }

/** A translated block ready to draw, in screenshot pixels. */
class RenderedBlock(
    val blockId: Int,
    val mask: RectF,
    val background: Int,
    val textColor: Int,
    val layout: StaticLayout,
    val x: Float,
    val y: Float,
    val text: String,
)

/**
 * Draws the frozen screenshot and everything on top of it: the dim layer with text lines cut
 * out (copy mode), the selection, and translated text painted over the original (translate
 * mode). All drawing happens in screenshot pixels through one matrix, so the frozen frame lines
 * up exactly with the live screen underneath.
 */
@SuppressLint("ViewConstructor")
@androidx.annotation.RequiresApi(30)
class ScreenCanvasView(context: Context, private val frame: Bitmap) : View(context) {

    interface Listener {
        fun onBlockTapped(block: OcrBlock)
        fun onSelection(range: IntRange, finished: Boolean)
        fun onTranslatedTapped(block: OcrBlock)
        fun onEmptyTap()
    }

    var listener: Listener? = null

    private val d = resources.displayMetrics.density
    private val toScreen = Matrix()
    private val toFrame = Matrix()
    private val pt = FloatArray(2)

    var mode: ScreenMode = ScreenMode.COPY
        set(v) { if (field != v) { field = v; invalidate() } }

    var text: ScreenText? = null
        private set
    var selection: IntRange? = null
        set(v) { field = v; invalidate() }
    private val rendered = HashMap<Int, RenderedBlock>()
    var pending: Set<Int> = emptySet()
        set(v) { field = v; invalidate() }

    private var linePath = Path()
    private val lineRects = ArrayList<RectF>()

    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val scrimColor = Color.argb(150, 8, 8, 10)
    private val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1f * d; color = Color.argb(70, 255, 255, 255) }
    private val selectPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(110, 255, 106, 74) }
    private val selectEdge = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.4f * d; color = Color.argb(230, 255, 106, 74) }
    private val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val pendingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.5f * d }
    private val flashPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val scanPaint = Paint()
    private val tmp = RectF()

    private var enter = 0f
    private var reveal = 0f
    private var flashId = -1
    private var flashAt = 0L
    private val startedAt = SystemClock.uptimeMillis()

    private var stopped = false
    private val animators = ArrayList<ValueAnimator>(2)

    init {
        isFocusable = false
        contentDescription = "Frozen screen. Tap text to copy it."
        animators += ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 200; interpolator = DecelerateInterpolator()
            addUpdateListener { enter = it.animatedValue as Float; invalidate() }
        }.also { it.start() }
    }

    /** Called just before the window goes away: no more animation frames or touches. */
    fun stop() {
        stopped = true
        animators.forEach { it.cancel() }
        animators.clear()
        flashId = -1
        pending = emptySet()
    }

    override fun onDetachedFromWindow() {
        stop()
        super.onDetachedFromWindow()
    }

    fun setText(t: ScreenText) {
        text = t
        lineRects.clear()
        val p = Path()
        val pad = 3f * d
        for (b in t.blocks) for (l in b.lines) {
            val r = RectF(l.box.left - pad, l.box.top - pad, l.box.right + pad, l.box.bottom + pad)
            lineRects.add(r)
            p.addRoundRect(r, 6 * d, 6 * d, Path.Direction.CW)
        }
        linePath = p
        if (stopped) return
        animators += ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 220; interpolator = DecelerateInterpolator()
            addUpdateListener { reveal = it.animatedValue as Float; invalidate() }
        }.also { it.start() }
    }

    fun putRendered(r: RenderedBlock) { rendered[r.blockId] = r; invalidate() }
    fun clearRendered() { rendered.clear(); invalidate() }
    fun rendered(id: Int): RenderedBlock? = rendered[id]

    fun flash(blockId: Int) { flashId = blockId; flashAt = SystemClock.uptimeMillis(); invalidate() }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        updateMatrix()
    }

    /** Screenshot pixel (0,0) is the top-left of the display; place it there whatever our window offset is. */
    fun updateMatrix() {
        val loc = IntArray(2)
        getLocationOnScreen(loc)
        val dm = context.getSystemService(android.view.WindowManager::class.java)?.maximumWindowMetrics?.bounds
        val sw = (dm?.width() ?: width).toFloat()
        val sh = (dm?.height() ?: height).toFloat()
        toScreen.reset()
        toScreen.setScale(sw / frame.width, sh / frame.height)
        toScreen.postTranslate(-loc[0].toFloat(), -loc[1].toFloat())
        toScreen.invert(toFrame)
    }

    override fun onDraw(canvas: Canvas) {
        // Never draw a frame that is closing or already freed: that is a hard crash.
        if (stopped || frame.isRecycled) return
        canvas.save()
        canvas.concat(toScreen)
        canvas.drawBitmap(frame, 0f, 0f, bitmapPaint)
        val t = text
        if (t == null) {
            drawScrim(canvas, 0.55f * enter, null)
            drawScan(canvas)
        } else if (mode == ScreenMode.COPY) {
            drawScrim(canvas, enter, linePath.takeIf { reveal > 0f })
            outlinePaint.alpha = (70 * reveal).toInt()
            for (r in lineRects) canvas.drawRoundRect(r, 6 * d, 6 * d, outlinePaint)
            selection?.let { sel ->
                for (b in t.selectionBoxes(sel)) {
                    tmp.set(b.left - 3 * d, b.top - 2 * d, b.right + 3 * d, b.bottom + 2 * d)
                    canvas.drawRoundRect(tmp, 5 * d, 5 * d, selectPaint)
                    canvas.drawRoundRect(tmp, 5 * d, 5 * d, selectEdge)
                }
            }
        } else {
            drawTranslated(canvas, t)
        }
        drawFlash(canvas, t)
        canvas.restore()
    }

    private fun drawScrim(canvas: Canvas, amount: Float, cutout: Path?) {
        if (amount <= 0f) return
        val a = (Color.alpha(scrimColor) * amount).toInt()
        val c = Color.argb(a, Color.red(scrimColor), Color.green(scrimColor), Color.blue(scrimColor))
        if (cutout == null) { canvas.drawColor(c); return }
        canvas.save()
        canvas.clipOutPath(cutout)
        canvas.drawColor(c)
        canvas.restore()
        // Lines fade from dimmed to clear as they appear.
        if (reveal < 1f) {
            canvas.save()
            canvas.clipPath(cutout)
            canvas.drawColor(Color.argb((a * (1f - reveal)).toInt(), Color.red(scrimColor), Color.green(scrimColor), Color.blue(scrimColor)))
            canvas.restore()
        }
    }

    /** A soft band sweeping down while OCR reads the screen. */
    private fun drawScan(canvas: Canvas) {
        val h = frame.height.toFloat()
        val period = 1400f
        val p = ((SystemClock.uptimeMillis() - startedAt) % period.toLong()) / period
        val y = -h * 0.15f + p * h * 1.3f
        val band = h * 0.12f
        scanPaint.shader = LinearGradient(0f, y - band, 0f, y + band,
            intArrayOf(Color.TRANSPARENT, Color.argb((46 * enter).toInt(), 255, 255, 255), Color.TRANSPARENT), null, Shader.TileMode.CLAMP)
        canvas.drawRect(0f, y - band, frame.width.toFloat(), y + band, scanPaint)
        postInvalidateOnAnimation()
    }

    private fun drawTranslated(canvas: Canvas, t: ScreenText) {
        val pulse = 0.5f + 0.5f * sin((SystemClock.uptimeMillis() - startedAt) / 220.0).toFloat()
        for (b in t.blocks) {
            val r = rendered[b.id]
            if (r != null) {
                maskPaint.color = r.background
                canvas.drawRoundRect(r.mask, 4 * d, 4 * d, maskPaint)
                canvas.save()
                canvas.translate(r.x, r.y)
                r.layout.paint.color = r.textColor
                r.layout.draw(canvas)
                canvas.restore()
            } else if (b.id in pending) {
                pendingPaint.color = Color.argb((90 + 120 * pulse).toInt(), 255, 106, 74)
                tmp.set(b.box.left - 4 * d, b.box.top - 3 * d, b.box.right + 4 * d, b.box.bottom + 3 * d)
                canvas.drawRoundRect(tmp, 6 * d, 6 * d, pendingPaint)
            }
        }
        if (pending.isNotEmpty()) postInvalidateOnAnimation()
    }

    private fun drawFlash(canvas: Canvas, t: ScreenText?) {
        if (flashId < 0 || t == null) return
        val age = SystemClock.uptimeMillis() - flashAt
        if (age > 420) { flashId = -1; return }
        val b = t.blocks.firstOrNull { it.id == flashId } ?: return
        val r = rendered[b.id]?.mask ?: RectF(b.box.left - 4 * d, b.box.top - 3 * d, b.box.right + 4 * d, b.box.bottom + 3 * d)
        flashPaint.color = Color.argb((90 * (1f - age / 420f)).toInt(), 255, 255, 255)
        canvas.drawRoundRect(r, 6 * d, 6 * d, flashPaint)
        postInvalidateOnAnimation()
    }

    // ---- Touch --------------------------------------------------------------------------

    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var anchor: OcrWord? = null
    private var dragging = false
    private var lastIndex = -1

    private fun toFramePoint(e: MotionEvent): FloatArray {
        pt[0] = e.x; pt[1] = e.y
        toFrame.mapPoints(pt)
        return pt
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (stopped) return false
        val t = text
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x; downY = e.y; dragging = false; lastIndex = -1
                val p = toFramePoint(e)
                anchor = if (t != null && mode == ScreenMode.COPY) t.wordAt(p[0], p[1], 6 * d) else null
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging && (abs(e.x - downX) > touchSlop || abs(e.y - downY) > touchSlop)) {
                    dragging = anchor != null
                    if (dragging) parent?.requestDisallowInterceptTouchEvent(true)
                }
                val a = anchor
                if (dragging && a != null && t != null) {
                    val p = toFramePoint(e)
                    val w = t.nearestWord(p[0], p[1], 48 * d) ?: return true
                    if (w.index != lastIndex) {
                        lastIndex = w.index
                        val range = minOf(a.index, w.index)..maxOf(a.index, w.index)
                        selection = range
                        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        listener?.onSelection(range, false)
                    }
                }
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (dragging) {
                    selection?.let { listener?.onSelection(it, true) }
                } else {
                    val p = toFramePoint(e)
                    val block = t?.blockAt(p[0], p[1], 8 * d)
                    when {
                        block == null -> listener?.onEmptyTap()
                        mode == ScreenMode.COPY -> listener?.onBlockTapped(block)
                        else -> listener?.onTranslatedTapped(block)
                    }
                }
                dragging = false; anchor = null
                return true
            }
            MotionEvent.ACTION_CANCEL -> { dragging = false; anchor = null; return true }
        }
        return super.onTouchEvent(e)
    }
}
