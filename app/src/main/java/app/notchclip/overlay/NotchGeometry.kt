package app.notchclip.overlay

import android.content.Context
import android.graphics.Rect
import android.os.Build
import android.view.WindowInsets
import android.view.WindowManager

/** Where the capsule hangs: horizontally aligned with the camera, vertically just below the status bar. */
data class NotchAnchor(val centerX: Int, val topY: Int, val screenWidth: Int, val screenHeight: Int, val hasCutout: Boolean)

object NotchGeometry {

    /** Pure placement logic (unit tested). */
    fun compute(
        screenWidth: Int,
        screenHeight: Int,
        statusBarTop: Int,
        topCutouts: List<Rect>,
        alignToCamera: Boolean,
        gapPx: Int,
        capsuleHalfWidthPx: Int,
    ): NotchAnchor {
        val cut = topCutouts.filter { it.top <= 0 + 2 && it.width() < screenWidth * 0.9 }.minByOrNull { it.top }
        val cutoutBottom = cut?.bottom ?: 0
        val top = maxOf(statusBarTop, cutoutBottom) + gapPx
        val rawX = if (alignToCamera && cut != null) cut.centerX() else screenWidth / 2
        // Keep the whole capsule on screen even for a corner punch-hole.
        val margin = capsuleHalfWidthPx + gapPx
        val x = if (screenWidth > 2 * margin) rawX.coerceIn(margin, screenWidth - margin) else screenWidth / 2
        return NotchAnchor(x, top, screenWidth, screenHeight, cut != null)
    }

    fun current(context: Context, alignToCamera: Boolean, gapPx: Int, capsuleHalfWidthPx: Int): NotchAnchor {
        val wm = context.getSystemService(WindowManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val metrics = wm.currentWindowMetrics
            val bounds = metrics.bounds
            val insets = metrics.windowInsets
            val status = insets.getInsetsIgnoringVisibility(WindowInsets.Type.statusBars()).top
            val cutout = insets.displayCutout
            val rects = cutout?.boundingRects?.filter { it.top <= 2 } ?: emptyList()
            return compute(bounds.width(), bounds.height(), status, rects, alignToCamera, gapPx, capsuleHalfWidthPx)
        }
        val dm = context.resources.displayMetrics
        val resId = context.resources.getIdentifier("status_bar_height", "dimen", "android")
        val status = if (resId > 0) context.resources.getDimensionPixelSize(resId) else (24 * dm.density).toInt()
        @Suppress("DEPRECATION")
        val rects = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            wm.defaultDisplay.cutout?.boundingRects?.filter { it.top <= 2 } ?: emptyList()
        } else emptyList()
        return compute(dm.widthPixels, dm.heightPixels, status, rects, alignToCamera, gapPx, capsuleHalfWidthPx)
    }
}
