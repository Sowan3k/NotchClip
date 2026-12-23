package app.notchclip.capture

import android.Manifest
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import app.notchclip.MainActivity
import app.notchclip.NotchClipApp
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

/**
 * After Android closes NotchClip in the background, the next tile, widget, shortcut or assistant
 * start launches a fresh process. The model is on the phone, but the startup scan may not have
 * found it yet. Starting must still record, not open the app with "finish setup".
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = NotchClipApp::class)
class ColdStartTest {
    private val app = ApplicationProvider.getApplicationContext<NotchClipApp>()

    @Test fun shortcutOnAColdStartRecordsInsteadOfOpeningTheApp() {
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS)
        runBlocking { app.graph.settings.update { it.copy(onboardingDone = true) } }
        // Let the startup scan finish (it finds nothing), then the model "appears": exactly the
        // state of a fresh process whose scan hasn't caught up.
        val deadline = System.currentTimeMillis() + 5_000
        while (app.graph.models.states.value.isEmpty() && System.currentTimeMillis() < deadline) Thread.sleep(10)
        File(app.graph.models.dir, "custom-model.bin").writeBytes(ByteArray(2048))
        assertNull(app.graph.models.active.value)

        val launch = Intent(app, TrampolineActivity::class.java).setAction(TrampolineActivity.ACTION_TOGGLE)
        val activity = Robolectric.buildActivity(TrampolineActivity::class.java, launch).create().get()

        val opened = shadowOf(activity).nextStartedActivity
        assertEquals("opened ${opened?.component?.className} instead of recording", null, opened?.component?.className)
        val started = shadowOf(app).nextStartedService
        assertEquals(NotchClipService::class.java.name, started?.component?.className)
        assertEquals(NotchClipService.ACTION_TOGGLE, started?.action)
    }
}
