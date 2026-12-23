package app.notchclip.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import app.notchclip.ui.components.LocalBottomBarInset
import app.notchclip.ui.components.NavBarReservedSpace
import app.notchclip.ui.components.NavItem
import app.notchclip.ui.components.NcIcons
import app.notchclip.ui.components.PillNavBar
import app.notchclip.ui.theme.Space
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import app.notchclip.ui.screens.DetailScreen
import app.notchclip.ui.screens.HistoryScreen
import app.notchclip.ui.screens.HomeScreen
import app.notchclip.ui.screens.ModelsScreen
import app.notchclip.ui.screens.OnboardingScreen
import app.notchclip.ui.screens.SettingsScreen
import app.notchclip.ui.screens.SettingsSection
import app.notchclip.ui.screens.SettingsSectionScreen
import app.notchclip.ui.theme.Nc

sealed interface Route {
    data object Onboarding : Route
    data object Home : Route
    data object History : Route
    data class Detail(val id: Long) : Route
    data object Settings : Route
    data class Section(val section: SettingsSection) : Route
    data object Models : Route
}

/** The four destinations in the bottom bar, in bar order. */
val Tabs: List<Route> = listOf(Route.Home, Route.History, Route.Models, Route.Settings)

/**
 * Small explicit back stack. The app has few screens, so a navigation library adds nothing.
 * Tab destinations sit directly above Transcribe (Home), so Back from any tab returns there.
 */
class Navigator(start: Route) {
    val stack = mutableStateListOf(start)
    val current: Route get() = stack.last()
    fun push(r: Route) {
        if (r in Tabs) { switchTab(r); return }
        if (stack.last() != r) stack.add(r)
    }
    fun switchTab(r: Route) {
        if (current == r) return
        stack.clear()
        stack.add(Route.Home)
        if (r != Route.Home) stack.add(r)
    }
    fun pop(): Boolean = if (stack.size > 1) { stack.removeAt(stack.lastIndex); true } else false
    fun replaceAll(r: Route) { stack.clear(); stack.add(r) }
}

private val tabItems = listOf(
    NavItem("Transcribe", NcIcons.Mic),
    NavItem("History", NcIcons.History),
    NavItem("Model", NcIcons.Model),
    NavItem("Settings", NcIcons.Settings),
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppRoot(start: Route, openHistory: Boolean) {
    val nav = remember {
        Navigator(start).also { if (openHistory && start == Route.Home) it.push(Route.History) }
    }
    BackHandler(enabled = nav.stack.size > 1) { nav.pop() }
    val onTab = nav.current in Tabs
    // Hide the bar while the keyboard is open (History search), so it never covers the field.
    val showBar = onTab && !WindowInsets.isImeVisible
    Box(Modifier.fillMaxSize().background(Nc.colors.background)) {
        AnimatedContent(
            targetState = nav.stack.size to nav.current,
            transitionSpec = {
                val from = initialState.second
                val to = targetState.second
                if (from in Tabs && to in Tabs) {
                    // Between tabs: slide toward the tab you picked, so the bar and the page agree.
                    val dir = if (Tabs.indexOf(to) > Tabs.indexOf(from)) 1 else -1
                    (slideInHorizontally(spring(stiffness = 520f, dampingRatio = 0.9f)) { (it * 0.14f * dir).toInt() } + fadeIn(tween(220, delayMillis = 40)))
                        .togetherWith(slideOutHorizontally(tween(220)) { (-it * 0.08f * dir).toInt() } + fadeOut(tween(150)))
                } else if (targetState.first >= initialState.first) {
                    // Opening a screen: it slides in over the current one, which steps back.
                    ((slideInHorizontally(spring(stiffness = 480f, dampingRatio = 0.92f)) { (it * 0.32f).toInt() } + fadeIn(tween(200)))
                        .togetherWith(scaleOut(tween(260), targetScale = 0.94f) + fadeOut(tween(220, delayMillis = 40))))
                        .apply { targetContentZIndex = 1f }
                } else {
                    // Going back: the screen slides away and the one below comes forward.
                    ((scaleIn(spring(stiffness = 420f, dampingRatio = 0.92f), initialScale = 0.94f) + fadeIn(tween(220)))
                        .togetherWith(slideOutHorizontally(tween(240)) { (it * 0.32f).toInt() } + fadeOut(tween(200))))
                        .apply { targetContentZIndex = -1f }
                }
            },
            label = "nav",
        ) { (_, route) ->
            CompositionLocalProvider(LocalBottomBarInset provides if (route in Tabs) NavBarReservedSpace else 0.dp) {
            // Each screen is opaque, so a screen stepping back stays behind the one in front.
            Box(Modifier.fillMaxSize().background(Nc.colors.background)) {
            when (route) {
                Route.Onboarding -> OnboardingScreen(onDone = { nav.replaceAll(Route.Home) })
                Route.Home -> HomeScreen(nav)
                Route.History -> HistoryScreen(nav)
                is Route.Detail -> DetailScreen(route.id, nav)
                Route.Settings -> SettingsScreen(nav)
                is Route.Section -> SettingsSectionScreen(route.section, nav)
                Route.Models -> ModelsScreen(onBack = null)
            }
            }
            }
        }
        AnimatedVisibility(
            visible = showBar,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = fadeIn(tween(160)) + slideInVertically(spring(stiffness = 600f, dampingRatio = 0.85f)) { it / 2 },
            exit = fadeOut(tween(120)) + slideOutVertically(tween(160)) { it / 2 },
        ) {
            PillNavBar(
                items = tabItems,
                selected = Tabs.indexOf(nav.current).coerceAtLeast(0),
                onSelect = { i -> nav.switchTab(Tabs[i]) },
                modifier = Modifier.navigationBarsPadding().padding(start = Space.page, end = Space.page, bottom = Space.m),
            )
        }
    }
}
