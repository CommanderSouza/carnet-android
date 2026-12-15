package local.carnet.core

/**
 * A small JSON reader and writer, so the core needs nothing from Android (org.json is not on the
 * JVM test classpath). Objects keep their key order, so files edited here (Obsidian's
 * bookmarks.json) keep fields Carnet does not know, in their place.
 */
object Json {
    fun parse(text: String): Any? = Parser(text).run { val v = value(); skip(); if (i != s.length) error("trailing text"); v }

    fun write(value: Any?, pretty: Boolean = true): String = StringBuilder().also { out(it, value, pretty, 0) }.toString()

    private class Parser(val s: String) {
        var i = 0
        fun error(m: String): Nothing = throw IllegalArgumentException("JSON: $m at $i")
        fun skip() { while (i < s.length && s[i].isWhitespace()) i++ }
        fun value(): Any? {
            skip()
            if (i >= s.length) error("end of text")
            return when (val c = s[i]) {
                '{' -> obj()
                '[' -> arr()
                '"' -> str()
                't' -> lit("true", true)
                'f' -> lit("false", false)
                'n' -> lit("null", null)
                else -> if (c == '-' || c.isDigit()) num() else error("unexpected '$c'")
            }
        }
        fun lit(word: String, v: Any?): Any? { if (!s.startsWith(word, i)) error("bad literal"); i += word.length; return v }
        fun num(): Number {
            val start = i
            while (i < s.length && (s[i].isDigit() || s[i] in "+-.eE")) i++
            val t = s.substring(start, i)
            return t.toLongOrNull() ?: t.toDoubleOrNull() ?: error("bad number")
        }
        fun str(): String {
            i++
            val b = StringBuilder()
            while (true) {
                if (i >= s.length) error("open string")
                when (val c = s[i++]) {
                    '"' -> return b.toString()
                    '\\' -> {
                        when (val e = s[i++]) {
                            'n' -> b.append('\n'); 't' -> b.append('\t'); 'r' -> b.append('\r')
                            'b' -> b.append('\b'); 'f' -> b.append('\u000c')
                            'u' -> { b.append(s.substring(i, i + 4).toInt(16).toChar()); i += 4 }
                            else -> b.append(e)
                        }
                    }
                    else -> b.append(c)
                }
            }
        }
        fun obj(): LinkedHashMap<String, Any?> {
            i++
            val m = LinkedHashMap<String, Any?>()
            skip()
            if (s.getOrNull(i) == '}') { i++; return m }
            while (true) {
                skip()
                if (s.getOrNull(i) != '"') error("expected a key")
                val k = str()
                skip()
                if (s.getOrNull(i++) != ':') error("expected ':'")
                m[k] = value()
                skip()
                when (s.getOrNull(i++)) { ',' -> continue; '}' -> return m; else -> error("expected ',' or '}'") }
            }
        }
        fun arr(): MutableList<Any?> {
            i++
            val l = ArrayList<Any?>()
            skip()
            if (s.getOrNull(i) == ']') { i++; return l }
            while (true) {
                l.add(value())
                skip()
                when (s.getOrNull(i++)) { ',' -> continue; ']' -> return l; else -> error("expected ',' or ']'") }
            }
        }
    }

    private fun quote(b: StringBuilder, t: String) {
        b.append('"')
        for (c in t) when {
            c == '"' -> b.append("\\\""); c == '\\' -> b.append("\\\\")
            c == '\n' -> b.append("\\n"); c == '\t' -> b.append("\\t"); c == '\r' -> b.append("\\r")
            c < ' ' -> b.append("\\u%04x".format(c.code))
            else -> b.append(c)
        }
        b.append('"')
    }

    private fun out(b: StringBuilder, v: Any?, pretty: Boolean, depth: Int) {
        fun nl(d: Int) { if (pretty) { b.append('\n'); repeat(d) { b.append("  ") } } }
        when (v) {
            null -> b.append("null")
            is String -> quote(b, v)
            is Boolean, is Long, is Int -> b.append(v.toString())
            is Number -> { val d = v.toDouble(); if (d == Math.floor(d) && !d.isInfinite() && Math.abs(d) < 1e15) b.append(d.toLong()) else b.append(d) }
            is Map<*, *> -> {
                if (v.isEmpty()) { b.append("{}"); return }
                b.append('{')
                var first = true
                for ((k, x) in v) {
                    if (!first) b.append(',')
                    first = false
                    nl(depth + 1)
                    quote(b, k.toString())
                    b.append(if (pretty) ": " else ":")
                    out(b, x, pretty, depth + 1)
                }
                nl(depth); b.append('}')
            }
            is List<*> -> {
                if (v.isEmpty()) { b.append("[]"); return }
                b.append('[')
                v.forEachIndexed { n, x -> if (n > 0) b.append(','); nl(depth + 1); out(b, x, pretty, depth + 1) }
                nl(depth); b.append(']')
            }
            else -> quote(b, v.toString())
        }
    }
}
