package app.notchclip.model

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import app.notchclip.MainActivity
import app.notchclip.NotchClipApp
import app.notchclip.R
import app.notchclip.capture.Notifications
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Keeps a model download alive while the user leaves the app. Started only from the visible
 * app (an allowed foreground-service start). Stops itself when the download ends.
 */
class ModelDownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var specId: String? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val spec = intent?.getStringExtra(EXTRA_ID)?.let { ModelCatalog.byId(it) }
        if (spec == null) {
            stopSelf(); return START_NOT_STICKY
        }
        specId = spec.id
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
        try {
            ServiceCompat.startForeground(this, Notifications.ID_DOWNLOAD, build(spec, null), type)
        } catch (e: Exception) {
            // Not allowed (e.g. started in the background): fall back to an in-process download.
        }
        val store = (application as NotchClipApp).graph.models
        store.download(spec) { scope.launch { finish() } }
        scope.launch {
            store.states.collectLatest { map ->
                val st = map[spec.id]
                Notifications.manager(this@ModelDownloadService).notify(Notifications.ID_DOWNLOAD, build(spec, st))
            }
        }
        return START_NOT_STICKY
    }

    private fun finish() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun build(spec: ModelSpec, st: ModelState?): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val b = NotificationCompat.Builder(this, Notifications.CHANNEL_DOWNLOAD)
            .setSmallIcon(R.drawable.ic_stat_notchclip)
            .setContentTitle("Downloading speech model")
            .setContentIntent(open)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
        when (st) {
            is ModelState.Downloading -> b.setProgress(1000, (st.fraction * 1000).toInt(), false)
                .setContentText("${formatBytes(st.downloaded)} of ${formatBytes(st.total)}")
            is ModelState.Verifying -> b.setProgress(0, 0, true).setContentText("Verifying integrity…")
            else -> b.setProgress(0, 0, true).setContentText(spec.title)
        }
        return b.build()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val EXTRA_ID = "model_id"

        fun start(context: Context, spec: ModelSpec) {
            val i = Intent(context, ModelDownloadService::class.java).putExtra(EXTRA_ID, spec.id)
            ContextCompat.startForegroundService(context, i)
        }
    }
}

fun formatBytes(bytes: Long): String {
    val mb = bytes / 1_000_000.0
    return if (mb >= 100) "%.0f MB".format(mb) else if (mb >= 1) "%.1f MB".format(mb) else "%.0f KB".format(bytes / 1000.0)
}
