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
import androidx.compose.runtime.LaunchedEffect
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
import app.notchclip.ui.screens.LanguagePacksScreen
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
    data object LanguagePacks : Route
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
fun AppRoot(start: Route, pending: Route?, onPendingHandled: () -> Unit) {
    val nav = remember { Navigator(start) }
    // Deep links (launcher shortcut, Screen text overlay). Ignored until onboarding is done.
    LaunchedEffect(pending) {
        val p = pending ?: return@LaunchedEffect
        if (nav.stack.first() != Route.Onboarding) {
            if (p in Tabs) nav.switchTab(p) else {
                nav.switchTab(Route.Settings)
                // Language packs sit under Screen text, so Back returns there.
                if (p == Route.LanguagePacks) nav.push(Route.Section(SettingsSection.SCREEN_TEXT))
                nav.push(p)
            }
        }
        onPendingHandled()
    }
    BackHandler(enabled = nav.stack.size > 1) { nav.pop() }
    val onTab = nav.current in Tabs
    // Hide the bar while the keyboard is open (History search), so it never covers the field.
    val showBar = onTab && !WindowInsets.isImeVisible
    Box(Modifier.fillMaxSize().background(Nc.colors.background)) {
        AnimatedContent(
            targetState = nav.stack.size to nav.current,
            transitionSpec = {
                // Between tabs: a quick cross-fade. Into and out of detail screens: a slide.
                if (initialState.second in Tabs && targetState.second in Tabs) {
                    fadeIn(tween(160)).togetherWith(fadeOut(tween(110)))
                } else {
                    val forward = targetState.first >= initialState.first
                    val dir = if (forward) 1 else -1
                    (slideInHorizontally(spring(stiffness = 700f, dampingRatio = 0.9f)) { it / 6 * dir } + fadeIn(tween(180)))
                        .togetherWith(slideOutHorizontally(tween(180)) { -it / 10 * dir } + fadeOut(tween(120)))
                }
            },
            label = "nav",
        ) { (_, route) ->
            CompositionLocalProvider(LocalBottomBarInset provides if (route in Tabs) NavBarReservedSpace else 0.dp) {
            when (route) {
                Route.Onboarding -> OnboardingScreen(onDone = { nav.replaceAll(Route.Home) })
                Route.Home -> HomeScreen(nav)
                Route.History -> HistoryScreen(nav)
                is Route.Detail -> DetailScreen(route.id, nav)
                Route.Settings -> SettingsScreen(nav)
                is Route.Section -> SettingsSectionScreen(route.section, nav)
                Route.Models -> ModelsScreen(onBack = null)
                Route.LanguagePacks -> LanguagePacksScreen(nav)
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
