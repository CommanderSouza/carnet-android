package local.carnet.android

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue

/** The desktop's right-click Format, Paragraph and Insert menus, as edits of the text. */
object Format {
    /** Wraps the selection in [open]/[close]; applying it again removes it. */
    fun wrap(v: TextFieldValue, open: String, close: String = open): TextFieldValue {
        val t = v.text
        val s = v.selection.min
        val e = v.selection.max
        val inner = t.substring(s, e)
        if (inner.length >= open.length + close.length && inner.startsWith(open) && inner.endsWith(close)) {
            val out = inner.substring(open.length, inner.length - close.length)
            return TextFieldValue(t.replaceRange(s, e, out), TextRange(s, s + out.length))
        }
        if (s >= open.length && t.startsWith(open, s - open.length) && t.startsWith(close, e)) {
            val nt = t.removeRange(e, e + close.length).removeRange(s - open.length, s)
            return TextFieldValue(nt, TextRange(s - open.length, e - open.length))
        }
        val nt = t.replaceRange(s, e, open + inner + close)
        return TextFieldValue(nt, TextRange(s + open.length, e + open.length))
    }

    enum class Line { Bullet, Numbered, Task, Quote, Body, H1, H2, H3, H4, H5, H6 }

    private val markerRegex = Regex("""^(\s*)(#{1,6} |> ?|[-*+] \[.\] |[-*+] |\d+[.)] )?""")

    /** Sets the paragraph style of every selected line; the same style again goes back to body text. */
    fun line(v: TextFieldValue, kind: Line): TextFieldValue {
        val t = v.text
        val start = t.lastIndexOf('\n', (v.selection.min - 1).coerceAtLeast(-1)).let { if (v.selection.min == 0) 0 else it + 1 }
        val endNl = t.indexOf('\n', v.selection.max).let { if (it < 0) t.length else it }
        val lines = t.substring(start, endNl).split('\n')
        fun markerOf(k: Line, n: Int) = when (k) {
            Line.Bullet -> "- "; Line.Numbered -> "${n + 1}. "; Line.Task -> "- [ ] "; Line.Quote -> "> "; Line.Body -> ""
            else -> "#".repeat(k.ordinal - Line.H1.ordinal + 1) + " "
        }
        fun kindOf(m: String) = when {
            m.startsWith("#") -> Line.entries[Line.H1.ordinal + m.trim().length - 1]
            m.startsWith(">") -> Line.Quote
            Regex("""[-*+] \[.\] """).matches(m) -> Line.Task
            m.firstOrNull()?.isDigit() == true -> Line.Numbered
            m.isNotEmpty() -> Line.Bullet
            else -> Line.Body
        }
        val all = lines.filter { it.isNotBlank() }.all { kindOf(markerRegex.find(it)!!.groupValues[2]) == kind }
        val target = if (all && kind != Line.Body) Line.Body else kind
        var n = 0
        val out = lines.joinToString("\n") { l ->
            if (l.isBlank() && lines.size > 1) return@joinToString l
            val m = markerRegex.find(l)!!
            val indent = m.groupValues[1]
            indent + markerOf(target, n++) + l.substring(m.range.last + 1)
        }
        val nt = t.replaceRange(start, endNl, out)
        val delta = out.length - (endNl - start)
        return TextFieldValue(nt, if (v.selection.collapsed) TextRange((v.selection.end + delta).coerceIn(start, start + out.length)) else TextRange(start, start + out.length))
    }

    /** Puts [snippet] at the cursor (replacing the selection); the cursor lands at [cursor] inside it. */
    fun insert(v: TextFieldValue, snippet: String, cursor: Int = snippet.length, ownLine: Boolean = false): TextFieldValue {
        val t = v.text
        val s = v.selection.min
        var pre = ""
        if (ownLine && s > 0 && t[s - 1] != '\n') pre = "\n"
        val text = pre + snippet
        return TextFieldValue(t.replaceRange(s, v.selection.max, text), TextRange(s + pre.length + cursor))
    }

    /** A footnote reference at the cursor and its text at the end of the note. */
    fun footnote(v: TextFieldValue): TextFieldValue {
        val used = Regex("""\[\^(\d+)]""").findAll(v.text).mapNotNull { it.groupValues[1].toIntOrNull() }.maxOrNull() ?: 0
        val n = used + 1
        val withRef = insert(v, "[^$n]")
        val t = withRef.text
        val end = (if (t.endsWith("\n")) t else "$t\n") + "\n[^$n]: "
        return TextFieldValue(end, TextRange(end.length))
    }

    /** Removes bold, italic, strikethrough, highlight, code, math and comment marks from the selection. */
    fun clear(v: TextFieldValue): TextFieldValue {
        val s = v.selection.min
        val e = v.selection.max
        val inner = v.text.substring(s, e).replace(Regex("""\*\*|__|~~|==|%%|[*_`$]"""), "")
        return TextFieldValue(v.text.replaceRange(s, e, inner), TextRange(s, s + inner.length))
    }

    val selectedText: (TextFieldValue) -> String = { it.text.substring(it.selection.min, it.selection.max) }

    fun lineStart(text: String, line: Int): Int {
        var at = 0
        repeat(line) { val n = text.indexOf('\n', at); if (n < 0) return text.length; at = n + 1 }
        return at
    }
}
