package app.notchclip.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import app.notchclip.NotchClipApp
import app.notchclip.core.ThemeMode
import app.notchclip.ui.components.AsciiField
import app.notchclip.ui.components.AsciiMode
import app.notchclip.ui.components.RecordButton
import app.notchclip.ui.components.RecordButtonState
import app.notchclip.ui.components.asciiKnob
import app.notchclip.ui.components.asciiQuiet
import app.notchclip.ui.components.rememberAsciiAnchors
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

/** Renders the record area over the ASCII field, and the real home screen. Runs only with NC_SCREENSHOTS=1. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h852dp-xxhdpi", application = NotchClipApp::class)
class HomeLookShot {
    @get:Rule val compose = createComposeRule()

    private fun hero(name: String, theme: ThemeMode, mode: AsciiMode, btn: RecordButtonState, caption: String, ms: Long, level: Float = 0f) {
        assumeTrue(System.getenv("NC_SCREENSHOTS") != null)
        compose.mainClock.autoAdvance = false
        compose.setContent {
            NotchClipTheme(theme) {
                val a = rememberAsciiAnchors()
                Box(Modifier.fillMaxWidth().background(Nc.colors.background)) {
                    AsciiField(mode, a, level = { level }, modifier = Modifier.matchParentSize())
                    Column(Modifier.fillMaxWidth()) {
                        Text("NotchClip", style = Nc.type.heading, color = Nc.colors.ink, modifier = Modifier.padding(start = 54.dp, top = 20.dp, bottom = 12.dp).asciiQuiet(a, "t"))
                        Text("Ready · shake to record", style = Nc.type.caption, color = Nc.colors.inkSecondary, modifier = Modifier.padding(start = 36.dp, top = 12.dp, bottom = 12.dp).asciiQuiet(a, "s"))
                    Column(Modifier.fillMaxWidth().padding(top = 36.dp, bottom = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        RecordButton(btn, {}, Modifier.asciiKnob(a), size = 96.dp, level = level)
                        Spacer(Modifier.height(16.dp))
                        Text(caption, style = Nc.type.caption, color = Nc.colors.inkTertiary, modifier = Modifier.padding(vertical = 13.dp).asciiQuiet(a, "c"))
                    }
                    }
                }
            }
        }
        compose.mainClock.advanceTimeBy(ms)
        compose.onRoot().captureRoboImage("build/screenshots/$name.png")
    }

    @Test fun idleDark() = hero("hero-idle-dark", ThemeMode.DARK, AsciiMode.Idle, RecordButtonState.Idle, "Tap to record here, or use Ready mode anywhere", 2400)
    @Test fun idleLight() = hero("hero-idle-light", ThemeMode.LIGHT, AsciiMode.Idle, RecordButtonState.Idle, "Tap to record here, or use Ready mode anywhere", 2400)
    @Test fun recordingDark() = hero("hero-recording-dark", ThemeMode.DARK, AsciiMode.Recording, RecordButtonState.Recording, "0:07", 2400, level = 0.7f)
    @Test fun workingDark() = hero("hero-working-dark", ThemeMode.DARK, AsciiMode.Working, RecordButtonState.Working, "Transcribing 42%", 2400)
    @Test fun bootDark() = hero("hero-boot-dark", ThemeMode.DARK, AsciiMode.Idle, RecordButtonState.Idle, "Tap to record here, or use Ready mode anywhere", 330)

    @Test fun homeScreenDark() {
        assumeTrue(System.getenv("NC_SCREENSHOTS") != null)
        compose.mainClock.autoAdvance = false
        compose.setContent {
            NotchClipTheme(ThemeMode.DARK) {
                Box(Modifier.fillMaxSize().background(Nc.colors.background)) { app.notchclip.ui.screens.HomeScreen(Navigator(Route.Home)) }
            }
        }
        compose.mainClock.advanceTimeBy(2400)
        compose.onRoot().captureRoboImage("build/screenshots/home-dark.png")
    }

    @Test fun updatesSettingsDark() {
        assumeTrue(System.getenv("NC_SCREENSHOTS") != null)
        compose.mainClock.autoAdvance = false
        compose.setContent {
            NotchClipTheme(ThemeMode.DARK) {
                Box(Modifier.fillMaxSize().background(Nc.colors.background)) {
                    app.notchclip.ui.screens.SettingsSectionScreen(app.notchclip.ui.screens.SettingsSection.UPDATES, Navigator(Route.Settings))
                }
            }
        }
        compose.mainClock.advanceTimeBy(1500)
        compose.onRoot().captureRoboImage("build/screenshots/settings-updates-dark.png")
    }
}
