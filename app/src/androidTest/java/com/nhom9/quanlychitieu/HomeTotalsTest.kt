package com.nhom9.quanlychitieu

import android.app.Application
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.nhom9.quanlychitieu.data.AuthRepository
import com.nhom9.quanlychitieu.data.PlanningStore
import com.nhom9.quanlychitieu.model.Category
import com.nhom9.quanlychitieu.model.SavedTransaction
import com.nhom9.quanlychitieu.model.TransactionType
import com.nhom9.quanlychitieu.ui.main.HomeViewModel
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Calendar

@RunWith(AndroidJUnit4::class)
class HomeTotalsTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test fun balancedLargeTransactionsKeepMonthlyTotalsAndDailyChartNonNegative() {
        IsolatedTransactionTest().use { fixture ->
            val now = System.currentTimeMillis()
            val amount = 4_611_686_018_427_387_904L
            repeat(4) { index ->
                fixture.seed(SavedTransaction("large-$index", amount,
                    if (index % 2 == 0) TransactionType.INCOME else TransactionType.EXPENSE,
                    Category.FOOD.displayName, "", "Tiền mặt", null, now, false))
            }
            withHome(fixture) { state ->
                val day = Calendar.getInstance().apply { timeInMillis = now }.get(Calendar.DAY_OF_MONTH) - 1
                assertEquals(0L, state.netBalance)
                assertEquals(Long.MAX_VALUE, state.monthlyExpense)
                assertEquals(Long.MAX_VALUE, state.totalIncome)
                assertEquals(Long.MAX_VALUE, state.incomeByDay[day])
                assertEquals(Long.MAX_VALUE, state.expenseByDay[day])
            }
        }
    }

    @Test fun combinedLargeBudgetLimitsDoNotBecomeZeroRemaining() {
        IsolatedTransactionTest().use { fixture ->
            val uid = requireNotNull(AuthRepository.currentUser()).uid
            val plans = PlanningStore(fixture.context, uid)
            try {
                plans.saveBudget(Category.FOOD, Long.MAX_VALUE)
                plans.saveBudget(Category.TRANSPORT, Long.MAX_VALUE)
                withHome(fixture) { state -> assertEquals(Long.MAX_VALUE, state.remainingLimit) }
            } finally {
                fixture.context.deleteSharedPreferences(PlanningStore.preferencesName(uid))
            }
        }
    }

    private fun withHome(fixture: IsolatedTransactionTest, check: (HomeViewModel.HomeState) -> Unit) {
        val store = ViewModelStore()
        lateinit var model: HomeViewModel
        try {
            instrumentation.runOnMainSync {
                val application = ApplicationProvider.getApplicationContext<Application>()
                model = ViewModelProvider(store, ViewModelProvider.AndroidViewModelFactory.getInstance(application))[
                    HomeViewModel::class.java
                ]
                model.loadData()
            }
            fixture.awaitLocalWork()
            instrumentation.runOnMainSync { check(requireNotNull(model.state.value)) }
        } finally {
            instrumentation.runOnMainSync { store.clear() }
        }
    }
}
