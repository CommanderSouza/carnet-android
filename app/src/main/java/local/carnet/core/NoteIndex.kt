package local.carnet.core

import java.io.File

/** A note as a list outside Carnet shows it. */
data class NoteBrief(val path: String, val title: String, val excerpt: String, val modified: Long)

/**
 * The vault's notes for questions from outside the app (Escale's search and widget): texts stay in
 * memory between questions, and only notes that changed are read again.
 */
class NoteIndex(val root: File) {
    private class Text(val modified: Long, val size: Long, val text: String, val folded: String)

    private val vault = Vault(root)
    private var texts: Map<String, Text> = emptyMap()
    private var checked = 0L

    /** Looks at the folder again, unless it did so less than [age] ms ago. */
    @Synchronized
    fun refresh(age: Long = 0) {
        val now = System.nanoTime() / 1_000_000
        if (checked != 0L && now - checked < age) return
        vault.scan()
        texts = vault.notes.mapNotNull { e ->
            val size = vault.absolute(e.path).length()
            val known = texts[e.path]
            when {
                known != null && known.modified == e.modified && known.size == size -> e.path to known
                size >= 4_000_000 -> null
                else -> runCatching { vault.read(e.path) }.getOrNull()?.let { e.path to Text(e.modified, size, it, fold(it)) }
            }
        }.toMap()
        checked = now
    }

    /** The notes changed last, newest first. */
    @Synchronized
    fun recent(limit: Int): List<NoteBrief> =
        texts.entries.sortedByDescending { it.value.modified }.take(limit).map { brief(it.key, it.value, null) }

    /** Notes holding every word of [query] in their name or text: names that start with it first, then newest. */
    @Synchronized
    fun search(query: String, limit: Int): List<NoteBrief> {
        val whole = fold(query.trim())
        val words = whole.split(' ', '\t').filter { it.isNotEmpty() }
        if (words.isEmpty()) return emptyList()
        return texts.entries.mapNotNull { (path, text) ->
            val name = fold(noteName(path))
            if (!words.all { it in name || it in text.folded }) return@mapNotNull null
            val score = when {
                name.startsWith(whole) -> 0
                words.all { it in name } -> 1
                whole in text.folded -> 2
                else -> 3
            }
            Triple(score, path, text)
        }.sortedWith(compareBy<Triple<Int, String, Text>> { it.first }.thenByDescending { it.third.modified })
            .take(limit)
            .map { (_, path, text) -> brief(path, text, words) }
    }

    /** The first line of the note, or the first one with a searched word. */
    private fun brief(path: String, text: Text, words: List<String>?): NoteBrief {
        val lines = Notes.excerpt(text.text, if (words == null) 3 else Int.MAX_VALUE).first
            .map { it.prefix + Md.plain(it.runs).trim() }
            .filter { it.isNotBlank() && it != noteName(path) }
        val line = words?.let { w -> lines.firstOrNull { l -> fold(l).let { f -> w.any { it in f } } } } ?: lines.firstOrNull() ?: ""
        return NoteBrief(path, noteName(path), around(line, words), text.modified)
    }

    /** At most [EXCERPT] characters of [line], with the searched word in sight. */
    private fun around(line: String, words: List<String>?): String {
        if (line.length <= EXCERPT) return line
        val at = words?.mapNotNull { w -> fold(line).indexOf(w).takeIf { it >= 0 } }?.minOrNull() ?: 0
        if (at < EXCERPT / 2) return line.take(EXCERPT).trimEnd() + "…"
        val from = (at - EXCERPT / 4).coerceIn(0, line.length)
        val end = (from + EXCERPT).coerceAtMost(line.length)
        return "…" + line.substring(from, end).trim() + if (end < line.length) "…" else ""
    }

    private companion object {
        const val EXCERPT = 160
    }
}
