package com.nhom9.quanlychitieu

import com.nhom9.quanlychitieu.model.Budget
import com.nhom9.quanlychitieu.model.BudgetOverview
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.GregorianCalendar

class BudgetOverviewTest {
    @Test
    fun emptyStateHasNoIllustrativeAmounts() {
        val overview = BudgetOverview.calculate(emptyList()) { error("No budget set") }
        assertEquals(0L, overview.totalLimit)
        assertEquals(0L, overview.totalSpent)
        assertEquals(0L, overview.remaining)
        assertEquals(0L, overview.dailyAllowance)
        assertTrue(overview.budgets.isEmpty())
    }

    @Test
    fun overspendingCannotProduceNegativeRemainingAllowance() {
        val today = GregorianCalendar(2028, 1, 27)
        val overview = BudgetOverview.calculate(listOf(Budget(limitAmount = 100)), today) { 150 }
        assertEquals(3, overview.remainingDays)
        assertEquals(150L, overview.totalSpent)
        assertEquals(150, overview.percentSpent)
        assertEquals(0L, overview.dailyAllowance)
    }
}
