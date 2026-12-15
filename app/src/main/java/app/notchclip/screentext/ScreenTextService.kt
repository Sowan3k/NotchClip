package app.notchclip.screentext

import android.accessibilityservice.AccessibilityButtonController
import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.widget.Toast
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import app.notchclip.NotchClipApp
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import kotlinx.coroutines.withContext

/**
 * Screen text's accessibility service. Its only job is to take a screenshot when you ask
 * (Quick Settings tile, accessibility button or shortcut, or the Screen text launcher entry)
 * and show it in the overlay.
 *
 * It does not read window content, it does not watch what you do, and it keeps nothing: the
 * screenshot lives in memory while the overlay is open and is dropped when it closes. While the
 * overlay is open it listens for one kind of event (a new window from the home screen app) so it
 * can close itself when you go home.
 */
class ScreenTextService : AccessibilityService() {

    // A failure in Screen text work must never take the whole app down.
    private val scope = MainScope() + CoroutineExceptionHandler { _, e -> Log.w(TAG, "screen text task failed: ${e.javaClass.simpleName}") }
    private val ocr = OcrEngine()
    private var overlay: ScreenTextOverlay? = null
    private var capturing = false
    private var lastShotAt = 0L
    private var homePackages: Set<String> = emptySet()
    private var releaseJob: kotlinx.coroutines.Job? = null

    private val buttonCallback by lazy {
        object : AccessibilityButtonController.AccessibilityButtonCallback() {
            override fun onClicked(controller: AccessibilityButtonController) = trigger(BUTTON_DELAY_MS)
        }
    }

    private val screenOff = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) { overlay?.dismiss(animated = false) }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        _running.value = true
        runCatching { accessibilityButtonController.registerAccessibilityButtonCallback(buttonCallback) }
        ContextCompat.registerReceiver(this, screenOff, IntentFilter(Intent.ACTION_SCREEN_OFF), ContextCompat.RECEIVER_NOT_EXPORTED)
        homePackages = packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)
            .map { it.activityInfo.packageName }.toSet()
        ScreenTextTileService.requestUpdate(this)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Only subscribed while the overlay is open. Going home or to recents closes it.
        val o = overlay ?: return
        if (event?.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && event.packageName?.toString() in homePackages) {
            o.dismiss(animated = false)
        }
    }

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        shutdown()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        shutdown()
        super.onDestroy()
    }

    private fun shutdown() {
        if (instance !== this) return
        overlay?.dismiss(animated = false)
        overlay = null
        runCatching { accessibilityButtonController.unregisterAccessibilityButtonCallback(buttonCallback) }
        runCatching { unregisterReceiver(screenOff) }
        ocr.close()
        scope.cancel()
        instance = null
        _running.value = false
        ScreenTextTileService.requestUpdate(this)
    }

    /** Starts a capture after [delayMs] (time for a shade or launcher UI to get out of the way). Tapping again closes it. */
    fun trigger(delayMs: Long) {
        overlay?.let { it.dismiss(); return }
        if (capturing) return
        if (Build.VERSION.SDK_INT < 30) {
            Toast.makeText(this, "Screen text needs Android 11 or newer", Toast.LENGTH_SHORT).show()
            return
        }
        capturing = true
        releaseJob?.cancel()
        ocr.warmUp()
        scope.launch {
            // Android allows one accessibility screenshot about every third of a second.
            val wait = maxOf(delayMs, lastShotAt + MIN_INTERVAL_MS - SystemClock.uptimeMillis())
            if (wait > 0) delay(wait)
            shoot()
        }
    }

    /** Called from the Quick Settings tile once its activity has collapsed the shade. */
    fun dismissShade() {
        if (Build.VERSION.SDK_INT >= 31) performGlobalAction(GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE)
    }

    @RequiresApi(30)
    private fun shoot() {
        lastShotAt = SystemClock.uptimeMillis()
        takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, object : TakeScreenshotCallback {
            override fun onSuccess(result: ScreenshotResult) {
                val hw = runCatching { Bitmap.wrapHardwareBuffer(result.hardwareBuffer, result.colorSpace) }.getOrNull()
                result.hardwareBuffer.close()
                if (hw == null) { fail("Couldn't capture the screen"); return }
                present(hw)
            }

            override fun onFailure(errorCode: Int) {
                fail(
                    when (errorCode) {
                        ERROR_TAKE_SCREENSHOT_SECURE_WINDOW -> PROTECTED_MESSAGE
                        ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT -> "Too quick. Try again."
                        else -> "Couldn't capture the screen"
                    }
                )
            }
        })
    }

    private fun fail(msg: String) {
        capturing = false
        releaseJob?.cancel()
        releaseJob = scope.launch { delay(OCR_KEEP_MS); ocr.close() }
        Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
    }

    @RequiresApi(30)
    private fun present(hardware: Bitmap) {
        val graph = (application as NotchClipApp).graph
        val o = ScreenTextOverlay(this, graph, hardware) {
            overlay = null
            setOverlayEvents(false)
            // The screenshot is not recycled by hand: the window may still draw one last frame
            // with it. Dropping our references lets the system free it safely.
            // Keep the OCR model a little while for a quick second capture, then free its memory.
            releaseJob?.cancel()
            releaseJob = scope.launch { delay(OCR_KEEP_MS); ocr.close() }
        }
        try {
            o.show()
        } catch (e: Exception) {
            fail("Couldn't show Screen text")
            return
        }
        overlay = o
        capturing = false
        setOverlayEvents(true)
        scope.launch {
            // OCR and colour sampling need a CPU copy of the frame; the GPU copy is only drawn.
            val soft = withContext(Dispatchers.Default) { runCatching { hardware.copy(Bitmap.Config.ARGB_8888, false) }.getOrNull() }
            if (soft == null) { o.onReadFailed(); return@launch }
            try {
                val w = soft.width; val h = soft.height
                val px = withContext(Dispatchers.Default) { IntArray(w * h).also { soft.getPixels(it, 0, w, 0, 0, w, h) } }
                val text = runCatching { ocr.read(soft) }.getOrNull()
                if (text == null) { o.onReadFailed(); return@launch }
                if (!o.isShowing) return@launch
                val middleHasText = text.words.any { it.box.centerY > h * 0.12f && it.box.centerY < h * 0.88f }
                if (!middleHasText && withContext(Dispatchers.Default) { ColorSampler.looksBlank(px, w, h) }) {
                    // Protected apps (banking, DRM video) show up black in screenshots.
                    o.dismiss(animated = false)
                    Toast.makeText(this@ScreenTextService, PROTECTED_MESSAGE, Toast.LENGTH_SHORT).show()
                    return@launch
                }
                o.onTextReady(text, px, w, h)
            } finally {
                soft.recycle()
            }
        }
    }

    /** Listen for window changes only while the overlay is open, so it can close when you go home. */
    private fun setOverlayEvents(on: Boolean) {
        val info = serviceInfo ?: return
        info.eventTypes = if (on) AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED else 0
        runCatching { serviceInfo = info }
    }

    companion object {
        @Volatile
        var instance: ScreenTextService? = null
            private set
        private val _running = MutableStateFlow(false)
        val running: StateFlow<Boolean> = _running.asStateFlow()

        const val BUTTON_DELAY_MS = 120L
        const val LAUNCH_DELAY_MS = 280L
        const val SHADE_DELAY_MS = 450L
        private const val MIN_INTERVAL_MS = 340L
        private const val OCR_KEEP_MS = 120_000L
        private const val TAG = "NotchClipScreenText"
        private const val PROTECTED_MESSAGE = "This app doesn't allow screen capture"

        fun isSupported() = Build.VERSION.SDK_INT >= 30

        /** True when the service is turned on in Android's accessibility settings (even before it connects). */
        fun isEnabled(c: Context): Boolean {
            val flat = android.provider.Settings.Secure.getString(c.contentResolver, android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
            val me = android.content.ComponentName(c, ScreenTextService::class.java)
            return flat.split(':').any { android.content.ComponentName.unflattenFromString(it) == me }
        }
    }
}
