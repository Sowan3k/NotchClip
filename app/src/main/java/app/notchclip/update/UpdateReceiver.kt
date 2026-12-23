package app.notchclip.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.util.Log
import app.notchclip.NotchClipApp
import app.notchclip.capture.Notifications

/** Receives the result of an update install from Android's package installer. */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_STATUS) return
        val updates = (context.applicationContext as NotchClipApp).graph.updates
        val version = intent.getStringExtra(EXTRA_VERSION) ?: "a new version"
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                else @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_INTENT)
                updates.onNeedsConfirm()
                if (confirm == null) return
                confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                // On screen: show Android's confirmation right away. Otherwise a notification waits for you.
                val shown = AppVisibility.visible && runCatching { context.startActivity(confirm) }.isSuccess
                if (!shown) {
                    val pi = PendingIntent.getActivity(context, 7102, confirm, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
                    Notifications.createChannels(context)
                    runCatching { Notifications.manager(context).notify(Notifications.ID_UPDATE, Notifications.updateConfirm(context, version, pi)) }
                }
            }
            PackageInstaller.STATUS_SUCCESS -> Unit // Android restarts NotchClip as the new version.
            PackageInstaller.STATUS_FAILURE_ABORTED -> updates.onFailed("The update was cancelled. Tap Install to try again.")
            PackageInstaller.STATUS_FAILURE_STORAGE -> updates.onFailed("Not enough storage to install the update.")
            PackageInstaller.STATUS_FAILURE_CONFLICT, PackageInstaller.STATUS_FAILURE_INCOMPATIBLE ->
                updates.onFailed("Android refused this update. Install it from GitHub instead.")
            else -> {
                Log.w("NotchClipUpdate", "install status $status")
                updates.onFailed("The update didn't install. NotchClip will try again later.")
            }
        }
    }

    companion object {
        const val ACTION_STATUS = "app.notchclip.UPDATE_STATUS"
        const val EXTRA_VERSION = "version"
    }
}
