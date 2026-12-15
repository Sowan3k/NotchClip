package app.notchclip.transcribe

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.Executors

class ModelLoadException(msg: String) : Exception(msg)

/**
 * Owns the whisper.cpp context. All native calls run on one dedicated thread, so the
 * context is never used concurrently. The model is loaded when a capture starts (in
 * parallel with recording) and released after a period of inactivity to give memory back.
 */
class WhisperEngine(private val context: Context, private val scope: CoroutineScope) {
    val dispatcher = Executors.newSingleThreadExecutor { r -> Thread(r, "NotchClipWhisper") }.asCoroutineDispatcher()
    private var handle = 0L
    private var loadedPath: String? = null
    private var idleJob: Job? = null
    @Volatile private var currentHandle = 0L

    val vadModel: File by lazy { ensureVadModel() }

    /** Loads [model] if needed. Must be called from [dispatcher]. */
    private fun ensureLoadedLocked(model: File) {
        WhisperNative.ensureLoaded(context.applicationInfo.nativeLibraryDir)
        if (handle != 0L && loadedPath == model.absolutePath) return
        if (handle != 0L) {
            WhisperNative.free(handle)
            handle = 0L
        }
        val started = System.nanoTime()
        val h = WhisperNative.load(model.absolutePath)
        if (h == 0L) throw ModelLoadException("Could not load ${model.name}")
        handle = h
        currentHandle = h
        loadedPath = model.absolutePath
        Log.i(TAG, "model loaded in ${(System.nanoTime() - started) / 1_000_000} ms")
    }

    suspend fun preload(model: File) = withContext(dispatcher) {
        idleJob?.cancel()
        ensureLoadedLocked(model)
    }

    suspend fun transcribe(model: File, pcm: FloatArray, beamSize: Int, prompt: String?, useVad: Boolean): List<NativeSegment> =
        withContext(dispatcher) {
            idleJob?.cancel()
            ensureLoadedLocked(model)
            val vad = if (useVad) vadModel.takeIf { it.exists() }?.absolutePath else null
            val threads = CpuInfo.whisperThreads()
            ChunkTranscriber({ p, pr, v, th -> WhisperNative.transcribe(handle, p, threads, beamSize, pr, v, th, th < ChunkTranscriber.VAD_THRESHOLD) }).run(pcm, prompt, vad)
                ?: throw TranscriptionException("whisper_full failed")
        }

    /** Asks an in-flight transcription to stop as soon as possible (used on cancel). */
    fun abort() {
        val h = currentHandle
        if (h != 0L) WhisperNative.requestAbort(h)
    }

    fun scheduleRelease(afterMs: Long = 90_000) {
        idleJob?.cancel()
        idleJob = scope.launch(dispatcher) {
            delay(afterMs)
            releaseLocked()
        }
    }

    suspend fun release() = withContext(dispatcher) { releaseLocked() }

    private fun releaseLocked() {
        if (handle != 0L) {
            WhisperNative.free(handle)
            handle = 0L
            currentHandle = 0L
            loadedPath = null
            Log.i(TAG, "model released")
        }
    }

    fun systemInfo(): String = runCatching {
        WhisperNative.ensureLoaded(context.applicationInfo.nativeLibraryDir)
        WhisperNative.systemInfo()
    }.getOrDefault("unavailable")

    /** Validates that [file] is a loadable whisper model (used for manual imports). */
    suspend fun validate(file: File): Boolean = withContext(dispatcher) {
        WhisperNative.ensureLoaded(context.applicationInfo.nativeLibraryDir)
        val h = WhisperNative.load(file.absolutePath)
        if (h == 0L) return@withContext false
        WhisperNative.free(h)
        true
    }

    private fun ensureVadModel(): File {
        val out = File(context.noBackupFilesDir, VAD_ASSET)
        if (!out.exists() || out.length() != VAD_SIZE) {
            val tmp = File(out.parentFile, "$VAD_ASSET.tmp")
            context.assets.open(VAD_ASSET).use { input -> tmp.outputStream().use { input.copyTo(it) } }
            tmp.renameTo(out)
        }
        return out
    }

    companion object {
        private const val TAG = "NotchClipWhisper"
        const val VAD_ASSET = "ggml-silero-v6.2.0.bin"
        private const val VAD_SIZE = 885_098L
    }
}

class TranscriptionException(msg: String) : Exception(msg)
