package com.nhom9.quanlychitieu

import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.view.View
import android.widget.TextView
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nhom9.quanlychitieu.data.AuthRepository
import com.nhom9.quanlychitieu.data.TransactionExport
import com.nhom9.quanlychitieu.data.TransactionExportFormat
import com.nhom9.quanlychitieu.model.SavedTransaction
import com.nhom9.quanlychitieu.model.TransactionType
import com.nhom9.quanlychitieu.ui.report.ExportState
import com.nhom9.quanlychitieu.ui.report.ExportTransactionsActivity
import com.nhom9.quanlychitieu.ui.report.ExportTransactionsViewModel
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.zip.ZipFile

@RunWith(AndroidJUnit4::class)
class ExportFlowUiTest {
    @Test fun cancelAndSaveEachFormatUpdateStatusAndKeepTransactions() {
        IsolatedTransactionTest().use { fixture ->
            fixture.seed(SavedTransaction("export-ui", 55_000, TransactionType.EXPENSE, "Ăn uống", "Bữa tối",
                "Tiền mặt", null, System.currentTimeMillis(), false))
            val uid = requireNotNull(AuthRepository.currentUser()?.uid)
            val intent = Intent(fixture.context, ExportTransactionsActivity::class.java)
                .putExtra(TransactionExport.ownerExtra, uid)
            ActivityScenario.launch<ExportTransactionsActivity>(intent).use { scenario ->
                lateinit var model: ExportTransactionsViewModel
                scenario.onActivity {
                    model = ViewModelProvider(it)[ExportTransactionsViewModel::class.java]
                    model.openPicker()
                    model.save(null, TransactionExportFormat.CSV, uid)
                    assertEquals(it.getString(R.string.report_export_cancelled), it.findViewById<TextView>(R.id.reportExportStatus).text)
                    assertTrue(it.findViewById<View>(R.id.reportExportCsv).isEnabled)
                }
                for (format in TransactionExportFormat.entries) {
                    val file = File.createTempFile("audit-export-", ".${format.extension}", fixture.context.cacheDir)
                    try {
                        scenario.onActivity { model.save(Uri.fromFile(file), format, uid) }
                        val deadline = SystemClock.uptimeMillis() + 10_000
                        var state: ExportState? = null
                        while (state != ExportState.SAVED && state != ExportState.FAILED && SystemClock.uptimeMillis() < deadline) {
                            fixture.awaitLocalWork()
                            scenario.onActivity { state = model.state.value }
                            SystemClock.sleep(50)
                        }
                        assertEquals("Export $format must finish", ExportState.SAVED, state)
                        assertTrue(file.length() > 0)
                        when (format) {
                            TransactionExportFormat.CSV -> assertTrue(file.readText().contains("Bữa tối"))
                            TransactionExportFormat.XLSX -> ZipFile(file).use { assertNotNull(it.getEntry("xl/worksheets/sheet1.xml")) }
                            TransactionExportFormat.PDF -> assertEquals("%PDF", String(file.readBytes().copyOfRange(0, 4)))
                        }
                        scenario.onActivity {
                            assertEquals(it.getString(R.string.report_export_saved), it.findViewById<TextView>(R.id.reportExportStatus).text)
                            assertTrue(it.findViewById<View>(R.id.reportExportPdf).isEnabled)
                        }
                    } finally { file.delete() }
                }
            }
            assertEquals(1, fixture.withStore { it.all().size })
        }
    }
}
