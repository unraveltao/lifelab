package com.unravel.lifelab.nativeapp

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.time.format.DateTimeParseException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Test

class ReviewFilesTest {
    private fun csv(text: String) = ReviewFiles.parse(text.toByteArray(), ImportReview.Source.CSV).single()

    @Test fun memoQuotesAndAmbiguitiesArePreservedForReview() {
        val row = csv("\uFEFFdate,amount,memo\r\n03/04/26,\"1,234\",\"午餐, 路上\"\r\n").rows.single()
        assertEquals(listOf("03/04/26", "1,234", "午餐, 路上"), row)
        assertThrows(DateTimeParseException::class.java) { ReviewDate.ISO.normalized(row[0]) }
        assertThrows(IllegalArgumentException::class.java) { FinanceLedger.parseMinor(row[1], "CNY") }
        assertEquals("2026-04-03", ReviewDate.DAY_FIRST.normalized("03/04/2026"))
        assertEquals("2026-03-04", ReviewDate.MONTH_FIRST.normalized("03/04/2026"))
        assertEquals(" a\r\nb\"c ", csv("memo\n\" a\r\nb\"\"c \"").rows.single().single())
    }

    @Test fun malformedOrExcessInputFailsBeforeReview() {
        for (bad in listOf("a,A\n1,2", "a,b\n1", "a\n\"s", "a\n\"s\"x", "h\n" + "x".repeat(8193))) {
            assertThrows(IllegalArgumentException::class.java) { csv(bad) }
        }
        assertThrows(IllegalArgumentException::class.java) { ReviewFiles.read(ByteArray(9).inputStream(), 8) }
        assertThrows(IOException::class.java) {
            ReviewFiles.parse(byteArrayOf(0xff.toByte()), ImportReview.Source.CSV)
        }
    }

    @Test fun structuredDraftCannotSupplyACommandAndPreservesScale() {
        fun read(text: String) = ReviewFiles.parse(text.toByteArray(), ImportReview.Source.STRUCTURED).single()
        val table = read("""[{"amount":0.10,"memo":"Cafe"},{"amount":500}]""")
        assertEquals(listOf("0.10", "Cafe"), table.rows.first())
        assertEquals(listOf("500", ""), table.rows.last())
        assertThrows(IllegalArgumentException::class.java) { read("""[{"a":1,"a":2}]""") }
        assertThrows(IllegalArgumentException::class.java) { read("""[{"receipt":{"x":1}}]""") }
    }

    private fun book(date1904: Boolean, cell: String): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            fun part(name: String, xml: String) {
                zip.putNextEntry(ZipEntry("xl/$name"))
                zip.write(xml.toByteArray())
                zip.closeEntry()
            }
            part("workbook.xml", """<workbook xmlns:r="urn:rels"><workbookPr date1904="$date1904"/><sheets><sheet name="Ledger" r:id="rId1"/></sheets></workbook>""")
            part("_rels/workbook.xml.rels", """<Relationships><Relationship Id="rId1" Target="worksheets/sheet1.xml"/></Relationships>""")
            part("sharedStrings.xml", """<sst><si><t>date</t></si></sst>""")
            part("worksheets/sheet1.xml", """<worksheet><sheetData><row r="1"><c r="A1" t="s"><v>0</v></c></row><row r="2"><c r="A2">$cell</c></row></sheetData></worksheet>""")
        }
        return out.toByteArray()
    }

    @Test fun bothWorkbookEpochsAndPhantomDay() {
        for (epoch in listOf(false, true)) {
            val table = ReviewFiles.parse(book(epoch, "<v>61</v>"), ImportReview.Source.XLSX).single()
            assertEquals("Ledger", table.sheet)
            assertEquals("date", table.headers.single())
            assertEquals(if (epoch) "1904-03-02" else "1900-03-01",
                ReviewDate.EXCEL.normalized(table.rows.single().single(), table.date1904))
        }
        assertThrows(IllegalArgumentException::class.java) { ReviewDate.EXCEL.normalized("60") }
    }

    @Test fun spreadsheetFormulasAreNeverEvaluated() {
        assertThrows(IllegalArgumentException::class.java) {
            ReviewFiles.parse(book(false, "<f>1+1</f><v>2</v>"), ImportReview.Source.XLSX)
        }
    }
}
