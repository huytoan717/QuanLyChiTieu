package com.nhom9.quanlychitieu

import com.nhom9.quanlychitieu.data.FinanceRepository
import com.nhom9.quanlychitieu.model.SavedTransaction
import com.nhom9.quanlychitieu.model.TransactionType
import com.nhom9.quanlychitieu.model.SpendingCaps
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Calendar

class TransactionTotalsTest {
    private fun expense(id: String, at: Long, excluded: Boolean = false) = SavedTransaction(
        id, 100_000L, TransactionType.EXPENSE, "Ăn uống", "", "Tiền mặt", null, at, excluded)

    @Test fun deletingLastCurrentMonthExpenseDoesNotRestoreOlderSpending() {
        val previousMonth = Calendar.getInstance().apply { add(Calendar.MONTH, -1) }.timeInMillis
        assertEquals(0L, FinanceRepository.calculateCurrentMonthExpense(listOf(expense("old", previousMonth))))
    }

    @Test fun budgetTotalsIgnoreExcludedAndPreviousMonthTransactions() {
        val now = System.currentTimeMillis()
        val previousMonth = Calendar.getInstance().apply { add(Calendar.MONTH, -1) }.timeInMillis
        val rows = listOf(expense("old", previousMonth), expense("excluded", now, true), expense("current", now))
        assertEquals(100_000L, FinanceRepository.calculateCategoryMonthlySpent(rows, "cat_food"))
    }

    @Test fun removingLastExpenseProducesZeroCategoryTotal() {
        assertEquals(0L, FinanceRepository.calculateCategoryMonthlySpent(emptyList(), "cat_food"))
    }

    @Test fun capCheckUsesSelectedTransactionDate() {
        val yesterday = Calendar.getInstance().apply { add(Calendar.DAY_OF_MONTH, -1) }.timeInMillis
        val rows = listOf(expense("today", System.currentTimeMillis()).copy(amount = 900_000L))
        val caps = SpendingCaps(false, 2_000_000L, true, 1_000_000L)
        assertTrue(FinanceRepository.checkCaps(200_000L, rows, caps, yesterday).isAllowed)
        assertFalse(FinanceRepository.checkCaps(200_000L, rows, caps).isAllowed)
    }

    @Test fun expenseTotalsSaturateInsteadOfBecomingNegative() {
        val now = System.currentTimeMillis()
        val rows = listOf(
            expense("first", now).copy(amount = Long.MAX_VALUE),
            expense("second", now).copy(amount = 1L)
        )
        assertEquals(Long.MAX_VALUE, FinanceRepository.calculateTotalExpense(rows))
        assertEquals(Long.MAX_VALUE, FinanceRepository.calculateCurrentMonthExpense(rows))
        assertEquals(Long.MAX_VALUE, FinanceRepository.calculateTodayExpense(rows))
        assertEquals(Long.MAX_VALUE, FinanceRepository.calculateCategoryMonthlySpent(rows, "cat_food"))
    }

    @Test fun incomeTotalSaturatesInsteadOfBecomingNegative() {
        val now = System.currentTimeMillis()
        val rows = listOf(
            expense("first", now).copy(type = TransactionType.INCOME, amount = Long.MAX_VALUE),
            expense("second", now).copy(type = TransactionType.INCOME, amount = 1L)
        )
        assertEquals(Long.MAX_VALUE, FinanceRepository.calculateTotalIncome(rows))
    }

    @Test fun alreadyOverflowingDailyExpenseStillTriggersCapWarning() {
        val now = System.currentTimeMillis()
        val rows = listOf(
            expense("first", now).copy(amount = Long.MAX_VALUE),
            expense("second", now).copy(amount = 1L)
        )
        val caps = SpendingCaps(false, Long.MAX_VALUE, true, 1_000_000L)
        val result = FinanceRepository.checkCaps(1L, rows, caps, now)
        assertFalse(result.isAllowed)
        assertTrue(result.isDailyCapExceeded)
    }

    @Test fun dailyExpenseBeyondLongRangeExceedsMaximumSupportedCap() {
        val now = System.currentTimeMillis()
        val rows = listOf(expense("first", now).copy(amount = Long.MAX_VALUE))
        val caps = SpendingCaps(false, Long.MAX_VALUE, true, Long.MAX_VALUE)
        val result = FinanceRepository.checkCaps(1L, rows, caps, now)
        assertFalse(result.isAllowed)
        assertTrue(result.isDailyCapExceeded)
    }
}
