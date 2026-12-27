package com.nhom9.quanlychitieu.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.core.database.sqlite.transaction
import com.nhom9.quanlychitieu.model.SpendingCaps
import com.nhom9.quanlychitieu.model.Wallet
import org.json.JSONObject
import org.json.JSONTokener
import java.util.Locale

internal class FinanceRestore(
    private val context: Context,
    uid: String,
    private val saveCaps: (SpendingCaps) -> Boolean = { FinanceRepository.saveSpendingCaps(context, uid, it) }
) {
    private val databaseName = AccountSession.databaseName(context, uid)
    private val plans by lazy { PlanningStore(context, uid) }

    class Payload(val wallets: List<Wallet>, val planning: String, val caps: SpendingCaps)

    fun parse(content: String): Payload {
        require(content.toByteArray(Charsets.UTF_8).size < 800_000) { "Dữ liệu sao lưu quá lớn." }
        val tokens = JSONTokener(content)
        val data = tokens.nextValue() as? JSONObject ?: error("Bản sao lưu không hợp lệ.")
        require(tokens.nextClean() == '\u0000' && data.integer("version") == 1L)
        val rows = data.getJSONArray("wallets")
        val wallets = (0 until rows.length()).map { i ->
            val row = rows.getJSONObject(i)
            val id = row.get("id") as String
            val name = row.get("name") as String
            val opening = row.integer("openingBalance")
            require(id.isNotBlank() && id.length <= 120 && name.isNotBlank() && name.length <= 60)
            require(opening in 0..1_000_000_000_000L)
            Wallet(id = id, name = name, openingBalance = opening)
        }
        require(wallets.distinctBy { it.id }.size == wallets.size)
        require(wallets.distinctBy { it.name.lowercase(Locale.ROOT) }.size == wallets.size)
        val planning = data.get("planning") as String
        plans.validateData(planning)
        val limits = data.getJSONObject("caps")
        val caps = SpendingCaps(limits.get("singleEnabled") as Boolean, limits.integer("single"),
            limits.get("dailyEnabled") as Boolean, limits.integer("daily"))
        require(caps.maxSingleTransactionCap > 0 && caps.maxDailyCap > 0)
        return Payload(wallets, planning, caps)
    }

    private fun JSONObject.integer(key: String): Long = when (val value = get(key)) {
        is Long -> value
        is Int -> value.toLong()
        else -> throw IllegalArgumentException("Số nguyên không hợp lệ: $key")
    }

    fun restore(content: String, checkOwner: () -> Unit) = synchronized(lock) {
        val data = parse(content)
        checkedDatabase = null
        TransactionStore(context, databaseName).use { store ->
            val db = store.writableDatabase
            finishPending(db)
            checkOwner()
            db.transaction {
                store.restoreWallets(data.wallets)
                db.execSQL("CREATE TABLE IF NOT EXISTS pending_finance_restore (id INTEGER PRIMARY KEY, content TEXT NOT NULL)")
                db.execSQL("INSERT INTO pending_finance_restore (id, content) VALUES (1, ?)", arrayOf(content))
                checkOwner()
            }
            finishPending(db)
        }
        checkedDatabase = databaseName
    }

    /** Gate the first financial screen of this account after each process launch. */
    fun recover() = synchronized(lock) {
        if (checkedDatabase != databaseName) {
            if (context.getDatabasePath(databaseName).exists()) {
                TransactionStore(context, databaseName).use { finishPending(it.writableDatabase) }
            }
            checkedDatabase = databaseName
        }
    }

    private fun finishPending(db: SQLiteDatabase) {
        val exists = db.rawQuery("SELECT 1 FROM sqlite_master WHERE type='table' AND name='pending_finance_restore'", null)
            .use { it.moveToFirst() }
        if (!exists) return
        val content = db.rawQuery("SELECT content FROM pending_finance_restore WHERE id=1", null)
            .use { if (it.moveToFirst()) it.getString(0) else null } ?: return
        val data = parse(content)
        plans.importData(data.planning)
        check(saveCaps(data.caps)) { "Không lưu được hạn mức." }
        check(db.delete("pending_finance_restore", "id=1", null) == 1)
    }

    private companion object {
        val lock = Any()
        var checkedDatabase: String? = null
    }
}
