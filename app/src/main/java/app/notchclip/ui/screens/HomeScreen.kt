package app.notchclip.ui.screens

import android.content.Context
import android.os.SystemClock
import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.ui.graphics.graphicsLayer
import app.notchclip.core.ThemeMode
import app.notchclip.overlay.CapsuleHealth
import app.notchclip.ui.components.AsciiField
import app.notchclip.ui.components.AsciiMode
import app.notchclip.ui.components.ThemeToggle
import app.notchclip.ui.components.asciiKnob
import app.notchclip.ui.components.asciiQuiet
import app.notchclip.ui.components.rememberAsciiAnchors
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.notchclip.ui.components.LocalBottomBarInset
import app.notchclip.AppGraph
import app.notchclip.R
import app.notchclip.capture.Notifications
import app.notchclip.capture.NotchClipService
import app.notchclip.core.CaptureState
import app.notchclip.core.TriggerSource
import app.notchclip.core.isBusy
import app.notchclip.ui.Navigator
import app.notchclip.ui.Route
import app.notchclip.ui.SystemAccess
import app.notchclip.ui.components.Fmt
import app.notchclip.ui.components.IconAction
import app.notchclip.ui.components.NcIcon
import app.notchclip.ui.components.NcIcons
import app.notchclip.ui.components.NcSwitch
import app.notchclip.ui.components.Notice
import app.notchclip.ui.components.Panel
import app.notchclip.ui.components.LiveRecordButton
import app.notchclip.ui.components.RecordButtonState
import app.notchclip.ui.components.SectionLabel
import app.notchclip.ui.components.StatusDot
import app.notchclip.ui.components.TextAction
import app.notchclip.ui.components.rememberGraph
import app.notchclip.ui.theme.IconSize
import app.notchclip.ui.theme.Nc
import app.notchclip.ui.theme.NcColors
import androidx.compose.ui.graphics.Color
import app.notchclip.ui.theme.Space
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Actions shared by Home, Onboarding and Settings. */
object HomeActions {
    fun setReady(context: Context, graph: AppGraph, on: Boolean) {
        graph.appScope.launch { graph.settings.update { it.copy(readyMode = on) } }
        if (on) graph.controller.startFromForeground(context, NotchClipService.ACTION_ARM, TriggerSource.APP)
        else graph.controller.disarm()
    }

    fun record(context: Context, graph: AppGraph) {
        if (!SystemAccess.hasMic(context)) {
            Toast.makeText(context, "Allow microphone access first", Toast.LENGTH_SHORT).show()
            SystemAccess.appDetails(context); return
        }
        graph.controller.startFromForeground(context, NotchClipService.ACTION_TOGGLE, TriggerSource.APP)
    }

    fun copy(context: Context, graph: AppGraph, text: String) {
        val ok = graph.clipboard.write(text)
        // Android 13+ shows its own clipboard confirmation; avoid a duplicate message there.
        if (!ok) Toast.makeText(context, "Could not copy", Toast.LENGTH_SHORT).show()
        else if (android.os.Build.VERSION.SDK_INT < 33) Toast.makeText(context, "Copied", Toast.LENGTH_SHORT).show()
    }
}

@Composable
fun HomeScreen(nav: Navigator) {
    val graph = rememberGraph()
    val ctx = LocalContext.current
    val c = Nc.colors
    val settings by graph.settings.settings.collectAsStateWithLifecycle()
    val state by graph.controller.state.collectAsStateWithLifecycle()
    val running by graph.controller.serviceRunning.collectAsStateWithLifecycle()
    val active by graph.models.active.collectAsStateWithLifecycle()
    val latest by remember { graph.history.latest() }.collectAsStateWithLifecycle(null)
    var resumeTick by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { resumeTick++ }

    val hasMic = remember(resumeTick) { SystemAccess.hasMic(ctx) }
    val overlayOk = remember(resumeTick) { SystemAccess.canDrawOverlays(ctx) }
    val notifOk = remember(resumeTick) { SystemAccess.notificationsOn(ctx) }
    val ready = settings.readyMode && running
    val capsuleProblem by CapsuleHealth.problem.collectAsStateWithLifecycle()
    val xiaomiBgPopups = remember(resumeTick) { SystemAccess.xiaomiBackgroundPopups(ctx) }
    // Entrance: header, status and panels rise in one after another while the field decodes.
    val appear = remember { Animatable(0f) }
    LaunchedEffect(Unit) { appear.animateTo(1f, tween(560, easing = FastOutSlowInEasing)) }
    fun Modifier.rise(order: Int) = graphicsLayer {
        val p = ((appear.value - order * 0.14f) / 0.6f).coerceIn(0f, 1f)
        alpha = p
        translationY = (1f - p) * 14.dp.toPx()
    }
    val btn = when {
        active == null || !hasMic -> RecordButtonState.Disabled
        state is CaptureState.Recording -> RecordButtonState.Recording
        state.isBusy -> RecordButtonState.Working
        else -> RecordButtonState.Idle
    }
    val anchors = rememberAsciiAnchors()

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(bottom = LocalBottomBarInset.current),
    ) {
        // Header, status and record control share one field of characters behind them.
        Box(Modifier.fillMaxWidth()) {
            val mode = when (btn) {
                RecordButtonState.Recording -> AsciiMode.Recording
                RecordButtonState.Working -> AsciiMode.Working
                RecordButtonState.Disabled -> AsciiMode.Off
                RecordButtonState.Idle -> AsciiMode.Idle
            }
            AsciiField(mode, anchors, level = { graph.controller.level.value }, modifier = Modifier.matchParentSize())
            Column(Modifier.fillMaxWidth()) {
                // Header
                Row(
                    Modifier.fillMaxWidth().padding(start = Space.page, end = Space.s, top = Space.s).rise(0),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Image(painterResource(R.drawable.ic_mark), null, Modifier.size(26.dp).asciiQuiet(anchors, "mark"), colorFilter = ColorFilter.tint(c.ink))
                    Spacer(Modifier.width(Space.s))
                    Text("NotchClip", style = Nc.type.heading, color = c.ink, modifier = Modifier.padding(vertical = Space.m).asciiQuiet(anchors, "title").semantics { heading() })
                    Spacer(Modifier.weight(1f))
                    val dark = c.isDark
                    ThemeToggle(dark, modifier = Modifier.asciiQuiet(anchors, "theme"), onToggle = {
                        graph.appScope.launch { graph.settings.update { it.copy(theme = if (dark) ThemeMode.LIGHT else ThemeMode.DARK) } }
                    })
                }

                // Status line
                Row(Modifier.padding(horizontal = Space.page, vertical = Space.m).rise(1).asciiQuiet(anchors, "status"), verticalAlignment = Alignment.CenterVertically) {
                    val (dot, text) = statusLine(c, state, ready, settings.shakeEnabled, active != null)
                    StatusDot(dot, pulsing = state is CaptureState.Recording)
                    Spacer(Modifier.width(Space.s))
                    Text(text, style = Nc.type.caption, color = c.inkSecondary)
                }

                // Record control
                Column(
                    Modifier.fillMaxWidth().padding(top = 36.dp, bottom = 40.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    LiveRecordButton(btn, onClick = {
                        when {
                            active == null -> nav.push(Route.Models)
                            else -> HomeActions.record(ctx, graph)
                        }
                    }, size = 96.dp, modifier = Modifier.asciiKnob(anchors))
                    Spacer(Modifier.height(Space.l))
                    StateCaption(state, Modifier.asciiQuiet(anchors, "caption"))
                }
            }
        }

        Column(
            Modifier.padding(horizontal = Space.page).rise(2).animateContentSize(spring(stiffness = 500f, dampingRatio = 0.9f)),
            verticalArrangement = Arrangement.spacedBy(Space.m),
        ) {
            if (active == null) {
                Notice(
                    "Speech model needed",
                    "NotchClip transcribes on your phone. Download the English model once (148 MB) and it works offline.",
                    "Download model", { nav.push(Route.Models) }, NcIcons.Download,
                )
            }
            if (!hasMic) {
                Notice("Microphone access is off", "NotchClip needs the microphone to hear you. It only listens while recording.", "Open app settings", { SystemAccess.appDetails(ctx) }, NcIcons.Mic)
            }

            // Ready mode
            Panel {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable(enabled = active != null && hasMic) { HomeActions.setReady(ctx, graph, !ready) }
                        .padding(Space.l),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Ready mode", style = Nc.type.bodyStrong, color = c.ink)
                        Spacer(Modifier.height(2.dp))
                        Text(
                            if (ready) readyHint(settings.shakeEnabled) else "Turn on to record from any app without opening NotchClip.",
                            style = Nc.type.caption, color = c.inkSecondary,
                        )
                    }
                    Spacer(Modifier.width(Space.m))
                    NcSwitch(ready, null, enabled = active != null && hasMic)
                }
            }
            // A downloaded update waits here while the app is open, since installing restarts it.
            val upd by graph.updates.state.collectAsStateWithLifecycle()
            when (val st = upd) {
                is app.notchclip.update.UpdateState.Ready, is app.notchclip.update.UpdateState.NeedsConfirm -> {
                    val v = (st as? app.notchclip.update.UpdateState.Ready)?.release?.versionName
                        ?: (st as app.notchclip.update.UpdateState.NeedsConfirm).release.versionName
                    Notice(
                        "NotchClip $v is ready",
                        "It installs by itself after you leave the app. Install now restarts NotchClip as the new version.",
                        "Install now", { graph.appScope.launch { graph.updates.installReady() } }, NcIcons.Download,
                    )
                }
                else -> Unit
            }
            // The capsule (timer and stop near the camera) fails quietly without these, so say so.
            if (settings.capsuleEnabled && !overlayOk) {
                Notice(
                    "Recording capsule is off",
                    "Allow \"Display over other apps\" so the capsule with the timer and stop button shows near the camera. Recording still works without it.",
                    "Allow", { SystemAccess.openOverlaySettings(ctx) }, NcIcons.Notch,
                )
            } else if (settings.capsuleEnabled && (capsuleProblem == CapsuleHealth.Problem.BLOCKED || xiaomiBgPopups == false)) {
                Notice(
                    "Your phone blocked the recording capsule",
                    if (SystemAccess.isXiaomi) "In Other permissions, allow \"Display pop-up window\" and \"Display pop-up windows while running in the background\" for NotchClip."
                    else "Android refused to show the capsule near the camera. Check that \"Display over other apps\" is allowed for NotchClip.",
                    "Open", { if (SystemAccess.isXiaomi) SystemAccess.openXiaomiPermissions(ctx) else SystemAccess.openOverlaySettings(ctx) }, NcIcons.Notch,
                )
            }
            if (ready && !notifOk) {
                Notice(
                    "Notifications are off",
                    "The Ready notification gives you Record and Stop buttons, and Android uses it to keep NotchClip running.",
                    "Turn on", { SystemAccess.openNotificationSettings(ctx) }, NcIcons.Info,
                )
            }

            // Last transcript
            val last = latest
            if (last != null) {
                Spacer(Modifier.height(Space.s))
                SectionLabel("Last transcript", trailing = { TextAction("All", { nav.push(Route.History) }, color = c.inkSecondary) })
                Panel(Modifier.clickable { nav.push(Route.Detail(last.id)) }) {
                    Column(Modifier.padding(Space.l)) {
                        Text(
                            last.text, style = Nc.type.body, color = c.ink, maxLines = 4, overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(Space.m))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                Fmt.whenShort(last.createdAt) + "  ·  " + Fmt.duration(last.durationMs),
                                style = Nc.type.caption, color = c.inkTertiary, modifier = Modifier.weight(1f),
                            )
                            Row(
                                Modifier.heightIn(min = 40.dp).clickable { HomeActions.copy(ctx, graph, last.text) }.padding(horizontal = Space.s),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                NcIcon(NcIcons.Copy, null, tint = c.ink, size = IconSize.s)
                                Spacer(Modifier.width(Space.xs))
                                Text("Copy", style = Nc.type.label, color = c.ink)
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(Space.xxl))
        }
    }
}

private fun readyHint(shake: Boolean) =
    if (shake) "On. Shake your phone, or use the tile or notification, to start and stop."
    else "On. Use the tile, the notification or the capsule to start and stop."

private fun statusLine(c: NcColors, state: CaptureState, ready: Boolean, shake: Boolean, hasModel: Boolean): Pair<Color, String> = when {
    !hasModel -> c.inkTertiary to "Setup needed"
    state is CaptureState.Recording -> c.accent to "Recording"
    state.isBusy -> c.warning to "Transcribing on device"
    ready -> c.positive to if (shake) "Ready · shake to record" else "Ready"
    else -> c.inkTertiary to "Ready mode is off"
}

@Composable
private fun StateCaption(state: CaptureState, modifier: Modifier = Modifier) {
    val c = Nc.colors
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(state) {
        while (state is CaptureState.Recording) { now = SystemClock.elapsedRealtime(); delay(250) }
    }
    AnimatedContent(
        targetState = when (state) {
            is CaptureState.Recording -> "rec"
            is CaptureState.Stopping, is CaptureState.Transcribing, is CaptureState.Starting -> "work"
            is CaptureState.Copied -> "copied"
            is CaptureState.NoSpeech -> "nospeech"
            is CaptureState.Error -> "error"
            else -> "idle"
        },
        modifier = modifier,
        transitionSpec = {
            (fadeIn(tween(220, delayMillis = 60)) + slideInVertically(spring(stiffness = 600f, dampingRatio = 0.85f)) { it / 3 })
                .togetherWith(fadeOut(tween(120)) + slideOutVertically(tween(160)) { -it / 4 })
        },
        label = "caption",
    ) { key ->
        Box(Modifier.heightIn(min = 44.dp).padding(horizontal = Space.xxl), contentAlignment = Alignment.Center) {
            when (key) {
                "rec" -> {
                    val started = (state as? CaptureState.Recording)?.startedAtMs ?: now
                    Text(Fmt.timer(now - started), style = Nc.type.mono.copy(fontSize = Nc.type.title.fontSize), color = c.ink)
                }
                "work" -> {
                    val p = (state as? CaptureState.Transcribing)?.progress ?: 0f
                    Text(if (p > 0.01f) "Transcribing ${(p * 100).toInt()}%" else "Transcribing…", style = Nc.type.body, color = c.inkSecondary)
                }
                "copied" -> {
                    val s = state as? CaptureState.Copied
                    Text(if (s?.clipboardOk == false) "Saved. Tap Copy below." else "Copied to clipboard", style = Nc.type.body, color = c.ink)
                }
                "nospeech" -> Text("No speech detected", style = Nc.type.body, color = c.inkSecondary)
                "error" -> {
                    val e = state as? CaptureState.Error
                    Text(
                        if (e != null) Notifications.errorTitle(e.reason) + ". " + Notifications.errorDetail(e.reason) else "Something went wrong",
                        style = Nc.type.caption, color = c.accent, textAlign = TextAlign.Center,
                    )
                }
                else -> Text("Tap to record here, or use Ready mode anywhere", style = Nc.type.caption, color = c.inkTertiary, textAlign = TextAlign.Center)
            }
        }
    }
}

