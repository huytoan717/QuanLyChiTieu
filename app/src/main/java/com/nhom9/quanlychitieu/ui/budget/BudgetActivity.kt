package com.nhom9.quanlychitieu.ui.budget

import android.app.DatePickerDialog
import android.os.Bundle
import android.view.View
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.viewModels
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.nhom9.quanlychitieu.ui.components.SecureActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.view.isVisible
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.nhom9.quanlychitieu.R
import com.nhom9.quanlychitieu.data.AccountSession
import com.nhom9.quanlychitieu.data.FinanceRepository
import com.nhom9.quanlychitieu.model.Budget
import com.nhom9.quanlychitieu.model.BudgetOverview
import com.nhom9.quanlychitieu.model.Category
import com.nhom9.quanlychitieu.model.MonthlyContribution
import com.nhom9.quanlychitieu.model.SavingsGoal
import com.nhom9.quanlychitieu.model.SpendingCaps
import com.nhom9.quanlychitieu.model.VndAmount
import com.nhom9.quanlychitieu.ui.components.BottomNavHelper
import com.nhom9.quanlychitieu.ui.components.UiChrome
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

class BudgetActivity : SecureActivity() {
    private val viewModel: BudgetViewModel by viewModels()
    private var capsSubscription: AutoCloseable? = null
    private val categoryLabels by lazy { resources.getStringArray(R.array.planning_categories) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!AccountSession.requireLogin(this)) return
        setContentView(R.layout.activity_budget)
        UiChrome.setup(this, R.id.main_budget)
        BottomNavHelper.setup(this, selectedTabIndex = 2)

        findViewById<View>(R.id.btnAddBudget).setOnClickListener { showBudgetForm() }
        findViewById<View>(R.id.btnAddSavingsGoal).setOnClickListener { showGoalForm() }
        findViewById<View>(R.id.btnConfigSpendingCaps).setOnClickListener { showSpendingCapsDialog() }
        capsSubscription = FinanceRepository.listenToSpendingCaps(applicationContext, ::renderCaps)
        viewModel.state.observe(this, ::render)
    }

    override fun onResume() {
        super.onResume()
        if (isFinishing || !AccountSession.requireLogin(this)) return
        BottomNavHelper.setup(this, selectedTabIndex = 2)
        renderCaps(FinanceRepository.getSpendingCaps(applicationContext))
        viewModel.loadData()
    }

    override fun onDestroy() {
        capsSubscription?.close()
        super.onDestroy()
    }

    private fun render(state: BudgetViewModel.BudgetState) {
        val overview = state.overview
        val canShowSpending = state.spendingAvailable || overview.budgets.isEmpty()
        findViewById<TextView>(R.id.txtOverallTotalLimit).text = money(overview.totalLimit)
        findViewById<TextView>(R.id.txtOverallPercentSpent).apply {
            isVisible = canShowSpending
            text = getString(R.string.planning_percent, overview.percentSpent)
        }
        findViewById<ProgressBar>(R.id.progressOverall).progress = overview.percentSpent.coerceIn(0, 100)
        findViewById<TextView>(R.id.txtOverallSpentSummary).text = if (canShowSpending) {
            getString(R.string.planning_total_spent, money(overview.totalSpent))
        } else getString(R.string.planning_spending_unavailable)
        findViewById<TextView>(R.id.txtSafeRemaining).text = if (canShowSpending) money(overview.remaining) else "—"
        findViewById<TextView>(R.id.txtDailyAllowance).apply {
            isVisible = canShowSpending
            text = getString(R.string.planning_daily_allowance, money(overview.dailyAllowance))
        }
        findViewById<TextView>(R.id.txtRemainingDays).text = resources.getQuantityString(
            R.plurals.planning_remaining_days, overview.remainingDays, overview.remainingDays
        )

        findViewById<View>(R.id.planningEmptyBudgets).isVisible = !state.plansFailed && overview.budgets.isEmpty()
        findViewById<View>(R.id.planningEmptyGoals).isVisible = !state.plansFailed && state.savingsGoals.isEmpty()
        findViewById<View>(R.id.btnAddBudget).isEnabled = !state.plansFailed
        findViewById<View>(R.id.btnAddSavingsGoal).isEnabled = !state.plansFailed
        val budgetList = findViewById<LinearLayout>(R.id.planningBudgetList)
        removeMissingRows(budgetList, overview.budgets.map { it.id }.toSet())
        overview.budgets.forEach { renderBudget(budgetList, it, state.spendingAvailable) }
        val goalList = findViewById<LinearLayout>(R.id.planningGoalList)
        removeMissingRows(goalList, state.savingsGoals.map { it.id }.toSet())
        state.savingsGoals.forEach { renderGoal(goalList, it) }
        val message = when {
            state.plansFailed -> R.string.planning_load_failed
            state.recurrenceFailed -> R.string.planning_recurrence_failed
            else -> null
        }
        findViewById<TextView>(R.id.planningBudgetMessage).apply {
            isVisible = message != null
            message?.let(::setText)
        }
    }

    private fun removeMissingRows(list: LinearLayout, ids: Set<String>) {
        for (index in list.childCount - 1 downTo 0) {
            val id = list.getChildAt(index).tag as? String
            if (id == null || id !in ids) list.removeViewAt(index)
        }
    }

    private fun planningRow(list: LinearLayout, id: String): View {
        // Keep the existing buttons so a sync refresh cannot cancel a touch in progress.
        for (index in 0 until list.childCount) {
            val row = list.getChildAt(index)
            if (row.tag == id) return row
        }
        return layoutInflater.inflate(R.layout.layout_budget_plan_item, list, false).also { row ->
            row.tag = id
            list.addView(row)
        }
    }

    private fun renderBudget(list: LinearLayout, budget: Budget, spendingAvailable: Boolean) {
        val row = planningRow(list, budget.id)
        val name = budgetDisplayName(budget)
        row.findViewById<TextView>(R.id.planningItemTitle).text = name
        row.findViewById<TextView>(R.id.planningItemAmount).text = if (spendingAvailable) {
            getString(R.string.planning_budget_amounts, money(budget.spentAmount), money(budget.limitAmount))
        } else getString(R.string.planning_limit_summary, money(budget.limitAmount))
        row.findViewById<ProgressBar>(R.id.planningItemProgress).apply {
            isVisible = spendingAvailable
            progress = budget.progressPercentage
        }
        val percent = BudgetOverview.spendingPercent(budget.spentAmount, budget.limitAmount)
        val status = when {
            budget.spentAmount > budget.limitAmount -> R.string.planning_budget_over
            budget.spentAmount == budget.limitAmount -> R.string.planning_budget_reached
            percent >= 70 -> R.string.planning_budget_close
            else -> R.string.planning_budget_within
        }
        row.findViewById<TextView>(R.id.planningItemStatus).apply {
            isVisible = spendingAvailable
            text = getString(status, percent)
        }
        row.findViewById<View>(R.id.planningEdit).apply {
            contentDescription = getString(R.string.planning_edit_named, name)
            setOnClickListener { showBudgetForm(budget) }
        }
    }

    private fun renderGoal(list: LinearLayout, goal: SavingsGoal) {
        val row = planningRow(list, goal.id)
        row.findViewById<TextView>(R.id.planningItemTitle).text = goal.title
        row.findViewById<TextView>(R.id.planningItemAmount).text = getString(
            R.string.planning_goal_amounts, money(goal.currentAmount), money(goal.targetAmount)
        )
        row.findViewById<ProgressBar>(R.id.planningItemProgress).progress = goal.progressPercentage
        val progress = if (goal.isCompleted) getString(R.string.planning_goal_completed) else {
            getString(R.string.planning_percent, goal.progressPercentage)
        }
        row.findViewById<TextView>(R.id.planningItemStatus).text = if (goal.targetDate.isEmpty()) {
            getString(R.string.planning_status_no_date, progress)
        } else getString(R.string.planning_status_date, progress, displayDate(goal.targetDate))
        row.findViewById<TextView>(R.id.planningItemSchedule).apply {
            isVisible = goal.monthlyContribution != null
            goal.monthlyContribution?.let { contribution ->
                text = getString(R.string.planning_contribution_summary, money(contribution.amount), contribution.dayOfMonth)
            }
        }
        row.findViewById<View>(R.id.planningDeposit).apply {
            isVisible = true
            contentDescription = getString(R.string.planning_deposit_named, goal.title)
            setOnClickListener { showGoalAdjustment(goal, withdraw = false) }
        }
        row.findViewById<View>(R.id.planningWithdraw).apply {
            isVisible = true
            isEnabled = goal.currentAmount > 0
            contentDescription = getString(R.string.planning_withdraw_named, goal.title)
            setOnClickListener { showGoalAdjustment(goal, withdraw = true) }
        }
        row.findViewById<View>(R.id.planningEdit).apply {
            contentDescription = getString(R.string.planning_edit_named, goal.title)
            setOnClickListener { showGoalForm(goal) }
        }
    }

    private fun showBudgetForm(budget: Budget? = null) {
        val inUse = viewModel.state.value?.overview?.budgets.orEmpty()
            .filterNot { it.id == budget?.id }.map { it.categoryId }.toSet()
        val categories = Category.entries.filterNot { it.id in inUse }
        if (categories.isEmpty()) {
            showMessage(R.string.planning_all_categories_used)
            return
        }
        val form = layoutInflater.inflate(R.layout.layout_budget_limits_form, FrameLayout(this), false)
        val selection = form.findViewById<Spinner>(R.id.planningCategory)
        selection.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, categories.map { categoryLabels[it.ordinal] })
            .apply { setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
        val amount = form.findViewById<EditText>(R.id.planningLimitInput)
        budget?.let {
            selection.setSelection(categories.indexOfFirst { category -> category.id == it.categoryId }.coerceAtLeast(0))
            amount.setText(VndAmount.format(it.limitAmount))
        }
        val builder = formDialog(if (budget == null) R.string.planning_add_budget else R.string.planning_edit_budget, form)
        budget?.let {
            builder.setNeutralButton(R.string.planning_delete) { _, _ ->
                confirmDelete(R.string.planning_delete_budget_title, R.string.planning_delete_budget_message, budgetDisplayName(it)) {
                    viewModel.deleteBudget(it.id)
                }
            }
        }
        val dialog = builder.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val limit = readAmount(amount) ?: return@setOnClickListener
            val category = categories[selection.selectedItemPosition]
            if (viewModel.saveBudget(category, limit, budget?.id).isSuccess) dialog.dismiss()
            else showMessage(R.string.planning_save_failed)
        }
    }

    private fun showGoalForm(goal: SavingsGoal? = null) {
        val form = layoutInflater.inflate(R.layout.layout_budget_goal_form, FrameLayout(this), false)
        val title = form.findViewById<EditText>(R.id.planningGoalTitleInput)
        val amount = form.findViewById<EditText>(R.id.planningGoalAmountInput)
        val dateButton = form.findViewById<TextView>(R.id.planningGoalDate)
        val contributionSwitch = form.findViewById<MaterialSwitch>(R.id.planningContributionEnabled)
        val contributionFields = form.findViewById<View>(R.id.planningContributionFields)
        val contributionAmount = form.findViewById<EditText>(R.id.planningContributionAmount)
        val contributionDay = form.findViewById<EditText>(R.id.planningContributionDay)
        var selectedDate = goal?.targetDate.orEmpty()
        goal?.let {
            title.setText(it.title)
            amount.setText(VndAmount.format(it.targetAmount))
        }
        if (selectedDate.isNotEmpty()) dateButton.text = displayDate(selectedDate)
        dateButton.setOnClickListener {
            pickDate(selectedDate) { date ->
                selectedDate = date
                dateButton.text = displayDate(date)
                dateButton.error = null
            }
        }
        goal?.monthlyContribution?.let {
            contributionSwitch.isChecked = true
            contributionFields.isVisible = true
            contributionAmount.setText(VndAmount.format(it.amount))
            contributionDay.setText(String.format(Locale.ROOT, "%d", it.dayOfMonth))
        }
        contributionSwitch.setOnCheckedChangeListener { _, checked -> contributionFields.isVisible = checked }

        val builder = formDialog(if (goal == null) R.string.planning_add_goal else R.string.planning_edit_goal, form)
        goal?.let {
            builder.setNeutralButton(R.string.planning_delete) { _, _ ->
                confirmDelete(R.string.planning_delete_goal_title, R.string.planning_delete_goal_message, it.title) {
                    viewModel.deleteGoal(it.id)
                }
            }
        }
        val dialog = builder.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val name = title.text.toString().trim()
            if (name.isEmpty() || name.length > 120) {
                title.error = getString(R.string.planning_invalid_name)
                return@setOnClickListener
            }
            val target = readAmount(amount) ?: return@setOnClickListener
            if (selectedDate.isEmpty()) {
                dateButton.error = getString(R.string.planning_choose_date)
                dateButton.requestFocus()
                showMessage(R.string.planning_choose_date)
                return@setOnClickListener
            }
            val contribution = if (contributionSwitch.isChecked) {
                val monthlyAmount = readAmount(contributionAmount) ?: return@setOnClickListener
                val day = contributionDay.text.toString().toIntOrNull()
                if (day == null || day !in 1..31) {
                    contributionDay.error = getString(R.string.planning_invalid_day)
                    return@setOnClickListener
                }
                MonthlyContribution(monthlyAmount, day)
            } else null
            if (viewModel.saveGoal(name, target, selectedDate, contribution, goal?.id).isSuccess) dialog.dismiss()
            else showMessage(R.string.planning_save_failed)
        }
    }

    private fun showGoalAdjustment(goal: SavingsGoal, withdraw: Boolean) {
        val form = layoutInflater.inflate(R.layout.layout_budget_amount_form, FrameLayout(this), false)
        val amount = form.findViewById<EditText>(R.id.planningAdjustmentAmount)
        form.findViewById<TextView>(R.id.planningAdjustmentBalance).text =
            getString(R.string.planning_current_savings, goal.title, money(goal.currentAmount))
        val dialog = formDialog(if (withdraw) R.string.planning_withdraw_title else R.string.planning_deposit_title, form).show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val value = readAmount(amount) ?: return@setOnClickListener
            if (withdraw && value > goal.currentAmount) {
                amount.error = getString(R.string.planning_insufficient_savings)
                return@setOnClickListener
            }
            if (viewModel.adjustGoal(goal.id, value, withdraw).isSuccess) dialog.dismiss()
            else showMessage(R.string.planning_save_failed)
        }
    }

    private fun formDialog(title: Int, form: View): MaterialAlertDialogBuilder = MaterialAlertDialogBuilder(this)
        .setTitle(title)
        .setView(form)
        .setNegativeButton(R.string.planning_cancel, null)
        .setPositiveButton(R.string.planning_save, null)

    private fun confirmDelete(title: Int, message: Int, name: String, action: () -> Result<Unit>) {
        MaterialAlertDialogBuilder(this)
            .setTitle(title)
            .setMessage(getString(message, name))
            .setNegativeButton(R.string.planning_cancel, null)
            .setPositiveButton(R.string.planning_delete) { _, _ ->
                if (action().isFailure) showMessage(R.string.planning_delete_failed)
            }
            .show()
    }

    private fun pickDate(current: String, onPicked: (String) -> Unit) {
        val date = Calendar.getInstance()
        if (current.isNotEmpty()) planningDateFormat().parse(current)?.let { date.time = it }
        DatePickerDialog(this, { _, year, month, day ->
            onPicked(String.format(Locale.ROOT, "%04d-%02d-%02d", year, month + 1, day))
        }, date.get(Calendar.YEAR), date.get(Calendar.MONTH), date.get(Calendar.DAY_OF_MONTH)).show()
    }

    private fun planningDateFormat() = SimpleDateFormat("yyyy-MM-dd", Locale.ROOT)

    private fun budgetDisplayName(budget: Budget): String {
        val category = Category.fromId(budget.categoryId)
        return if (budget.categoryName == category.displayName) categoryLabels[category.ordinal] else budget.categoryName
    }

    private fun displayDate(date: String): String {
        val parsed = planningDateFormat().parse(date) ?: return date
        return DateFormat.getDateInstance(DateFormat.MEDIUM, resources.configuration.locales[0]).format(parsed)
    }

    private fun readAmount(field: EditText): Long? = VndAmount.parse(field.text.toString()).also {
        if (it == null) field.error = getString(R.string.planning_invalid_amount)
    }

    private fun money(amount: Long): String = getString(R.string.planning_vnd, VndAmount.format(amount))

    private fun showMessage(resource: Int) = Toast.makeText(this, resource, Toast.LENGTH_SHORT).show()

    private fun renderCaps(caps: SpendingCaps) {
        val off = getString(R.string.planning_cap_off)
        val single = if (caps.isSingleCapEnabled) money(caps.maxSingleTransactionCap) else off
        val daily = if (caps.isDailyCapEnabled) money(caps.maxDailyCap) else off
        findViewById<TextView>(R.id.txtSpendingCapSubtitle).text = getString(R.string.planning_cap_summary, single, daily)
    }

    private fun showSpendingCapsDialog() {
        val form = layoutInflater.inflate(R.layout.layout_dialog_spending_caps, FrameLayout(this), false)
        val dialog = AlertDialog.Builder(this).setView(form).create()
        val singleSwitch = form.findViewById<SwitchCompat>(R.id.switchSingleCap)
        val dailySwitch = form.findViewById<SwitchCompat>(R.id.switchDailyCap)
        val singleAmount = form.findViewById<EditText>(R.id.edtSingleMaxCap)
        val dailyAmount = form.findViewById<EditText>(R.id.edtDailyMaxCap)
        val caps = FinanceRepository.getSpendingCaps(applicationContext)
        singleSwitch.isChecked = caps.isSingleCapEnabled
        dailySwitch.isChecked = caps.isDailyCapEnabled
        singleAmount.setText(VndAmount.format(caps.maxSingleTransactionCap))
        dailyAmount.setText(VndAmount.format(caps.maxDailyCap))

        form.findViewById<View>(R.id.btnSaveCaps).setOnClickListener {
            val single = readAmount(singleAmount) ?: return@setOnClickListener
            val daily = readAmount(dailyAmount) ?: return@setOnClickListener
            val updated = SpendingCaps(singleSwitch.isChecked, single, dailySwitch.isChecked, daily)
            FinanceRepository.saveSpendingCaps(applicationContext, updated) { saved ->
                if (saved) dialog.dismiss() else showMessage(R.string.planning_save_failed)
            }
        }
        form.findViewById<View>(R.id.btnCancelCaps).setOnClickListener { dialog.dismiss() }
        dialog.show()
        dialog.window?.setBackgroundDrawableResource(android.R.color.transparent)
    }
}
