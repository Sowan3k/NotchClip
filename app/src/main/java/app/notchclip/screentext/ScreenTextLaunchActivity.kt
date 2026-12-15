package app.notchclip.screentext

import android.app.Activity
import android.content.Intent
import android.os.Build
import android.os.Bundle
import app.notchclip.MainActivity

/**
 * Invisible, instantly finishing entry point for Screen text. The Quick Settings tile opens it
 * (that is how Android collapses the shade), and so can launcher shortcuts, HyperOS Quick Ball
 * or automation apps. It asks the accessibility service to capture once it has gone.
 */
class ScreenTextLaunchActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val service = ScreenTextService.instance
        if (service == null) {
            // Not turned on yet: open the Screen text settings so the user can enable it.
            startActivity(Intent(this, MainActivity::class.java).setAction(MainActivity.ACTION_OPEN_SCREEN_TEXT).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } else {
            val fromShade = intent.getBooleanExtra(EXTRA_FROM_SHADE, false)
            if (fromShade) service.dismissShade()
            service.trigger(if (fromShade) ScreenTextService.SHADE_DELAY_MS else ScreenTextService.LAUNCH_DELAY_MS)
        }
        finish()
        if (Build.VERSION.SDK_INT >= 34) {
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        } else {
            @Suppress("DEPRECATION") overridePendingTransition(0, 0)
        }
    }

    companion object {
        const val ACTION_CAPTURE = "app.notchclip.SCREEN_TEXT"
        const val EXTRA_FROM_SHADE = "from_shade"
    }
}
