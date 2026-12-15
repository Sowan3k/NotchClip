package app.notchclip.screentext

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.text.TextUtils
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.core.content.res.ResourcesCompat
import app.notchclip.AppGraph
import app.notchclip.MainActivity
import app.notchclip.R
import app.notchclip.core.AUTO_LANGUAGE
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import kotlinx.coroutines.withContext
import kotlin.math.min

/**
 * The full-screen Screen text overlay: the frozen frame, a dark translucent action bar at the
 * bottom (Copy / Translate, Copy all, Close), a language menu and a small "Copied" pill.
 *
 * It lives in an accessibility overlay window, so it needs no "display over other apps"
 * permission and covers the status and navigation bars like the screenshot does.
 */
@SuppressLint("SetTextI18n")
@androidx.annotation.RequiresApi(30)
class ScreenTextOverlay(
    private val context: Context,
    private val graph: AppGraph,
    private val frame: Bitmap,
    private val onClosed: () -> Unit,
) : ScreenCanvasView.Listener {

    private val wm = context.getSystemService(WindowManager::class.java)
    private val d = context.resources.displayMetrics.density
    private val scope = MainScope() + CoroutineExceptionHandler { _, e -> android.util.Log.w("NotchClipScreenText", "overlay task failed: ${e.javaClass.simpleName}") }
    private val tm get() = graph.translation
    private val ui: Typeface = ResourcesCompat.getFont(context, R.font.geist_medium) ?: Typeface.DEFAULT
    private val uiStrong: Typeface = ResourcesCompat.getFont(context, R.font.geist_semibold) ?: Typeface.DEFAULT_BOLD
    // Translations use the system font, which covers every script (Bengali included).
    private val face = Typeface.create("sans-serif", Typeface.NORMAL)
    private val faceBold = Typeface.create("sans-serif", Typeface.BOLD)

    private lateinit var root: Root
    private lateinit var canvas: ScreenCanvasView
    private lateinit var panel: LinearLayout
    private lateinit var status: TextView
    private lateinit var action: TextView
    private lateinit var langChip: TextView
    private lateinit var segCopy: TextView
    private lateinit var segTranslate: TextView
    private lateinit var copyAll: TextView
    private lateinit var pill: TextView
    private var sheet: View? = null

    var isShowing = false
        private set
    private var closing = false

    private var text: ScreenText? = null
    private var pixels: IntArray? = null
    private var pixelsW = 0
    private var pixelsH = 0
    private var mode = ScreenMode.COPY
    private var translateJob: Job? = null
    private var translatedFor: String? = null
    private var sourceLabel: String? = null
    private var missingPacks: List<String> = emptyList()

    private val ink = Color.parseColor("#ECE9E3")
    private val inkDim = Color.parseColor("#A6A29B")
    private val accent = Color.parseColor("#FF6A4A")

    // ---- Window -------------------------------------------------------------------------

    fun show() {
        root = Root(context)
        canvas = ScreenCanvasView(context, frame).also { it.listener = this }
        root.addView(canvas, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        buildPanel()
        buildPill()

        val bounds = wm.maximumWindowMetrics.bounds
        val lp = WindowManager.LayoutParams(
            bounds.width(), bounds.height(),
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 0; y = 0
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            if (Build.VERSION.SDK_INT >= 30) fitInsetsTypes = 0
            windowAnimations = 0
            title = "NotchClip Screen text"
        }
        wm.addView(root, lp)
        isShowing = true
        setMode(ScreenMode.COPY)
        setStatus("Reading text…")
        panel.alpha = 0f
        panel.translationY = 28 * d
        panel.animate().alpha(1f).translationY(0f).setDuration(220).setInterpolator(DecelerateInterpolator()).start()
        root.requestFocus()
    }

    fun dismiss(animated: Boolean = true) {
        if (!isShowing || closing) return
        closing = true
        translateJob?.cancel()
        val finish = {
            canvas.stop()
            // Immediate removal: the window must be gone before anything else happens.
            runCatching { wm.removeViewImmediate(root) }
            isShowing = false
            scope.cancel()
            graph.appScope.launch { runCatching { tm.release() } }
            onClosed()
        }
        if (animated) root.animate().alpha(0f).setDuration(130).withEndAction { finish() }.start() else finish()
    }

    /** OCR finished. [soft] is a CPU copy of the frame used to sample colours. */
    fun onTextReady(t: ScreenText, px: IntArray, w: Int, h: Int) {
        if (!isShowing) return
        text = t; pixels = px; pixelsW = w; pixelsH = h
        canvas.setText(t)
        if (t.isEmpty) {
            setStatus("No text found on this screen")
            copyAll.isEnabled = false; copyAll.alpha = 0.4f
            return
        }
        if (mode == ScreenMode.TRANSLATE) startTranslate() else setStatus(copyHint())
    }

    fun onReadFailed() {
        if (!isShowing) return
        setStatus("Couldn't read this screen")
    }

    private fun copyHint() = "Tap text to copy · drag across words to select"

    // ---- Panel --------------------------------------------------------------------------

    private fun rounded(color: Int, radius: Float, stroke: Int = 0) = GradientDrawable().apply {
        setColor(color); cornerRadius = radius
        if (stroke != 0) setStroke((1 * d).toInt().coerceAtLeast(1), stroke)
    }

    private fun label(text: String, size: Float = 14f, color: Int = ink, strong: Boolean = false) = TextView(context).apply {
        this.text = text
        textSize = size
        setTextColor(color)
        typeface = if (strong) uiStrong else ui
        includeFontPadding = false
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }

    private fun buildPanel() {
        val screenW = wm.maximumWindowMetrics.bounds.width()
        val insets = wm.maximumWindowMetrics.windowInsets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
        panel = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(Color.argb(232, 22, 21, 20), 26 * d, Color.argb(40, 255, 255, 255))
            elevation = 12 * d
            setPadding((14 * d).toInt(), (12 * d).toInt(), (10 * d).toInt(), (10 * d).toInt())
            isClickable = true // touches on the bar never reach the frame
        }
        // Row 1: status and an optional action, plus the language chip in translate mode.
        val row1 = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        status = label("", 13f, inkDim).apply { minHeight = (24 * d).toInt(); gravity = Gravity.CENTER_VERTICAL }
        action = label("", 13f, accent, strong = true).apply {
            setPadding((10 * d).toInt(), (6 * d).toInt(), (6 * d).toInt(), (6 * d).toInt())
            visibility = View.GONE
        }
        langChip = label("", 13f, ink).apply {
            background = rounded(Color.argb(38, 255, 255, 255), 14 * d)
            setPadding((10 * d).toInt(), (5 * d).toInt(), (10 * d).toInt(), (5 * d).toInt())
            visibility = View.GONE
            setOnClickListener { toggleSheet() }
            contentDescription = "Choose translation language"
        }
        row1.addView(status, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row1.addView(action)
        row1.addView(langChip, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = (6 * d).toInt() })

        // Row 2: mode switch, Copy all, Close.
        val row2 = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val seg = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            background = rounded(Color.argb(34, 255, 255, 255), 20 * d)
            setPadding((3 * d).toInt(), (3 * d).toInt(), (3 * d).toInt(), (3 * d).toInt())
        }
        fun segItem(t: String, m: ScreenMode) = label(t, 14f, ink, strong = true).apply {
            gravity = Gravity.CENTER
            setPadding((14 * d).toInt(), (8 * d).toInt(), (14 * d).toInt(), (8 * d).toInt())
            setOnClickListener { setMode(m) }
        }
        segCopy = segItem("Copy", ScreenMode.COPY)
        segTranslate = segItem("Translate", ScreenMode.TRANSLATE)
        seg.addView(segCopy); seg.addView(segTranslate)
        copyAll = label("Copy all", 14f, ink, strong = true).apply {
            gravity = Gravity.CENTER
            setPadding((12 * d).toInt(), (10 * d).toInt(), (12 * d).toInt(), (10 * d).toInt())
            setOnClickListener { copyAll() }
        }
        val close = label("✕", 16f, ink).apply {
            gravity = Gravity.CENTER
            background = rounded(Color.argb(34, 255, 255, 255), 18 * d)
            contentDescription = "Close"
            setOnClickListener { dismiss() }
        }
        row2.addView(seg)
        row2.addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
        row2.addView(copyAll)
        row2.addView(close, LinearLayout.LayoutParams((36 * d).toInt(), (36 * d).toInt()).apply { marginStart = (4 * d).toInt() })

        panel.addView(row1, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        panel.addView(row2, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = (8 * d).toInt() })

        val w = min(screenW - (24 * d).toInt(), (440 * d).toInt())
        root.addView(panel, FrameLayout.LayoutParams(w, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
            bottomMargin = insets.bottom + (12 * d).toInt()
        })
    }

    private fun buildPill() {
        val insets = wm.maximumWindowMetrics.windowInsets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
        pill = label("", 14f, ink, strong = true).apply {
            background = rounded(Color.argb(236, 22, 21, 20), 18 * d)
            setPadding((16 * d).toInt(), (9 * d).toInt(), (16 * d).toInt(), (9 * d).toInt())
            alpha = 0f
            elevation = 8 * d
        }
        root.addView(pill, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply {
            topMargin = insets.top + (14 * d).toInt()
        })
    }

    private fun showPill(msg: String) {
        pill.text = msg
        pill.animate().cancel()
        pill.translationY = -8 * d
        pill.animate().alpha(1f).translationY(0f).setStartDelay(0).setDuration(160).withEndAction {
            pill.animate().alpha(0f).setStartDelay(1100).setDuration(220).start()
        }.start()
    }

    private fun setStatus(msg: String, actionText: String? = null, onAction: (() -> Unit)? = null) {
        status.text = msg
        if (actionText != null) {
            action.text = actionText
            action.visibility = View.VISIBLE
            action.setOnClickListener { onAction?.invoke() }
        } else {
            action.visibility = View.GONE
            action.setOnClickListener(null)
        }
    }

    private fun setMode(m: ScreenMode) {
        applyModeUi(m)
        val t = text ?: return
        if (t.isEmpty) return
        if (m == ScreenMode.TRANSLATE) startTranslate() else setStatus(copyHint())
    }

    private fun applyModeUi(m: ScreenMode) {
        mode = m
        canvas.mode = m
        fun style(v: TextView, on: Boolean) {
            v.background = if (on) rounded(ink, 17 * d) else null
            v.setTextColor(if (on) Color.parseColor("#181715") else ink)
        }
        style(segCopy, m == ScreenMode.COPY)
        style(segTranslate, m == ScreenMode.TRANSLATE)
        langChip.visibility = if (m == ScreenMode.TRANSLATE) View.VISIBLE else View.GONE
        updateChip()
        closeSheet()
    }

    private fun updateChip() {
        val s = graph.settings.settings.value
        val from = if (s.screenSource == AUTO_LANGUAGE) (sourceLabel ?: "Auto") else TranslationManager.displayName(s.screenSource)
        langChip.text = "$from → ${TranslationManager.displayName(s.screenTarget)}  ▾"
    }

    // ---- Copy ---------------------------------------------------------------------------

    private fun copy(textToCopy: String, what: String = "Copied") {
        if (textToCopy.isBlank()) return
        val ok = graph.clipboard.write(textToCopy)
        if (ok) {
            canvas.performHapticFeedback(if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.VIRTUAL_KEY)
            showPill("✓ $what")
        } else {
            showPill("Couldn't copy")
        }
    }

    private fun copyAll() {
        val t = text ?: return
        if (t.isEmpty) return
        if (mode == ScreenMode.COPY) {
            canvas.selection = 0..t.words.lastIndex
            copy(t.allText(), "Copied all text")
        } else {
            val all = t.blocks.joinToString("\n") { canvas.rendered(it.id)?.text ?: it.text }
            copy(all, "Copied translation")
        }
    }

    override fun onBlockTapped(block: OcrBlock) {
        if (closeSheet()) return
        canvas.selection = block.wordRange
        canvas.flash(block.id)
        copy(block.text)
    }

    override fun onSelection(range: IntRange, finished: Boolean) {
        val t = text ?: return
        val n = range.last - range.first + 1
        if (finished) {
            copy(t.textOf(range))
            setStatus("$n ${if (n == 1) "word" else "words"} copied")
        } else {
            setStatus("$n ${if (n == 1) "word" else "words"} selected")
        }
    }

    override fun onTranslatedTapped(block: OcrBlock) {
        if (closeSheet()) return
        canvas.flash(block.id)
        val r = canvas.rendered(block.id)
        copy(r?.text ?: block.text, if (r != null) "Copied translation" else "Copied")
    }

    override fun onEmptyTap() {
        if (closeSheet()) return
        dismiss()
    }

    // ---- Translate ----------------------------------------------------------------------

    private fun startTranslate() {
        val t = text ?: return
        val s = graph.settings.settings.value
        val key = "${s.screenSource}>${s.screenTarget}"
        if (translatedFor == key && translateJob?.isActive != true && missingPacks.isEmpty()) {
            setStatus(doneLabel()); return
        }
        if (translateJob?.isActive == true && translatedFor == key) return
        translateJob?.cancel()
        translatedFor = key
        canvas.clearRendered()
        translateJob = scope.launch {
            try {
                translate(t, s.screenSource, s.screenTarget)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                canvas.pending = emptySet()
                translatedFor = null
                setStatus("Couldn't translate", "Retry") { startTranslate() }
            }
        }
    }

    private suspend fun translate(t: ScreenText, source: String, target: String) {
        if (!tm.loaded.value) tm.refresh()
        setStatus("Detecting language…")
        // Language per block, so a screen mixing languages still translates every part.
        val page = if (source == AUTO_LANGUAGE) tm.identify(t.allText()) else source
        val langs = HashMap<Int, String?>()
        for (b in t.blocks) {
            langs[b.id] = if (source != AUTO_LANGUAGE) source
            else if (b.text.length >= 24) tm.identify(b.text) ?: page
            else page
        }
        val sources = langs.values.filterNotNull().filter { it != target }.toSet()
        sourceLabel = when {
            source != AUTO_LANGUAGE -> null
            page != null -> TranslationManager.displayName(page)
            else -> null
        }
        updateChip()
        if (sources.isEmpty()) {
            missingPacks = emptyList()
            setStatus(if (page == null) "Couldn't tell the language. Choose one in Settings." else "Already in ${TranslationManager.displayName(target)}")
            return
        }
        val missing = (sources + target).filter { !tm.isDownloaded(it) }
        missingPacks = missing
        if (missing.isNotEmpty()) {
            val names = missing.joinToString(" and ") { TranslationManager.displayName(it) }
            setStatus("$names pack not downloaded", "Download") { downloadMissing() }
            return
        }
        val todo = t.blocks.filter { langs[it.id] != null && langs[it.id] != target }.sortedBy { it.box.top }
        canvas.pending = todo.map { it.id }.toSet()
        setStatus("Translating to ${TranslationManager.displayName(target)}…")
        val px = pixels ?: return
        for (b in todo) {
            val out = tm.translate(b.text, langs[b.id]!!, target)
            val r = withContext(Dispatchers.Default) {
                val st = ColorSampler.style(px, pixelsW, pixelsH, b.box)
                TranslatedLayout.build(b, out, st.background, st.text, if (st.bold) faceBold else face, pixelsW, pixelsH, d)
            }
            canvas.putRendered(r)
            canvas.pending = canvas.pending - b.id
        }
        setStatus(doneLabel())
    }

    // The chip already names both languages, so the status stays short enough to fit.
    private fun doneLabel(): String = "Tap text to copy"

    private fun downloadMissing() {
        val packs = missingPacks
        if (packs.isEmpty()) return
        val wifi = graph.settings.settings.value.packsWifiOnly
        val names = packs.joinToString(" and ") { TranslationManager.displayName(it) }
        setStatus(if (wifi) "Downloading $names (waits for Wi-Fi)…" else "Downloading $names…")
        scope.launch {
            for (p in packs) {
                val r = tm.download(p, wifi)
                if (r.isFailure) {
                    setStatus("Download failed. Check your connection.", "Retry") { downloadMissing() }
                    return@launch
                }
            }
            missingPacks = emptyList()
            translatedFor = null
            startTranslate()
        }
    }

    // ---- Language menu ------------------------------------------------------------------

    private fun toggleSheet() { if (!closeSheet()) openSheet() }

    private fun closeSheet(): Boolean {
        val s = sheet ?: return false
        root.removeView(s)
        sheet = null
        return true
    }

    private fun openSheet() {
        val s = graph.settings.settings.value
        val choices = (tm.downloaded.value + s.screenTarget).sortedBy { TranslationManager.displayName(it) }
        val list = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL; setPadding(0, (6 * d).toInt(), 0, (6 * d).toInt()) }
        list.addView(label("Translate to", 12f, inkDim).apply { setPadding((18 * d).toInt(), (6 * d).toInt(), (18 * d).toInt(), (6 * d).toInt()) })
        for (code in choices) {
            val on = code == s.screenTarget
            list.addView(label((if (on) "✓  " else "     ") + TranslationManager.displayName(code), 15f, if (on) accent else ink).apply {
                setPadding((18 * d).toInt(), (11 * d).toInt(), (18 * d).toInt(), (11 * d).toInt())
                setOnClickListener {
                    closeSheet()
                    graph.appScope.launch {
                        graph.settings.update { it.copy(screenTarget = code) }
                        withContext(Dispatchers.Main) { updateChip(); translatedFor = null; startTranslate() }
                    }
                }
            })
        }
        list.addView(label("More languages…", 15f, inkDim).apply {
            setPadding((18 * d).toInt(), (11 * d).toInt(), (18 * d).toInt(), (11 * d).toInt())
            setOnClickListener { openApp(MainActivity.ACTION_OPEN_LANGUAGE_PACKS) }
        })
        val scroll = ScrollView(context).apply {
            background = rounded(Color.argb(240, 22, 21, 20), 20 * d, Color.argb(40, 255, 255, 255))
            elevation = 14 * d
            isVerticalScrollBarEnabled = false
            addView(list)
        }
        val maxH = (wm.maximumWindowMetrics.bounds.height() * 0.45f).toInt()
        val lp = FrameLayout.LayoutParams((240 * d).toInt(), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.END).apply {
            bottomMargin = (panel.layoutParams as FrameLayout.LayoutParams).bottomMargin + panel.height + (8 * d).toInt()
            marginEnd = ((wm.maximumWindowMetrics.bounds.width() - panel.width) / 2)
        }
        scroll.layoutParams = lp
        scroll.alpha = 0f
        scroll.translationY = 10 * d
        root.addView(scroll)
        scroll.post {
            if (scroll.height > maxH) { lp.height = maxH; scroll.layoutParams = lp }
        }
        scroll.animate().alpha(1f).translationY(0f).setDuration(160).start()
        sheet = scroll
    }

    private fun openApp(action: String) {
        dismiss(animated = false)
        runCatching {
            context.startActivity(Intent(context, MainActivity::class.java).setAction(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    // ---- Test hooks: render states without ML Kit (which needs a real device) ---------------

    @androidx.annotation.VisibleForTesting
    internal val windowRoot: View get() = root

    @androidx.annotation.VisibleForTesting
    internal fun previewTranslated(blocks: List<RenderedBlock>, source: String) {
        sourceLabel = source
        applyModeUi(ScreenMode.TRANSLATE)
        blocks.forEach { canvas.putRendered(it) }
        setStatus(doneLabel())
    }

    @androidx.annotation.VisibleForTesting
    internal fun previewSelection(range: IntRange) {
        canvas.selection = range
        onSelection(range, finished = false)
    }

    // ---- Back handling ------------------------------------------------------------------

    private inner class Root(c: Context) : FrameLayout(c) {
        private var callback: Any? = null

        init { isFocusable = true; isFocusableInTouchMode = true }

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            if (Build.VERSION.SDK_INT >= 33) {
                val cb = OnBackInvokedCallback { if (!closeSheet()) dismiss() }
                findOnBackInvokedDispatcher()?.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_OVERLAY, cb)
                callback = cb
            }
        }

        override fun onDetachedFromWindow() {
            if (Build.VERSION.SDK_INT >= 33) {
                (callback as? OnBackInvokedCallback)?.let { findOnBackInvokedDispatcher()?.unregisterOnBackInvokedCallback(it) }
            }
            super.onDetachedFromWindow()
        }

        override fun dispatchKeyEvent(event: KeyEvent): Boolean {
            if (event.keyCode == KeyEvent.KEYCODE_BACK || event.keyCode == KeyEvent.KEYCODE_ESCAPE) {
                if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) { if (!closeSheet()) dismiss() }
                return true
            }
            return super.dispatchKeyEvent(event)
        }
    }
}
