package app.notchclip.overlay

import android.os.Looper
import android.os.SystemClock
import android.view.WindowManager
import androidx.test.core.app.ApplicationProvider
import app.notchclip.NotchClipApp
import app.notchclip.core.AppSettings
import app.notchclip.core.CaptureState
import app.notchclip.core.TriggerSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowSettings
import org.robolectric.shadows.ShadowWindowManagerImpl
import java.time.Duration

/** The capsule near the camera: shown while recording, and a clear reason when it can't be. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], application = NotchClipApp::class)
class CapsuleTest {
    private val ctx = ApplicationProvider.getApplicationContext<NotchClipApp>()
    private var taps = 0
    private val noop = object : OverlayManager.Actions {
        override fun onCapsuleTap() { taps++ }
        override fun onCapsuleCancel() = Unit
        override fun onCapsuleStop() = Unit
        override fun onTrigger(source: TriggerSource) = Unit
        override fun onEdgeMoved(yFraction: Float) = Unit
        override fun onEdgeHidden() = Unit
    }

    private fun windows(): List<android.view.View> =
        Shadow.extract<ShadowWindowManagerImpl>(ctx.getSystemService(WindowManager::class.java)).views

    private fun capsuleWindows(): Int = windows().count {
        (it.layoutParams as? WindowManager.LayoutParams)?.title == "NotchClip capsule"
    }

    private fun manager() = OverlayManager(ctx, ctx.graph, noop).also { it.applySettings(AppSettings()) }

    @Test fun recordingShowsTheCapsule() {
        ShadowSettings.setCanDrawOverlays(true)
        val m = manager()
        m.render(CaptureState.Recording(TriggerSource.APP, SystemClock.elapsedRealtime()), 0.4f)
        assertEquals(1, capsuleWindows())
        assertEquals(CapsuleHealth.Problem.NONE, CapsuleHealth.problem.value)
        m.removeAll()
    }

    @Test fun missingPermissionIsReportedNotSilent() {
        ShadowSettings.setCanDrawOverlays(false)
        val m = manager()
        m.render(CaptureState.Recording(TriggerSource.APP, SystemClock.elapsedRealtime()), 0.4f)
        assertEquals(0, capsuleWindows())
        assertEquals(CapsuleHealth.Problem.NO_PERMISSION, CapsuleHealth.problem.value)
        assertEquals(CapsuleHealth.Problem.NO_PERMISSION, m.preview())
    }

    @Test fun testButtonShowsTheCapsuleThenHidesIt() {
        ShadowSettings.setCanDrawOverlays(true)
        val m = manager()
        assertEquals(CapsuleHealth.Problem.NONE, m.preview())
        assertEquals(1, capsuleWindows())
        val p = windows().first().layoutParams as WindowManager.LayoutParams
        assertTrue("preview must not catch touches", p.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE != 0)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(6))
        m.removeAll()
        assertEquals(0, capsuleWindows())
    }

    /** Tapping the capsule during a recording reaches the service's stop-and-copy action. */
    @Test fun tappingTheCapsuleStopsTheRecording() {
        ShadowSettings.setCanDrawOverlays(true)
        val m = manager()
        m.render(CaptureState.Recording(TriggerSource.APP, SystemClock.elapsedRealtime()), 0.4f)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(800))
        val v = windows().first { (it.layoutParams as WindowManager.LayoutParams).title == "NotchClip capsule" }
        val p = v.layoutParams as WindowManager.LayoutParams
        assertTrue("capsule must take touches while recording", p.flags and WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE == 0)
        v.measure(android.view.View.MeasureSpec.makeMeasureSpec(p.width, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(p.height, android.view.View.MeasureSpec.EXACTLY))
        v.layout(0, 0, p.width, p.height)
        val x = p.width / 2f; val y = p.height / 2f
        val t = SystemClock.uptimeMillis()
        v.dispatchTouchEvent(android.view.MotionEvent.obtain(t, t, android.view.MotionEvent.ACTION_DOWN, x, y, 0))
        v.dispatchTouchEvent(android.view.MotionEvent.obtain(t, t + 60, android.view.MotionEvent.ACTION_UP, x, y, 0))
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(500))
        assertEquals(1, taps)
        m.removeAll()
    }

    /** If the capsule couldn't appear when recording began, it must still appear once it can. */
    @Test fun capsuleRetriesDuringTheSameRecording() {
        val m = manager()
        val rec = CaptureState.Recording(TriggerSource.APP, SystemClock.elapsedRealtime())
        ShadowSettings.setCanDrawOverlays(false)
        m.render(rec, 0.3f)
        assertEquals(0, capsuleWindows())
        ShadowSettings.setCanDrawOverlays(true)
        m.render(rec, 0.4f) // the next level update while still recording
        assertEquals(1, capsuleWindows())
        m.removeAll()
    }

    /** Placed by absolute position: Android must not shift it for system bars. */
    @Test fun capsuleIgnoresSystemBarInsets() {
        ShadowSettings.setCanDrawOverlays(true)
        val m = manager()
        m.render(CaptureState.Recording(TriggerSource.APP, SystemClock.elapsedRealtime()), 0.4f)
        val p = windows().first().layoutParams as WindowManager.LayoutParams
        assertEquals(0, p.fitInsetsTypes)
        m.removeAll()
    }
}
