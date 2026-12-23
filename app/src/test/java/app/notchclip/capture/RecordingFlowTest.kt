package app.notchclip.capture

import android.Manifest
import android.content.Intent
import android.os.Looper
import android.view.View
import android.view.WindowManager
import androidx.test.core.app.ApplicationProvider
import app.notchclip.NotchClipApp
import app.notchclip.core.CaptureState
import app.notchclip.core.TriggerSource
import app.notchclip.overlay.CapsuleHealth
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowSettings
import org.robolectric.shadows.ShadowWindowManagerImpl
import java.io.File
import java.time.Duration

/**
 * The whole path a recording takes, through the real NotchClipService: start it the way the
 * record button, tile and shake do, then check what appears on screen while it records.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = NotchClipApp::class)
class RecordingFlowTest {
    private val app = ApplicationProvider.getApplicationContext<NotchClipApp>()

    @Before fun setUp() {
        shadowOf(app).grantPermissions(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS)
        // A model file must exist, or NotchClip refuses to record ("finish setup").
        File(app.graph.models.dir, "custom-model.bin").writeBytes(ByteArray(2048))
        runBlocking {
            app.graph.settings.update { it.copy(onboardingDone = true) }
            app.graph.models.refresh()
        }
        assertNotNull("test model not picked up", app.graph.models.active.value)
    }

    private fun windows(): List<View> = Shadow.extract<ShadowWindowManagerImpl>(app.getSystemService(WindowManager::class.java)).views
    private fun capsule(): View? = windows().firstOrNull { (it.layoutParams as? WindowManager.LayoutParams)?.title == "NotchClip capsule" }

    private fun waitFor(what: String, ms: Long = 5_000, ok: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (System.currentTimeMillis() < end) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
            if (ok()) return
            Thread.sleep(20)
        }
        throw AssertionError("timed out waiting for $what; state=${app.graph.controller.state.value}")
    }

    private fun startService(): NotchClipService {
        val intent = Intent(app, NotchClipService::class.java)
            .setAction(NotchClipService.ACTION_TOGGLE)
            .putExtra(NotchClipService.EXTRA_SOURCE, TriggerSource.APP.name)
        val c = Robolectric.buildService(NotchClipService::class.java, intent).create()
        c.startCommand(0, 1)
        return c.get()
    }

    @Test fun startingARecordingShowsTheCapsuleAndTheNotification() {
        ShadowSettings.setCanDrawOverlays(true)
        val service = startService()
        waitFor("recording to start") { app.graph.controller.state.value is CaptureState.Recording }

        // The foreground notification with Stop is up.
        val n = shadowOf(service).lastForegroundNotification
        assertNotNull("no recording notification", n)

        // The capsule near the camera is on screen and takes touches.
        waitFor("capsule window") { capsule() != null }
        val p = capsule()!!.layoutParams as WindowManager.LayoutParams
        assertEquals(0, p.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE)
        assertTrue("capsule has no size", p.width > 0 && p.height > 0)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(1500))
        assertEquals(CapsuleHealth.Problem.NONE, CapsuleHealth.problem.value)

        // Stopping from the capsule ends the recording.
        app.graph.controller.stop()
        waitFor("recording to stop") { app.graph.controller.state.value !is CaptureState.Recording }
        service.onDestroy()
    }

    @Test fun withoutOverlayPermissionTheNotificationStillShowsAndTheAppSaysWhy() {
        ShadowSettings.setCanDrawOverlays(false)
        val service = startService()
        waitFor("recording to start") { app.graph.controller.state.value is CaptureState.Recording }
        assertNotNull("no recording notification", shadowOf(service).lastForegroundNotification)
        assertEquals(null, capsule())
        assertEquals(CapsuleHealth.Problem.NO_PERMISSION, CapsuleHealth.problem.value)
        app.graph.controller.stop()
        waitFor("recording to stop") { app.graph.controller.state.value !is CaptureState.Recording }
        service.onDestroy()
    }
}
