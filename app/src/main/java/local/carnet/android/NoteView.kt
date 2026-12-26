package local.carnet.android

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.launch
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import local.carnet.core.Find
import local.carnet.core.Md

/** Colours the Markdown as it is typed; nothing changes length, so the caret stays put. */
internal class Highlight(val colors: MdColors, val found: List<IntRange> = emptyList(), val current: IntRange? = null) : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val b = AnnotatedString.Builder(text.text)
        for (s in Md.highlight(text.text)) {
            if (s.end <= s.start || s.end > text.length) continue
            val style = when (s.mark) {
                Md.Mark.Muted, Md.Mark.Marker -> SpanStyle(color = colors.muted)
                Md.Mark.Heading -> SpanStyle(color = colors.link, fontWeight = FontWeight.Bold)
                Md.Mark.Code -> SpanStyle(color = colors.code, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
                Md.Mark.Tag -> SpanStyle(color = colors.tag)
                Md.Mark.Link -> SpanStyle(color = colors.link)
                Md.Mark.Bold -> SpanStyle(fontWeight = FontWeight.Bold)
                Md.Mark.Italic -> SpanStyle(fontStyle = FontStyle.Italic)
                Md.Mark.Strike -> SpanStyle(textDecoration = TextDecoration.LineThrough)
                Md.Mark.Highlight -> SpanStyle(background = colors.highlight)
            }
            b.addStyle(style, s.start, s.end)
        }
        for (m in found) if (m.last < text.length) b.addStyle(SpanStyle(background = if (m == current) colors.current else colors.found), m.first, m.last + 1)
        return TransformedText(b.toAnnotatedString(), OffsetMapping.Identity)
    }

    override fun equals(other: Any?) = other is Highlight && other.colors == colors && other.found == found && other.current == current
    override fun hashCode() = 31 * colors.hashCode() + found.hashCode()
}

/** Undo and redo per note, grouping typing into steps. */
class History {
    private val back = ArrayList<TextFieldValue>()
    private val ahead = ArrayList<TextFieldValue>()
    private var last = 0L
    fun record(before: TextFieldValue) {
        val now = System.currentTimeMillis()
        if (now - last > 1000 || back.isEmpty()) { back.add(before); if (back.size > 200) back.removeAt(0) }
        last = now
        ahead.clear()
    }
    fun mark(before: TextFieldValue) { back.add(before); last = 0; ahead.clear() }
    fun undo(current: TextFieldValue): TextFieldValue? = back.removeLastOrNull()?.also { ahead.add(current); last = 0 }
    fun redo(current: TextFieldValue): TextFieldValue? = ahead.removeLastOrNull()?.also { back.add(current); last = 0 }
}

private val histories = HashMap<String, History>()
fun historyOf(path: String) = histories.getOrPut(path) { History() }

@Composable
fun EditorView(doc: Doc, jump: Int?, onJumped: () -> Unit, focus: FocusRequester, onFocus: (Boolean) -> Unit, footer: @Composable () -> Unit) {
    val colors = mdColors()
    val scroll = rememberScrollState()
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val history = historyOf(doc.path)
    LaunchedEffect(jump, layout != null) {
        val l = layout ?: return@LaunchedEffect
        if (jump != null) {
            val at = Format.lineStart(doc.value.text, jump).coerceAtMost(doc.value.text.length)
            doc.value = doc.value.copy(selection = TextRange(at))
            scroll.scrollTo(l.getLineTop(l.getLineForOffset(at)).toInt())
            onJumped()
        }
    }
    val finding = Finder.isOpen(doc.path)
    val matches = remember(doc.value.text, finding, Finder.query) { if (finding) Find.inText(doc.value.text, Finder.query) else emptyList() }
    val current = matches.getOrNull(Finder.index)
    FinderMatches(doc.path, matches) { matches.indexOfFirst { it.first >= doc.value.selection.min } }
    LaunchedEffect(Finder.jumps, layout != null) {
        val l = layout ?: return@LaunchedEffect
        val m = current ?: return@LaunchedEffect
        // Selected too, so the cursor is there once Find closes.
        doc.value = doc.value.copy(selection = TextRange(m.first, m.last + 1))
        val line = l.getLineForOffset(m.first.coerceAtMost(l.layoutInput.text.length))
        if (l.getLineTop(line) < scroll.value || l.getLineBottom(line) > scroll.value + scroll.viewportSize) {
            scroll.animateScrollTo((l.getLineTop(line) - scroll.viewportSize / 3).toInt().coerceAtLeast(0))
        }
    }
    val style = TextStyle(fontFamily = fontOf(Hub.editFont), fontSize = Hub.editSize.sp, lineHeight = (Hub.editSize * 1.5f).sp, color = colors.text)
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.fillMaxSize().then(if (Hub.readable) Modifier.widthIn(max = 720.dp) else Modifier).verticalScroll(scroll).padding(horizontal = 20.dp)) {
            BasicTextField(
                doc.value,
                { v -> if (v.text != doc.value.text) history.record(doc.value); Hub.edit(doc, v) },
                Modifier.fillMaxWidth().focusRequester(focus).onFocusChanged { onFocus(it.isFocused) }.padding(top = 8.dp, bottom = 8.dp),
                textStyle = style,
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                visualTransformation = remember(colors, matches, current) { Highlight(colors, matches, current) },
                onTextLayout = { layout = it },
                decorationBox = { inner ->
                    if (doc.value.text.isEmpty()) Text("Start writing…", style = style.copy(color = colors.muted))
                    inner()
                },
            )
            // Tapping below the text puts the cursor at its end.
            Box(Modifier.fillMaxWidth().padding(bottom = 120.dp).clickable(indication = null, interactionSource = null) {
                doc.value = doc.value.copy(selection = TextRange(doc.value.text.length)); focus.requestFocus()
            }) { footer() }
        }
    }
}

/** The formatting bar above the keyboard: the desktop's right-click menu for a phone. */
@Composable
fun FormatBar(doc: Doc, onPickLink: () -> Unit) {
    val history = historyOf(doc.path)
    val focusManager = LocalFocusManager.current
    fun apply(f: (TextFieldValue) -> TextFieldValue) { history.mark(doc.value); Hub.edit(doc, f(doc.value)) }
    var headings by remember { mutableStateOf(false) }
    var inserts by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    // Pictures are copied into the vault's attachment folder and embedded at the cursor, like Obsidian's.
    val pictures = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris ->
        if (uris.isNotEmpty()) scope.launch {
            val embeds = Hub.picturesFor(context, doc.path, uris) ?: return@launch
            apply { Format.insert(it, embeds) }
        }
    }
    Surface(color = MaterialTheme.colorScheme.surfaceContainer, tonalElevation = 2.dp) {
        Column {
            HorizontalDivider()
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton({ history.undo(doc.value)?.let { Hub.edit(doc, it) } }) { Sym(R.drawable.sym_undo, "Undo") }
                IconButton({ history.redo(doc.value)?.let { Hub.edit(doc, it) } }) { Sym(R.drawable.sym_redo, "Redo") }
                IconButton(onPickLink) { Sym(R.drawable.sym_link, "Add a link") }
                IconButton({ apply { Format.line(it, Format.Line.Task) } }) { Sym(R.drawable.sym_check_box, "Task") }
                IconButton({ apply { Format.line(it, Format.Line.Bullet) } }) { Sym(R.drawable.sym_format_list_bulleted, "Bullet list") }
                IconButton({ apply { Format.line(it, Format.Line.Numbered) } }) { Sym(R.drawable.sym_format_list_numbered, "Numbered list") }
                Box {
                    IconButton({ headings = true }) { Sym(R.drawable.sym_title, "Heading") }
                    DropdownMenu(headings, { headings = false }) {
                        for (n in 1..6) DropdownMenuItem({ Text("Heading $n") }, { apply { Format.line(it, Format.Line.entries[Format.Line.H1.ordinal + n - 1]) }; headings = false })
                        DropdownMenuItem({ Text("Body") }, { apply { Format.line(it, Format.Line.Body) }; headings = false })
                    }
                }
                IconButton({ apply { Format.wrap(it, "**") } }) { Sym(R.drawable.sym_format_bold, "Bold") }
                IconButton({ apply { Format.wrap(it, "*") } }) { Sym(R.drawable.sym_format_italic, "Italic") }
                IconButton({ apply { Format.wrap(it, "~~") } }) { Sym(R.drawable.sym_strikethrough_s, "Strikethrough") }
                IconButton({ apply { Format.wrap(it, "==") } }) { Sym(R.drawable.sym_ink_highlighter, "Highlight") }
                IconButton({ apply { Format.wrap(it, "`") } }) { Sym(R.drawable.sym_code, "Code") }
                IconButton({ apply { Format.line(it, Format.Line.Quote) } }) { Sym(R.drawable.sym_format_quote, "Quote") }
                Box {
                    IconButton({ inserts = true }) { Sym(R.drawable.sym_add_box, "Insert") }
                    DropdownMenu(inserts, { inserts = false }) {
                        fun item(label: String, icon: Int, f: (TextFieldValue) -> TextFieldValue) =
                            @Composable { DropdownMenuItem({ Text(label) }, { apply(f); inserts = false }, leadingIcon = { Sym(icon) }) }
                        DropdownMenuItem({ Text("Picture") }, {
                            inserts = false
                            pictures.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        }, leadingIcon = { Sym(R.drawable.sym_image) })
                        item("External link", R.drawable.sym_open_in_new) { v ->
                            val sel = Format.selectedText(v)
                            Format.insert(v, "[$sel]()", sel.length + 3)
                        }()
                        item("Footnote", R.drawable.sym_notes) { Format.footnote(it) }()
                        item("Table", R.drawable.sym_table) { Format.insert(it, "| Column 1 | Column 2 |\n| --- | --- |\n|  |  |\n", 2, ownLine = true) }()
                        item("Callout", R.drawable.sym_sticky_note_2) { Format.insert(it, "> [!note] \n> ", 10, ownLine = true) }()
                        item("Horizontal rule", R.drawable.sym_horizontal_rule) { Format.insert(it, "---\n", ownLine = true) }()
                        item("Code block", R.drawable.sym_code) { v -> val s = Format.selectedText(v); Format.insert(v, "```\n$s\n```\n", 4 + s.length, ownLine = true) }()
                        item("Math block", R.drawable.sym_functions) { v -> val s = Format.selectedText(v); Format.insert(v, "$$\n$s\n$$\n", 3 + s.length, ownLine = true) }()
                        item("Inline math", R.drawable.sym_functions) { Format.wrap(it, "$") }()
                        item("Comment", R.drawable.sym_code) { Format.wrap(it, "%%") }()
                        item("Clear formatting", R.drawable.sym_close) { Format.clear(it) }()
                    }
                }
                IconButton({ focusManager.clearFocus() }) { Sym(R.drawable.sym_keyboard_hide, "Hide the keyboard") }
            }
        }
    }
}
