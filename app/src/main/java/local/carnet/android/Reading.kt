package local.carnet.android

import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import local.carnet.core.Attach
import local.carnet.core.Find
import local.carnet.core.Md
import local.carnet.core.noteName
import local.escale.theme.rounded

/** Colours for rendered Markdown, from the theme. */
data class MdColors(val text: Color, val muted: Color, val link: Color, val tag: Color, val code: Color, val codeBg: Color, val highlight: Color, val found: Color, val current: Color)

@Composable
fun mdColors(): MdColors {
    val c = MaterialTheme.colorScheme
    return MdColors(c.onSurface, c.onSurfaceVariant, c.primary, c.tertiary, c.secondary, c.surfaceContainerHighest, c.tertiaryContainer, c.tertiary.copy(alpha = 0.3f), c.primary.copy(alpha = 0.5f))
}

fun styleOf(style: Int, colors: MdColors): SpanStyle {
    var s = SpanStyle()
    if (style and Md.BOLD != 0) s = s.merge(SpanStyle(fontWeight = FontWeight.Bold))
    if (style and Md.ITALIC != 0) s = s.merge(SpanStyle(fontStyle = FontStyle.Italic))
    if (style and Md.STRIKE != 0) s = s.merge(SpanStyle(textDecoration = TextDecoration.LineThrough))
    if (style and Md.CODE != 0) s = s.merge(SpanStyle(fontFamily = FontFamily.Monospace, color = colors.code, background = colors.codeBg))
    if (style and Md.HIGHLIGHT != 0) s = s.merge(SpanStyle(background = colors.highlight))
    if (style and Md.MATH != 0) s = s.merge(SpanStyle(fontFamily = FontFamily.Serif, fontStyle = FontStyle.Italic))
    return s
}

/** Runs as styled text with tappable links: notes, web addresses and tags. */
fun annotate(runs: List<Md.Run>, colors: MdColors, onLink: (Md.Run) -> Unit): AnnotatedString = buildAnnotatedString {
    for (r in runs) {
        val base = styleOf(r.style, colors)
        when (r.kind) {
            Md.Kind.Text -> withStyle(base) { append(r.text) }
            // Where a picture cannot stand on its own (a heading, a table cell), its name opens it.
            Md.Kind.Image -> withLink(LinkAnnotation.Clickable("Image" + r.target, TextLinkStyles(base.merge(SpanStyle(color = colors.link)))) { onLink(r) }) {
                append(r.text.ifEmpty { Attach.decode(r.target).substringAfterLast('/') })
            }
            else -> {
                val color = if (r.kind == Md.Kind.Tag) colors.tag else colors.link
                val known = r.kind != Md.Kind.WikiLink || Hub.vault?.resolve(r.target) != null
                val ls = base.merge(SpanStyle(color = if (known) color else color.copy(alpha = 0.6f), textDecoration = if (r.kind == Md.Kind.Tag) null else TextDecoration.Underline))
                withLink(LinkAnnotation.Clickable(r.kind.name + r.target, TextLinkStyles(ls)) { onLink(r) }) { append(r.text) }
            }
        }
    }
}

/** What a tap on a link does, wherever links are shown. */
@Composable
fun linkHandler(onTag: (String) -> Unit): (Md.Run) -> Unit {
    val uri = LocalUriHandler.current
    return { r ->
        when (r.kind) {
            Md.Kind.WikiLink -> Hub.follow(r.target)
            Md.Kind.Url -> if (r.target.contains("://") || r.target.startsWith("mailto:")) runCatching { uri.openUri(r.target) } else Hub.follow(r.target)
            Md.Kind.Tag -> onTag("#" + r.target)
            Md.Kind.Image -> if ("://" in r.target) runCatching { uri.openUri(r.target) } else openPicture(r.target)
            else -> Unit
        }
    }
}

/** A block of the reading view being edited in place: its source lines [first, first + count). */
private data class BlockEdit(val first: Int, val count: Int, val fresh: Boolean, val id: Long = System.nanoTime())

@Composable
fun ReadingView(path: String, text: String, jump: Int?, onJumped: () -> Unit, onTag: (String) -> Unit, footer: @Composable () -> Unit) {
    val blocks = remember(text) { Md.parse(text) }
    val ranges = remember(text, blocks) { Md.blockRanges(text, blocks) }
    val colors = mdColors()
    val onLink = linkHandler(onTag)
    val state = rememberLazyListState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Like Obsidian's Live Preview, a block at a time: a tap turns a block into its Markdown.
    var edit by remember(path) { mutableStateOf<BlockEdit?>(null) }
    var pictureAfter by remember { mutableStateOf<Int?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris ->
        val line = pictureAfter ?: return@rememberLauncherForActivityResult
        pictureAfter = null
        if (uris.isNotEmpty()) scope.launch { Hub.picturesFor(context, path, uris)?.let { Hub.insertAfter(path, line, it) } }
    }
    LaunchedEffect(jump, blocks) {
        if (jump != null) {
            val i = blocks.indexOfLast { it.line <= jump }.coerceAtLeast(0)
            state.scrollToItem(i)
            onJumped()
        }
    }
    val lines = remember(text) { text.split('\n') }
    fun editBlock(i: Int) { edit = BlockEdit(ranges[i].first, ranges[i].second - ranges[i].first, false) }
    fun editNew() {
        // After the last line; a trailing newline leaves an empty last line, which the new text goes before.
        edit = BlockEdit(if (lines.last().isEmpty()) lines.size - 1 else lines.size, 0, true)
    }
    // The blocks around the one being edited, and the editor in its place.
    val e = edit
    val shown = remember(blocks, ranges, e) {
        val out = ArrayList<Int>() // block index, or -1 for the editor
        var placed = false
        for (i in blocks.indices) {
            val (first, last) = ranges[i]
            if (e != null && !e.fresh && last > e.first && first < e.first + maxOf(e.count, 1)) {
                if (!placed) { out.add(-1); placed = true }
                continue
            }
            if (e != null && !e.fresh && !placed && first >= e.first) { out.add(-1); placed = true }
            out.add(i)
        }
        if (e != null && !placed) out.add(-1)
        out
    }
    val finding = Finder.isOpen(path)
    val matches = remember(blocks, finding, Finder.query) { if (finding) Find.inBlocks(blocks, Finder.query) else emptyList() }
    val current = matches.getOrNull(Finder.index)
    FinderMatches(path, matches) {
        val top = state.layoutInfo.visibleItemsInfo.firstOrNull { it.offset + it.size > 0 }?.index ?: 0
        val block = shown.drop(top).firstOrNull { it >= 0 } ?: 0
        matches.indexOfFirst { it.block >= block }
    }
    // Bring the current match's block on the page; its text then scrolls to the match itself.
    LaunchedEffect(Finder.jumps) {
        val at = shown.indexOf(current?.block ?: return@LaunchedEffect)
        if (at >= 0 && state.layoutInfo.visibleItemsInfo.none { it.index == at }) state.scrollToItem(at, -state.layoutInfo.viewportSize.height / 3)
    }
    val base = TextStyle(fontFamily = fontOf(Hub.readFont), fontSize = Hub.readSize.sp, lineHeight = (Hub.readSize * 1.5f).sp, color = colors.text)
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            Modifier.fillMaxHeight().then(if (Hub.readable) Modifier.widthIn(max = 720.dp) else Modifier).fillMaxWidth(),
            state = state,
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 96.dp),
        ) {
            // No title item: the note's name is already in the top bar. Items are the blocks, so a jump lands on its block.
            items(shown, key = { if (it < 0) "edit" else "b${blocks[it].line}" }) { i ->
                if (i < 0 && e != null) {
                    val source = remember(e.id) { lines.subList(e.first.coerceIn(0, lines.size), (e.first + e.count).coerceIn(e.first.coerceIn(0, lines.size), lines.size)).joinToString("\n") }
                    BlockEditor(path, e, source, base, colors, onChange = { edit = it }, onDone = { edit = null })
                } else if (i >= 0) {
                    val found = remember(matches, i, current) { matches.filter { it.block == i }.ifEmpty { null }?.let { Found(it, current) } }
                    CompositionLocalProvider(LocalFound provides found) {
                        BlockView(path, text, blocks[i], base, colors, onLink, depth = 0,
                            onEdit = { editBlock(i) }, onPicture = { pictureAfter = ranges[i].second; picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) })
                    }
                }
            }
            if (blocks.isEmpty() && e == null) item { Text("This note is empty.", style = base.copy(color = colors.muted)) }
            // A tap below the last block starts a new paragraph.
            item {
                Box(Modifier.fillMaxWidth().height(72.dp).pointerInput(e) { detectTapGestures { if (edit?.fresh == true) edit = null else editNew() } })
            }
            item { footer() }
        }
    }
}

/**
 * The Markdown of one block, typed straight into the note, which saves as the editor does. The
 * check closes it; the picture button adds pictures at the cursor.
 */
@Composable
private fun BlockEditor(path: String, edit: BlockEdit, source: String, base: TextStyle, colors: MdColors, onChange: (BlockEdit) -> Unit, onDone: () -> Unit) {
    var value by remember(edit.id) { mutableStateOf(TextFieldValue(source, TextRange(source.length))) }
    var current by remember(edit.id) { mutableStateOf(edit) }
    val focus = remember { FocusRequester() }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    LaunchedEffect(edit.id) { focus.requestFocus() }
    BackHandler { onDone() }
    fun apply(v: TextFieldValue) {
        val changed = v.text != value.text
        value = v
        if (!changed) return
        val note = Hub.text(path) ?: return
        var e = current
        var t = note
        if (e.fresh) {
            if (v.text.isEmpty()) return // nothing written yet: the note stays as it was
            // A new paragraph needs a blank line after the one before it.
            val lines = note.split('\n')
            if (e.first > 0 && e.first <= lines.size && lines[e.first - 1].isNotBlank()) {
                t = Md.spliceLines(t, e.first, 0, "")
                e = e.copy(first = e.first + 1)
            }
            e = e.copy(fresh = false)
        }
        t = Md.spliceLines(t, e.first, e.count, v.text)
        current = e.copy(count = v.text.split('\n').size)
        Hub.setText(path, t)
        onChange(current)
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris ->
        if (uris.isNotEmpty()) scope.launch {
            val embeds = Hub.picturesFor(context, path, uris) ?: return@launch
            val start = minOf(value.selection.start, value.selection.end)
            val end = maxOf(value.selection.start, value.selection.end)
            apply(TextFieldValue(value.text.substring(0, start) + embeds + value.text.substring(end), TextRange(start + embeds.length)))
        }
    }
    val style = TextStyle(fontFamily = fontOf(Hub.editFont), fontSize = Hub.editSize.sp, lineHeight = (Hub.editSize * 1.5f).sp, color = colors.text)
    Surface(Modifier.fillMaxWidth().padding(vertical = 4.dp), shape = rounded(12.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
        Column {
            BasicTextField(
                value, { apply(it) },
                Modifier.fillMaxWidth().focusRequester(focus).padding(start = 12.dp, end = 12.dp, top = 10.dp),
                textStyle = style,
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                visualTransformation = remember(colors) { Highlight(colors) },
                decorationBox = { inner ->
                    if (value.text.isEmpty()) Text("Write here…", style = style.copy(color = colors.muted))
                    inner()
                },
            )
            Row(Modifier.align(Alignment.End)) {
                IconButton({ picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }) { Sym(R.drawable.sym_image, "Insert picture") }
                IconButton(onDone) { Sym(R.drawable.sym_check, "Done") }
            }
        }
    }
}

/** Opens a picture the note embeds, by the name or path it is written with. */
fun openPicture(target: String) {
    val v = Hub.vault ?: return
    val note = (Hub.tab?.place as? Place.Note)?.path ?: ""
    Attach.resolve(v, note, target)?.let { Hub.openFile(it) }
}

@Composable
fun BlockView(
    path: String, text: String, b: Md.Block, base: TextStyle, colors: MdColors, onLink: (Md.Run) -> Unit, depth: Int,
    onEdit: (() -> Unit)? = null, onPicture: (() -> Unit)? = null,
) {
    var menu by remember { mutableStateOf(false) }
    val clip = LocalClipboardManager.current
    val lines = remember(text) { text.split('\n') }
    val mod = Modifier.fillMaxWidth().padding(vertical = 4.dp).pointerInputTaps(onEdit) { menu = true }
    Box {
        when (b.kind) {
            Md.BlockKind.Properties -> Surface(mod, shape = rounded(12.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    b.properties.forEachIndexed { n, (k, v) ->
                        Row {
                            FoundText(2 * n, AnnotatedString(k), Modifier.width(110.dp), base.copy(color = colors.muted, fontSize = (Hub.readSize * 0.85f).sp))
                            FoundText(2 * n + 1, annotate(Md.parseInline(v), colors, onLink), style = base.copy(fontSize = (Hub.readSize * 0.85f).sp))
                        }
                    }
                }
            }
            Md.BlockKind.Heading -> {
                val scale = when (b.level) { 1 -> 1.6f; 2 -> 1.4f; 3 -> 1.25f; 4 -> 1.1f; else -> 1f }
                FoundText(
                    0, annotate(b.runs, colors, onLink),
                    mod.padding(top = if (b.level <= 2) 10.dp else 4.dp),
                    style = base.copy(fontSize = (Hub.readSize * scale).sp, lineHeight = (Hub.readSize * scale * 1.3f).sp, fontWeight = FontWeight.Bold),
                )
            }
            Md.BlockKind.Paragraph -> RunsView(path, b.runs, base, colors, onLink, mod)
            Md.BlockKind.ListItem -> Row(mod.padding(start = (b.level * 20).dp), verticalAlignment = Alignment.Top) {
                if (b.task >= 0) {
                    // A box the size of the text, centred on the first line; the whole line height is the tap area.
                    val density = LocalDensity.current
                    val box = with(density) { (Hub.readSize * 0.85f).sp.toDp() }
                    val checked = b.task == 1
                    Box(
                        Modifier.width(box + 8.dp).height(with(density) { base.lineHeight.toDp() })
                            .clickable(enabled = depth == 0, role = Role.Checkbox) { Hub.toggleTask(path, b.line) },
                        Alignment.CenterStart,
                    ) {
                        val c = MaterialTheme.colorScheme
                        Box(
                            Modifier.size(box).clip(rounded(3.dp))
                                .then(if (checked) Modifier.background(c.primary) else Modifier.border(1.5.dp, c.onSurfaceVariant, rounded(3.dp))),
                            Alignment.Center,
                        ) {
                            if (checked) Icon(painterResource(R.drawable.sym_check), null, Modifier.size(box), tint = c.onPrimary)
                        }
                    }
                    Spacer(Modifier.width(4.dp))
                } else {
                    Text(b.marker, style = base.copy(color = colors.muted), modifier = Modifier.widthIn(min = 18.dp))
                    Spacer(Modifier.width(6.dp))
                }
                val done = b.task == 1
                // Task text sits a little lower, so it reads level with its box.
                val drop = if (b.task >= 0) with(LocalDensity.current) { (Hub.readSize * 0.1f).sp.toDp() } else 0.dp
                RunsView(
                    path, b.runs, if (done) base.copy(color = colors.muted, textDecoration = TextDecoration.LineThrough) else base,
                    colors, onLink, Modifier.offset(y = drop),
                )
            }
            Md.BlockKind.Quote -> Row(mod.height(IntrinsicSize.Min)) {
                Box(Modifier.width(3.dp).fillMaxHeight().background(colors.muted.copy(alpha = 0.5f)))
                Spacer(Modifier.width(12.dp))
                FoundText(0, annotate(b.runs, colors, onLink), style = base.copy(color = colors.muted))
            }
            Md.BlockKind.Callout -> {
                val c = MaterialTheme.colorScheme
                val (bg, fg) = when (b.marker) {
                    "warning", "caution", "attention" -> c.secondaryContainer to c.onSecondaryContainer
                    "danger", "error", "bug", "failure", "fail", "missing" -> c.errorContainer to c.onErrorContainer
                    "tip", "hint", "important", "success", "check", "done" -> c.tertiaryContainer to c.onTertiaryContainer
                    else -> c.primaryContainer to c.onPrimaryContainer
                }
                Surface(mod, shape = rounded(12.dp), color = bg, contentColor = fg) {
                    Column(Modifier.padding(12.dp)) {
                        FoundText(0, AnnotatedString(b.title), style = base.copy(color = fg, fontWeight = FontWeight.Bold))
                        if (b.runs.isNotEmpty()) FoundText(1, annotate(b.runs, colors.copy(text = fg), onLink), style = base.copy(color = fg))
                    }
                }
            }
            Md.BlockKind.Code, Md.BlockKind.Math -> Surface(mod, shape = rounded(12.dp), color = colors.codeBg) {
                Column(Modifier.padding(12.dp)) {
                    if (b.title.isNotEmpty()) FoundText(0, AnnotatedString(b.title), style = MaterialTheme.typography.labelSmall.copy(color = colors.muted))
                    FoundText(
                        1, AnnotatedString(b.code),
                        Modifier.horizontalScroll(rememberScrollState()),
                        style = base.copy(
                            fontFamily = if (b.kind == Md.BlockKind.Math) FontFamily.Serif else FontFamily.Monospace,
                            fontStyle = if (b.kind == Md.BlockKind.Math) FontStyle.Italic else FontStyle.Normal,
                            fontSize = (Hub.readSize * 0.85f).sp, lineHeight = (Hub.readSize * 1.25f).sp,
                        ),
                        softWrap = false,
                    )
                }
            }
            Md.BlockKind.Rule -> HorizontalDivider(mod.padding(vertical = 8.dp))
            Md.BlockKind.Table -> TableView(b, base, colors, onLink, mod)
            Md.BlockKind.Embed -> Column(mod, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (r in b.runs) if (r.kind == Md.Kind.Image) PictureView(path, r, base, colors, onLink) else EmbedView(r, base, colors, onLink, depth)
            }
        }
        DropdownMenu(menu, { menu = false }) {
            val runsText = if (b.kind == Md.BlockKind.Code || b.kind == Md.BlockKind.Math) b.code else Md.plain(b.runs).ifEmpty { b.properties.joinToString("\n") { "${it.first}: ${it.second}" } }
            DropdownMenuItem({ Text("Copy text") }, { clip.setText(AnnotatedString(runsText)); menu = false }, leadingIcon = { Sym(R.drawable.sym_content_copy) })
            DropdownMenuItem({ Text("Copy Markdown") }, {
                clip.setText(AnnotatedString(lines.subList(b.line.coerceIn(0, lines.size), (b.endLine + 1).coerceIn(b.line, lines.size)).joinToString("\n")))
                menu = false
            }, leadingIcon = { Sym(R.drawable.sym_code) })
            DropdownMenuItem({ Text("Copy the whole note") }, { clip.setText(AnnotatedString(text)); menu = false }, leadingIcon = { Sym(R.drawable.sym_description) })
            if (onEdit != null) DropdownMenuItem({ Text("Edit") }, { menu = false; onEdit() }, leadingIcon = { Sym(R.drawable.sym_edit_note) })
            if (onPicture != null) DropdownMenuItem({ Text("Insert picture below") }, { menu = false; onPicture() }, leadingIcon = { Sym(R.drawable.sym_image) })
        }
    }
}

private fun Modifier.pointerInputTaps(onTap: (() -> Unit)?, onLong: () -> Unit) =
    this.pointerInput(onTap) { detectTapGestures(onTap = onTap?.let { tap -> { _: Offset -> tap() } }, onLongPress = { onLong() }) }

/** Inline content: text with its links, and pictures on lines of their own between it. */
@Composable
private fun RunsView(path: String, runs: List<Md.Run>, style: TextStyle, colors: MdColors, onLink: (Md.Run) -> Unit, modifier: Modifier = Modifier) {
    val pieces = remember(runs) { Md.pieces(runs) }
    if (pieces.size == 1 && !Md.isPicture(pieces[0])) {
        FoundText(0, annotate(runs, colors, onLink), modifier, style)
        return
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        var texts = 0
        for (piece in pieces) {
            if (Md.isPicture(piece)) PictureView(path, piece[0], style, colors, onLink)
            else FoundText(texts++, annotate(piece, colors, onLink), style = style)
        }
    }
}

/**
 * A picture the note embeds, at its own size or the one asked for ("|300", "|300x200"), never
 * wider than the page. Pictures on the web are not fetched: their address is a link.
 */
@Composable
private fun PictureView(note: String, run: Md.Run, base: TextStyle, colors: MdColors, onLink: (Md.Run) -> Unit) {
    val v = Hub.vault ?: return
    val path = remember(note, run.target, Hub.revision) { Attach.resolve(v, note, run.target) }
    if (path == null) {
        if ("://" in run.target) Text(annotate(listOf(run.copy(text = run.text.ifEmpty { run.target })), colors, onLink), style = base)
        else Text("Missing picture: ${Attach.decode(run.target)}", style = base.copy(color = colors.muted))
        return
    }
    val file = v.absolute(path)
    val image by produceState<ImageBitmap?>(null, file, file.lastModified()) { value = withContext(Dispatchers.IO) { decode(file) } }
    val bitmap = image
    if (bitmap == null) {
        Text(run.text.ifEmpty { path.substringAfterLast('/') }, style = base.copy(color = colors.muted))
        return
    }
    // Like Obsidian, a pixel of the picture is a pixel of the page (a dp here), unless a size is asked for.
    val width = (if (run.width > 0) run.width else bitmap.width).dp
    val shape = if (run.width > 0 && run.height > 0) run.width.toFloat() / run.height else bitmap.width.toFloat() / bitmap.height
    Image(
        bitmap, run.text.ifEmpty { null },
        Modifier.widthIn(max = width).fillMaxWidth().aspectRatio(shape).clip(rounded(12.dp)).clickable { Hub.openFile(path) },
        contentScale = ContentScale.Fit,
    )
}

@Composable
private fun TableView(b: Md.Block, base: TextStyle, colors: MdColors, onLink: (Md.Run) -> Unit, modifier: Modifier) {
    val small = base.copy(fontSize = (Hub.readSize * 0.9f).sp)
    val columns = b.rows.maxOf { it.size }
    Box(modifier.horizontalScroll(rememberScrollState())) {
        Column(Modifier.border(1.dp, colors.muted.copy(alpha = 0.3f), rounded(8.dp)).clip(rounded(8.dp))) {
            b.rows.forEachIndexed { r, row ->
                Row(Modifier.then(if (r == 0) Modifier.background(MaterialTheme.colorScheme.surfaceContainer) else Modifier)) {
                    for (c in 0 until columns) {
                        FoundText(
                            r * columns + c, annotate(row.getOrElse(c) { emptyList() }, colors, onLink),
                            Modifier.width(140.dp).padding(horizontal = 10.dp, vertical = 6.dp),
                            style = if (r == 0) small.copy(fontWeight = FontWeight.Bold) else small,
                        )
                    }
                }
                if (r < b.rows.size - 1) HorizontalDivider(color = colors.muted.copy(alpha = 0.2f))
            }
        }
    }
}

private val imageKinds = setOf("png", "jpg", "jpeg", "gif", "webp", "bmp", "svg", "avif")

/** ![[image.png]] shows the picture; ![[Note]] shows the note inside this one. */
@Composable
private fun EmbedView(run: Md.Run, base: TextStyle, colors: MdColors, onLink: (Md.Run) -> Unit, depth: Int) {
    val v = Hub.vault ?: return
    val path = v.resolve(run.target)
    if (path == null) {
        Text(annotate(listOf(run.copy(text = run.text)), colors, onLink), style = base.copy(color = colors.muted))
        return
    }
    val ext = path.substringAfterLast('.', "").lowercase()
    if (ext in imageKinds && ext != "svg") {
        val file = v.absolute(path)
        val image by produceState<ImageBitmap?>(null, file) { value = withContext(Dispatchers.IO) { decode(file) } }
        image?.let { Image(it, run.text, Modifier.fillMaxWidth().heightIn(max = 480.dp).clip(rounded(12.dp)).clickable { Hub.openFile(path) }, contentScale = ContentScale.Fit) }
            ?: Text(run.text, style = base.copy(color = colors.muted))
        return
    }
    if (!path.endsWith(".md") || depth > 0) {
        Text(annotate(listOf(Md.Run(Md.Kind.WikiLink, run.text, run.target)), colors, onLink), style = base)
        return
    }
    val inner = Hub.text(path) ?: ""
    Surface(Modifier.fillMaxWidth(), shape = rounded(12.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.padding(12.dp)) {
            Text(annotate(listOf(Md.Run(Md.Kind.WikiLink, noteName(path), path)), colors, onLink), style = base.copy(fontWeight = FontWeight.Bold))
            // Find looks in the open note, not in those it embeds.
            CompositionLocalProvider(LocalFound provides null) {
                for (b in Md.parse(inner)) BlockView(path, inner, b, base, colors, onLink, depth + 1)
            }
        }
    }
}

/** Decodes a picture no larger than the screen needs. */
fun decode(file: File, maxSide: Int = 1600): ImageBitmap? = runCatching {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    var sample = 1
    while (bounds.outWidth / sample > maxSide || bounds.outHeight / sample > maxSide) sample *= 2
    BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
}.getOrNull()
