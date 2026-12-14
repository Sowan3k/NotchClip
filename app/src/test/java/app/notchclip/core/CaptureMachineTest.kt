package app.notchclip.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptureMachineTest {
    private fun ready() = CaptureMachine().apply { dispatch(CaptureEvent.ModelAvailability(true)) }

    @Test fun startsUninitialisedThenModelRequired() {
        val m = CaptureMachine()
        assertTrue(m.state.value is CaptureState.Uninitialized)
        m.dispatch(CaptureEvent.ModelAvailability(false))
        assertTrue(m.state.value is CaptureState.ModelRequired)
        assertFalse(m.dispatch(CaptureEvent.StartRequested(TriggerSource.SHAKE)))
    }

    @Test fun fullHappyPath() {
        val m = ready()
        m.dispatch(CaptureEvent.ArmedChanged(true))
        assertTrue(m.state.value is CaptureState.Armed)
        assertTrue(m.dispatch(CaptureEvent.StartRequested(TriggerSource.SHAKE)))
        assertTrue(m.dispatch(CaptureEvent.StartConfirmed(1000)))
        assertTrue(m.state.value is CaptureState.Recording)
        assertTrue(m.dispatch(CaptureEvent.StopRequested(4000)))
        assertEquals(3000L, (m.state.value as CaptureState.Stopping).recordedMs)
        m.dispatch(CaptureEvent.AudioFinished(3000))
        m.dispatch(CaptureEvent.Progress(0.5f))
        assertEquals(0.5f, (m.state.value as CaptureState.Transcribing).progress)
        m.dispatch(CaptureEvent.Succeeded(7, "hello", true))
        assertTrue(m.state.value is CaptureState.Copied)
        m.dispatch(CaptureEvent.ResultDismissed)
        assertTrue(m.state.value is CaptureState.Armed)
    }

    @Test fun doubleStartIsIgnored() {
        val m = ready()
        m.dispatch(CaptureEvent.StartRequested(TriggerSource.TILE))
        m.dispatch(CaptureEvent.StartConfirmed(0))
        assertFalse(m.dispatch(CaptureEvent.StartRequested(TriggerSource.SHAKE)))
        assertTrue(m.state.value is CaptureState.Recording)
    }

    @Test fun stopWhileStartingCancels() {
        val m = ready()
        m.dispatch(CaptureEvent.StartRequested(TriggerSource.TILE))
        m.dispatch(CaptureEvent.StopRequested(10))
        assertTrue(m.state.value is CaptureState.Cancelled)
    }

    @Test fun failureThenRetry() {
        val m = ready()
        m.dispatch(CaptureEvent.StartRequested(TriggerSource.TILE))
        m.dispatch(CaptureEvent.StartConfirmed(0))
        m.dispatch(CaptureEvent.StopRequested(100))
        m.dispatch(CaptureEvent.AudioFinished(100))
        m.dispatch(CaptureEvent.Failed(ErrorReason.TRANSCRIPTION_FAILED, retryable = true))
        assertTrue(m.state.value is CaptureState.Error)
        assertTrue(m.dispatch(CaptureEvent.RetryRequested))
        assertTrue(m.state.value is CaptureState.Transcribing)
    }

    @Test fun modelRemovedDuringRecordingDoesNotInterrupt() {
        val m = ready()
        m.dispatch(CaptureEvent.StartRequested(TriggerSource.TILE))
        m.dispatch(CaptureEvent.StartConfirmed(0))
        m.dispatch(CaptureEvent.ModelAvailability(false))
        assertTrue(m.state.value is CaptureState.Recording)
    }

    @Test fun clipboardFallbackBecomesCopied() {
        val m = ready()
        m.dispatch(CaptureEvent.StartRequested(TriggerSource.TILE)); m.dispatch(CaptureEvent.StartConfirmed(0))
        m.dispatch(CaptureEvent.StopRequested(10)); m.dispatch(CaptureEvent.AudioFinished(10))
        m.dispatch(CaptureEvent.Succeeded(1, "x", clipboardOk = false))
        assertFalse((m.state.value as CaptureState.Copied).clipboardOk)
        m.dispatch(CaptureEvent.ClipboardWritten)
        assertTrue((m.state.value as CaptureState.Copied).clipboardOk)
    }
}
