package app.notchclip.capture

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import app.notchclip.MainActivity
import app.notchclip.R
import app.notchclip.core.CaptureState
import app.notchclip.core.ErrorReason

object Notifications {
    const val CHANNEL_READY = "ready"
    /** Idle Ready mode only. Kept separate so it can be hidden without hiding recording alerts. */
    const val CHANNEL_STANDBY = "standby"
    const val CHANNEL_DOWNLOAD = "download"
    const val CHANNEL_INFO = "info"
    const val CHANNEL_UPDATES = "updates"
    const val ID_CAPTURE = 1
    const val ID_DOWNLOAD = 2
    const val ID_RESUME = 3
    const val ID_UPDATE = 4

    fun manager(context: Context): NotificationManager = context.getSystemService(NotificationManager::class.java)

    fun createChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = manager(context)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_READY, "Recording", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Shows while NotchClip records or transcribes, with Stop and Cancel controls."
                setShowBadge(false)
            },
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_STANDBY, "Ready mode", NotificationManager.IMPORTANCE_MIN).apply {
                description = "The quiet notification Android requires while NotchClip waits for a shake. You can turn it off."
                setShowBadge(false)
                setSound(null, null)
                enableVibration(false)
            },
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_DOWNLOAD, "Model download", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Progress while the speech model downloads."
                setShowBadge(false)
            },
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_INFO, "Reminders", NotificationManager.IMPORTANCE_LOW).apply {
                description = "A quiet reminder to turn Ready mode back on after a restart."
                setShowBadge(false)
            },
        )
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL_UPDATES, "App updates", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Tells you when a new NotchClip version was installed, or needs one tap to install."
                setShowBadge(false)
            },
        )
    }

    private fun action(context: Context, action: String, code: Int): PendingIntent =
        PendingIntent.getBroadcast(
            context, code, Intent(context, ActionReceiver::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    private fun openApp(context: Context): PendingIntent =
        PendingIntent.getActivity(
            context, 10, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    fun capture(context: Context, state: CaptureState, armed: Boolean, shakeOn: Boolean, lastPreview: String?): Notification {
        val idle = state !is CaptureState.Starting && state !is CaptureState.Recording &&
            state !is CaptureState.Stopping && state !is CaptureState.Transcribing &&
            state !is CaptureState.Copied && state !is CaptureState.NoSpeech && state !is CaptureState.Error
        val b = NotificationCompat.Builder(context, if (idle) CHANNEL_STANDBY else CHANNEL_READY)
            .setPriority(if (idle) NotificationCompat.PRIORITY_MIN else NotificationCompat.PRIORITY_LOW)
            .setSmallIcon(R.drawable.ic_stat_notchclip)
            .setContentIntent(openApp(context))
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        when (state) {
            is CaptureState.Starting -> b.setContentTitle("Starting…")
            is CaptureState.Recording -> {
                b.setContentTitle("Recording")
                    .setContentText("Tap Stop to transcribe and copy")
                    .setUsesChronometer(true)
                    .setShowWhen(true)
                    .setWhen(System.currentTimeMillis() - (SystemClock.elapsedRealtime() - state.startedAtMs))
                    .addAction(0, "Stop & copy", action(context, ActionReceiver.STOP, 1))
                    .addAction(0, "Cancel", action(context, ActionReceiver.CANCEL, 2))
            }
            is CaptureState.Stopping, is CaptureState.Transcribing -> {
                val p = (state as? CaptureState.Transcribing)?.progress ?: 0f
                b.setContentTitle("Transcribing…")
                    .setContentText("Microphone is off")
                    .setProgress(100, (p * 100).toInt(), p <= 0f)
                    .addAction(0, "Cancel", action(context, ActionReceiver.CANCEL, 2))
            }
            is CaptureState.Copied -> {
                b.setContentTitle(if (state.clipboardOk) "Copied to clipboard" else "Transcript ready")
                    .setContentText(state.preview)
                if (!state.clipboardOk) b.addAction(0, "Copy", action(context, ActionReceiver.COPY_LAST, 3))
            }
            is CaptureState.NoSpeech -> b.setContentTitle("No speech detected").setContentText("Your clipboard was not changed")
            is CaptureState.Error -> {
                b.setContentTitle(errorTitle(state.reason)).setContentText(errorDetail(state.reason))
                if (state.retryable) b.addAction(0, "Retry", action(context, ActionReceiver.RETRY, 4))
            }
            else -> {
                b.setContentTitle(if (shakeOn) "Ready. Shake to capture" else "Ready")
                    .setContentText("Mic is off until you start")
                b.addAction(0, "Record", action(context, ActionReceiver.RECORD, 5))
                if (armed) b.addAction(0, "Turn off", action(context, ActionReceiver.DISARM, 6))
            }
        }
        return b.build()
    }

    fun errorTitle(r: ErrorReason): String = when (r) {
        ErrorReason.MIC_PERMISSION -> "Microphone permission needed"
        ErrorReason.MIC_UNAVAILABLE -> "Microphone unavailable"
        ErrorReason.MIC_BUSY -> "Microphone in use"
        ErrorReason.BACKGROUND_START_BLOCKED -> "Open NotchClip to start"
        ErrorReason.MODEL_MISSING -> "Speech model needed"
        ErrorReason.MODEL_LOAD_FAILED -> "Couldn't load the model"
        ErrorReason.TRANSCRIPTION_FAILED -> "Couldn't transcribe"
        ErrorReason.OUT_OF_MEMORY -> "Not enough memory"
    }

    fun errorDetail(r: ErrorReason): String = when (r) {
        ErrorReason.MIC_PERMISSION -> "Open NotchClip and allow microphone access."
        ErrorReason.MIC_UNAVAILABLE -> "Another app or a call may be using it."
        ErrorReason.MIC_BUSY -> "Recording stopped because another app took the microphone."
        ErrorReason.BACKGROUND_START_BLOCKED -> "Android needs NotchClip to be open once to enable capture."
        ErrorReason.MODEL_MISSING -> "Open NotchClip to download the English model."
        ErrorReason.MODEL_LOAD_FAILED -> "The model file may be damaged. Reinstall it in Settings."
        ErrorReason.TRANSCRIPTION_FAILED -> "Your recording was kept. Tap Retry."
        ErrorReason.OUT_OF_MEMORY -> "Close some apps and tap Retry."
    }

    fun resumeReminder(context: Context): Notification {
        val pi = PendingIntent.getActivity(
            context, 20,
            Intent(context, TrampolineActivity::class.java).setAction(TrampolineActivity.ACTION_ARM)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(context, CHANNEL_INFO)
            .setSmallIcon(R.drawable.ic_stat_notchclip)
            .setContentTitle("NotchClip is paused")
            .setContentText("Tap to turn Ready mode back on.")
            .setContentIntent(pi)
            .setAutoCancel(true)
            .setSilent(true)
            .build()
    }

    fun updateConfirm(context: Context, version: String, confirm: PendingIntent): Notification =
        NotificationCompat.Builder(context, CHANNEL_UPDATES)
            .setSmallIcon(R.drawable.ic_stat_notchclip)
            .setContentTitle("NotchClip $version is ready")
            .setContentText("Tap to install the update.")
            .setContentIntent(confirm)
            .setAutoCancel(true)
            .build()

    fun updated(context: Context, version: String): Notification {
        val open = PendingIntent.getActivity(
            context, 21, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(context, CHANNEL_UPDATES)
            .setSmallIcon(R.drawable.ic_stat_notchclip)
            .setContentTitle("NotchClip updated to $version")
            .setContentIntent(open)
            .setAutoCancel(true)
            .setSilent(true)
            .build()
    }
}
