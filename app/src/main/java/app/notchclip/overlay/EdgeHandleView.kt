package app.notchclip.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import app.notchclip.core.EdgeSide
import kotlin.math.abs

/**
 * A slim handle on the screen edge. Tap to start or stop. Drag up or down to move it.
 * Long press hides it (it can be turned back on in Settings).
 * The touch area is small (22 x 64 dp) and the visible mark is 4 dp wide.
 */
class EdgeHandleView(context: Context) : View(context) {
    interface Listener {
        fun onTap()
        fun onDrag(dyPx: Float)
        fun onDragEnd()
        fun onLongPress()
    }

    var listener: Listener? = null
    var side: EdgeSide = EdgeSide.RIGHT
        set(value) { field = value; invalidate() }
    var recording = false
        set(value) { field = value; invalidate() }

    private val d = resources.displayMetrics.density
    private val idlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(150, 20, 20, 20) }
    private val outline = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = d; color = Color.argb(90, 255, 255, 255) }
    private val recPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#FF5233") }
    private val r = RectF()
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downY = 0f
    private var lastY = 0f
    private var dragging = false
    private var longPressed = false
    private val longPress = Runnable { longPressed = true; performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS); listener?.onLongPress() }

    init {
        contentDescription = "NotchClip record button"
        isClickable = true
    }

    override fun onDraw(canvas: Canvas) {
        val w = 4.5f * d
        val h = height - 18 * d
        val x = if (side == EdgeSide.RIGHT) width - w - 3 * d else 3 * d
        r.set(x, (height - h) / 2, x + w, (height + h) / 2)
        val p = if (recording) recPaint else idlePaint
        canvas.drawRoundRect(r, w / 2, w / 2, p)
        if (!recording) canvas.drawRoundRect(r, w / 2, w / 2, outline)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downY = e.rawY; lastY = e.rawY; dragging = false; longPressed = false
                postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong() + 200)
            }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging && abs(e.rawY - downY) > slop) {
                    dragging = true
                    removeCallbacks(longPress)
                }
                if (dragging) {
                    listener?.onDrag(e.rawY - lastY)
                    lastY = e.rawY
                }
            }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(longPress)
                if (dragging) listener?.onDragEnd()
                else if (!longPressed) performClick()
            }
            MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(longPress)
                if (dragging) listener?.onDragEnd()
            }
        }
        return true
    }

    override fun performClick(): Boolean {
        super.performClick()
        listener?.onTap()
        return true
    }
}

/**
 * Optional idle target under the camera: a faint short line. Double-tap it to start recording.
 * Off by default because, like any overlay, it takes the touches inside its small area.
 */
class NotchTriggerView(context: Context) : View(context) {
    var onDoubleTap: (() -> Unit)? = null
    private val d = resources.displayMetrics.density
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(120, 128, 128, 128) }
    private val r = RectF()
    private var lastTap = 0L

    init { contentDescription = "Double tap to record with NotchClip" }

    override fun onDraw(canvas: Canvas) {
        val w = 26 * d
        val h = 4 * d
        r.set((width - w) / 2, 5 * d, (width + w) / 2, 5 * d + h)
        canvas.drawRoundRect(r, h / 2, h / 2, p)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.actionMasked == MotionEvent.ACTION_UP) {
            val now = e.eventTime
            if (now - lastTap < ViewConfiguration.getDoubleTapTimeout()) {
                lastTap = 0
                onDoubleTap?.invoke()
            } else {
                lastTap = now
            }
        }
        return true
    }
}
