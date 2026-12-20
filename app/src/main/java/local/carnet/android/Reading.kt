package local.carnet.android

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.ui.res.painterResource
import androidx.compose.material3.Icon
import androidx.compose.ui.semantics.Role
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import local.carnet.core.Md
import local.carnet.core.noteName
import java.io.File

/** Colours for rendered Markdown, from the theme. */
data class MdColors(val text: Color, val muted: Color, val link: Color, val tag: Color, val code: Color, val codeBg: Color, val highlight: Color)

@Composable
fun mdColors(): MdColors {
    val c = MaterialTheme.colorScheme
    return MdColors(c.onSurface, c.onSurfaceVariant, c.primary, c.tertiary, c.secondary, c.surfaceContainerHighest, c.tertiaryContainer)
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
            else -> Unit
        }
    }
}

@Composable
fun ReadingView(path: String, text: String, jump: Int?, onJumped: () -> Unit, onTag: (String) -> Unit, footer: @Composable () -> Unit) {
    val blocks = remember(text) { Md.parse(text) }
    val colors = mdColors()
    val onLink = linkHandler(onTag)
    val state = rememberLazyListState()
    LaunchedEffect(jump, blocks) {
        if (jump != null) {
            val i = blocks.indexOfLast { it.line <= jump }.coerceAtLeast(0)
            state.scrollToItem(i)
            onJumped()
        }
    }
    val base = TextStyle(fontFamily = fontOf(Hub.readFont), fontSize = Hub.readSize.sp, lineHeight = (Hub.readSize * 1.5f).sp, color = colors.text)
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            Modifier.fillMaxHeight().then(if (Hub.readable) Modifier.widthIn(max = 720.dp) else Modifier).fillMaxWidth(),
            state = state,
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 96.dp),
        ) {
            // No title item: the note's name is already in the top bar. Items are now the blocks, so a jump lands on its block.
            itemsIndexed(blocks) { _, b ->
                BlockView(path, text, b, base, colors, onLink, depth = 0)
            }
            if (blocks.isEmpty()) item { Text("This note is empty.", style = base.copy(color = colors.muted)) }
            item { footer() }
        }
    }
}

@Composable
fun BlockView(path: String, text: String, b: Md.Block, base: TextStyle, colors: MdColors, onLink: (Md.Run) -> Unit, depth: Int) {
    var menu by remember { mutableStateOf(false) }
    val clip = LocalClipboardManager.current
    val lines = remember(text) { text.split('\n') }
    val mod = Modifier.fillMaxWidth().padding(vertical = 4.dp).pointerInputLongPress { menu = true }
    Box {
        when (b.kind) {
            Md.BlockKind.Properties -> Surface(mod, shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    for ((k, v) in b.properties) Row {
                        Text(k, style = base.copy(color = colors.muted, fontSize = (Hub.readSize * 0.85f).sp), modifier = Modifier.width(110.dp))
                        Text(annotate(Md.parseInline(v), colors, onLink), style = base.copy(fontSize = (Hub.readSize * 0.85f).sp))
                    }
                }
            }
            Md.BlockKind.Heading -> {
                val scale = when (b.level) { 1 -> 1.6f; 2 -> 1.4f; 3 -> 1.25f; 4 -> 1.1f; else -> 1f }
                Text(
                    annotate(b.runs, colors, onLink),
                    mod.padding(top = if (b.level <= 2) 10.dp else 4.dp),
                    style = base.copy(fontSize = (Hub.readSize * scale).sp, lineHeight = (Hub.readSize * scale * 1.3f).sp, fontWeight = FontWeight.Bold),
                )
            }
            Md.BlockKind.Paragraph -> Text(annotate(b.runs, colors, onLink), mod, style = base)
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
                            Modifier.size(box).clip(RoundedCornerShape(3.dp))
                                .then(if (checked) Modifier.background(c.primary) else Modifier.border(1.5.dp, c.onSurfaceVariant, RoundedCornerShape(3.dp))),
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
                Text(
                    annotate(b.runs, colors, onLink),
                    Modifier.offset(y = drop),
                    style = if (done) base.copy(color = colors.muted, textDecoration = TextDecoration.LineThrough) else base,
                )
            }
            Md.BlockKind.Quote -> Row(mod.height(IntrinsicSize.Min)) {
                Box(Modifier.width(3.dp).fillMaxHeight().background(colors.muted.copy(alpha = 0.5f)))
                Spacer(Modifier.width(12.dp))
                Text(annotate(b.runs, colors, onLink), style = base.copy(color = colors.muted))
            }
            Md.BlockKind.Callout -> {
                val c = MaterialTheme.colorScheme
                val (bg, fg) = when (b.marker) {
                    "warning", "caution", "attention" -> c.secondaryContainer to c.onSecondaryContainer
                    "danger", "error", "bug", "failure", "fail", "missing" -> c.errorContainer to c.onErrorContainer
                    "tip", "hint", "important", "success", "check", "done" -> c.tertiaryContainer to c.onTertiaryContainer
                    else -> c.primaryContainer to c.onPrimaryContainer
                }
                Surface(mod, shape = RoundedCornerShape(12.dp), color = bg, contentColor = fg) {
                    Column(Modifier.padding(12.dp)) {
                        Text(b.title, style = base.copy(color = fg, fontWeight = FontWeight.Bold))
                        if (b.runs.isNotEmpty()) Text(annotate(b.runs, colors.copy(text = fg), onLink), style = base.copy(color = fg))
                    }
                }
            }
            Md.BlockKind.Code, Md.BlockKind.Math -> Surface(mod, shape = RoundedCornerShape(12.dp), color = colors.codeBg) {
                Column(Modifier.padding(12.dp)) {
                    if (b.title.isNotEmpty()) Text(b.title, style = MaterialTheme.typography.labelSmall, color = colors.muted)
                    Text(
                        b.code,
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
            Md.BlockKind.Embed -> Box(mod) { b.runs.firstOrNull()?.let { EmbedView(it, base, colors, onLink, depth) } }
        }
        DropdownMenu(menu, { menu = false }) {
            val runsText = if (b.kind == Md.BlockKind.Code || b.kind == Md.BlockKind.Math) b.code else Md.plain(b.runs).ifEmpty { b.properties.joinToString("\n") { "${it.first}: ${it.second}" } }
            DropdownMenuItem({ Text("Copy text") }, { clip.setText(AnnotatedString(runsText)); menu = false }, leadingIcon = { Sym(R.drawable.sym_content_copy) })
            DropdownMenuItem({ Text("Copy Markdown") }, {
                clip.setText(AnnotatedString(lines.subList(b.line.coerceIn(0, lines.size), (b.endLine + 1).coerceIn(b.line, lines.size)).joinToString("\n")))
                menu = false
            }, leadingIcon = { Sym(R.drawable.sym_code) })
            DropdownMenuItem({ Text("Copy the whole note") }, { clip.setText(AnnotatedString(text)); menu = false }, leadingIcon = { Sym(R.drawable.sym_description) })
        }
    }
}

private fun Modifier.pointerInputLongPress(onLong: () -> Unit) =
    this.pointerInput(Unit) { detectTapGestures(onLongPress = { onLong() }) }

@Composable
private fun TableView(b: Md.Block, base: TextStyle, colors: MdColors, onLink: (Md.Run) -> Unit, modifier: Modifier) {
    val small = base.copy(fontSize = (Hub.readSize * 0.9f).sp)
    val columns = b.rows.maxOf { it.size }
    Box(modifier.horizontalScroll(rememberScrollState())) {
        Column(Modifier.border(1.dp, colors.muted.copy(alpha = 0.3f), RoundedCornerShape(8.dp)).clip(RoundedCornerShape(8.dp))) {
            b.rows.forEachIndexed { r, row ->
                Row(Modifier.then(if (r == 0) Modifier.background(MaterialTheme.colorScheme.surfaceContainer) else Modifier)) {
                    for (c in 0 until columns) {
                        Text(
                            annotate(row.getOrElse(c) { emptyList() }, colors, onLink),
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
        image?.let { Image(it, run.text, Modifier.fillMaxWidth().heightIn(max = 480.dp).clip(RoundedCornerShape(12.dp)).clickable { Hub.openFile(path) }, contentScale = ContentScale.Fit) }
            ?: Text(run.text, style = base.copy(color = colors.muted))
        return
    }
    if (!path.endsWith(".md") || depth > 0) {
        Text(annotate(listOf(Md.Run(Md.Kind.WikiLink, run.text, run.target)), colors, onLink), style = base)
        return
    }
    val inner = Hub.text(path) ?: ""
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(Modifier.padding(12.dp)) {
            Text(annotate(listOf(Md.Run(Md.Kind.WikiLink, noteName(path), path)), colors, onLink), style = base.copy(fontWeight = FontWeight.Bold))
            for (b in Md.parse(inner)) BlockView(path, inner, b, base, colors, onLink, depth + 1)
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
