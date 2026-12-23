package app.notchclip.shortcuts

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import app.notchclip.MainActivity
import app.notchclip.NotchClipApp
import app.notchclip.R
import app.notchclip.capture.TrampolineActivity
import app.notchclip.core.CaptureState
import app.notchclip.core.TriggerSource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Quick Settings tile. When the capture service is running it toggles recording directly
 * (the shade stays open, the app underneath keeps playing). When it is not running, the
 * tile opens the invisible trampoline so Android allows microphone access.
 */
class RecordTileService : TileService() {
    private var scope: CoroutineScope? = null
    private var job: Job? = null

    override fun onStartListening() {
        super.onStartListening()
        val s = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        scope = s
        val graph = (application as NotchClipApp).graph
        job = s.launch { graph.controller.state.collect { render(it) } }
    }

    override fun onStopListening() {
        scope?.cancel()
        scope = null
        super.onStopListening()
    }

    private fun render(state: CaptureState) {
        val tile = qsTile ?: return
        val graph = (application as NotchClipApp).graph
        tile.icon = Icon.createWithResource(this, R.drawable.ic_tile)
        tile.label = "NotchClip"
        val (st, sub) = when (state) {
            is CaptureState.Recording -> Tile.STATE_ACTIVE to "Recording · tap to stop"
            is CaptureState.Starting -> Tile.STATE_ACTIVE to "Starting…"
            is CaptureState.Stopping, is CaptureState.Transcribing -> Tile.STATE_ACTIVE to "Transcribing…"
            is CaptureState.Copied -> Tile.STATE_INACTIVE to if (state.clipboardOk) "Copied" else "Ready to copy"
            is CaptureState.NoSpeech -> Tile.STATE_INACTIVE to "No speech detected"
            is CaptureState.ModelRequired -> Tile.STATE_INACTIVE to "Finish setup"
            is CaptureState.Error -> Tile.STATE_INACTIVE to "Tap to try again"
            else -> Tile.STATE_INACTIVE to when {
                !graph.controller.hasMicPermission() -> "Finish setup"
                else -> "Tap to record"
            }
        }
        tile.state = st
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) tile.subtitle = sub
        tile.contentDescription = "NotchClip, $sub"
        tile.updateTile()
    }

    override fun onClick() {
        super.onClick()
        val graph = (application as NotchClipApp).graph
        val c = graph.controller
        if (!c.hasMicPermission() || graph.models.activeOrScanBlocking() == null) {
            launch(Intent(this, MainActivity::class.java))
            return
        }
        if (c.isServiceRunning) {
            c.toggle(TriggerSource.TILE)
            return
        }
        launch(
            Intent(this, TrampolineActivity::class.java)
                .setAction(TrampolineActivity.ACTION_TOGGLE)
                .putExtra(TrampolineActivity.EXTRA_SOURCE, TriggerSource.TILE.name),
        )
    }

    private fun launch(intent: Intent) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            val pi = PendingIntent.getActivity(this, 0, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            startActivityAndCollapse(pi)
        } else {
            @Suppress("DEPRECATION", "StartActivityAndCollapseDeprecated")
            startActivityAndCollapse(intent)
        }
    }

    companion object {
        fun requestUpdate(context: Context) {
            runCatching { requestListeningState(context, ComponentName(context, RecordTileService::class.java)) }
        }
    }
}
