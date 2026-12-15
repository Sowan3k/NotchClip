package app.notchclip.core

import android.content.Context
import android.os.Build
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Keeps the error trace of the last crash in the app's private storage, so it can be copied
 * from Settings > About and sent to the developer. It holds the error and where in the code it
 * happened: never audio, screen content, clipboard or transcripts. Nothing leaves the phone
 * unless you copy it yourself.
 */
object CrashLog {
    private const val FILE = "last-crash.txt"
    private const val MAX_CHARS = 16_000

    fun install(context: Context, version: String) {
        val app = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { write(app, version, thread.name, error) }
            previous?.uncaughtException(thread, error)
        }
    }

    private fun write(context: Context, version: String, threadName: String, error: Throwable) {
        val trace = StringWriter().also { error.printStackTrace(PrintWriter(it)) }.toString()
        val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US).format(Date())
        val text = buildString {
            appendLine("NotchClip $version crash report")
            appendLine("Time: $time")
            appendLine("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), ${Build.MANUFACTURER} ${Build.MODEL}")
            appendLine("Thread: $threadName")
            appendLine()
            append(trace.take(MAX_CHARS))
        }
        File(context.filesDir, FILE).writeText(text)
    }

    fun read(context: Context): String? = File(context.filesDir, FILE).takeIf { it.isFile }?.let { runCatching { it.readText() }.getOrNull() }

    fun clear(context: Context) { File(context.filesDir, FILE).delete() }
}
