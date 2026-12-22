package local.carnet.android

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import android.os.Environment
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import local.carnet.core.Attach
import local.carnet.core.Json
import local.carnet.core.Md
import local.carnet.core.Table
import local.carnet.core.Vault
import local.carnet.core.noteName
import local.carnet.core.parentOf
import local.escale.integration.EscaleProvider
import java.io.File

/** Where a tab is: a note, the graph or Cards View. */
sealed interface Place {
    data class Note(val path: String) : Place
    data object Graph : Place
    data object Cards : Place

    fun key() = when (this) { is Note -> "n:$path"; Graph -> "graph"; Cards -> "cards" }

    companion object {
        fun of(key: String): Place? = when {
            key.startsWith("n:") -> Note(key.substring(2))
            key == "graph" -> Graph
            key == "cards" -> Cards
            else -> null
        }
    }
}

/** A tab with its own back and forward history; an empty history is a new, empty tab. */
class TabState(history: List<Place> = emptyList(), index: Int = history.size - 1) {
    val history = mutableStateListOf<Place>().apply { addAll(history) }
    var index by mutableIntStateOf(index)
    val place: Place? get() = history.getOrNull(index)
    val canBack get() = index > 0
    val canForward get() = index < history.size - 1

    fun go(p: Place) {
        while (history.size > index + 1) history.removeAt(history.size - 1)
        history.add(p)
        index = history.size - 1
    }
}

/** An open note: the text being edited and what is on disk. */
class Doc(var path: String, text: String) {
    var value by mutableStateOf(TextFieldValue(text, TextRange(0)))
    var saved = text
    var saveJob: Job? = null
    val dirty get() = value.text != saved
}

/** The app's state: the vault, its notes, the tabs and the settings. Carnet's own state lives in the app's preferences, never in the vault. */
object Hub {
    private lateinit var app: Context
    private lateinit var prefs: SharedPreferences
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    var vault by mutableStateOf<Vault?>(null)
        private set
    /** Bumped on every rescan, so views that read the vault recompose. */
    var revision by mutableIntStateOf(0)
        private set
    /** Every note's text, for search, backlinks, tags, cards and the graph. */
    var texts by mutableStateOf<Map<String, String>>(emptyMap())
        private set
    var bookmarks by mutableStateOf<List<String>>(emptyList())
        private set
    var error by mutableStateOf<String?>(null)
    var message by mutableStateOf<String?>(null)

    val tabs = mutableStateListOf<TabState>()
    var current by mutableIntStateOf(0)
    val tab: TabState? get() = tabs.getOrNull(current)
    /** Open notes; each Doc's text is observable, the map itself need not be. */
    val docs = HashMap<String, Doc>()

    // Settings (the desktop's Settings page)
    var reading by mutableStateOf(false)
    var editFont by mutableStateOf("Sans")
    var editSize by mutableStateOf(16f)
    var readFont by mutableStateOf("Sans")
    var readSize by mutableStateOf(16f)
    var readable by mutableStateOf(true)

    private var fingerprint = 0L
    private var watcher: Job? = null

    val defaultVault: File get() = File(Environment.getExternalStorageDirectory(), "Cloud/Notes")

    fun init(context: Context) {
        if (::prefs.isInitialized) return
        app = context.applicationContext
        prefs = context.getSharedPreferences("carnet", Context.MODE_PRIVATE)
        reading = prefs.getBoolean("noteReading", false)
        editFont = prefs.getString("editFont", "Sans")!!
        editSize = prefs.getFloat("editSize", 16f)
        readFont = prefs.getString("readFont", "Sans")!!
        readSize = prefs.getFloat("readSize", 16f)
        readable = prefs.getBoolean("readable", true)
    }

    fun saveSettings() {
        prefs.edit().putBoolean("noteReading", reading).putString("editFont", editFont).putFloat("editSize", editSize)
            .putString("readFont", readFont).putFloat("readSize", readSize).putBoolean("readable", readable).apply()
    }

    // ---- Vaults ----

    val vaultPaths: List<String> get() = jsonList(prefs.getString("vaults", null))
    val lastVault: String? get() = prefs.getString("vault", null)

    private fun jsonList(s: String?): List<String> =
        runCatching { (Json.parse(s ?: "[]") as List<*>).map { it.toString() } }.getOrDefault(emptyList())

    fun openVault(root: File) {
        flushAll()
        val v = Vault(root)
        vault = v
        Side.reset()
        docs.clear()
        val list = (listOf(root.path) + vaultPaths.filter { it != root.path })
        prefs.edit().putString("vault", root.path).putString("vaults", Json.write(list, false)).apply()
        tabs.clear()
        val saved = vstr("tabs")?.let { runCatching { Json.parse(it) as Map<*, *> }.getOrNull() }
        (saved?.get("tabs") as? List<*>)?.forEach { t ->
            val m = t as? Map<*, *> ?: return@forEach
            val h = (m["history"] as? List<*>)?.mapNotNull { Place.of(it.toString()) } ?: emptyList()
            val i = (m["index"] as? Number)?.toInt() ?: (h.size - 1)
            tabs.add(TabState(h, i.coerceIn(-1, h.size - 1)))
        }
        if (tabs.isEmpty()) tabs.add(TabState())
        current = ((saved?.get("current") as? Number)?.toInt() ?: 0).coerceIn(0, tabs.size - 1)
        fingerprint = 0
        rescan()
    }

    fun forgetVault(path: String) {
        prefs.edit().putString("vaults", Json.write(vaultPaths.filter { it != path }, false)).apply()
    }

    /** Starts the two-second check for changes made by other apps (Navette, Obsidian). */
    fun start() {
        if (vault == null) {
            val last = lastVault?.let(::File)
            when {
                last != null && last.isDirectory -> openVault(last)
                last == null && defaultVault.isDirectory -> openVault(defaultVault)
            }
        }
        if (watcher?.isActive == true) return
        watcher = scope.launch {
            while (isActive) {
                delay(2000)
                val v = vault ?: continue
                val print = withContext(Dispatchers.IO) { v.fingerprint() }
                if (print != fingerprint) rescan()
            }
        }
    }

    fun stop() {
        watcher?.cancel()
        flushAll()
        saveTabs()
    }

    /** Rescans the vault, rereads every note and reloads open notes that changed on disk. */
    fun rescan() {
        val v = vault ?: return
        scope.launch {
            val (print, read, marks) = withContext(Dispatchers.IO) {
                val p = v.fingerprint()
                v.scan()
                val t = HashMap<String, String>()
                for (e in v.notes) if (v.absolute(e.path).length() < 4_000_000) runCatching { t[e.path] = v.read(e.path) }
                Triple(p, t, v.bookmarks().filter { it.type == "file" }.map { it.path })
            }
            if (vault !== v) return@launch
            fingerprint = print
            texts = read
            bookmarks = marks
            EscaleProvider.changed(app)
            for (doc in docs.values.toList()) {
                val disk = read[doc.path] ?: continue
                if (disk != doc.saved && !doc.dirty) {
                    // Changed elsewhere and not being edited here: take the new text.
                    val sel = doc.value.selection
                    doc.saved = disk
                    doc.value = TextFieldValue(disk, TextRange(sel.start.coerceAtMost(disk.length), sel.end.coerceAtMost(disk.length)))
                }
            }
            revision++
        }
    }

    // ---- Notes ----

    fun text(path: String): String? = docs[path]?.value?.text ?: texts[path]

    /** All texts with open notes' unsaved typing, for panels that must match what is shown. */
    fun corpus(): Map<String, String> {
        if (docs.isEmpty()) return texts
        val m = HashMap(texts)
        for (d in docs.values) m[d.path] = d.value.text
        return m
    }

    fun doc(path: String): Doc? {
        docs[path]?.let { return it }
        val v = vault ?: return null
        val text = texts[path] ?: runCatching { v.read(path) }.getOrNull() ?: return null
        return Doc(path, text).also { docs[path] = it }
    }

    fun edit(doc: Doc, value: TextFieldValue) {
        val changed = value.text != doc.value.text
        doc.value = value
        if (!changed) return
        doc.saveJob?.cancel()
        doc.saveJob = scope.launch {
            delay(800) // save shortly after typing stops
            save(doc)
        }
    }

    /** Writes a note. If the file changed on disk since it was read, the other version is kept beside it. */
    fun save(doc: Doc) {
        val v = vault ?: return
        if (!doc.dirty) return
        val text = doc.value.text
        try {
            val disk = runCatching { v.read(doc.path) }.getOrNull()
            if (disk != null && disk != doc.saved && disk != text) {
                val copy = v.createNote(parentOf(doc.path), noteName(doc.path) + " (other copy)", disk)
                message = "${noteName(doc.path)} changed elsewhere too: that version is in ${noteName(copy)}"
            }
            v.write(doc.path, text)
            doc.saved = text
            texts = texts + (doc.path to text)
            EscaleProvider.changed(app)
            // Our own write is not a change from elsewhere.
            scope.launch { fingerprint = withContext(Dispatchers.IO) { v.fingerprint() } }
        } catch (e: Exception) {
            error = "Could not save ${noteName(doc.path)}: ${e.message}"
        }
    }

    fun flushAll() {
        for (d in docs.values) { d.saveJob?.cancel(); save(d) }
    }

    fun setText(path: String, text: String) {
        val d = doc(path) ?: return
        edit(d, d.value.copy(text = text, selection = TextRange(d.value.selection.start.coerceAtMost(text.length))))
    }

    fun toggleTask(path: String, line: Int) {
        val t = text(path) ?: return
        setText(path, Md.toggleTask(t, line))
    }

    // ---- Tabs ----

    /** Opens a place: a tab already showing it is selected, otherwise the current tab goes there. */
    fun open(p: Place, newTab: Boolean = false) {
        val shown = tabs.indexOfFirst { it.place == p }
        if (shown >= 0) { current = shown; return }
        if (newTab || tabs.isEmpty()) {
            tabs.add(TabState(listOf(p)))
            current = tabs.size - 1
        } else {
            tab!!.go(p)
        }
        saveTabs()
    }

    fun openNote(path: String, newTab: Boolean = false) = open(Place.Note(path), newTab)

    /** A note Escale asked for, opened once the vault has been read; anything not in the vault is ignored. */
    var asked by mutableStateOf<String?>(null)

    fun openAsked() {
        val path = asked ?: return
        if (vault == null || revision == 0) return
        asked = null
        if (path in texts) openNote(path)
    }

    /** Graph and Cards View open in a tab of their own. */
    fun openView(p: Place) {
        val t = tab
        open(p, newTab = t != null && t.place != null)
    }

    fun back() { tab?.let { if (it.canBack) { it.index--; saveTabs() } } }
    fun forward() { tab?.let { if (it.canForward) { it.index++; saveTabs() } } }

    fun newTab() { tabs.add(TabState()); current = tabs.size - 1; saveTabs() }

    fun closeTab(i: Int) {
        if (i !in tabs.indices) return
        tabs.removeAt(i)
        if (tabs.isEmpty()) tabs.add(TabState())
        if (current > i || current >= tabs.size) current = (current - 1).coerceAtLeast(0)
        dropUnusedDocs()
        saveTabs()
    }

    fun closeAll() { tabs.clear(); tabs.add(TabState()); current = 0; dropUnusedDocs(); saveTabs() }

    private fun dropUnusedDocs() {
        val used = tabs.flatMap { it.history }.filterIsInstance<Place.Note>().map { it.path }.toSet()
        for (path in docs.keys.toList()) if (path !in used) docs.remove(path)?.let { it.saveJob?.cancel(); save(it) }
    }

    fun saveTabs() {
        if (vault == null) return
        val list = tabs.map { linkedMapOf("history" to it.history.map { p -> p.key() }, "index" to it.index) }
        vput("tabs", Json.write(linkedMapOf("tabs" to list, "current" to current), false))
    }

    /** Points tabs and open notes at a note or folder that moved. */
    private fun moved(from: String, to: String) {
        fun map(p: String) = when {
            p == from -> to
            p.startsWith("$from/") -> to + p.substring(from.length)
            else -> null
        }
        for (t in tabs) for (i in t.history.indices) {
            val p = t.history[i] as? Place.Note ?: continue
            map(p.path)?.let { t.history[i] = Place.Note(it) }
        }
        for (old in docs.keys.toList()) map(old)?.let { new -> docs.remove(old)?.let { it.path = new; docs[new] = it } }
        vault?.renameBookmarks(from, to)
        saveTabs()
    }

    private fun gone(path: String) {
        for (t in tabs) {
            t.history.removeAll { it is Place.Note && (it.path == path || it.path.startsWith("$path/")) }
            t.index = t.index.coerceAtMost(t.history.size - 1)
        }
        for (k in docs.keys.toList()) if (k == path || k.startsWith("$path/")) docs.remove(k)?.saveJob?.cancel()
        saveTabs()
    }

    // ---- Files ----

    private inline fun attempt(what: String, block: (Vault) -> Unit) {
        val v = vault ?: return
        try { block(v) } catch (e: Exception) { error = "$what: ${e.message}" }
        rescanNow()
    }

    /** Rescans at once, synchronously enough that the new entry is found before opening it. */
    private fun rescanNow() { vault?.scan(); revision++; rescan() }

    fun newNote(folder: String = currentFolder(), name: String = "Untitled", text: String = ""): String? {
        var made: String? = null
        attempt("Could not create the note") { made = it.createNote(folder, name, text) }
        made?.let { p ->
            texts = texts + (p to text)
            reading = false
            openNote(p)
        }
        return made
    }

    fun newFolder(parent: String = currentFolder()): String? {
        var made: String? = null
        attempt("Could not create the folder") { made = it.createFolder(parent) }
        return made
    }

    fun rename(path: String, name: String): String? {
        docs[path]?.let { save(it) }
        var to: String? = null
        attempt("Could not rename") { to = it.rename(path, name) }
        to?.let { moved(path, it) }
        return to
    }

    fun move(path: String, folder: String): String? {
        docs[path]?.let { save(it) }
        var to: String? = null
        attempt("Could not move") { to = it.move(path, folder) }
        to?.let { moved(path, it) }
        return to
    }

    fun trash(path: String) {
        docs[path]?.let { it.saveJob?.cancel(); save(it) }
        attempt("Could not delete") { it.trash(path) }
        gone(path)
    }

    fun setBookmarked(path: String, on: Boolean) {
        attempt("Could not change the bookmark") { it.setBookmarked(path, on) }
    }

    /** Follows a [[link]]: an existing note opens, a missing one is created, as in Obsidian. */
    fun follow(target: String, newTab: Boolean = false) {
        val v = vault ?: return
        if (target.isBlank()) return
        val path = v.resolve(target)
        if (path != null) { if (opensHere(path)) openNote(path, newTab) else openFile(path); return }
        val folder = parentOf(target)
        newNote(folder, noteName(target))
    }

    /** Notes, and TSV and CSV tables, open in Carnet; other files go to the phone's apps. */
    fun opensHere(path: String) = path.endsWith(".md") || Table.formatFor(path) != null

    var openFileHandler: ((File) -> Unit)? = null
    fun openFile(path: String) { vault?.absolute(path)?.let { f -> openFileHandler?.invoke(f) } }

    fun currentFolder(): String = (tab?.place as? Place.Note)?.path?.let(::parentOf) ?: ""

    fun capture(text: String): Boolean {
        val v = vault ?: lastVault?.let { Vault(File(it)) } ?: return false
        return try {
            val p = v.capture(text)
            if (v === vault) { docs[p]?.let { d -> v.read(p).let { d.saved = it; d.value = d.value.copy(text = it) } }; rescan() } else EscaleProvider.changed(app)
            true
        } catch (e: Exception) {
            error = "Could not add the note: ${e.message}"
            false
        }
    }

    // ---- Pictures, kept like Obsidian's attachments ----

    /**
     * Copies picked or shared pictures into [vault]'s attachment folder for [note] and returns
     * their embeds, one per line, in the vault's own Obsidian link style. Files that are no
     * picture are left out. Runs off the main thread.
     */
    fun attachPictures(context: Context, vault: Vault, note: String, uris: List<Uri>): List<String> {
        val settings = Attach.readSettings(vault)
        val out = ArrayList<String>()
        for (uri in uris) {
            try {
                val bytes = context.contentResolver.openInputStream(uri)?.use { input ->
                    // A picture over 100 MB is refused by Attach.store; read no more than that.
                    input.readNBytes(100 * 1024 * 1024 + 1)
                } ?: continue
                val kind = Attach.sniff(bytes)
                if (kind.isEmpty()) continue
                var name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) c.getString(0) else null
                } ?: Attach.pastedName(kind)
                if (!Attach.isImage(name)) name = "$name.$kind"
                val stored = Attach.store(vault, settings, note, name, bytes)
                out.add(Attach.embed(vault, settings, note, stored))
            } catch (e: Exception) {
                error = "Could not add the picture: ${e.message}"
            }
        }
        return out
    }

    /** Pictures for the open vault's [note]; the vault is looked at again afterwards. */
    suspend fun picturesFor(context: Context, note: String, uris: List<Uri>): String? {
        val v = vault ?: return null
        val embeds = withContext(Dispatchers.IO) { attachPictures(context, v, note, uris) }
        rescan()
        return embeds.joinToString("\n").ifEmpty { null }
    }

    /** Shared pictures go to Quick Notes, a line each, like shared text. */
    fun capturePictures(context: Context, uris: List<Uri>): Boolean {
        val v = vault ?: lastVault?.let { Vault(File(it)).also { w -> w.scan() } } ?: return false
        val embeds = attachPictures(context, v, "Quick Notes.md", uris)
        if (embeds.isEmpty()) return false
        for (embed in embeds) capture(embed)
        return true
    }

    /** Puts [embeds] in [path] as a paragraph of their own after the lines before [line]. */
    fun insertAfter(path: String, line: Int, embeds: String) {
        val t = text(path) ?: return
        val lines = t.split('\n')
        val at = line.coerceIn(0, if (lines.last().isEmpty()) lines.size - 1 else lines.size)
        val before = if (at > 0 && lines[at - 1].isNotBlank()) "\n" else ""
        val after = if (at < lines.size && lines[at].isNotBlank()) "\n" else ""
        setText(path, Md.spliceLines(t, at, 0, before + embeds + after))
    }

    // ---- Per-vault preferences (cards, graph, folders) ----

    private fun vkey(k: String) = "v:${vault?.root?.path}:$k"
    fun vstr(k: String): String? = prefs.getString(vkey(k), null)
    fun vput(k: String, value: String?) { prefs.edit().putString(vkey(k), value).apply() }
    fun vjson(k: String): Map<String, Any?> =
        runCatching { @Suppress("UNCHECKED_CAST") (Json.parse(vstr(k) ?: "{}") as Map<String, Any?>) }.getOrDefault(emptyMap())
    fun vputJson(k: String, value: Any?) = vput(k, Json.write(value, false))
}
