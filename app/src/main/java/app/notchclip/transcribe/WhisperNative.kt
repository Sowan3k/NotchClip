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
 * Runs [call] with the voice detector. There is deliberately no second pass without the
 * detector: on music it made Whisper invent text and take minutes on a phone. Quiet speech
 * is recovered by [ChunkTranscriber], which raises the level of empty stretches and runs
 * the detector again, a pass that costs well under a second when there is no speech.
 */
fun transcribeWithVadFallback(pcm: FloatArray, vadPath: String?, call: (String?) -> Array<NativeSegment>?): Array<NativeSegment>? =
    call(vadPath)
