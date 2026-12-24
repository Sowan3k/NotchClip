package app.notchclip.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import app.notchclip.NotchClipApp
import app.notchclip.core.ThemeMode
import app.notchclip.ui.screens.OnboardingScreen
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

/** Renders every onboarding step with its ASCII art. Runs only with NC_SCREENSHOTS=1. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h852dp-xxhdpi", application = NotchClipApp::class)
class OnboardingArtShot {
    @get:Rule val compose = createComposeRule()

    private fun shot(name: String, step: Int, theme: ThemeMode = ThemeMode.DARK) {
        assumeTrue(System.getenv("NC_SCREENSHOTS") != null)
        compose.mainClock.autoAdvance = false
        compose.setContent {
            NotchClipTheme(theme) {
                Box(Modifier.fillMaxSize().background(Nc.colors.background)) { OnboardingScreen(onDone = {}, initialStep = step) }
            }
        }
        compose.mainClock.advanceTimeBy(2500)
        compose.onRoot().captureRoboImage("build/screenshots/onboarding-$name.png")
    }

    @Test fun welcome() = shot("1-welcome", 0)
    @Test fun model() = shot("2-model", 1)
    @Test fun permissions() = shot("3-permissions", 2)
    @Test fun shortcuts() = shot("4-shortcuts", 3)
    @Test fun tryIt() = shot("5-try", 4)
    @Test fun welcomeLight() = shot("1-welcome-light", 0, ThemeMode.LIGHT)

    @Config(qualifiers = "w360dp-h640dp-xhdpi")
    @Test fun welcomeSmall() = shot("1-welcome-small", 0)

    @Config(qualifiers = "w360dp-h640dp-xhdpi")
    @Test fun permissionsSmall() = shot("3-permissions-small", 2)
}
