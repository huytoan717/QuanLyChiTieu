package com.nhom9.quanlychitieu

import android.view.View
import android.widget.LinearLayout
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.scrollTo
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.*
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nhom9.quanlychitieu.model.SavedTransaction
import com.nhom9.quanlychitieu.model.TransactionType
import com.nhom9.quanlychitieu.ui.transaction.TransactionHistoryActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HistoryFilterUiTest {
    @Test fun selectedFilterIsAccessibleAndSurvivesRecreation() {
        IsolatedTransactionTest().use { fixture ->
            val now = System.currentTimeMillis()
            fixture.seed(
                SavedTransaction("filter-income", 200_000, TransactionType.INCOME, "Lương", "Thu nhập", "Tiền mặt", null, now, false),
                SavedTransaction("filter-expense", 50_000, TransactionType.EXPENSE, "Ăn uống", "Bữa tối", "Tiền mặt", null, now, false)
            )
            ActivityScenario.launch(TransactionHistoryActivity::class.java).use { scenario ->
                fixture.awaitLocalWork()
                onView(withId(R.id.btnFilterIncome)).perform(scrollTo(), click())
                scenario.onActivity {
                    assertEquals(1, it.findViewById<LinearLayout>(R.id.historyListContainer).childCount)
                    assertTrue("TalkBack must know which filter is selected", it.findViewById<View>(R.id.btnFilterIncome).isSelected)
                    assertFalse(it.findViewById<View>(R.id.btnFilterAll).isSelected)
                }
                scenario.recreate()
                fixture.awaitLocalWork()
                onView(withId(R.id.btnFilterIncome)).check(matches(isSelected()))
                onView(withId(R.id.btnFilterTransfer)).perform(scrollTo(), click())
                onView(withId(R.id.txtEmptyHistory)).check(matches(isDisplayed()))
                onView(withId(R.id.btnFilterAll)).perform(scrollTo(), click())
                scenario.onActivity {
                    assertEquals(2, it.findViewById<LinearLayout>(R.id.historyListContainer).childCount)
                }
            }
        }
    }
}
