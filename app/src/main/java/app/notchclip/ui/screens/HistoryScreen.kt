package app.notchclip.ui.screens

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.notchclip.ui.components.LocalBottomBarInset
import app.notchclip.data.Transcript
import app.notchclip.ui.Navigator
import app.notchclip.ui.Route
import app.notchclip.ui.components.AsciiArt
import app.notchclip.ui.components.ConfirmDialog
import app.notchclip.ui.components.Fmt
import app.notchclip.ui.components.Hairline
import app.notchclip.ui.components.IconAction
import app.notchclip.ui.components.NcIcon
import app.notchclip.ui.components.NcIcons
import app.notchclip.ui.components.TopBar
import app.notchclip.ui.components.rememberGraph
import app.notchclip.ui.theme.IconSize
import app.notchclip.ui.theme.Nc
import app.notchclip.ui.theme.Space
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

object HistoryExport {
    /** Joins transcripts oldest first, separated by a blank line and a timestamp. */
    fun join(items: List<Transcript>, withHeaders: Boolean): String =
        items.sortedBy { it.createdAt }.joinToString("\n\n") { t ->
            if (withHeaders) Fmt.whenLong(t.createdAt) + "\n" + t.text else t.text
        }

    fun share(context: Context, text: String) {
        if (text.length > 200_000) {
            Toast.makeText(context, "Too long to share. Use Export instead.", Toast.LENGTH_LONG).show(); return
        }
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HistoryScreen(nav: Navigator) {
    val graph = rememberGraph()
    val ctx = LocalContext.current
    val c = Nc.colors
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    var limit by remember { mutableIntStateOf(200) }
    val selected: SnapshotStateList<Long> = remember { mutableStateListOf() }
    var confirmDelete by remember { mutableStateOf(false) }
    var confirmClear by remember { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var pendingExport by remember { mutableStateOf<List<Long>>(emptyList()) }

    // Each result carries the query it answers, so the empty state matches the list on screen
    // (not the text box, which changes before the new result arrives). Null until the first load.
    val flow = remember(query, limit) {
        val q = query.trim()
        (if (q.isEmpty()) graph.history.page(limit) else graph.history.search(q, limit)).map { q to it }
    }
    val result by flow.collectAsStateWithLifecycle(null)
    val items = result?.second
    val total by remember { graph.history.count() }.collectAsStateWithLifecycle(0)
    val selecting = selected.isNotEmpty()

    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        val ids = pendingExport
        if (uri == null || ids.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            val ok = runCatching {
                val text = HistoryExport.join(graph.history.getMany(ids), withHeaders = true)
                withContext(Dispatchers.IO) {
                    ctx.contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray(Charsets.UTF_8)) } ?: error("no stream")
                }
            }.isSuccess
            Toast.makeText(ctx, if (ok) "Exported ${ids.size} transcript${if (ids.size == 1) "" else "s"}" else "Export failed", Toast.LENGTH_SHORT).show()
            if (ok) selected.clear()
        }
    }

    val list = rememberLazyListState()
    val atEnd by remember { derivedStateOf { list.layoutInfo.visibleItemsInfo.lastOrNull()?.index == list.layoutInfo.totalItemsCount - 1 } }
    LaunchedEffect(atEnd, items?.size) {
        if (atEnd && (items?.size ?: 0) >= limit) limit += 200
    }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        AnimatedContent(selecting, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "bar") { sel ->
            if (sel) {
                TopBar("${selected.size} selected", onBack = { selected.clear() }) {
                    IconAction(NcIcons.Copy, "Copy selected", {
                        scope.launch {
                            HomeActions.copy(ctx, graph, HistoryExport.join(graph.history.getMany(selected.toList()), withHeaders = false))
                        }
                    })
                    IconAction(NcIcons.Share, "Share selected", {
                        scope.launch { HistoryExport.share(ctx, HistoryExport.join(graph.history.getMany(selected.toList()), withHeaders = false)) }
                    })
                    IconAction(NcIcons.Pin, "Pin or unpin selected", {
                        scope.launch {
                            val rows = graph.history.getMany(selected.toList())
                            graph.history.setPinned(selected.toList(), !rows.all { it.pinned })
                        }
                    })
                    IconAction(NcIcons.Trash, "Delete selected", { confirmDelete = true })
                    Box {
                        IconAction(NcIcons.More, "More", { menu = true })
                        DropdownMenu(menu, { menu = false }, containerColor = c.surface) {
                            DropdownMenuItem(text = { Text("Export to file", style = Nc.type.body, color = c.ink) }, onClick = {
                                menu = false; pendingExport = selected.toList(); exporter.launch("NotchClip-transcripts.txt")
                            })
                            DropdownMenuItem(text = { Text("Select all shown", style = Nc.type.body, color = c.ink) }, onClick = {
                                menu = false; items?.forEach { if (it.id !in selected) selected.add(it.id) }
                            })
                        }
                    }
                }
            } else {
                TopBar("History", onBack = null) {
                    Box {
                        IconAction(NcIcons.More, "More", { menu = true }, enabled = total > 0)
                        DropdownMenu(menu, { menu = false }, containerColor = c.surface) {
                            DropdownMenuItem(text = { Text("Export all", style = Nc.type.body, color = c.ink) }, onClick = {
                                menu = false
                                scope.launch { pendingExport = graph.history.page(Int.MAX_VALUE).first().map { it.id }; exporter.launch("NotchClip-transcripts.txt") }
                            })
                            DropdownMenuItem(text = { Text("Clear history", style = Nc.type.body, color = c.accent) }, onClick = { menu = false; confirmClear = true })
                        }
                    }
                }
            }
        }

        // Search
        Row(
            Modifier
                .padding(horizontal = Space.page, vertical = Space.s)
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(c.surfaceSunken)
                .heightIn(min = 44.dp)
                .padding(horizontal = Space.m),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NcIcon(NcIcons.Search, null, tint = c.inkTertiary, size = IconSize.s)
            Spacer(Modifier.width(Space.s))
            Box(Modifier.weight(1f)) {
                if (query.isEmpty()) Text("Search transcripts", style = Nc.type.body, color = c.inkTertiary)
                BasicTextField(
                    value = query, onValueChange = { query = it; limit = 200 },
                    singleLine = true, textStyle = Nc.type.body.copy(color = c.ink), cursorBrush = SolidColor(c.accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Search transcripts" },
                )
            }
            if (query.isNotEmpty()) IconAction(NcIcons.Close, "Clear search", { query = "" }, tint = c.inkSecondary)
        }

        val rows = items
        when {
            rows == null -> Unit // Still loading: show nothing rather than a wrong "empty" message.
            rows.isEmpty() -> HistoryEmpty(searching = result?.first.orEmpty().isNotEmpty(), modifier = Modifier.weight(1f))
            else -> LazyColumn(state = list, modifier = Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = Space.huge + LocalBottomBarInset.current)) {
                items(rows, key = { it.id }) { t ->
                    HistoryRow(
                        t, selecting, t.id in selected,
                        onClick = {
                            if (selecting) { if (t.id in selected) selected.remove(t.id) else selected.add(t.id) }
                            else nav.push(Route.Detail(t.id))
                        },
                        onLongClick = { if (t.id !in selected) selected.add(t.id) },
                    )
                    Hairline(inset = Space.page)
                }
            }
        }
        Spacer(Modifier.navigationBarsPadding())
    }

    if (confirmDelete) ConfirmDialog(
        "Delete ${selected.size} transcript${if (selected.size == 1) "" else "s"}?", "This can't be undone.", "Delete",
        onConfirm = { val ids = selected.toList(); selected.clear(); scope.launch { graph.history.delete(ids) } },
        onDismiss = { confirmDelete = false },
    )
    if (confirmClear) ConfirmDialog(
        "Clear all history?", "Every transcript, pinned ones included, is deleted from this phone.", "Clear all",
        onConfirm = { scope.launch { graph.history.clear() } },
        onDismiss = { confirmClear = false },
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun HistoryRow(t: Transcript, selecting: Boolean, isSelected: Boolean, onClick: () -> Unit, onLongClick: () -> Unit) {
    val c = Nc.colors
    Row(
        Modifier
            .fillMaxWidth()
            .background(if (isSelected) c.accentSoft else c.background)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick, onLongClickLabel = "Select")
            .semantics { if (selecting) stateDescription = if (isSelected) "Selected" else "Not selected" }
            .padding(horizontal = Space.page, vertical = Space.l),
        verticalAlignment = Alignment.Top,
    ) {
        if (selecting) {
            Box(
                Modifier.padding(top = 2.dp, end = Space.m).size(20.dp).clip(CircleShape)
                    .background(if (isSelected) c.accent else c.surfaceSunken),
                contentAlignment = Alignment.Center,
            ) { if (isSelected) NcIcon(NcIcons.Check, null, tint = c.onAccent, size = 14.dp) }
        }
        Column(Modifier.weight(1f)) {
            Text(t.text, style = Nc.type.body, color = c.ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(Space.xs))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.s)) {
                if (t.pinned) NcIcon(NcIcons.Pin, "Pinned", tint = c.accent, size = 14.dp)
                Text(Fmt.whenShort(t.createdAt) + "  ·  " + Fmt.duration(t.durationMs), style = Nc.type.caption, color = c.inkTertiary)
            }
        }
    }
}

/** No transcripts yet: a voice wave, with a record dot, turning into lines of text on a clipboard. */
private val EmptyArt = listOf(
    "                      .--[____]--.",
    "       |   |          |          |",
    "     | | | | |        | ---- --- |",
    "  o  | | | | | | |  > | ------ - |",
    "     | | | | |        | --- ---- |",
    "       |   |          | -----    |",
    "                      '----------'",
)

/** A search found nothing: a magnifier over an empty lens. */
private val NoMatchArt = listOf(
    """  .----.""",
    """ /      \""",
    """|        |""",
    """ \      /""",
    """  '----'\\""",
    """         \\""",
)

/**
 * Shown once the list has loaded and is empty. It sits in the middle of the free space a person
 * can see: above the tab bar, or above the keyboard while they type a search.
 */
@Composable
private fun HistoryEmpty(searching: Boolean, modifier: Modifier = Modifier) {
    val c = Nc.colors
    val density = LocalDensity.current
    val keyboard = with(density) { (WindowInsets.ime.getBottom(density) - WindowInsets.navigationBars.getBottom(density)).coerceAtLeast(0).toDp() }
    BoxWithConstraints(modifier.fillMaxWidth().padding(bottom = maxOf(LocalBottomBarInset.current, keyboard))) {
        // On a short window (landscape with the keyboard up) the words matter more than the picture.
        val showArt = maxHeight >= if (searching) 200.dp else 240.dp
        Column(Modifier.fillMaxSize().padding(horizontal = Space.page), horizontalAlignment = Alignment.CenterHorizontally) {
            // A little above the middle reads as centred.
            Spacer(Modifier.weight(0.44f))
            if (showArt) {
                // Keyed so switching between the two pictures decodes the new one in.
                key(searching) {
                    if (searching) AsciiArt(NoMatchArt) else AsciiArt(EmptyArt, accent = setOf('o'))
                }
                Spacer(Modifier.height(Space.xxl))
            }
            Text(
                if (searching) "No matches" else "Nothing here yet",
                style = Nc.type.heading, color = c.ink, textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(Space.xs))
            Text(
                if (searching) "Try different words." else "Transcripts you record appear here. They stay on this phone.",
                style = Nc.type.caption, color = c.inkSecondary, textAlign = TextAlign.Center,
            )
            Spacer(Modifier.weight(0.56f))
        }
    }
}

