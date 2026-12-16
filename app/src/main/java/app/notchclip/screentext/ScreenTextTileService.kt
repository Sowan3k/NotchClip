package app.notchclip.screentext

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import app.notchclip.R

/**
 * "Screen text" Quick Settings tile. Tapping it collapses the shade (through the invisible
 * launch activity, the way Android allows) and then captures the screen underneath.
 */
class ScreenTextTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        val tile = qsTile ?: return
        val on = ScreenTextService.instance != null
        tile.icon = Icon.createWithResource(this, R.drawable.ic_tile_screen_text)
        tile.label = getString(R.string.screen_text_tile_label)
        tile.state = Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= 29) tile.subtitle = when {
            on -> "Copy & translate"
            ScreenTextService.isEnabled(this) -> "Stopped · tap to fix"
            else -> "Tap to set up"
        }
        tile.contentDescription = "Screen text, copy and translate what's on screen"
        tile.updateTile()
    }

    override fun onClick() {
        super.onClick()
        val intent = Intent(this, ScreenTextLaunchActivity::class.java)
            .setAction(ScreenTextLaunchActivity.ACTION_CAPTURE)
            .putExtra(ScreenTextLaunchActivity.EXTRA_FROM_SHADE, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= 34) {
            startActivityAndCollapse(PendingIntent.getActivity(this, 1, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        } else {
            @Suppress("DEPRECATION", "StartActivityAndCollapseDeprecated")
            startActivityAndCollapse(intent)
        }
    }

    companion object {
        fun requestUpdate(context: Context) {
            runCatching { requestListeningState(context, ComponentName(context, ScreenTextTileService::class.java)) }
        }
    }
}
