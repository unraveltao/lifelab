package com.unravel.lifelab.nativeapp

import com.google.gson.Strictness
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import java.io.InputStream
import java.io.StringReader
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.security.MessageDigest
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import java.util.Locale

/** Bounded, transient review input. This layer never opens a database or creates a receipt. */
internal data class ReviewTable(
    val headers: List<String>,
    val rows: List<List<String>>,
    val source: ImportReview.Source,
    val digest: String,
    val sheet: String? = null,
    val date1904: Boolean = false,
) {
    init {
        require(headers.size in 1..ReviewFiles.MAX_COLUMNS && headers.none { it.isBlank() }) { "Check column names" }
        require(headers.distinctBy { it.trim().lowercase(Locale.ROOT) }.size == headers.size) { "Duplicate column names" }
        require(rows.size in 1..ReviewFiles.MAX_ROWS && rows.all { it.size == headers.size }) { "Check the number of columns and rows" }
        require((rows.asSequence().flatten() + headers.asSequence()).all {
            it.length <= ReviewFiles.MAX_CELL && '\u0000' !in it && it.toByteArray().toString(Charsets.UTF_8) == it
        }) { "Invalid or oversized field" }
    }
}

internal object ReviewFiles {
    const val MAX_ROWS = 1000
    const val MAX_COLUMNS = 48
    const val MAX_CELL = 8192
    const val MAX_BYTES = 2 * 1024 * 1024

    fun read(input: InputStream, limit: Int = MAX_BYTES): ByteArray {
        require(limit in 0..(MAX_BYTES * 4))
        val bytes = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val n = input.read(buffer)
            if (n < 0) return bytes.toByteArray()
            require(n > 0 && bytes.size() + n <= limit) { "File exceeds the review limit" }
            bytes.write(buffer, 0, n)
        }
    }

    fun parse(
        data: ByteArray,
        source: ImportReview.Source,
        delimiter: Char = ',',
        charset: Charset = Charsets.UTF_8,
        headerRow: Int = 1,
    ): List<ReviewTable> {
        require(data.size in 1..MAX_BYTES) { "Choose a nonempty file up to 2 MiB" }
        val hash = MessageDigest.getInstance("SHA-256").digest(data).joinToString("") { "%02x".format(Locale.ROOT, it) }
        if (source == ImportReview.Source.XLSX) return ReviewWorkbook.parse(data, hash, headerRow)
        val text = charset.newDecoder().decode(ByteBuffer.wrap(data)).toString().removePrefix("\uFEFF")
        return when (source) {
            ImportReview.Source.CSV -> {
                require(delimiter in listOf(',', ';', '\t'))
                val grid = csv(text, delimiter)
                require(headerRow in 1 until grid.size) { "Select a header followed by at least one row" }
                listOf(ReviewTable(grid[headerRow - 1], grid.drop(headerRow), source, hash))
            }
            ImportReview.Source.JSON, ImportReview.Source.STRUCTURED -> listOf(json(text, source, hash))
            else -> throw IllegalArgumentException("Select a supported source")
        }
    }

    // Quoted delimiters, escaped quotes and embedded line endings are data, including whitespace.
    private fun csv(text: String, delimiter: Char): List<List<String>> {
        val grid = mutableListOf<List<String>>()
        val row = mutableListOf<String>()
        val cell = StringBuilder()
        var quoted = false
        var closed = false
        fun endField() {
            require(row.size < MAX_COLUMNS) { "Too many columns" }
            row.add(cell.toString())
            cell.clear()
            closed = false
        }
        fun endRow() {
            endField()
            require(grid.size <= MAX_ROWS) { "Too many rows" }
            grid.add(row.toList())
            row.clear()
        }
        var i = 0
        while (i < text.length) {
            val c = text[i++]
            when {
                quoted && c == '"' -> if (text.getOrNull(i) == '"') {
                    cell.append('"')
                    i++
                } else {
                    quoted = false
                    closed = true
                }
                quoted -> cell.append(c)
                c == delimiter -> endField()
                c == '\r' || c == '\n' -> {
                    if (c == '\r' && text.getOrNull(i) == '\n') i++
                    endRow()
                }
                closed -> throw IllegalArgumentException("Unexpected text after closing quote")
                c == '"' -> {
                    require(cell.isEmpty()) { "Unexpected quote" }
                    quoted = true
                }
                else -> cell.append(c)
            }
            require(cell.length <= MAX_CELL) { "Field too long" }
        }
        require(!quoted) { "Unclosed quote" }
        if (row.isNotEmpty() || cell.isNotEmpty() || closed) endRow()
        return grid
    }

    private fun json(text: String, source: ImportReview.Source, digest: String): ReviewTable {
        val headers = linkedSetOf<String>()
        val rows = mutableListOf<Map<String, String>>()
        JsonReader(StringReader(text)).use { reader ->
            reader.strictness = Strictness.STRICT
            reader.beginArray()
            while (reader.hasNext()) {
                require(rows.size < MAX_ROWS) { "Too many records" }
                val row = mutableMapOf<String, String>()
                reader.beginObject()
                while (reader.hasNext()) {
                    val name = reader.nextName()
                    require(name !in row) { "Duplicate field" }
                    headers.add(name)
                    require(headers.size <= MAX_COLUMNS) { "Too many columns" }
                    row[name] = when (reader.peek()) {
                        JsonToken.STRING, JsonToken.NUMBER -> reader.nextString()
                        JsonToken.NULL -> { reader.nextNull(); "" }
                        JsonToken.BOOLEAN -> reader.nextBoolean().toString()
                        else -> throw IllegalArgumentException("Use flat records only")
                    }
                }
                reader.endObject()
                rows.add(row)
            }
            reader.endArray()
            require(reader.peek() == JsonToken.END_DOCUMENT) { "Unexpected content after records" }
        }
        return ReviewTable(headers.toList(), rows.map { row -> headers.map { row[it].orEmpty() } }, source, digest)
    }
}

internal enum class ReviewDate(val label: String) {
    ISO("YYYY-MM-DD"), DAY_FIRST("DD/MM/YYYY"), MONTH_FIRST("MM/DD/YYYY"),
    SHORT_DAY_FIRST("DD/MM/YY · 2000–2099"), SHORT_MONTH_FIRST("MM/DD/YY · 2000–2099"),
    EXCEL("Excel serial date");

    fun normalized(value: String, date1904: Boolean = false): String {
        val date = when (this) {
            ISO -> LocalDate.parse(value)
            DAY_FIRST, MONTH_FIRST -> {
                val pattern = if (this == DAY_FIRST) "dd/MM/uuuu" else "MM/dd/uuuu"
                LocalDate.parse(value, DateTimeFormatter.ofPattern(pattern, Locale.ROOT).withResolverStyle(ResolverStyle.STRICT))
            }
            SHORT_DAY_FIRST, SHORT_MONTH_FIRST -> {
                val pattern = if (this == SHORT_DAY_FIRST) "dd/MM/uu" else "MM/dd/uu"
                LocalDate.parse(value, DateTimeFormatter.ofPattern(pattern, Locale.ROOT).withResolverStyle(ResolverStyle.STRICT))
            }
            EXCEL -> {
                val day = value.toLong()
                require(day in 0..2958465 && (date1904 || day != 60L)) { "Invalid spreadsheet date" }
                if (date1904) LocalDate.of(1904, 1, 1).plusDays(day)
                else LocalDate.of(1899, 12, 31).plusDays(if (day > 60) day - 1 else day)
            }
        }
        require(date.year in 1..9999)
        return date.toString()
    }
}
