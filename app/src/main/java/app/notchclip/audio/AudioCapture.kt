package app.notchclip.audio

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioRecordingConfiguration
import android.media.MediaRecorder
import android.os.Build
import android.os.Process
import android.util.Log
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class MicUnavailableException(msg: String) : Exception(msg)

/**
 * Microphone capture on a dedicated high-priority thread.
 *
 * Choices that matter for speech played from the phone's own loudspeaker:
 *  - Default source is VOICE_RECOGNITION. Android's CDD requires noise suppression and
 *    AGC to be off for this source and it does not apply echo cancellation, so the
 *    phone's own playback is not cancelled out (VOICE_COMMUNICATION would remove it).
 *  - No AcousticEchoCanceler / NoiseSuppressor effects are attached.
 *  - No audio focus is requested, so Instagram, YouTube and others keep playing.
 *
 * Interruptions handled: microphone silenced by another app (Android 10+), and an
 * incoming or outgoing call (audio mode changes to a call mode).
 */
class AudioCapture(
    private val context: Context,
    private val source: Int,
    private val listener: Listener,
) {
    interface Listener {
        fun onPcm(frame: ShortArray, count: Int)
        fun onLevel(level: Float)
        /** Capture stopped on its own (call started, mic taken away). */
        fun onInterrupted(reason: Interruption)
    }

    enum class Interruption { CALL, SILENCED, READ_ERROR }

    @Volatile private var running = false
    private var thread: Thread? = null
    private var record: AudioRecord? = null
    private val audioManager = context.getSystemService(AudioManager::class.java)
    private var recordingCallback: AudioManager.AudioRecordingCallback? = null

    @SuppressLint("MissingPermission")
    fun start() {
        check(!running)
        val (rec, rate) = openRecord(source)
            ?: (if (source != MediaRecorder.AudioSource.MIC) openRecord(MediaRecorder.AudioSource.MIC) else null)
            ?: throw MicUnavailableException("AudioRecord could not be initialised")
        try {
            rec.startRecording()
        } catch (e: IllegalStateException) {
            rec.release()
            throw MicUnavailableException("startRecording failed")
        }
        if (rec.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
            rec.release()
            throw MicUnavailableException("Microphone is busy")
        }
        record = rec
        running = true
        registerSilenceWatch(rec)
        val started = CountDownLatch(1)
        thread = Thread({ loop(rec, rate, started) }, "NotchClipMic").also { it.start() }
        started.await(500, TimeUnit.MILLISECONDS)
    }

    /** Stops capture and releases the microphone immediately. Blocks until the read loop ends. */
    fun stop() {
        running = false
        thread?.join(1500)
        thread = null
        unregisterSilenceWatch()
        record?.let {
            try { it.stop() } catch (_: IllegalStateException) {}
            it.release()
        }
        record = null
    }

    @SuppressLint("MissingPermission")
    private fun openRecord(src: Int): Pair<AudioRecord, Int>? {
        for (rate in intArrayOf(16_000, 48_000)) {
            val min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            if (min <= 0) continue
            val size = maxOf(min * 4, rate / 5 * 2) // at least 200 ms
            val rec = try {
                AudioRecord(src, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, size)
            } catch (e: Exception) {
                null
            } ?: continue
            if (rec.state == AudioRecord.STATE_INITIALIZED) return rec to rate
            rec.release()
        }
        return null
    }

    private fun loop(rec: AudioRecord, rate: Int, started: CountDownLatch) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        started.countDown()
        val decimator = if (rate == 48_000) Decimator3() else null
        val readSize = if (decimator != null) SpeechChunker.FRAME * 3 else SpeechChunker.FRAME
        val buf = ShortArray(readSize)
        var frames = 0
        var errors = 0
        while (running) {
            val n = rec.read(buf, 0, readSize)
            if (n < 0) {
                if (++errors > 5) {
                    running = false
                    listener.onInterrupted(Interruption.READ_ERROR)
                }
                continue
            }
            if (n == 0) continue
            errors = 0
            val pcm: ShortArray
            val count: Int
            if (decimator != null) {
                pcm = decimator.process(buf, n); count = pcm.size
            } else {
                pcm = buf; count = n
            }
            listener.onPcm(pcm, count)
            listener.onLevel(PcmMath.level(PcmMath.rms(pcm, 0, count)))
            frames++
            if (frames % 5 == 0 && inCall()) {
                running = false
                listener.onInterrupted(Interruption.CALL)
            }
        }
    }

    private fun inCall(): Boolean {
        val mode = audioManager?.mode ?: return false
        return mode == AudioManager.MODE_IN_CALL || mode == AudioManager.MODE_IN_COMMUNICATION ||
            mode == AudioManager.MODE_RINGTONE
    }

    private fun registerSilenceWatch(rec: AudioRecord) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        val am = audioManager ?: return
        val cb = object : AudioManager.AudioRecordingCallback() {
            override fun onRecordingConfigChanged(configs: MutableList<AudioRecordingConfiguration>) {
                val mine = configs.firstOrNull { it.clientAudioSessionId == rec.audioSessionId } ?: return
                if (mine.isClientSilenced && running) {
                    Log.w(TAG, "microphone silenced by the system")
                    running = false
                    listener.onInterrupted(Interruption.SILENCED)
                }
            }
        }
        recordingCallback = cb
        am.registerAudioRecordingCallback(cb, null)
    }

    private fun unregisterSilenceWatch() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        recordingCallback?.let { audioManager?.unregisterAudioRecordingCallback(it) }
        recordingCallback = null
    }

    companion object { private const val TAG = "NotchClipMic" }
}
