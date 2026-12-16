package app.notchclip.ui.screens

import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.notchclip.AppGraph
import app.notchclip.core.AUTO_LANGUAGE
import app.notchclip.core.AppSettings
import app.notchclip.screentext.ScreenTextService
import app.notchclip.screentext.TranslationManager
import app.notchclip.ui.Navigator
import app.notchclip.ui.Route
import app.notchclip.ui.SystemAccess
import app.notchclip.ui.components.Chevron
import app.notchclip.ui.components.ConfirmDialog
import app.notchclip.ui.components.ListRow
import app.notchclip.ui.components.NcIcons
import app.notchclip.ui.components.SectionLabel
import app.notchclip.ui.components.SwitchRow
import app.notchclip.ui.components.TextAction
import app.notchclip.ui.components.TopBar
import app.notchclip.ui.components.ValueText
import app.notchclip.ui.components.rememberGraph
import app.notchclip.ui.theme.Nc
import app.notchclip.ui.theme.Space
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
private fun Note(text: String) =
    Text(text, style = Nc.type.caption, color = Nc.colors.inkSecondary, modifier = Modifier.padding(horizontal = Space.page, vertical = Space.xs))

private fun name(code: String) = TranslationManager.displayName(code)

/** Starts a pack download in the app scope, so leaving the screen doesn't stop it. */
private fun startDownload(graph: AppGraph, ctx: android.content.Context, code: String, wifiOnly: Boolean) {
    if (code in graph.translation.downloading.value) return
    graph.appScope.launch {
        val r = graph.translation.download(code, wifiOnly)
        withContext(Dispatchers.Main) {
            val msg = if (r.isSuccess) "${name(code)} is ready offline" else "Couldn't download ${name(code)}. Check your connection."
            Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
        }
    }
}

@Composable
fun ScreenTextSection(s: AppSettings, set: ((AppSettings) -> AppSettings) -> Unit, nav: Navigator) {
    val ctx = LocalContext.current
    val graph = rememberGraph()
    val tm = graph.translation
    var tick by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { tick++ }
    LaunchedEffect(Unit) { tm.refresh() }
    val enabled = remember(tick) { ScreenTextService.isEnabled(ctx) }
    val running by ScreenTextService.running.collectAsStateWithLifecycle()
    val downloaded by tm.downloaded.collectAsStateWithLifecycle()
    val downloading by tm.downloading.collectAsStateWithLifecycle()
    var disclose by remember { mutableStateOf(false) }
    var picker by remember { mutableStateOf<String?>(null) }

    Note("Copy or translate any text on your screen, like the old Assistant's \"What's on my screen\". Everything is read on this phone. Screenshots are never saved or uploaded.")
    if (!ScreenTextService.isSupported()) {
        Note("Screen text needs Android 11 or newer.")
        return
    }

    // Android lists the service as on but isn't running it: HyperOS (and some other phones) closed
    // NotchClip in the background and won't restart it. A short grace period covers normal start-up.
    var stopped by remember { mutableStateOf(false) }
    LaunchedEffect(enabled, running, tick) {
        stopped = false
        if (enabled && !running) { delay(2500); stopped = true }
    }

    SectionLabel("Access", Modifier.padding(horizontal = Space.page, vertical = Space.s))
    ListRow(
        "Screen text access",
        subtitle = when {
            enabled && running -> "On. NotchClip takes a screenshot only when you start Screen text."
            enabled && stopped -> "Stopped. Android closed it in the background and didn't restart it."
            enabled -> "On. Starting…"
            else -> "Off. Android lists this under Accessibility as NotchClip Screen text."
        },
        icon = NcIcons.Shield,
        onClick = { if (enabled) SystemAccess.openAccessibilityDetails(ctx) else disclose = true },
    ) {
        when {
            enabled && stopped -> TextAction("Restart", { SystemAccess.openAccessibilityDetails(ctx) })
            enabled -> ValueText("On")
            else -> TextAction("Turn on", { disclose = true })
        }
    }
    if (enabled && stopped) {
        Note("To restart it: tap Restart, turn NotchClip Screen text off, then turn it on again. Then set up \"Keep it running\" below so it doesn't stop again.")
    }
    if (!enabled) {
        Note("If Android says \"Restricted setting\": open App info, tap ⋮ at the top right, choose \"Allow restricted settings\", then turn Screen text on again. Android does this for apps installed from a file.")
        ListRow("App info", subtitle = "Where \"Allow restricted settings\" lives.", icon = NcIcons.Info, onClick = { SystemAccess.appDetails(ctx) }) { Chevron() }
    }
    if (enabled && SystemAccess.isXiaomi) {
        SectionLabel("Keep it running", Modifier.padding(horizontal = Space.page, vertical = Space.s))
        ListRow("Autostart and battery",
            subtitle = "HyperOS closes background apps and blocks them from restarting. In App info, turn on Autostart and set Battery saver to No restrictions.",
            icon = NcIcons.Battery, onClick = { SystemAccess.appDetails(ctx) }) { Chevron() }
        Note("Also lock NotchClip in Recents: open Recents, press and hold NotchClip, then tap the lock. Clearing Recents then leaves Screen text running.")
    }

    SectionLabel("Start it", Modifier.padding(horizontal = Space.page, vertical = Space.s))
    ListRow("Quick Settings tile", subtitle = "Pull down the shade and tap Screen text. The shade closes and the screen underneath is read.", icon = NcIcons.Tile,
        onClick = {
            if (SystemAccess.canRequestTile) SystemAccess.requestScreenTextTile(ctx) { r -> if (r == true) Toast.makeText(ctx, "Tile added", Toast.LENGTH_SHORT).show() }
            else Toast.makeText(ctx, "Edit your Quick Settings and drag Screen text in.", Toast.LENGTH_LONG).show()
        }) { TextAction("Add", {
            if (SystemAccess.canRequestTile) SystemAccess.requestScreenTextTile(ctx) { }
            else Toast.makeText(ctx, "Edit your Quick Settings and drag Screen text in.", Toast.LENGTH_LONG).show()
        }) }
    ListRow("Floating button on the screen edge?",
        subtitle = "Screen text doesn't use Android's floating accessibility button. If one shows up, open this, then turn off the shortcut for NotchClip Screen text. Keep Screen text itself on.",
        icon = NcIcons.Assistant, onClick = { SystemAccess.openAccessibilityDetails(ctx) }) { Chevron() }
    ListRow("Try it on this screen", subtitle = when {
            running -> "Opens Screen text over this page."
            enabled && stopped -> "Restart Screen text access first."
            else -> "Turn on Screen text access first."
        },
        icon = NcIcons.ScreenText, enabled = running, onClick = { ScreenTextService.instance?.trigger(150) })
    Note("While Screen text is open: tap a block to copy it, drag across words to select, or use Copy all. Back, Close or a tap outside the text closes it.")

    SectionLabel("Translate", Modifier.padding(horizontal = Space.page, vertical = Space.s))
    val targetReady = s.screenTarget in downloaded
    ListRow("Translate to", subtitle = name(s.screenTarget) + if (targetReady) "" else " · pack not downloaded",
        icon = NcIcons.Translate, onClick = { picker = "target" }) {
        when {
            s.screenTarget in downloading -> CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Nc.colors.accent)
            !targetReady && tm.loaded.value -> TextAction("Download", { startDownload(graph, ctx, s.screenTarget, s.packsWifiOnly) })
            else -> Chevron()
        }
    }
    ListRow("Translate from", subtitle = if (s.screenSource == AUTO_LANGUAGE) "Detect automatically" else name(s.screenSource),
        icon = NcIcons.Search, onClick = { picker = "source" }) { Chevron() }
    ListRow("Language packs", subtitle = "${downloaded.size} on this phone · about ${TranslationManager.PACK_SIZE_MB} MB each",
        icon = NcIcons.Download, onClick = { nav.push(Route.LanguagePacks) }) { Chevron() }
    SwitchRow("Download packs on Wi-Fi only", s.packsWifiOnly, { v -> set { it.copy(packsWifiOnly = v) } },
        subtitle = "Packs come from Google's ML Kit servers. Your screen text is never sent.")
    Note("Screen text reads Latin-script text: English, Spanish, French, German, Indonesian, Malay, Vietnamese and many more. It can translate into any of ML Kit's languages, Bengali included. Text written in other scripts (such as Bengali, Hindi or Arabic) can't be read from the screen yet.")

    if (disclose) AlertDialog(
        onDismissRequest = { disclose = false },
        containerColor = Nc.colors.surface,
        title = { Text("Turn on Screen text access?", style = Nc.type.heading, color = Nc.colors.ink) },
        text = {
            Text(
                "Screen text uses an Android accessibility service for one thing: taking a screenshot when you start it from the Screen text tile. " +
                    "The text is read on this phone and shown so you can copy or translate it.\n\n" +
                    "It doesn't read app content, watch what you type, or keep the screenshot. Nothing is uploaded.\n\n" +
                    "On the next screen, open \"NotchClip Screen text\" and turn it on.",
                style = Nc.type.body, color = Nc.colors.inkSecondary,
            )
        },
        confirmButton = { TextAction("Open settings", { disclose = false; SystemAccess.openAccessibilityDetails(ctx) }) },
        dismissButton = { TextAction("Not now", { disclose = false }, color = Nc.colors.inkSecondary) },
    )

    picker?.let { which ->
        LanguagePicker(
            title = if (which == "target") "Translate to" else "Translate from",
            includeAuto = which == "source",
            selected = if (which == "target") s.screenTarget else s.screenSource,
            downloaded = downloaded,
            languages = tm.languages,
            onPick = { code ->
                picker = null
                if (which == "target") set { it.copy(screenTarget = code) } else set { it.copy(screenSource = code) }
            },
            onDismiss = { picker = null },
        )
    }
}

@Composable
private fun LanguagePicker(
    title: String,
    includeAuto: Boolean,
    selected: String,
    downloaded: Set<String>,
    languages: List<String>,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val c = Nc.colors
    // Downloaded packs first: they work right away.
    val ordered = remember(languages, downloaded) { languages.sortedBy { if (it in downloaded) 0 else 1 } }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.surface,
        title = { Text(title, style = Nc.type.heading, color = c.ink) },
        text = {
            LazyColumn(Modifier.heightIn(max = 420.dp)) {
                if (includeAuto) item { PickRow("Detect automatically", null, selected == AUTO_LANGUAGE) { onPick(AUTO_LANGUAGE) } }
                items(ordered, key = { it }) { code ->
                    PickRow(name(code), if (code in downloaded) "Downloaded" else TranslationManager.nativeName(code), code == selected) { onPick(code) }
                }
            }
        },
        confirmButton = { TextAction("Close", onDismiss, color = c.inkSecondary) },
    )
}

@Composable
private fun PickRow(title: String, sub: String?, on: Boolean, onClick: () -> Unit) {
    val c = Nc.colors
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 48.dp).padding(vertical = Space.s),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = Nc.type.bodyStrong, color = if (on) c.accent else c.ink)
            if (sub != null) Text(sub, style = Nc.type.caption, color = c.inkSecondary)
        }
        if (on) app.notchclip.ui.components.NcIcon(NcIcons.Check, null, tint = c.accent)
    }
}

/** Download and remove translation packs. */
@Composable
fun LanguagePacksScreen(nav: Navigator) {
    val ctx = LocalContext.current
    val graph = rememberGraph()
    val tm = graph.translation
    val s by graph.settings.settings.collectAsStateWithLifecycle()
    val downloaded by tm.downloaded.collectAsStateWithLifecycle()
    val downloading by tm.downloading.collectAsStateWithLifecycle()
    val loaded by tm.loaded.collectAsStateWithLifecycle()
    var confirmDelete by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { tm.refresh() }
    val onPhone = remember(downloaded) { tm.languages.filter { it in downloaded } }
    val available = remember(downloaded) { tm.languages.filter { it !in downloaded } }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TopBar("Language packs", onBack = { nav.pop() })
        LazyColumn(Modifier.fillMaxSize().navigationBarsPadding()) {
            item {
                Note("Packs let Screen text translate with no internet. Each is about ${TranslationManager.PACK_SIZE_MB} MB and downloads only when you tap Download." +
                    if (s.packsWifiOnly) " Downloads wait for Wi-Fi." else "")
            }
            item { SectionLabel("On this phone", Modifier.padding(horizontal = Space.page, vertical = Space.s)) }
            if (loaded && onPhone.isEmpty()) item { Note("None yet.") }
            items(onPhone, key = { "d$it" }) { code ->
                ListRow(name(code), subtitle = TranslationManager.nativeName(code) + when (code) {
                    s.screenTarget -> " · translating to this"
                    s.screenSource -> " · translating from this"
                    else -> ""
                }) { TextAction("Remove", { confirmDelete = code }, color = Nc.colors.inkSecondary) }
            }
            item { SectionLabel("Available", Modifier.padding(horizontal = Space.page, vertical = Space.s)) }
            items(available, key = { "a$it" }) { code ->
                ListRow(name(code), subtitle = TranslationManager.nativeName(code)) {
                    if (code in downloading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Nc.colors.accent)
                    else TextAction("Download", { startDownload(graph, ctx, code, s.packsWifiOnly) })
                }
            }
            item { Spacer(Modifier.height(Space.xxl)) }
        }
    }
    confirmDelete?.let { code ->
        ConfirmDialog("Remove ${name(code)}?", "Screen text can't translate ${name(code)} offline until you download it again.", "Remove",
            onConfirm = {
                graph.appScope.launch {
                    val r = tm.delete(code)
                    if (r.isFailure) withContext(Dispatchers.Main) { Toast.makeText(ctx, "Couldn't remove ${name(code)}", Toast.LENGTH_SHORT).show() }
                }
            },
            onDismiss = { confirmDelete = null })
    }
}
