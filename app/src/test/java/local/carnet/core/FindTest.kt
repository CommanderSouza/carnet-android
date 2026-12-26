package local.carnet.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class FindTest {
    private fun inBlocks(text: String, phrase: String): List<Pair<Find.Match, String>> {
        val blocks = Md.parse(text)
        return Find.inBlocks(blocks, phrase).map { it to Find.texts(blocks[it.block])[it.text].substring(it.start, it.end) }
    }

    @Test fun textInAnyCase() {
        assertEquals(listOf(0..4, 22..26), Find.inText("Water the ferns, then water the roses", "water"))
        assertEquals(listOf(0..3, 6..9), Find.inText("maçã, MAÇÃ", "maçã"))
        assertEquals(listOf(0..1, 2..3), Find.inText("aaaa", "aa"), "no overlaps")
        assertEquals(listOf(0..2), Find.inText("a.b axb", "a.b"), "marks are only themselves")
        assertTrue(Find.inText("text", "").isEmpty())
    }

    @Test fun acrossLinksAndFormatting() {
        val found = inBlocks("# Ferns\n\nThe [[Compost|old heap]] feeds **the** ferns.", "old heap feeds the ferns")
        assertEquals(listOf(Find.Match(1, 0, 4, 28) to "old heap feeds the ferns"), found)
    }

    @Test fun everyKindOfBlockInOrder() {
        val text = """
            ---
            place: fern bed
            ---
            # Fern

            - [ ] a fern

            > fern

            > [!tip] Fern care
            > water the fern

            ```sh
            fern --grow
            ```

            | fern | b |
            | --- | --- |
            | c | fern |
        """.trimIndent()
        val blocks = Md.parse(text)
        val found = inBlocks(text, "fern")
        assertEquals(9, found.size)
        assertTrue(found.all { it.second.equals("fern", ignoreCase = true) })
        assertEquals(found.map { it.first }, found.map { it.first }.sortedWith(compareBy({ it.block }, { it.text }, { it.start })))
        val table = blocks.indexOfFirst { it.kind == Md.BlockKind.Table }
        assertEquals(listOf(0, 3), found.filter { it.first.block == table }.map { it.first.text }, "cells count row by row")
    }

    @Test fun markupAndPicturesAreNotText() {
        assertTrue(inBlocks("Some **bold** and [a link](https://example.org/hidden)", "hidden").isEmpty())
        assertTrue(inBlocks("Some **bold** words", "**").isEmpty())
        val around = "Before the fern ![[fern.png]] after the fern"
        assertEquals(listOf(0, 1), inBlocks(around, "fern").map { it.first.text }, "text around a picture, not its name")
    }
}
