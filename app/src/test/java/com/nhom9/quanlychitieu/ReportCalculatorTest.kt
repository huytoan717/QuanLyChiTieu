package com.nhom9.quanlychitieu

import com.nhom9.quanlychitieu.model.Category
import com.nhom9.quanlychitieu.model.ReportCalculator
import com.nhom9.quanlychitieu.model.ReportPeriod
import com.nhom9.quanlychitieu.model.SavedTransaction
import com.nhom9.quanlychitieu.model.TransactionType
import java.math.BigInteger
import java.util.Calendar
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReportCalculatorTest {
    private val zone = TimeZone.getTimeZone("Asia/Ho_Chi_Minh")

    @Test
    fun weekStartsMondayAndKeepsBothYearsInSameChart() {
        val report = calculate(ReportPeriod.WEEK, date(2026, 1, 1),
            expense(date(2025, 12, 28), 20),
            expense(date(2025, 12, 29), 30),
            expense(date(2026, 1, 4), 10),
            expense(date(2026, 1, 5), 90))

        assertEquals(date(2025, 12, 29), report.startMillis)
        assertEquals(date(2026, 1, 5), report.endExclusiveMillis)
        assertEquals(listOf(30, 0, 0, 0, 0, 0, 10).map { it.toBigInteger() }, report.expenseBars)
        assertEquals(1.0, requireNotNull(report.expenseChange), 0.0)
    }

    @Test
    fun monthsHaveAFinalPartialBucketWhenNeeded() {
        val march = calculate(ReportPeriod.MONTH, date(2026, 3, 18),
            expense(date(2026, 2, 28), 7),
            expense(date(2026, 3, 28), 10),
            expense(date(2026, 3, 29), 20),
            expense(date(2026, 3, 31), 30),
            expense(date(2026, 4, 1), 50))
        val february = calculate(ReportPeriod.MONTH, date(2026, 2, 28), expense(date(2026, 2, 28), 7))
        val leapFebruary = calculate(ReportPeriod.MONTH, date(2024, 2, 29), expense(date(2024, 2, 29), 5))

        assertEquals(listOf(0, 0, 0, 10, 50).map { it.toBigInteger() }, march.expenseBars)
        assertEquals(31, march.daysInFirstMonth)
        assertEquals(4, february.expenseBars.size)
        assertEquals(5.toBigInteger(), leapFebruary.expenseBars.last())
    }

    @Test
    fun yearUsesCurrentJanuaryThroughDecemberAndComparesPreviousYear() {
        val report = calculate(ReportPeriod.YEAR, date(2026, 6, 3),
            expense(date(2025, 12, 31), 40),
            expense(date(2026, 1, 1), 10),
            expense(date(2026, 12, 31), 10),
            expense(date(2027, 1, 1), 50))

        assertEquals(2026, report.startYear)
        assertEquals(12, report.expenseBars.size)
        assertEquals(10.toBigInteger(), report.expenseBars.first())
        assertEquals(10.toBigInteger(), report.expenseBars.last())
        assertEquals(-0.5, requireNotNull(report.expenseChange), 0.0)
    }

    @Test
    fun everyCategoryIsCountedOnceAndTransfersHaveNoEffect() {
        val today = date(2026, 11, 29)
        val expenses = Category.entries.mapIndexed { index, category ->
            expense(today, (index + 1).toLong(), category)
        } + expense(today, 15, Category.OTHER).copy(category = "Thú cưng", categoryId = "custom_pet")
        val rows = expenses + listOf(
            expense(today, 10).copy(type = TransactionType.INCOME),
            expense(today, 1_000).copy(type = TransactionType.TRANSFER)
        )
        val report = calculate(ReportPeriod.MONTH, today, *rows.toTypedArray())

        assertEquals(listOf(5, 2, 3, 41).map { it.toBigInteger() }, report.expenseGroups)
        assertEquals(51.toBigInteger(), report.totalExpense)
        assertEquals(10.toBigInteger(), report.totalIncome)
        assertEquals("Thú cưng", report.topExpense?.name)
        assertEquals(-4.1, requireNotNull(report.savingsRate), 0.0001)
        assertNull(report.expenseChange)
    }

    @Test
    fun totalsRemainExactBeyondMaximumTransactionAmount() {
        val today = date(2026, 11, 29)
        val report = calculate(ReportPeriod.MONTH, today, expense(today, Long.MAX_VALUE), expense(today, 1))

        assertEquals(BigInteger("9223372036854775808"), report.totalExpense)
        assertNull(report.savingsRate)
        assertNull(report.expenseChange)
    }

    private fun calculate(period: ReportPeriod, now: Long, vararg rows: SavedTransaction) =
        ReportCalculator.calculate(rows.toList(), period, now, zone)

    private fun expense(at: Long, amount: Long, category: Category = Category.FOOD) = SavedTransaction(
        id = "$at-$amount", amount = amount, type = TransactionType.EXPENSE,
        category = category.displayName, note = "", sourceWallet = "cash", destinationWallet = null,
        occurredAt = at, excludeFromBudget = true, categoryId = category.id
    )

    private fun date(year: Int, month: Int, day: Int) = Calendar.getInstance(zone).apply {
        clear()
        set(year, month - 1, day)
    }.timeInMillis
}
