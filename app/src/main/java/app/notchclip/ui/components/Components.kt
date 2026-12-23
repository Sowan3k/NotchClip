package app.notchclip.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.notchclip.ui.theme.IconSize
import app.notchclip.ui.theme.Nc
import app.notchclip.ui.theme.Space

@Composable
fun NcIcon(icon: ImageVector, contentDescription: String?, modifier: Modifier = Modifier, tint: Color = Nc.colors.ink, size: Dp = IconSize.m) {
    Icon(icon, contentDescription, modifier.size(size), tint = tint)
}

/** 48 dp touch target, 22 dp glyph. */
@Composable
fun IconAction(icon: ImageVector, description: String, onClick: () -> Unit, tint: Color = Nc.colors.ink, enabled: Boolean = true) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = description, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        NcIcon(icon, null, tint = if (enabled) tint else Nc.colors.inkTertiary)
    }
}

@Composable
fun TopBar(title: String?, onBack: (() -> Unit)?, actions: @Composable RowScope.() -> Unit = {}) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .height(60.dp)
            .padding(horizontal = Space.xs),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) IconAction(NcIcons.Back, "Back", onBack) else Spacer(Modifier.width(Space.l))
        if (title != null) {
            Text(title, style = Nc.type.heading, color = Nc.colors.ink, modifier = Modifier.weight(1f).padding(start = Space.xs), maxLines = 1, overflow = TextOverflow.Ellipsis)
        } else Spacer(Modifier.weight(1f))
        actions()
    }
}

@Composable
fun Hairline(modifier: Modifier = Modifier, inset: Dp = 0.dp) {
    Box(
        modifier
            .padding(start = inset)
            .fillMaxWidth()
            .height(1.dp)
            .background(Nc.colors.hairline),
    )
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier, trailing: (@Composable () -> Unit)? = null) {
    Row(
        modifier.fillMaxWidth().padding(start = Space.page, end = Space.s, top = Space.xxl, bottom = Space.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text.uppercase(), style = Nc.type.overline, color = Nc.colors.inkTertiary, modifier = Modifier.weight(1f))
        trailing?.invoke()
    }
}

@Composable
fun NcSwitch(checked: Boolean, onCheckedChange: ((Boolean) -> Unit)?, enabled: Boolean = true) {
    val c = Nc.colors
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        enabled = enabled,
        colors = SwitchDefaults.colors(
            checkedThumbColor = c.onAccent,
            checkedTrackColor = c.accent,
            checkedBorderColor = c.accent,
            uncheckedThumbColor = c.inkSecondary,
            uncheckedTrackColor = c.surfaceSunken,
            uncheckedBorderColor = c.hairline,
            disabledCheckedTrackColor = c.accent.copy(alpha = 0.4f),
            disabledUncheckedTrackColor = c.surfaceSunken,
        ),
    )
}

/**
 * A settings-style row. Title, optional supporting text, optional leading icon,
 * and a trailing slot (switch, value, chevron).
 */
@Composable
fun ListRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val c = Nc.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(enabled = enabled, onClick = onClick) else Modifier)
            .heightIn(min = 56.dp)
            .padding(horizontal = Space.page, vertical = Space.m),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            NcIcon(icon, null, tint = if (enabled) c.inkSecondary else c.inkTertiary)
            Spacer(Modifier.width(Space.l))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = Nc.type.bodyStrong, color = if (enabled) c.ink else c.inkTertiary)
            if (subtitle != null) {
                Spacer(Modifier.height(2.dp))
                Text(subtitle, style = Nc.type.caption, color = c.inkSecondary)
            }
        }
        if (trailing != null) {
            Spacer(Modifier.width(Space.m))
            trailing()
        }
    }
}

@Composable
fun SwitchRow(title: String, checked: Boolean, onChange: (Boolean) -> Unit, subtitle: String? = null, icon: ImageVector? = null, enabled: Boolean = true) {
    ListRow(title = title, subtitle = subtitle, icon = icon, enabled = enabled, onClick = { onChange(!checked) }) {
        NcSwitch(checked, onCheckedChange = null, enabled = enabled)
    }
}

@Composable
fun ValueText(text: String) {
    Text(text, style = Nc.type.caption, color = Nc.colors.inkSecondary)
}

@Composable
fun Chevron() = NcIcon(NcIcons.ChevronRight, null, tint = Nc.colors.inkTertiary, size = IconSize.s)

@Composable
private fun pressScale(source: MutableInteractionSource): Float {
    val pressed by source.collectIsPressedAsState()
    val s by animateFloatAsState(if (pressed) 0.97f else 1f, spring(stiffness = 900f), label = "press")
    return s
}

@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, icon: ImageVector? = null) {
    val c = Nc.colors
    val source = remember { MutableInteractionSource() }
    val bg by animateColorAsState(if (enabled) c.ink else c.surfaceSunken, label = "bg")
    Row(
        modifier = modifier
            .scale(pressScale(source))
            .heightIn(min = 52.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(bg)
            .clickable(interactionSource = source, indication = ripple(), enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = Space.xl),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val fg = if (enabled) c.background else c.inkTertiary
        if (icon != null) {
            NcIcon(icon, null, tint = fg, size = IconSize.s)
            Spacer(Modifier.width(Space.s))
        }
        Text(text, style = Nc.type.label, color = fg)
    }
}

@Composable
fun SecondaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, icon: ImageVector? = null) {
    val c = Nc.colors
    val source = remember { MutableInteractionSource() }
    Row(
        modifier = modifier
            .scale(pressScale(source))
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(14.dp))
            .border(1.dp, c.hairline, RoundedCornerShape(14.dp))
            .clickable(interactionSource = source, indication = ripple(), enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = Space.l),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            NcIcon(icon, null, tint = if (enabled) c.ink else c.inkTertiary, size = IconSize.s)
            Spacer(Modifier.width(Space.s))
        }
        Text(text, style = Nc.type.label, color = if (enabled) c.ink else c.inkTertiary)
    }
}

@Composable
fun TextAction(text: String, onClick: () -> Unit, color: Color = Nc.colors.accent, modifier: Modifier = Modifier) {
    Box(
        modifier
            .heightIn(min = 44.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = Space.m),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = Nc.type.label, color = color)
    }
}

@Composable
fun ThinProgress(fraction: Float?, modifier: Modifier = Modifier) {
    val c = Nc.colors
    if (fraction == null) {
        val t = rememberInfiniteTransition(label = "indeterminate")
        val x by t.animateFloat(0f, 1f, infiniteRepeatable(tween(1300, easing = LinearEasing)), label = "x")
        Canvas(modifier.fillMaxWidth().height(3.dp)) {
            drawRoundRect(c.surfaceSunken, cornerRadius = CornerRadius(size.height / 2))
            val w = size.width * 0.3f
            val left = (size.width + w) * x - w
            drawRoundRect(c.ink, topLeft = Offset(left.coerceAtLeast(0f), 0f), size = Size((w + minOf(0f, left)).coerceAtLeast(0f).coerceAtMost(size.width - left.coerceAtLeast(0f)), size.height), cornerRadius = CornerRadius(size.height / 2))
        }
    } else {
        val f by animateFloatAsState(fraction.coerceIn(0f, 1f), tween(300), label = "p")
        Canvas(modifier.fillMaxWidth().height(3.dp)) {
            drawRoundRect(c.surfaceSunken, cornerRadius = CornerRadius(size.height / 2))
            drawRoundRect(c.ink, size = Size(size.width * f, size.height), cornerRadius = CornerRadius(size.height / 2))
        }
    }
}

@Composable
fun NcSlider(
    value: Float,
    onChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    onChangeFinished: (() -> Unit)? = null,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
) {
    val c = Nc.colors
    Slider(
        value = value,
        onValueChange = onChange,
        onValueChangeFinished = onChangeFinished,
        modifier = modifier,
        valueRange = valueRange,
        steps = steps,
        colors = SliderDefaults.colors(
            thumbColor = c.ink,
            activeTrackColor = c.ink,
            inactiveTrackColor = c.surfaceSunken,
            activeTickColor = Color.Transparent,
            inactiveTickColor = Color.Transparent,
        ),
    )
}

/**
 * The main record control. Idle: a vermilion dot in a ring. Recording: the dot morphs
 * into a rounded stop square. Working: a slow rotating arc.
 */
@Composable
fun RecordButton(state: RecordButtonState, onClick: () -> Unit, modifier: Modifier = Modifier, size: Dp = 76.dp, level: Float = 0f) {
    val c = Nc.colors
    val source = remember { MutableInteractionSource() }
    val recording = state == RecordButtonState.Recording
    val morph by animateFloatAsState(if (recording) 1f else 0f, spring(dampingRatio = 0.7f, stiffness = 500f), label = "morph")
    val lv by animateFloatAsState(if (recording) level else 0f, tween(90), label = "lv")
    // The spinner clock runs only while transcribing; an idle button draws no frames.
    val angle = if (state == RecordButtonState.Working) {
        val t = rememberInfiniteTransition(label = "spin")
        t.animateFloat(0f, 360f, infiniteRepeatable(tween(1100, easing = LinearEasing)), label = "a")
    } else null
    val desc = when (state) {
        RecordButtonState.Idle -> "Start recording"
        RecordButtonState.Recording -> "Stop and copy"
        RecordButtonState.Working -> "Transcribing"
        RecordButtonState.Disabled -> "Recording unavailable"
    }
    Box(
        modifier
            .scale(pressScale(source))
            .size(size)
            .clip(CircleShape)
            .clickable(interactionSource = source, indication = ripple(bounded = true), enabled = state != RecordButtonState.Working && state != RecordButtonState.Disabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = desc },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(size)) {
            val r = this.size.minDimension / 2
            val ringW = 2.dp.toPx()
            val ringColor = if (state == RecordButtonState.Disabled) c.hairline else c.ink.copy(alpha = if (c.isDark) 0.9f else 0.88f)
            if (state == RecordButtonState.Working) {
                drawCircle(c.hairline, r - ringW / 2, style = Stroke(ringW))
                drawArc(c.ink, angle?.value ?: 0f, 80f, false, style = Stroke(ringW, cap = androidx.compose.ui.graphics.StrokeCap.Round),
                    topLeft = Offset(ringW / 2, ringW / 2), size = Size(this.size.width - ringW, this.size.height - ringW))
            } else {
                drawCircle(ringColor, r - ringW / 2 - lv * 2.dp.toPx(), style = Stroke(ringW + lv * 3.dp.toPx()))
            }
            val inner = r * 0.62f
            val side = inner * (2f - 0.72f * morph)
            val corner = side / 2 * (1f - 0.62f * morph)
            val color = when (state) {
                RecordButtonState.Disabled -> c.inkTertiary
                RecordButtonState.Working -> c.inkTertiary
                else -> c.accent
            }
            if (state != RecordButtonState.Working) {
                drawRoundRect(color, topLeft = Offset(center.x - side / 2, center.y - side / 2), size = Size(side, side), cornerRadius = CornerRadius(corner))
            }
        }
    }
}

enum class RecordButtonState { Idle, Recording, Working, Disabled }

@Composable
fun StatusDot(color: Color, pulsing: Boolean = false) {
    if (!pulsing) {
        Canvas(Modifier.size(8.dp)) { drawCircle(color) }
        return
    }
    val t = rememberInfiniteTransition(label = "dot")
    val a by t.animateFloat(1f, 0.45f, infiniteRepeatable(tween(900, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "a")
    Canvas(Modifier.size(8.dp)) { drawCircle(color.copy(alpha = color.alpha * a)) }
}

/** Local helper so screens can get the application graph. */
@Composable
fun rememberGraph(): app.notchclip.AppGraph {
    val ctx = LocalContext.current.applicationContext
    return remember { (ctx as app.notchclip.NotchClipApp).graph }
}

/**
 * Record button fed by the live microphone level. The level is read here only, so a level
 * update (many times a second) redraws just this button, not the whole screen.
 */
@Composable
fun LiveRecordButton(state: RecordButtonState, onClick: () -> Unit, modifier: Modifier = Modifier, size: Dp = 76.dp) {
    val graph = rememberGraph()
    val level by graph.controller.level.collectAsState()
    RecordButton(state, onClick, modifier, size, if (state == RecordButtonState.Recording) level else 0f)
}
