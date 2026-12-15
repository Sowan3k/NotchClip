package app.notchclip.screentext

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Looper
import android.view.View
import android.view.WindowManager
import androidx.test.core.app.ApplicationProvider
import app.notchclip.AppGraph
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.Duration

/**
 * Renders the real Screen text overlay over a made-up Spanish news screen, in copy mode (with a
 * selection) and translate mode. OCR and translation are stood in for: word boxes come from where
 * the test drew each word, and the English text is written by hand. ML Kit itself needs a phone.
 * Runs only with NC_SCREENSHOTS=1; images go to app/build/screenshots.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w393dp-h852dp-xxhdpi", application = android.app.Application::class)
class ScreenTextRenderTest {

    private class Drawn(val raw: List<List<List<Pair<String, Box>>>>, val bitmap: Bitmap)

    /** Draws wrapped words and records each word's box, the way OCR would report it. */
    private class Painter(val c: Canvas, val w: Int) {
        val blocks = ArrayList<List<List<Pair<String, Box>>>>()
        fun paragraph(text: String, x: Float, y: Float, maxW: Float, size: Float, color: Int, bold: Boolean = false, center: Boolean = false): Float {
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size; this.color = color; typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT }
            val fm = p.fontMetrics
            val lineH = (fm.descent - fm.ascent) * 1.18f
            val space = p.measureText(" ")
            val lines = ArrayList<List<String>>()
            var cur = ArrayList<String>(); var curW = 0f
            for (word in text.split(" ")) {
                val ww = p.measureText(word)
                if (cur.isNotEmpty() && curW + space + ww > maxW) { lines.add(cur); cur = ArrayList(); curW = 0f }
                curW += (if (cur.isEmpty()) 0f else space) + ww; cur.add(word)
            }
            if (cur.isNotEmpty()) lines.add(cur)
            var baseline = y - fm.ascent
            val block = ArrayList<List<Pair<String, Box>>>()
            for (l in lines) {
                val lw = l.sumOf { p.measureText(it).toDouble() }.toFloat() + space * (l.size - 1)
                var cx = if (center) x + (maxW - lw) / 2 else x
                val words = ArrayList<Pair<String, Box>>()
                for (word in l) {
                    val ww = p.measureText(word)
                    c.drawText(word, cx, baseline, p)
                    words.add(word to Box(cx.toInt(), (baseline + fm.ascent * 0.92f).toInt(), (cx + ww).toInt(), (baseline + fm.descent).toInt()))
                    cx += ww + space
                }
                block.add(words)
                baseline += lineH
            }
            blocks.add(block)
            return baseline + fm.ascent
        }
    }

    private fun fakeScreen(w: Int, h: Int, d: Float): Drawn {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(Color.WHITE)
        val pnt = Painter(c, w)
        val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        // App bar.
        fill.color = Color.parseColor("#1E3A5F"); c.drawRect(0f, 0f, w.toFloat(), 104 * d, fill)
        pnt.paragraph("Noticias de hoy", 20 * d, 60 * d, w - 40 * d, 21 * d, Color.WHITE, bold = true)
        // Hero image stand-in.
        fill.color = Color.parseColor("#C9D6DF"); c.drawRect(0f, 104 * d, w.toFloat(), 300 * d, fill)
        var y = pnt.paragraph("El nuevo tren eléctrico conecta dos ciudades en solo una hora", 20 * d, 324 * d, w - 40 * d, 24 * d, Color.parseColor("#111111"), bold = true)
        y = pnt.paragraph("Las autoridades anunciaron ayer que el servicio comenzará la próxima semana. Los billetes costarán menos que el autobús y habrá salidas cada media hora.",
            20 * d, y + 22 * d, w - 40 * d, 16 * d, Color.parseColor("#444444"))
        // Button.
        val btn = RectF(20 * d, y + 28 * d, 180 * d, y + 76 * d)
        fill.color = Color.parseColor("#E8590C"); c.drawRoundRect(btn, 24 * d, 24 * d, fill)
        pnt.paragraph("Leer más", btn.left, btn.top + 14 * d, btn.width(), 16 * d, Color.WHITE, bold = true, center = true)
        // Comment card.
        val card = RectF(20 * d, btn.bottom + 28 * d, w - 20 * d, btn.bottom + 168 * d)
        fill.color = Color.parseColor("#F3EEE4"); c.drawRoundRect(card, 16 * d, 16 * d, fill)
        pnt.paragraph("Comentarios (24)", card.left + 16 * d, card.top + 16 * d, card.width() - 32 * d, 15 * d, Color.parseColor("#7A5C2E"), bold = true)
        pnt.paragraph("Por fin una buena noticia para los que viajamos todos los días al trabajo.", card.left + 16 * d, card.top + 48 * d, card.width() - 32 * d, 15 * d, Color.parseColor("#333333"))
        return Drawn(pnt.blocks, bmp)
    }

    private val english = mapOf(
        0 to "Today's news",
        1 to "The new electric train connects two cities in just one hour",
        2 to "Authorities announced yesterday that the service will start next week. Tickets will cost less than the bus and there will be departures every half hour.",
        3 to "Read more",
        4 to "Comments (24)",
        5 to "Finally some good news for those of us who travel to work every day.",
    )

    private fun render(name: String, setup: (ScreenTextOverlay, ScreenText, IntArray, Int, Int, Float) -> Unit) {
        assumeTrue("Set NC_SCREENSHOTS=1 to render", System.getenv("NC_SCREENSHOTS") != null)
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val bounds = ctx.getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds
        val w = bounds.width(); val h = bounds.height()
        val d = ctx.resources.displayMetrics.density
        val drawn = fakeScreen(w, h, d)
        val text = ScreenText.build(drawn.raw, w, h)
        val px = IntArray(w * h).also { drawn.bitmap.getPixels(it, 0, w, 0, 0, w, h) }
        val overlay = ScreenTextOverlay(ctx, AppGraph(ctx), drawn.bitmap) {}
        overlay.show()
        overlay.onTextReady(text, px, w, h)
        setup(overlay, text, px, w, h, d)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(3))
        val root = overlay.windowRoot
        root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, w, h)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        root.draw(Canvas(out))
        val dir = File("build/screenshots").apply { mkdirs() }
        File(dir, "$name.png").outputStream().use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
        File(dir, "$name-under.png").outputStream().use { drawn.bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test fun copyMode() = render("screentext-copy") { o, t, _, _, _, _ ->
        // A drag from "anunciaron" to "semana."
        val from = t.words.first { it.text == "anunciaron" }.index
        val to = t.words.first { it.text == "semana." }.index
        o.previewSelection(from..to)
    }

    @Test fun translateMode() = render("screentext-translate") { o, t, px, w, h, d ->
        val blocks = t.blocks.map { b ->
            val st = ColorSampler.style(px, w, h, b.box)
            val face = Typeface.create("sans-serif", if (st.bold) Typeface.BOLD else Typeface.NORMAL)
            TranslatedLayout.build(b, english.getValue(b.id), st.background, st.text, face, w, h, d)
        }
        o.previewTranslated(blocks, "Spanish")
    }

    /**
     * The 1.3.0 crash: tap a block to copy it, close Screen text while the "copied" flash still
     * animates, and the window draws one more frame after the screenshot was freed. Closing must
     * leave nothing that can draw the old frame.
     */
    @Test fun copyThenCloseDoesNotDrawAFreedFrame() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val bounds = ctx.getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds
        val w = bounds.width(); val h = bounds.height()
        val d = ctx.resources.displayMetrics.density
        val drawn = fakeScreen(w, h, d)
        val text = ScreenText.build(drawn.raw, w, h)
        val px = IntArray(w * h).also { drawn.bitmap.getPixels(it, 0, w, 0, 0, w, h) }
        var closed = false
        val overlay = ScreenTextOverlay(ctx, AppGraph(ctx), drawn.bitmap) { closed = true }
        overlay.show()
        overlay.onTextReady(text, px, w, h)
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400))
        val root = overlay.windowRoot
        overlay.onBlockTapped(text.blocks.first())          // copy + flash
        overlay.dismiss(animated = false)                    // close mid-flash (power button, Back, tap outside)
        assert(closed && !overlay.isShowing)
        drawn.bitmap.recycle()                               // the system frees the screenshot
        root.measure(View.MeasureSpec.makeMeasureSpec(w, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY))
        root.layout(0, 0, w, h)
        root.draw(Canvas(Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)))   // a late frame must not crash
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(2))
    }
}
