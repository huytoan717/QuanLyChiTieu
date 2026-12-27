package com.nhom9.quanlychitieu.ui.main

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import com.nhom9.quanlychitieu.data.FinanceRepository
import com.nhom9.quanlychitieu.data.TransactionRepository
import com.nhom9.quanlychitieu.model.Category
import com.nhom9.quanlychitieu.model.SavedTransaction
import com.nhom9.quanlychitieu.model.Wallet
import com.nhom9.quanlychitieu.model.WalletBalance
import com.nhom9.quanlychitieu.data.TransactionSnapshot
import java.util.Calendar

class HomeViewModel(application: Application) : AndroidViewModel(application) {

    data class HomeState(
        val recentTransactions: List<SavedTransaction> = emptyList(),
        val wallets: List<Wallet> = emptyList(),
        val netBalance: Long = 0L,
        val monthlyExpense: Long = 0L,
        val totalIncome: Long = 0L,
        val remainingLimit: Long = 0L,
        val hasBudgets: Boolean = false,
        val incomeByDay: List<Long> = emptyList(),
        val expenseByDay: List<Long> = emptyList(),
        val transportSpent: Long = 0L,
        val transportPercent: Int = 0,
        val digitalSpent: Long = 0L,
        val digitalPercent: Int = 0,
        val rentSpent: Long = 0L,
        val rentPercent: Int = 0,
        val gameSpent: Long = 0L,
        val gamePercent: Int = 0,
        val pendingCount: Int = 0,
        val syncFailed: Boolean = false,
        val loadFailed: Boolean = false,
        val isLoading: Boolean = false
    )

    private val _state = MutableLiveData(HomeState())
    val state: LiveData<HomeState> = _state

    private var subscription: AutoCloseable? = null
    private var budgetSubscription: AutoCloseable? = null
    private var latestSnapshot: TransactionSnapshot? = null

    fun loadData() {
        if (subscription != null) {
            latestSnapshot?.let(::render)
            return
        }
        _state.value = _state.value?.copy(isLoading = true)
        val context = getApplication<Application>().applicationContext

        budgetSubscription = runCatching {
            FinanceRepository.listenToBudgets(context) { latestSnapshot?.let(::render) }
        }.getOrNull()
        subscription = TransactionRepository.get(context).observe { snapshot ->
            latestSnapshot = snapshot
            render(snapshot)
        }
    }

    private fun render(snapshot: TransactionSnapshot) {
            if (snapshot.loadFailed) {
                _state.value = _state.value?.copy(loadFailed = true, isLoading = false)
                return
            }
            val transactions = snapshot.transactions
            val net = WalletBalance.total(snapshot.wallets)
            val now = Calendar.getInstance()
            val date = Calendar.getInstance()
            val monthRows = transactions.filter {
                date.timeInMillis = it.occurredAt
                date.get(Calendar.YEAR) == now.get(Calendar.YEAR) && date.get(Calendar.MONTH) == now.get(Calendar.MONTH)
            }
            val monthlyExp = FinanceRepository.calculateTotalExpense(monthRows)
            val inc = FinanceRepository.calculateTotalIncome(monthRows)
            val budgets = runCatching { FinanceRepository.getBudgets(getApplication()) }.getOrElse {
                _state.value = _state.value?.copy(loadFailed = true, isLoading = false)
                return
            }
            val totalLimit = FinanceRepository.sumAmounts(budgets) { it.limitAmount }
            val budgetSpent = FinanceRepository.sumAmounts(budgets) {
                FinanceRepository.calculateCategoryMonthlySpent(transactions, it.categoryId)
            }
            val remaining = (totalLimit - budgetSpent).coerceAtLeast(0L)
            val incomeDays = MutableList(now.getActualMaximum(Calendar.DAY_OF_MONTH)) { 0L }
            val expenseDays = MutableList(incomeDays.size) { 0L }
            monthRows.groupBy {
                date.timeInMillis = it.occurredAt
                date.get(Calendar.DAY_OF_MONTH) - 1
            }.forEach { (index, rows) ->
                incomeDays[index] = FinanceRepository.calculateTotalIncome(rows)
                expenseDays[index] = FinanceRepository.calculateTotalExpense(rows)
            }
            val recent = transactions.take(3)

            // Dynamic category calculations using unique Category IDs
            val transport = FinanceRepository.calculateCategoryMonthlySpent(transactions, Category.TRANSPORT.id)
            val digital = FinanceRepository.calculateCategoryMonthlySpent(transactions, Category.FOOD.id)
            val rent = FinanceRepository.calculateCategoryMonthlySpent(transactions, Category.HOUSING.id)
            val game = FinanceRepository.calculateCategoryMonthlySpent(transactions, Category.SHOPPING.id)

            val totalCatSum = FinanceRepository.calculateCurrentMonthExpense(transactions).coerceAtLeast(1L)
            val transP = ((transport.toDouble() / totalCatSum) * 100).toInt().coerceIn(0, 100)
            val digiP = ((digital.toDouble() / totalCatSum) * 100).toInt().coerceIn(0, 100)
            val rentP = ((rent.toDouble() / totalCatSum) * 100).toInt().coerceIn(0, 100)
            val gameP = ((game.toDouble() / totalCatSum) * 100).toInt().coerceIn(0, 100)

            _state.postValue(
                HomeState(
                    recentTransactions = recent,
                    wallets = snapshot.wallets,
                    netBalance = net,
                    monthlyExpense = monthlyExp,
                    totalIncome = inc,
                    remainingLimit = remaining,
                    hasBudgets = budgets.isNotEmpty(),
                    incomeByDay = incomeDays,
                    expenseByDay = expenseDays,
                    transportSpent = transport,
                    transportPercent = transP,
                    digitalSpent = digital,
                    digitalPercent = digiP,
                    rentSpent = rent,
                    rentPercent = rentP,
                    gameSpent = game,
                    gamePercent = gameP,
                    pendingCount = snapshot.pendingIds.size,
                    syncFailed = snapshot.syncFailed,
                    loadFailed = false,
                    isLoading = false
                )
            )
    }
    fun retry() = TransactionRepository.get(getApplication()).retrySync()

    override fun onCleared() {
        subscription?.close()
        budgetSubscription?.close()
        super.onCleared()
    }
}
