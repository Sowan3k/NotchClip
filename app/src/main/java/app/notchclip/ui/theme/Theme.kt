package app.notchclip.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.notchclip.R
import app.notchclip.core.ThemeMode

/**
 * NotchClip design tokens.
 *
 * Palette: warm paper neutrals with one accent, a muted vermilion reserved for recording
 * and the single primary action on a screen. No gradients, no glow.
 */
@Immutable
data class NcColors(
    val background: Color,
    val surface: Color,
    val surfaceSunken: Color,
    val ink: Color,
    val inkSecondary: Color,
    val inkTertiary: Color,
    val hairline: Color,
    val accent: Color,
    val accentPressed: Color,
    val onAccent: Color,
    val accentSoft: Color,
    val positive: Color,
    val warning: Color,
    val capsule: Color,
    val isDark: Boolean,
)

val LightColors = NcColors(
    background = Color(0xFFF5F3EE),
    surface = Color(0xFFFCFBF8),
    surfaceSunken = Color(0xFFEDEAE3),
    ink = Color(0xFF181715),
    inkSecondary = Color(0xFF5D5952),
    inkTertiary = Color(0xFF8E897F),
    hairline = Color(0xFFE2DDD3),
    accent = Color(0xFFD6452B),
    accentPressed = Color(0xFFB93720),
    onAccent = Color(0xFFFFFFFF),
    accentSoft = Color(0xFFF6E2DB),
    positive = Color(0xFF2E7A4E),
    warning = Color(0xFF9A6312),
    capsule = Color(0xFF0B0B0C),
    isDark = false,
)

val DarkColors = NcColors(
    background = Color(0xFF0F0F0E),
    surface = Color(0xFF171715),
    surfaceSunken = Color(0xFF1E1E1B),
    ink = Color(0xFFECE9E3),
    inkSecondary = Color(0xFFA29E95),
    inkTertiary = Color(0xFF6E6B64),
    hairline = Color(0xFF282724),
    accent = Color(0xFFFF6A4A),
    accentPressed = Color(0xFFE85A3B),
    onAccent = Color(0xFF1A0A06),
    accentSoft = Color(0xFF3A1E17),
    positive = Color(0xFF6CC291),
    warning = Color(0xFFE0A14A),
    capsule = Color(0xFF000000),
    isDark = true,
)

val Geist = FontFamily(
    Font(R.font.geist_regular, FontWeight.Normal),
    Font(R.font.geist_medium, FontWeight.Medium),
    Font(R.font.geist_semibold, FontWeight.SemiBold),
)
val GeistMono = FontFamily(Font(R.font.geist_mono_medium, FontWeight.Medium))

@Immutable
data class NcType(
    val display: TextStyle,
    val title: TextStyle,
    val heading: TextStyle,
    val body: TextStyle,
    val bodyStrong: TextStyle,
    val reading: TextStyle,
    val label: TextStyle,
    val caption: TextStyle,
    val overline: TextStyle,
    val mono: TextStyle,
)

val Type = NcType(
    display = TextStyle(fontFamily = Geist, fontWeight = FontWeight.SemiBold, fontSize = 30.sp, lineHeight = 36.sp, letterSpacing = (-0.6).sp),
    title = TextStyle(fontFamily = Geist, fontWeight = FontWeight.SemiBold, fontSize = 21.sp, lineHeight = 27.sp, letterSpacing = (-0.3).sp),
    heading = TextStyle(fontFamily = Geist, fontWeight = FontWeight.Medium, fontSize = 16.sp, lineHeight = 22.sp, letterSpacing = (-0.1).sp),
    body = TextStyle(fontFamily = Geist, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 22.sp),
    bodyStrong = TextStyle(fontFamily = Geist, fontWeight = FontWeight.Medium, fontSize = 15.sp, lineHeight = 22.sp),
    reading = TextStyle(fontFamily = Geist, fontWeight = FontWeight.Normal, fontSize = 17.sp, lineHeight = 27.sp),
    label = TextStyle(fontFamily = Geist, fontWeight = FontWeight.Medium, fontSize = 14.sp, lineHeight = 18.sp),
    caption = TextStyle(fontFamily = Geist, fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 18.sp),
    overline = TextStyle(fontFamily = Geist, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.6.sp),
    mono = TextStyle(fontFamily = GeistMono, fontWeight = FontWeight.Medium, fontSize = 13.sp, lineHeight = 18.sp),
)

/** 4-point spacing scale. */
object Space {
    val xxs = 2.dp
    val xs = 4.dp
    val s = 8.dp
    val m = 12.dp
    val l = 16.dp
    val xl = 20.dp
    val xxl = 24.dp
    val xxxl = 32.dp
    val huge = 48.dp
    /** Horizontal page margin. */
    val page = 20.dp
}

object Radius {
    val s = 8.dp
    val m = 12.dp
    val l = 18.dp
}

object IconSize {
    val s = 18.dp
    val m = 22.dp
    val l = 28.dp
}

/** Motion durations (ms). Springs are used for anything that moves; tweens for fades. */
object Motion {
    const val fast = 140
    const val medium = 240
    const val slow = 380
}

val LocalNc = staticCompositionLocalOf { LightColors }

object Nc {
    val colors: NcColors @Composable get() = LocalNc.current
    val type: NcType get() = Type
}

@Composable
fun NotchClipTheme(mode: ThemeMode = ThemeMode.SYSTEM, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val c = animated(if (dark) DarkColors else LightColors)
    val scheme = if (dark) {
        darkColorScheme(
            primary = c.accent, onPrimary = c.onAccent, background = c.background, onBackground = c.ink,
            surface = c.background, onSurface = c.ink, surfaceVariant = c.surfaceSunken, onSurfaceVariant = c.inkSecondary,
            outline = c.hairline, outlineVariant = c.hairline, surfaceContainerHigh = c.surface, surfaceContainer = c.surface,
            surfaceContainerHighest = c.surfaceSunken, surfaceContainerLow = c.surface, error = c.accent,
        )
    } else {
        lightColorScheme(
            primary = c.accent, onPrimary = c.onAccent, background = c.background, onBackground = c.ink,
            surface = c.background, onSurface = c.ink, surfaceVariant = c.surfaceSunken, onSurfaceVariant = c.inkSecondary,
            outline = c.hairline, outlineVariant = c.hairline, surfaceContainerHigh = c.surface, surfaceContainer = c.surface,
            surfaceContainerHighest = c.surfaceSunken, surfaceContainerLow = c.surface, error = c.accent,
        )
    }
    CompositionLocalProvider(LocalNc provides c) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}

/** Switching light and dark fades every colour over a moment instead of flashing. */
@Composable
private fun animated(t: NcColors): NcColors {
    @Composable fun a(c: Color, l: String) = animateColorAsState(c, tween(420), label = l).value
    return NcColors(
        background = a(t.background, "bg"), surface = a(t.surface, "surface"), surfaceSunken = a(t.surfaceSunken, "sunken"),
        ink = a(t.ink, "ink"), inkSecondary = a(t.inkSecondary, "ink2"), inkTertiary = a(t.inkTertiary, "ink3"),
        hairline = a(t.hairline, "hairline"), accent = a(t.accent, "accent"), accentPressed = a(t.accentPressed, "accentPressed"),
        onAccent = a(t.onAccent, "onAccent"), accentSoft = a(t.accentSoft, "accentSoft"), positive = a(t.positive, "positive"),
        warning = a(t.warning, "warning"), capsule = t.capsule, isDark = t.isDark,
    )
}
