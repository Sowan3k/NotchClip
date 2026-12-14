package app.notchclip.capture

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.notchclip.NotchClipApp
import app.notchclip.core.TriggerSource

/** Handles notification buttons. Only posted while the service runs, so commands go straight to it. */
class ActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val c = (context.applicationContext as NotchClipApp).graph.controller
        val handled = when (intent.action) {
            STOP -> c.stop()
            CANCEL -> c.cancel()
            RECORD -> c.toggle(TriggerSource.NOTIFICATION)
            DISARM -> c.disarm()
            RETRY -> c.retry()
            COPY_LAST -> c.copyLast()
            else -> true
        }
        if (!handled) {
            // Service is gone (e.g. process restarted). Open the trampoline, which is allowed
            // from a notification tap, to start it again in the foreground.
            context.startActivity(
                Intent(context, TrampolineActivity::class.java)
                    .setAction(if (intent.action == DISARM) TrampolineActivity.ACTION_DISARM else TrampolineActivity.ACTION_TOGGLE)
                    .putExtra(TrampolineActivity.EXTRA_SOURCE, TriggerSource.NOTIFICATION.name)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }

    companion object {
        const val STOP = "app.notchclip.action.STOP"
        const val CANCEL = "app.notchclip.action.CANCEL"
        const val RECORD = "app.notchclip.action.RECORD"
        const val DISARM = "app.notchclip.action.DISARM"
        const val RETRY = "app.notchclip.action.RETRY"
        const val COPY_LAST = "app.notchclip.action.COPY_LAST"
    }
}
