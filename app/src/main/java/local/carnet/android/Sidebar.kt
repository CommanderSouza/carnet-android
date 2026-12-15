package local.carnet.android

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import local.carnet.core.Entry
import local.carnet.core.fold
import local.carnet.core.noteName
import local.carnet.core.parentOf

enum class SideTab(val label: String, val icon: Int) {
    Files("Files", R.drawable.sym_folder), Search("Search", R.drawable.sym_search), Bookmarks("Bookmarks", R.drawable.sym_bookmark)
}

/** What the drawer asks the screen around it to show. */
sealed interface Ask {
    data class Rename(val path: String) : Ask
    data class Move(val path: String) : Ask
    data class Delete(val path: String) : Ask
    data class NewNoteIn(val folder: String) : Ask
    data object OpenVault : Ask
    data object ManageVaults : Ask
}

/** Drawer state that outlives the drawer closing. */
object Side {
    var tab by mutableStateOf(SideTab.Files)
    var query by mutableStateOf("")
    private var cached by mutableStateOf<Set<String>?>(null)

    fun expandedSet(): Set<String> = cached ?: ((Hub.vjson("files")["expanded"] as? List<*>)?.map { it.toString() }?.toSet() ?: emptySet()).also { cached = it }
    fun reset() { cached = null; query = "" }
    fun setExpanded(s: Set<String>) { cached = s; Hub.vputJson("files", mapOf("expanded" to s.toList())) }
    fun search(q: String) { tab = SideTab.Search; query = q }
}

@Composable
fun Sidebar(close: () -> Unit, ask: (Ask) -> Unit, onJump: (String, Int) -> Unit, palette: () -> Unit, settings: () -> Unit) {
    val v = Hub.vault ?: return
    Column(Modifier.fillMaxHeight().width(330.dp)) {
        // The desktop's ribbon.
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton({ Hub.newNote(); close() }) { Sym(R.drawable.sym_note_add, "New note") }
            IconButton({ Hub.newFolder()?.let { ask(Ask.Rename(it)) } }) { Sym(R.drawable.sym_create_new_folder, "New folder") }
            IconButton({ Side.setExpanded(emptySet()) }) { Sym(R.drawable.sym_unfold_less, "Collapse all") }
            IconButton({ Hub.openView(Place.Graph); close() }) { Sym(R.drawable.sym_hub, "Graph view") }
            IconButton({ Hub.openView(Place.Cards); close() }) { Sym(R.drawable.sym_dashboard, "Cards View") }
            IconButton({ close(); palette() }) { Sym(R.drawable.sym_keyboard_command_key, "Command palette") }
            Spacer(Modifier.weight(1f))
            IconButton({ close(); settings() }) { Sym(R.drawable.sym_settings, "Settings") }
        }
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
            SideTab.entries.forEachIndexed { i, t ->
                SegmentedButton(Side.tab == t, { Side.tab = t }, SegmentedButtonDefaults.itemShape(i, SideTab.entries.size), icon = { Sym(t.icon, null, Modifier.size(18.dp)) }) { Text(t.label, maxLines = 1) }
            }
        }
        Spacer(Modifier.size(8.dp))
        Box(Modifier.weight(1f)) {
            when (Side.tab) {
                SideTab.Files -> FileTree(close, ask)
                SideTab.Search -> SearchPane(close, onJump)
                SideTab.Bookmarks -> BookmarkList(close, ask)
            }
        }
        HorizontalDivider()
        VaultSwitcher(ask)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EntryRow(e: Entry, depth: Int, expanded: Boolean, selected: Boolean, onClick: () -> Unit, ask: (Ask) -> Unit, close: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 40.dp)
                .combinedClickable(onClick = onClick, onLongClick = { menu = true })
                .padding(start = (12 + depth * 16).dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val icon = when {
                e.folder && expanded -> R.drawable.sym_expand_more
                e.folder -> R.drawable.sym_chevron_right
                e.note -> R.drawable.sym_description
                else -> R.drawable.sym_draft
            }
            Sym(icon, null, Modifier.size(20.dp), tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(10.dp))
            Text(
                if (e.kind.isEmpty()) e.name else "${e.name}.${e.kind}",
                style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                fontWeight = if (selected) FontWeight.SemiBold else null,
            )
        }
        EntryMenu(e.path, e.folder, menu, { menu = false }, ask, close)
    }
}

@Composable
fun EntryMenu(path: String, folder: Boolean, open: Boolean, dismiss: () -> Unit, ask: (Ask) -> Unit, close: () -> Unit) {
    DropdownMenu(open, dismiss) {
        if (folder) {
            DropdownMenuItem({ Text("New note here") }, { dismiss(); Hub.newNote(path); close() }, leadingIcon = { Sym(R.drawable.sym_note_add) })
            DropdownMenuItem({ Text("New folder here") }, { dismiss(); Hub.newFolder(path)?.let { ask(Ask.Rename(it)) } }, leadingIcon = { Sym(R.drawable.sym_create_new_folder) })
        } else {
            DropdownMenuItem({ Text("Open in new tab") }, { dismiss(); Hub.openNote(path, newTab = true); close() }, leadingIcon = { Sym(R.drawable.sym_tab) })
            val marked = path in Hub.bookmarks
            DropdownMenuItem({ Text(if (marked) "Remove bookmark" else "Bookmark") }, { dismiss(); Hub.setBookmarked(path, !marked) },
                leadingIcon = { Sym(if (marked) R.drawable.sym_bookmark_fill1 else R.drawable.sym_bookmark) })
        }
        DropdownMenuItem({ Text("Rename") }, { dismiss(); ask(Ask.Rename(path)) }, leadingIcon = { Sym(R.drawable.sym_drive_file_rename_outline) })
        DropdownMenuItem({ Text("Move to…") }, { dismiss(); ask(Ask.Move(path)) }, leadingIcon = { Sym(R.drawable.sym_drive_file_move) })
        DropdownMenuItem({ Text("Delete") }, { dismiss(); ask(Ask.Delete(path)) }, leadingIcon = { Sym(R.drawable.sym_delete) })
    }
}

@Composable
private fun FileTree(close: () -> Unit, ask: (Ask) -> Unit) {
    val v = Hub.vault ?: return
    Hub.revision
    val expanded = Side.expandedSet()
    val open = (Hub.tab?.place as? Place.Note)?.path
    // A folder's contents show only while it and every folder above it are open.
    val shown = v.entries.filter { e ->
        var p = parentOf(e.path)
        var ok = true
        while (p.isNotEmpty()) { if (p !in expanded) { ok = false; break }; p = parentOf(p) }
        ok
    }
    LazyColumn(Modifier.fillMaxWidth()) {
        items(shown, key = { it.path }) { e ->
            val isOpen = e.path in expanded
            EntryRow(e, e.depth, isOpen, e.path == open, {
                if (e.folder) Side.setExpanded(if (isOpen) expanded - e.path else expanded + e.path)
                else if (e.note) { Hub.openNote(e.path); close() }
                else Hub.openFile(e.path)
            }, ask, close)
        }
        if (shown.isEmpty()) item { Text("No notes yet.", Modifier.padding(20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@Composable
private fun SearchPane(close: () -> Unit, onJump: (String, Int) -> Unit) {
    val v = Hub.vault ?: return
    Hub.revision
    Column {
        OutlinedTextField(
            Side.query, { Side.query = it }, Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            placeholder = { Text("Search all notes") }, singleLine = true, leadingIcon = { Sym(R.drawable.sym_search) },
            trailingIcon = { if (Side.query.isNotEmpty()) IconButton({ Side.query = "" }) { Sym(R.drawable.sym_close, "Clear") } },
        )
        val hits = remember(Side.query, Hub.revision, Hub.texts) { if (Side.query.isBlank()) emptyList() else v.search(Side.query.trim(), 300, Hub.corpus()) }
        val groups = hits.groupBy { it.path }
        val needle = fold(Side.query.trim())
        LazyColumn(Modifier.fillMaxWidth()) {
            if (Side.query.isNotBlank()) item {
                Text("${groups.size} notes, ${hits.count { it.line > 0 }} lines", Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            for ((path, list) in groups) {
                item(key = "h$path") {
                    ItemRow(R.drawable.sym_description, noteName(path), parentOf(path).ifEmpty { null }) { Hub.openNote(path); close() }
                }
                items(list.filter { it.line > 0 }.take(5), key = { "l${it.path}:${it.line}" }) { h ->
                    val shown = buildAnnotatedString {
                        val at = fold(h.text).indexOf(needle)
                        if (at >= 0 && needle.isNotEmpty() && at + needle.length <= h.text.length) {
                            append(h.text.substring(0, at))
                            withStyle(SpanStyle(background = MaterialTheme.colorScheme.tertiaryContainer, color = MaterialTheme.colorScheme.onTertiaryContainer)) { append(h.text.substring(at, at + needle.length)) }
                            append(h.text.substring(at + needle.length))
                        } else append(h.text)
                    }
                    Text(
                        shown, Modifier.fillMaxWidth().clickable { Hub.openNote(h.path); onJump(h.path, h.line - 1); close() }
                            .padding(start = 60.dp, end = 16.dp, top = 4.dp, bottom = 6.dp),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun BookmarkList(close: () -> Unit, ask: (Ask) -> Unit) {
    val v = Hub.vault ?: return
    Hub.revision
    val marks = remember(Hub.revision, Hub.bookmarks) { v.bookmarks() }
    LazyColumn(Modifier.fillMaxWidth()) {
        items(marks) { b ->
            var menu by remember { mutableStateOf(false) }
            Box {
                when (b.type) {
                    "file" -> ItemRow(R.drawable.sym_bookmark_fill1, b.title.ifEmpty { noteName(b.path) }, parentOf(b.path).ifEmpty { null },
                        trailing = { IconButton({ menu = true }) { Sym(R.drawable.sym_more_vert, "More") } }) {
                        if (b.path.endsWith(".md")) { Hub.openNote(b.path); close() } else Hub.openFile(b.path)
                    }
                    "folder" -> ItemRow(R.drawable.sym_folder, b.title.ifEmpty { b.path.substringAfterLast('/') }) {
                        Side.tab = SideTab.Files
                        var p = b.path
                        val set = Side.expandedSet().toMutableSet()
                        while (p.isNotEmpty()) { set.add(p); p = parentOf(p) }
                        Side.setExpanded(set)
                    }
                    "search" -> ItemRow(R.drawable.sym_search, b.title.ifEmpty { b.query }) { Side.search(b.query) }
                    else -> ItemRow(R.drawable.sym_bookmark, b.title.ifEmpty { b.path.ifEmpty { b.type } }) {}
                }
                if (b.type == "file") EntryMenu(b.path, false, menu, { menu = false }, ask, close)
            }
        }
        if (marks.isEmpty()) item { Text("No bookmarks. Long press a note to bookmark it.", Modifier.padding(20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

@Composable
private fun VaultSwitcher(ask: (Ask) -> Unit) {
    val v = Hub.vault ?: return
    var menu by remember { mutableStateOf(false) }
    Box(Modifier.padding(8.dp)) {
        TextButton({ menu = true }) {
            Sym(R.drawable.sym_folder_open, null, Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(v.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
            Sym(R.drawable.sym_expand_more, null, Modifier.size(20.dp))
        }
        DropdownMenu(menu, { menu = false }) {
            for (p in Hub.vaultPaths) {
                val f = java.io.File(p)
                DropdownMenuItem(
                    { Column { Text(f.name, fontWeight = if (p == v.root.path) FontWeight.Bold else null); Text(p, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) } },
                    { menu = false; if (p != v.root.path && f.isDirectory) Hub.openVault(f) },
                    leadingIcon = { Sym(if (p == v.root.path) R.drawable.sym_check else R.drawable.sym_folder) },
                )
            }
            HorizontalDivider()
            DropdownMenuItem({ Text("Open folder as vault…") }, { menu = false; ask(Ask.OpenVault) }, leadingIcon = { Sym(R.drawable.sym_folder_open) })
            DropdownMenuItem({ Text("Manage vaults…") }, { menu = false; ask(Ask.ManageVaults) }, leadingIcon = { Sym(R.drawable.sym_tune) })
        }
    }
}
