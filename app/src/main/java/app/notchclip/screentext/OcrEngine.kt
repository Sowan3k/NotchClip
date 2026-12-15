package app.notchclip.screentext

import android.graphics.Bitmap
import android.graphics.Rect
import com.google.android.gms.tasks.Task
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Awaits a Play services Task without pulling in another library. */
suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { c ->
    addOnSuccessListener { c.resume(it) }
    addOnFailureListener { c.resumeWithException(it) }
    addOnCanceledListener { c.cancel() }
}

/**
 * ML Kit Text Recognition v2 with the model bundled in the app: it runs fully offline from the
 * first launch. The model loads when a capture starts and is freed a couple of minutes after
 * Screen text closes.
 */
class OcrEngine {
    private var recognizer: com.google.mlkit.vision.text.TextRecognizer? = null

    private fun client() = recognizer ?: TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS).also { recognizer = it }

    /**
     * Loads the model while the capture waits for the shade or button to get out of the way,
     * so the first read isn't slower. Runs a tiny blank image through it.
     */
    fun warmUp() {
        val c = client()
        if (warmed) return
        warmed = true
        val tiny = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
        c.process(InputImage.fromBitmap(tiny, 0)).addOnCompleteListener { tiny.recycle() }
    }

    private var warmed = false

    suspend fun read(bitmap: Bitmap): ScreenText {
        val text = client().process(InputImage.fromBitmap(bitmap, 0)).await()
        return text.toScreenText(bitmap.width, bitmap.height)
    }

    /** Frees the model's memory. The next capture loads it again. */
    fun close() {
        recognizer?.close()
        recognizer = null
        warmed = false
    }
}

private fun Rect.toBox() = Box(left, top, right, bottom)

internal fun Text.toScreenText(w: Int, h: Int): ScreenText {
    val raw = textBlocks.map { b ->
        b.lines.map { l ->
            val elements = l.elements.mapNotNull { e -> e.boundingBox?.let { e.text to it.toBox() } }
            // Some lines come without element boxes; fall back to the line as one word.
            elements.ifEmpty { listOfNotNull(l.boundingBox?.let { l.text to it.toBox() }) }
        }
    }
    return ScreenText.build(raw, w, h)
}
