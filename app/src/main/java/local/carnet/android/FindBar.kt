// SPDX-License-Identifier: GPL-3.0-or-later
package local.carnet.android

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import local.carnet.core.Find

/** Find in the open note: what is looked for, and which of the matches the view is at. */
object Finder {
    private var path by mutableStateOf<String?>(null)
    var query by mutableStateOf("")
    var index by mutableIntStateOf(-1)
        private set
    var count by mutableIntStateOf(0)
        private set
    /** Counts the moves to a match, so the view scrolls on each one and not when the text changes. */
    var jumps by mutableIntStateOf(0)
        private set

    fun isOpen(note: String) = path == note
    fun open(note: String) { if (path != note) { path = note; query = ""; index = -1; count = 0 } }
    fun close() { path = null; index = -1; count = 0 }

    fun next(step: Int) {
        if (count == 0) return
        index = (index + step + count) % count
        jumps++
    }

    /** The view's matches for a new query, starting at [first]. */
    fun found(count: Int, first: Int) {
        this.count = count
        index = if (count == 0) -1 else first.coerceIn(0, count - 1)
        if (count > 0) jumps++
    }

    /** The matches changed with the text: stay where the view is. */
    fun recount(count: Int) {
        this.count = count
        index = if (count == 0) -1 else index.coerceIn(0, count - 1)
    }
}

/**
 * Tells [Finder] a view's matches: a new query, or a view just opened, starts at the one [nearest] gives.
 * A change of the text never moves the view: the editor selects the match it goes to, and the next
 * letter typed would replace it.
 */
@Composable
fun FinderMatches(path: String, matches: List<Any>, nearest: () -> Int) {
    var asked by remember(path) { mutableStateOf("") }
    val open = Finder.isOpen(path)
    LaunchedEffect(matches, open, Finder.query) {
        when {
            !open -> asked = ""
            Finder.query != asked -> { asked = Finder.query; Finder.found(matches.size, nearest()) }
            else -> Finder.recount(matches.size)
        }
    }
}

/** The bar over the note: one search field with the count, the arrows and the cross inside it. */
@Composable
fun FindBar() {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    SearchField(
        Finder.query, { Finder.query = it }, "Find in note", Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        focus = focus, onSubmit = { Finder.next(1) }, onClose = Finder::close,
    ) {
        if (Finder.query.isNotEmpty()) Text(
            if (Finder.count == 0) "0" else "${Finder.index + 1}/${Finder.count}", Modifier.padding(horizontal = 8.dp),
            style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1,
        )
        IconButton({ Finder.next(-1) }, enabled = Finder.count > 0) { Sym(R.drawable.sym_expand_less, "Previous match") }
        IconButton({ Finder.next(1) }, enabled = Finder.count > 0) { Sym(R.drawable.sym_expand_more, "Next match") }
    }
}

/** A block's matches in the reading view, and the current one wherever it is. */
class Found(val matches: List<Find.Match>, val current: Find.Match?)

val LocalFound = staticCompositionLocalOf<Found?> { null }

/** [text] with the [found] ranges marked, the [current] one more strongly. */
fun marked(text: AnnotatedString, found: List<IntRange>, current: IntRange?, colors: MdColors): AnnotatedString {
    if (found.isEmpty()) return text
    return AnnotatedString.Builder(text).apply {
        for (m in found) if (m.last < text.length) addStyle(SpanStyle(background = if (m == current) colors.current else colors.found), m.first, m.last + 1)
    }.toAnnotatedString()
}

/**
 * The [index]th text of a block, as [Find.texts] counts them, with its matches marked. It scrolls to
 * the current one, down a long block and along a wide table or code line.
 */
@Composable
fun FoundText(index: Int, text: AnnotatedString, modifier: Modifier = Modifier, style: TextStyle, softWrap: Boolean = true) {
    val found = LocalFound.current
    val matches = found?.matches?.filter { it.text == index }.orEmpty()
    if (matches.isEmpty()) {
        Text(text, modifier, style = style, softWrap = softWrap)
        return
    }
    val current = matches.find { it == found?.current }?.let { it.start until it.end }
    val requester = remember { BringIntoViewRequester() }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    LaunchedEffect(current, Finder.jumps, layout != null) {
        val l = layout ?: return@LaunchedEffect
        if (current != null && current.last < l.layoutInput.text.length) {
            // A little room around it, so it never sits right at the edge.
            requester.bringIntoView(l.getPathForRange(current.first, current.last + 1).getBounds().inflate(l.layoutInput.density.run { 24.dp.toPx() }))
        }
    }
    Text(
        marked(text, matches.map { it.start until it.end }, current, mdColors()), modifier.bringIntoViewRequester(requester),
        style = style, softWrap = softWrap, onTextLayout = { layout = it },
    )
}
