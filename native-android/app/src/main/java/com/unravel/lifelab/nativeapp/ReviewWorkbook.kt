package com.unravel.lifelab.nativeapp

import java.io.StringReader
import java.nio.ByteBuffer
import java.util.zip.ZipInputStream
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler

/** Only literal values from local workbook parts. Neither paths nor relationships are opened as URLs. */
internal object ReviewWorkbook {
    private const val MAX_PARTS = 150
    private const val MAX_SHEETS = 12
    private const val MAX_EXPANDED = 8 * 1024 * 1024
    private val sheetPath = Regex("""xl/worksheets/sheet[0-9]+\.xml""")
    private val cellRef = Regex("([A-Z]{1,2})([1-9][0-9]{0,6})")

    fun parse(data: ByteArray, digest: String, headerRow: Int): List<ReviewTable> {
        val parts = mutableMapOf<String, ByteArray>()
        var remaining = MAX_EXPANDED
        var count = 0
        ZipInputStream(data.inputStream()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val name = entry.name
                require(++count <= MAX_PARTS && !name.endsWith(".bin", ignoreCase = true)) { "Unsupported workbook content" }
                val bytes = ReviewFiles.read(zip, remaining)
                remaining -= bytes.size
                if (sheetPath.matches(name) || name in setOf(
                        "xl/workbook.xml", "xl/_rels/workbook.xml.rels", "xl/sharedStrings.xml"
                    )) {
                    require(parts.put(name, bytes) == null) { "Duplicate workbook part" }
                }
            }
        }
        val sheets = linkedMapOf<String, String>()
        val paths = mutableMapOf<String, String>()
        var date1904 = false
        xml(parts.getValue("xl/workbook.xml"), start = { name, attr ->
            if (name == "workbookPr") date1904 = attr.getValue("date1904") in setOf("1", "true")
            if (name == "sheet" && attr.getValue("state") !in setOf("hidden", "veryHidden")) {
                val title = requireNotNull(attr.getValue("name"))
                val id = requireNotNull(attr.getValue("r:id"))
                require(sheets.size < MAX_SHEETS && title.isNotBlank() && title !in sheets)
                sheets[title] = id
            }
        })
        require(sheets.isNotEmpty()) { "No visible sheets" }
        xml(parts.getValue("xl/_rels/workbook.xml.rels"), start = { name, attr ->
            if (name == "Relationship" && attr.getValue("Id") in sheets.values) {
                require(attr.getValue("TargetMode") != "External")
                val target = requireNotNull(attr.getValue("Target"))
                val path = if (target.startsWith('/')) target.drop(1) else "xl/$target"
                require(sheetPath.matches(path) && paths.put(attr.getValue("Id"), path) == null)
            }
        })
        val shared = mutableListOf<String>()
        parts["xl/sharedStrings.xml"]?.let { bytes ->
            val text = StringBuilder()
            xml(bytes, start = { name, _ -> if (name == "si") text.clear() },
                value = { name, s -> if (name == "t") text.addCell(s) },
                end = { name ->
                    if (name == "si") {
                        require(shared.size < ReviewFiles.MAX_COLUMNS * (ReviewFiles.MAX_ROWS + 1))
                        shared.add(text.toString())
                    }
                })
        }
        var cellBudget = (ReviewFiles.MAX_ROWS + 1) * ReviewFiles.MAX_COLUMNS
        var charBudget = MAX_EXPANDED
        return sheets.map { (title, id) ->
            var rowNumber = 0
            var column = 0
            var type: String? = null
            val text = StringBuilder()
            val grid = mutableListOf<List<String>>()
            val row = mutableListOf<String>()
            xml(parts.getValue(paths.getValue(id)), start = { name, attr ->
                when (name) {
                    "row" -> {
                        val n = attr.getValue("r")?.toInt() ?: (rowNumber + 1)
                        require(n > rowNumber && n <= 1_048_576)
                        rowNumber = n
                        row.clear()
                    }
                    "c" -> {
                        val ref = requireNotNull(cellRef.matchEntire(attr.getValue("r").orEmpty()))
                        require(ref.groupValues[2].toInt() == rowNumber)
                        column = ref.groupValues[1].fold(0) { v, c -> v * 26 + (c - 'A' + 1) } - 1
                        require(column in row.size until ReviewFiles.MAX_COLUMNS && --cellBudget >= 0)
                        type = attr.getValue("t")
                        text.clear()
                    }
                    "f" -> throw IllegalArgumentException("Use a values-only workbook without formulas")
                }
            }, value = { name, s -> if (name == "t" || name == "v") text.addCell(s) },
                end = { name ->
                    if (name == "c") {
                        val value = when (type) {
                            "s" -> shared.getOrNull(text.toString().toInt()) ?: error("Invalid string index")
                            null, "n", "inlineStr", "str", "b", "d" -> text.toString()
                            else -> throw IllegalArgumentException("Unsupported cell value")
                        }
                        charBudget -= value.length
                        require(charBudget >= 0)
                        while (row.size < column) row.add("")
                        row.add(value)
                    }
                    if (name == "row" && rowNumber >= headerRow && row.isNotEmpty()) {
                        require(grid.size <= ReviewFiles.MAX_ROWS)
                        if (grid.isEmpty()) require(rowNumber == headerRow) { "Missing header" }
                        val width = grid.firstOrNull()?.size ?: row.size
                        require(row.size <= width)
                        grid.add(List(width) { row.getOrNull(it).orEmpty() })
                    }
                })
            require(grid.size > 1) { "Check header row and sheet content" }
            ReviewTable(grid.first(), grid.drop(1), ImportReview.Source.XLSX, digest, title, date1904)
        }
    }

    private fun StringBuilder.addCell(s: String) {
        require(length + s.length <= ReviewFiles.MAX_CELL)
        append(s)
    }

    private fun xml(
        bytes: ByteArray, start: (String, Attributes) -> Unit,
        value: (String, String) -> Unit = { _, _ -> }, end: (String) -> Unit = {},
    ) {
        val xml = Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString().removePrefix("\uFEFF")
        require("<!DOCTYPE" !in xml && "<!ENTITY" !in xml) { "External definitions are not supported" }
        val names = ArrayDeque<String>()
        val parser = SAXParserFactory.newInstance().apply { isNamespaceAware = true }.newSAXParser()
        parser.parse(InputSource(StringReader(xml)), object : DefaultHandler() {
            override fun resolveEntity(publicId: String?, systemId: String?): InputSource =
                throw IllegalArgumentException("External content is not supported")
            override fun startElement(uri: String, localName: String, qName: String, attributes: Attributes) {
                require(names.size < 64)
                names.addLast(localName)
                start(localName, attributes)
            }
            override fun characters(ch: CharArray, start: Int, length: Int) {
                if (names.lastOrNull() in setOf("v", "t")) value(names.last(), String(ch, start, length))
            }
            override fun endElement(uri: String, localName: String, qName: String) {
                end(names.removeLast())
            }
        })
    }
}
