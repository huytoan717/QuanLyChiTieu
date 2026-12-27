package com.nhom9.quanlychitieu.data

import com.nhom9.quanlychitieu.model.SavedTransaction
import com.nhom9.quanlychitieu.model.TransactionType
import java.io.OutputStream
import java.io.Writer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

internal data class TransactionExportRow(
    val transaction: SavedTransaction,
    val sourceWalletName: String,
    val destinationWalletName: String
) {
    val typeName: String get() = when (transaction.type) {
        TransactionType.EXPENSE -> "Chi tiêu"
        TransactionType.INCOME -> "Thu nhập"
        TransactionType.TRANSFER -> "Chuyển ví"
    }
    val budgetExclusion: String get() = if (transaction.excludeFromBudget) "Có" else "Không"

    fun cells(dateFormat: SimpleDateFormat): List<Any> = with(transaction) {
        listOf(
            id, dateFormat.format(Date(occurredAt)), occurredAt, typeName, type.name, amount,
            category, categoryId, sourceWalletName, sourceWallet, destinationWalletName,
            destinationWallet.orEmpty(), note, budgetExclusion
        )
    }
}

internal object TransactionExportWriters {
    private val headers = listOf(
        "Mã giao dịch", "Ngày giờ", "Thời điểm (ms Unix)", "Loại giao dịch", "Mã loại",
        "Số tiền (VNĐ)", "Danh mục", "Mã danh mục", "Ví nguồn", "Mã ví nguồn",
        "Ví đích", "Mã ví đích", "Ghi chú", "Không tính vào ngân sách"
    )

    private const val rowsPerSheet = 1_048_575
    private const val sheetXml = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
    private const val packageRels = "http://schemas.openxmlformats.org/package/2006/relationships"
    private const val documentRels = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
    private const val spreadsheetType = "application/vnd.openxmlformats-officedocument.spreadsheetml"
    private val escapedCellToken = Regex("_x[0-9a-fA-F]{4}_")

    fun writeCsv(output: OutputStream, rows: List<TransactionExportRow>, zone: TimeZone = TimeZone.getDefault()) {
        val dateFormat = dateFormat(zone)
        val writer = output.bufferedWriter(Charsets.UTF_8)
        writer.write("\uFEFF")
        writeCsvRow(writer, headers)
        rows.forEach { writeCsvRow(writer, it.cells(dateFormat)) }
        writer.flush()
    }

    fun writeXlsx(output: OutputStream, rows: List<TransactionExportRow>, zone: TimeZone = TimeZone.getDefault()) {
        val dateFormat = dateFormat(zone)
        val sheetCount = maxOf(1, ((rows.size + rowsPerSheet.toLong() - 1) / rowsPerSheet).toInt())
        ZipOutputStream(output).use { zip ->
            zip.part("[Content_Types].xml") { writer ->
                writer.write("""<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
                    <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
                    <Default Extension="xml" ContentType="application/xml"/>
                    <Override PartName="/xl/workbook.xml" ContentType="$spreadsheetType.sheet.main+xml"/>
                """.trimIndent())
                for (sheet in 1..sheetCount) {
                    writer.write("""<Override PartName="/xl/worksheets/sheet$sheet.xml" ContentType="$spreadsheetType.worksheet+xml"/>""")
                }
                writer.write("</Types>")
            }
            zip.part("_rels/.rels") { writer ->
                writer.write("""<Relationships xmlns="$packageRels">
                    <Relationship Id="rId1" Type="$documentRels/officeDocument" Target="xl/workbook.xml"/>
                    </Relationships>
                """.trimIndent())
            }
            zip.part("xl/workbook.xml") { writer ->
                writer.write("""<workbook xmlns="$sheetXml" xmlns:r="$documentRels"><sheets>""")
                for (sheet in 1..sheetCount) {
                    val name = if (sheet == 1) "Giao dịch" else "Giao dịch $sheet"
                    writer.write("""<sheet name="$name" sheetId="$sheet" r:id="rId$sheet"/>""")
                }
                writer.write("</sheets></workbook>")
            }
            zip.part("xl/_rels/workbook.xml.rels") { writer ->
                writer.write("""<Relationships xmlns="$packageRels">""")
                for (sheet in 1..sheetCount) {
                    writer.write("""<Relationship Id="rId$sheet" Type="$documentRels/worksheet" Target="worksheets/sheet$sheet.xml"/>""")
                }
                writer.write("</Relationships>")
            }
            for (sheet in 1..sheetCount) {
                val start = (sheet - 1) * rowsPerSheet
                val end = minOf(rows.size.toLong(), start + rowsPerSheet.toLong()).toInt()
                zip.part("xl/worksheets/sheet$sheet.xml") { writer ->
                    writer.write("""<worksheet xmlns="$sheetXml"><sheetData>""")
                    writeSheetRow(writer, 1, headers)
                    for (index in start until end) {
                        writeSheetRow(writer, index - start + 2, rows[index].cells(dateFormat))
                    }
                    writer.write("</sheetData></worksheet>")
                }
            }
        }
    }

    fun dateFormat(zone: TimeZone = TimeZone.getDefault()) =
        SimpleDateFormat("HH:mm:ss dd/MM/yyyy XXX", Locale.ROOT).apply { timeZone = zone }

    private fun writeCsvRow(writer: Writer, cells: List<Any>) {
        writer.write(cells.joinToString(",") { cell ->
            if (cell is Long) cell.toString() else csvText(cell.toString())
        })
        writer.write("\r\n")
    }

    private fun csvText(value: String): String {
        val formulaPrefix = value.firstOrNull { !it.isWhitespace() && !it.isISOControl() && it != '\uFEFF' }
        val needsPrefix = formulaPrefix in listOf('=', '+', '-', '@', '＝', '＋', '－', '＠') ||
            value.firstOrNull() in listOf('\t', '\r', '\n')
        val text = if (needsPrefix) "'$value" else value
        return "\"" + text.replace("\"", "\"\"") + "\""
    }

    private fun writeSheetRow(writer: Writer, number: Int, cells: List<Any>) {
        writer.write("""<row r="$number">""")
        cells.forEachIndexed { index, cell ->
            val address = "${'A' + index}$number"
            if (cell is Long) {
                writer.write("""<c r="$address"><v>$cell</v></c>""")
            } else {
                val text = xmlText(cell.toString())
                writer.write("""<c r="$address" t="inlineStr"><is><t xml:space="preserve">$text</t></is></c>""")
            }
        }
        writer.write("</row>")
    }

    private fun xmlText(value: String): String {
        val literalText = escapedCellToken.replace(value) { "_x005F_${it.value.substring(1)}" }
        return buildString {
            literalText.forEach { char ->
                when (char) {
                    '&' -> append("&amp;")
                    '<' -> append("&lt;")
                    '>' -> append("&gt;")
                    in '\u0000'..'\u0008', '\u000B', '\u000C', in '\u000D'..'\u001F', '\uFFFE', '\uFFFF' ->
                        append("_x${char.code.toString(16).padStart(4, '0')}_")
                    else -> append(char)
                }
            }
        }
    }

    private fun ZipOutputStream.part(name: String, write: (Writer) -> Unit) {
        putNextEntry(ZipEntry(name))
        val writer = bufferedWriter(Charsets.UTF_8)
        writer.write("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>""")
        write(writer)
        writer.flush()
        closeEntry()
    }
}
