package app.notchclip.ui.screens

import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.notchclip.ui.components.LocalBottomBarInset
import app.notchclip.BuildConfig
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextAlign
import app.notchclip.ui.components.AsciiWave
import app.notchclip.ui.components.AsciiArt
import kotlin.math.roundToInt
import app.notchclip.core.Retention
import app.notchclip.core.Accuracy
import app.notchclip.core.AppSettings
import app.notchclip.core.CapsuleAlign
import app.notchclip.core.EdgeSide
import app.notchclip.core.MicSource
import app.notchclip.core.ThemeMode
import app.notchclip.shake.ShakeSensor
import app.notchclip.ui.Navigator
import app.notchclip.ui.Route
import app.notchclip.ui.SystemAccess
import app.notchclip.ui.components.Chevron
import app.notchclip.ui.components.Fmt
import app.notchclip.ui.components.ConfirmDialog
import app.notchclip.ui.components.Hairline
import app.notchclip.ui.components.ListRow
import app.notchclip.ui.components.NcIcons
import app.notchclip.ui.components.NcSlider
import app.notchclip.ui.components.Panel
import app.notchclip.ui.components.SectionLabel
import app.notchclip.ui.components.Segmented
import app.notchclip.ui.components.SwitchRow
import app.notchclip.ui.components.TextAction
import app.notchclip.ui.components.ThinProgress
import app.notchclip.ui.components.TopBar
import app.notchclip.ui.components.ValueText
import app.notchclip.ui.components.rememberGraph
import app.notchclip.ui.theme.Nc
import app.notchclip.ui.theme.Space
import kotlinx.coroutines.launch

enum class SettingsSection(val title: String) {
    SHORTCUTS("Shortcuts"),
    CAPSULE("Notch capsule"),
    TRANSCRIPTION("Transcription"),
    HISTORY("History & privacy"),
    RELIABILITY("Reliability"),
    APPEARANCE("Appearance"),
    UPDATES("Updates"),
    ABOUT("About"),
}

@Composable
fun SettingsScreen(nav: Navigator) {
    val graph = rememberGraph()
    val s by graph.settings.settings.collectAsStateWithLifecycle()
    val active by graph.models.active.collectAsStateWithLifecycle()
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TopBar("Settings", onBack = null)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = LocalBottomBarInset.current)) {
            fun go(x: SettingsSection) = nav.push(Route.Section(x))
            ListRow("Speech model", subtitle = active?.title ?: "Not installed", icon = NcIcons.Model, onClick = { nav.push(Route.Models) }) { Chevron() }
            ListRow("Shortcuts", subtitle = shortcutSummary(s), icon = NcIcons.Shake, onClick = { go(SettingsSection.SHORTCUTS) }) { Chevron() }
            ListRow("Notch capsule", subtitle = if (s.capsuleEnabled) "Shown while recording" else "Off", icon = NcIcons.Notch, onClick = { go(SettingsSection.CAPSULE) }) { Chevron() }
            ListRow("Transcription", subtitle = if (s.accuracy == Accuracy.BEST) "Thorough" else "Fast", icon = NcIcons.Wave, onClick = { go(SettingsSection.TRANSCRIPTION) }) { Chevron() }
            ListRow("History & privacy", subtitle = if (s.saveHistory) "Saved on this phone only" else "Not saved", icon = NcIcons.Shield, onClick = { go(SettingsSection.HISTORY) }) { Chevron() }
            ListRow("Reliability", subtitle = "Battery, notifications, restart", icon = NcIcons.Battery, onClick = { go(SettingsSection.RELIABILITY) }) { Chevron() }
            ListRow("Appearance", subtitle = when (s.theme) { ThemeMode.SYSTEM -> "System"; ThemeMode.LIGHT -> "Light"; ThemeMode.DARK -> "Dark" }, icon = NcIcons.Appearance, onClick = { go(SettingsSection.APPEARANCE) }) { Chevron() }
            val upd by rememberGraph().updates.state.collectAsStateWithLifecycle()
            ListRow("Updates", subtitle = updateSummary(upd, s.autoUpdate), icon = NcIcons.Download, onClick = { go(SettingsSection.UPDATES) }) { Chevron() }
            ListRow("About", subtitle = "Version ${BuildConfig.VERSION_NAME}", icon = NcIcons.Info, onClick = { go(SettingsSection.ABOUT) }) { Chevron() }
            // A quiet sign-off in the space under the list.
            Spacer(Modifier.height(Space.huge))
            AsciiWave(height = 56.dp)
            Spacer(Modifier.height(Space.m))
            Text(
                "NotchClip · speech to clipboard, on this phone",
                style = Nc.type.caption, color = Nc.colors.inkTertiary,
                modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(Space.xxl))
        }
    }
}

private fun shortcutSummary(s: AppSettings): String {
    val on = buildList {
        if (s.shakeEnabled) add("Shake")
        add("Tile"); add("Notification")
        if (s.edgeButton) add("Edge button")
        if (s.notchTrigger) add("Notch tap")
    }
    return on.joinToString(", ")
}

@Composable
fun SettingsSectionScreen(section: SettingsSection, nav: Navigator) {
    val graph = rememberGraph()
    val s by graph.settings.settings.collectAsStateWithLifecycle()
    fun set(f: (AppSettings) -> AppSettings) { graph.appScope.launch { graph.settings.update(f) } }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TopBar(section.title, onBack = { nav.pop() })
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).navigationBarsPadding()) {
            when (section) {
                SettingsSection.SHORTCUTS -> ShortcutsSection(s, ::set)
                SettingsSection.CAPSULE -> CapsuleSection(s, ::set)
                SettingsSection.TRANSCRIPTION -> TranscriptionSection(s, ::set)
                SettingsSection.HISTORY -> HistorySection(s, ::set)
                SettingsSection.RELIABILITY -> ReliabilitySection(s, ::set)
                SettingsSection.APPEARANCE -> Column(Modifier.padding(Space.page)) {
                    Segmented(listOf(ThemeMode.SYSTEM to "System", ThemeMode.LIGHT to "Light", ThemeMode.DARK to "Dark"), s.theme, { v -> set { it.copy(theme = v) } })
                }
                SettingsSection.UPDATES -> UpdatesSection(s, ::set)
                SettingsSection.ABOUT -> AboutSection()
            }
            Spacer(Modifier.height(Space.xxl))
        }
    }
}

@Composable
private fun Caption(text: String) =
    Text(text, style = Nc.type.caption, color = Nc.colors.inkSecondary, modifier = Modifier.padding(horizontal = Space.page, vertical = Space.xs))

@Composable
private fun ShortcutsSection(s: AppSettings, set: ((AppSettings) -> AppSettings) -> Unit) {
    val ctx = LocalContext.current
    val c = Nc.colors
    val hasAccel = remember { SystemAccess.hasAccelerometer(ctx) }
    Caption("Shortcuts work while Ready mode is on. NotchClip never uses the power button, volume keys, screenshot or emergency gestures.")
    SectionLabel("Shake", Modifier.padding(horizontal = Space.page, vertical = Space.s))
    SwitchRow("Shake to record", s.shakeEnabled, { v -> set { it.copy(shakeEnabled = v) } },
        subtitle = if (hasAccel) "Two quick shakes start. Shake again to stop." else "This phone has no motion sensor.",
        icon = NcIcons.Shake, enabled = hasAccel)
    if (s.shakeEnabled && hasAccel) {
        var local by remember(s.shakeSensitivity) { mutableFloatStateOf(s.shakeSensitivity) }
        Column(Modifier.padding(horizontal = Space.page)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Sensitivity", style = Nc.type.label, color = c.ink, modifier = Modifier.weight(1f))
                ValueText(when { local < 0.34f -> "Firm shake"; local < 0.67f -> "Normal"; else -> "Light shake" })
            }
            NcSlider(local, { local = it }, onChangeFinished = { set { it.copy(shakeSensitivity = local) } })
            ShakeTest(local)
        }
    }
    SectionLabel("Other ways to start", Modifier.padding(horizontal = Space.page, vertical = Space.s))
    ListRow("Quick Settings tile", subtitle = "Pull down the shade and tap NotchClip.", icon = NcIcons.Tile,
        onClick = {
            if (SystemAccess.canRequestTile) SystemAccess.requestTile(ctx) { r -> if (r == true) Toast.makeText(ctx, "Tile added", Toast.LENGTH_SHORT).show() }
            else Toast.makeText(ctx, "Edit your Quick Settings and drag NotchClip in.", Toast.LENGTH_LONG).show()
        }) { TextAction("Add", {
            if (SystemAccess.canRequestTile) SystemAccess.requestTile(ctx) { }
            else Toast.makeText(ctx, "Edit your Quick Settings and drag NotchClip in.", Toast.LENGTH_LONG).show()
        }) }
    ListRow("Home screen widget", subtitle = "One tap to start or stop.", icon = NcIcons.Home,
        onClick = { if (!SystemAccess.canPinWidget(ctx) || !SystemAccess.pinWidget(ctx)) Toast.makeText(ctx, "Long-press your home screen, choose Widgets, then NotchClip.", Toast.LENGTH_LONG).show() }) { Chevron() }
    SwitchRow("Edge button", s.edgeButton, { v ->
        set { it.copy(edgeButton = v) }
        if (v && !SystemAccess.canDrawOverlays(ctx)) SystemAccess.openOverlaySettings(ctx)
    }, subtitle = "A small handle on the screen edge. Drag to move it.", icon = NcIcons.Edge)
    if (s.edgeButton) Column(Modifier.padding(horizontal = Space.page, vertical = Space.s)) {
        Segmented(listOf(EdgeSide.LEFT to "Left edge", EdgeSide.RIGHT to "Right edge"), s.edgeSide, { v -> set { it.copy(edgeSide = v) } })
    }
    SwitchRow("Tap near the camera", s.notchTrigger, { v ->
        set { it.copy(notchTrigger = v) }
        if (v && !SystemAccess.canDrawOverlays(ctx)) SystemAccess.openOverlaySettings(ctx)
    }, subtitle = "Double-tap a small area just below the camera to start. It covers only that spot.", icon = NcIcons.Notch)
    ListRow("Assistant gesture", subtitle = "Optional: choose NotchClip as your assistant app so the assistant gesture starts recording.", icon = NcIcons.Assistant,
        onClick = { SystemAccess.openAssistantSettings(ctx) }) { Chevron() }
    SwitchRow("Haptics", s.haptics, { v -> set { it.copy(haptics = v) } }, subtitle = "A short tick on start, stop and copy.", icon = NcIcons.Haptic)
}

@Composable
private fun ShakeTest(sensitivity: Float) {
    val ctx = LocalContext.current
    val graph = rememberGraph()
    val c = Nc.colors
    var testing by remember { mutableStateOf(false) }
    var count by remember { mutableIntStateOf(0) }
    var meter by remember { mutableFloatStateOf(0f) }
    Panel(Modifier.padding(vertical = Space.s)) {
        Column(Modifier.padding(Space.l)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    when { !testing -> "Try your shake here. Nothing is recorded."; count == 0 -> "Shake the phone now…"; else -> "Detected ✓  ($count)" },
                    style = Nc.type.body, color = if (count > 0) c.positive else c.ink, modifier = Modifier.weight(1f),
                )
                TextAction(if (testing) "Done" else "Test", { testing = !testing; count = 0 })
            }
            if (testing) {
                Spacer(Modifier.height(Space.s))
                ThinProgress(meter)
                DisposableEffect(sensitivity) {
                    graph.controller.suppressShake = true
                    val threshold = 20f - sensitivity * 11f
                    val sensor = ShakeSensor(ctx) { ContextMainPost.post { count++ } }
                    sensor.setSensitivity(sensitivity)
                    sensor.onLevel = { m -> ContextMainPost.post { meter = (m / threshold).coerceIn(0f, 1f) } }
                    sensor.start()
                    onDispose { sensor.stop(); graph.controller.suppressShake = false }
                }
            }
        }
    }
}

private object ContextMainPost {
    private val h = android.os.Handler(android.os.Looper.getMainLooper())
    fun post(r: () -> Unit) { h.post(r) }
}

@Composable
private fun CapsuleSection(s: AppSettings, set: ((AppSettings) -> AppSettings) -> Unit) {
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { tick++ }
    val overlay = remember(tick) { SystemAccess.canDrawOverlays(ctx) }
    Caption("A small black capsule appears next to the camera while you record. The app you're watching keeps playing and stays usable.")
    SwitchRow("Show capsule", s.capsuleEnabled, { v -> set { it.copy(capsuleEnabled = v) } }, icon = NcIcons.Notch)
    if (s.capsuleEnabled && !overlay) {
        ListRow("Allow display over other apps", subtitle = "Needed for the capsule. Recording works without it.", onClick = { SystemAccess.openOverlaySettings(ctx) }) { TextAction("Allow", { SystemAccess.openOverlaySettings(ctx) }) }
    }
    // A capsule shown from here, the same way a recording shows it, so you can see it works.
    val graph = rememberGraph()
    val tester = remember {
        app.notchclip.overlay.OverlayManager(ctx.applicationContext, graph, object : app.notchclip.overlay.OverlayManager.Actions {
            override fun onCapsuleTap() = Unit
            override fun onCapsuleCancel() = Unit
            override fun onCapsuleStop() = Unit
            override fun onTrigger(source: app.notchclip.core.TriggerSource) = Unit
            override fun onEdgeMoved(yFraction: Float) = Unit
            override fun onEdgeHidden() = Unit
        })
    }
    DisposableEffect(Unit) { onDispose { tester.removeAll() } }
    var testResult by remember { mutableStateOf<String?>(null) }
    fun runTest() {
        tester.applySettings(s)
        testResult = when (tester.preview()) {
            app.notchclip.overlay.CapsuleHealth.Problem.NONE ->
                "Shown at the top. If you didn't see it, your phone hid it: check the pop-up permissions below."
            app.notchclip.overlay.CapsuleHealth.Problem.NO_PERMISSION ->
                "Not shown: \"Display over other apps\" is off. Tap Allow above."
            app.notchclip.overlay.CapsuleHealth.Problem.BLOCKED ->
                "Not shown: Android refused the window (${app.notchclip.overlay.CapsuleHealth.blockedBy ?: "unknown"})."
        }
    }
    ListRow(
        "Test the capsule",
        subtitle = testResult ?: "Shows it next to the camera for a few seconds, like during a recording.",
        icon = NcIcons.Notch,
        enabled = s.capsuleEnabled,
        onClick = { runTest() },
    ) { if (s.capsuleEnabled) TextAction("Test", { runTest() }) }
    if (SystemAccess.isXiaomi) {
        val bg = remember(tick) { SystemAccess.xiaomiBackgroundPopups(ctx) }
        ListRow(
            "HyperOS pop-up permissions",
            subtitle = when (bg) {
                false -> "Off: HyperOS blocks NotchClip's pop-ups in the background, so the capsule can't show over other apps. Open Other permissions and allow \"Display pop-up window\" and \"Display pop-up windows while running in the background\"."
                true -> "Background pop-ups are allowed. If the capsule still doesn't show, check \"Display pop-up window\" in Other permissions too."
                null -> "On Xiaomi phones, open Other permissions and allow \"Display pop-up window\" and \"Display pop-up windows while running in the background\". Without them HyperOS hides the capsule."
            },
            icon = NcIcons.Info,
            onClick = { SystemAccess.openXiaomiPermissions(ctx) },
        ) { Chevron() }
    }
    SwitchRow("Show timer", s.capsuleTimer, { v -> set { it.copy(capsuleTimer = v) } }, enabled = s.capsuleEnabled)
    Column(Modifier.padding(horizontal = Space.page, vertical = Space.s)) {
        Text("Position", style = Nc.type.label, color = Nc.colors.ink)
        Spacer(Modifier.height(Space.s))
        Segmented(listOf(CapsuleAlign.CAMERA to "At the camera", CapsuleAlign.CENTER to "Top center"), s.capsuleAlign, { v -> set { it.copy(capsuleAlign = v) } })
    }
    Caption("Tap the capsule to stop and copy. Long-press it to cancel.")
}

@Composable
private fun TranscriptionSection(s: AppSettings, set: ((AppSettings) -> AppSettings) -> Unit) {
    Column(Modifier.padding(horizontal = Space.page, vertical = Space.s)) {
        Text("Accuracy", style = Nc.type.label, color = Nc.colors.ink)
        Spacer(Modifier.height(Space.s))
        Segmented(listOf(Accuracy.FAST to "Fast", Accuracy.BEST to "Thorough"), s.accuracy, { v -> set { it.copy(accuracy = v) } })
    }
    Caption("Fast is recommended. Thorough compares several wordings for each phrase and takes longer, with no clear accuracy gain in testing.")
    Column(Modifier.padding(horizontal = Space.page, vertical = Space.s)) {
        Text("Microphone input", style = Nc.type.label, color = Nc.colors.ink)
        Spacer(Modifier.height(Space.s))
        Segmented(listOf(MicSource.VOICE_RECOGNITION to "Speech", MicSource.MIC to "Standard", MicSource.UNPROCESSED to "Raw"), s.micSource, { v -> set { it.copy(micSource = v) } })
    }
    Caption("Speech suits voices from your phone's speaker and people nearby. Try Raw if words are missed, or Standard if your phone records too quietly.")
    SwitchRow("Copy automatically", s.autoCopy, { v -> set { it.copy(autoCopy = v) } }, subtitle = "Put the text on the clipboard as soon as it's ready.")
    SwitchRow("Remove filler words", s.removeFillers, { v -> set { it.copy(removeFillers = v) } }, subtitle = "Drops um, uh and similar. Nothing else is changed.")
    SwitchRow("Paragraphs", s.paragraphs, { v -> set { it.copy(paragraphs = v) } }, subtitle = "Start a new paragraph at long pauses.")
    SwitchRow("Append mode", s.appendMode, { v -> set { it.copy(appendMode = v) } }, subtitle = "Add to your last NotchClip text from the past 15 minutes instead of replacing it.")
    Column(Modifier.padding(horizontal = Space.page, vertical = Space.s)) {
        Text("Longest recording", style = Nc.type.label, color = Nc.colors.ink)
        Spacer(Modifier.height(Space.s))
        Segmented(listOf(5 to "5 min", 15 to "15 min", 30 to "30 min"), s.maxMinutes, { v -> set { it.copy(maxMinutes = v) } })
    }
}

@Composable
private fun HistorySection(s: AppSettings, set: ((AppSettings) -> AppSettings) -> Unit) {
    val graph = rememberGraph()
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    var confirm by remember { mutableStateOf(false) }
    Caption("Everything stays on this phone. NotchClip has no account, no analytics and no ads, and it never uploads audio or text. Recordings are deleted right after transcription.")
    SwitchRow("Save history", s.saveHistory, { v -> set { it.copy(saveHistory = v) } })

    // Auto-delete: a switch, then a slider from 1 day to 3 months. Nothing is deleted while you
    // drag; when you let go, NotchClip asks first if the new setting would remove transcripts.
    val current = s.historyRetentionDays
    var lastDays by remember { mutableIntStateOf(if (current > 0) Retention.clamp(current) else Retention.DEFAULT_DAYS) }
    var local by remember(current) { mutableFloatStateOf((if (current > 0) Retention.clamp(current) else lastDays).toFloat()) }
    var pending by remember { mutableStateOf<Pair<Int, Int>?>(null) } // days to that many deletions
    fun request(days: Int) {
        scope.launch {
            val n = graph.history.countExpired(days)
            if (n > 0) pending = days to n
            else { lastDays = days; set { it.copy(historyRetentionDays = days) } }
        }
    }
    SwitchRow(
        "Delete automatically", current > 0,
        { on -> if (on) request(lastDays) else set { it.copy(historyRetentionDays = 0) } },
        subtitle = if (current > 0) "Transcripts older than ${Retention.label(current)} are deleted. Pinned ones are kept."
        else "Off. Transcripts stay until you delete them.",
    )
    if (current > 0) {
        Column(Modifier.padding(horizontal = Space.page, vertical = Space.xs)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Keep for", style = Nc.type.label, color = Nc.colors.inkSecondary, modifier = Modifier.weight(1f))
                Text(Retention.label(local.roundToInt()), style = Nc.type.bodyStrong, color = Nc.colors.ink)
            }
            NcSlider(
                local, { local = it },
                valueRange = Retention.MIN_DAYS.toFloat()..Retention.MAX_DAYS.toFloat(),
                steps = Retention.MAX_DAYS - Retention.MIN_DAYS - 1,
                onChangeFinished = { val d = local.roundToInt(); if (d != current) request(d) },
            )
            Row {
                Text("1 day", style = Nc.type.caption, color = Nc.colors.inkTertiary, modifier = Modifier.weight(1f))
                Text("3 months", style = Nc.type.caption, color = Nc.colors.inkTertiary)
            }
        }
    }
    pending?.let { (days, n) ->
        ConfirmDialog(
            "Delete $n ${if (n == 1) "transcript" else "transcripts"}?",
            "${if (n == 1) "It's" else "They're"} older than ${Retention.label(days)}. Pinned transcripts are kept.",
            "Delete",
            onConfirm = {
                lastDays = days
                set { it.copy(historyRetentionDays = days) }
                scope.launch { graph.history.applyRetention(days) }
                pending = null
            },
            onDismiss = { pending = null; local = (if (current > 0) current else lastDays).toFloat() },
        )
    }
    SwitchRow("Keep audio", s.keepAudio, { v -> set { it.copy(keepAudio = v) } }, subtitle = "Store the recording with each transcript. Off by default.")
    Hairline(Modifier.padding(vertical = Space.s))
    ListRow("Clear history", subtitle = "Delete every transcript now.", onClick = { confirm = true })
    if (confirm) ConfirmDialog("Clear all history?", "Every transcript, pinned ones included, is deleted from this phone.", "Clear all",
        onConfirm = { scope.launch { graph.history.clear(); Toast.makeText(ctx, "History cleared", Toast.LENGTH_SHORT).show() } },
        onDismiss = { confirm = false })
}

@Composable
private fun ReliabilitySection(s: AppSettings, set: ((AppSettings) -> AppSettings) -> Unit) {
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { tick++ }
    val battery = remember(tick) { SystemAccess.batteryUnrestricted(ctx) }
    val notif = remember(tick) { SystemAccess.notificationsOn(ctx) }
    Caption("Android may stop background apps to save battery. These settings help Ready mode stay on.")
    ListRow("Battery", subtitle = if (battery) "Unrestricted" else "Optimised. Android may close Ready mode.", icon = NcIcons.Battery, onClick = { SystemAccess.openBatterySettings(ctx) }) { if (battery) ValueText("OK") else Chevron() }
    ListRow("Notifications", subtitle = if (notif) "On" else "Off. The Ready notification can't show.", icon = NcIcons.Info, onClick = { SystemAccess.openNotificationSettings(ctx) }) { if (notif) ValueText("OK") else Chevron() }
    ListRow("Hide the Ready notification",
        subtitle = "Android shows a notification while NotchClip waits for a shake. Turn off \"Ready mode\" here to hide it. Recording alerts still show.",
        icon = NcIcons.Info, onClick = { SystemAccess.openChannelSettings(ctx, app.notchclip.capture.Notifications.CHANNEL_STANDBY) }) { Chevron() }
    SwitchRow("Offer to turn on after restart", s.restoreAfterRestart, { v -> set { it.copy(restoreAfterRestart = v) } },
        subtitle = "After a reboot, a notification lets you turn Ready mode back on with one tap. NotchClip never starts the microphone by itself.")
    Caption("During phone calls, recording stops and saves what it has. If another app is using the microphone, NotchClip tells you instead of recording silence.")
}

@Composable
private fun AboutSection() {
    val c = Nc.colors
    Column(Modifier.fillMaxWidth().padding(horizontal = Space.page)) {
        Spacer(Modifier.height(Space.s))
        AsciiArt(NotchClipWordmark, fontSize = 10.sp, lineHeight = 12.dp, color = c.inkSecondary)
        Spacer(Modifier.height(Space.l))
        Text("Version ${BuildConfig.VERSION_NAME}", style = Nc.type.heading, color = c.ink, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
        Spacer(Modifier.height(Space.xs))
        Text("Speech to clipboard, on device.", style = Nc.type.body, color = c.inkSecondary, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
        CrashReport()
        Spacer(Modifier.height(Space.xl))
        SectionLabel("Open source")
        listOf(
            "whisper.cpp and ggml" to "MIT License, Georgi Gerganov and contributors",
            "Whisper English models" to "MIT License, OpenAI",
            "Silero VAD" to "MIT License, Silero Team",
            "Geist and Geist Mono fonts" to "SIL Open Font License 1.1, Vercel",
            "AndroidX and Jetpack Compose" to "Apache License 2.0",
        ).forEach { (a, b) ->
            Spacer(Modifier.height(Space.s))
            Text(a, style = Nc.type.bodyStrong, color = c.ink)
            Text(b, style = Nc.type.caption, color = c.inkSecondary)
        }
        Spacer(Modifier.height(Space.huge))
        AsciiWave(height = 56.dp)
        Spacer(Modifier.height(Space.xxl))
    }
}

/** "NotchClip" in FIGlet's standard lettering, for the top of About. */
private val NotchClipWordmark = listOf(
        " _   _       _       _      ____ _ _",
        "| \\ | | ___ | |_ ___| |__  / ___| (_)_ __",
        "|  \\| |/ _ \\| __/ __| '_ \\| |   | | | '_ \\",
        "| |\\  | (_) | || (__| | | | |___| | | |_) |",
        "|_| \\_|\\___/ \\__\\___|_| |_|\\____|_|_| .__/",
        "                                    |_|"
)

/** Shown only after a crash: lets you copy the error trace to send it, or delete it. */
@Composable
private fun CrashReport() {
    val ctx = LocalContext.current
    val graph = rememberGraph()
    var report by remember { mutableStateOf(app.notchclip.core.CrashLog.read(ctx)) }
    val r = report ?: return
    val c = Nc.colors
    Spacer(Modifier.height(Space.xl))
    SectionLabel("Last crash")
    Spacer(Modifier.height(Space.s))
    Text(
        "NotchClip closed unexpectedly. The report below has only the error and where it happened in the code: no audio or transcripts. Copy it and send it to the developer to help fix it.",
        style = Nc.type.caption, color = c.inkSecondary,
    )
    Spacer(Modifier.height(Space.s))
    Text(r.lineSequence().drop(5).firstOrNull { it.isNotBlank() }?.take(160) ?: "", style = Nc.type.caption, color = c.ink)
    Spacer(Modifier.height(Space.s))
    Row {
        TextAction("Copy report", {
            val ok = graph.clipboard.write(r)
            Toast.makeText(ctx, if (ok) "Crash report copied" else "Couldn't copy", Toast.LENGTH_SHORT).show()
        })
        Spacer(Modifier.width(Space.l))
        TextAction("Delete", { app.notchclip.core.CrashLog.clear(ctx); report = null }, color = c.inkSecondary)
    }
}

private fun updateSummary(u: app.notchclip.update.UpdateState, auto: Boolean): String = when (u) {
    is app.notchclip.update.UpdateState.Available -> "Version ${u.release.versionName} available"
    is app.notchclip.update.UpdateState.Downloading -> "Downloading ${u.release.versionName}"
    is app.notchclip.update.UpdateState.Ready -> "Version ${u.release.versionName} ready to install"
    is app.notchclip.update.UpdateState.Installing -> "Installing ${u.release.versionName}"
    is app.notchclip.update.UpdateState.NeedsConfirm -> "Tap to finish installing ${u.release.versionName}"
    else -> if (auto) "Automatic" else "Off"
}

@Composable
private fun UpdatesSection(s: AppSettings, set: ((AppSettings) -> AppSettings) -> Unit) {
    val ctx = LocalContext.current
    val graph = rememberGraph()
    val scope = rememberCoroutineScope()
    val u by graph.updates.state.collectAsStateWithLifecycle()
    var tick by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { tick++ }
    val canInstall = remember(tick) { SystemAccess.canInstallUpdates(ctx) }
    val checked = remember(u, tick) { graph.updates.lastCheckedAt }
    val c = Nc.colors

    Caption("NotchClip checks its GitHub page a few times a day and when you open it. New versions download in the background and install while you're not recording. Only versions signed by the same developer key are installed.")
    val (title, detail) = when (val st = u) {
        is app.notchclip.update.UpdateState.Checking -> "Checking…" to "Looking for a new version on GitHub."
        is app.notchclip.update.UpdateState.UpToDate -> "Up to date" to "Version ${BuildConfig.VERSION_NAME} is the newest."
        is app.notchclip.update.UpdateState.Available -> "Version ${st.release.versionName} available" to "Tap Download to get it now."
        is app.notchclip.update.UpdateState.Downloading -> "Downloading ${st.release.versionName}" to "${(st.progress * 100).toInt()}% of ${"%.1f".format(st.release.size / 1e6)} MB"
        is app.notchclip.update.UpdateState.Ready -> "Version ${st.release.versionName} is ready" to "Installs on its own when you leave NotchClip, or tap Install now. NotchClip restarts when it's done."
        is app.notchclip.update.UpdateState.Installing -> "Installing ${st.release.versionName}…" to "NotchClip closes and restarts as the new version."
        is app.notchclip.update.UpdateState.NeedsConfirm -> "Confirm the update" to "Android asked you to confirm installing ${st.release.versionName}. Tap Install to see that prompt again."
        is app.notchclip.update.UpdateState.Failed -> "Update didn't finish" to st.message
        else -> "Version ${BuildConfig.VERSION_NAME}" to (if (checked > 0) "Last checked ${Fmt.whenShort(checked)}." else "Not checked yet.")
    }
    ListRow(title, subtitle = detail, icon = NcIcons.Download) {
        when (u) {
            is app.notchclip.update.UpdateState.Ready, is app.notchclip.update.UpdateState.NeedsConfirm ->
                TextAction("Install", { scope.launch { graph.updates.installReady() } })
            is app.notchclip.update.UpdateState.Available ->
                TextAction("Download", { scope.launch { graph.updates.run(app.notchclip.update.UpdatePolicy.Trigger.MANUAL) } })
            is app.notchclip.update.UpdateState.Checking, is app.notchclip.update.UpdateState.Downloading, is app.notchclip.update.UpdateState.Installing -> Unit
            else -> TextAction("Check now", { scope.launch { graph.updates.run(app.notchclip.update.UpdatePolicy.Trigger.MANUAL) } })
        }
    }
    if (!canInstall) {
        ListRow("Allow NotchClip to install updates", subtitle = "Android asks once. Turn on \"Allow from this source\" for NotchClip.",
            icon = NcIcons.Shield, onClick = { SystemAccess.openInstallUpdatesSettings(ctx) }) { TextAction("Allow", { SystemAccess.openInstallUpdatesSettings(ctx) }) }
    }
    SwitchRow("Update automatically", s.autoUpdate, { v -> set { it.copy(autoUpdate = v) } },
        subtitle = "Check, download and install new versions by themselves. Off: you check here yourself.")
    SwitchRow("Only on Wi-Fi", s.updateWifiOnly, { v -> set { it.copy(updateWifiOnly = v) } }, enabled = s.autoUpdate,
        subtitle = "Each update is about 15 MB.")
    Caption("The check is an ordinary download from github.com. NotchClip sends nothing about you, your recordings or your text. Your phone may ask you to confirm the first update; after that most phones install updates without asking. If Ready mode was on, a notification lets you turn it back on after an update.")
    if (checked > 0) Text("Last checked ${Fmt.whenShort(checked)}", style = Nc.type.caption, color = c.inkTertiary, modifier = Modifier.padding(horizontal = Space.page, vertical = Space.s))
}
