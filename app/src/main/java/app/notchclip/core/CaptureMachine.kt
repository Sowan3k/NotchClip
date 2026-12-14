package app.notchclip.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Pure state machine for a capture session.
 *
 * Rules that matter for reliability:
 *  - Only one session can exist: a start request is accepted only from an idle state.
 *  - Repeated or late events (a second shake, a stale notification action) are rejected
 *    instead of producing a second recording.
 *  - Result states (Copied, NoSpeech, Cancelled, Error) stay until dismissed so every
 *    surface can show them, but a new capture may start from them immediately.
 */
class CaptureMachine(initial: CaptureState = CaptureState.Uninitialized) {

    data class Context(val modelReady: Boolean = false, val armed: Boolean = false, val initialized: Boolean = false)

    private val _state = MutableStateFlow(initial)
    val state: StateFlow<CaptureState> = _state.asStateFlow()

    var context: Context = Context()
        private set

    /** Applies [event]. Returns true when the event caused a transition. Thread-safe. */
    @Synchronized
    fun dispatch(event: CaptureEvent): Boolean {
        val (nextCtx, next) = transition(_state.value, context, event)
        context = nextCtx
        if (next == null) return false
        _state.value = next
        return true
    }

    companion object {
        fun base(ctx: Context): CaptureState = when {
            !ctx.initialized -> CaptureState.Uninitialized
            !ctx.modelReady -> CaptureState.ModelRequired
            ctx.armed -> CaptureState.Armed
            else -> CaptureState.Ready
        }

        private fun isIdle(s: CaptureState) = !s.isBusy

        private fun isBaseState(s: CaptureState) = s is CaptureState.Uninitialized ||
            s is CaptureState.ModelRequired || s is CaptureState.Ready || s is CaptureState.Armed

        /**
         * Returns the new context and the new state, or null state if the event is rejected
         * (context updates are still kept).
         */
        fun transition(state: CaptureState, ctx: Context, event: CaptureEvent): Pair<Context, CaptureState?> {
            return when (event) {
                is CaptureEvent.ModelAvailability -> {
                    val c = ctx.copy(modelReady = event.ready, initialized = true)
                    c to if (isBaseState(state) || (isIdle(state) && !event.ready)) base(c).takeIf { it != state } else null
                }
                is CaptureEvent.ArmedChanged -> {
                    val c = ctx.copy(armed = event.armed)
                    c to if (isBaseState(state)) base(c).takeIf { it != state } else null
                }
                is CaptureEvent.StartRequested ->
                    ctx to if (isIdle(state) && ctx.modelReady) CaptureState.Starting(event.source) else null
                is CaptureEvent.StartConfirmed ->
                    ctx to (state as? CaptureState.Starting)?.let { CaptureState.Recording(it.source, event.startedAtMs) }
                is CaptureEvent.StartFailed ->
                    ctx to if (state is CaptureState.Starting) CaptureState.Error(event.reason, retryable = false) else null
                is CaptureEvent.StopRequested -> ctx to when (state) {
                    is CaptureState.Recording -> CaptureState.Stopping((event.nowMs - state.startedAtMs).coerceAtLeast(0))
                    is CaptureState.Starting -> CaptureState.Cancelled
                    else -> null
                }
                is CaptureEvent.AudioFinished ->
                    ctx to if (state is CaptureState.Stopping) CaptureState.Transcribing(event.recordedMs, 0f) else null
                is CaptureEvent.Progress ->
                    ctx to (state as? CaptureState.Transcribing)?.copy(progress = event.progress.coerceIn(0f, 1f))
                is CaptureEvent.Succeeded ->
                    ctx to if (state is CaptureState.Transcribing || state is CaptureState.Stopping)
                        CaptureState.Copied(event.transcriptId, event.preview, event.clipboardOk) else null
                is CaptureEvent.NoSpeechDetected ->
                    ctx to if (state is CaptureState.Transcribing || state is CaptureState.Stopping) CaptureState.NoSpeech else null
                is CaptureEvent.Failed ->
                    ctx to if (state.isBusy) CaptureState.Error(event.reason, event.retryable) else null
                is CaptureEvent.CancelRequested ->
                    ctx to if (state.isBusy) CaptureState.Cancelled else null
                is CaptureEvent.ResultDismissed ->
                    ctx to if (state.isResult) base(ctx) else null
                is CaptureEvent.Rejected ->
                    ctx to if (isIdle(state)) CaptureState.Error(event.reason, retryable = false) else null
                is CaptureEvent.ClipboardWritten ->
                    ctx to (state as? CaptureState.Copied)?.takeIf { !it.clipboardOk }?.copy(clipboardOk = true)
                is CaptureEvent.RetryRequested ->
                    ctx to if (state is CaptureState.Error && state.retryable && ctx.modelReady) CaptureState.Transcribing(0, 0f) else null
            }
        }
    }
}
