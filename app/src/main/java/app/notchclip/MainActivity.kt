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
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private var initial: AppSettings? by mutableStateOf(null)
    private var pendingRoute by mutableStateOf<Route?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
        )
        val graph = (application as NotchClipApp).graph
        pendingRoute = routeFor(intent)
        // Keep the splash until settings are read, so the first frame is the right screen.
        splash.setKeepOnScreenCondition { initial == null }
        lifecycleScope.launch { initial = graph.settings.current() }

        setContent {
            val start = initial ?: return@setContent
            val settings by graph.settings.settings.collectAsStateWithLifecycle()
            NotchClipTheme(settings.theme) {
                AppRoot(if (start.onboardingDone) Route.Home else Route.Onboarding, pendingRoute) { pendingRoute = null }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        routeFor(intent)?.let { pendingRoute = it }
    }

    override fun onResume() {
        super.onResume()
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

    private fun routeFor(i: Intent?): Route? = when (i?.action) {
        ACTION_OPEN_HISTORY -> Route.History
        ACTION_OPEN_SCREEN_TEXT -> Route.Section(app.notchclip.ui.screens.SettingsSection.SCREEN_TEXT)
        ACTION_OPEN_LANGUAGE_PACKS -> Route.LanguagePacks
        else -> null
    }

    companion object {
        const val ACTION_OPEN_HISTORY = "app.notchclip.OPEN_HISTORY"
        const val ACTION_OPEN_SCREEN_TEXT = "app.notchclip.OPEN_SCREEN_TEXT"
        const val ACTION_OPEN_LANGUAGE_PACKS = "app.notchclip.OPEN_LANGUAGE_PACKS"
    }
}

