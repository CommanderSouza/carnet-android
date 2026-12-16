package local.carnet.core

/**
 * Tables kept as plain text: tab-separated (.tsv) and comma-separated (.csv) values. A port of
 * the desktop's `table.cpp`; change both together.
 */
object Table {
    enum class Format { Tsv, Csv }

    /** [rows] starts with the header; every row is padded to [columns] cells. */
    data class Shape(val rows: List<List<String>>, val columns: Int)

    /** The format a file name implies, from its extension (case-insensitive). */
    fun formatFor(path: String): Format? = when (path.substringAfterLast('/').substringAfterLast('.', "").lowercase()) {
        "tsv" -> Format.Tsv
        "csv" -> Format.Csv
        else -> null
    }

    /**
     * TSV splits on tabs, with no quoting (the IANA definition); CSV follows RFC 4180: quoted
     * fields may hold commas, doubled quotes and line breaks. CR LF and LF endings both work, a
     * trailing line break or a blank line adds no row.
     */
    fun parse(source: String, format: Format): Shape {
        val text = source.removePrefix("﻿") // spreadsheet exports often start with a byte order mark
        val separator = if (format == Format.Tsv) '\t' else ','
        val rows = ArrayList<List<String>>()
        var row = ArrayList<String>()
        val field = StringBuilder()
        var quoted = false
        var started = false
        var columns = 0
        fun endField() { row.add(field.toString()); field.setLength(0) }
        fun endRow() {
            endField()
            columns = maxOf(columns, row.size)
            rows.add(row)
            row = ArrayList()
            started = false
        }
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (quoted) {
                if (c != '"') field.append(c)
                else if (i + 1 < text.length && text[i + 1] == '"') { field.append('"'); i++ }
                else quoted = false
            } else if (c == '"' && format == Format.Csv && field.isEmpty()) {
                quoted = true; started = true
            } else if (c == separator) {
                endField(); started = true
            } else if (c == '\n' || c == '\r') {
                if (c == '\r' && i + 1 < text.length && text[i + 1] == '\n') i++
                if (started || row.isNotEmpty()) endRow() // blank lines add no row
            } else {
                field.append(c); started = true
            }
            i++
        }
        if (started || quoted) endRow()
        return Shape(rows.map { r -> if (r.size < columns) r + List(columns - r.size) { "" } else r }, columns)
    }

    /** One row written back in the file's own format, for copying. */
    fun joinRow(row: List<String>, format: Format): String = row.joinToString(if (format == Format.Tsv) "\t" else ",") { cell ->
        if (format == Format.Csv && cell.any { it == ',' || it == '"' || it == '\r' || it == '\n' }) "\"" + cell.replace("\"", "\"\"") + "\""
        else cell
    }
}
