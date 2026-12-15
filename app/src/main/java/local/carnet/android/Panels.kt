package local.carnet.android

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryScrollableTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import local.carnet.core.Md
import local.carnet.core.Notes
import local.carnet.core.fold
import local.carnet.core.noteName
import local.carnet.core.parentOf

/**
 * The desktop's right sidebar: backlinks and unlinked mentions, outgoing links, tags, properties
 * and the outline. With no note, tags and properties cover the whole vault, and Notes lists every
 * note in the view's folder.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RightPanel(path: String?, folder: String?, onDismiss: () -> Unit, onJump: (String, Int) -> Unit, onTag: (String) -> Unit) {
    val v = Hub.vault ?: return
    val corpus = remember(Hub.revision, Hub.texts) { Hub.corpus() }
    val text = path?.let { Hub.text(it) }
    val tabs = buildList {
        if (path == null) add("Notes")
        if (path != null) { add("Backlinks"); add("Links") }
        add("Tags"); add("Properties")
        if (path != null) add("Outline")
    }
    var selected by rememberSaveable { mutableIntStateOf(0) }
    ModalBottomSheet(onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxHeight(0.85f)) {
            Text(path?.let(::noteName) ?: (folder?.ifEmpty { null } ?: v.name), Modifier.padding(horizontal = 20.dp), style = MaterialTheme.typography.titleMedium)
            PrimaryScrollableTabRow(selected.coerceAtMost(tabs.size - 1), edgePadding = 12.dp) {
                tabs.forEachIndexed { i, t -> Tab(selected == i, { selected = i }, text = { Text(t) }) }
            }
            val open = { p: String -> Hub.openNote(p); onDismiss() }
            LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
                when (tabs[selected.coerceAtMost(tabs.size - 1)]) {
                    "Notes" -> item { NotesInView(folder ?: "", open) }
                    "Backlinks" -> {
                        val links = v.backlinks(path!!, corpus)
                        item { SectionLabel("Linked mentions (${links.size})") }
                        items(links) { p -> ItemRow(R.drawable.sym_call_received, noteName(p), parentOf(p).ifEmpty { null }) { open(p) } }
                        val mentions = v.unlinkedMentions(path, corpus)
                        item { SectionLabel("Unlinked mentions (${mentions.size})") }
                        items(mentions.take(100)) { h -> ItemRow(R.drawable.sym_link_off, noteName(h.path), h.text) { Hub.openNote(h.path); onJump(h.path, h.line - 1); onDismiss() } }
                    }
                    "Links" -> {
                        val out = Notes.outgoing(v, text ?: "")
                        item { SectionLabel("Outgoing links (${out.size})") }
                        items(out) { (target, resolved) ->
                            ItemRow(if (resolved != null) R.drawable.sym_call_made else R.drawable.sym_link_off, resolved?.let(::noteName) ?: target,
                                if (resolved == null) "Not created yet: tap to create" else parentOf(resolved).ifEmpty { null }) { Hub.follow(target); onDismiss() }
                        }
                    }
                    "Tags" -> {
                        val counts = HashMap<String, Int>()
                        if (text != null) Notes.tags(text).forEach { counts[it] = 1 }
                        else corpus.values.forEach { t -> Notes.tags(t).forEach { counts[it] = (counts[it] ?: 0) + 1 } }
                        val sorted = counts.entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
                        items(sorted) { (tag, n) -> ItemRow(R.drawable.sym_sell, "#$tag", if (path == null) "$n notes" else null) { onTag("#$tag"); onDismiss() } }
                        if (sorted.isEmpty()) item { Text("No tags.", Modifier.padding(20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                    "Properties" -> {
                        if (text != null) {
                            val props = Md.properties(text)
                            items(props) { (k, value) -> ItemRow(R.drawable.sym_data_object, k, value.ifEmpty { "—" }) {} }
                            if (props.isEmpty()) item { Text("No properties.", Modifier.padding(20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        } else {
                            val counts = HashMap<String, Int>()
                            corpus.values.forEach { t -> Md.properties(t).forEach { (k, _) -> counts[k] = (counts[k] ?: 0) + 1 } }
                            items(counts.entries.sortedByDescending { it.value }) { (k, n) -> ItemRow(R.drawable.sym_data_object, k, "$n notes") { onTag("$k:"); onDismiss() } }
                        }
                    }
                    "Outline" -> {
                        val heads = Notes.outline(text ?: "")
                        items(heads) { h ->
                            Text(
                                h.text, Modifier.fillMaxWidth().clickable { onJump(path!!, h.line); onDismiss() }
                                    .padding(start = (20 + (h.level - 1) * 16).dp, end = 20.dp, top = 10.dp, bottom = 10.dp),
                                style = if (h.level <= 2) MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold) else MaterialTheme.typography.bodyLarge,
                                maxLines = 2, overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (heads.isEmpty()) item { Text("No headings.", Modifier.padding(20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
            }
        }
    }
}


/** Every note in a folder, filterable by name or text, sorted by name or last change. */
@Composable
private fun NotesInView(folder: String, open: (String) -> Unit) {
    val v = Hub.vault ?: return
    var filter by rememberSaveable { mutableStateOf("") }
    var byChange by rememberSaveable { mutableStateOf(false) }
    val inside = if (folder.isEmpty()) "" else "$folder/"
    val needle = fold(filter.trim())
    val notes = v.notes.filter { it.path.startsWith(inside) }
    val rows = notes.mapNotNull { e ->
        if (needle.isEmpty() || fold(e.name).contains(needle)) e to null
        else Hub.text(e.path)?.lineSequence()?.firstOrNull { fold(it).contains(needle) }?.let { e to it.trim() }
    }.let { r -> if (byChange) r.sortedByDescending { it.first.modified } else r.sortedWith(compareBy(local.carnet.core.nameOrder) { it.first.name }) }
    Column {
        Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(filter, { filter = it }, Modifier.weight(1f), placeholder = { Text("Filter ${notes.size} notes") }, singleLine = true, leadingIcon = { Sym(R.drawable.sym_filter_list) })
            Spacer(Modifier.width(8.dp))
            FilterChip(byChange, { byChange = !byChange }, { Text(if (byChange) "Changed" else "Name") }, leadingIcon = { Sym(R.drawable.sym_swap_vert, null, Modifier.size(18.dp)) })
        }
        for ((e, line) in rows.take(300)) ItemRow(R.drawable.sym_description, e.name, line ?: parentOf(e.path).ifEmpty { null }) { open(e.path) }
    }
}

/** Open tabs, as the desktop's tab bar and its menu. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TabsSheet(onDismiss: () -> Unit) {
    ModalBottomSheet(onDismiss) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Tabs", Modifier.weight(1f).padding(start = 8.dp), style = MaterialTheme.typography.titleMedium)
            TextButton({
                Hub.tabs.mapNotNull { (it.place as? Place.Note)?.path }.forEach { if (it !in Hub.bookmarks) Hub.setBookmarked(it, true) }
                onDismiss()
            }) { Text("Bookmark all") }
            TextButton({ Hub.closeAll(); onDismiss() }) { Text("Close all") }
            IconButton({ Hub.newTab(); onDismiss() }) { Sym(R.drawable.sym_add, "New tab") }
        }
        LazyColumn(Modifier.padding(bottom = 24.dp)) {
            items(Hub.tabs.size) { i ->
                val t = Hub.tabs[i]
                val (icon, label) = when (val p = t.place) {
                    is Place.Note -> R.drawable.sym_description to noteName(p.path)
                    Place.Graph -> R.drawable.sym_hub to "Graph view"
                    Place.Cards -> R.drawable.sym_dashboard to "Cards View"
                    null -> R.drawable.sym_tab to "New tab"
                }
                Surface(color = if (i == Hub.current) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow) {
                    ItemRow(icon, label, (t.place as? Place.Note)?.path?.let(::parentOf)?.ifEmpty { null },
                        trailing = { IconButton({ Hub.closeTab(i) }) { Sym(R.drawable.sym_close, "Close tab") } }) { Hub.current = i; Hub.saveTabs(); onDismiss() }
                }
            }
        }
    }
}

/** A full-screen chooser with a filter field: the quick switcher, the link picker and the command palette. */
@Composable
fun Chooser(placeholder: String, onDismiss: () -> Unit, content: @Composable (String) -> Unit) {
    var query by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Dialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.imePadding()) {
                Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onDismiss) { Sym(R.drawable.sym_arrow_back, "Close") }
                    OutlinedTextField(query, { query = it }, Modifier.weight(1f).focusRequester(focus), placeholder = { Text(placeholder) }, singleLine = true)
                }
                content(query)
            }
        }
    }
}

/** Ctrl+O: notes by name; a name that matches nothing can be created. */
@Composable
fun QuickSwitcher(onDismiss: () -> Unit, title: String = "Find or create a note", onPick: (path: String, create: Boolean) -> Unit) {
    val v = Hub.vault ?: return
    Chooser(title, onDismiss) { q ->
        val found = remember(q, Hub.revision) { v.match(q.trim(), 60) }
        LazyColumn {
            if (q.isNotBlank() && v.resolve(q.trim()) == null) item {
                ItemRow(R.drawable.sym_note_add, "Create \"${q.trim()}\"") { onPick(q.trim(), true) }
            }
            items(found) { p ->
                ItemRow(if (p.endsWith(".md")) R.drawable.sym_description else R.drawable.sym_draft, noteName(p).let { if (p.endsWith(".md")) it else p.substringAfterLast('/') },
                    parentOf(p).ifEmpty { null }) { onPick(p, false) }
            }
        }
    }
}

data class Command(val label: String, val icon: Int, val run: () -> Unit)

@Composable
fun CommandPalette(commands: List<Command>, onDismiss: () -> Unit) {
    Chooser("Type a command", onDismiss) { q ->
        val n = fold(q.trim())
        LazyColumn {
            items(commands.filter { n.isEmpty() || fold(it.label).contains(n) }) { c -> ItemRow(c.icon, c.label) { onDismiss(); c.run() } }
        }
    }
}

/** The desktop's Settings page: fonts and sizes for editing and reading, readable line length. */
@Composable
fun SettingsDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = { Hub.saveSettings(); onDismiss() },
        title = { Text("Settings") },
        text = {
            LazyColumn(Modifier.heightIn(max = 520.dp)) {
                item {
                    FontSetting("Editing", Hub.editFont, { Hub.editFont = it }, Hub.editSize) { Hub.editSize = it }
                    FontSetting("Reading", Hub.readFont, { Hub.readFont = it }, Hub.readSize) { Hub.readSize = it }
                    Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Readable line length", style = MaterialTheme.typography.bodyLarge)
                            Text("Keeps lines short on wide screens", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(Hub.readable, { Hub.readable = it })
                    }
                }
            }
        },
        confirmButton = { TextButton({ Hub.saveSettings(); onDismiss() }) { Text("Done") } },
    )
}

@Composable
private fun FontSetting(label: String, font: String, setFont: (String) -> Unit, size: Float, setSize: (Float) -> Unit) {
    Column(Modifier.padding(vertical = 8.dp)) {
        Text(label, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        Row(horizontalArrangement = Gap) { for (f in fontNames) FilterChip(font == f, { setFont(f) }, { Text(f, fontFamily = fontOf(f)) }) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("${size.toInt()}", Modifier.width(32.dp))
            Slider(size, { setSize(it.toInt().toFloat()) }, valueRange = 12f..28f, steps = 15)
        }
    }
}

@Composable
fun ManageVaults(onDismiss: () -> Unit) {
    var list by remember { mutableStateOf(Hub.vaultPaths) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Vaults") },
        text = {
            Column {
                Text("Removing a vault only takes it off this list; its files stay.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.size(8.dp))
                for (p in list) ItemRow(R.drawable.sym_folder, java.io.File(p).name, p, trailing = {
                    if (p != Hub.vault?.root?.path) IconButton({ Hub.forgetVault(p); list = Hub.vaultPaths }) { Sym(R.drawable.sym_close, "Remove from the list") }
                }) {}
            }
        },
        confirmButton = { TextButton(onDismiss) { Text("Done") } },
    )
}

/** The desktop's `carnet check-links`: links and embeds to notes that do not exist. */
@Composable
fun MissingLinks(onDismiss: () -> Unit, onJump: (String, Int) -> Unit) {
    val v = Hub.vault ?: return
    val broken = remember(Hub.revision) { v.brokenLinks() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Missing links (${broken.size})") },
        text = {
            LazyColumn(Modifier.heightIn(max = 480.dp)) {
                items(broken) { b ->
                    ItemRow(R.drawable.sym_link_off, (if (b.embed) "![[" else "[[") + b.target + "]]", "${b.path}:${b.line}") { Hub.openNote(b.path); onJump(b.path, b.line - 1); onDismiss() }
                }
                if (broken.isEmpty()) item { Text("Every link points to a note.") }
            }
        },
        confirmButton = { TextButton(onDismiss) { Text("Done") } },
    )
}
