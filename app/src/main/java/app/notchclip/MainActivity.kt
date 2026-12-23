package app.notchclip

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import app.notchclip.capture.NotchClipService
import app.notchclip.core.AppSettings
import app.notchclip.core.TriggerSource
import app.notchclip.ui.AppRoot
import app.notchclip.ui.Route
import app.notchclip.ui.SystemAccess
import app.notchclip.ui.theme.NotchClipTheme
import androidx.compose.ui.graphics.toArgb
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private var initial: AppSettings? by mutableStateOf(null)
    private var openHistory by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
        )
        val graph = (application as NotchClipApp).graph
        openHistory = intent?.action == ACTION_OPEN_HISTORY
        // Keep the splash until settings are read, so the first frame is the right screen.
        splash.setKeepOnScreenCondition { initial == null }
        lifecycleScope.launch { initial = graph.settings.current() }

        setContent {
            val start = initial ?: return@setContent
            val settings by graph.settings.settings.collectAsStateWithLifecycle()
            NotchClipTheme(settings.theme) {
                // Status and navigation bar icons follow the app's theme, not the phone's.
                val dark = app.notchclip.ui.theme.Nc.colors.isDark
                androidx.compose.runtime.LaunchedEffect(dark) {
                    val bars = if (dark) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    else SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                    enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
                    window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(
                        (if (dark) app.notchclip.ui.theme.DarkColors else app.notchclip.ui.theme.LightColors).background.toArgb(),
                    ))
                }
                AppRoot(if (start.onboardingDone) Route.Home else Route.Onboarding, openHistory)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.action == ACTION_OPEN_HISTORY) openHistory = true
    }

    override fun onStart() {
        super.onStart()
        app.notchclip.update.AppVisibility.onStart()
    }

    override fun onStop() {
        app.notchclip.update.AppVisibility.onStop()
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        // Looks for a new version at most every few hours; the download runs in the background.
        (application as NotchClipApp).graph.let { g -> g.appScope.launch { g.updates.checkIfStale() } }
        // The app is visible: a good moment to (re)start Ready mode if the user left it on.
        // Android only lets the microphone service start while the app is in the foreground.
        val graph = (application as NotchClipApp).graph
        lifecycleScope.launch {
            val s = graph.settings.current()
            graph.models.refresh()
            if (s.onboardingDone && s.readyMode && SystemAccess.hasMic(this@MainActivity) &&
                graph.models.active.value != null && !graph.controller.isServiceRunning
            ) {
                runCatching { graph.controller.startFromForeground(this@MainActivity, NotchClipService.ACTION_ARM, TriggerSource.APP) }
            }
        }
    }

    companion object {
        const val ACTION_OPEN_HISTORY = "app.notchclip.OPEN_HISTORY"
    }
}

