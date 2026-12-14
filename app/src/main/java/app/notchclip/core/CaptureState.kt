package app.notchclip.core

/** Where a capture request came from. Used for haptics, analytics-free diagnostics and UI copy. */
enum class TriggerSource { SHAKE, TILE, NOTIFICATION, OVERLAY, EDGE_BUTTON, NOTCH_TRIGGER, WIDGET, SHORTCUT, APP, ASSIST }

enum class ErrorReason {
    MIC_PERMISSION,
    MIC_UNAVAILABLE,
    MIC_BUSY,
    BACKGROUND_START_BLOCKED,
    MODEL_MISSING,
    MODEL_LOAD_FAILED,
    TRANSCRIPTION_FAILED,
    OUT_OF_MEMORY,
}

/**
 * The single authoritative capture state. Every surface (overlay, notification, tile,
 * widget, in-app screens) renders from this value.
 */
sealed interface CaptureState {
    data object Uninitialized : CaptureState
    /** No verified speech model installed yet. */
    data object ModelRequired : CaptureState
    /** Model installed, Ready mode off. Captures can still be started from the app, tile or widget. */
    data object Ready : CaptureState
    /** Ready mode on: shortcuts are live in other apps; the microphone is off. */
    data object Armed : CaptureState
    data class Starting(val source: TriggerSource) : CaptureState
    data class Recording(val source: TriggerSource, val startedAtMs: Long) : CaptureState
    data class Stopping(val recordedMs: Long) : CaptureState
    data class Transcribing(val recordedMs: Long, val progress: Float) : CaptureState
    data class Copied(val transcriptId: Long, val preview: String, val clipboardOk: Boolean) : CaptureState
    data object NoSpeech : CaptureState
    data object Cancelled : CaptureState
    data class Error(val reason: ErrorReason, val retryable: Boolean) : CaptureState
}

val CaptureState.isBusy: Boolean
    get() = this is CaptureState.Starting || this is CaptureState.Recording ||
        this is CaptureState.Stopping || this is CaptureState.Transcribing

val CaptureState.isResult: Boolean
    get() = this is CaptureState.Copied || this is CaptureState.NoSpeech ||
        this is CaptureState.Cancelled || this is CaptureState.Error

sealed interface CaptureEvent {
    data class ModelAvailability(val ready: Boolean) : CaptureEvent
    data class ArmedChanged(val armed: Boolean) : CaptureEvent
    data class StartRequested(val source: TriggerSource) : CaptureEvent
    data class StartConfirmed(val startedAtMs: Long) : CaptureEvent
    data class StartFailed(val reason: ErrorReason) : CaptureEvent
    data class StopRequested(val nowMs: Long) : CaptureEvent
    data class AudioFinished(val recordedMs: Long) : CaptureEvent
    data class Progress(val progress: Float) : CaptureEvent
    data class Succeeded(val transcriptId: Long, val preview: String, val clipboardOk: Boolean) : CaptureEvent
    data object NoSpeechDetected : CaptureEvent
    data class Failed(val reason: ErrorReason, val retryable: Boolean) : CaptureEvent
    data object CancelRequested : CaptureEvent
    data object ResultDismissed : CaptureEvent
    data object RetryRequested : CaptureEvent
    /** A request that could not start (no permission, no model). Shown briefly, then dismissed. */
    data class Rejected(val reason: ErrorReason) : CaptureEvent
    /** The user copied a ready transcript manually (fallback when automatic copy failed or is off). */
    data object ClipboardWritten : CaptureEvent
}
