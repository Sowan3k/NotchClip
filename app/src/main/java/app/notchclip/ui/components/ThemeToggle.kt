package app.notchclip.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** Sun / moon button. The icon turns and swaps while the colours fade. */
@Composable
fun ThemeToggle(dark: Boolean, onToggle: () -> Unit, modifier: Modifier = Modifier) {
    val label = if (dark) "Switch to light mode" else "Switch to dark mode"
    val turn by animateFloatAsState(if (dark) 0f else -180f, spring(dampingRatio = 0.62f, stiffness = 260f), label = "turn")
    Box(
        modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClickLabel = label, onClick = onToggle)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        AnimatedContent(
            targetState = dark,
            modifier = Modifier.graphicsLayer { rotationZ = turn },
            transitionSpec = {
                (fadeIn(tween(220, delayMillis = 60)) + scaleIn(spring(dampingRatio = 0.6f, stiffness = 400f), initialScale = 0.5f))
                    .togetherWith(fadeOut(tween(140)) + scaleOut(tween(160), targetScale = 0.5f))
            },
            label = "themeIcon",
        ) { d -> NcIcon(if (d) NcIcons.Sun else NcIcons.Moon, null) }
    }
}
