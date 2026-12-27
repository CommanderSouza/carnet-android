package local.carnet.core

/**
 * Obsidian-flavoured Markdown: what the reading view renders and the editor colours. A port of
 * the desktop's markdown.cpp; runs carry style flags instead of Pango markup.
 */
object Md {
    const val BOLD = 1
    const val ITALIC = 2
    const val STRIKE = 4
    const val CODE = 8
    const val HIGHLIGHT = 16
    const val MATH = 32

    enum class Kind { Text, WikiLink, Url, Tag, Image }

    /**
     * A piece of a rendered line: text, a link the reader can tap, or a picture. For a picture,
     * [text] is its alt text, [target] the file as written ("a.png", "img/a%20b.png") and
     * [width]/[height] the size asked for with "|300" or "|300x200" (0: its own).
     */
    data class Run(
        val kind: Kind, val text: String, val target: String = "", val style: Int = 0, val embed: Boolean = false,
        val width: Int = 0, val height: Int = 0,
    )

    enum class BlockKind { Heading, Paragraph, ListItem, Quote, Callout, Code, Rule, Table, Properties, Embed, Math }

    data class Block(
        val kind: BlockKind,
        val level: Int = 0,         // heading level, list nesting
        val line: Int = 0,          // first source line (0-based), to toggle tasks
        val task: Int = -1,         // -1 not a task, 0 open, 1 done
        val marker: String = "",    // "•", "1.", ... for list items; callout type
        val title: String = "",     // callout title, code language
        val code: String = "",      // raw code for Code blocks; raw text for list items
        val runs: List<Run> = emptyList(),
        val rows: List<List<List<Run>>> = emptyList(),
        val properties: List<Pair<String, String>> = emptyList(),
        val endLine: Int = line,    // last source line
    )

    private fun isTagChar(c: Char) = c.isLetterOrDigit() || c == '_' || c == '-' || c == '/' || c.code >= 0x80

    /** Where the body starts after "---\n...\n---\n" frontmatter, or 0. */
    fun frontmatterEnd(text: String): Int {
        if (!text.startsWith("---\n") && !text.startsWith("---\r\n")) return 0
        var at = text.indexOf('\n') + 1
        while (at < text.length) {
            val end = text.indexOf('\n', at)
            val line = (if (end < 0) text.substring(at) else text.substring(at, end)).trim()
            if (line == "---") return if (end < 0) text.length else end + 1
            if (end < 0) break
            at = end + 1
        }
        return 0
    }

    fun parseInline(text: String): List<Run> {
        val runs = ArrayList<Run>()
        val pending = StringBuilder()
        var pendingStyle = 0
        fun flush() {
            if (pending.isNotEmpty()) { runs.add(Run(Kind.Text, pending.toString(), style = pendingStyle)); pending.clear() }
        }
        fun addText(t: String, style: Int) {
            if (style != pendingStyle) { flush(); pendingStyle = style }
            pending.append(t)
        }
        var i = 0
        while (i < text.length) {
            val rest = text.substring(i)
            // open delimiters only when a closing one follows
            fun wrapped(open: String, close: String, emit: (String) -> Unit): Boolean {
                if (!rest.startsWith(open)) return false
                val end = rest.indexOf(close, open.length)
                if (end < 0 || end == open.length) return false
                emit(rest.substring(open.length, end))
                i += end + close.length
                return true
            }
            fun styled(flag: Int): (String) -> Unit = { inner ->
                for (r in parseInline(inner)) {
                    if (r.kind == Kind.Text) addText(r.text, r.style or flag)
                    else { flush(); runs.add(r.copy(style = r.style or flag)) }
                }
            }
            if (wrapped("`", "`") { addText(it, CODE) }) continue
            if (wrapped("$", "$") { addText(it, MATH) }) continue
            if (rest.startsWith("![[") || rest.startsWith("[[")) {
                val embed = rest[0] == '!'
                val open = if (embed) 3 else 2
                val end = rest.indexOf("]]", open)
                if (end >= 0 && '\n' !in rest.substring(open, end)) {
                    val inside = rest.substring(open, end)
                    val bar = inside.indexOf('|')
                    val cut = listOf(bar, inside.indexOf('#')).filter { it >= 0 }.minOrNull() ?: inside.length
                    val target = inside.substring(0, cut)
                    var label = if (bar < 0) inside else inside.substring(bar + 1)
                    if (bar < 0) {
                        val hash = label.indexOf('#')
                        // [[Note#Heading]] shows as "Note › Heading", like Obsidian.
                        if (hash >= 0) label = label.substring(0, hash) + (if (hash > 0) " › " else "") + label.substring(hash + 1)
                    }
                    flush()
                    if (embed && Attach.isImage(target)) {
                        // ![[photo.png]], ![[photo.png|300]] or ![[photo.png|300x200]]: the picture itself.
                        val size = if (bar < 0) null else Attach.parseSize(inside.substring(bar + 1))
                        val alt = if (bar < 0 || size != null) target else inside.substring(bar + 1)
                        runs.add(Run(Kind.Image, alt, target, embed = true, width = size?.width ?: 0, height = size?.height ?: 0))
                    } else {
                        runs.add(Run(Kind.WikiLink, label, target, embed = embed))
                    }
                    i += end + 2
                    continue
                }
            }
            if (rest.startsWith("![")) {
                // ![alt](path), ![alt|300](path) or ![300](path): a Markdown image, like Obsidian's.
                val close = rest.indexOf("](")
                val end = if (close < 0) -1 else rest.indexOf(')', close + 2)
                if (end >= 0 && '\n' !in rest.substring(0, end)) {
                    var alt = rest.substring(2, close)
                    val bar = alt.lastIndexOf('|')
                    val size = Attach.parseSize(if (bar < 0) alt else alt.substring(bar + 1))
                    if (size != null) alt = if (bar < 0) "" else alt.substring(0, bar)
                    flush()
                    runs.add(Run(Kind.Image, alt, rest.substring(close + 2, end).trim(), embed = true,
                        width = size?.width ?: 0, height = size?.height ?: 0))
                    i += end + 1
                    continue
                }
            }
            if (rest.startsWith("[")) {
                val close = rest.indexOf("](")
                val end = if (close < 0) -1 else rest.indexOf(')', close + 2)
                if (end >= 0 && '\n' !in rest.substring(0, close)) {
                    flush()
                    runs.add(Run(Kind.Url, rest.substring(1, close), rest.substring(close + 2, end)))
                    i += end + 1
                    continue
                }
            }
            if (rest.startsWith("http://") || rest.startsWith("https://")) {
                var end = rest.indexOfAny(charArrayOf(' ', '\t', ')', '>'))
                if (end < 0) end = rest.length
                flush()
                runs.add(Run(Kind.Url, rest.substring(0, end), rest.substring(0, end)))
                i += end
                continue
            }
            if (rest[0] == '#' && rest.length > 1 && isTagChar(rest[1]) && !rest[1].isDigit() &&
                (i == 0 || text[i - 1] == ' ' || text[i - 1] == '\t' || text[i - 1] == '(')
            ) {
                var end = 1
                while (end < rest.length && isTagChar(rest[end])) end++
                flush()
                runs.add(Run(Kind.Tag, rest.substring(0, end), rest.substring(1, end)))
                i += end
                continue
            }
            if (wrapped("**", "**", styled(BOLD)) || wrapped("__", "__", styled(BOLD)) || wrapped("~~", "~~", styled(STRIKE)) ||
                wrapped("*", "*", styled(ITALIC)) || wrapped("_", "_", styled(ITALIC))
            ) continue
            if (wrapped("==", "==", styled(HIGHLIGHT))) continue
            // %%comments%% are hidden in reading view, as in Obsidian.
            if (rest.startsWith("%%")) {
                val end = rest.indexOf("%%", 2)
                if (end >= 0) { i += end + 2; continue }
            }
            var next = -1
            for (k in 1 until rest.length) if (rest[k] in "`[!*_~=h#$%") { next = k; break }
            if (next < 0) next = rest.length
            addText(rest.substring(0, next), 0)
            i += next
        }
        flush()
        return runs
    }

    private fun fence(line: String): String? {
        val t = line.trim()
        return if (t.startsWith("```") || t.startsWith("~~~")) t.substring(3).trim() else null
    }

    private fun tableRow(line: String) = line.trim().let { it.length > 1 && it[0] == '|' }

    private fun cells(line: String): List<String> {
        var t = line.trim()
        if (t.startsWith("|")) t = t.substring(1)
        if (t.endsWith("|")) t = t.dropLast(1)
        return t.split('|').map { it.trim() }
    }

    private fun separatorRow(line: String): Boolean {
        val t = line.trim()
        return t.isNotEmpty() && t.all { it in "|:- \t" } && '-' in t
    }

    private fun indentOf(line: String): Int {
        var c = 0
        for (ch in line) { if (ch == ' ') c++ else if (ch == '\t') c += 4 else break }
        return c
    }

    /** "- ", "* ", "+ " → 2; "12. " → 4; else 0. */
    private fun listMarker(t: String): Int {
        if (t.length > 1 && (t[0] == '-' || t[0] == '*' || t[0] == '+') && t[1] == ' ') return 2
        var d = 0
        while (d < t.length && t[d].isDigit()) d++
        return if (d > 0 && d + 1 < t.length && (t[d] == '.' || t[d] == ')') && t[d + 1] == ' ') d + 2 else 0
    }

    /** Frontmatter as key/value pairs; a YAML list becomes "a, b". */
    fun properties(text: String): List<Pair<String, String>> {
        if (frontmatterEnd(text) == 0) return emptyList()
        val lines = text.split('\n')
        val out = ArrayList<Pair<String, String>>()
        var i = 1
        while (i < lines.size && lines[i].trim() != "---") {
            val line = lines[i]
            val colon = line.indexOf(':')
            if (colon >= 0 && indentOf(line) == 0) out.add(line.substring(0, colon).trim() to line.substring(colon + 1).trim())
            else if (out.isNotEmpty() && line.isNotBlank()) {
                val item = line.trim().removePrefix("- ")
                val (k, v) = out.last()
                out[out.size - 1] = k to (if (v.isEmpty()) item else "$v, $item")
            }
            i++
        }
        return out
    }

    fun parse(text: String): List<Block> {
        val blocks = ArrayList<Block>()
        val lines = text.split('\n')
        var index = 0
        if (frontmatterEnd(text) > 0) {
            val props = properties(text)
            index = 1
            while (index < lines.size && lines[index].trim() != "---") index++
            index++
            if (props.isNotEmpty()) blocks.add(Block(BlockKind.Properties, properties = props, endLine = index - 1))
        }
        val paragraph = StringBuilder()
        var paragraphLine = 0
        fun endParagraph(last: Int) {
            if (paragraph.isNotEmpty()) {
                blocks.add(Block(BlockKind.Paragraph, line = paragraphLine, runs = parseInline(paragraph.toString()), endLine = last))
                paragraph.clear()
            }
        }
        while (index < lines.size) {
            val line = lines[index]
            val t = line.trim()
            val n = index
            val language = fence(line)
            if (language != null) {
                endParagraph(n - 1)
                val code = ArrayList<String>()
                index++
                while (index < lines.size && fence(lines[index]) == null) code.add(lines[index++])
                blocks.add(Block(BlockKind.Code, line = n, title = language, code = code.joinToString("\n"), endLine = minOf(index, lines.size - 1)))
                index++
                continue
            }
            if (t == "$$") {
                endParagraph(n - 1)
                val math = ArrayList<String>()
                index++
                while (index < lines.size && lines[index].trim() != "$$") math.add(lines[index++])
                blocks.add(Block(BlockKind.Math, line = n, code = math.joinToString("\n"), endLine = minOf(index, lines.size - 1)))
                index++
                continue
            }
            if (t.isEmpty()) { endParagraph(n - 1); index++; continue }
            if (t.startsWith("#")) {
                var level = 0
                while (level < t.length && t[level] == '#') level++
                if (level <= 6 && (level == t.length || t[level] == ' ')) {
                    endParagraph(n - 1)
                    blocks.add(Block(BlockKind.Heading, level = level, line = n, runs = parseInline(t.substring(level).trim())))
                    index++
                    continue
                }
            }
            if ((t == "---" || t == "***" || t == "___") && paragraph.isEmpty()) {
                blocks.add(Block(BlockKind.Rule, line = n)); index++; continue
            }
            if (t.startsWith("![") && (t.endsWith("]]") || t.endsWith(")"))) {
                // A line of nothing but embeds and pictures stands as its own block.
                val runs = parseInline(t)
                if (runs.all { it.kind == Kind.Image || it.kind == Kind.WikiLink || (it.kind == Kind.Text && it.text.isBlank()) }) {
                    endParagraph(n - 1)
                    blocks.add(Block(BlockKind.Embed, line = n, runs = runs.filter { it.kind != Kind.Text }))
                    index++
                    continue
                }
            }
            if (t.startsWith(">")) {
                endParagraph(n - 1)
                val first = t.substring(1).trim()
                val body = StringBuilder()
                if (first.startsWith("[!")) {
                    // > [!note] Title  → a callout
                    val close = first.indexOf(']')
                    var type = ""
                    var title = ""
                    if (close >= 0) {
                        type = first.substring(2, close)
                        if (type.endsWith("+") || type.endsWith("-")) type = type.dropLast(1)
                        type = type.lowercase()
                        title = first.substring(close + 1).trim()
                        if (title.isEmpty() && type.isNotEmpty()) title = type.replaceFirstChar { it.uppercase() }
                    }
                    index++
                    while (index < lines.size && lines[index].trim().startsWith(">")) {
                        if (body.isNotEmpty()) body.append('\n')
                        body.append(lines[index].trim().substring(1).trim())
                        index++
                    }
                    blocks.add(Block(BlockKind.Callout, line = n, marker = type, title = title, runs = parseInline(body.toString()), endLine = index - 1))
                    continue
                }
                while (index < lines.size && lines[index].trim().startsWith(">")) {
                    if (body.isNotEmpty()) body.append('\n')
                    body.append(lines[index].trim().substring(1).trim())
                    index++
                }
                blocks.add(Block(BlockKind.Quote, line = n, runs = parseInline(body.toString()), endLine = index - 1))
                continue
            }
            if (tableRow(line) && index + 1 < lines.size && separatorRow(lines[index + 1])) {
                endParagraph(n - 1)
                val rows = ArrayList<List<List<Run>>>()
                rows.add(cells(line).map { parseInline(it) })
                index += 2
                while (index < lines.size && tableRow(lines[index])) rows.add(cells(lines[index++]).map { parseInline(it) })
                blocks.add(Block(BlockKind.Table, line = n, rows = rows, endLine = index - 1))
                continue
            }
            val marker = listMarker(t)
            if (marker > 0) {
                endParagraph(n - 1)
                val bullet = if (marker == 2 && !t[0].isDigit()) "•" else t.substring(0, marker - 1)
                var content = t.substring(marker)
                var task = -1
                if (content.length >= 3 && content[0] == '[' && content[2] == ']' && (content.length == 3 || content[3] == ' ')) {
                    task = if (content[1] == ' ') 0 else 1
                    content = content.substring(3).trim()
                }
                index++
                // Lines that follow without a blank line and are not new items continue this item.
                while (index < lines.size && lines[index].isNotBlank()) {
                    val next = lines[index].trim()
                    if (listMarker(next) > 0 || next.startsWith(">") || next.startsWith("```") || next.startsWith("#") ||
                        next.startsWith("|") || next == "---" || next == "***"
                    ) break
                    content += "\n" + next
                    index++
                }
                blocks.add(
                    Block(BlockKind.ListItem, level = indentOf(line) / 2, line = n, task = task, marker = bullet, code = content,
                        runs = parseInline(content), endLine = index - 1),
                )
                continue
            }
            if (paragraph.isEmpty()) paragraphLine = n
            // A single newline is a line break in Obsidian's default ("strict line breaks" off).
            if (paragraph.isNotEmpty()) paragraph.append('\n')
            paragraph.append(t)
            index++
        }
        endParagraph(lines.size - 1)
        return blocks
    }

    /** What the editor colours. Ranges are offsets into the text; nothing changes size. */
    enum class Mark { Muted, Heading, Code, Tag, Link, Marker, Bold, Italic, Strike, Highlight }
    data class Span(val start: Int, val end: Int, val mark: Mark)

    fun highlight(text: String): List<Span> {
        val out = ArrayList<Span>()
        val bodyStart = frontmatterEnd(text)
        var offset = 0
        var code = false
        for (line in text.split('\n')) {
            val t = line.trim()
            val s = offset
            val e = offset + line.length
            when {
                offset < bodyStart -> out.add(Span(s, e, Mark.Muted))
                fence(line) != null -> { code = !code; out.add(Span(s, e, Mark.Muted)) }
                code -> out.add(Span(s, e, Mark.Code))
                t.startsWith("#") && t.trimStart('#').startsWith(" ") && t.length - t.trimStart('#').length <= 6 -> out.add(Span(s, e, Mark.Heading))
                t.startsWith(">") -> out.add(Span(s, e, Mark.Muted))
                else -> inlineMarks(line, s, out)
            }
            offset = e + 1
        }
        return out
    }

    private fun inlineMarks(line: String, base: Int, out: MutableList<Span>) {
        val indent = line.length - line.trimStart().length
        val t = line.substring(indent)
        val marker = listMarker(t)
        if (marker > 0) {
            var m = marker
            if (t.length >= marker + 3 && t[marker] == '[' && t[marker + 2] == ']') m += 3
            out.add(Span(base + indent, base + indent + m, Mark.Marker))
        }
        var k = 0
        while (k < line.length) {
            val rest = line.substring(k)
            var end = -1
            var mark: Mark? = null
            when {
                rest.startsWith("[[") || rest.startsWith("![[") -> {
                    end = rest.indexOf("]]").let { if (it < 0) -1 else it + 2 }; mark = Mark.Link
                }
                rest[0] == '`' -> { end = rest.indexOf('`', 1).let { if (it < 0) -1 else it + 1 }; mark = Mark.Code }
                rest[0] == '#' && rest.length > 1 && isTagChar(rest[1]) && (k == 0 || line[k - 1] == ' ') -> {
                    end = 1; while (end < rest.length && isTagChar(rest[end])) end++; mark = Mark.Tag
                }
                rest.startsWith("http://") || rest.startsWith("https://") -> {
                    end = rest.indexOfAny(charArrayOf(' ', '\t', ')', '>')).let { if (it < 0) rest.length else it }; mark = Mark.Link
                }
                rest.startsWith("**") || rest.startsWith("==") || rest.startsWith("~~") -> {
                    val close = rest.indexOf(rest.substring(0, 2), 2)
                    if (close > 2) {
                        val inner = when (rest[0]) { '*' -> Mark.Bold; '=' -> Mark.Highlight; else -> Mark.Strike }
                        out.add(Span(base + k, base + k + 2, Mark.Marker))
                        out.add(Span(base + k + 2, base + k + close, inner))
                        out.add(Span(base + k + close, base + k + close + 2, Mark.Marker))
                        k += close + 2
                        continue
                    }
                }
                rest[0] == '*' || rest[0] == '_' -> {
                    val close = rest.indexOf(rest[0], 1)
                    if (close > 1 && rest[1] != ' ' && (rest[0] == '*' || k == 0 || !line[k - 1].isLetterOrDigit())) {
                        out.add(Span(base + k, base + k + 1, Mark.Marker))
                        out.add(Span(base + k + 1, base + k + close, Mark.Italic))
                        out.add(Span(base + k + close, base + k + close + 1, Mark.Marker))
                        k += close + 1
                        continue
                    }
                }
            }
            if (end > 0 && mark != null) {
                out.add(Span(base + k, base + k + end, mark))
                k += end
            } else {
                var next = -1
                for (q in 1 until rest.length) if (rest[q] in "[!`#h*=~_") { next = q; break }
                k += if (next < 0) rest.length else next
            }
        }
    }

    /** Words and characters of the body, as Obsidian's status bar counts them. */
    fun counts(text: String): Pair<Int, Int> {
        val body = text.substring(frontmatterEnd(text))
        var words = 0
        var chars = 0
        var inWord = false
        var i = 0
        while (i < body.length) {
            val cp = body.codePointAt(i)
            chars++
            val space = Character.isWhitespace(cp)
            if (!space && !inWord) words++
            inWord = !space
            i += Character.charCount(cp)
        }
        return words to chars
    }

    /** Flips "- [ ]" and "- [x]" on a 0-based line; returns the text unchanged otherwise. */
    fun toggleTask(text: String, line: Int): String {
        var start = 0
        repeat(line) {
            start = text.indexOf('\n', start)
            if (start < 0) return text
            start++
        }
        val end = text.indexOf('\n', start).let { if (it < 0) text.length else it }
        val row = text.substring(start, end)
        val open = row.indexOf("[ ]")
        val b = StringBuilder(text)
        if (open >= 0) { b.setCharAt(start + open + 2 - 1, 'x'); return b.toString() }
        val done = row.indexOfAny(charArrayOf('x', 'X'))
        if (done > 0 && done + 1 < row.length && row[done - 1] == '[' && row[done + 1] == ']') {
            b.setCharAt(start + done, ' ')
        }
        return b.toString()
    }

    /** Text pieces and pictures in order: a picture breaks the text around it. */
    fun pieces(runs: List<Run>): List<List<Run>> {
        if (runs.none { it.kind == Kind.Image }) return listOf(runs)
        val out = ArrayList<List<Run>>()
        var text = ArrayList<Run>()
        fun flush() {
            if (text.any { it.kind != Kind.Text || it.text.isNotBlank() }) out.add(text)
            text = ArrayList()
        }
        for (r in runs) if (r.kind == Kind.Image) { flush(); out.add(listOf(r)) } else text.add(r)
        flush()
        return out
    }

    /** Whether one of the [pieces] is a picture. */
    fun isPicture(piece: List<Run>) = piece.singleOrNull()?.kind == Kind.Image

    /** Plain text of runs, for copying and excerpts. */
    fun plain(runs: List<Run>): String = runs.joinToString("") { it.text }

    /** [text] with its lines [first, first + count) replaced by [replacement] (0-based lines). */
    fun spliceLines(text: String, first: Int, count: Int, replacement: String): String {
        val lines = text.split('\n').toMutableList()
        val from = first.coerceIn(0, lines.size)
        val to = (from + count).coerceIn(from, lines.size)
        lines.subList(from, to).clear()
        lines.addAll(from, replacement.split('\n'))
        return lines.joinToString("\n")
    }

    /**
     * Each block's source lines [first, last): from its first line to the line before the next
     * block, less the blank lines between them.
     */
    fun blockRanges(text: String, blocks: List<Block>): List<Pair<Int, Int>> {
        val lines = text.split('\n')
        return blocks.indices.map { i ->
            val first = blocks[i].line.coerceAtLeast(0)
            var last = if (i + 1 < blocks.size) blocks[i + 1].line else lines.size
            while (last > first + 1 && (last - 1 >= lines.size || lines[last - 1].isBlank())) last--
            first to last.coerceAtMost(lines.size)
        }
    }
}
