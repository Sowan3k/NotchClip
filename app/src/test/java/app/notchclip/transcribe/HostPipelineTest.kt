package app.notchclip.transcribe

import app.notchclip.audio.AudioChunk
import app.notchclip.audio.PcmMath
import app.notchclip.audio.SpeechChunker
import app.notchclip.audio.WavFile
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/**
 * End-to-end check of the app's own transcription path (JNI bridge, chunker, prompt
 * carry-over, whisper parameters, cleaner) using a host build of libnotchclip.
 * Skipped unless NOTCHCLIP_HOSTLIB, NOTCHCLIP_BACKENDS, NOTCHCLIP_MODEL, NOTCHCLIP_VAD and NOTCHCLIP_AUDIO are set.
 */
class HostPipelineTest {
    private val env = System.getenv()

    /** Returns text, total compute ms, and the simulated wait after stop (chunks become ready in real time). */
    private fun transcribe(handle: Long, wav: File, beam: Int, vad: String, win: Int = 50, padMs: Int = 0): Triple<String, Long, Long> {
        val pcm = WavFile.readPcm(wav)
        val cfg = (env["NC_CHUNK"] ?: "").split(":").mapNotNull { it.toFloatOrNull() }
        val chunker = if (cfg.size == 3) SpeechChunker(cfg[0], cfg[1], cfg[2]) else SpeechChunker()
        val chunks = ArrayList<AudioChunk>()
        var i = 0
        while (i < pcm.size) {
            val n = minOf(SpeechChunker.FRAME, pcm.size - i)
            chunks += chunker.append(pcm.copyOfRange(i, i + n), n)
            i += n
        }
        chunker.flush()?.let { chunks += it }
        val segs = ArrayList<TimedSegment>()
        var prev = ""
        val t0 = System.nanoTime()
        var clock = 0L // simulated ms since recording start when the worker becomes free
        for (c in chunks) {
            val readyAt = (c.startSample + c.samples.size) * 1000 / SpeechChunker.SAMPLE_RATE
            val c0 = System.nanoTime()
            val f0 = PcmMath.toWhisperFloat(c.samples, windowFrames = win)
            val f = if (padMs > 0) f0.copyOf(f0.size + padMs * 16) else f0
            val rt = env["NC_RECOVERY"]?.toFloat() ?: ChunkTranscriber.RECOVERY_VAD_THRESHOLD
            val out = ChunkTranscriber({ p, pr, v, th ->
                val k0 = System.nanoTime()
                val r = WhisperNative.transcribe(handle, p, 4, beam, pr, v, th, th < ChunkTranscriber.VAD_THRESHOLD)
                System.err.println("CALL ${wav.name} len=%.1fs vad=%b th=%.2f ms=%d segs=%d".format(p.size / 16000f, v != null, th, (System.nanoTime() - k0) / 1_000_000, r?.size ?: -1))
                if (th < 0.4f) r?.forEach { System.err.println("  SEG p=%.2f dur=%d text=%s".format(it.avgProb, it.endMs - it.startMs, it.text)) }
                r
            }, recoveryThreshold = rt).run(f, prev.takeLast(220).ifBlank { null }, vad.ifEmpty { null }) ?: emptyList()
            val off = c.startSample * 1000 / SpeechChunker.SAMPLE_RATE
            out.forEach { segs += TimedSegment(off + it.startMs, off + it.endMs, it.text, it.noSpeechProb) }
            prev += " " + out.joinToString(" ") { it.text.trim() }
            clock = maxOf(clock, readyAt) + (System.nanoTime() - c0) / 1_000_000
        }
        val ms = (System.nanoTime() - t0) / 1_000_000
        val wait = clock - pcm.size * 1000L / SpeechChunker.SAMPLE_RATE
        System.err.println("CHUNKS ${wav.name} " + chunks.joinToString(" ") { "%.1f".format(it.samples.size / 16000f) })
        return Triple(TranscriptCleaner.clean(segs), ms, wait)
    }

    @Test fun pipeline() {
        val lib = env["NOTCHCLIP_HOSTLIB"]; val backends = env["NOTCHCLIP_BACKENDS"]; val model = env["NOTCHCLIP_MODEL"]
        val vad = env["NOTCHCLIP_VAD"]; val audio = env["NOTCHCLIP_AUDIO"]
        assumeTrue(lib != null && backends != null && model != null && vad != null && audio != null)
        System.load(lib!!)
        WhisperNative.initBackends(backends!!)
        val h = WhisperNative.load(model!!)
        check(h != 0L) { "model failed to load" }
        try {
            val variants = (System.getenv("NOTCHCLIP_VARIANTS") ?: "50:0").split(",").map { v -> v.split(":") }
            for (v in variants) for (name in (System.getenv("NC_FILES") ?: "clean,speaker,long,speakertail,silence,noise,quietnoise,music").split(",")) {
                val (win, pad) = v[0].toInt() to v[1].toInt()
                val useVad = v.getOrElse(2) { "vad" } == "vad"
                val beam = env["NC_BEAM"]?.toInt() ?: 5
                val (text, ms, wait) = transcribe(h, File(audio, "$name.wav"), beam, if (useVad) vad!! else "", win, pad)
                println("RESULT win=$win pad=$pad ${v.getOrElse(2) { "vad" }} $name ${ms}ms wait=${wait}ms: $text")
            }
        } finally {
            WhisperNative.free(h)
        }
    }
}
