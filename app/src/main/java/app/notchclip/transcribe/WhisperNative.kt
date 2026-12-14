package app.notchclip.transcribe

/** One decoded segment. Times are relative to the start of the audio passed in, in milliseconds. */
class NativeSegment(val startMs: Long, val endMs: Long, val text: String, val noSpeechProb: Float)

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
    ): Array<NativeSegment>?
}

/**
 * Runs [call] with the voice detector, and once more without it when the detector found
 * nothing but the audio clearly has sound in it. Quiet, band-limited speech from another
 * phone's speaker can fall under the detector's threshold; this keeps it from being lost.
 * Real silence still returns nothing (it has no sound activity), and Whisper's own
 * no-speech check plus the transcript cleaner handle noise.
 */
fun transcribeWithVadFallback(pcm: FloatArray, vadPath: String?, call: (String?) -> Array<NativeSegment>?): Array<NativeSegment>? {
    val first = call(vadPath) ?: return null
    if (vadPath == null || first.any { it.text.isNotBlank() }) return first
    if (!app.notchclip.audio.PcmMath.hasSoundActivity(pcm)) return first
    return call(null)
}
