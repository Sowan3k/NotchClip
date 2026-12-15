package app.notchclip.ui.screens

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.notchclip.ui.components.LocalBottomBarInset
import app.notchclip.model.ModelCatalog
import app.notchclip.model.ModelDownloadService
import app.notchclip.model.ModelSpec
import app.notchclip.model.ModelState
import app.notchclip.model.formatBytes
import app.notchclip.ui.components.ConfirmDialog
import app.notchclip.ui.components.NcIcons
import app.notchclip.ui.components.Panel
import app.notchclip.ui.components.PrimaryButton
import app.notchclip.ui.components.SecondaryButton
import app.notchclip.ui.components.SectionLabel
import app.notchclip.ui.components.TextAction
import app.notchclip.ui.components.ThinProgress
import app.notchclip.ui.components.TopBar
import app.notchclip.ui.components.rememberGraph
import app.notchclip.ui.theme.Nc
import app.notchclip.ui.theme.Space
import kotlinx.coroutines.launch

@Composable
fun ModelsScreen(onBack: (() -> Unit)?) {
    val graph = rememberGraph()
    val ctx = LocalContext.current
    val c = Nc.colors
    val scope = rememberCoroutineScope()
    val states by graph.models.states.collectAsStateWithLifecycle()
    val active by graph.models.active.collectAsStateWithLifecycle()
    var importing by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf<String?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            importing = "Copying…"
            val r = graph.models.import(uri) { importing = it }
            importing = null
            Toast.makeText(ctx, r.fold({ "$it is ready" }, { it.message ?: "Import failed" }), Toast.LENGTH_LONG).show()
        }
    }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        TopBar("Speech model", onBack = onBack)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = Space.page).navigationBarsPadding().padding(bottom = LocalBottomBarInset.current),
            verticalArrangement = Arrangement.spacedBy(Space.m),
        ) {
            Text(
                "Models run entirely on this phone. Each file is checked against its published SHA-256 fingerprint before use.",
                style = Nc.type.caption, color = c.inkSecondary,
            )
            Text("Free storage: ${formatBytes(graph.models.freeBytes())}", style = Nc.type.caption, color = c.inkTertiary)
            Spacer(Modifier.height(Space.xs))
            ModelCatalog.all.forEach { spec ->
                ModelCard(
                    spec, states[spec.id] ?: ModelState.NotInstalled, active?.id == spec.id,
                    onDownload = { ModelDownloadService.start(ctx, spec) },
                    onPause = { graph.models.pause(spec) },
                    onUse = { scope.launch { graph.models.select(spec.id) } },
                    onDelete = { confirmDelete = spec.id },
                )
            }
            if (states[ModelCatalog.CUSTOM_ID] is ModelState.Installed) {
                Panel {
                    Column(Modifier.padding(Space.l)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Imported model", style = Nc.type.bodyStrong, color = c.ink, modifier = Modifier.weight(1f))
                            if (active?.id == ModelCatalog.CUSTOM_ID) Text("In use", style = Nc.type.caption, color = c.positive)
                        }
                        Spacer(Modifier.height(Space.xs))
                        Text("A whisper.cpp model you added from a file. English accuracy depends on the model.", style = Nc.type.caption, color = c.inkSecondary)
                        Row {
                            if (active?.id != ModelCatalog.CUSTOM_ID) TextAction("Use", { scope.launch { graph.models.select(ModelCatalog.CUSTOM_ID) } })
                            TextAction("Delete", { confirmDelete = ModelCatalog.CUSTOM_ID }, color = c.inkSecondary)
                        }
                    }
                }
            }
            Spacer(Modifier.height(Space.s))
            SectionLabel("Have the file already?")
            Text(
                "Import a ggml whisper model (.bin) from your phone, for example one copied from your laptop. Known files are verified by fingerprint.",
                style = Nc.type.caption, color = c.inkSecondary,
            )
            val busy = importing
            if (busy != null) {
                Text(busy, style = Nc.type.caption, color = c.ink)
                ThinProgress(null)
            } else {
                SecondaryButton("Import from file", { picker.launch(arrayOf("*/*")) }, Modifier.fillMaxWidth(), icon = NcIcons.Import)
            }
            Spacer(Modifier.height(Space.xxl))
        }
    }

    val del = confirmDelete
    if (del != null) ConfirmDialog(
        "Delete this model?", "You can download it again later. NotchClip can't transcribe without a model.", "Delete",
        onConfirm = {
            scope.launch {
                if (del == ModelCatalog.CUSTOM_ID) graph.models.deleteCustom() else ModelCatalog.byId(del)?.let { graph.models.delete(it) }
            }
        },
        onDismiss = { confirmDelete = null },
    )
}

@Composable
fun ModelCard(
    spec: ModelSpec,
    state: ModelState,
    inUse: Boolean,
    onDownload: () -> Unit,
    onPause: () -> Unit,
    onUse: () -> Unit,
    onDelete: () -> Unit,
    compact: Boolean = false,
) {
    val c = Nc.colors
    Panel {
        Column(Modifier.padding(Space.l)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(spec.title, style = Nc.type.bodyStrong, color = c.ink, modifier = Modifier.weight(1f))
                when {
                    inUse -> Text("In use", style = Nc.type.caption, color = c.positive)
                    spec.recommended -> Text("Recommended", style = Nc.type.caption, color = c.accent)
                }
            }
            Spacer(Modifier.height(Space.xs))
            if (!compact) {
                Text(spec.summary, style = Nc.type.caption, color = c.inkSecondary)
                Spacer(Modifier.height(Space.xs))
            }
            Text(formatBytes(spec.sizeBytes) + " · works offline", style = Nc.type.caption, color = c.inkTertiary)
            Spacer(Modifier.height(Space.m))
            when (state) {
                is ModelState.NotInstalled -> PrimaryButton("Download", onDownload, Modifier.fillMaxWidth(), icon = NcIcons.Download)
                is ModelState.Downloading -> {
                    ThinProgress(state.fraction)
                    Spacer(Modifier.height(Space.s))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val speed = if (state.bytesPerSecond > 0) "  ·  ${formatBytes(state.bytesPerSecond)}/s" else ""
                        Text(
                            "${formatBytes(state.downloaded)} of ${formatBytes(state.total)}$speed",
                            style = Nc.type.caption, color = c.inkSecondary, modifier = Modifier.weight(1f),
                        )
                        TextAction("Pause", onPause, color = c.ink)
                    }
                }
                is ModelState.Paused -> {
                    ThinProgress(if (state.total > 0) state.downloaded.toFloat() / state.total else 0f)
                    Spacer(Modifier.height(Space.s))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Paused at ${formatBytes(state.downloaded)}", style = Nc.type.caption, color = c.inkSecondary, modifier = Modifier.weight(1f))
                        TextAction("Delete", onDelete, color = c.inkSecondary)
                        TextAction("Resume", onDownload, color = c.ink)
                    }
                }
                is ModelState.Verifying -> {
                    ThinProgress(state.progress)
                    Spacer(Modifier.height(Space.s))
                    Text("Checking fingerprint…", style = Nc.type.caption, color = c.inkSecondary)
                }
                is ModelState.Failed -> {
                    Text(state.message, style = Nc.type.caption, color = c.accent)
                    Spacer(Modifier.height(Space.s))
                    Row {
                        PrimaryButton(if (state.downloaded > 0) "Resume" else "Try again", onDownload, Modifier.weight(1f), icon = NcIcons.Refresh)
                        if (state.downloaded > 0) {
                            Spacer(Modifier.width(Space.s))
                            SecondaryButton("Delete", onDelete)
                        }
                    }
                }
                is ModelState.Installed -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Installed", style = Nc.type.caption, color = c.inkSecondary, modifier = Modifier.weight(1f))
                    if (!inUse) TextAction("Use", onUse)
                    if (!compact) TextAction("Delete", onDelete, color = c.inkSecondary)
                }
            }
        }
    }
}
