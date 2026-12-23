package app.notchclip.capture

import android.app.Activity
import android.content.Intent
import android.os.Build
import android.os.Bundle
import app.notchclip.MainActivity
import app.notchclip.NotchClipApp
import app.notchclip.core.CaptureState
import app.notchclip.core.TriggerSource
import app.notchclip.core.isBusy
import kotlinx.coroutines.runBlocking

/**
 * Invisible, instantly finishing activity used by the widget, the launcher shortcut, the
 * assistant gesture and the Quick Settings tile when the capture service is not running.
 *
 * Android only lets a foreground service use the microphone if it was started while the
 * app was visible. Briefly becoming the foreground activity satisfies that rule without
 * showing any UI; the app underneath stays visible.
 */
class TrampolineActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val graph = (application as NotchClipApp).graph
        val controller = graph.controller
        val source = intent.getStringExtra(EXTRA_SOURCE)?.let { runCatching { TriggerSource.valueOf(it) }.getOrNull() }
            ?: if (intent.action == Intent.ACTION_ASSIST) TriggerSource.ASSIST else TriggerSource.SHORTCUT

        val needsApp = !controller.hasMicPermission() || graph.models.activeOrScanBlocking() == null
        when {
            intent.action == ACTION_DISARM -> {
                runBlocking { graph.settings.update { it.copy(readyMode = false) } }
                controller.disarm()
            }
            needsApp -> startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            intent.action == ACTION_ARM -> {
                runBlocking { graph.settings.update { it.copy(readyMode = true) } }
                controller.startFromForeground(this, NotchClipService.ACTION_ARM, source)
            }
            else -> {
                val st = controller.state.value
                if (controller.isServiceRunning) {
                    controller.toggle(source)
                } else if (!st.isBusy || st is CaptureState.Recording) {
                    controller.startFromForeground(this, NotchClipService.ACTION_TOGGLE, source)
                }
            }
        }
        finish()
        if (Build.VERSION.SDK_INT >= 34) {
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        } else {
            @Suppress("DEPRECATION") overridePendingTransition(0, 0)
        }
    }

    companion object {
        const val ACTION_TOGGLE = "app.notchclip.TOGGLE"
        const val ACTION_ARM = "app.notchclip.ARM"
        const val ACTION_DISARM = "app.notchclip.DISARM"
        const val EXTRA_SOURCE = "source"
    }
}
