package app.notchclip.model

import java.io.File
import java.io.InputStream
import java.security.MessageDigest

object Sha256 {
    fun of(file: File, onProgress: ((Float) -> Unit)? = null): String =
        file.inputStream().use { of(it, file.length(), onProgress) }

    fun of(input: InputStream, total: Long = -1, onProgress: ((Float) -> Unit)? = null): String {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(1 shl 16)
        var done = 0L
        var lastReport = 0L
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            md.update(buf, 0, n)
            done += n
            if (onProgress != null && total > 0 && done - lastReport > (4 shl 20)) {
                lastReport = done
                onProgress(done.toFloat() / total)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    /** whisper.cpp ggml model files start with the 'ggml' magic (0x67676d6c, little-endian). */
    fun looksLikeGgmlModel(file: File): Boolean {
        if (file.length() < 1024) return false
        val head = ByteArray(4)
        file.inputStream().use { if (it.read(head) != 4) return false }
        val magic = (head[0].toInt() and 0xff) or ((head[1].toInt() and 0xff) shl 8) or
            ((head[2].toInt() and 0xff) shl 16) or ((head[3].toInt() and 0xff) shl 24)
        return magic == 0x67676d6c
    }
}
