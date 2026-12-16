package local.carnet.android

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import local.carnet.core.Table

/**
 * A .tsv or .csv file in reading view: the header row stays at the top while the rows scroll,
 * every other row is shaded, and a long press copies a row in the file's own format. Columns are
 * sized from their contents; a table wider than the screen scrolls sideways.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun TableFileView(text: String, format: Table.Format, footer: @Composable () -> Unit) {
    val table = remember(text, format) { Table.parse(text, format) }
    val colors = mdColors()
    val base = TextStyle(fontFamily = fontOf(Hub.readFont), fontSize = (Hub.readSize * 0.9f).sp, color = colors.text)
    if (table.rows.isEmpty()) {
        Column(Modifier.fillMaxSize().padding(20.dp)) {
            Text("This table is empty.", style = base.copy(color = colors.muted))
            footer()
        }
        return
    }
    // Each column's share follows its longest cell (sampled), within limits.
    val chars = remember(table) {
        IntArray(table.columns) { c -> table.rows.take(2000).maxOf { it[c].length }.coerceIn(3, 30) }
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val gap = 12.dp
        val natural = chars.map { (it * Hub.readSize * 0.55f).dp + gap }
        val total = natural.fold(0.dp) { a, b -> a + b } + 36.dp // row and list padding
        // A narrow table stretches to the screen; a wide one keeps its widths and scrolls sideways.
        val stretch = if (total < maxWidth) maxWidth / total else 1f
        val widths = natural.map { it * stretch }
        val width = if (total < maxWidth) maxWidth else total
        Box(Modifier.fillMaxSize().horizontalScroll(rememberScrollState())) {
            LazyColumn(Modifier.width(width).fillMaxHeight(), contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 96.dp)) {
                stickyHeader {
                    Column(Modifier.background(MaterialTheme.colorScheme.surface)) {
                        TableRow(table.rows[0], widths, gap, base.copy(fontWeight = FontWeight.SemiBold), Modifier.padding(top = 8.dp))
                        HorizontalDivider()
                    }
                }
                itemsIndexed(table.rows.drop(1)) { i, row -> DataRow(row, i, widths, gap, base, format) }
                item { footer() }
            }
        }
    }
}

@Composable
private fun DataRow(row: List<String>, index: Int, widths: List<Dp>, gap: Dp, style: TextStyle, format: Table.Format) {
    var menu by remember { mutableStateOf(false) }
    val clip = LocalClipboardManager.current
    val shade = if (index % 2 == 1) MaterialTheme.colorScheme.surfaceContainerLow else MaterialTheme.colorScheme.surface
    Box {
        TableRow(row, widths, gap, style, Modifier.background(if (menu) MaterialTheme.colorScheme.secondaryContainer else shade)
            .pointerInput(Unit) { detectTapGestures(onLongPress = { menu = true }) })
        DropdownMenu(menu, { menu = false }) {
            DropdownMenuItem({ Text("Copy row") }, { clip.setText(AnnotatedString(Table.joinRow(row, format))); menu = false },
                leadingIcon = { Sym(R.drawable.sym_content_copy) })
        }
    }
}

@Composable
private fun TableRow(cells: List<String>, widths: List<Dp>, gap: Dp, style: TextStyle, modifier: Modifier) {
    Row(modifier.padding(horizontal = 6.dp, vertical = 8.dp)) {
        cells.forEachIndexed { c, cell ->
            // CSV fields may hold line breaks; a row stays one line.
            Text(cell.replace('\n', ' ').replace('\r', ' '), Modifier.width(widths[c]).padding(end = gap),
                style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
