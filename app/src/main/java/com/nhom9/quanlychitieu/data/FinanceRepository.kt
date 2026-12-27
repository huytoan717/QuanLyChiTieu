package com.nhom9.quanlychitieu.data

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.ContextCompat
import com.nhom9.quanlychitieu.R
import com.google.android.gms.tasks.Tasks
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.QuerySnapshot
import com.google.firebase.firestore.Source
import com.nhom9.quanlychitieu.model.Budget
import com.nhom9.quanlychitieu.model.CapCheckResult
import com.nhom9.quanlychitieu.model.Category
import com.nhom9.quanlychitieu.model.PlanningDate
import com.nhom9.quanlychitieu.model.SavingsGoal
import com.nhom9.quanlychitieu.model.SavedTransaction
import com.nhom9.quanlychitieu.model.SpendingCaps
import com.nhom9.quanlychitieu.model.TransactionType
import com.nhom9.quanlychitieu.model.VndAmount
import java.util.Calendar

object FinanceRepository {

    private val auth: FirebaseAuth by lazy { FirebaseAuth.getInstance() }
    private val db: FirebaseFirestore by lazy { FirebaseFirestore.getInstance() }
    private val subscriptions = mutableSetOf<AutoCloseable>()

    private fun signedInUid(): String? = auth.currentUser?.takeUnless { it.isAnonymous }?.uid

    fun ensureAuthenticated(onComplete: (String?) -> Unit) {
        onComplete(signedInUid())
    }

    fun resetSession() {
        subscriptions.forEach { it.close() }
        subscriptions.clear()
    }

    private fun trackSubscription(listener: AutoCloseable): AutoCloseable {
        subscriptions.add(listener)
        return AutoCloseable {
            if (subscriptions.remove(listener)) listener.close()
        }
    }

    private fun capsPreferences(context: Context, uid: String? = signedInUid()) =
        context.getSharedPreferences(
            if (uid == null) "signed_out_caps" else AccountSession.preferencesName(context, uid),
            Context.MODE_PRIVATE
        )

    // --- TRANSACTIONS API ---

    fun saveTransaction(context: Context, transaction: SavedTransaction, onComplete: ((Boolean) -> Unit)? = null) {
        TransactionRepository.get(context).create(transaction) { onComplete?.invoke(it.isSuccess) }
    }

    fun listenToTransactions(context: Context, onDataChanged: (List<SavedTransaction>) -> Unit): AutoCloseable =
        TransactionRepository.get(context).observe { snapshot ->
            if (!snapshot.loadFailed) onDataChanged(snapshot.transactions)
        }

    fun saveBudget(budget: Budget, onComplete: ((Boolean) -> Unit)? = null) {
        val saved = runCatching {
            checkNotNull(planningStore(FirebaseApp.getInstance().applicationContext)).saveBudget(budget)
        }.isSuccess
        onComplete?.invoke(saved)
    }

    fun listenToBudgets(onBudgetsChanged: (List<Budget>) -> Unit): AutoCloseable =
        listenToBudgets(FirebaseApp.getInstance().applicationContext, onBudgetsChanged)

    fun listenToBudgets(context: Context, onBudgetsChanged: (List<Budget>) -> Unit): AutoCloseable =
        listenToPlans(context, PlanningStore::budgets, onBudgetsChanged)

    fun getBudgets(context: Context): List<Budget> = planningStore(context)?.budgets().orEmpty()

    fun depositToSavingsGoal(goalId: String, addAmount: Long, onComplete: ((Boolean) -> Unit)? = null) {
        val saved = runCatching {
            checkNotNull(planningStore(FirebaseApp.getInstance().applicationContext)).adjustGoalSavings(goalId, addAmount)
        }.isSuccess
        onComplete?.invoke(saved)
    }

    fun listenToSavingsGoals(onGoalsChanged: (List<SavingsGoal>) -> Unit): AutoCloseable =
        listenToSavingsGoals(FirebaseApp.getInstance().applicationContext, onGoalsChanged)

    fun listenToSavingsGoals(context: Context, onGoalsChanged: (List<SavingsGoal>) -> Unit): AutoCloseable =
        listenToPlans(context, PlanningStore::savingsGoals, onGoalsChanged)

    internal fun planningStore(context: Context): PlanningStore? =
        signedInUid()?.let { PlanningStore(context, it) }

    private fun <T> listenToPlans(
        context: Context,
        read: (PlanningStore) -> List<T>,
        onChanged: (List<T>) -> Unit
    ): AutoCloseable {
        val uid = signedInUid() ?: return AutoCloseable {}
        val store = PlanningStore(context, uid)
        val subscription = store.observe {
            if (signedInUid() == uid) onChanged(read(store))
        }
        try {
            onChanged(read(store))
        } catch (error: Exception) {
            subscription.close()
            throw error
        }
        return trackSubscription(subscription)
    }

    private data class LegacyPlanning(val budgets: List<Budget>, val goals: List<SavingsGoal>, val caps: Map<String, Any>?)

    internal fun readLegacyPlanning(context: Context, uid: String, callback: (Result<List<FinanceRecord>>) -> Unit) {
        loadLegacyPlanning(context, uid) { result ->
            callback(result.mapCatching { data ->
                val plans = PlanningStore(context, uid).records(data.budgets, data.goals)
                plans + listOfNotNull(legacyCaps(context, data.caps)?.let(FinanceRecord::fromCaps))
            })
        }
    }

    fun restoreLegacyPlanning(context: Context, uid: String, onComplete: (Result<Boolean>) -> Unit) {
        loadLegacyPlanning(context, uid) { result ->
            onComplete(result.mapCatching { data ->
                FinanceRestore(context, uid).recover()
                importLegacyData(context, uid, data.budgets, data.goals, data.caps)
            })
        }
    }

    private fun loadLegacyPlanning(context: Context, uid: String, onComplete: (Result<LegacyPlanning>) -> Unit) {
        if (signedInUid() != uid) {
            onComplete(Result.failure(IllegalStateException("Account changed")))
            return
        }
        val user = db.collection("users").document(uid)
        val budgetRequest = user.collection("budgets").get(Source.SERVER)
        val goalRequest = user.collection("savings_goals").get(Source.SERVER)
        val capsRequest = user.collection("settings").document("spending_caps").get(Source.SERVER)
        Tasks.whenAll(budgetRequest, goalRequest, capsRequest).addOnCompleteListener { task ->
            onComplete(runCatching {
                check(signedInUid() == uid) { "Tài khoản đã thay đổi." }
                if (!task.isSuccessful) throw IllegalStateException(
                    ContextCompat.getContextForLanguage(context).getString(R.string.settings_legacy_read_failed), task.exception
                )
                val budgets = legacyBudgets(budgetRequest.result)
                val goals = legacyGoals(goalRequest.result)
                LegacyPlanning(budgets, goals, capsRequest.result.data)
            })
        }
    }

    internal fun importLegacyData(
        context: Context, uid: String, budgets: List<Budget>, goals: List<SavingsGoal>, limits: Map<String, Any>?
    ): Boolean {
        val hasLocalLimits = FinanceRecordStore(context, uid).all().any { it.kind == "caps" }
        val caps = if (hasLocalLimits) null else legacyCaps(context, limits)
        val importedPlans = PlanningStore(context, uid).importLegacyDataIfEmpty(budgets, goals)
        if (caps != null) check(saveSpendingCaps(context, uid, caps)) {
            ContextCompat.getContextForLanguage(context).getString(R.string.settings_legacy_save_caps_failed)
        }
        return importedPlans || caps != null
    }

    private fun legacyCaps(context: Context, limits: Map<String, Any>?): SpendingCaps? {
        if (limits.isNullOrEmpty()) return null
        val defaults = SpendingCaps()
        val single = (limits["maxSingleTransactionCap"] ?: defaults.maxSingleTransactionCap) as? Long
        val daily = (limits["maxDailyCap"] ?: defaults.maxDailyCap) as? Long
        val singleEnabled = (limits["isSingleCapEnabled"] ?: limits["singleCapEnabled"] ?: defaults.isSingleCapEnabled) as? Boolean
        val dailyEnabled = (limits["isDailyCapEnabled"] ?: limits["dailyCapEnabled"] ?: defaults.isDailyCapEnabled) as? Boolean
        require(single != null && single > 0 && daily != null && daily > 0 && singleEnabled != null && dailyEnabled != null) {
            ContextCompat.getContextForLanguage(context).getString(R.string.settings_legacy_invalid_caps)
        }
        return SpendingCaps(singleEnabled, single, dailyEnabled, daily)
    }

    private fun legacyBudgets(snapshot: QuerySnapshot): List<Budget> {
        val sampleLimits = mapOf("b1" to 4_000_000L, "b2" to 2_000_000L, "b3" to 4_000_000L, "b4" to 2_500_000L)
        return snapshot.documents.mapNotNull { document ->
            val limit = document.getLong("limitAmount") ?: return@mapNotNull null
            val untouchedSample = sampleLimits[document.id] == limit && document.getString("statusTag") != "Đã cập nhật"
            if (limit <= 0 || untouchedSample) return@mapNotNull null
            val name = document.getString("categoryName").orEmpty()
            val category = Category.entries.firstOrNull { it.id == document.getString("categoryId") }
                ?: Category.fromName(name)
            Budget(document.id, category.id, name.ifBlank { category.displayName }, limit)
        }.sortedByDescending { it.id.removePrefix("b_").toLongOrNull() ?: 0L }
            .distinctBy { it.categoryId }
    }

    private fun legacyGoals(snapshot: QuerySnapshot): List<SavingsGoal> {
        val sampleBalances = mapOf("g1" to 18_500_000L, "g2" to 42_000_000L)
        return snapshot.documents.mapNotNull { document ->
            val target = document.getLong("targetAmount") ?: return@mapNotNull null
            val recorded = document.getLong("currentAmount") ?: 0L
            val sampleBalance = sampleBalances[document.id]
            if (recorded < 0 || (sampleBalance != null && recorded <= sampleBalance)) return@mapNotNull null
            val current = recorded - (sampleBalance ?: 0L)
            val title = document.getString("title").orEmpty().trim()
            if (target <= 0 || title.isEmpty()) return@mapNotNull null
            val date = document.getString("targetDate").orEmpty().takeIf(PlanningDate::isValid).orEmpty()
            SavingsGoal(document.id, title, target, current, date, document.getString("iconName") ?: "ic_plane")
        }
    }

    // --- FINANCIAL CALCULATIONS & ENGINE ---

    /** Positive money totals shown in summaries must never wrap into negative amounts. */
    internal fun <T> sumAmounts(rows: Iterable<T>, amount: (T) -> Long): Long =
        rows.fold(0L) { total, row ->
            val value = amount(row)
            if (total > Long.MAX_VALUE - value) Long.MAX_VALUE else total + value
        }

    fun calculateTotalIncome(transactions: List<SavedTransaction>): Long {
        return sumAmounts(transactions.filter { it.type == TransactionType.INCOME }) { it.amount }
    }

    fun calculateTotalExpense(transactions: List<SavedTransaction>): Long {
        return sumAmounts(transactions.filter { it.type == TransactionType.EXPENSE }) { it.amount }
    }

    fun calculateNetBalance(transactions: List<SavedTransaction>, baseBalance: Long = 0L): Long {
        val income = calculateTotalIncome(transactions)
        val expense = calculateTotalExpense(transactions)
        return baseBalance + income - expense
    }

    fun calculateCurrentMonthExpense(transactions: List<SavedTransaction>): Long {
        val now = Calendar.getInstance()
        val currentMonth = now.get(Calendar.MONTH)
        val currentYear = now.get(Calendar.YEAR)

        val txCal = Calendar.getInstance()

        val monthRows = transactions.filter {
            it.type == TransactionType.EXPENSE && !it.excludeFromBudget
        }.filter {
            txCal.timeInMillis = it.occurredAt
            txCal.get(Calendar.MONTH) == currentMonth && txCal.get(Calendar.YEAR) == currentYear
        }

        return sumAmounts(monthRows) { it.amount }
    }

    fun calculateCategoryMonthlySpent(
        transactions: List<SavedTransaction>,
        categoryNameOrId: String,
        now: Calendar = Calendar.getInstance()
    ): Long {
        val category = if (categoryNameOrId.startsWith("cat_")) {
            Category.fromId(categoryNameOrId)
        } else {
            Category.fromName(categoryNameOrId)
        }

        val date = Calendar.getInstance(now.timeZone)
        val rows = transactions.filter { it.type == TransactionType.EXPENSE && !it.excludeFromBudget }
            .filter {
                date.timeInMillis = it.occurredAt
                date.get(Calendar.MONTH) == now.get(Calendar.MONTH) &&
                    date.get(Calendar.YEAR) == now.get(Calendar.YEAR) &&
                    it.categoryId == category.id
            }
        return sumAmounts(rows) { it.amount }
    }

    // --- SPENDING CAPS & DAILY GUARD API ---

    fun calculateTodayExpense(transactions: List<SavedTransaction>): Long {
        return calculateExpenseOnDate(transactions, System.currentTimeMillis())
    }

    private fun calculateExpenseOnDate(transactions: List<SavedTransaction>, occurredAt: Long): Long {
        val now = Calendar.getInstance().apply { timeInMillis = occurredAt }
        val today = now.get(Calendar.DAY_OF_YEAR)
        val year = now.get(Calendar.YEAR)

        val txCal = Calendar.getInstance()
        val rows = transactions.filter { it.type == TransactionType.EXPENSE }
            .filter {
                txCal.timeInMillis = it.occurredAt
                txCal.get(Calendar.DAY_OF_YEAR) == today && txCal.get(Calendar.YEAR) == year
            }
        return sumAmounts(rows) { it.amount }
    }

    fun checkCaps(amount: Long, transactions: List<SavedTransaction>, caps: SpendingCaps,
                  occurredAt: Long = System.currentTimeMillis(), context: Context? = null): CapCheckResult {
        val language = context?.let(ContextCompat::getContextForLanguage)
        var singleExceeded = false
        var dailyExceeded = false
        var msg: String? = null

        if (caps.isSingleCapEnabled && amount > caps.maxSingleTransactionCap) {
            singleExceeded = true
            val value = VndAmount.format(amount)
            val limit = VndAmount.format(caps.maxSingleTransactionCap)
            msg = language?.getString(R.string.settings_single_cap_warning, value, limit)
                ?: "Khoản chi $value VNĐ vượt hạn mức giao dịch $limit VNĐ."
        }

        val todaySpent = calculateExpenseOnDate(transactions, occurredAt)
        val exceedsLongRange = todaySpent > Long.MAX_VALUE - amount
        val newTotalToday = sumAmounts(listOf(todaySpent, amount)) { it }
        if (caps.isDailyCapEnabled && (exceedsLongRange || newTotalToday > caps.maxDailyCap)) {
            dailyExceeded = true
            val value = VndAmount.format(newTotalToday)
            val limit = VndAmount.format(caps.maxDailyCap)
            val dailyMsg = language?.getString(R.string.settings_daily_cap_warning, value, limit)
                ?: "Tổng chi trong ngày giao dịch sẽ đạt $value VNĐ, vượt hạn mức ngày $limit VNĐ."
            msg = if (msg != null) "$msg\n$dailyMsg" else dailyMsg
        }

        return CapCheckResult(
            isAllowed = !(singleExceeded || dailyExceeded),
            warningMessage = msg,
            isSingleCapExceeded = singleExceeded,
            isDailyCapExceeded = dailyExceeded
        )
    }


    fun saveSpendingCaps(context: Context, caps: SpendingCaps, onComplete: ((Boolean) -> Unit)? = null) {
        val uid = signedInUid()
        val saved = if (uid == null) writeCaps(capsPreferences(context, null), caps)
            else saveSpendingCaps(context, uid, caps)
        onComplete?.invoke(saved)
    }

    fun saveSpendingCaps(
        context: Context,
        uid: String,
        caps: SpendingCaps,
        onComplete: ((Boolean) -> Unit)? = null
    ): Boolean {
        val saved = runCatching {
            val record = FinanceRecord.fromCaps(caps)
            record.caps()
            FinanceRecordStore(context, uid).access { FinanceRecordStore.write(it, record, true) }
        }.isSuccess
        onComplete?.invoke(saved)
        return saved
    }

    // Callers must confirm the disk write before reporting success or clearing the restore journal.
    @SuppressLint("UseKtx") // KTX edit returns Unit and would discard commit's result.
    private fun writeCaps(prefs: SharedPreferences, caps: SpendingCaps): Boolean {
        if (caps.maxSingleTransactionCap <= 0 || caps.maxDailyCap <= 0) return false
        return prefs.edit()
            .putBoolean("isSingleCapEnabled", caps.isSingleCapEnabled)
            .putLong("maxSingleTransactionCap", caps.maxSingleTransactionCap)
            .putBoolean("isDailyCapEnabled", caps.isDailyCapEnabled)
            .putLong("maxDailyCap", caps.maxDailyCap)
            .commit()
    }

    fun getSpendingCaps(context: Context): SpendingCaps = signedInUid()?.let { getSpendingCaps(context, it) }
        ?: readCaps(capsPreferences(context, null))

    fun getSpendingCaps(context: Context, uid: String): SpendingCaps = FinanceRecordStore(context, uid)
        .access { FinanceRecordStore.rows(it, "kind='caps' AND deleted=0").singleOrNull()?.caps() ?: SpendingCaps() }

    internal fun readCaps(prefs: SharedPreferences): SpendingCaps =
        SpendingCaps(
            isSingleCapEnabled = prefs.getBoolean("isSingleCapEnabled", true),
            maxSingleTransactionCap = prefs.getLong("maxSingleTransactionCap", 2000000L),
            isDailyCapEnabled = prefs.getBoolean("isDailyCapEnabled", true),
            maxDailyCap = prefs.getLong("maxDailyCap", 1000000L)
        )

    fun listenToSpendingCaps(context: Context, onCapsChanged: (SpendingCaps) -> Unit): AutoCloseable {
        val uid = signedInUid()
        if (uid != null) {
            val recordStore = FinanceRecordStore(context, uid)
            val listener = recordStore.observe {
                if (signedInUid() == uid) onCapsChanged(getSpendingCaps(context, uid))
            }
            try {
                onCapsChanged(getSpendingCaps(context, uid))
            } catch (error: Exception) {
                listener.close()
                throw error
            }
            return trackSubscription(listener)
        }
        val prefs = capsPreferences(context, null)
        onCapsChanged(readCaps(prefs))
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
            if (signedInUid() == uid) onCapsChanged(readCaps(prefs))
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        return trackSubscription(AutoCloseable { prefs.unregisterOnSharedPreferenceChangeListener(listener) })
    }
}
