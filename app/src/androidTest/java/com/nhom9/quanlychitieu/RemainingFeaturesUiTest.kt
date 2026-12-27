package com.nhom9.quanlychitieu

import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.UiController
import androidx.test.espresso.ViewAction
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.closeSoftKeyboard
import androidx.test.espresso.action.ViewActions.replaceText
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.RootMatchers.isDialog
import androidx.test.espresso.matcher.ViewMatchers.isAssignableFrom
import androidx.test.espresso.matcher.ViewMatchers.isDescendantOfA
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nhom9.quanlychitieu.data.AuthRepository
import com.nhom9.quanlychitieu.data.PlanningStore
import com.nhom9.quanlychitieu.model.Category
import com.nhom9.quanlychitieu.model.PlanningDate
import com.nhom9.quanlychitieu.model.SavedTransaction
import com.nhom9.quanlychitieu.model.TransactionType
import com.nhom9.quanlychitieu.model.VndAmount
import com.nhom9.quanlychitieu.ui.budget.BudgetActivity
import org.hamcrest.CoreMatchers.allOf
import org.hamcrest.Matcher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RemainingFeaturesUiTest {
    @Test
    fun budgetsAndSavingsCanBeManagedAndPersistAfterReopening() {
        IsolatedTransactionTest().use { fixture ->
            val uid = requireNotNull(AuthRepository.currentUser()).uid
            val plans = PlanningStore(fixture.context, uid)
            val expense = SavedTransaction(
                id = "planning-espresso-expense",
                amount = 125_000,
                type = TransactionType.EXPENSE,
                category = Category.FOOD.displayName,
                note = "Bữa trưa",
                sourceWallet = "Tiền mặt",
                destinationWallet = null,
                occurredAt = System.currentTimeMillis(),
                excludeFromBudget = false,
                categoryId = Category.FOOD.id
            )
            fixture.seed(expense)
            try {
                ActivityScenario.launch(BudgetActivity::class.java).use { scenario ->
                    fixture.awaitLocalWork()
                    scenario.assertRows(budgets = 0, goals = 0)
                    scenario.onActivity { activity ->
                        assertTrue(activity.findViewById<View>(R.id.planningEmptyBudgets).isShown)
                        assertTrue(activity.findViewById<View>(R.id.planningEmptyGoals).isShown)
                    }
                    assertTrue(plans.budgets().isEmpty())
                    assertTrue(plans.savingsGoals().isEmpty())

                    onView(withId(R.id.btnAddBudget)).perform(reveal, click())
                    enter(R.id.planningLimitInput, "500000")
                    dialogButton(android.R.id.button1)
                    assertEquals(Category.FOOD.id, plans.budgets().single().categoryId)
                    assertEquals(500_000L, plans.budgets().single().limitAmount)
                    scenario.onActivity { activity ->
                        assertTrue(activity.textUnder(R.id.planningBudgetList, R.id.planningItemAmount)
                            .contains(VndAmount.format(expense.amount)))
                    }

                    onView(withId(R.id.btnAddSavingsGoal)).perform(reveal, click())
                    enter(R.id.planningGoalTitleInput, "Quỹ học tập")
                    enter(R.id.planningGoalAmountInput, "200000")
                    onView(withId(R.id.planningGoalDate)).inRoot(isDialog()).perform(reveal, click())
                    dialogButton(android.R.id.button1) // Accept the date shown by the system picker.
                    dialogButton(android.R.id.button1)
                    val goal = plans.savingsGoals().single()
                    assertEquals("Quỹ học tập", goal.title)
                    assertEquals(200_000L, goal.targetAmount)
                    assertTrue(PlanningDate.isValid(goal.targetDate))

                    adjust(R.id.planningDeposit, "200000")
                    assertTrue(plans.savingsGoals().single().isCompleted)
                    scenario.onActivity { activity ->
                        assertTrue(activity.textUnder(R.id.planningGoalList, R.id.planningItemStatus)
                            .contains(activity.getString(R.string.planning_goal_completed)))
                    }
                    adjust(R.id.planningWithdraw, "200001")
                    onView(withId(R.id.planningAdjustmentAmount)).inRoot(isDialog())
                        .check(matches(isDisplayed()))
                    assertEquals(200_000L, plans.savingsGoals().single().currentAmount)
                    dialogButton(android.R.id.button2)
                    adjust(R.id.planningWithdraw, "50000")
                    assertEquals(150_000L, plans.savingsGoals().single().currentAmount)
                    assertEquals(listOf(expense), fixture.withStore { it.all() })

                    rowButton(R.id.planningBudgetList, R.id.planningEdit)
                    enter(R.id.planningLimitInput, "750000")
                    dialogButton(android.R.id.button1)
                    rowButton(R.id.planningGoalList, R.id.planningEdit)
                    enter(R.id.planningGoalTitleInput, "Quỹ học tập mới")
                    enter(R.id.planningGoalAmountInput, "300000")
                    dialogButton(android.R.id.button1)

                    scenario.recreate()
                    fixture.awaitLocalWork()
                    scenario.assertRows(budgets = 1, goals = 1)
                    scenario.assertEditedValues()
                }

                ActivityScenario.launch(BudgetActivity::class.java).use { scenario ->
                    fixture.awaitLocalWork()
                    scenario.assertRows(budgets = 1, goals = 1)
                    scenario.assertEditedValues()
                    val goal = plans.savingsGoals().single()
                    assertEquals(150_000L, goal.currentAmount)
                    assertEquals(300_000L, goal.targetAmount)
                    assertEquals(750_000L, plans.budgets().single().limitAmount)

                    rowButton(R.id.planningBudgetList, R.id.planningEdit)
                    dialogButton(android.R.id.button3)
                    onView(withId(android.R.id.message)).inRoot(isDialog()).check(matches(isDisplayed()))
                    assertEquals(1, plans.budgets().size)
                    dialogButton(android.R.id.button2)
                    assertEquals(1, plans.budgets().size)
                    rowButton(R.id.planningBudgetList, R.id.planningEdit)
                    dialogButton(android.R.id.button3)
                    dialogButton(android.R.id.button1)

                    rowButton(R.id.planningGoalList, R.id.planningEdit)
                    dialogButton(android.R.id.button3)
                    onView(withId(android.R.id.message)).inRoot(isDialog()).check(matches(isDisplayed()))
                    assertEquals(1, plans.savingsGoals().size)
                    dialogButton(android.R.id.button1)
                    scenario.assertRows(budgets = 0, goals = 0)
                    assertTrue(plans.budgets().isEmpty())
                    assertTrue(plans.savingsGoals().isEmpty())
                    assertEquals(listOf(expense), fixture.withStore { it.all() })
                }
            } finally {
                fixture.context.deleteSharedPreferences(PlanningStore.preferencesName(uid))
            }
        }
    }

    private fun ActivityScenario<BudgetActivity>.assertRows(budgets: Int, goals: Int) {
        onActivity { activity ->
            assertEquals(budgets, activity.findViewById<ViewGroup>(R.id.planningBudgetList).childCount)
            assertEquals(goals, activity.findViewById<ViewGroup>(R.id.planningGoalList).childCount)
        }
    }

    private fun ActivityScenario<BudgetActivity>.assertEditedValues() {
        onActivity { activity ->
            assertEquals("Quỹ học tập mới", activity.textUnder(R.id.planningGoalList, R.id.planningItemTitle))
            assertTrue(activity.textUnder(R.id.planningGoalList, R.id.planningItemAmount)
                .contains(VndAmount.format(150_000)))
            assertTrue(activity.textUnder(R.id.planningBudgetList, R.id.planningItemAmount)
                .contains(VndAmount.format(750_000)))
        }
    }

    private fun BudgetActivity.textUnder(parent: Int, id: Int): String =
        findViewById<View>(parent).findViewById<TextView>(id).text.toString()

    private fun enter(id: Int, value: String) {
        onView(withId(id)).inRoot(isDialog()).perform(reveal, replaceText(value), closeSoftKeyboard())
            .check(matches(withText(value)))
    }

    private fun dialogButton(id: Int) {
        onView(withId(id)).inRoot(isDialog()).perform(click())
    }

    private fun rowButton(list: Int, id: Int) {
        onView(allOf(withId(id), isDescendantOfA(withId(list)))).perform(reveal, click())
    }

    private fun adjust(button: Int, amount: String) {
        rowButton(R.id.planningGoalList, button)
        enter(R.id.planningAdjustmentAmount, amount)
        dialogButton(android.R.id.button1)
    }

    private val reveal = object : ViewAction {
        override fun getConstraints(): Matcher<View> = isAssignableFrom(View::class.java)

        override fun getDescription(): String = "scroll the control into view"

        override fun perform(controller: UiController, view: View) {
            view.requestRectangleOnScreen(Rect(0, 0, view.width, view.height), true)
            controller.loopMainThreadUntilIdle()
        }
    }
}
