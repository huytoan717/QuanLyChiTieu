package com.nhom9.quanlychitieu

import android.app.Activity
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.ScrollView
import androidx.core.widget.NestedScrollView
import androidx.appcompat.app.AppCompatDelegate
import androidx.test.core.app.ActivityScenario
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.action.ViewActions.click
import androidx.test.espresso.action.ViewActions.scrollTo
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.isCompletelyDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.nhom9.quanlychitieu.data.AuthRepository
import com.nhom9.quanlychitieu.data.PlanningStore
import com.nhom9.quanlychitieu.data.TransactionExport
import com.nhom9.quanlychitieu.model.Category
import com.nhom9.quanlychitieu.model.SavedTransaction
import com.nhom9.quanlychitieu.model.TransactionType
import com.nhom9.quanlychitieu.ui.main.MainActivity
import com.nhom9.quanlychitieu.ui.budget.BudgetActivity
import com.nhom9.quanlychitieu.ui.report.ReportActivity
import com.nhom9.quanlychitieu.ui.account.AccountActivity
import com.nhom9.quanlychitieu.ui.transaction.AddTransactionActivity
import com.nhom9.quanlychitieu.ui.transaction.TransactionDetailActivity
import com.nhom9.quanlychitieu.ui.transaction.TransactionHistoryActivity
import com.nhom9.quanlychitieu.ui.wallet.WalletActivity
import com.nhom9.quanlychitieu.ui.wallet.EditWalletActivity
import com.nhom9.quanlychitieu.ui.account.CloudBackupActivity
import com.nhom9.quanlychitieu.ui.account.NotificationsActivity
import com.nhom9.quanlychitieu.ui.report.ExportTransactionsActivity
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class FeatureVisualTest {
    @Test fun inspectRealDataScreensInBothThemes() {
        IsolatedTransactionTest().use { fixture ->
            val uid = requireNotNull(AuthRepository.currentUser()?.uid)
            val store = PlanningStore(fixture.context, uid)
            try {
                val now = System.currentTimeMillis()
                fixture.seed(
                    SavedTransaction("income-visual", 2_000_000, TransactionType.INCOME, "Lương", "Thu nhập", "Tiền mặt", null, now, false),
                    SavedTransaction("expense-visual", 200_000, TransactionType.EXPENSE, Category.FOOD.displayName, "Bữa tối", "Tiền mặt", null, now, false)
                )
                store.saveBudget(Category.FOOD, 500_000)
                val goal = store.saveGoal(title = "Quỹ du lịch", targetAmount = 3_000_000, targetDate = "2027-06-01")
                store.adjustGoalSavings(goal.id, 600_000)
                val screens = listOf(MainActivity::class.java, BudgetActivity::class.java, ReportActivity::class.java,
                    AccountActivity::class.java, AddTransactionActivity::class.java, TransactionHistoryActivity::class.java,
                    TransactionDetailActivity::class.java, WalletActivity::class.java, EditWalletActivity::class.java,
                    NotificationsActivity::class.java, CloudBackupActivity::class.java, ExportTransactionsActivity::class.java)
                for (screen in screens) {
                    val intent = if (screen == TransactionDetailActivity::class.java) {
                        TransactionDetailActivity.intent(fixture.context, "expense-visual")
                    } else Intent(fixture.context, screen)
                    if (screen == ExportTransactionsActivity::class.java) intent.putExtra(TransactionExport.ownerExtra, uid)
                    ActivityScenario.launch<Activity>(intent).use { scenario ->
                        fixture.awaitLocalWork()
                        scenario.onActivity { assertFalse(it.isFinishing) }
                        capture(fixture, scenario, screen.simpleName + "-dark", Configuration.UI_MODE_NIGHT_YES)
                        if (screen == BudgetActivity::class.java) captureCaps(fixture, "dark")
                        scenario.onActivity { AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO) }
                        fixture.awaitLocalWork()
                        capture(fixture, scenario, screen.simpleName + "-light", Configuration.UI_MODE_NIGHT_NO)
                        if (screen == BudgetActivity::class.java) captureCaps(fixture, "light")
                        scenario.onActivity { AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_YES) }
                        awaitWindow(scenario, Configuration.UI_MODE_NIGHT_YES)
                    }
                }
            } finally {
                fixture.context.deleteSharedPreferences(PlanningStore.preferencesName(uid))
            }
        }
    }

    private fun awaitWindow(scenario: ActivityScenario<Activity>, nightMode: Int) {
        val deadline = SystemClock.uptimeMillis() + 5_000
        var ready = false
        while (!ready && SystemClock.uptimeMillis() < deadline) {
            scenario.onActivity {
                ready = it.window.decorView.hasWindowFocus() &&
                    it.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == nightMode
            }
            SystemClock.sleep(50)
        }
        assertTrue("The screen must finish recreation and gain window focus", ready)
        // Let the rendered frame and system bars reach the screenshot surface.
        SystemClock.sleep(350)
    }

    private fun capture(fixture: IsolatedTransactionTest, scenario: ActivityScenario<Activity>, name: String, nightMode: Int) {
        awaitWindow(scenario, nightMode)
        scenario.onActivity { scroll(it.window.decorView, View.FOCUS_UP) }
        saveScreenshot(fixture, name)
        scenario.onActivity { scroll(it.window.decorView, View.FOCUS_DOWN) }
        saveScreenshot(fixture, "$name-bottom")
    }

    private fun scroll(view: View, direction: Int): Boolean {
        when (view) {
            is NestedScrollView -> { view.isSmoothScrollingEnabled = false; view.fullScroll(direction); return true }
            is ScrollView -> { view.isSmoothScrollingEnabled = false; view.fullScroll(direction); return true }
            is ViewGroup -> for (index in 0 until view.childCount) {
                if (scroll(view.getChildAt(index), direction)) return true
            }
        }
        return false
    }

    private fun captureCaps(fixture: IsolatedTransactionTest, theme: String) {
        onView(withId(R.id.btnConfigSpendingCaps)).perform(scrollTo(), click())
        onView(withId(R.id.switchSingleCap)).check(matches(isDisplayed()))
        saveScreenshot(fixture, "caps-$theme-top")
        onView(withId(R.id.btnSaveCaps)).perform(scrollTo()).check(matches(isCompletelyDisplayed()))
        saveScreenshot(fixture, "caps-$theme-actions")
        onView(withId(R.id.btnCancelCaps)).perform(click())
    }

    private fun saveScreenshot(fixture: IsolatedTransactionTest, name: String) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        instrumentation.waitForIdleSync()
        SystemClock.sleep(350)
        val bitmap = requireNotNull(instrumentation.uiAutomation.takeScreenshot())
        val directory = File(fixture.context.getExternalFilesDir(null), "remaining-ui").apply { mkdirs() }
        File(directory, "$name.png").outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        bitmap.recycle()
    }
}
