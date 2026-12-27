package com.nhom9.quanlychitieu

import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nhom9.quanlychitieu.data.AuthRepository
import com.nhom9.quanlychitieu.data.PlanningStore
import com.nhom9.quanlychitieu.ui.account.NotificationsActivity
import org.hamcrest.Matchers.containsString
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NotificationsUiTest {
    @Test fun returningToNotificationsRefreshesPlansWithoutTransactionChanges() {
        IsolatedTransactionTest().use { fixture ->
            val uid = requireNotNull(AuthRepository.currentUser()).uid
            val plans = PlanningStore(fixture.context, uid)
            val title = "Quỹ học tập"
            try {
                val goal = plans.saveGoal(title, 200_000L, "2030-01-01")
                ActivityScenario.launch(NotificationsActivity::class.java).use { scenario ->
                    fixture.awaitLocalWork()
                    onView(withText(R.string.notifications_empty)).check(matches(isDisplayed()))

                    scenario.moveToState(Lifecycle.State.CREATED)
                    plans.adjustGoalSavings(goal.id, goal.targetAmount)
                    scenario.moveToState(Lifecycle.State.RESUMED)
                    fixture.awaitLocalWork()

                    onView(withText(containsString(title))).check(matches(isDisplayed()))
                    fixture.withStore { assertTrue("No transaction update should be needed", it.all().isEmpty()) }
                }
            } finally {
                fixture.context.deleteSharedPreferences(PlanningStore.preferencesName(uid))
            }
        }
    }
}
