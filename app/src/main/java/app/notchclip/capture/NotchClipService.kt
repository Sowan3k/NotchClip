package app.notchclip.capture

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.service.quicksettings.TileService
import android.util.Log
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import app.notchclip.NotchClipApp
import app.notchclip.audio.AudioCapture
import app.notchclip.audio.MicUnavailableException
import app.notchclip.core.AppSettings
import app.notchclip.core.CaptureEvent
import app.notchclip.core.CaptureState
import app.notchclip.core.ErrorReason
import app.notchclip.core.TriggerSource
import app.notchclip.core.isBusy
import app.notchclip.data.Transcript
import app.notchclip.overlay.OverlayManager
import app.notchclip.shake.ShakeSensor
import app.notchclip.shortcuts.RecordTileService
import app.notchclip.shortcuts.RecordWidget
import app.notchclip.transcribe.CleanOptions
import app.notchclip.transcribe.ModelLoadException
import app.notchclip.transcribe.TimedSegment
import app.notchclip.transcribe.TranscriptCleaner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * The capture service. Runs as a foreground service of type "microphone".
 *
 * It is always started while NotchClip is visible (activity, trampoline or notification
 * action), which is what Android 11+ requires for a foreground service to be allowed to
 * use the microphone later from the background. While it runs in Ready mode the
 * microphone stays closed; AudioRecord is only opened between start and stop.
 */
class NotchClipService : LifecycleService() {

    private val graph by lazy { (application as NotchClipApp).graph }
    private val controller get() = graph.controller
    private val machine get() = controller.machine
    private val main = Handler(Looper.getMainLooper())

    private var inForeground = false
    private var armed = false
    private var session: CaptureSession? = null
    private var retryWav: File? = null
    private var retryDurationMs = 0L
    private var resultJob: Job? = null
    private var maxJob: Job? = null
    private var settings = AppSettings()
    private var lastClipText: String? = null
    private var lastClipAt = 0L
    private var lastResultText: String? = null

    private lateinit var overlay: OverlayManager
    private lateinit var haptics: Haptics
    private var shake: ShakeSensor? = null
    private var screenOn = true

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            screenOn = intent.action != Intent.ACTION_SCREEN_OFF
            applyShortcuts()
        }
    }

    fun post(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else main.post(block)
    }

    override fun onCreate() {
        super.onCreate()
        Notifications.createChannels(this)
        haptics = Haptics(this)
        overlay = OverlayManager(this, graph, object : OverlayManager.Actions {
            override fun onCapsuleTap() = onOverlayTap()
            override fun onCapsuleCancel() = cancelRecording()
            override fun onCapsuleStop() = stopRecording()
            override fun onTrigger(source: TriggerSource) = toggle(source)
            override fun onEdgeMoved(yFraction: Float) {
                lifecycleScope.launch { graph.settings.update { it.copy(edgeY = yFraction) } }
            }
            override fun onEdgeHidden() {
                lifecycleScope.launch { graph.settings.update { it.copy(edgeButton = false) } }
            }
        })
        controller.attach(this)
        screenOn = getSystemService(PowerManager::class.java)?.isInteractive ?: true
        ContextCompat.registerReceiver(
            this, screenReceiver,
            IntentFilter().apply { addAction(Intent.ACTION_SCREEN_OFF); addAction(Intent.ACTION_SCREEN_ON) },
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )

        lifecycleScope.launch {
            graph.settings.settings.collect { s ->
                settings = s
                haptics.enabled = s.haptics
                shake?.setSensitivity(s.shakeSensitivity)
                applyShortcuts()
                overlay.applySettings(s)
            }
        }
        lifecycleScope.launch {
            combine(machine.state, controller.level) { st, lvl -> st to lvl }.collect { (st, lvl) ->
                overlay.render(st, lvl)
            }
        }
        lifecycleScope.launch {
            machine.state.collect { st ->
                updateNotification(st)
                applyShortcuts()
                RecordTileService.requestUpdate(this@NotchClipService)
                RecordWidget.updateAll(this@NotchClipService, st)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        if (!ensureForeground()) {
            stopSelf()
            return START_NOT_STICKY
        }
        val source = intent?.getStringExtra(EXTRA_SOURCE)?.let { runCatching { TriggerSource.valueOf(it) }.getOrNull() }
            ?: TriggerSource.APP
        when (intent?.action) {
            ACTION_ARM -> arm()
            ACTION_RECORD -> beginRecording(source)
            ACTION_TOGGLE -> toggle(source)
            ACTION_DISARM -> disarm()
            else -> if (!armed && !machine.state.value.isBusy) stopIfIdle()
        }
        // Never restarted by the system: a restart from the background could not use the
        // microphone, and NotchClip must never resume recording on its own.
        return START_NOT_STICKY
    }

    private fun ensureForeground(): Boolean {
        if (inForeground) return true
        if (!controller.hasMicPermission()) {
            Log.w(TAG, "no microphone permission")
            return false
        }
        return try {
            val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0
            ServiceCompat.startForeground(
                this, Notifications.ID_CAPTURE,
                Notifications.capture(this, machine.state.value, armed, settings.shakeEnabled, lastResultText), type,
            )
            inForeground = true
            true
        } catch (e: Exception) {
            // ForegroundServiceStartNotAllowedException / SecurityException when started from the background.
            Log.w(TAG, "startForeground refused: ${e.javaClass.simpleName}")
            false
        }
    }

    // ---- Ready mode ----------------------------------------------------------------

    private fun arm() {
        armed = true
        Notifications.manager(this).cancel(Notifications.ID_RESUME)
        machine.dispatch(CaptureEvent.ArmedChanged(true))
        applyShortcuts()
        updateNotification(machine.state.value)
    }

    fun disarm() {
        armed = false
        machine.dispatch(CaptureEvent.ArmedChanged(false))
        lifecycleScope.launch { graph.settings.update { it.copy(readyMode = false) } }
        applyShortcuts()
        if (!machine.state.value.isBusy) stopIfIdle() else updateNotification(machine.state.value)
    }

    private fun applyShortcuts() {
        val idle = !machine.state.value.isBusy
        // Shake listens only in Ready mode, with the screen on. While recording it stays on so a second shake stops.
        val wantShake = armed && settings.shakeEnabled && screenOn
        if (wantShake) {
            val s = shake ?: ShakeSensor(this) { post { if (!controller.suppressShake) toggle(TriggerSource.SHAKE) } }.also { shake = it }
            s.setSensitivity(settings.shakeSensitivity)
            s.start()
        } else {
            shake?.stop()
        }
        overlay.setIdleShortcuts(
            edge = armed && settings.edgeButton,
            notch = armed && settings.notchTrigger && idle,
        )
    }

    private fun stopIfIdle() {
        if (armed || machine.state.value.isBusy) return
        shake?.stop()
        overlay.removeAll()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        inForeground = false
        stopSelf()
    }

    // ---- Capture ------------------------------------------------------------------

    fun toggle(source: TriggerSource) {
        when (machine.state.value) {
            is CaptureState.Recording -> stopRecording()
            is CaptureState.Starting, is CaptureState.Stopping, is CaptureState.Transcribing -> Unit // debounce
            else -> beginRecording(source)
        }
    }

    private fun beginRecording(source: TriggerSource) {
        if (machine.state.value.isBusy) return
        if (!controller.hasMicPermission()) {
            showTransientError(ErrorReason.MIC_PERMISSION); return
        }
        val model = graph.models.activeOrScanBlocking()
        if (model == null) {
            showTransientError(ErrorReason.MODEL_MISSING); return
        }
        if (!machine.dispatch(CaptureEvent.StartRequested(source))) return
        resultJob?.cancel()
        discardRetry()
        haptics.play(Haptics.Kind.START, overlay.hapticView())
        val s = CaptureSession(
            context = this,
            engine = graph.engine,
            model = model,
            micSource = settings.micSource.androidSource,
            accuracy = settings.accuracy,
            scope = graph.appScope,
            onLevel = controller::setLevel,
            onInterrupted = { reason -> post { onInterrupted(reason) } },
        )
        session = s
        lifecycleScope.launch {
            try {
                withContext(Dispatchers.Default) { s.start() }
                if (!machine.dispatch(CaptureEvent.StartConfirmed(SystemClock.elapsedRealtime()))) {
                    // Cancelled while starting.
                    s.cancel(); session = null
                    return@launch
                }
                maxJob?.cancel()
                maxJob = lifecycleScope.launch {
                    delay(settings.maxMinutes * 60_000L)
                    stopRecording()
                }
            } catch (e: MicUnavailableException) {
                session = null
                machine.dispatch(CaptureEvent.StartFailed(ErrorReason.MIC_UNAVAILABLE))
                haptics.play(Haptics.Kind.FAIL, overlay.hapticView())
                scheduleDismiss(3_000)
            } catch (e: Exception) {
                session = null
                machine.dispatch(CaptureEvent.StartFailed(ErrorReason.MIC_UNAVAILABLE))
                scheduleDismiss(3_000)
            }
        }
    }

    private fun onInterrupted(reason: AudioCapture.Interruption) {
        if (machine.state.value !is CaptureState.Recording) return
        when (reason) {
            // A call started: keep what was said so far and transcribe it.
            AudioCapture.Interruption.CALL -> stopRecording()
            AudioCapture.Interruption.SILENCED, AudioCapture.Interruption.READ_ERROR -> {
                if ((session?.recordedMs ?: 0) > 1_500) stopRecording() else {
                    session?.cancel(); session = null
                    machine.dispatch(CaptureEvent.Failed(ErrorReason.MIC_BUSY, retryable = false))
                    scheduleDismiss(3_000)
                }
            }
        }
    }

    fun stopRecording() {
        val s = session ?: return
        if (!machine.dispatch(CaptureEvent.StopRequested(SystemClock.elapsedRealtime()))) return
        maxJob?.cancel()
        haptics.play(Haptics.Kind.STOP, overlay.hapticView())
        controller.setLevel(0f)
        lifecycleScope.launch {
            val segments = try {
                s.finish(
                    onAudioStopped = { ms -> post { machine.dispatch(CaptureEvent.AudioFinished(ms)) } },
                    progress = { p -> post { machine.dispatch(CaptureEvent.Progress(p)) } },
                )
            } catch (t: Throwable) {
                session = null
                onTranscriptionFailed(t, s.wavFile, s.recordedMs)
                return@launch
            }
            session = null
            deliver(segments, s.recordedMs, s.wavFile)
        }
    }

    fun cancelRecording() {
        val s = session
        maxJob?.cancel()
        if (!machine.dispatch(CaptureEvent.CancelRequested)) return
        s?.cancel()
        session = null
        controller.setLevel(0f)
        haptics.play(Haptics.Kind.STOP, overlay.hapticView())
        scheduleDismiss(900)
    }

    fun retry() {
        val wav = retryWav ?: return
        val model = graph.models.activeOrScanBlocking() ?: return
        if (!machine.dispatch(CaptureEvent.RetryRequested)) return
        resultJob?.cancel()
        lifecycleScope.launch {
            val segments = try {
                CaptureSession.transcribeFile(graph.engine, model, wav, settings.accuracy) { p ->
                    post { machine.dispatch(CaptureEvent.Progress(p)) }
                }
            } catch (t: Throwable) {
                onTranscriptionFailed(t, wav, retryDurationMs)
                return@launch
            }
            retryWav = null
            deliver(segments, retryDurationMs, wav)
        }
    }

    fun copyLast() {
        val text = lastResultText ?: return
        val ok = graph.clipboard.write(text)
        if (ok) {
            lastClipText = text
            lastClipAt = System.currentTimeMillis()
            if (machine.dispatch(CaptureEvent.ClipboardWritten)) scheduleDismiss(1_500)
            haptics.play(Haptics.Kind.SUCCESS, overlay.hapticView())
        }
        updateNotification(machine.state.value)
    }

    private fun onTranscriptionFailed(t: Throwable, wav: File, durationMs: Long) {
        Log.w(TAG, "transcription failed: ${t.javaClass.simpleName}")
        val reason = when (t) {
            is OutOfMemoryError -> ErrorReason.OUT_OF_MEMORY
            is ModelLoadException -> ErrorReason.MODEL_LOAD_FAILED
            else -> ErrorReason.TRANSCRIPTION_FAILED
        }
        val keep = wav.exists() && wav.length() > 44
        if (keep) { retryWav = wav; retryDurationMs = durationMs }
        machine.dispatch(CaptureEvent.Failed(reason, retryable = keep && reason != ErrorReason.MODEL_LOAD_FAILED))
        haptics.play(Haptics.Kind.FAIL, overlay.hapticView())
        scheduleDismiss(6_000)
    }

    private suspend fun deliver(segments: List<TimedSegment>, durationMs: Long, wav: File) {
        val s = settings
        val text = withContext(Dispatchers.Default) {
            TranscriptCleaner.clean(segments, CleanOptions(removeFillers = s.removeFillers, paragraphs = s.paragraphs))
        }
        if (text.isBlank()) {
            wav.delete()
            machine.dispatch(CaptureEvent.NoSpeechDetected)
            haptics.play(Haptics.Kind.FAIL, overlay.hapticView())
            scheduleDismiss(2_000)
            graph.engine.scheduleRelease(if (armed) 600_000 else 90_000)
            return
        }
        val now = System.currentTimeMillis()
        val clip = if (s.appendMode && lastClipText != null && now - lastClipAt < APPEND_WINDOW_MS) {
            lastClipText + "\n\n" + text
        } else text
        val copied = s.autoCopy && graph.clipboard.write(clip)
        if (copied) { lastClipText = clip; lastClipAt = now }
        lastResultText = clip

        var id = -1L
        if (s.saveHistory) {
            var audioName: String? = null
            if (s.keepAudio) {
                audioName = "capture-$now.wav"
                if (!wav.renameTo(File(graph.history.audioDir, audioName))) audioName = null
            }
            id = graph.history.insert(
                Transcript(createdAt = now, durationMs = durationMs, text = text, model = graph.models.active.value?.id ?: "", audioFile = audioName),
            )
            graph.history.applyRetention(s.historyRetentionDays)
        }
        wav.delete()
        machine.dispatch(CaptureEvent.Succeeded(id, text.take(120), copied))
        haptics.play(if (copied) Haptics.Kind.SUCCESS else Haptics.Kind.STOP, overlay.hapticView())
        scheduleDismiss(if (copied) 1_700 else 6_000)
        graph.engine.scheduleRelease(if (armed) 600_000 else 90_000)
    }

    private fun onOverlayTap() {
        when (val st = machine.state.value) {
            is CaptureState.Recording -> stopRecording()
            is CaptureState.Copied -> if (!st.clipboardOk) copyLast()
            is CaptureState.Error -> if (st.retryable) retry() else { resultJob?.cancel(); machine.dispatch(CaptureEvent.ResultDismissed); stopIfIdle() }
            else -> Unit
        }
    }

    private fun showTransientError(reason: ErrorReason) {
        // Errors before a session exists: surface briefly through the notification and overlay.
        if (!machine.dispatch(CaptureEvent.Rejected(reason))) return
        haptics.play(Haptics.Kind.FAIL, overlay.hapticView())
        scheduleDismiss(3_000)
    }

    private fun scheduleDismiss(ms: Long) {
        resultJob?.cancel()
        resultJob = lifecycleScope.launch {
            delay(ms)
            machine.dispatch(CaptureEvent.ResultDismissed)
            stopIfIdle()
        }
    }

    private fun discardRetry() {
        retryWav?.delete()
        retryWav = null
    }

    private fun updateNotification(st: CaptureState) {
        if (!inForeground) return
        runCatching {
            Notifications.manager(this).notify(
                Notifications.ID_CAPTURE,
                Notifications.capture(this, st, armed, settings.shakeEnabled && armed, lastResultText),
            )
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        overlay.onConfigurationChanged()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (!machine.state.value.isBusy) graph.appScope.launch { graph.engine.release() }
    }

    override fun onDestroy() {
        session?.cancel()
        session = null
        discardRetry()
        shake?.stop()
        overlay.removeAll()
        runCatching { unregisterReceiver(screenReceiver) }
        controller.detach(this)
        if (machine.state.value.isBusy) machine.dispatch(CaptureEvent.CancelRequested)
        machine.dispatch(CaptureEvent.ResultDismissed)
        machine.dispatch(CaptureEvent.ArmedChanged(false))
        RecordTileService.requestUpdate(this)
        graph.engine.scheduleRelease(10_000)
        super.onDestroy()
    }

    companion object {
        private const val TAG = "NotchClipService"
        const val ACTION_ARM = "app.notchclip.service.ARM"
        const val ACTION_DISARM = "app.notchclip.service.DISARM"
        const val ACTION_RECORD = "app.notchclip.service.RECORD"
        const val ACTION_TOGGLE = "app.notchclip.service.TOGGLE"
        const val EXTRA_SOURCE = "source"
        private const val APPEND_WINDOW_MS = 15 * 60_000L

        fun componentName(context: Context) = ComponentName(context, NotchClipService::class.java)
    }
}
