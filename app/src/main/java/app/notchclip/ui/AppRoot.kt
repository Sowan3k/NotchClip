package app.notchclip.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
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

/** Small explicit back stack. The app has few screens, so a navigation library adds nothing. */
class Navigator(start: Route) {
    val stack = mutableStateListOf(start)
    val current: Route get() = stack.last()
    fun push(r: Route) { if (stack.last() != r) stack.add(r) }
    fun pop(): Boolean = if (stack.size > 1) { stack.removeAt(stack.lastIndex); true } else false
    fun replaceAll(r: Route) { stack.clear(); stack.add(r) }
}

@Composable
fun AppRoot(start: Route, openHistory: Boolean) {
    val nav = remember {
        Navigator(start).also { if (openHistory && start == Route.Home) it.push(Route.History) }
    }
    BackHandler(enabled = nav.stack.size > 1) { nav.pop() }
    Box(Modifier.fillMaxSize().background(Nc.colors.background)) {
        AnimatedContent(
            targetState = nav.stack.size to nav.current,
            transitionSpec = {
                val forward = targetState.first >= initialState.first
                val dir = if (forward) 1 else -1
                (slideInHorizontally(spring(stiffness = 700f, dampingRatio = 0.9f)) { it / 6 * dir } + fadeIn(tween(180)))
                    .togetherWith(slideOutHorizontally(tween(180)) { -it / 10 * dir } + fadeOut(tween(120)))
            },
            label = "nav",
        ) { (_, route) ->
            when (route) {
                Route.Onboarding -> OnboardingScreen(onDone = { nav.replaceAll(Route.Home) })
                Route.Home -> HomeScreen(nav)
                Route.History -> HistoryScreen(nav)
                is Route.Detail -> DetailScreen(route.id, nav)
                Route.Settings -> SettingsScreen(nav)
                is Route.Section -> SettingsSectionScreen(route.section, nav)
                Route.Models -> ModelsScreen(onBack = { nav.pop() })
            }
        }
    }
}
