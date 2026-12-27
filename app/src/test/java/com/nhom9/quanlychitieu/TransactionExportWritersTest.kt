package com.nhom9.quanlychitieu

import com.nhom9.quanlychitieu.data.TransactionExportRow
import com.nhom9.quanlychitieu.data.TransactionExportWriters
import com.nhom9.quanlychitieu.model.SavedTransaction
import com.nhom9.quanlychitieu.model.TransactionType
import java.io.ByteArrayOutputStream
import java.util.TimeZone
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TransactionExportWritersTest {
    private val zone = TimeZone.getTimeZone("GMT+07:00")
    private val row = TransactionExportRow(
        SavedTransaction(
            id = "id-1", amount = 100_000L, type = TransactionType.TRANSFER,
            category = "Khác", note = "  =SUM(1,2),\"điện\"\nĂn & uống <3>",
            sourceWallet = "a", destinationWallet = "b", occurredAt = 0L,
            excludeFromBudget = true
        ),
        sourceWalletName = "+Ví tiền mặt", destinationWalletName = "Ví ngân hàng"
    )

    @Test
    fun csvUsesUtf8BomAndSafelyQuotesUntrustedCells() {
        val buffer = ByteArrayOutputStream()
        TransactionExportWriters.writeCsv(buffer, listOf(row), zone)
        val csv = buffer.toString(Charsets.UTF_8.name())

        assertTrue(csv.startsWith("\uFEFF"))
        assertTrue(csv.contains("\"07:00:00 01/01/1970 +07:00\""))
        assertTrue(csv.contains(",100000,"))
        assertTrue(csv.contains("\"'  =SUM(1,2),\"\"điện\"\"\nĂn & uống <3>\""))
        assertTrue(csv.contains("\"'+Ví tiền mặt\""))
        assertTrue(csv.endsWith("\r\n"))
    }

    @Test
    fun xlsxContainsWorkbookPackageNumericAmountsAndTextWithoutFormulas() {
        val buffer = ByteArrayOutputStream()
        TransactionExportWriters.writeXlsx(buffer, listOf(row), zone)
        val entries = mutableMapOf<String, ByteArray>()
        ZipInputStream(buffer.toByteArray().inputStream()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                entries[entry.name] = zip.readBytes()
            }
        }
        assertEquals(setOf("[Content_Types].xml", "_rels/.rels", "xl/workbook.xml",
            "xl/_rels/workbook.xml.rels", "xl/worksheets/sheet1.xml"), entries.keys)
        val parser = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        entries.values.forEach { parser.parse(it.inputStream()) }
        val sheet = requireNotNull(entries["xl/worksheets/sheet1.xml"]).toString(Charsets.UTF_8)
        assertTrue(sheet.contains("<v>100000</v>"))
        assertTrue(sheet.contains("=SUM(1,2),\"điện\"\nĂn &amp; uống &lt;3&gt;"))
        assertTrue(sheet.contains("+Ví tiền mặt"))
        assertFalse(sheet.contains("<f>"))
    }
}
