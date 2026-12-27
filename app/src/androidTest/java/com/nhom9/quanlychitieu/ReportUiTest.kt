package com.nhom9.quanlychitieu

import android.view.View
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nhom9.quanlychitieu.model.Category
import com.nhom9.quanlychitieu.model.SavedTransaction
import com.nhom9.quanlychitieu.model.TransactionType
import com.nhom9.quanlychitieu.model.VndAmount
import com.nhom9.quanlychitieu.ui.report.ReportActivity
import java.util.Calendar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReportUiTest {
    @Test
    fun reportShowsRealExpensesAndRetainsPeriodAfterRecreation() {
        IsolatedTransactionTest().use { fixture ->
            val now = System.currentTimeMillis()
            val priorMonth = Calendar.getInstance().apply {
                timeInMillis = now
                add(Calendar.MONTH, -1)
            }.timeInMillis
            fixture.seed(
                transaction("current-expense", 12_000L, TransactionType.EXPENSE, now),
                transaction("current-income", 10_000L, TransactionType.INCOME, now),
                transaction("previous-expense", 6_000L, TransactionType.EXPENSE, priorMonth)
            )

            ActivityScenario.launch(ReportActivity::class.java).use { scenario ->
                fixture.awaitLocalWork()
                scenario.onActivity { activity ->
                    assertSelected(activity, R.id.btnReportMonth)
                    val currentExpense = activity.getString(R.string.report_display_amount, VndAmount.format(12_000))
                    assertEquals(currentExpense, activity.findViewById<TextView>(R.id.txtReportTotalAmount).text.toString())
                    val savings = activity.findViewById<TextView>(R.id.txtReportSavingsRate).text.toString()
                    assertTrue(savings.contains("20") && savings.any { it == '-' || it == '−' })
                    assertTrue(activity.findViewById<View>(R.id.btnShare).isEnabled)
                    activity.findViewById<View>(R.id.btnReportWeek).performClick()
                    assertSelected(activity, R.id.btnReportWeek)
                    activity.findViewById<View>(R.id.btnReportYear).performClick()
                    assertSelected(activity, R.id.btnReportYear)
                }
                scenario.recreate()
                fixture.awaitLocalWork()
                scenario.onActivity { activity ->
                    assertSelected(activity, R.id.btnReportYear)
                    val year = Calendar.getInstance().get(Calendar.YEAR).toString()
                    assertTrue(activity.findViewById<TextView>(R.id.txtBarChartSubtitle).text.contains(year))
                }
            }
        }
    }

    private fun assertSelected(activity: ReportActivity, id: Int) {
        assertTrue(activity.findViewById<View>(id).isSelected)
    }

    private fun transaction(id: String, amount: Long, type: TransactionType, at: Long) = SavedTransaction(
        id, amount, type, Category.HEALTH.displayName, "", "cash", null, at, false
    )
}
