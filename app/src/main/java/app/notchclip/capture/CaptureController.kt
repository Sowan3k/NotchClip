package app.notchclip.capture

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import app.notchclip.core.CaptureMachine
import app.notchclip.core.CaptureState
import app.notchclip.core.TriggerSource
import app.notchclip.core.isBusy
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Process-wide entry point for every trigger (shake, tile, notification, overlay, edge
 * button, widget, shortcut, in-app button). Owns the authoritative [CaptureMachine].
 *
 * Commands are executed by [NotchClipService] when it runs. When it does not run, the
 * caller must be in the foreground (activity or trampoline) to start it, because Android
 * only grants microphone access to foreground services started while the app is visible.
 */
class CaptureController(private val app: Context) {
    val machine = CaptureMachine()

    /** True while the shake test in Settings runs, so a test shake never starts a recording. */
    @Volatile var suppressShake = false
    val state: StateFlow<CaptureState> get() = machine.state

    private val _level = MutableStateFlow(0f)
    /** Live microphone level 0..1 while recording. */
    val level: StateFlow<Float> = _level.asStateFlow()

    private val _serviceRunning = MutableStateFlow(false)
    val serviceRunning: StateFlow<Boolean> = _serviceRunning.asStateFlow()

    @Volatile private var service: NotchClipService? = null

    internal fun attach(s: NotchClipService) { service = s; _serviceRunning.value = true }
    internal fun detach(s: NotchClipService) {
        if (service === s) { service = null; _serviceRunning.value = false }
    }
    internal fun setLevel(v: Float) { _level.value = v }

    fun hasMicPermission(): Boolean =
        ContextCompat.checkSelfPermission(app, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    val isServiceRunning: Boolean get() = service != null

    /**
     * Start or stop depending on state. Returns false if the service is not running and
     * must be started from a foreground context with [startFromForeground].
     */
    fun toggle(source: TriggerSource): Boolean {
        val s = service ?: return false
        s.post { s.toggle(source) }
        return true
    }

    fun stop(): Boolean {
        val s = service ?: return false
        s.post { s.stopRecording() }
        return true
    }

    fun cancel(): Boolean {
        val s = service ?: return false
        s.post { s.cancelRecording() }
        return true
    }

    fun retry(): Boolean {
        val s = service ?: return false
        s.post { s.retry() }
        return true
    }

    fun copyLast(): Boolean {
        val s = service ?: return false
        s.post { s.copyLast() }
        return true
    }

    fun disarm(): Boolean {
        val s = service ?: return false
        s.post { s.disarm() }
        return true
    }

    /** Starts the service (and optionally a recording). Call only while the app is visible. */
    fun startFromForeground(context: Context, action: String, source: TriggerSource = TriggerSource.APP) {
        if (action == NotchClipService.ACTION_TOGGLE && service != null) {
            toggle(source); return
        }
        val i = Intent(context, NotchClipService::class.java)
            .setAction(action)
            .putExtra(NotchClipService.EXTRA_SOURCE, source.name)
        ContextCompat.startForegroundService(context, i)
    }

    fun isRecording(): Boolean = state.value is CaptureState.Recording
    fun isBusy(): Boolean = state.value.isBusy
}
