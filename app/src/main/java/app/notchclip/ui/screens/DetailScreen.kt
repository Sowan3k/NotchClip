package app.notchclip.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.notchclip.ui.Navigator
import app.notchclip.ui.components.ConfirmDialog
import app.notchclip.ui.components.Fmt
import app.notchclip.ui.components.Hairline
import app.notchclip.ui.components.IconAction
import app.notchclip.ui.components.NcIcons
import app.notchclip.ui.components.PrimaryButton
import app.notchclip.ui.components.SecondaryButton
import app.notchclip.ui.components.TopBar
import app.notchclip.ui.components.rememberGraph
import app.notchclip.ui.theme.Nc
import app.notchclip.ui.theme.Space
import kotlinx.coroutines.launch

@Composable
fun DetailScreen(id: Long, nav: Navigator) {
    val graph = rememberGraph()
    val ctx = LocalContext.current
    val c = Nc.colors
    val scope = rememberCoroutineScope()
    val item by remember(id) { graph.history.observe(id) }.collectAsStateWithLifecycle(null)
    var editing by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf(TextFieldValue("")) }
    var confirmDelete by remember { mutableStateOf(false) }
    var loaded by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }

    LaunchedEffect(item) { if (item != null) loaded = true else if (loaded) nav.pop() }
    val t = item

    Column(Modifier.fillMaxSize().statusBarsPadding().imePadding()) {
        TopBar(if (editing) "Edit" else null, onBack = { if (editing) editing = false else nav.pop() }) {
            if (t != null && !editing) {
                IconAction(NcIcons.Pin, if (t.pinned) "Unpin" else "Pin", { scope.launch { graph.history.setPinned(listOf(t.id), !t.pinned) } }, tint = if (t.pinned) c.accent else c.ink)
                IconAction(NcIcons.Edit, "Edit", { draft = TextFieldValue(t.text, TextRange(t.text.length)); editing = true })
                IconAction(NcIcons.Share, "Share", { HistoryExport.share(ctx, t.text) })
                IconAction(NcIcons.Trash, "Delete", { confirmDelete = true })
            }
        }
        if (t == null) return@Column

        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = Space.page)) {
            Text(
                buildString {
                    append(Fmt.whenLong(t.createdAt)); append("  ·  "); append(Fmt.duration(t.durationMs))
                    if (t.editedAt != null) append("  ·  edited")
                },
                style = Nc.type.caption, color = c.inkTertiary,
            )
            Spacer(Modifier.height(Space.l))
            if (editing) {
                LaunchedEffect(Unit) { focus.requestFocus() }
                BasicTextField(
                    value = draft, onValueChange = { draft = it },
                    textStyle = Nc.type.reading.copy(color = c.ink), cursorBrush = SolidColor(c.accent),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus).semantics { contentDescription = "Transcript text" },
                )
            } else {
                SelectionContainer { Text(t.text, style = Nc.type.reading, color = c.ink) }
            }
            Spacer(Modifier.height(Space.xxl))
            if (!editing && t.model.isNotBlank()) {
                Text("Transcribed on this phone with ${t.model}", style = Nc.type.caption, color = c.inkTertiary)
                Spacer(Modifier.height(Space.xxl))
            }
        }
        Hairline()
        Row(Modifier.fillMaxWidth().padding(Space.page).navigationBarsPadding(), verticalAlignment = Alignment.CenterVertically) {
            if (editing) {
                SecondaryButton("Cancel", { editing = false }, Modifier.weight(1f))
                Spacer(Modifier.width(Space.m))
                PrimaryButton("Save", {
                    val text = draft.text.trim()
                    if (text.isNotEmpty() && text != t.text) scope.launch { graph.history.updateText(t.id, text) }
                    editing = false
                }, Modifier.weight(1f), enabled = draft.text.isNotBlank())
            } else {
                PrimaryButton("Copy", { HomeActions.copy(ctx, graph, t.text) }, Modifier.fillMaxWidth(), icon = NcIcons.Copy)
            }
        }
    }

    if (confirmDelete && t != null) ConfirmDialog(
        "Delete this transcript?", "This can't be undone.", "Delete",
        onConfirm = { scope.launch { graph.history.delete(listOf(t.id)) } },
        onDismiss = { confirmDelete = false },
    )
}
