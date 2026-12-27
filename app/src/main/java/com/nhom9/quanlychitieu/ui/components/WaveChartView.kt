package com.nhom9.quanlychitieu.ui.components

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.View
import androidx.core.content.ContextCompat
import com.nhom9.quanlychitieu.R

/** Đường thu và chi theo ngày trong tháng, không tạo sóng minh họa. */
class WaveChartView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null,
    defStyleAttr: Int = 0) : View(context, attrs, defStyleAttr) {
    private var income = emptyList<Long>()
    private var expense = emptyList<Long>()
    private val incomePath = Path()
    private val expensePath = Path()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2 * resources.displayMetrics.density
    }
    fun setDailyData(income: List<Long>, expense: List<Long>) {
        this.income = income
        this.expense = expense
        contentDescription = context.getString(R.string.home_chart_description)
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        invalidate()
    }
    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val maximum = maxOf(income.maxOrNull() ?: 0L, expense.maxOrNull() ?: 0L, 1L).toDouble()
        drawSeries(canvas, income, incomePath, maximum, R.color.chart_income)
        drawSeries(canvas, expense, expensePath, maximum, R.color.chart_expense)
    }

    private fun drawSeries(canvas: Canvas, values: List<Long>, path: Path, maximum: Double, color: Int) {
        path.rewind()
        if (values.size < 2) return
        for (index in values.indices) {
            val x = index * width.toFloat() / (values.size - 1)
            val y = (height - 4 - values[index].toDouble() / maximum * (height - 8)).toFloat()
            if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        paint.color = ContextCompat.getColor(context, color)
        canvas.drawPath(path, paint)
    }
}
