package com.nhom9.quanlychitieu.data

import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.graphics.withSave
import com.nhom9.quanlychitieu.model.VndAmount
import java.io.OutputStream
import java.util.Date

internal object TransactionExportPdf {
    fun write(output: OutputStream, rows: List<TransactionExportRow>) {
        val document = PdfDocument()
        try {
            val pages = Pages(document)
            try {
                val dateFormat = TransactionExportWriters.dateFormat()
                if (rows.isEmpty()) pages.write("Chưa có giao dịch.")
                rows.forEach { row ->
                    val tx = row.transaction
                    val details = buildString {
                        val date = dateFormat.format(Date(tx.occurredAt))
                        appendLine("${row.typeName} · ${VndAmount.format(tx.amount)} VNĐ · $date")
                        appendLine("Danh mục: ${tx.category} (${tx.categoryId})")
                        appendLine("Ví nguồn: ${row.sourceWalletName} (${tx.sourceWallet})")
                        tx.destinationWallet?.let { appendLine("Ví đích: ${row.destinationWalletName} ($it)") }
                        appendLine("Mã giao dịch: ${tx.id}")
                        appendLine("Không tính vào ngân sách: ${row.budgetExclusion}")
                        append("Ghi chú: ${tx.note.ifBlank { "—" }}")
                    }
                    pages.write(details)
                }
            } finally {
                pages.finish()
            }
            document.writeTo(output)
        } finally {
            document.close()
        }
    }

    private class Pages(private val document: PdfDocument) {
        private val width = 595
        private val height = 842
        private val margin = 36
        private val bodyBottom = height - 55
        private val bodyTop = 69
        private val title = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 19f
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
        }
        private val body = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            textSize = 11f
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        }
        private var pageNumber = 0
        private var page: PdfDocument.Page? = null
        private var y = bodyTop

        init {
            newPage()
        }

        fun write(value: String) {
            val layout = StaticLayout.Builder.obtain(value, 0, value.length, body, width - 2 * margin)
                .setIncludePad(false)
                .setLineSpacing(2f, 1f)
                .build()
            if (y > bodyTop && layout.height <= bodyBottom - bodyTop && y + layout.height > bodyBottom) {
                newPage()
            }

            var line = 0
            while (line < layout.lineCount) {
                val startY = layout.getLineTop(line)
                val available = bodyBottom - y
                var end = line
                while (end < layout.lineCount && layout.getLineTop(end + 1) - startY <= available) {
                    end++
                }
                if (end == line) {
                    newPage()
                    continue
                }

                val segmentHeight = layout.getLineTop(end) - startY
                val canvas = requireNotNull(page).canvas
                canvas.withSave {
                    clipRect(margin, y, width - margin, y + segmentHeight)
                    translate(margin.toFloat(), (y - startY).toFloat())
                    layout.draw(this)
                }

                y += segmentHeight
                line = end
                if (line < layout.lineCount) newPage()
            }
            y += 14
        }

        private fun newPage() {
            finish()
            pageNumber++
            page = document.startPage(PdfDocument.PageInfo.Builder(width, height, pageNumber).create()).also {
                it.canvas.drawText("Lịch sử giao dịch", margin.toFloat(), 45f, title)
                it.canvas.drawText("Trang $pageNumber", margin.toFloat(), (height - margin).toFloat(), body)
            }
            y = bodyTop
        }

        fun finish() {
            page?.let(document::finishPage)
            page = null
        }
    }
}
