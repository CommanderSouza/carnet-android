package local.carnet.core

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Locale

/** One file or folder. Paths are relative to the vault root, with '/' separators. */
data class Entry(
    val path: String,      // "ToDo Lists/Tasks.md"
    val name: String,      // "Tasks" (notes and files lose their extension)
    val folder: Boolean,
    val depth: Int,
    val kind: String,      // "" for notes and folders; "canvas", "png", ... for other files
    val modified: Long = 0, // ms since epoch
) {
    val note get() = !folder && kind.isEmpty()
}

data class SearchHit(val path: String, val line: Int, val text: String) // line 0: the name matched
data class BrokenLink(val path: String, val line: Int, val target: String, val embed: Boolean)
data class Bookmark(val type: String, val path: String, val title: String, val query: String)
data class LinkTarget(val target: String, val embed: Boolean)

fun fold(text: String): String = text.lowercase(Locale.ROOT)

/** "Tasks" for "ToDo Lists/Tasks.md". */
fun noteName(path: String): String = path.substringAfterLast('/').removeSuffix(".md")

/** "ToDo Lists" for "ToDo Lists/Tasks.md", "" at the top. */
fun parentOf(path: String): String = if ('/' in path) path.substringBeforeLast('/') else ""

/** Every [[target]] in a text: the part before '|' or '#'. */
fun linkTargets(text: String): List<LinkTarget> {
    val out = ArrayList<LinkTarget>()
    var at = 0
    while (true) {
        at = text.indexOf("[[", at)
        if (at < 0) break
        val end = text.indexOf("]]", at + 2)
        if (end < 0) break
        var target = text.substring(at + 2, end)
        val cut = listOf(target.indexOf('|'), target.indexOf('#')).filter { it >= 0 }.minOrNull()
        if (cut != null) target = target.substring(0, cut)
        if ('\n' !in target) out.add(LinkTarget(target, at > 0 && text[at - 1] == '!'))
        at = end + 2
    }
    return out
}

/** Case-insensitive, with digits compared as numbers, as a file manager sorts names. */
val nameOrder = Comparator<String> { a, b ->
    val x = fold(a)
    val y = fold(b)
    var i = 0
    var j = 0
    while (i < x.length && j < y.length) {
        if (x[i].isDigit() && y[j].isDigit()) {
            var ie = i; while (ie < x.length && x[ie].isDigit()) ie++
            var je = j; while (je < y.length && y[je].isDigit()) je++
            val nx = x.substring(i, ie).trimStart('0')
            val ny = y.substring(j, je).trimStart('0')
            if (nx.length != ny.length) return@Comparator nx.length - ny.length
            val c = nx.compareTo(ny)
            if (c != 0) return@Comparator c
            i = ie; j = je
        } else {
            if (x[i] != y[j]) return@Comparator x[i].compareTo(y[j])
            i++; j++
        }
    }
    (x.length - i) - (y.length - j)
}

/**
 * A vault is a folder of Markdown notes, laid out exactly as Obsidian keeps it, so the same
 * folder works in both. A port of the desktop's vault.cpp.
 */
class Vault(val root: File) {
    val name: String get() = root.name.ifEmpty { root.parentFile?.name ?: "" }

    var entries: List<Entry> = emptyList()
        private set

    /** Rescans the folder. Hidden entries (.obsidian, .trash, ...) are skipped. Folders come first. */
    fun scan() {
        val out = ArrayList<Entry>()
        fun walk(folder: File, depth: Int) {
            val children = folder.listFiles()?.filter { !it.name.startsWith(".") && it.name.isNotEmpty() } ?: return
            val (folders, files) = children.partition { it.isDirectory }
            for (f in folders.sortedWith(compareBy(nameOrder) { it.name })) {
                out.add(Entry(rel(f), f.name, true, depth, ""))
                walk(f, depth + 1)
            }
            for (f in files.sortedWith(compareBy(nameOrder) { it.name })) {
                val ext = f.extension
                val kind = if (f.name.endsWith(".md")) "" else ext
                out.add(Entry(rel(f), f.nameWithoutExtension, false, depth, kind, f.lastModified()))
            }
        }
        walk(root, 0)
        entries = out
    }

    val notes: List<Entry> get() = entries.filter { it.note }

    /** A cheap fingerprint of names, sizes and times, to notice changes made by other apps. */
    fun fingerprint(): Long {
        var hash = -0x340d631b7bdddcdbL
        fun mix(v: Long) { hash = (hash xor v) * 0x100000001b3L }
        fun walk(folder: File) {
            for (f in folder.listFiles() ?: return) {
                if (f.name.startsWith(".")) continue
                mix(f.path.hashCode().toLong())
                if (f.isDirectory) walk(f) else { mix(f.length()); mix(f.lastModified()) }
            }
        }
        walk(root)
        return hash
    }

    private fun rel(f: File): String = f.relativeTo(root).invariantSeparatorsPath

    fun absolute(path: String) = File(root, path)
    fun exists(path: String) = absolute(path).exists()
    fun read(path: String): String = absolute(path).readText()
    fun modified(path: String): Long = absolute(path).lastModified()

    /** Writes through a hidden temporary file renamed over the note, so a sync never sees half a note. */
    fun write(path: String, text: String) {
        val file = absolute(path)
        file.parentFile?.mkdirs()
        val temp = File(file.parentFile, ".${file.name}.carnet-tmp")
        temp.writeText(text)
        try {
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (e: IOException) {
            temp.delete()
            throw e
        }
    }

    /** Creates "Untitled.md", "Untitled 1.md", ... in [folder] and returns its path. */
    fun createNote(folder: String, base: String = "Untitled", text: String = ""): String {
        val prefix = if (folder.isEmpty()) "" else "$folder/"
        var i = 0
        while (true) {
            val path = prefix + base + (if (i > 0) " $i" else "") + ".md"
            if (!exists(path)) { write(path, text); return path }
            i++
        }
    }

    fun createFolder(parent: String, base: String = "Untitled"): String {
        val prefix = if (parent.isEmpty()) "" else "$parent/"
        var i = 0
        while (true) {
            val path = prefix + base + (if (i > 0) " $i" else "")
            if (!exists(path)) { absolute(path).mkdirs(); return path }
            i++
        }
    }

    /** Renames a note or folder in place; returns the new path. */
    fun rename(path: String, newName: String): String {
        if (newName.isEmpty() || '/' in newName || newName.startsWith(".")) throw IOException("That name cannot be used.")
        val from = absolute(path)
        val note = !from.isDirectory && from.name.endsWith(".md")
        val to = File(from.parentFile, newName + if (note) ".md" else "")
        if (to == from) return path
        if (to.exists() && !to.path.equals(from.path, ignoreCase = true)) throw IOException("Something with that name already exists here.")
        if (!from.renameTo(to)) throw IOException("Could not rename.")
        return rel(to)
    }

    /** Moves a note, file or folder into [folder] ("" for the top level), keeping its name. */
    fun move(path: String, folder: String): String {
        val from = absolute(path)
        val into = if (folder.isEmpty()) root else absolute(folder)
        if (!into.isDirectory) throw IOException("That folder no longer exists.")
        if (from.isDirectory && (folder == path || folder.startsWith("$path/"))) throw IOException("A folder cannot go inside itself.")
        val to = File(into, from.name)
        if (to == from) return path
        if (to.exists()) throw IOException("Something with that name is already in that folder.")
        if (!from.renameTo(to)) throw IOException("Could not move.")
        return rel(to)
    }

    /** Moves to the vault's .trash folder, like Obsidian's "Move to Obsidian trash". */
    fun trash(path: String) {
        val from = absolute(path)
        val bin = File(root, ".trash").apply { mkdirs() }
        var to = File(bin, from.name)
        var i = 1
        while (to.exists()) {
            to = File(bin, if (from.isDirectory || from.extension.isEmpty()) "${from.name} $i" else "${from.nameWithoutExtension} $i.${from.extension}")
            i++
        }
        if (!from.renameTo(to)) throw IOException("Could not move to the trash.")
    }

    /** Resolves a [[wikilink]] target the way Obsidian does: exact path first, then by note name. */
    fun resolve(target: String): String? {
        val wanted = target.trimEnd(' ')
        if (wanted.isEmpty()) return null
        val withMd = if (wanted.endsWith(".md")) wanted else "$wanted.md"
        for (c in listOf(wanted, withMd)) entries.firstOrNull { !it.folder && it.path == c }?.let { return it.path }
        val n = fold(noteName(withMd))
        return entries.filter { it.note && fold(it.name) == n }.minByOrNull { it.depth }?.path
    }

    /** Embeds also find attachments by file name. */
    fun resolveFile(target: String): String? =
        resolve(target) ?: entries.firstOrNull { !it.folder && (it.path == target || it.path.substringAfterLast('/') == target) }?.path

    private fun textOf(path: String, cache: Map<String, String>?): String? =
        cache?.get(path) ?: runCatching { read(path) }.getOrNull()

    /** Notes that link to [path]. [cache] gives texts already in memory. */
    fun backlinks(path: String, cache: Map<String, String>? = null): List<String> =
        notes.filter { it.path != path }.filter { e ->
            val text = textOf(e.path, cache) ?: return@filter false
            linkTargets(text).any { resolve(it.target) == path }
        }.map { it.path }

    /** Notes that mention [path]'s name without linking to it. */
    fun unlinkedMentions(path: String, cache: Map<String, String>? = null): List<SearchHit> {
        val needle = fold(noteName(path))
        if (needle.isBlank()) return emptyList()
        val out = ArrayList<SearchHit>()
        for (e in notes) {
            if (e.path == path) continue
            val text = textOf(e.path, cache) ?: continue
            if (linkTargets(text).any { resolve(it.target) == path }) continue
            text.lineSequence().forEachIndexed { n, line ->
                if (fold(line).contains(needle)) out.add(SearchHit(e.path, n + 1, line.trim()))
            }
        }
        return out
    }

    fun brokenLinks(): List<BrokenLink> {
        val out = ArrayList<BrokenLink>()
        for (e in notes) {
            val text = runCatching { read(e.path) }.getOrNull() ?: continue
            text.lineSequence().forEachIndexed { n, line ->
                for (link in linkTargets(line)) {
                    if (link.target.isEmpty()) continue
                    val found = if (link.embed) resolveFile(link.target) != null else resolve(link.target) != null
                    if (!found) out.add(BrokenLink(e.path, n + 1, link.target, link.embed))
                }
            }
        }
        return out
    }

    /** Case-insensitive search over note names and contents; "#tag" matches tags too. */
    fun search(query: String, limit: Int = 200, cache: Map<String, String>? = null): List<SearchHit> {
        val needle = fold(query)
        val out = ArrayList<SearchHit>()
        if (needle.isEmpty()) return out
        for (e in notes) {
            if (fold(e.name).contains(needle)) out.add(SearchHit(e.path, 0, ""))
            val text = textOf(e.path, cache) ?: continue
            for ((n, line) in text.lineSequence().withIndex()) {
                if (fold(line).contains(needle)) {
                    out.add(SearchHit(e.path, n + 1, line.trim()))
                    if (out.size >= limit) return out
                }
            }
        }
        return out
    }

    /** Paths ranked for the quick switcher: name starts, name contains, then path contains. */
    fun match(query: String, limit: Int = 50): List<String> {
        val needle = fold(query)
        return entries.filter { !it.folder }.mapNotNull { e ->
            val name = fold(e.name)
            val score = when {
                needle.isEmpty() -> 3
                name.startsWith(needle) -> 0
                name.contains(needle) -> 1
                fold(e.path).contains(needle) -> 2
                else -> -1
            }
            if (score >= 0) score to e.path else null
        }.sortedBy { it.first }.take(limit).map { it.second }
    }

    // Obsidian's bookmarks file, kept in Obsidian's format.
    private val bookmarksPath = ".obsidian/bookmarks.json"

    private fun readBookmarks(): MutableMap<String, Any?>? =
        runCatching {
            @Suppress("UNCHECKED_CAST")
            Json.parse(read(bookmarksPath)) as? MutableMap<String, Any?>
        }.getOrNull()

    fun bookmarks(): List<Bookmark> {
        val out = ArrayList<Bookmark>()
        fun collect(items: Any?) {
            for (item in items as? List<*> ?: return) {
                val m = item as? Map<*, *> ?: continue
                val type = m["type"] as? String ?: ""
                if (type == "group") { collect(m["items"]); continue }
                out.add(Bookmark(type, m["path"] as? String ?: "", m["title"] as? String ?: "", m["query"] as? String ?: ""))
            }
        }
        collect(readBookmarks()?.get("items"))
        return out
    }

    fun bookmarked(path: String) = bookmarks().any { it.type == "file" && it.path == path }

    /** Edits the existing JSON tree, so groups and fields Carnet does not know stay as they are. */
    fun setBookmarked(path: String, on: Boolean) {
        val root = readBookmarks() ?: LinkedHashMap()
        @Suppress("UNCHECKED_CAST")
        val items = (root["items"] as? MutableList<Any?>) ?: ArrayList<Any?>().also { root["items"] = it }
        var found = false
        val it = items.listIterator()
        while (it.hasNext()) {
            val m = it.next() as? Map<*, *> ?: continue
            if (m["type"] == "file" && m["path"] == path) {
                found = true
                if (!on) it.remove()
            }
        }
        if (on && !found) items.add(linkedMapOf("type" to "file", "ctime" to System.currentTimeMillis(), "path" to path))
        write(bookmarksPath, Json.write(root))
    }

    /** Keeps bookmarks pointing at a note or folder that moved. */
    fun renameBookmarks(from: String, to: String) {
        val root = readBookmarks() ?: return
        var changed = false
        fun walk(items: Any?) {
            for (item in items as? List<*> ?: return) {
                @Suppress("UNCHECKED_CAST")
                val m = item as? MutableMap<String, Any?> ?: continue
                if (m["type"] == "group") { walk(m["items"]); continue }
                val p = m["path"] as? String ?: continue
                if (p == from) { m["path"] = to; changed = true } else if (p.startsWith("$from/")) { m["path"] = to + p.substring(from.length); changed = true }
            }
        }
        walk(root["items"])
        if (changed) write(bookmarksPath, Json.write(root))
    }

    /** The desktop's `carnet capture`: appends "- [YYYY-MM-DD HH:MM] TEXT" to a note. */
    fun capture(text: String, note: String = "Quick Notes", now: java.time.LocalDateTime = java.time.LocalDateTime.now()): String {
        val path = if (note.endsWith(".md")) note else "$note.md"
        val stamp = now.format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
        val old = if (exists(path)) read(path) else ""
        val sep = if (old.isEmpty() || old.endsWith("\n")) "" else "\n"
        write(path, old + sep + "- [$stamp] ${text.trim().replace("\n", " ")}\n")
        return path
    }
}
