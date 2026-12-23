package app.notchclip.capture

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.notchclip.BuildConfig
import app.notchclip.NotchClipApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * After a reboot or app update, Android does not allow a microphone foreground service to
 * start by itself (and NotchClip never resumes recording on its own). If Ready mode was on,
 * a single quiet notification offers to turn it back on with one tap.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val app = context.applicationContext as NotchClipApp
                if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
                    app.graph.updates.cleanUp()
                    val v = app.graph.updates.takePendingVersion()
                    if (v != null) {
                        Notifications.createChannels(context)
                        runCatching { Notifications.manager(context).notify(Notifications.ID_UPDATE, Notifications.updated(context, BuildConfig.VERSION_NAME)) }
                    }
                }
                val s = app.graph.settings.current()
                if (s.readyMode && s.restoreAfterRestart && s.onboardingDone && !app.graph.controller.isServiceRunning) {
                    Notifications.createChannels(context)
                    runCatching { Notifications.manager(context).notify(Notifications.ID_RESUME, Notifications.resumeReminder(context)) }
                }
            } finally {
                pending.finish()
            }
        }
    }
}
