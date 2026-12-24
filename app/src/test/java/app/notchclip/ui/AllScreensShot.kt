package app.notchclip.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import app.notchclip.NotchClipApp
import app.notchclip.core.ThemeMode
import app.notchclip.ui.screens.SettingsSection
import app.notchclip.ui.theme.Nc
import app.notchclip.ui.theme.NotchClipTheme
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Renders every screen in dark mode for visual review. Runs only with NC_SCREENSHOTS=1. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h852dp-xxhdpi", application = NotchClipApp::class)
class AllScreensShot {
    @get:Rule val compose = createComposeRule()

    private fun shot(name: String, theme: ThemeMode = ThemeMode.DARK, content: @Composable () -> Unit) {
        assumeTrue(System.getenv("NC_SCREENSHOTS") != null)
        compose.mainClock.autoAdvance = false
        compose.setContent {
            NotchClipTheme(theme) { Box(Modifier.fillMaxSize().background(Nc.colors.background)) { content() } }
        }
        compose.mainClock.advanceTimeBy(2000)
        compose.onRoot().captureRoboImage("build/screenshots/screen-$name.png")
    }

    @Test fun history() = shot("history") { app.notchclip.ui.screens.HistoryScreen(Navigator(Route.History)) }
    @Test fun models() = shot("models") { app.notchclip.ui.screens.ModelsScreen(onBack = null) }
    @Test fun settings() = shot("settings") { app.notchclip.ui.screens.SettingsScreen(Navigator(Route.Settings)) }
    @Test fun onboarding() = shot("onboarding") { app.notchclip.ui.screens.OnboardingScreen(onDone = {}) }
    @Test fun aboutLight() = shot("about-light", ThemeMode.LIGHT) { app.notchclip.ui.screens.SettingsSectionScreen(SettingsSection.ABOUT, Navigator(Route.Settings)) }
    @Test fun settingsLight() = shot("settings-light", ThemeMode.LIGHT) { app.notchclip.ui.screens.SettingsScreen(Navigator(Route.Settings)) }
    @Config(qualifiers = "w360dp-h640dp-xhdpi")
    @Test fun settingsSmall() = shot("settings-small") { app.notchclip.ui.screens.SettingsScreen(Navigator(Route.Settings)) }
    @Test fun about() = shot("about") { app.notchclip.ui.screens.SettingsSectionScreen(SettingsSection.ABOUT, Navigator(Route.Settings)) }
    @Test fun historyPrivacyOn() {
        val nc = androidx.test.core.app.ApplicationProvider.getApplicationContext<NotchClipApp>()
        kotlinx.coroutines.runBlocking { nc.graph.settings.update { it.copy(historyRetentionDays = 45) } }
        shot("history-privacy-on") { app.notchclip.ui.screens.SettingsSectionScreen(SettingsSection.HISTORY, Navigator(Route.Settings)) }
    }
    @Test fun historyPrivacy() = shot("history-privacy") { app.notchclip.ui.screens.SettingsSectionScreen(SettingsSection.HISTORY, Navigator(Route.Settings)) }
    @Test fun capsule() = shot("capsule") { app.notchclip.ui.screens.SettingsSectionScreen(SettingsSection.CAPSULE, Navigator(Route.Settings)) }

    @Test fun asciiPieces() = shot("ascii-pieces") {
        androidx.compose.foundation.layout.Column(Modifier.fillMaxSize(), verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center) {
            app.notchclip.ui.components.AsciiArt(listOf(
                "  .-----------.  ",
                "  |  .-----.  |  ",
                "  |  |  o  |  |  ",
                "  |  '-----'  |  ",
                "  '-----------'  ",
            ), accent = setOf('o'))
            androidx.compose.foundation.layout.Spacer(Modifier.androidxHeight())
            app.notchclip.ui.components.AsciiWave()
        }
    }
}

private fun Modifier.androidxHeight() = this.then(Modifier.height(32.dp))
