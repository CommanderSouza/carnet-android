package local.carnet.core

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class NoteIndexTest {
    private val root = Files.createTempDirectory("carnet-index").toFile()
    private val vault = Vault(root)

    private fun note(path: String, text: String, modified: Long) {
        vault.write(path, text)
        vault.absolute(path).setLastModified(modified)
    }

    private val index by lazy {
        note("Garden.md", "---\ntags: home\n---\n# Garden\n\nWater the **ferns** on Monday", 1_000_000)
        note("Lists/Shop.md", "- [ ] Garden hose\n- [x] Tea", 3_000_000)
        note("Trip.md", "Nothing about plants", 2_000_000)
        note(".trash/Old.md", "garden", 9_000_000)
        NoteIndex(root).also { it.refresh() }
    }

    @Test fun recentIsNewestFirstWithoutHiddenNotes() {
        assertEquals(listOf("Lists/Shop.md", "Trip.md", "Garden.md"), index.recent(10).map { it.path })
        assertEquals(listOf("Shop"), index.recent(1).map { it.title })
        assertEquals("Water the ferns on Monday", index.recent(3)[2].excerpt, "front matter and the title are left out")
    }

    @Test fun searchRanksNamesFirst() {
        val found = index.search("garden", 10)
        assertEquals(listOf("Garden.md", "Lists/Shop.md"), found.map { it.path })
        assertEquals("☐ Garden hose", found[1].excerpt)
        assertEquals(listOf("Garden.md"), index.search("FERNS monday", 10).map { it.path }, "every word, any case")
        assertTrue(index.search("  ", 10).isEmpty())
        assertTrue(index.search("ferns hose", 10).isEmpty())
    }

    @Test fun refreshFollowsTheFolder() {
        index
        note("Trip.md", "Pack the ferns", 4_000_000)
        vault.absolute("Garden.md").delete()
        index.refresh(60_000)
        assertEquals(1, index.search("ferns", 10).size, "still the old texts")
        index.refresh()
        assertEquals(listOf("Trip.md"), index.search("ferns", 10).map { it.path })
    }

    @Test fun longLinesShowTheWord() {
        note("Long.md", "x ".repeat(300) + "needle" + " y".repeat(300), 1)
        val text = index.also { it.refresh() }.search("needle", 1).single().excerpt
        assertTrue("needle" in text && text.length < 170, text)
    }
}
