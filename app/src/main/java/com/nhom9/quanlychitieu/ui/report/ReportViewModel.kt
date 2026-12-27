package com.nhom9.quanlychitieu.ui.report

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.SavedStateHandle
import com.nhom9.quanlychitieu.data.AuthRepository
import com.nhom9.quanlychitieu.data.TransactionRepository
import com.nhom9.quanlychitieu.model.ReportCalculator
import com.nhom9.quanlychitieu.model.ReportData
import com.nhom9.quanlychitieu.model.ReportPeriod
import com.nhom9.quanlychitieu.model.SavedTransaction

class ReportViewModel(
    application: Application,
    private val savedStateHandle: SavedStateHandle
) : AndroidViewModel(application) {
    data class ReportState(val period: ReportPeriod, val data: ReportData? = null, val loadFailed: Boolean = false)

    private var selectedPeriod: ReportPeriod = savedStateHandle[periodKey] ?: ReportPeriod.MONTH
    private val mutableState = MutableLiveData(ReportState(selectedPeriod))
    val state: LiveData<ReportState> = mutableState

    private var uid: String? = null
    private var subscription: AutoCloseable? = null
    private var transactions: List<SavedTransaction>? = null
    private var loadFailed = false

    fun refresh() {
        val current = currentUid()
        if (current != uid) {
            subscription?.close()
            subscription = null
            uid = current
            transactions = null
            loadFailed = false
        }
        if (current != null && (subscription == null || loadFailed)) {
            subscription?.close()
            val repository = runCatching { TransactionRepository.get(getApplication()) }.getOrNull()
            loadFailed = repository == null
            subscription = repository?.observe { snapshot ->
                if (uid != current || currentUid() != current) return@observe
                transactions = snapshot.transactions.takeUnless { snapshot.loadFailed }
                loadFailed = snapshot.loadFailed
                update()
            }
        }
        update()
    }

    fun selectPeriod(period: ReportPeriod) {
        selectedPeriod = period
        savedStateHandle[periodKey] = period
        refresh()
    }

    private fun update() {
        val data = transactions?.let { ReportCalculator.calculate(it, selectedPeriod) }
        mutableState.value = ReportState(selectedPeriod, data, loadFailed)
    }

    private fun currentUid(): String? = AuthRepository.currentUser()?.takeUnless { it.isAnonymous }?.uid

    override fun onCleared() {
        subscription?.close()
        super.onCleared()
    }

    private companion object {
        const val periodKey = "report_period"
    }
}
