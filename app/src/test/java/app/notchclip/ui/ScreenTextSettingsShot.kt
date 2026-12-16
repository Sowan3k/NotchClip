package app.notchclip.ui

import android.content.ComponentName
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.core.app.ApplicationProvider
import app.notchclip.NotchClipApp
import app.notchclip.core.AppSettings
import app.notchclip.core.ThemeMode
import app.notchclip.screentext.ScreenTextService
import app.notchclip.ui.screens.ScreenTextSection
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
import org.robolectric.util.ReflectionHelpers

/** Renders Screen text settings when Android lists the service as on but isn't running it (HyperOS). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h1100dp-xxhdpi", application = NotchClipApp::class)
class ScreenTextSettingsShot {
    @get:Rule val compose = createComposeRule()

    @Test fun stoppedOnXiaomi() {
        assumeTrue(System.getenv("NC_SCREENSHOTS") != null)
        val ctx = ApplicationProvider.getApplicationContext<NotchClipApp>()
        com.google.mlkit.common.sdkinternal.MlKitContext.initializeIfNeeded(ctx)
        ReflectionHelpers.setStaticField(Build::class.java, "MANUFACTURER", "Xiaomi")
        Settings.Secure.putString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
            ComponentName(ctx, ScreenTextService::class.java).flattenToString())
        compose.mainClock.autoAdvance = false
        compose.setContent {
            NotchClipTheme(ThemeMode.LIGHT) {
                Column(Modifier.fillMaxSize().background(Nc.colors.background).verticalScroll(rememberScrollState())) {
                    ScreenTextSection(AppSettings(), {}, Navigator(Route.Settings))
                }
            }
        }
        compose.mainClock.advanceTimeBy(3000)
        compose.onRoot().captureRoboImage("build/screenshots/screentext-settings-stopped.png")
    }
}
