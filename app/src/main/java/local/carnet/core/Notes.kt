package local.carnet.core

/** What the panels and Cards View read from a note: tags, outline, links and card excerpts. */
object Notes {
    private fun isTagChar(c: Char) = c.isLetterOrDigit() || c == '_' || c == '-' || c == '/' || c.code >= 0x80

    /** The note's tags, from the frontmatter ("tags: [a, b]", "tags: a", a "- a" list) and #tags in the body. */
    fun tags(text: String): Set<String> {
        val body = Md.frontmatterEnd(text)
        val seen = LinkedHashSet<String>()
        if (body > 0) {
            val front = text.substring(0, body)
            val key = front.indexOf("\ntags:")
            if (key >= 0) {
                var at = key + 6
                val lineEnd = front.indexOf('\n', at).let { if (it < 0) front.length else it }
                val values = StringBuilder(front.substring(at, lineEnd))
                at = lineEnd + 1
                while (at < front.length) {
                    val end = front.indexOf('\n', at).let { if (it < 0) front.length else it }
                    val line = front.substring(at, end)
                    val first = line.indexOfFirst { it != ' ' }
                    // The list ends at the next key or at the closing "---".
                    if (first < 0 || line[first] != '-' || line.startsWith("---")) break
                    values.append(',').append(line.substring(first + 1))
                    at = end + 1
                }
                for (v in values.split(',', '[', ']')) {
                    val t = v.trim().trim('"', '\'').trimStart('#').trim()
                    if (t.isNotEmpty()) seen.add(t)
                }
            }
        }
        var code = false
        for (line in text.substring(body).split('\n')) {
            if (line.startsWith("```")) { code = !code; continue }
            if (code) continue
            var i = 0
            while (i < line.length) {
                if (line[i] == '#' && (i == 0 || line[i - 1] == ' ') && i + 1 < line.length &&
                    (line[i + 1].isLetter() || line[i + 1].code >= 0x80)
                ) {
                    var j = i + 1
                    while (j < line.length && isTagChar(line[j])) j++
                    seen.add(line.substring(i + 1, j))
                    i = j
                } else i++
            }
        }
        return seen
    }

    data class Heading(val level: Int, val text: String, val line: Int)

    fun outline(text: String): List<Heading> =
        Md.parse(text).filter { it.kind == Md.BlockKind.Heading }.map { Heading(it.level, Md.plain(it.runs), it.line) }

    /** Outgoing links: resolved paths, and targets that do not exist yet. */
    fun outgoing(vault: Vault, text: String): List<Pair<String, String?>> =
        linkTargets(text).filter { it.target.isNotEmpty() }.distinctBy { it.target }.map { it.target to vault.resolve(it.target) }

    /** One excerpt line for a card. */
    data class Line(val runs: List<Md.Run>, val heading: Boolean = false, val done: Boolean = false, val mono: Boolean = false, val prefix: String = "")

    private fun boxDrawn(line: String) = line.any { it in '─'..'╿' }

    /** The first [limit] lines worth showing on a card; [more] says whether the note goes on. */
    fun excerpt(text: String, limit: Int = 10): Pair<List<Line>, Boolean> {
        val out = ArrayList<Line>()
        val body = text.substring(Md.frontmatterEnd(text))
        var code = false
        for (rawLine in body.split('\n')) {
            val raw = rawLine.trimEnd(' ', '\t', '\r')
            val line = raw.trim()
            if (line.startsWith("```")) { code = !code; continue }
            if (line.isEmpty() || line == "---") continue
            if (out.size == limit) return out to true
            if (code || boxDrawn(line)) {
                // Preformatted: keep the spacing; drop a lone backtick that wraps a drawing.
                var shown = raw
                if (!code && raw.count { it == '`' } == 1) {
                    val tick = raw.indexOf('`')
                    if (raw.indexOfFirst { it != ' ' && it != '\t' } == tick || tick + 1 == raw.length) shown = raw.removeRange(tick, tick + 1)
                }
                out.add(Line(listOf(Md.Run(Md.Kind.Text, shown)), mono = true))
                continue
            }
            var content = line
            var heading = false
            var done = false
            var prefix = ""
            val hashes = content.indexOfFirst { it != '#' }.let { if (it < 0) content.length else it }
            if (content.startsWith("#") && hashes <= 6 && (hashes == content.length || content[hashes] == ' ')) {
                content = content.substring(hashes).trim()
                heading = true
            } else if (content.startsWith(">") && content.substring(1).trim().startsWith("[!")) {
                var rest = content.substring(1).trim()
                val close = rest.indexOf(']')
                val type = rest.substring(2, if (close < 0) rest.length else close)
                rest = if (close < 0) "" else rest.substring(close + 1)
                rest = rest.removePrefix("-").removePrefix("+").trim()
                if (rest.isEmpty() && type.isNotEmpty()) rest = type.replaceFirstChar { it.uppercase() }
                content = rest
                heading = true
            } else if (content.length >= 5 && (content[0] == '-' || content[0] == '*') && content[1] == ' ' && content[2] == '[' && content[4] == ']') {
                done = content[3] != ' '
                prefix = if (done) "☑ " else "☐ "
                content = content.substring(5).trim()
            } else if (content.length > 1 && content[0] in "-*+" && content[1] == ' ') {
                prefix = "• "
                content = content.substring(2)
            } else if (content.startsWith(">")) {
                content = content.substring(1).trim()
            }
            if (heading && content.isEmpty()) continue
            out.add(Line(Md.parseInline(content), heading, done, prefix = prefix))
        }
        return out to false
    }

    /** Cards View order: notes not yet placed by hand first, newest first, then the dragged order. */
    fun <T> sortCards(items: List<T>, order: List<String>, path: (T) -> String, modified: (T) -> Long): List<T> {
        val rank = HashMap<String, Int>()
        order.forEachIndexed { i, p -> rank.putIfAbsent(p, i) }
        return items.sortedWith { a, b ->
            val ra = rank[path(a)]
            val rb = rank[path(b)]
            when {
                (ra == null) != (rb == null) -> if (ra == null) -1 else 1
                ra == null -> modified(b).compareTo(modified(a))
                else -> ra.compareTo(rb!!)
            }
        }
    }
}
