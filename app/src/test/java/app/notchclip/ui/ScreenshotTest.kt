package app.notchclip.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.notchclip.core.ThemeMode
import app.notchclip.ui.components.NavItem
import app.notchclip.ui.components.NcIcons
import app.notchclip.ui.components.PillNavBar
import app.notchclip.ui.theme.Nc
import app.notchclip.ui.theme.NotchClipTheme
import app.notchclip.ui.theme.Space
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Renders the bottom bar for visual review. Runs only with NC_SCREENSHOTS=1. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h320dp-xxhdpi", application = android.app.Application::class)
class ScreenshotTest {
    private val items = listOf(
        NavItem("Transcribe", NcIcons.Mic),
        NavItem("History", NcIcons.History),
        NavItem("Model", NcIcons.Model),
        NavItem("Settings", NcIcons.Settings),
    )

    @Composable
    private fun Frame(theme: ThemeMode, selected: Int) {
        NotchClipTheme(theme) {
            Box(Modifier.fillMaxSize().background(Nc.colors.background)) {
                Column(Modifier.padding(Space.page)) {
                    Text("Last transcript", style = Nc.type.label, color = Nc.colors.inkSecondary)
                    Text(
                        "And so my fellow Americans, ask not what your country can do for you, ask what you can do for your country.",
                        style = Nc.type.reading, color = Nc.colors.ink, modifier = Modifier.padding(top = Space.s),
                    )
                }
                PillNavBar(items, selected, {}, Modifier.align(Alignment.BottomCenter).padding(start = Space.page, end = Space.page, bottom = Space.m))
            }
        }
    }

    private fun shot(name: String, theme: ThemeMode, selected: Int) {
        assumeTrue(System.getenv("NC_SCREENSHOTS") != null)
        captureRoboImage("build/screenshots/$name.png") { Frame(theme, selected) }
    }

    @Test fun lightTranscribe() = shot("navbar-light-transcribe", ThemeMode.LIGHT, 0)
    @Test fun lightHistory() = shot("navbar-light-history", ThemeMode.LIGHT, 1)
    @Test fun darkModel() = shot("navbar-dark-model", ThemeMode.DARK, 2)
    @Test fun darkSettings() = shot("navbar-dark-settings", ThemeMode.DARK, 3)
}
