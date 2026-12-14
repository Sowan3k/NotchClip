package app.notchclip.audio

import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Streams 16 kHz mono 16-bit PCM to a WAV file. Used for retry after a failure and for optional audio retention. */
class WavWriter(val file: File) {
    private val out = BufferedOutputStream(FileOutputStream(file), 64 * 1024)
    private val scratch = ByteBuffer.allocate(SpeechChunker.FRAME * 2 * 4).order(ByteOrder.LITTLE_ENDIAN)
    private var dataBytes = 0L
    private var closed = false

    init { out.write(ByteArray(44)) }

    @Synchronized
    fun write(pcm: ShortArray, count: Int) {
        if (closed) return
        var i = 0
        while (i < count) {
            scratch.clear()
            val n = minOf(count - i, scratch.capacity() / 2)
            for (k in 0 until n) scratch.putShort(pcm[i + k])
            out.write(scratch.array(), 0, n * 2)
            dataBytes += n * 2
            i += n
        }
    }

    @Synchronized
    fun close() {
        if (closed) return
        closed = true
        out.flush()
        out.close()
        RandomAccessFile(file, "rw").use { raf ->
            raf.seek(0)
            raf.write(header(dataBytes))
        }
    }

    companion object Wav {
        fun header(dataBytes: Long, sampleRate: Int = SpeechChunker.SAMPLE_RATE): ByteArray {
            val b = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            b.put("RIFF".toByteArray()); b.putInt((36 + dataBytes).toInt())
            b.put("WAVE".toByteArray()); b.put("fmt ".toByteArray())
            b.putInt(16); b.putShort(1); b.putShort(1)
            b.putInt(sampleRate); b.putInt(sampleRate * 2); b.putShort(2); b.putShort(16)
            b.put("data".toByteArray()); b.putInt(dataBytes.toInt())
            return b.array()
        }

        /** Reads a WAV written by [WavWriter] back into PCM. */
        fun readPcm(file: File): ShortArray {
            val bytes = file.readBytes()
            if (bytes.size <= 44) return ShortArray(0)
            val bb = ByteBuffer.wrap(bytes, 44, bytes.size - 44).order(ByteOrder.LITTLE_ENDIAN)
            val out = ShortArray((bytes.size - 44) / 2)
            bb.asShortBuffer().get(out)
            return out
        }
    }
}

/** Helpers for 16-bit mono WAV files. */
typealias WavFile = WavWriter.Wav
