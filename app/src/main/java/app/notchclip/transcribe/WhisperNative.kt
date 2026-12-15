package app.notchclip.transcribe

/**
 * One decoded segment. Times are relative to the start of the audio passed in, in milliseconds.
 * [avgProb] is the mean probability of its text tokens: how sure Whisper was of the words.
 */
class NativeSegment(val startMs: Long, val endMs: Long, val text: String, val noSpeechProb: Float, val avgProb: Float = 1f)

/** Thin JNI surface over whisper.cpp. See app/src/main/cpp/notchclip_jni.cpp. */
object WhisperNative {
    @Volatile private var loaded = false

    @Synchronized
    fun ensureLoaded(nativeLibDir: String) {
        if (loaded) return
        System.loadLibrary("notchclip")
        initBackends(nativeLibDir)
        loaded = true
    }

    @JvmStatic external fun initBackends(nativeLibDir: String)
    @JvmStatic external fun systemInfo(): String
    @JvmStatic external fun load(modelPath: String): Long
    @JvmStatic external fun free(handle: Long)
    @JvmStatic external fun requestAbort(handle: Long)
    @JvmStatic external fun isMultilingual(handle: Long): Boolean
    @JvmStatic external fun transcribe(
        handle: Long,
        samples: FloatArray,
        nThreads: Int,
        beamSize: Int,
        initialPrompt: String?,
        vadModelPath: String?,
        vadThreshold: Float,
        noFallback: Boolean,
    ): Array<NativeSegment>?
}
