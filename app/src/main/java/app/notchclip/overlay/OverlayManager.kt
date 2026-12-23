package app.notchclip.overlay

import android.content.Context
import android.graphics.PixelFormat
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import app.notchclip.AppGraph
import app.notchclip.core.AppSettings
import app.notchclip.core.CapsuleAlign
import app.notchclip.core.CaptureState
import app.notchclip.core.EdgeSide
import app.notchclip.core.ErrorReason
import app.notchclip.core.TriggerSource
import app.notchclip.capture.Notifications

/**
 * Manages the small overlay windows. Every window is only as large as its visible control
 * (no full-screen touch layer), never focusable, and placed below the status bar so the
 * notification shade, status bar and system gestures keep working.
 */
class OverlayManager(
    private val context: Context,
    private val graph: AppGraph,
    private val actions: Actions,
) {
    interface Actions {
        fun onCapsuleTap()
        fun onCapsuleCancel()
        fun onCapsuleStop()
        fun onTrigger(source: TriggerSource)
        fun onEdgeMoved(yFraction: Float)
        fun onEdgeHidden()
    }

    private val d = context.resources.displayMetrics.density

    /**
     * Android 11+: overlay windows are added through a window context, the way Android asks a
     * service to add windows, so their size and insets are right. It is made once drawing over
     * other apps is allowed; if the window context ever fails, the plain context is used instead.
     */
    private var overlayCtx: Context? = null
    private val ui: Context get() = overlayCtx ?: if (canDraw()) overlayContext(context).also { overlayCtx = it } else context
    private val wm: WindowManager get() = ui.getSystemService(WindowManager::class.java)
    private var settings = AppSettings()

    private var capsule: CapsuleView? = null
    private var capsuleParams: WindowManager.LayoutParams? = null
    private var capsuleAttached = false
    private var lastState: CaptureState = CaptureState.Uninitialized
    /** The state the attached capsule is showing; null when it isn't on screen. */
    private var shown: CaptureState? = null

    private var edge: EdgeHandleView? = null
    private var edgeParams: WindowManager.LayoutParams? = null
    private var notch: NotchTriggerView? = null

    private val windowType = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY

    fun canDraw(): Boolean = Settings.canDrawOverlays(context)

    fun applySettings(s: AppSettings) {
        settings = s
        capsule?.showTimer = s.capsuleTimer
        edge?.side = s.edgeSide
        if (edge != null) positionEdge()
        if (!s.capsuleEnabled) removeCapsule()
    }

    fun hapticView(): View? = capsule?.takeIf { capsuleAttached } ?: edge

    // ---- Capsule ---------------------------------------------------------------------

    fun render(state: CaptureState, level: Float) {
        lastState = state
        edge?.recording = state is CaptureState.Recording
        if (!settings.capsuleEnabled) return
        if (!canDraw()) {
            if (state is CaptureState.Recording) CapsuleHealth.noPermission()
            return
        }
        val view = ensureCapsule() ?: return
        if (state is CaptureState.Recording) view.pushLevel(level)
        // Skip only when the capsule is on screen and already shows this state. If it couldn't
        // appear before (no permission yet, or Android refused the window), try again now.
        val prev = shown
        if (capsuleAttached && prev != null && prev::class == state::class && state !is CaptureState.Copied) return
        when (state) {
            is CaptureState.Starting -> Unit
            is CaptureState.Recording -> view.showRecording(state.startedAtMs)
            is CaptureState.Stopping, is CaptureState.Transcribing -> view.showProcessing()
            is CaptureState.Copied -> if (state.clipboardOk) view.showSuccess("Copied") else view.showMessage("Tap to copy")
            is CaptureState.NoSpeech -> view.showMessage("No speech detected")
            is CaptureState.Cancelled -> view.showMessage("Cancelled")
            is CaptureState.Error -> view.showMessage(shortError(state.reason, state.retryable))
            else -> view.hide()
        }
        if (view.mode != CapsuleView.Mode.HIDDEN) attachCapsule(view)
        shown = if (capsuleAttached) state else null
        updateCapsuleTouchability(state)
    }

    private fun shortError(r: ErrorReason, retryable: Boolean): String = when {
        retryable -> "Couldn't transcribe · Tap to retry"
        r == ErrorReason.MIC_BUSY || r == ErrorReason.MIC_UNAVAILABLE -> "Microphone is busy"
        r == ErrorReason.MODEL_MISSING -> "Open NotchClip to finish setup"
        r == ErrorReason.MIC_PERMISSION -> "Microphone permission needed"
        else -> Notifications.errorTitle(r)
    }

    private fun ensureCapsule(): CapsuleView? {
        capsule?.let { return it }
        val v = CapsuleView(ui)
        v.showTimer = settings.capsuleTimer
        v.listener = object : CapsuleView.Listener {
            override fun onTap(mode: CapsuleView.Mode) = actions.onCapsuleTap()
            override fun onMenuCancel() { v.closeMenu(); actions.onCapsuleCancel() }
            override fun onMenuStop() { v.closeMenu(); actions.onCapsuleStop() }
            override fun onLongPress(mode: CapsuleView.Mode) {
                if (mode == CapsuleView.Mode.RECORDING) {
                    v.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
                    v.showMenu()
                    resizeCapsule(v.requiredWidthPx)
                    v.postDelayed({ v.closeMenu() }, 4_000)
                }
            }
            override fun onHidden() = detachCapsule()
            override fun onRequiredWidthChanged(widthPx: Int) = resizeCapsule(widthPx)
        }
        capsule = v
        return v
    }

    private fun capsuleLayout(widthPx: Int): WindowManager.LayoutParams {
        val anchor = NotchGeometry.current(ui, settings.capsuleAlign == CapsuleAlign.CAMERA, (6 * d).toInt(), widthPx / 2)
        val heightPx = (44 * d).toInt()
        val x = (anchor.centerX - widthPx / 2).coerceIn(0, (anchor.screenWidth - widthPx).coerceAtLeast(0))
        capsule?.setCenterX((anchor.centerX - x).toFloat())
        return WindowManager.LayoutParams(
            widthPx, heightPx, windowType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            this.x = x
            y = anchor.topY - (2 * d).toInt()
            title = "NotchClip capsule"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
            // x and y are absolute screen positions; Android must not move the window for system bars.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) fitInsetsTypes = 0
        }
    }

    private fun attachCapsule(v: CapsuleView) {
        if (capsuleAttached) return
        val p = capsuleLayout(((v.requiredWidthPx + 15) / 16) * 16)
        try {
            try {
                wm.addView(v, p)
            } catch (e: Exception) {
                // A window context that misbehaves on some phones: retry once the classic way.
                if (overlayCtx == null || overlayCtx === context) throw e
                Log.w(TAG, "window context refused the capsule (${e.javaClass.simpleName}); using the service context")
                overlayCtx = context
                wm.addView(v, p)
            }
            capsuleParams = p
            capsuleAttached = true
            CapsuleHealth.ok()
        } catch (e: Exception) {
            Log.w(TAG, "overlay not shown: ${e.javaClass.simpleName}")
            CapsuleHealth.blocked(e)
        }
    }

    private fun resizeCapsule(widthPx: Int) {
        val v = capsule ?: return
        val p = capsuleParams ?: return
        if (!capsuleAttached) return
        val target = ((widthPx + 15) / 16) * 16
        if (target <= p.width) return // grow only while visible; shrinking happens on detach
        val np = capsuleLayout(target)
        p.width = np.width; p.x = np.x; p.y = np.y
        runCatching { wm.updateViewLayout(v, p) }
    }

    private fun updateCapsuleTouchability(state: CaptureState) {
        // Touchable while recording or when a tap does something; otherwise touches fall through.
        val interactive = state is CaptureState.Recording ||
            (state is CaptureState.Copied && !state.clipboardOk) ||
            (state is CaptureState.Error)
        val v = capsule ?: return
        val p = capsuleParams ?: return
        val flag = WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        val newFlags = if (interactive) p.flags and flag.inv() else p.flags or flag
        if (newFlags != p.flags && capsuleAttached) {
            p.flags = newFlags
            runCatching { wm.updateViewLayout(v, p) }
        }
    }

    private fun detachCapsule() {
        val v = capsule ?: return
        if (capsuleAttached) runCatching { wm.removeViewImmediate(v) }
        capsuleAttached = false
        capsuleParams = null
        shown = null
    }

    private fun removeCapsule() {
        detachCapsule()
        capsule = null
    }

    /**
     * Settings' "Test the capsule": shows it next to the camera for a few seconds, the same way a
     * recording does, without recording anything. It ignores touches. Returns what went wrong.
     */
    fun preview(): CapsuleHealth.Problem {
        if (!canDraw()) { CapsuleHealth.noPermission(); return CapsuleHealth.Problem.NO_PERMISSION }
        val v = ensureCapsule() ?: return CapsuleHealth.Problem.BLOCKED
        detachCapsule()
        v.showRecording(SystemClock.elapsedRealtime())
        attachCapsule(v)
        if (!capsuleAttached) return CapsuleHealth.problem.value
        updateCapsuleTouchability(CaptureState.Uninitialized)
        v.removeCallbacks(previewDone)
        v.removeCallbacks(previewHide)
        v.postDelayed(previewDone, 2_400)
        v.postDelayed(previewHide, 3_900)
        return CapsuleHealth.Problem.NONE
    }

    private val previewDone = Runnable { capsule?.showSuccess("Capsule works") }
    private val previewHide = Runnable { capsule?.hide() }

    // ---- Idle shortcuts --------------------------------------------------------------

    fun setIdleShortcuts(edge: Boolean, notch: Boolean) {
        if (edge && canDraw()) showEdge() else hideEdge()
        if (notch && canDraw()) showNotch() else hideNotch()
    }

    private fun showEdge() {
        if (edge != null) return
        val v = EdgeHandleView(ui)
        v.side = settings.edgeSide
        v.recording = lastState is CaptureState.Recording
        v.listener = object : EdgeHandleView.Listener {
            override fun onTap() = actions.onTrigger(TriggerSource.EDGE_BUTTON)
            override fun onDrag(dyPx: Float) {
                val p = edgeParams ?: return
                val screenH = context.resources.displayMetrics.heightPixels
                p.y = (p.y + dyPx.toInt()).coerceIn((80 * d).toInt(), screenH - (160 * d).toInt())
                runCatching { wm.updateViewLayout(v, p) }
            }
            override fun onDragEnd() {
                val p = edgeParams ?: return
                actions.onEdgeMoved(p.y.toFloat() / context.resources.displayMetrics.heightPixels)
            }
            override fun onLongPress() = actions.onEdgeHidden()
        }
        val p = WindowManager.LayoutParams(
            (22 * d).toInt(), (64 * d).toInt(), windowType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            title = "NotchClip edge button"
        }
        edge = v
        edgeParams = p
        positionEdge(attachIfNeeded = true)
    }

    private fun positionEdge(attachIfNeeded: Boolean = false) {
        val v = edge ?: return
        val p = edgeParams ?: return
        val dm = context.resources.displayMetrics
        p.x = if (settings.edgeSide == EdgeSide.RIGHT) dm.widthPixels - p.width else 0
        p.y = (settings.edgeY * dm.heightPixels).toInt().coerceIn((80 * d).toInt(), dm.heightPixels - (160 * d).toInt())
        if (attachIfNeeded && !v.isAttachedToWindow) runCatching { wm.addView(v, p) }
        else runCatching { wm.updateViewLayout(v, p) }
    }

    private fun hideEdge() {
        edge?.let { runCatching { wm.removeViewImmediate(it) } }
        edge = null
        edgeParams = null
    }

    private fun showNotch() {
        if (notch != null) return
        val v = NotchTriggerView(ui)
        v.onDoubleTap = { actions.onTrigger(TriggerSource.NOTCH_TRIGGER) }
        val anchor = NotchGeometry.current(ui, true, (2 * d).toInt(), (36 * d).toInt())
        val w = (72 * d).toInt()
        val p = WindowManager.LayoutParams(
            w, (24 * d).toInt(), windowType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = anchor.centerX - w / 2
            y = anchor.topY
            title = "NotchClip notch trigger"
        }
        runCatching { wm.addView(v, p) }.onSuccess { notch = v }
    }

    private fun hideNotch() {
        notch?.let { runCatching { wm.removeViewImmediate(it) } }
        notch = null
    }

    fun onConfigurationChanged() {
        capsule?.let { v ->
            val p = capsuleParams ?: return@let
            val np = capsuleLayout(p.width)
            p.x = np.x; p.y = np.y
            runCatching { wm.updateViewLayout(v, p) }
        }
        if (edge != null) positionEdge()
        if (notch != null) { hideNotch(); showNotch() }
    }

    fun removeAll() {
        removeCapsule()
        hideEdge()
        hideNotch()
    }

    companion object {
        private const val TAG = "NotchClipOverlay"

        /** A context for overlay windows on the default display (Android 11+), or [base] if that fails. */
        fun overlayContext(base: Context): Context {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return base
            return runCatching {
                val display = base.getSystemService(android.hardware.display.DisplayManager::class.java)
                    .getDisplay(android.view.Display.DEFAULT_DISPLAY) ?: return base
                base.createDisplayContext(display).createWindowContext(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, null)
            }.getOrElse { base }
        }
    }
}

/**
 * Whether the capsule could be shown the last time it was needed. The app reads this to explain
 * a missing capsule instead of failing silently. It holds no content, only the reason.
 */
object CapsuleHealth {
    enum class Problem { NONE, NO_PERMISSION, BLOCKED }

    private val _problem = kotlinx.coroutines.flow.MutableStateFlow(Problem.NONE)
    val problem: kotlinx.coroutines.flow.StateFlow<Problem> = _problem
    /** The kind of error Android gave when it refused the window, e.g. BadTokenException. */
    @Volatile var blockedBy: String? = null
        private set

    internal fun ok() { blockedBy = null; _problem.value = Problem.NONE }
    internal fun noPermission() { _problem.value = Problem.NO_PERMISSION }
    internal fun blocked(e: Throwable) { blockedBy = e.javaClass.simpleName; _problem.value = Problem.BLOCKED }
}
