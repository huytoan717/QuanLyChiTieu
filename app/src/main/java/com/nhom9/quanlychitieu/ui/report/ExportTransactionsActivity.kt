package com.nhom9.quanlychitieu.ui.report

import android.app.Application
import android.content.ActivityNotFoundException
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import com.nhom9.quanlychitieu.ui.components.SecureActivity
import androidx.core.view.isVisible
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import com.nhom9.quanlychitieu.R
import com.nhom9.quanlychitieu.data.AccountSession
import com.nhom9.quanlychitieu.data.AuthRepository
import com.nhom9.quanlychitieu.data.TransactionExport
import com.nhom9.quanlychitieu.data.TransactionExportFormat
import com.nhom9.quanlychitieu.data.TransactionRepository
import com.nhom9.quanlychitieu.ui.components.UiChrome
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

class ExportTransactionsActivity : SecureActivity() {
    private val viewModel: ExportTransactionsViewModel by viewModels()
    private val ownerUid by lazy { intent.getStringExtra(TransactionExport.ownerExtra).orEmpty() }
    private val pickers = TransactionExportFormat.entries.associateWith { format ->
        registerForActivityResult(ActivityResultContracts.CreateDocument(format.mimeType)) { uri ->
            viewModel.save(uri, format, ownerUid)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!AccountSession.requireLogin(this)) return
        if (AuthRepository.currentUser()?.uid != ownerUid) {
            finish()
            return
        }
        setContentView(R.layout.layout_report_export)
        UiChrome.setup(this, R.id.reportExportRoot)

        findViewById<View>(R.id.reportExportClose).setOnClickListener { finish() }
        val buttons = mapOf(
            TransactionExportFormat.CSV to findViewById<View>(R.id.reportExportCsv),
            TransactionExportFormat.XLSX to findViewById<View>(R.id.reportExportExcel),
            TransactionExportFormat.PDF to findViewById<View>(R.id.reportExportPdf)
        )
        buttons.forEach { (format, button) -> button.setOnClickListener { chooseFile(format) } }

        val status = findViewById<TextView>(R.id.reportExportStatus)
        val progress = findViewById<View>(R.id.reportExportProgress)
        viewModel.state.observe(this) { export ->
            buttons.values.forEach { it.isEnabled = !export.busy }
            progress.isVisible = export == ExportState.SAVING
            status.isVisible = export.message != 0
            if (export.message != 0) status.setText(export.message)
        }
    }

    private fun chooseFile(format: TransactionExportFormat) {
        if (AuthRepository.currentUser()?.uid != ownerUid) {
            finish()
            return
        }
        viewModel.openPicker()
        val date = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date())
        try {
            pickers.getValue(format).launch("giao-dich-$date.${format.extension}")
        } catch (_: ActivityNotFoundException) {
            viewModel.pickerUnavailable()
        }
    }

    override fun onResume() {
        super.onResume()
        if (!isFinishing && AccountSession.requireLogin(this) && AuthRepository.currentUser()?.uid != ownerUid) {
            finish()
        }
    }
}

internal enum class ExportState(val message: Int = 0, val busy: Boolean = false) {
    READY,
    CHOOSING(busy = true),
    SAVING(R.string.report_export_saving, true),
    SAVED(R.string.report_export_saved),
    CANCELLED(R.string.report_export_cancelled),
    FAILED(R.string.report_export_failed),
    PICKER_UNAVAILABLE(R.string.report_export_picker_unavailable)
}

internal class ExportTransactionsViewModel(application: Application) : AndroidViewModel(application) {
    private val mutableState = MutableLiveData(ExportState.READY)
    val state: LiveData<ExportState> = mutableState
    private val io = Executors.newSingleThreadExecutor()
    private var subscription: AutoCloseable? = null
    private var pendingDocument: Uri? = null
    @Volatile private var active = true

    fun openPicker() {
        mutableState.value = ExportState.CHOOSING
    }

    fun pickerUnavailable() {
        mutableState.value = ExportState.PICKER_UNAVAILABLE
    }

    fun save(uri: Uri?, format: TransactionExportFormat, ownerUid: String) {
        if (uri == null) {
            mutableState.value = ExportState.CANCELLED
            return
        }
        val context = getApplication<Application>()
        mutableState.value = ExportState.SAVING
        val repository = if (sameAccount(ownerUid)) runCatching { TransactionRepository.get(context) }.getOrNull() else null
        if (repository == null) {
            discard(uri)
            return
        }
        pendingDocument = uri
        subscription = repository.observe { snapshot ->
            subscription?.close()
            subscription = null
            pendingDocument = null
            if (snapshot.loadFailed || !sameAccount(ownerUid)) {
                discard(uri)
            } else {
                io.execute {
                    val saved = runCatching {
                        TransactionExport.save(context, uri, format, snapshot) { sameAccount(ownerUid) }
                    }.isSuccess
                    mutableState.postValue(if (saved) ExportState.SAVED else ExportState.FAILED)
                }
            }
        }
    }

    private fun discard(uri: Uri) {
        io.execute {
            TransactionExport.discard(getApplication<Application>(), uri)
            mutableState.postValue(ExportState.FAILED)
        }
    }

    private fun sameAccount(uid: String): Boolean =
        active && AuthRepository.currentUser()?.takeUnless { it.isAnonymous }?.uid == uid

    override fun onCleared() {
        active = false
        subscription?.close()
        pendingDocument?.let(::discard)
        io.shutdown()
        super.onCleared()
    }
}
