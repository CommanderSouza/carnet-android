package local.carnet.core

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Ported from the desktop's tests/vault.cpp and tests/markdown.cpp; both apps must agree. */
class VaultTest {
    private fun vault(): Vault {
        val v = Vault(Files.createTempDirectory("carnet-vault").toFile())
        v.write("Network/WiFi.md", "see [[Address]]")
        v.write("Address.md", "home")
        v.write("b note.md", "links [[address]] and [[Missing]]")
        v.write("Untitled.canvas", "{}")
        v.write(".obsidian/app.json", "{}")
        v.scan()
        return v
    }

    @Test fun scanAndResolve() {
        val v = vault()
        val e = v.entries
        assertEquals(5, e.size, "hidden folders skipped")
        assertTrue(e[0].folder && e[0].path == "Network", "folders first")
        assertTrue(e[1].path == "Network/WiFi.md" && e[1].depth == 1 && e[1].name == "WiFi", "nested note")
        assertTrue(e[2].name == "Address" && e[3].name == "b note", "files sorted by name")
        assertEquals("canvas", e[4].kind)
        assertEquals("Address.md", v.resolve("Address"))
        assertEquals("Network/WiFi.md", v.resolve("Network/WiFi"))
        assertNull(v.resolve("Missing"))
        assertEquals(2, v.backlinks("Address.md").size, "backlinks, case-insensitive")
        assertEquals(1, v.search("HOME").size)
        assertEquals(1, v.search("HOME")[0].line)
        assertEquals("Network/WiFi.md", v.match("wi").first())
        assertEquals(listOf("Missing"), v.brokenLinks().map { it.target })
        // Files other than notes link by their full name from anywhere, like Obsidian's attachments.
        v.write("Lists/games.tsv", "title\tstore\n")
        v.write("Play.md", "see [[GAMES.tsv]]")
        v.scan()
        assertEquals("Lists/games.tsv", v.resolve("games.tsv"))
        assertNull(v.resolve("games"), "a file is not found without its extension")
        assertEquals(listOf("Play.md"), v.backlinks("Lists/games.tsv"))
        v.root.deleteRecursively()
    }

    @Test fun files() {
        val v = vault()
        assertEquals("Untitled.md", v.createNote(""))
        assertEquals("Untitled 1.md", v.createNote(""))
        assertEquals("Renamed.md", v.rename("Untitled.md", "Renamed"))
        assertEquals("Network/Renamed.md", v.move("Renamed.md", "Network"))
        assertFalse(v.exists("Renamed.md"))
        assertEquals("Renamed.md", v.move("Network/Renamed.md", ""))
        v.write("Network/Inner/x.md", "x")
        assertFailsWith<Exception> { v.move("Network", "Network/Inner") }
        assertTrue(v.exists("Network/Inner/x.md"))
        v.write("Network/Renamed.md", "clash")
        assertFailsWith<Exception> { v.move("Renamed.md", "Network") }
        assertEquals("clash", v.read("Network/Renamed.md"))
        v.trash("Network/Renamed.md")
        v.trash("Network/Inner")
        v.trash("Renamed.md")
        assertTrue(!v.exists("Renamed.md") && v.exists(".trash/Renamed.md") && v.exists(".trash/Renamed 1.md"))
        assertFalse(v.root.walk().any { it.name.endsWith(".carnet-tmp") }, "no temporary files left")
        v.root.deleteRecursively()
    }

    @Test fun bookmarks() {
        val v = vault()
        v.write(".obsidian/bookmarks.json", """{"items":[{"type":"group","title":"G","items":[{"type":"file","path":"Address.md"}]}],"x":1}""")
        assertTrue(v.bookmarked("Address.md"), "bookmark inside a group")
        v.setBookmarked("b note.md", true)
        assertTrue(v.bookmarked("b note.md") && v.bookmarks().size == 2)
        assertTrue(v.read(".obsidian/bookmarks.json").contains("\"x\": 1"), "unknown fields kept")
        v.setBookmarked("b note.md", false)
        assertTrue(!v.bookmarked("b note.md") && v.bookmarked("Address.md"), "remove bookmark only")
        v.renameBookmarks("Address.md", "Place.md")
        assertTrue(v.bookmarked("Place.md"))
        val before = v.fingerprint()
        Thread.sleep(5)
        v.write("Address.md", "home, changed")
        assertTrue(v.fingerprint() != before, "fingerprint notices changes")
        v.root.deleteRecursively()
    }

    @Test fun capture() {
        val v = vault()
        val at = java.time.LocalDateTime.of(2026, 12, 14, 9, 5)
        v.capture("milk", now = at)
        v.capture("eggs\nbread", now = at)
        assertEquals("- [2026-12-14 09:05] milk\n- [2026-12-14 09:05] eggs bread\n", v.read("Quick Notes.md"))
        v.root.deleteRecursively()
    }

    @Test fun naturalOrder() {
        assertEquals(listOf("a2", "a10", "B"), listOf("B", "a10", "a2").sortedWith(nameOrder))
    }
}

class MarkdownTest {
    private val text = "---\ntags:\n  - home\n  - list\nstatus: draft\n---\n# Title\n\nSome **bold** and [[Other Note|alias]].\n" +
        "- [ ] open task\n- [x] done task\n  - nested\n1. first\n\n> [!warning] Careful\n> body\n\n" +
        "```fish\necho hi\n```\n| a | b |\n|---|---|\n| 1 | 2 |\n---\n#tag here\n"

    @Test fun blocks() {
        val b = Md.parse(text)
        assertTrue(b.size >= 11)
        assertEquals(Md.BlockKind.Properties, b[0].kind)
        assertEquals(2, b[0].properties.size)
        assertEquals("home, list", b[0].properties[0].second)
        assertTrue(b[1].kind == Md.BlockKind.Heading && b[1].level == 1)
        val p = b[2]
        assertTrue(p.kind == Md.BlockKind.Paragraph && p.runs.size == 5, "paragraph runs: ${p.runs}")
        assertEquals(Md.BOLD, p.runs[1].style)
        assertEquals("bold", p.runs[1].text)
        assertTrue(p.runs[3].kind == Md.Kind.WikiLink && p.runs[3].target == "Other Note" && p.runs[3].text == "alias")
        assertTrue(b[3].task == 0 && b[4].task == 1 && b[5].level == 1, "tasks and nesting")
        assertEquals("1.", b[6].marker)
        assertTrue(b[7].kind == Md.BlockKind.Callout && b[7].marker == "warning" && b[7].title == "Careful")
        assertTrue(b[8].kind == Md.BlockKind.Code && b[8].title == "fish" && b[8].code == "echo hi")
        assertTrue(b[9].kind == Md.BlockKind.Table && b[9].rows.size == 2)
        assertEquals(Md.BlockKind.Rule, b[10].kind)
        assertTrue(b[11].runs[0].kind == Md.Kind.Tag && b[11].runs[0].target == "tag")
    }

    @Test fun inline() {
        val c = Md.parse("- [ ] buy\n  more text\n- next\n")
        assertTrue(c.size == 2 && c[0].code == "buy\nmore text", "list item continuation")
        val h = Md.parseInline("[[Note#Part]]")
        assertTrue(h[0].text == "Note › Part" && h[0].target == "Note")
        val nested = Md.parseInline("**a *b* c**")
        assertEquals(listOf(Md.BOLD, Md.BOLD or Md.ITALIC, Md.BOLD), nested.map { it.style })
        assertEquals("ab", Md.plain(Md.parseInline("a%%hidden%%b")))
    }

    @Test fun tasksAndCounts() {
        val on = Md.toggleTask(text, 9)
        assertTrue(on.contains("- [x] open task"))
        assertTrue(Md.toggleTask(on, 9).contains("- [ ] open task"))
        assertEquals(3 to 16, Md.counts("---\na: b\n---\nhello wide world"))
    }

    @Test fun highlight() {
        val s = Md.highlight("# H\ntext [[L]]")
        assertTrue(s.any { it.mark == Md.Mark.Heading && it.start == 0 && it.end == 3 })
        assertTrue(s.any { it.mark == Md.Mark.Link && it.start == 9 && it.end == 14 })
    }

    @Test fun tagsAndExcerpt() {
        assertEquals(setOf("home", "list", "tag"), Notes.tags(text))
        assertEquals(setOf("a", "b"), Notes.tags("---\ntags: [a, \"#b\"]\n---\n"))
        val (lines, more) = Notes.excerpt("# Head\n#garden\n- [x] done\n> [!tip]\n```\n│ box │\n```\n", 10)
        assertFalse(more)
        assertTrue(lines[0].heading && !lines[1].heading, "a tag alone is not a heading")
        assertTrue(lines[2].done && lines[2].prefix == "☑ ")
        assertEquals("Tip", Md.plain(lines[3].runs))
        assertTrue(lines[4].mono)
        assertEquals(listOf("Title"), Notes.outline(text).map { it.text })
    }

    @Test fun cardOrder() {
        val items = listOf("a" to 1L, "b" to 3L, "c" to 2L, "d" to 9L)
        assertEquals(listOf("d", "b", "c", "a"), Notes.sortCards(items, listOf("c", "a"), { it.first }, { it.second }).map { it.first })
    }

    @Test fun json() {
        val src = """{"a":[1,2.5,"x\"y",true,null],"b":{}}"""
        assertEquals(src, Json.write(Json.parse(src), pretty = false))
    }

    @Test fun graph() {
        val v = Vault(Files.createTempDirectory("carnet-graph").toFile())
        v.write("A/one.md", "[[two]] #t")
        v.write("B/two.md", "x")
        v.write("three.md", "[[one]]")
        v.scan()
        val g = Graph(v, "", grouped = true, withTags = true) { runCatching { v.read(it) }.getOrNull() }
        assertEquals(4, g.nodes.size)
        assertEquals(3, g.edges.size)
        assertEquals(listOf("", "A", "B"), g.groups)
        while (g.step()) Unit
        assertTrue(g.settled)
        v.root.deleteRecursively()
    }

    @Test fun cloud() {
        assertEquals(0, Cloud.outline(FloatArray(0), FloatArray(0), 10f).size)
        // Two notes far apart: the outline wraps both and bends in between them.
        val xs = floatArrayOf(0f, 200f, 0f, 200f); val ys = floatArrayOf(0f, 0f, 30f, 30f)
        val line = Cloud.outline(xs, ys, 20f)
        assertTrue(line.size >= 48)
        val px = line.filterIndexed { i, _ -> i % 2 == 0 }; val py = line.filterIndexed { i, _ -> i % 2 == 1 }
        assertTrue(px.min() < -10f && px.max() > 210f)
        // Every note stays inside: some outline point lies on each side of it.
        for (i in xs.indices) assertTrue(py.any { it < ys[i] } && py.any { it > ys[i] })
        // Not a box: the outline is no wider than the notes plus the pad.
        assertTrue(px.min() >= -21f && px.max() <= 221f && py.min() >= -21f && py.max() <= 51f)
        // Two notes far apart keep a neck: the outline does not pinch shut between them.
        val neck = Cloud.outline(floatArrayOf(0f, 0f), floatArrayOf(0f, 400f), 20f)
        for (j in 0 until neck.size / 2) assertTrue(neck[2 * j + 1] !in 40f..360f || kotlin.math.abs(neck[2 * j]) >= 8f)
    }
}

/** Ported from the desktop's tests/table.cpp; both apps must agree. */
class TableTest {
    @Test fun formats() {
        assertEquals(Table.Format.Tsv, Table.formatFor("Hardware/games.TSV"))
        assertEquals(Table.Format.Csv, Table.formatFor("list.csv"))
        assertNull(Table.formatFor("notes.md"))
        assertNull(Table.formatFor("dir.csv/file"))
    }

    @Test fun tsv() {
        val t = Table.parse("\uFEFFtitle\tstore\thours\r\n\"Quoted\" game\tSteam\t3\r\n\r\nShort\tGOG\n", Table.Format.Tsv)
        assertEquals(3, t.rows.size); assertEquals(3, t.columns)
        assertEquals("title", t.rows[0][0], "byte order mark dropped")
        assertEquals("\"Quoted\" game", t.rows[1][0], "tsv keeps quotes")
        assertEquals(listOf("Short", "GOG", ""), t.rows[2], "short row padded")
        assertEquals(1, Table.parse("a\tb", Table.Format.Tsv).rows.size)
        assertTrue(Table.parse("", Table.Format.Tsv).rows.isEmpty())
        assertEquals(2, Table.parse("a\t\n", Table.Format.Tsv).rows[0].size)
    }

    @Test fun csv() {
        val t = Table.parse("name,note\n\"Smith, J\",\"said \"\"hi\"\"\nthen left\"\n,\"\"\n", Table.Format.Csv)
        assertEquals(3, t.rows.size)
        assertEquals("Smith, J", t.rows[1][0])
        assertEquals("said \"hi\"\nthen left", t.rows[1][1])
        assertEquals(listOf("", ""), t.rows[2])
        assertEquals("a\tb c", Table.joinRow(listOf("a", "b c"), Table.Format.Tsv))
        assertEquals("\"Smith, J\",\"said \"\"hi\"\"\",x", Table.joinRow(listOf("Smith, J", "said \"hi\"", "x"), Table.Format.Csv))
        assertEquals(listOf(t.rows[1]), Table.parse(Table.joinRow(t.rows[1], Table.Format.Csv), Table.Format.Csv).rows)
    }
}

private fun File.walk() = walkTopDown()

/** Ported from the desktop's tests/attachments.cpp and its picture tests in tests/markdown.cpp. */
class AttachTest {
    private fun vault(): Vault = Vault(Files.createTempDirectory("carnet-attach").toFile()).also {
        it.write("Daily/Today.md", "x")
        it.scan()
    }

    @Test fun settingsAndFolders() {
        val v = vault()
        assertEquals(Attach.Settings("Images", false, "shortest"), Attach.readSettings(v), "no app.json: Images, Obsidian's links")
        v.write(".obsidian/app.json", """{"useMarkdownLinks":false}""")
        assertEquals("Images", Attach.readSettings(v).folder, "app.json without the key keeps Images")
        v.write(".obsidian/app.json", """{"attachmentFolderPath":"/"}""")
        assertEquals("/", Attach.readSettings(v).folder, "an explicit top level is kept")
        assertEquals("", Attach.folderFor(Attach.readSettings(v), "Daily/Today.md"))
        v.write(".obsidian/app.json", """{"attachmentFolderPath":"./assets","useMarkdownLinks":true,"newLinkFormat":"relative"}""")
        assertEquals(Attach.Settings("./assets", true, "relative"), Attach.readSettings(v))
        assertEquals("", Attach.folderFor(Attach.Settings("/"), "Daily/Today.md"), "vault folder")
        assertEquals("Daily", Attach.folderFor(Attach.Settings("./"), "Daily/Today.md"), "same folder as the note")
        assertEquals("", Attach.folderFor(Attach.Settings("./"), "Top.md"))
        assertEquals("Daily/assets", Attach.folderFor(Attach.Settings("./assets"), "Daily/Today.md"), "subfolder beside the note")
        assertEquals("Attachments", Attach.folderFor(Attach.Settings("Attachments"), "Daily/Today.md"))
        assertEquals("", Attach.folderFor(Attach.Settings("../outside"), "Today.md"), "never outside the vault")
    }

    @Test fun namesBytesAndSizes() {
        assertTrue(Attach.isImage("a/B.PNG") && Attach.isImage("x.webp") && !Attach.isImage("x.md") && !Attach.isImage("png"))
        assertEquals("png", Attach.sniff(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 1)))
        assertEquals("jpg", Attach.sniff(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())))
        assertEquals("webp", Attach.sniff("RIFF\u0010\u0000\u0000\u0000WEBPVP8 ".toByteArray()))
        assertEquals("svg", Attach.sniff("  <svg xmlns='x'/>".toByteArray()))
        assertEquals("", Attach.sniff("hello".toByteArray()))
        assertEquals("Pasted image 20261221093015.png", Attach.pastedName("png", java.time.LocalDateTime.of(2026, 12, 21, 9, 30, 15)))
        assertEquals(Attach.Size(300, 200), Attach.parseSize("300x200"))
        assertEquals(Attach.Size(40), Attach.parseSize("40"))
        assertNull(Attach.parseSize("a cat")); assertNull(Attach.parseSize("0")); assertNull(Attach.parseSize("12x"))
        assertEquals("a%20b%281%29%23.png", Attach.encode("a b(1)#.png"))
        assertEquals("a b(1).png", Attach.decode("a%20b%281%29.png"))
        assertEquals("ação.png", Attach.decode(Attach.encode("ação.png")))
    }

    @Test fun storeEmbedAndResolve() {
        val v = vault()
        val s = Attach.Settings("./assets", true, "relative")
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47)
        val first = Attach.store(v, s, "Daily/Today.md", "Pasted image 1.png", png)
        val second = Attach.store(v, s, "Daily/Today.md", "Pasted image 1.png", png)
        assertEquals("Daily/assets/Pasted image 1.png", first)
        assertEquals("Daily/assets/Pasted image 1 1.png", second, "free names")
        assertEquals("![](assets/Pasted%20image%201.png)", Attach.embed(v, s, "Daily/Today.md", first), "relative markdown link")
        assertEquals("![[Pasted image 1.png]]", Attach.embed(v, Attach.Settings(), "Daily/Today.md", first), "shortest wikilink")
        assertEquals("![[Daily/assets/Pasted image 1.png]]", Attach.embed(v, Attach.Settings(linkFormat = "absolute"), "Daily/Today.md", first))
        v.write("Other/Pasted image 1.png", "x"); v.scan()
        assertEquals("![[Daily/assets/Pasted image 1.png]]", Attach.embed(v, Attach.Settings(), "Daily/Today.md", first), "a shared name needs the path")
        assertEquals("Images/a-b-.png", Attach.store(v, Attach.Settings(), "Top.md", "a:b?.png", png), "unsafe characters replaced")
        assertEquals(first, Attach.resolve(v, "Daily/Today.md", "assets/Pasted%20image%201.png"), "relative to the note")
        assertEquals(first, Attach.resolve(v, "Daily/Today.md", "<Daily/assets/Pasted image 1.png>"), "from the vault top")
        assertEquals(second, Attach.resolve(v, "Top.md", "Pasted image 1 1.png"), "by name anywhere")
        assertNull(Attach.resolve(v, "Daily/Today.md", "../../etc/passwd"), "never outside the vault")
        assertNull(Attach.resolve(v, "Top.md", "https://example.com/a.png"), "web pictures are not fetched")
    }

    @Test fun imagesFolderByDefault() {
        val v = vault()
        val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47)
        val pasted = Attach.store(v, Attach.readSettings(v), "Daily/Today.md", "Pasted image 0.png", png)
        assertEquals("Images/Pasted image 0.png", pasted)
        assertTrue(v.absolute("Images/Pasted image 0.png").isFile, "Images made on first use")
        assertEquals("![[Pasted image 0.png]]", Attach.embed(v, Attach.Settings(), "Daily/Today.md", pasted), "embedded by name")
        assertEquals(pasted, Attach.resolve(v, "Daily/Today.md", "Pasted image 0.png"), "wikilink found in Images")
        assertEquals("![](Pasted%20image%200.png)", Attach.embed(v, Attach.Settings(markdownLinks = true), "Daily/Today.md", pasted))
        assertEquals(pasted, Attach.resolve(v, "Daily/Today.md", "Pasted%20image%200.png"), "markdown link found in Images")
        val relative = Attach.Settings(markdownLinks = true, linkFormat = "relative")
        assertEquals("![](../Images/Pasted%20image%200.png)", Attach.embed(v, relative, "Daily/Today.md", pasted))
        assertEquals(pasted, Attach.resolve(v, "Daily/Today.md", "../Images/Pasted%20image%200.png"), "relative link to Images")
    }

    @Test fun pictureMarkdown() {
        val b = Md.parse("![[Pasted image 1.png|300]]\n\n![A cat|200x100](img/a%20cat.jpg)\n\ntext ![](b.png) more\n![[Other Note]]\n")
        assertEquals(4, b.size)
        assertTrue(b[0].kind == Md.BlockKind.Embed && b[0].runs.single().kind == Md.Kind.Image)
        assertEquals(Md.Run(Md.Kind.Image, "Pasted image 1.png", "Pasted image 1.png", embed = true, width = 300), b[0].runs[0])
        assertEquals(Md.Run(Md.Kind.Image, "A cat", "img/a%20cat.jpg", embed = true, width = 200, height = 100), b[1].runs[0])
        assertTrue(b[2].kind == Md.BlockKind.Paragraph && b[2].runs[1].kind == Md.Kind.Image && b[2].runs[1].target == "b.png")
        assertTrue(b[3].kind == Md.BlockKind.Embed && b[3].runs[0].kind == Md.Kind.WikiLink, "note embed stays a link")
        assertEquals("a view", Md.parseInline("![[x.png|a view]]")[0].text)
        assertEquals(Md.Kind.Url, Md.parseInline("[link](y.md)")[0].kind)
    }

    @Test fun blockEditing() {
        val text = "# H\n\nOne\ntwo\n\n- a\n- b\n"
        val blocks = Md.parse(text)
        val ranges = Md.blockRanges(text, blocks)
        assertEquals(listOf(0 to 1, 2 to 4, 5 to 6, 6 to 7), ranges)
        assertEquals("# H\n\nOne edited\n\n- a\n- b\n", Md.spliceLines(text, 2, 2, "One edited"))
        assertEquals("# H\n\nOne\ntwo\n\n- a\n- b\n\nNew\n", Md.spliceLines(text, 7, 0, "\nNew"))
    }
}
