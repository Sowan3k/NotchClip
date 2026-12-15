package app.notchclip.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.notchclip.ui.theme.Nc

/**
 * Space the floating navigation bar takes at the bottom of a tab screen. Scrolling screens add
 * it below their content so the last item can scroll clear of the bar. Zero on other screens.
 */
val LocalBottomBarInset = compositionLocalOf { 0.dp }

/** Height of the bar plus the gap below it; screens add this as bottom content padding. */
val NavBarReservedSpace: Dp = 88.dp

class NavItem(val label: String, val icon: ImageVector)

/**
 * Floating pill-shaped tab bar. A dark capsule slides behind the selected tab; every tab shows
 * an icon and a label so destinations are clear at a glance.
 */
@Composable
fun PillNavBar(items: List<NavItem>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val c = Nc.colors
    val shape = RoundedCornerShape(percent = 50)
    val haptics = LocalHapticFeedback.current
    BoxWithConstraints(
        modifier
            .widthIn(max = 420.dp)
            .fillMaxWidth()
            .height(64.dp)
            .shadow(elevation = 14.dp, shape = shape, ambientColor = c.ink.copy(alpha = 0.18f), spotColor = c.ink.copy(alpha = 0.22f))
            .background(c.surface, shape)
            .border(1.dp, c.hairline, shape)
            .padding(5.dp),
    ) {
        val itemWidth = maxWidth / items.size
        val indicatorX by animateDpAsState(
            targetValue = itemWidth * selected,
            animationSpec = spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow),
            label = "indicator",
        )
        // Sliding indicator behind the selected tab.
        Box(
            Modifier
                .offset(x = indicatorX)
                .width(itemWidth)
                .fillMaxHeight()
                .background(c.ink, shape),
        )
        Row(Modifier.fillMaxWidth().fillMaxHeight().selectableGroup(), horizontalArrangement = Arrangement.Start) {
            items.forEachIndexed { i, item ->
                val isSelected = i == selected
                val tint by animateColorAsState(if (isSelected) c.background else c.inkSecondary, label = "tint")
                Column(
                    Modifier
                        .width(itemWidth)
                        .fillMaxHeight()
                        .selectable(
                            selected = isSelected,
                            onClick = {
                                if (!isSelected) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onSelect(i)
                            },
                            role = Role.Tab,
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    NcIcon(item.icon, null, tint = tint, size = 21.dp)
                    Spacer(Modifier.height(2.dp))
                    Text(item.label, style = Nc.type.caption, color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
