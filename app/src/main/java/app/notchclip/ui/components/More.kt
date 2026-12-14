package app.notchclip.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.notchclip.ui.theme.IconSize
import app.notchclip.ui.theme.Nc
import app.notchclip.ui.theme.Radius
import app.notchclip.ui.theme.Space
import java.text.DateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** A quiet bordered container. No shadows: hierarchy comes from spacing and hairlines. */
@Composable
fun Panel(modifier: Modifier = Modifier, tone: Color? = null, content: @Composable ColumnScope.() -> Unit) {
    val c = Nc.colors
    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Radius.l))
            .background(tone ?: c.surface)
            .border(1.dp, c.hairline, RoundedCornerShape(Radius.l)),
        content = content,
    )
}

/** A compact single-choice control. */
@Composable
fun <T> Segmented(options: List<Pair<T, String>>, selected: T, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    val c = Nc.colors
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(c.surfaceSunken)
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        options.forEach { (value, label) ->
            val on = value == selected
            val bg by animateColorAsState(if (on) c.background else c.surfaceSunken, label = "seg")
            Box(
                Modifier
                    .weight(1f)
                    .heightIn(min = 40.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(bg)
                    .semantics { role = Role.RadioButton; this.selected = on }
                    .clickable { onSelect(value) }
                    .padding(horizontal = Space.s),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, style = Nc.type.label, color = if (on) c.ink else c.inkSecondary, textAlign = TextAlign.Center, maxLines = 1)
            }
        }
    }
}

/** Notice row used for setup steps that still need attention. */
@Composable
fun Notice(title: String, body: String, action: String, onAction: () -> Unit, icon: ImageVector? = null, modifier: Modifier = Modifier) {
    val c = Nc.colors
    Panel(modifier) {
        Row(Modifier.padding(Space.l), verticalAlignment = Alignment.Top) {
            if (icon != null) {
                NcIcon(icon, null, tint = c.accent, size = IconSize.s)
                Spacer(Modifier.width(Space.m))
            }
            Column(Modifier.weight(1f)) {
                Text(title, style = Nc.type.bodyStrong, color = c.ink)
                Spacer(Modifier.height(Space.xs))
                Text(body, style = Nc.type.caption, color = c.inkSecondary)
                Spacer(Modifier.height(Space.s))
                Text(action, style = Nc.type.label, color = c.accent, modifier = Modifier.clickable(role = Role.Button, onClick = onAction).padding(vertical = Space.xs))
            }
        }
    }
}

@Composable
fun ConfirmDialog(title: String, body: String, confirm: String, onConfirm: () -> Unit, onDismiss: () -> Unit, destructive: Boolean = true) {
    val c = Nc.colors
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.surface,
        title = { Text(title, style = Nc.type.heading, color = c.ink) },
        text = { Text(body, style = Nc.type.body, color = c.inkSecondary) },
        confirmButton = { TextAction(confirm, { onConfirm(); onDismiss() }, color = if (destructive) c.accent else c.ink) },
        dismissButton = { TextAction("Cancel", onDismiss, color = c.inkSecondary) },
    )
}

object Fmt {
    fun duration(ms: Long): String {
        val s = (ms / 1000).coerceAtLeast(0)
        return if (s >= 3600) String.format(Locale.US, "%d:%02d:%02d", s / 3600, (s / 60) % 60, s % 60)
        else String.format(Locale.US, "%d:%02d", s / 60, s % 60)
    }

    fun timer(ms: Long): String {
        val s = (ms / 1000).coerceAtLeast(0)
        return String.format(Locale.US, "%02d:%02d", s / 60, s % 60)
    }

    fun whenShort(epochMs: Long, now: Long = System.currentTimeMillis()): String {
        val then = Calendar.getInstance().apply { timeInMillis = epochMs }
        val today = Calendar.getInstance().apply { timeInMillis = now }
        val time = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(epochMs))
        val sameDay = then.get(Calendar.YEAR) == today.get(Calendar.YEAR) && then.get(Calendar.DAY_OF_YEAR) == today.get(Calendar.DAY_OF_YEAR)
        if (sameDay) return "Today, $time"
        today.add(Calendar.DAY_OF_YEAR, -1)
        val yesterday = then.get(Calendar.YEAR) == today.get(Calendar.YEAR) && then.get(Calendar.DAY_OF_YEAR) == today.get(Calendar.DAY_OF_YEAR)
        if (yesterday) return "Yesterday, $time"
        return DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(epochMs)) + ", " + time
    }

    fun whenLong(epochMs: Long): String =
        DateFormat.getDateTimeInstance(DateFormat.LONG, DateFormat.SHORT).format(Date(epochMs))
}
