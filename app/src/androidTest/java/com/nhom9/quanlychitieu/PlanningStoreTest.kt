package com.nhom9.quanlychitieu

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nhom9.quanlychitieu.data.PlanningStore
import com.nhom9.quanlychitieu.model.Category
import com.nhom9.quanlychitieu.model.MonthlyContribution
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Calendar
import java.util.GregorianCalendar
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class PlanningStoreTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val uid = "planning-test-${UUID.randomUUID()}"
    private val otherUid = "planning-test-${UUID.randomUUID()}"
    private val store = PlanningStore(context, uid)

    @After
    fun removeTestPlans() {
        context.deleteSharedPreferences(PlanningStore.preferencesName(uid))
        context.deleteSharedPreferences(PlanningStore.preferencesName(otherUid))
    }

    @Test
    fun eachCategoryHasAtMostOneMonthlyBudgetAndEditsSurviveReopening() {
        val budget = store.saveBudget(Category.FOOD, 1_000_000)
        assertThrows(IllegalArgumentException::class.java) { store.saveBudget(Category.FOOD, 100) }
        assertThrows(IllegalArgumentException::class.java) { store.saveBudget(Category.EDUCATION, 0) }
        val edited = store.saveBudget(Category.EDUCATION, 2_000_000, budget.id)

        val reopened = PlanningStore(context, uid)
        assertEquals(listOf(edited), reopened.budgets())
        reopened.deleteBudget(edited.id)
        assertTrue(store.budgets().isEmpty())
    }

    @Test
    fun editsPreserveSavingsAndWithdrawalsCannotGoBelowZero() {
        assertThrows(IllegalArgumentException::class.java) { store.saveGoal("Du lịch", 1_000, "2027-02-29") }
        val goal = store.saveGoal("Du lịch", 1_000, "2027-12-01")
        store.adjustGoalSavings(goal.id, 450)
        assertThrows(IllegalArgumentException::class.java) { store.adjustGoalSavings(goal.id, 0) }
        assertThrows(IllegalArgumentException::class.java) { store.adjustGoalSavings(goal.id, 451, withdraw = true) }
        val edited = store.saveGoal("Kỳ nghỉ", 500, "2027-11-15", goalId = goal.id)
        assertEquals(450L, edited.currentAmount)
        assertEquals(90, edited.progressPercentage)
        assertFalse(edited.isCompleted)
        store.adjustGoalSavings(goal.id, 50)
        assertTrue(store.savingsGoals().single().isCompleted)
        store.adjustGoalSavings(goal.id, 500, withdraw = true)
        assertEquals(0L, store.savingsGoals().single().currentAmount)
        store.deleteGoal(goal.id)
        assertTrue(store.savingsGoals().isEmpty())
    }

    @Test
    fun missedOccurrencesApplyOnceAcrossReopeningAndMonthEnd() {
        val goal = store.saveGoal("Mục tiêu", 1_000, "2027-12-01", MonthlyContribution(100, 31), today = day(2027, 1, 30))
        assertEquals(0, store.applyDueContributions(day(2027, 1, 30)))
        assertEquals(2, store.applyDueContributions(day(2027, 2, 28)))

        val reopened = PlanningStore(context, uid)
        assertEquals(0, reopened.applyDueContributions(day(2027, 2, 28)))
        assertEquals(200L, reopened.savingsGoals().single().currentAmount)
        reopened.saveGoal("Mục tiêu", 1_000, "2027-12-01", null, goal.id, day(2027, 2, 28))
        reopened.saveGoal("Mục tiêu", 1_000, "2027-12-01", MonthlyContribution(150, 28), goal.id, day(2027, 2, 28))
        assertEquals(0, reopened.applyDueContributions(day(2027, 2, 28)))
        assertEquals(1, reopened.applyDueContributions(day(2027, 3, 28)))
        assertEquals(350L, reopened.savingsGoals().single().currentAmount)
    }

    @Test
    fun backupRoundTripIncludesRecurrenceAndInvalidImportDoesNotReplaceData() {
        store.saveBudget(Category.OTHER, 100)
        store.saveGoal("Mục tiêu", 1_000, "2027-12-01", MonthlyContribution(100, 31), today = day(2027, 1, 30))
        store.applyDueContributions(day(2027, 1, 31))
        val backup = store.exportData()

        val otherAccount = PlanningStore(context, otherUid)
        assertTrue(otherAccount.budgets().isEmpty())
        assertTrue(otherAccount.savingsGoals().isEmpty())
        otherAccount.importData(backup)
        assertEquals(backup, otherAccount.exportData())
        assertEquals(0, otherAccount.applyDueContributions(day(2027, 1, 31)))
        val invalid = backup.replace("\"limitAmount\":100", "\"limitAmount\":0")
        assertThrows(IllegalArgumentException::class.java) { otherAccount.importData(invalid) }
        assertEquals(backup, otherAccount.exportData())
    }

    private fun day(year: Int, month: Int, day: Int): Calendar = GregorianCalendar(year, month - 1, day)
}
