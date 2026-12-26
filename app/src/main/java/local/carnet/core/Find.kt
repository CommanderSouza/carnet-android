package local.carnet.core

/** Find in one note: in its Markdown, as the editor shows it, or in the text of its rendered blocks. */
object Find {
    /** A match in the reading view: characters [start, end) of a block's [text]th text (see [texts]). */
    data class Match(val block: Int, val text: Int, val start: Int, val end: Int)

    /** Every place [phrase] stands in [text] in any case, in order and without overlaps. */
    fun inText(text: String, phrase: String): List<IntRange> {
        if (phrase.isEmpty()) return emptyList()
        val out = ArrayList<IntRange>()
        var at = text.indexOf(phrase, ignoreCase = true)
        while (at >= 0) {
            out.add(at until at + phrase.length)
            at = text.indexOf(phrase, at + phrase.length, ignoreCase = true)
        }
        return out
    }

    fun inBlocks(blocks: List<Md.Block>, phrase: String): List<Match> = blocks.flatMapIndexed { b, block ->
        texts(block).flatMapIndexed { t, text -> inText(text, phrase).map { Match(b, t, it.first, it.last + 1) } }
    }

    /** The text a run shows; a picture among words shows its name. */
    fun shown(run: Md.Run): String =
        if (run.kind == Md.Kind.Image) run.text.ifEmpty { Attach.decode(run.target).substringAfterLast('/') } else run.text

    fun shown(runs: List<Md.Run>): String = runs.joinToString("") { shown(it) }

    /**
     * A block's texts as the reading view shows them, in its order, so links and bold words read as one
     * text with those around them. Embedded notes are not this note's text, and pictures show none.
     */
    fun texts(b: Md.Block): List<String> = when (b.kind) {
        Md.BlockKind.Properties -> b.properties.flatMap { (name, value) -> listOf(name, shown(Md.parseInline(value))) }
        Md.BlockKind.Heading, Md.BlockKind.Quote -> listOf(shown(b.runs))
        Md.BlockKind.Paragraph, Md.BlockKind.ListItem -> Md.pieces(b.runs).filterNot { Md.isPicture(it) }.map { shown(it) }
        Md.BlockKind.Callout -> listOf(b.title, shown(b.runs))
        Md.BlockKind.Code, Md.BlockKind.Math -> listOf(b.title, b.code)
        Md.BlockKind.Table -> {
            val columns = b.rows.maxOf { it.size }
            b.rows.flatMap { row -> List(columns) { shown(row.getOrElse(it) { emptyList() }) } }
        }
        Md.BlockKind.Rule, Md.BlockKind.Embed -> emptyList()
    }
}
