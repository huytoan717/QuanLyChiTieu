package com.nhom9.quanlychitieu.ui.account

import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.nhom9.quanlychitieu.R
import com.nhom9.quanlychitieu.data.AccountSession
import com.nhom9.quanlychitieu.data.AuthRepository
import com.nhom9.quanlychitieu.data.FinanceRepository
import com.nhom9.quanlychitieu.data.PlanningStore
import com.nhom9.quanlychitieu.data.TransactionRepository
import com.nhom9.quanlychitieu.model.VndAmount
import com.nhom9.quanlychitieu.ui.components.SecureActivity
import com.nhom9.quanlychitieu.ui.components.UiChrome

class NotificationsActivity : SecureActivity() {
    private var observation: AutoCloseable? = null
    private lateinit var body: TextView
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!AccountSession.requireLogin(this)) return
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val padding = (20 * resources.displayMetrics.density).toInt()
            setPadding(padding, padding, padding, padding)
        }
        val scroll = ScrollView(this).apply { id = R.id.notificationRoot; addView(content) }
        setContentView(scroll)
        UiChrome.setup(this, scroll.id)
        content.addView(Button(this).apply { setText(R.string.notifications_back); setOnClickListener { finish() } })
        content.addView(TextView(this).apply { setText(R.string.notifications_title); textSize = 24f })
        body = TextView(this).apply { textSize = 17f; setPadding(0, 24, 0, 24); content.addView(this) }
    }

    override fun onStart() {
        super.onStart()
        if (isFinishing || !AccountSession.requireLogin(this)) return
        observation = TransactionRepository.get(this).observe { snapshot ->
            if (snapshot.loadFailed) { body.setText(R.string.notifications_read_error); return@observe }
            try {
            val messages = mutableListOf<String>()
            val rows = snapshot.transactions
            FinanceRepository.getBudgets(this).forEach { budget ->
                val spent = FinanceRepository.calculateCategoryMonthlySpent(rows, budget.categoryId)
                if (spent.toDouble() >= budget.limitAmount * .8) messages.add(getString(
                    if (spent >= budget.limitAmount) R.string.notifications_budget_over else R.string.notifications_budget_near,
                    budget.categoryName, VndAmount.format(spent), VndAmount.format(budget.limitAmount)))
            }
            val caps = FinanceRepository.getSpendingCaps(this)
            val today = FinanceRepository.calculateTodayExpense(rows)
            if (caps.isDailyCapEnabled && today >= caps.maxDailyCap) messages.add(getString(
                R.string.notifications_daily, VndAmount.format(today), VndAmount.format(caps.maxDailyCap)))
            val uid = AuthRepository.currentUser()?.uid ?: return@observe
            PlanningStore(this, uid).savingsGoals().filter { it.currentAmount >= it.targetAmount }.forEach {
                messages.add(getString(R.string.notifications_goal_done, it.title))
            }
            if (snapshot.syncFailed) messages.add(getString(R.string.notifications_sync_error))
            else if (snapshot.pendingIds.isNotEmpty()) messages.add(resources.getQuantityString(
                R.plurals.notifications_pending, snapshot.pendingIds.size, snapshot.pendingIds.size))
            body.text = if (messages.isEmpty()) getString(R.string.notifications_empty)
                else messages.joinToString("\n\n") { "• $it" }
            } catch (_: Exception) {
                body.setText(R.string.notifications_read_error)
            }
        }
    }
    override fun onStop() {
        observation?.close()
        observation = null
        super.onStop()
    }
}
