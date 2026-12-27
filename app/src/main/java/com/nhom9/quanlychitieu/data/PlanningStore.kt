package com.nhom9.quanlychitieu.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import com.nhom9.quanlychitieu.model.Budget
import com.nhom9.quanlychitieu.model.Category
import com.nhom9.quanlychitieu.model.MonthlyContribution
import com.nhom9.quanlychitieu.model.PlanningDate
import com.nhom9.quanlychitieu.model.SavingsGoal
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener
import java.security.MessageDigest
import java.util.Calendar
import java.util.UUID

/** Each budget and savings goal is stored in its account's finance database. */
class PlanningStore(context: Context, uid: String) {
    init { require(uid.isNotBlank()) }

    private val store = FinanceRecordStore(context.applicationContext, uid)

    private data class Plans(val budgets: List<Budget> = emptyList(), val goals: List<SavingsGoal> = emptyList())

    fun budgets(): List<Budget> = store.access { read(it).budgets }

    fun savingsGoals(): List<SavingsGoal> = store.access { read(it).goals }

    fun observe(onChanged: () -> Unit): AutoCloseable = store.observe(onChanged)

    fun saveBudget(category: Category, limitAmount: Long, budgetId: String? = null): Budget = store.access { db ->
        val plans = read(db)
        require(budgetId == null || plans.budgets.any { it.id == budgetId })
        saveBudget(db, plans, budgetId ?: UUID.randomUUID().toString(), category, limitAmount)
    }

    internal fun saveBudget(budget: Budget): Budget = store.access { db ->
        val category = Category.entries.firstOrNull { it.id == budget.categoryId }
        requireNotNull(category)
        saveBudget(db, read(db), budget.id, category, budget.limitAmount)
    }

    private fun saveBudget(db: SQLiteDatabase, plans: Plans, id: String, category: Category, limitAmount: Long): Budget {
        require(id.isNotBlank() && limitAmount > 0)
        require(plans.budgets.none { it.categoryId == category.id && it.id != id })
        val previous = plans.budgets.find { it.id == id }
        // Moving categories creates a new record. Concurrent moves must have independent edit IDs.
        val newId = if (previous != null && previous.categoryId != category.id) UUID.randomUUID().toString() else id
        val budget = Budget(newId, category.id, category.displayName, limitAmount)
        val budgets = if (previous != null) {
            plans.budgets.map { if (it.id == id) budget else it }
        } else plans.budgets + budget
        write(db, plans, plans.copy(budgets = budgets))
        return budget
    }

    fun deleteBudget(budgetId: String) = store.access { db ->
        val plans = read(db)
        write(db, plans, plans.copy(budgets = plans.budgets.filterNot { it.id == budgetId }))
    }

    fun saveGoal(
        title: String,
        targetAmount: Long,
        targetDate: String,
        contribution: MonthlyContribution? = null,
        goalId: String? = null,
        today: Calendar = Calendar.getInstance()
    ): SavingsGoal = store.access { db ->
        require(title.trim().length in 1..120 && targetAmount > 0 && PlanningDate.isValid(targetDate))
        val plans = read(db)
        val previous = goalId?.let { findGoal(plans, it) }
        val firstMonth = when {
            contribution == null -> null
            contribution == previous?.monthlyContribution -> previous.firstContributionMonth
            today.get(Calendar.DAY_OF_MONTH) <= dueDay(today, contribution) -> monthIndex(today)
            else -> monthIndex(today) + 1
        }
        val goal = SavingsGoal(
            id = previous?.id ?: UUID.randomUUID().toString(),
            title = title.trim(),
            targetAmount = targetAmount,
            currentAmount = previous?.currentAmount ?: 0L,
            targetDate = targetDate,
            iconName = previous?.iconName ?: "ic_plane",
            monthlyContribution = contribution,
            firstContributionMonth = firstMonth,
            lastContributionMonth = previous?.lastContributionMonth
        )
        val goals = if (previous == null) plans.goals + goal else replaceGoal(plans, goal)
        write(db, plans, plans.copy(goals = goals))
        goal
    }

    fun deleteGoal(goalId: String) = store.access { db ->
        val plans = read(db)
        write(db, plans, plans.copy(goals = plans.goals.filterNot { it.id == goalId }))
    }

    fun adjustGoalSavings(goalId: String, amount: Long, withdraw: Boolean = false): SavingsGoal = store.access { db ->
        require(amount > 0)
        val plans = read(db)
        val current = findGoal(plans, goalId)
        val balance = if (withdraw) {
            require(amount <= current.currentAmount)
            current.currentAmount - amount
        } else Math.addExact(current.currentAmount, amount)
        val updated = current.copy(currentAmount = balance)
        write(db, plans, plans.copy(goals = replaceGoal(plans, updated)))
        updated
    }

    fun applyDueContributions(today: Calendar = Calendar.getInstance()): Int = store.access { db ->
        val plans = read(db)
        var applied = 0
        val goals = plans.goals.map { goal ->
            val contribution = goal.monthlyContribution ?: return@map goal
            val first = maxOf(checkNotNull(goal.firstContributionMonth), (goal.lastContributionMonth ?: 0) + 1)
            val month = monthIndex(today)
            val last = if (today.get(Calendar.DAY_OF_MONTH) >= dueDay(today, contribution)) month else month - 1
            if (last < first) return@map goal

            val count = last - first + 1
            val extra = Math.multiplyExact(contribution.amount, count.toLong())
            val newAmount = Math.addExact(goal.currentAmount, extra)
            applied += count
            goal.copy(currentAmount = newAmount, lastContributionMonth = last)
        }
        if (applied > 0) write(db, plans, plans.copy(goals = goals))
        applied
    }

    fun exportData(): String = store.access { db -> encode(read(db)) }

    fun validateData(json: String) { decode(json) }

    fun importData(json: String) = store.access { db -> write(db, read(db), decode(json)) }

    internal fun importLegacyDataIfEmpty(budgets: List<Budget>, goals: List<SavingsGoal>): Boolean = store.access { db ->
        val local = read(db)
        if (local.budgets.isNotEmpty() || local.goals.isNotEmpty() || (budgets.isEmpty() && goals.isEmpty())) {
            return@access false
        }
        val data = Plans(budgets, goals)
        validate(data)
        write(db, local, data)
        true
    }

    private fun findGoal(plans: Plans, id: String): SavingsGoal =
        requireNotNull(plans.goals.firstOrNull { it.id == id })

    private fun replaceGoal(plans: Plans, updated: SavingsGoal): List<SavingsGoal> =
        plans.goals.map { if (it.id == updated.id) updated else it }

    private fun read(db: SQLiteDatabase): Plans = decode(jsonFromRecords(
        FinanceRecordStore.rows(db, "kind IN ('budgets','goals') AND deleted=0")))

    private fun write(db: SQLiteDatabase, previous: Plans, plans: Plans) {
        validate(plans)
        // Compare the same JSON encoding on both sides. Clients may order fields differently.
        val oldRows = records(previous).associateBy { it.kind to it.id }
        val newRows = records(plans).associateBy { it.kind to it.id }
        for ((key, row) in newRows) {
            if (oldRows[key]?.content != row.content) FinanceRecordStore.write(db, row, true)
        }
        for (key in oldRows.keys - newRows.keys) {
            FinanceRecordStore.write(db, FinanceRecord.tombstone(key.first, key.second), true)
        }
    }

    internal fun records(budgets: List<Budget>, goals: List<SavingsGoal>): List<FinanceRecord> {
        val plans = Plans(budgets, goals)
        validate(plans)
        return records(plans)
    }

    internal fun records(json: String): List<FinanceRecord> = records(decode(json))

    internal fun validateRecord(record: FinanceRecord) {
        val row = record.json()
        require(row.get(if (record.kind == "budgets") "categoryId" else "id") == record.id)
        validateRecords(listOf(record))
    }

    internal fun validateRecords(records: List<FinanceRecord>) { validateData(jsonFromRecords(records)) }

    private fun jsonFromRecords(records: List<FinanceRecord>): String {
        val budgets = JSONArray()
        val goals = JSONArray()
        records.forEach { (if (it.kind == "budgets") budgets else goals).put(it.json()) }
        return JSONObject().put("version", 1).put("budgets", budgets).put("goals", goals).toString()
    }

    private fun encode(plans: Plans): String = jsonFromRecords(records(plans))

    private fun records(plans: Plans): List<FinanceRecord> = buildList {
        plans.budgets.forEach { budget ->
            val item = JSONObject().put("id", budget.id).put("categoryId", budget.categoryId)
                .put("categoryName", budget.categoryName).put("limitAmount", budget.limitAmount)
            add(FinanceRecord("budgets", budget.categoryId, item.toString()))
        }
        plans.goals.forEach { goal ->
            val item = JSONObject().put("id", goal.id).put("title", goal.title)
                .put("targetAmount", goal.targetAmount).put("currentAmount", goal.currentAmount)
                .put("targetDate", goal.targetDate).put("iconName", goal.iconName)
            goal.monthlyContribution?.let { contribution ->
                item.put("monthlyAmount", contribution.amount).put("monthlyDay", contribution.dayOfMonth)
                    .put("firstContributionMonth", checkNotNull(goal.firstContributionMonth))
            }
            goal.lastContributionMonth?.let { item.put("lastContributionMonth", it) }
            add(FinanceRecord("goals", goal.id, item.toString()))
        }
    }

    private fun decode(json: String): Plans = try {
        val tokenizer = JSONTokener(json)
        val root = tokenizer.nextValue() as? JSONObject ?: throw IllegalArgumentException("Invalid planning backup")
        require(tokenizer.nextClean() == '\u0000' && root.integer("version") == 1)
        val budgets = root.getJSONArray("budgets").rows { row ->
            Budget(row.string("id"), row.string("categoryId"), row.string("categoryName"), row.long("limitAmount"))
        }
        val goals = root.getJSONArray("goals").rows { row ->
            val contribution = if (row.has("monthlyAmount") || row.has("monthlyDay")) {
                MonthlyContribution(row.long("monthlyAmount"), row.integer("monthlyDay"))
            } else null
            SavingsGoal(
                row.string("id"), row.string("title"), row.long("targetAmount"), row.long("currentAmount"),
                row.string("targetDate"), row.string("iconName"), contribution,
                if (row.has("firstContributionMonth")) row.integer("firstContributionMonth") else null,
                if (row.has("lastContributionMonth")) row.integer("lastContributionMonth") else null
            )
        }
        Plans(budgets, goals).also(::validate)
    } catch (error: JSONException) {
        throw IllegalArgumentException("Invalid planning backup", error)
    }

    private fun validate(plans: Plans) {
        require(plans.budgets.distinctBy { it.id }.size == plans.budgets.size)
        require(plans.budgets.distinctBy { it.categoryId }.size == plans.budgets.size)
        require(plans.goals.distinctBy { it.id }.size == plans.goals.size)
        require(plans.budgets.all { budget ->
            budget.id.isNotBlank() && budget.categoryName.isNotBlank() && budget.limitAmount > 0 &&
                Category.entries.any { it.id == budget.categoryId }
        })
        require(plans.goals.all { goal ->
            goal.id.isNotBlank() && goal.title.isNotBlank() && goal.targetAmount > 0 && goal.currentAmount >= 0 &&
                (goal.targetDate.isEmpty() || PlanningDate.isValid(goal.targetDate)) &&
                ((goal.monthlyContribution == null) == (goal.firstContributionMonth == null)) &&
                validMonth(goal.firstContributionMonth) && validMonth(goal.lastContributionMonth)
        })
    }

    private fun JSONObject.string(key: String): String =
        get(key) as? String ?: throw IllegalArgumentException("Invalid $key")

    private fun JSONObject.long(key: String): Long = when (val value = get(key)) {
        is Int -> value.toLong()
        is Long -> value
        else -> throw IllegalArgumentException("Invalid $key")
    }

    private fun JSONObject.integer(key: String): Int =
        long(key).also { require(it in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong()) }.toInt()

    private fun <T> JSONArray.rows(readRow: (JSONObject) -> T): List<T> =
        List(length()) { readRow(getJSONObject(it)) }

    private fun monthIndex(date: Calendar): Int = date.get(Calendar.YEAR) * 12 + date.get(Calendar.MONTH)

    private fun dueDay(date: Calendar, contribution: MonthlyContribution): Int =
        minOf(contribution.dayOfMonth, date.getActualMaximum(Calendar.DAY_OF_MONTH))

    private fun validMonth(index: Int?): Boolean = index == null || index in 12..119_999

    companion object {
        internal fun preferencesName(uid: String): String {
            val hash = MessageDigest.getInstance("SHA-256").digest(uid.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
            return "planning_$hash"
        }
    }
}
