package app.notchclip.capture

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.util.Log

/**
 * Writes transcripts to the clipboard. It never reads the clipboard: append mode uses
 * NotchClip's own previous capture, which it already knows.
 */
class ClipboardWriter(private val context: Context) {
    /** Returns true only when the system accepted the clip. */
    fun write(text: String): Boolean {
        if (text.isBlank()) return false
        return try {
            val cm = context.getSystemService(ClipboardManager::class.java) ?: return false
            cm.setPrimaryClip(ClipData.newPlainText("NotchClip", text))
            true
        } catch (e: Exception) {
            // Some OEM builds throw (e.g. SecurityException) under restricted conditions.
            Log.w("NotchClipClipboard", "clipboard write failed: ${e.javaClass.simpleName}")
            false
        }
    }
}
