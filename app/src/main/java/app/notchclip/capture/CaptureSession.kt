package app.notchclip.capture

import android.content.Context
import app.notchclip.audio.AudioCapture
import app.notchclip.audio.AudioChunk
import app.notchclip.audio.PcmMath
import app.notchclip.audio.SpeechChunker
import app.notchclip.audio.WavFile
import app.notchclip.audio.WavWriter
import app.notchclip.core.Accuracy
import app.notchclip.model.ActiveModel
import app.notchclip.transcribe.TimedSegment
import app.notchclip.transcribe.TranscriptionException
import app.notchclip.transcribe.WhisperEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

/**
 * One recording plus its incremental transcription.
 *
 * While the microphone is open, finished ~12 s chunks (cut at pauses) are transcribed in
 * the background, so after stop only the last few seconds remain to be processed.
 * Each chunk is decoded with the tail of the previous chunk's text as prompt, which keeps
 * vocabulary, casing and punctuation consistent across boundaries.
 */
class CaptureSession(
    context: Context,
    private val engine: WhisperEngine,
    private val model: ActiveModel,
    micSource: Int,
    private val accuracy: Accuracy,
    private val scope: CoroutineScope,
    private val onLevel: (Float) -> Unit,
    private val onInterrupted: (AudioCapture.Interruption) -> Unit,
) {
    val wavFile: File = File(context.cacheDir, "capture-${System.currentTimeMillis()}.wav")
    private val wav = WavWriter(wavFile)
    private val chunker = SpeechChunker()
    private val queue = Channel<AudioChunk>(Channel.UNLIMITED)
    private val segments = ArrayList<TimedSegment>()
    private val queued = AtomicInteger(0)
    private val done = AtomicInteger(0)
    @Volatile private var failure: Throwable? = null
    @Volatile private var onProgress: ((Float) -> Unit)? = null
    private var worker: Job? = null
    private var previousText = ""

    private val capture = AudioCapture(context, micSource, object : AudioCapture.Listener {
        override fun onPcm(frame: ShortArray, count: Int) {
            wav.write(frame, count)
            for (c in chunker.append(frame, count)) {
                queued.incrementAndGet()
                queue.trySend(c)
            }
        }
        override fun onLevel(level: Float) = this@CaptureSession.onLevel(level)
        override fun onInterrupted(reason: AudioCapture.Interruption) = this@CaptureSession.onInterrupted(reason)
    })

    val recordedMs: Long get() = chunker.totalSamples * 1000 / SpeechChunker.SAMPLE_RATE

    /** Opens the microphone. Throws [app.notchclip.audio.MicUnavailableException]. */
    fun start() {
        worker = scope.launch {
            try {
                engine.preload(model.file)
                for (chunk in queue) {
                    transcribe(chunk)
                    done.incrementAndGet()
                    onProgress?.invoke(progress())
                }
            } catch (t: Throwable) {
                failure = t
                // Drain so finish() does not wait on unprocessed chunks.
                queue.cancel()
            }
        }
        try {
            capture.start()
        } catch (e: Exception) {
            worker?.cancel()
            wav.close()
            wavFile.delete()
            throw e
        }
    }

    private fun progress(): Float {
        val q = queued.get()
        return if (q == 0) 0f else done.get().toFloat() / q
    }

    private suspend fun transcribe(chunk: AudioChunk) {
        val pcm = PcmMath.toWhisperFloat(chunk.samples)
        val prompt = previousText.takeLast(PROMPT_CHARS).let { p ->
            // Start the prompt at a word boundary.
            val i = p.indexOf(' ')
            if (p.length == PROMPT_CHARS && i in 0..40) p.substring(i + 1) else p
        }.ifBlank { null }
        val beam = if (accuracy == Accuracy.BEST) 5 else 1
        val out = engine.transcribe(model.file, pcm, beam, prompt, useVad = true)
        val offsetMs = chunk.startSample * 1000 / SpeechChunker.SAMPLE_RATE
        val list = out.map { TimedSegment(offsetMs + it.startMs, offsetMs + it.endMs, it.text, it.noSpeechProb) }
        synchronized(segments) { segments += list }
        val text = list.joinToString(" ") { it.text.trim() }
        if (text.isNotBlank()) previousText = (previousText + " " + text).takeLast(PROMPT_CHARS * 2)
    }

    /**
     * Stops the microphone (released immediately), transcribes what is left and returns
     * every segment in order. [onAudioStopped] fires as soon as the mic is released.
     */
    suspend fun finish(onAudioStopped: (Long) -> Unit, progress: (Float) -> Unit): List<TimedSegment> {
        capture.stop()
        chunker.flush()?.let {
            queued.incrementAndGet()
            queue.trySend(it)
        }
        queue.close()
        wav.close()
        onAudioStopped(recordedMs)
        onProgress = progress
        progress(progress())
        // Safety net: transcription after stop never runs longer than this. Each native call
        // also has its own time limit; this covers everything else.
        val limitMs = FINISH_BASE_MS + recordedMs / 2
        val finished = withTimeoutOrNull(limitMs) { worker?.join() } != null
        if (!finished) {
            queue.cancel()
            engine.abort()
            worker?.cancelAndJoin()
        }
        val result = synchronized(segments) { segments.sortedBy { it.startMs } }
        // After a time-out, deliver what was finished rather than nothing.
        if (!finished && result.isNotEmpty()) return result
        failure?.let { throw it }
        if (!finished) throw TranscriptionException("transcription took too long")
        return result
    }

    /** Stops everything and deletes the temporary audio. */
    fun cancel() {
        capture.stop()
        queue.close()
        engine.abort()
        worker?.cancel()
        wav.close()
        wavFile.delete()
    }

    companion object {
        private const val PROMPT_CHARS = 220
        private const val FINISH_BASE_MS = 45_000L

        /** Re-transcribes a saved recording (retry after a failure). */
        suspend fun transcribeFile(
            engine: WhisperEngine,
            model: ActiveModel,
            wav: File,
            accuracy: Accuracy,
            progress: (Float) -> Unit,
        ): List<TimedSegment> {
            val pcm = WavFile.readPcm(wav)
            val chunker = SpeechChunker()
            val chunks = ArrayList<AudioChunk>()
            var i = 0
            while (i < pcm.size) {
                val n = minOf(SpeechChunker.FRAME, pcm.size - i)
                chunks += chunker.append(pcm.copyOfRange(i, i + n), n)
                i += n
            }
            chunker.flush()?.let { chunks += it }
            val beam = if (accuracy == Accuracy.BEST) 5 else 1
            val result = ArrayList<TimedSegment>()
            var prev = ""
            for ((k, c) in chunks.withIndex()) {
                val out = engine.transcribe(model.file, PcmMath.toWhisperFloat(c.samples), beam, prev.takeLast(PROMPT_CHARS).ifBlank { null }, true)
                val offset = c.startSample * 1000 / SpeechChunker.SAMPLE_RATE
                out.forEach { result += TimedSegment(offset + it.startMs, offset + it.endMs, it.text, it.noSpeechProb) }
                prev += " " + out.joinToString(" ") { it.text.trim() }
                progress((k + 1f) / chunks.size)
            }
            return result
        }
    }
}
