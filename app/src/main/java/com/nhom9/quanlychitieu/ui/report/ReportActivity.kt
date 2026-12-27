package com.nhom9.quanlychitieu.ui.report

import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import com.nhom9.quanlychitieu.ui.components.SecureActivity
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import com.nhom9.quanlychitieu.R
import com.nhom9.quanlychitieu.data.AccountSession
import com.nhom9.quanlychitieu.model.ReportData
import com.nhom9.quanlychitieu.model.ReportPeriod
import com.nhom9.quanlychitieu.ui.components.BarChartView
import com.nhom9.quanlychitieu.ui.components.BottomNavHelper
import com.nhom9.quanlychitieu.ui.components.DonutChartView
import com.nhom9.quanlychitieu.ui.components.UiChrome
import java.math.BigInteger
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date
import com.nhom9.quanlychitieu.model.VndAmount

class ReportActivity : SecureActivity() {
    private val viewModel: ReportViewModel by viewModels()
    private val periodButtons = mapOf(
        ReportPeriod.WEEK to R.id.btnReportWeek,
        ReportPeriod.MONTH to R.id.btnReportMonth,
        ReportPeriod.YEAR to R.id.btnReportYear
    )
    private val percentFormat by lazy {
        NumberFormat.getPercentInstance(resources.configuration.locales[0]).apply {
            minimumFractionDigits = 1
            maximumFractionDigits = 1
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!AccountSession.requireLogin(this)) return
        setContentView(R.layout.activity_report)
        UiChrome.setup(this, R.id.main_report)
        BottomNavHelper.setup(this, selectedTabIndex = 1)

        periodButtons.forEach { (period, id) ->
            findViewById<View>(id).setOnClickListener { viewModel.selectPeriod(period) }
        }
        findViewById<View>(R.id.btnShare).setOnClickListener {
            if (AccountSession.requireLogin(this)) {
                viewModel.refresh()
                viewModel.state.value?.data?.let(::share)
            }
        }
        viewModel.state.observe(this, ::showReport)
    }

    override fun onResume() {
        super.onResume()
        if (isFinishing || !AccountSession.requireLogin(this)) return
        BottomNavHelper.setup(this, selectedTabIndex = 1)
        viewModel.refresh()
    }

    private fun showReport(state: ReportViewModel.ReportState) {
        periodButtons.forEach { (period, id) ->
            val active = period == state.period
            val button = findViewById<TextView>(id)
            button.isSelected = active
            button.background = if (active) ContextCompat.getDrawable(this, R.drawable.bg_btn_pill) else null
            button.setTextColor(ContextCompat.getColor(this, if (active) R.color.text_primary else R.color.text_secondary))
            button.setTypeface(button.typeface, if (active) Typeface.BOLD else Typeface.NORMAL)
        }

        val data = state.data
        val share = findViewById<View>(R.id.btnShare)
        share.isEnabled = data != null
        share.alpha = if (data == null) 0.6f else 1f
        findViewById<View>(R.id.reportSummaryContent).isVisible = data != null
        findViewById<View>(R.id.reportDistribution).isVisible = data != null
        findViewById<View>(R.id.reportBarChart).isVisible = data != null
        findViewById<View>(R.id.reportInsight).isVisible = data != null
        findViewById<TextView>(R.id.txtReportLoadState).apply {
            isVisible = data == null
            if (data == null) setText(if (state.loadFailed) R.string.report_load_error else R.string.report_loading)
        }
        if (data == null) return

        text(R.id.txtReportPeriodLabel, dateRange(data))
        text(R.id.txtReportTrend, trend(data))
        text(R.id.txtReportTotalAmount, amount(data.totalExpense))
        text(R.id.txtReportTotalIncome, amount(data.totalIncome))
        text(R.id.txtReportSavingsRate, savings(data))
        text(R.id.txtAiInsightContent, insight(data))
        showDistribution(data)
        showBars(data)
    }

    private fun showDistribution(data: ReportData) {
        val hasExpenses = data.totalExpense.signum() > 0
        val donut = findViewById<DonutChartView>(R.id.donutChartView)
        donut.isVisible = hasExpenses
        findViewById<View>(R.id.reportDistributionLegend).isVisible = hasExpenses
        findViewById<View>(R.id.txtReportNoExpenses).isVisible = !hasExpenses
        if (!hasExpenses) return

        val ratios = data.expenseGroups.map { it.toDouble() / data.totalExpense.toDouble() }
        val percentageIds = listOf(
            R.id.txtDistPercentShopping, R.id.txtDistPercentTransport, R.id.txtDistPercentHome, R.id.txtDistPercentOther
        )
        percentageIds.zip(ratios).forEach { (id, ratio) ->
            val label = if (ratio > 0 && ratio < 0.001) {
                getString(R.string.report_less_than, percentFormat.format(0.001))
            } else percentFormat.format(ratio)
            text(id, label)
        }
        donut.setChartData(DonutChartView.DonutData(
            topLabel = getString(R.string.report_total_expense),
            amountText = VndAmount.format(data.totalExpense),
            unitText = getString(R.string.report_currency),
            fractions = ratios.map(Double::toFloat)
        ))
    }

    private fun showBars(data: ReportData) {
        val subtitle = when (data.period) {
            ReportPeriod.WEEK -> getString(R.string.report_bars_week)
            ReportPeriod.MONTH -> getString(R.string.report_bars_month)
            ReportPeriod.YEAR -> getString(R.string.report_bars_year, data.startYear)
        }
        text(R.id.txtBarChartSubtitle, subtitle)

        val max = maxOf(data.incomeBars.max(), data.expenseBars.max()).toDouble()
        val chart = findViewById<BarChartView>(R.id.barChartView)
        chart.isVisible = max > 0
        findViewById<View>(R.id.txtReportNoTransactions).isVisible = max <= 0
        if (max <= 0) return

        val labels = when (data.period) {
            ReportPeriod.WEEK -> resources.getStringArray(R.array.report_weekdays).toList()
            ReportPeriod.MONTH -> data.expenseBars.indices.map { index ->
                val first = index * 7 + 1
                val last = minOf(first + 6, data.daysInFirstMonth)
                if (first == last) first.toString() else getString(R.string.report_days, first, last)
            }
            ReportPeriod.YEAR -> (1..12).map { getString(R.string.report_month_short, it) }
        }
        chart.setChartData(BarChartView.BarData(
            labels,
            data.incomeBars.map { (it.toDouble() / max).toFloat() },
            data.expenseBars.map { (it.toDouble() / max).toFloat() }
        ))
    }

    private fun dateRange(data: ReportData): String {
        val format = DateFormat.getDateInstance(DateFormat.MEDIUM, resources.configuration.locales[0])
        return getString(
            R.string.report_date_range,
            format.format(Date(data.startMillis)),
            format.format(Date(data.endExclusiveMillis - 1L))
        )
    }

    private fun amount(value: BigInteger): String =
        getString(R.string.report_display_amount, VndAmount.format(value))

    private fun trend(data: ReportData): String {
        val change = data.expenseChange ?: return getString(R.string.report_no_previous_expense)
        return when {
            change > 0 -> getString(R.string.report_expense_up, percentFormat.format(change))
            change < 0 -> getString(R.string.report_expense_down, percentFormat.format(-change))
            else -> getString(R.string.report_expense_same)
        }
    }

    private fun savings(data: ReportData): String =
        data.savingsRate?.let(percentFormat::format) ?: getString(R.string.report_no_income)

    private fun insight(data: ReportData): String {
        val top = data.topExpense ?: return getString(R.string.report_no_expenses)
        return getString(R.string.report_top_category, top.name, amount(top.amount),
            percentFormat.format(top.amount.toDouble() / data.totalExpense.toDouble()))
    }

    private fun share(data: ReportData) {
        val title = getString(R.string.report_title)
        val summary = buildString {
            appendLine(title)
            appendLine(dateRange(data))
            appendLine(getString(R.string.report_shared_total_expense, amount(data.totalExpense)))
            appendLine(getString(R.string.report_shared_total_income, amount(data.totalIncome)))
            appendLine(getString(R.string.report_shared_savings, savings(data)))
            appendLine(trend(data))
            append(insight(data))
        }
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, title)
            putExtra(Intent.EXTRA_TEXT, summary)
        }
        try {
            startActivity(Intent.createChooser(send, getString(R.string.report_share)))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(this, R.string.report_share_unavailable, Toast.LENGTH_SHORT).show()
        }
    }

    private fun text(id: Int, value: CharSequence) {
        findViewById<TextView>(id).text = value
    }
}
