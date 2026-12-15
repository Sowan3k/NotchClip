package app.notchclip.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/**
 * NotchClip line icons: 24 dp grid, 1.7 dp stroke, round caps and joins.
 * One consistent family drawn for this app (no mixed icon packs).
 */
object NcIcons {
    private fun icon(name: String, vararg paths: String, stroke: Float = 1.7f): ImageVector {
        val b = ImageVector.Builder(name = name, defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
        for (p in paths) {
            b.addPath(
                pathData = PathParser().parsePathString(p).toNodes(),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = stroke,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
        }
        return b.build()
    }

    val Back = icon("back", "M15 5l-7 7 7 7")
    val Close = icon("close", "M6.5 6.5l11 11M17.5 6.5l-11 11")
    val History = icon("history", "M3.5 12a8.5 8.5 0 1 0 17 0a8.5 8.5 0 1 0 -17 0", "M12 7.5V12l3 2")
    val Settings = icon("settings", "M4 7.5h9M19 7.5h1M4 16.5h3M13 16.5h7", "M13 7.5a3 3 0 1 0 6 0a3 3 0 1 0 -6 0", "M7 16.5a3 3 0 1 0 6 0a3 3 0 1 0 -6 0")
    val Copy = icon("copy",
        "M9.5 9h8.5a1.5 1.5 0 0 1 1.5 1.5v8.5a1.5 1.5 0 0 1 -1.5 1.5h-8.5a1.5 1.5 0 0 1 -1.5 -1.5v-8.5a1.5 1.5 0 0 1 1.5 -1.5z",
        "M15.5 9V6a1.5 1.5 0 0 0 -1.5 -1.5h-8.5A1.5 1.5 0 0 0 4 6v8.5A1.5 1.5 0 0 0 5.5 16H8")
    val Share = icon("share", "M12 4v11M8 8l4-4 4 4", "M5 13v5.5A1.5 1.5 0 0 0 6.5 20h11a1.5 1.5 0 0 0 1.5 -1.5V13")
    val Trash = icon("trash", "M4.5 7h15M10 4h4", "M6.5 7l1 12a1.5 1.5 0 0 0 1.5 1.5h6a1.5 1.5 0 0 0 1.5 -1.5l1 -12", "M10 11v5.5M14 11v5.5")
    val Edit = icon("edit", "M4.5 19.5h4l10.5 -10.5a2.1 2.1 0 0 0 -4 -4L4.5 15.5z", "M13.5 6.5l4 4")
    val Pin = icon("pin", "M9 4h6", "M10 4v5.5L7 14h10l-3 -4.5V4", "M12 14v6")
    val Search = icon("search", "M10.5 17a6.5 6.5 0 1 0 0 -13a6.5 6.5 0 0 0 0 13z", "M15.5 15.5L20 20")
    val Check = icon("check", "M5 12.5l4.5 4.5L19 7.5", stroke = 2f)
    val ChevronRight = icon("chevron", "M10 6.5l5.5 5.5 -5.5 5.5")
    val Download = icon("download", "M12 4v11M7.5 10.5L12 15l4.5 -4.5", "M5 19.5h14")
    val Pause = icon("pause", "M9 6.5v11M15 6.5v11", stroke = 2f)
    val Resume = icon("resume", "M8.5 6v12l9.5 -6z")
    val Refresh = icon("refresh", "M19 12a7 7 0 1 1 -2.05 -4.95", "M19 5v4h-4")
    val Mic = icon("mic", "M12 4a3 3 0 0 0 -3 3v5a3 3 0 0 0 6 0V7a3 3 0 0 0 -3 -3z", "M6 11.5a6 6 0 0 0 12 0", "M12 17.5V20")
    val Shake = icon("shake", "M9.5 4.5h5a1.5 1.5 0 0 1 1.5 1.5v12a1.5 1.5 0 0 1 -1.5 1.5h-5A1.5 1.5 0 0 1 8 18V6a1.5 1.5 0 0 1 1.5 -1.5z", "M4.5 9c-1 2 -1 4 0 6M19.5 9c1 2 1 4 0 6")
    val Tile = icon("tile", "M4.5 6a1.5 1.5 0 0 1 1.5 -1.5h3a1.5 1.5 0 0 1 1.5 1.5v3a1.5 1.5 0 0 1 -1.5 1.5h-3A1.5 1.5 0 0 1 4.5 9z", "M13.5 6a1.5 1.5 0 0 1 1.5 -1.5h3a1.5 1.5 0 0 1 1.5 1.5v3a1.5 1.5 0 0 1 -1.5 1.5h-3a1.5 1.5 0 0 1 -1.5 -1.5z", "M4.5 15a1.5 1.5 0 0 1 1.5 -1.5h3a1.5 1.5 0 0 1 1.5 1.5v3a1.5 1.5 0 0 1 -1.5 1.5h-3A1.5 1.5 0 0 1 4.5 18z", "M13.5 15a1.5 1.5 0 0 1 1.5 -1.5h3a1.5 1.5 0 0 1 1.5 1.5v3a1.5 1.5 0 0 1 -1.5 1.5h-3a1.5 1.5 0 0 1 -1.5 -1.5z")
    val Notch = icon("notch", "M3.5 4.5h17", "M9.5 8.5h5a2.5 2.5 0 0 1 0 5h-5a2.5 2.5 0 0 1 0 -5z")
    val Edge = icon("edge", "M7.5 4h8a2 2 0 0 1 2 2v12a2 2 0 0 1 -2 2h-8a2 2 0 0 1 -2 -2V6a2 2 0 0 1 2 -2z", "M14.5 9.5v5", stroke = 1.7f)
    val Home = icon("home", "M4 11l8 -6.5 8 6.5", "M6.5 9.5v9.5a1 1 0 0 0 1 1h9a1 1 0 0 0 1 -1V9.5")
    val Battery = icon("battery", "M5 8h12a1.5 1.5 0 0 1 1.5 1.5v5a1.5 1.5 0 0 1 -1.5 1.5H5a1.5 1.5 0 0 1 -1.5 -1.5v-5A1.5 1.5 0 0 1 5 8z", "M21 11v2")
    val Info = icon("info", "M3.5 12a8.5 8.5 0 1 0 17 0a8.5 8.5 0 1 0 -17 0", "M12 11v5", "M12 8h.01")
    val More = icon("more", "M12 6h.01M12 12h.01M12 18h.01", stroke = 2.6f)
    val Shield = icon("shield", "M12 3.5l7 2.8v5.2c0 4.3 -3 7.6 -7 9c-4 -1.4 -7 -4.7 -7 -9V6.3z", "M9 12l2 2 4 -4")
    val Model = icon("model", "M12 4.5l7.5 3.75L12 12 4.5 8.25z", "M4.5 12l7.5 3.75L19.5 12", "M4.5 15.75L12 19.5l7.5 -3.75")
    val Wave = icon("wave", "M4 11v2M8 8v8M12 5v14M16 9v6M20 11v2")
    val Import = icon("import", "M14 4H7.5A1.5 1.5 0 0 0 6 5.5v13A1.5 1.5 0 0 0 7.5 20h9a1.5 1.5 0 0 0 1.5 -1.5V8z", "M14 4v4h4", "M12 11v6M9.5 14.5L12 17l2.5 -2.5")
    val Clipboard = icon("clipboard", "M9 5H7.5A1.5 1.5 0 0 0 6 6.5v12A1.5 1.5 0 0 0 7.5 20h9a1.5 1.5 0 0 0 1.5 -1.5v-12A1.5 1.5 0 0 0 16.5 5H15", "M9.5 3.5h5a.5 .5 0 0 1 .5 .5v1.5a.5 .5 0 0 1 -.5 .5h-5a.5 .5 0 0 1 -.5 -.5V4a.5 .5 0 0 1 .5 -.5z")
    val Appearance = icon("appearance", "M3.5 12a8.5 8.5 0 1 0 17 0a8.5 8.5 0 1 0 -17 0", "M12 3.5v17", "M12 7.5h4.5M12 12h6M12 16.5h4.5")
    val Haptic = icon("haptic", "M9.5 5h5a1 1 0 0 1 1 1v12a1 1 0 0 1 -1 1h-5a1 1 0 0 1 -1 -1V6a1 1 0 0 1 1 -1z", "M5.5 9v6M2.5 10.5v3M18.5 9v6M21.5 10.5v3")
    val Assistant = icon("assistant", "M3.5 12a8.5 8.5 0 1 0 17 0a8.5 8.5 0 1 0 -17 0", "M12 12h.01", stroke = 1.7f)
    val ScreenText = icon("screentext", "M4.5 8.5V6A1.5 1.5 0 0 1 6 4.5h2.5M15.5 4.5H18A1.5 1.5 0 0 1 19.5 6v2.5M19.5 15.5V18a1.5 1.5 0 0 1 -1.5 1.5h-2.5M8.5 19.5H6A1.5 1.5 0 0 1 4.5 18v-2.5", "M8 10.5h8M8 13.5h5")
    val Translate = icon("translate", "M4 6h9M8.5 4v2M11 6c-.8 3.6 -3.3 6.4 -6.5 8", "M6.5 9.5c1.2 2 3 3.6 5 4.5", "M12.5 20l3.5 -8.5 3.5 8.5M13.7 17.2h4.6")
    val Sliders = icon("sliders", "M5 4v16M12 4v16M19 4v16", "M3 14h4M10 8h4M17 16h4")
}
