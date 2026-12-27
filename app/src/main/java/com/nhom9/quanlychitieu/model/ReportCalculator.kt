package com.nhom9.quanlychitieu.model

import java.math.BigInteger
import java.util.Calendar
import java.util.TimeZone

enum class ReportPeriod { WEEK, MONTH, YEAR }

data class ReportTopExpense(val name: String, val amount: BigInteger)

data class ReportData(
    val period: ReportPeriod,
    val startMillis: Long,
    val endExclusiveMillis: Long,
    val startYear: Int,
    val daysInFirstMonth: Int,
    val incomeBars: List<BigInteger>,
    val expenseBars: List<BigInteger>,
    val expenseGroups: List<BigInteger>,
    val totalIncome: BigInteger,
    val totalExpense: BigInteger,
    val savingsRate: Double?,
    val expenseChange: Double?,
    val topExpense: ReportTopExpense?
)

object ReportCalculator {
    fun calculate(
        transactions: List<SavedTransaction>,
        period: ReportPeriod,
        now: Long = System.currentTimeMillis(),
        zone: TimeZone = TimeZone.getDefault()
    ): ReportData {
        val start = Calendar.getInstance(zone).apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, 12)
            when (period) {
                ReportPeriod.WEEK -> add(Calendar.DAY_OF_MONTH, -weekdayIndex(this))
                ReportPeriod.MONTH -> set(Calendar.DAY_OF_MONTH, 1)
                ReportPeriod.YEAR -> set(Calendar.DAY_OF_YEAR, 1)
            }
        }
        val startMillis = atStartOfDay(start)
        val endMillis = atStartOfDay(shift(start, period, 1))
        val previousStart = atStartOfDay(shift(start, period, -1))
        val monthDays = start.getActualMaximum(Calendar.DAY_OF_MONTH)
        val buckets = when (period) {
            ReportPeriod.WEEK -> 7
            ReportPeriod.MONTH -> (monthDays + 6) / 7
            ReportPeriod.YEAR -> 12
        }
        val incomeBars = MutableList(buckets) { BigInteger.ZERO }
        val expenseBars = MutableList(buckets) { BigInteger.ZERO }
        val groups = MutableList(4) { BigInteger.ZERO }
        val expensesByCategory = mutableMapOf<String, BigInteger>()
        val rowDate = Calendar.getInstance(zone)
        var income = BigInteger.ZERO
        var expense = BigInteger.ZERO
        var previousExpense = BigInteger.ZERO

        for (row in transactions) {
            if (row.type == TransactionType.TRANSFER) continue
            val amount = row.amount.toBigInteger()
            val timestamp = row.occurredAt
            if (timestamp in previousStart until startMillis && row.type == TransactionType.EXPENSE) {
                previousExpense += amount
            }
            if (timestamp !in startMillis until endMillis) continue

            rowDate.timeInMillis = timestamp
            val bucket = when (period) {
                ReportPeriod.WEEK -> weekdayIndex(rowDate)
                ReportPeriod.MONTH -> (rowDate.get(Calendar.DAY_OF_MONTH) - 1) / 7
                ReportPeriod.YEAR -> rowDate.get(Calendar.MONTH)
            }
            if (row.type == TransactionType.INCOME) {
                incomeBars[bucket] += amount
                income += amount
            } else {
                val category = Category.entries.firstOrNull { it.id.equals(row.categoryId, ignoreCase = true) }
                val group = when (category) {
                    Category.FOOD, Category.SHOPPING -> 0
                    Category.TRANSPORT -> 1
                    Category.HOUSING -> 2
                    else -> 3
                }
                val name = category?.takeUnless { it == Category.OTHER }?.displayName
                    ?: row.category.ifBlank { Category.OTHER.displayName }
                groups[group] += amount
                expenseBars[bucket] += amount
                expensesByCategory[name] = expensesByCategory.getOrDefault(name, BigInteger.ZERO) + amount
                expense += amount
            }
        }

        val topExpense = expensesByCategory.entries
            .maxWithOrNull(compareBy<Map.Entry<String, BigInteger>> { it.value }.thenByDescending { it.key })
            ?.let { ReportTopExpense(it.key, it.value) }
        return ReportData(
            period, startMillis, endMillis, start.get(Calendar.YEAR), monthDays,
            incomeBars, expenseBars, groups, income, expense,
            rate(income - expense, income), rate(expense - previousExpense, previousExpense), topExpense
        )
    }

    private fun rate(diff: BigInteger, base: BigInteger): Double? =
        if (base.signum() == 0) null else diff.toDouble() / base.toDouble()

    private fun weekdayIndex(date: Calendar): Int = (date.get(Calendar.DAY_OF_WEEK) + 5) % 7

    private fun atStartOfDay(date: Calendar): Long = (date.clone() as Calendar).run {
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
        timeInMillis
    }

    private fun shift(date: Calendar, period: ReportPeriod, count: Int): Calendar =
        (date.clone() as Calendar).apply {
            when (period) {
                ReportPeriod.WEEK -> add(Calendar.DAY_OF_MONTH, count * 7)
                ReportPeriod.MONTH -> add(Calendar.MONTH, count)
                ReportPeriod.YEAR -> add(Calendar.YEAR, count)
            }
        }
}
