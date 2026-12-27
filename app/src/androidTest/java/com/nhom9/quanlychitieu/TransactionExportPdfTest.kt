package com.nhom9.quanlychitieu

import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.nhom9.quanlychitieu.data.TransactionExportPdf
import com.nhom9.quanlychitieu.data.TransactionExportRow
import com.nhom9.quanlychitieu.model.SavedTransaction
import com.nhom9.quanlychitieu.model.TransactionType
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TransactionExportPdfTest {
    @Test
    fun writesPagesForVietnameseTransactionsAndLongNotes() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File.createTempFile("report-test-", ".pdf", context.cacheDir)
        val transaction = SavedTransaction(
            "pdf-expense", 55_000L, TransactionType.EXPENSE,
            "Ăn uống & Cà phê", "Bữa trưa ở trường\n".repeat(170),
            "cash", null, 1704067200000L, false
        )
        try {
            file.outputStream().use {
                TransactionExportPdf.write(it, listOf(TransactionExportRow(transaction, "Ví tiền mặt", "")))
            }
            val descriptor = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            PdfRenderer(descriptor).use { renderer ->
                assertTrue(renderer.pageCount > 1)
                renderer.openPage(renderer.pageCount - 1).use { page ->
                    val bitmap = Bitmap.createBitmap(page.width, page.height, Bitmap.Config.ARGB_8888)
                    try {
                        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    } finally {
                        bitmap.recycle()
                    }
                }
            }
        } finally {
            file.delete()
        }
    }
}
