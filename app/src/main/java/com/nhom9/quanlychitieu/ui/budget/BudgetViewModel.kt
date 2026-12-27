package com.nhom9.quanlychitieu.ui.budget

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import com.nhom9.quanlychitieu.data.AuthRepository
import com.nhom9.quanlychitieu.data.FinanceRepository
import com.nhom9.quanlychitieu.data.PlanningStore
import com.nhom9.quanlychitieu.data.TransactionRepository
import com.nhom9.quanlychitieu.model.Budget
import com.nhom9.quanlychitieu.model.BudgetOverview
import com.nhom9.quanlychitieu.model.Category
import com.nhom9.quanlychitieu.model.MonthlyContribution
import com.nhom9.quanlychitieu.model.SavedTransaction
import com.nhom9.quanlychitieu.model.SavingsGoal
import java.util.Calendar

class BudgetViewModel(application: Application) : AndroidViewModel(application) {
    data class BudgetState(
        val overview: BudgetOverview = BudgetOverview(),
        val savingsGoals: List<SavingsGoal> = emptyList(),
        val spendingAvailable: Boolean = false,
        val plansFailed: Boolean = false,
        val recurrenceFailed: Boolean = false
    )

    private val _state = MutableLiveData(BudgetState())
    val state: LiveData<BudgetState> = _state

    private var uid: String? = null
    private var store: PlanningStore? = null
    private var budgets: List<Budget> = emptyList()
    private var goals: List<SavingsGoal> = emptyList()
    private var transactions: List<SavedTransaction> = emptyList()
    private var spendingAvailable = false
    private var plansFailed = false
    private var recurrenceFailed = false
    private val subscriptions = mutableListOf<AutoCloseable>()

    fun loadData() {
        val currentUid = signedInUid() ?: return
        val context = getApplication<Application>()
        if (uid != currentUid) {
            closeSubscriptions()
            uid = currentUid
            budgets = emptyList()
            goals = emptyList()
            transactions = emptyList()
            spendingAvailable = false
            store = PlanningStore(context, currentUid)
            runCatching {
                subscriptions += FinanceRepository.listenToBudgets(context) {
                    budgets = it
                    publish()
                }
                subscriptions += FinanceRepository.listenToSavingsGoals(context) {
                    goals = it
                    publish()
                }
            }
            subscriptions += TransactionRepository.get(context).observe { snapshot ->
                if (signedInUid() != currentUid) return@observe
                spendingAvailable = !snapshot.loadFailed
                transactions = snapshot.transactions
                publish()
            }
        }
        recurrenceFailed = runCatching { requireStore().applyDueContributions() }.isFailure
        refresh()
    }

    fun refresh() {
        plansFailed = runCatching {
            val currentStore = requireStore()
            budgets = currentStore.budgets()
            goals = currentStore.savingsGoals()
        }.isFailure
        if (plansFailed) {
            budgets = emptyList()
            goals = emptyList()
        }
        publish()
    }

    fun saveBudget(category: Category, amount: Long, budgetId: String?): Result<Budget> =
        update { saveBudget(category, amount, budgetId) }

    fun deleteBudget(id: String): Result<Unit> = update { deleteBudget(id) }

    fun saveGoal(
        title: String, amount: Long, date: String, contribution: MonthlyContribution?, goalId: String?
    ): Result<SavingsGoal> = update { saveGoal(title, amount, date, contribution, goalId) }

    fun adjustGoal(id: String, amount: Long, withdraw: Boolean): Result<SavingsGoal> =
        update { adjustGoalSavings(id, amount, withdraw) }

    fun deleteGoal(id: String): Result<Unit> = update { deleteGoal(id) }

    private fun <T> update(action: PlanningStore.() -> T): Result<T> =
        runCatching { requireStore().action() }.onSuccess { refresh() }

    private fun requireStore(): PlanningStore {
        check(uid == signedInUid())
        return checkNotNull(store)
    }

    private fun signedInUid(): String? = AuthRepository.currentUser()?.takeUnless { it.isAnonymous }?.uid

    private fun publish() {
        val today = Calendar.getInstance()
        val overview = BudgetOverview.calculate(budgets, today) { categoryId ->
            FinanceRepository.calculateCategoryMonthlySpent(transactions, categoryId, today)
        }
        _state.value = BudgetState(overview, goals, spendingAvailable, plansFailed, recurrenceFailed)
    }

    private fun closeSubscriptions() {
        subscriptions.forEach { it.close() }
        subscriptions.clear()
    }

    override fun onCleared() {
        closeSubscriptions()
        super.onCleared()
    }
}
