package app.notchclip.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.hasSetTextAction
import app.notchclip.NotchClipApp
import app.notchclip.core.ThemeMode
import app.notchclip.ui.screens.HistoryScreen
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

/** History with no transcripts, and a search with no matches. Runs only with NC_SCREENSHOTS=1. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h852dp-xxhdpi", application = NotchClipApp::class)
class HistoryArtShot {
    @get:Rule val compose = createComposeRule()

    private fun show(theme: ThemeMode) {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            NotchClipTheme(theme) { Box(Modifier.fillMaxSize().background(Nc.colors.background)) { HistoryScreen(Navigator(Route.History)) } }
        }
    }

    // Room loads on a background thread: let real time pass while advancing the clock.
    private fun settle(ms: Long) {
        var left = ms
        while (left > 0) { compose.mainClock.advanceTimeBy(100); Thread.sleep(20); left -= 100 }
    }

    @Test fun emptyDark() {
        assumeTrue(System.getenv("NC_SCREENSHOTS") != null)
        show(ThemeMode.DARK); settle(2500)
        compose.onNodeWithText("Nothing here yet").assertExists()
        compose.onRoot().captureRoboImage("build/screenshots/history-empty-dark.png")
    }

    @Test fun emptyLight() {
        assumeTrue(System.getenv("NC_SCREENSHOTS") != null)
        show(ThemeMode.LIGHT); settle(2500)
        compose.onRoot().captureRoboImage("build/screenshots/history-empty-light.png")
    }

    @Test fun noMatchesDark() {
        assumeTrue(System.getenv("NC_SCREENSHOTS") != null)
        show(ThemeMode.DARK); settle(1000)
        compose.onAllNodes(hasSetTextAction())[0].performTextInput("pizza")
        settle(2500)
        compose.onNodeWithText("No matches").assertExists()
        compose.onRoot().captureRoboImage("build/screenshots/history-nomatch-dark.png")
    }
}
