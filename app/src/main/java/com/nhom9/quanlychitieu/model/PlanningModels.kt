package com.nhom9.quanlychitieu.model

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

data class MonthlyContribution(val amount: Long, val dayOfMonth: Int) {
    init {
        require(amount > 0 && dayOfMonth in 1..31)
    }
}

data class BudgetOverview(
    val budgets: List<Budget> = emptyList(),
    val totalLimit: Long = 0L,
    val totalSpent: Long = 0L,
    val remaining: Long = 0L,
    val remainingDays: Int = 0,
    val dailyAllowance: Long = 0L
) {
    val percentSpent: Int
        get() = spendingPercent(totalSpent, totalLimit)

    companion object {
        fun calculate(
            budgets: List<Budget>,
            today: Calendar = Calendar.getInstance(),
            spentForCategory: (String) -> Long
        ): BudgetOverview {
            val current = budgets.map { it.copy(spentAmount = spentForCategory(it.categoryId)) }
            val limit = current.fold(0L) { total, budget -> addAmount(total, budget.limitAmount) }
            val spent = current.fold(0L) { total, budget -> addAmount(total, budget.spentAmount) }
            val remaining = (limit - spent).coerceAtLeast(0L)
            val days = today.getActualMaximum(Calendar.DAY_OF_MONTH) - today.get(Calendar.DAY_OF_MONTH) + 1
            return BudgetOverview(current, limit, spent, remaining, days, remaining / days)
        }

        fun spendingPercent(spent: Long, limit: Long): Int =
            if (limit > 0L) ((spent.toDouble() / limit) * 100).toInt() else 0

        private fun addAmount(total: Long, amount: Long): Long =
            if (total > Long.MAX_VALUE - amount) Long.MAX_VALUE else total + amount
    }
}

object PlanningDate {
    private val datePattern = Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}")

    fun isValid(date: String): Boolean = datePattern.matches(date) && runCatching {
        SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).apply { isLenient = false }.parse(date)
    }.getOrNull() != null
}
