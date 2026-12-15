package local.carnet.android

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.boundsInParent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import local.carnet.core.Entry
import local.carnet.core.Md
import local.carnet.core.Notes
import local.carnet.core.fold
import kotlin.math.roundToInt

/** Card colours, sizes and order, kept per vault in the app's preferences, never in the notes. */
class CardPrefs(m: Map<String, Any?>) {
    val colors = mutableStateMapOf<String, String>().apply { (m["colors"] as? Map<*, *>)?.forEach { (k, v) -> put(k.toString(), v.toString()) } }
    /** path → [columns, height in dp (0: fits its text)] */
    val sizes = mutableStateMapOf<String, Pair<Int, Float>>().apply {
        (m["sizes"] as? Map<*, *>)?.forEach { (k, v) ->
            val l = v as? List<*> ?: return@forEach
            put(k.toString(), ((l.getOrNull(0) as? Number)?.toInt() ?: 1) to ((l.getOrNull(1) as? Number)?.toFloat() ?: 0f))
        }
    }
    var order by mutableStateOf((m["order"] as? List<*>)?.map { it.toString() } ?: emptyList())
    var folder by mutableStateOf(m["folder"] as? String ?: "")
    var filter by mutableStateOf("")

    fun save() = Hub.vputJson("cards", linkedMapOf(
        "colors" to colors.toMap(), "sizes" to sizes.mapValues { listOf(it.value.first, it.value.second.toDouble()) },
        "order" to order, "folder" to folder,
    ))
}

@Composable
fun CardsView(onTag: (String) -> Unit, info: (String) -> Unit) {
    val v = Hub.vault ?: return
    val p = remember(v) { CardPrefs(Hub.vjson("cards")) }
    var pickFolder by remember { mutableStateOf(false) }
    var resizing by remember { mutableStateOf<String?>(null) }
    Hub.revision
    val inside = if (p.folder.isEmpty()) "" else "${p.folder}/"
    val needle = fold(p.filter.trim())
    val notes = v.notes.filter { it.path.startsWith(inside) }.filter { e ->
        needle.isEmpty() || fold(e.name).contains(needle) || Hub.text(e.path)?.let { fold(it).contains(needle) } == true
    }
    val (marked, rest) = notes.partition { it.path in Hub.bookmarks }
    val ordered = Notes.sortCards(rest, p.order, { it.path }, { it.modified })
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            AssistChip({ pickFolder = true }, { Text(p.folder.ifEmpty { v.name }, maxLines = 1) }, leadingIcon = { Sym(R.drawable.sym_folder, null, Modifier.size(18.dp)) })
            Spacer(Modifier.width(8.dp))
            OutlinedTextField(p.filter, { p.filter = it }, Modifier.weight(1f), placeholder = { Text("Filter") }, singleLine = true, leadingIcon = { Sym(R.drawable.sym_filter_list) })
        }
        if (resizing != null) Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Drag the corner to resize", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            TextButton({ resizing = null; p.save() }) { Text("Done") }
        }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp).padding(bottom = 96.dp)) {
            if (marked.isNotEmpty()) {
                SectionLabel("Bookmarks", Modifier.padding(start = 0.dp))
                Board(marked, p, resizing, { resizing = it }, onTag, info, reorder = null)
                SectionLabel("Notes", Modifier.padding(start = 0.dp))
            }
            Board(ordered, p, resizing, { resizing = it }, onTag, info) { moved, target ->
                // Drop onto another card: take its place, keeping the rest in order.
                val list = ordered.map { it.path }.toMutableList()
                val from = list.indexOf(moved)
                val to = list.indexOf(target)
                if (from < 0 || to < 0) return@Board
                list.removeAt(from)
                list.add(to, moved)
                p.order = list + p.order.filter { it !in list }
                p.save()
            }
            if (notes.isEmpty()) Text(if (needle.isEmpty()) "No notes here." else "No notes match.", Modifier.padding(20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (pickFolder) VaultFolderPicker("Show the notes of", onDismiss = { pickFolder = false }) { p.folder = it; pickFolder = false; p.save() }
}

/** Cards placed by hand: each goes where the columns it spans are lowest, as on the desktop. */
@Composable
private fun Board(
    items: List<Entry>, p: CardPrefs, resizing: String?, setResizing: (String?) -> Unit,
    onTag: (String) -> Unit, info: (String) -> Unit, reorder: ((String, String) -> Unit)?,
) {
    val density = LocalDensity.current
    val gap = with(density) { 8.dp.roundToPx() }
    val bounds = remember { HashMap<String, Rect>() }
    var dragging by remember { mutableStateOf<String?>(null) }
    var dragOffset by remember { mutableStateOf(Offset.Zero) }
    var columnWidth by remember { mutableFloatStateOf(0f) }
    var columnCount by remember { mutableStateOf(1) }
    Layout(
        content = {
            for (e in items) {
                val size = p.sizes[e.path]
                Box(
                    Modifier
                        .onGloballyPositioned { bounds[e.path] = it.boundsInParent() }
                        .then(if (dragging == e.path) Modifier.graphicsLayer { translationX = dragOffset.x; translationY = dragOffset.y; scaleX = 1.04f; scaleY = 1.04f; shadowElevation = 16f } else Modifier),
                ) {
                    var menu by remember { mutableStateOf(false) }
                    var moved by remember { mutableStateOf(false) }
                    Card(
                        e, p.colors[e.path], fixed = (size?.second ?: 0f) > 0f,
                        Modifier.pointerInput(e.path, reorder) {
                            detectDragGesturesAfterLongPress(
                                onDragStart = { dragging = e.path; dragOffset = Offset.Zero; moved = false },
                                onDrag = { c, d -> c.consume(); dragOffset += d; if (dragOffset.getDistance() > 24f) moved = true },
                                onDragEnd = {
                                    val from = bounds[e.path]
                                    if (!moved || reorder == null || from == null) menu = !moved
                                    else {
                                        val center = from.center + dragOffset
                                        bounds.entries.firstOrNull { it.key != e.path && it.value.contains(center) && items.any { i -> i.path == it.key } }?.let { reorder(e.path, it.key) }
                                    }
                                    dragging = null; dragOffset = Offset.Zero
                                },
                                onDragCancel = { dragging = null; dragOffset = Offset.Zero },
                            )
                        },
                    ) { if (resizing == null) Hub.openNote(e.path) else setResizing(null) }
                    if (resizing == e.path) {
                        // Width snaps to whole columns; the height is free.
                        var start by remember { mutableStateOf(Rect.Zero) }
                        ResizeHandle(Modifier.align(Alignment.BottomEnd), { start = bounds[e.path] ?: Rect.Zero }) { total ->
                            val unit = columnWidth + gap
                            val cols = ((start.width + total.x + gap) / unit).roundToInt().coerceIn(1, columnCount)
                            val height = with(density) { (start.height + total.y).toDp().value }
                            p.sizes[e.path] = cols to height.coerceAtLeast(72f)
                        }
                    }
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem({ Text("Open in new tab") }, { menu = false; Hub.openNote(e.path, newTab = true) }, leadingIcon = { Sym(R.drawable.sym_tab) })
                        DropdownMenuItem({ Text("Links and outline") }, { menu = false; info(e.path) }, leadingIcon = { Sym(R.drawable.sym_side_navigation) })
                        val marked = e.path in Hub.bookmarks
                        DropdownMenuItem({ Text(if (marked) "Remove bookmark" else "Bookmark") }, { menu = false; Hub.setBookmarked(e.path, !marked) },
                            leadingIcon = { Sym(if (marked) R.drawable.sym_bookmark_fill1 else R.drawable.sym_bookmark) })
                        HorizontalDivider()
                        Text("Card color", Modifier.padding(horizontal = 16.dp, vertical = 4.dp), style = MaterialTheme.typography.labelMedium)
                        for (c in listOf("None", "Primary", "Secondary", "Tertiary")) {
                            val key = c.lowercase()
                            val chosen = (p.colors[e.path] ?: "none") == key
                            DropdownMenuItem({ Text(c) }, {
                                menu = false
                                if (key == "none") p.colors.remove(e.path) else p.colors[e.path] = key
                                p.save()
                            }, leadingIcon = { if (chosen) Sym(R.drawable.sym_check) else Spacer(Modifier.size(24.dp)) })
                        }
                        HorizontalDivider()
                        DropdownMenuItem({ Text("Resize card") }, { menu = false; setResizing(e.path) }, leadingIcon = { Sym(R.drawable.sym_open_in_full) })
                        if (size != null) DropdownMenuItem({ Text("Reset card size") }, { menu = false; p.sizes.remove(e.path); p.save() }, leadingIcon = { Sym(R.drawable.sym_restart_alt) })
                    }
                }
            }
        },
    ) { measurables, constraints ->
        val width = constraints.maxWidth
        val cols = (width / 170.dp.roundToPx()).coerceAtLeast(1)
        val colW = (width - gap * (cols - 1)).toFloat() / cols
        columnWidth = colW
        columnCount = cols
        val heights = IntArray(cols)
        val placed = measurables.mapIndexed { i, m ->
            val size = p.sizes[items[i].path]
            val span = (size?.first ?: 1).coerceIn(1, cols)
            val w = (colW * span + gap * (span - 1)).roundToInt()
            val h = size?.second?.takeIf { it > 0f }?.dp?.roundToPx()
            val pl = m.measure(if (h != null) Constraints.fixed(w, h) else Constraints(minWidth = w, maxWidth = w))
            var best = 0
            var bestTop = Int.MAX_VALUE
            for (c in 0..cols - span) {
                val top = (c until c + span).maxOf { heights[it] }
                if (top < bestTop) { bestTop = top; best = c }
            }
            for (c in best until best + span) heights[c] = bestTop + pl.height + gap
            Triple(pl, (best * (colW + gap)).roundToInt(), bestTop)
        }
        layout(width, (heights.maxOrNull() ?: 0).coerceAtLeast(0)) {
            placed.forEachIndexed { i, (pl, x, y) -> pl.place(x, y, zIndex = if (items[i].path == dragging) 1f else 0f) }
        }
    }
}

@Composable
private fun ResizeHandle(modifier: Modifier, onStart: () -> Unit, onDrag: (Offset) -> Unit) {
    var total by remember { mutableStateOf(Offset.Zero) }
    Surface(
        modifier.padding(4.dp).size(36.dp).pointerInput(Unit) {
            detectDragGestures(onDragStart = { total = Offset.Zero; onStart() }) { c, d -> c.consume(); total += d; onDrag(total) }
        },
        shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary,
    ) { Box(contentAlignment = Alignment.Center) { Sym(R.drawable.sym_open_in_full, "Resize", Modifier.size(20.dp)) } }
}

@Composable
private fun Card(e: Entry, color: String?, fixed: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    val (bg, fg) = when (color) {
        "primary" -> c.primaryContainer to c.onPrimaryContainer
        "secondary" -> c.secondaryContainer to c.onSecondaryContainer
        "tertiary" -> c.tertiaryContainer to c.onTertiaryContainer
        else -> c.surfaceContainerLow to c.onSurface
    }
    val text = Hub.text(e.path) ?: ""
    val (lines, more) = remember(text) { Notes.excerpt(text, if (fixed) 60 else 10) }
    val colors = mdColors()
    Surface(
        modifier.fillMaxWidth().clickable(onClick = onClick), shape = RoundedCornerShape(16.dp), color = bg, contentColor = fg,
        border = if (color == null) BorderStroke(1.dp, c.outlineVariant) else null,
    ) {
        Column(Modifier.padding(14.dp).then(if (fixed) Modifier.clipToBounds() else Modifier)) {
            Text(e.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.size(4.dp))
            for (l in lines) {
                Text(
                    excerptText(l, colors, fg),
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontFamily = if (l.mono) FontFamily.Monospace else null,
                        fontWeight = if (l.heading) FontWeight.SemiBold else null,
                        fontSize = if (l.mono) 10.sp else MaterialTheme.typography.bodySmall.fontSize,
                    ),
                    maxLines = if (l.mono) 1 else 3, overflow = TextOverflow.Ellipsis, softWrap = !l.mono,
                )
            }
            if (more && !fixed) Text("…", style = MaterialTheme.typography.bodySmall, color = fg.copy(alpha = 0.6f))
        }
    }
}

private fun excerptText(l: Notes.Line, colors: MdColors, fg: Color): AnnotatedString = buildAnnotatedString {
    if (l.prefix.isNotEmpty()) withStyle(SpanStyle(color = fg.copy(alpha = 0.7f))) { append(l.prefix) }
    for (r in l.runs) {
        var s = styleOf(r.style, colors)
        if (r.kind == Md.Kind.WikiLink || r.kind == Md.Kind.Url) s = s.merge(SpanStyle(color = colors.link))
        if (r.kind == Md.Kind.Tag) s = s.merge(SpanStyle(color = colors.tag))
        if (l.done) s = s.merge(SpanStyle(textDecoration = TextDecoration.LineThrough, color = fg.copy(alpha = 0.6f)))
        withStyle(s) { append(r.text) }
    }
}
